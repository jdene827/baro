package com.example.baro

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.util.Log
import com.google.android.gms.ads.MobileAds
import com.google.android.ump.ConsentInformation
import com.google.android.ump.ConsentRequestParameters
import com.google.android.ump.UserMessagingPlatform
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** UMP `ConsentInformation.PrivacyOptionsRequirementStatus`를 앱이 쓰는 3가지 값으로 옮긴 것. */
enum class PrivacyOptionsRequirement { UNKNOWN, NOT_REQUIRED, REQUIRED }

/**
 * 동의 상태 — 화면과 단위 테스트가 읽는 값.
 *
 * @param canRequestAds 동의가 확정되어 광고를 요청해도 되는가
 * @param privacyOptionsRequired 설정 화면에 '개인정보 보호 설정' 항목을 보여야 하는가 (REQUIRED일 때만)
 * @param gatheringFinished 이번 실행에서 동의 정보 갱신이 끝났는가 (성공·실패 모두 포함)
 */
data class ConsentUiState(
    val canRequestAds: Boolean = false,
    val privacyOptionsRequired: Boolean = false,
    val gatheringFinished: Boolean = false
)

/**
 * UMP 결과를 [ConsentUiState]로 바꾸는 순수 규칙 모음.
 * Android 프레임워크를 쓰지 않아 JVM 단위 테스트로 검증한다.
 */
object ConsentPolicy {
    /** 개인정보 옵션 진입점은 UMP가 REQUIRED라고 답했을 때만 노출한다. UNKNOWN·NOT_REQUIRED에서는 숨긴다. */
    fun shouldShowPrivacyOptions(requirement: PrivacyOptionsRequirement): Boolean =
        requirement == PrivacyOptionsRequirement.REQUIRED

    /**
     * requestConsentInfoUpdate 성공 직후(또는 동의 양식이 닫힌 뒤) 상태.
     * 비대상 지역(한국·미국 등)이거나 이전 세션에서 이미 동의·거부가 끝났으면 [canRequestAds]가 바로 정해진다.
     */
    fun onConsentInfoUpdated(
        canRequestAds: Boolean,
        requirement: PrivacyOptionsRequirement
    ): ConsentUiState = ConsentUiState(
        canRequestAds = canRequestAds,
        privacyOptionsRequired = shouldShowPrivacyOptions(requirement),
        gatheringFinished = true
    )

    /**
     * 정보 갱신 실패(네트워크 오류 등) 폴백.
     * UMP SDK가 보관 중인 이전 세션 동의 상태([storedCanRequestAds])만 그대로 따르고,
     * 개인정보 옵션 항목 표시 여부는 이전 상태([previousState])를 그대로 유지한다.
     * (REQUIRED였던 지역에서 일시적인 네트워크 오류로 진입점이 사라지지 않게 한다.)
     * 앱 기능은 아무것도 막지 않는다.
     */
    fun onConsentInfoUpdateFailed(
        storedCanRequestAds: Boolean,
        previousState: ConsentUiState = ConsentUiState()
    ): ConsentUiState = ConsentUiState(
        canRequestAds = storedCanRequestAds,
        privacyOptionsRequired = previousState.privacyOptionsRequired,
        gatheringFinished = true
    )

    /** MobileAds.initialize()는 광고 요청이 허용됐고 아직 초기화 전일 때 한 번만 호출한다. */
    fun shouldInitializeAds(state: ConsentUiState, alreadyInitialized: Boolean): Boolean =
        shouldRequestAds(state) && !alreadyInitialized

    /** AdView.loadAd · RewardedAd.load 등 실제 광고 요청은 canRequestAds가 true일 때만 한다. */
    fun shouldRequestAds(state: ConsentUiState): Boolean = state.canRequestAds
}

/**
 * Google UMP(User Messaging Platform) 개인정보 동의 관리자.
 *
 * - 앱 시작 때 [gatherConsent]를 한 번 호출해 최신 동의 정보를 갱신하고,
 *   EEA·영국·스위스 등 동의가 필요한 지역에서만 공식 동의 양식을 띄운다.
 *   한국·미국 등 비대상 지역에서는 보여 줄 양식이 없어 팝업이 뜨지 않는다.
 * - 동의가 확정되어 `canRequestAds`가 true가 된 뒤에만 `MobileAds.initialize`를 호출하고,
 *   광고 요청(배너·종료 배너·보상형)은 [canRequestAds] 가드 뒤에서만 한다.
 * - 네트워크 오류 등으로 실패해도 앱 기능(플로팅 버튼 등)은 전혀 막지 않고,
 *   SDK가 보관 중인 이전 세션 동의 상태만 따른다.
 */
object ConsentManager {
    private const val TAG = "BaroConsent"

    private val _canRequestAds = MutableStateFlow(false)

    /** 광고 요청 허용 여부. 동의 확정 전에는 false. */
    val canRequestAds: StateFlow<Boolean> = _canRequestAds.asStateFlow()

    private val _privacyOptionsRequired = MutableStateFlow(false)

    /** 설정 화면의 '개인정보 보호 설정' 항목 표시 여부. UMP가 REQUIRED일 때만 true. */
    val privacyOptionsRequired: StateFlow<Boolean> = _privacyOptionsRequired.asStateFlow()

    private val _state = MutableStateFlow(ConsentUiState())
    val state: StateFlow<ConsentUiState> = _state.asStateFlow()

    private val initLock = Any()

    @Volatile
    private var adsInitialized = false

    @Volatile
    private var inFlight = false

    @Volatile
    private var gatheringAttempted = false

    private var appContext: Context? = null
    private var consentInformation: ConsentInformation? = null

    private fun consentInformation(context: Context): ConsentInformation {
        consentInformation?.let { return it }
        val info = UserMessagingPlatform.getConsentInformation(context.applicationContext)
        consentInformation = info
        return info
    }

    /**
     * 앱 시작 때 호출한다.
     * 1) 최신 동의 정보 갱신 → 2) 필요한 지역에서만 UMP 공식 동의 양식 표시.
     * 같은 프로세스에서 이미 시도했으면 다시 호출해도 아무 일도 하지 않는다(화면 회전 등 재생성 대비).
     */
    fun gatherConsent(activity: Activity) {
        appContext = activity.applicationContext
        if (inFlight || gatheringAttempted) return
        inFlight = true
        gatheringAttempted = true

        var info: ConsentInformation? = null
        try {
            val consentInfo = consentInformation(activity)
            info = consentInfo
            val params = ConsentRequestParameters.Builder().build()

            consentInfo.requestConsentInfoUpdate(
                activity,
                params,
                {
                    try {
                        // 이전 세션 동의가 남아 있거나 비대상 지역이면 여기서 이미 true일 수 있어 먼저 반영한다.
                        applyState(
                            ConsentPolicy.onConsentInfoUpdated(
                                canRequestAds = consentInfo.canRequestAds(),
                                requirement = consentInfo.privacyRequirement()
                            )
                        )
                        UserMessagingPlatform.loadAndShowConsentFormIfRequired(activity) { formError ->
                            inFlight = false
                            if (formError != null) {
                                Log.w(TAG, "Consent form failed: ${formError.errorCode} ${formError.message}")
                            }
                            // 양식이 닫힌 뒤 최종 상태(동의·거부·비대상 지역)를 다시 읽는다.
                            try {
                                applyState(
                                    ConsentPolicy.onConsentInfoUpdated(
                                        canRequestAds = consentInfo.canRequestAds(),
                                        requirement = consentInfo.privacyRequirement()
                                    )
                                )
                            } catch (t: Throwable) {
                                Log.w(TAG, "Consent state read failed after form", t)
                                applyUpdateFailed(consentInfo)
                            }
                        }
                    } catch (t: Throwable) {
                        // 동의 양식 호출·상태 반영 중 예외가 나도 앱 기능은 막지 않는다.
                        inFlight = false
                        Log.w(TAG, "Consent info handling failed", t)
                        applyUpdateFailed(consentInfo)
                    }
                },
                { requestError ->
                    inFlight = false
                    // 실패(네트워크 오류 등)는 다음 실행·재생성 때 다시 시도할 수 있게 남겨 둔다.
                    gatheringAttempted = false
                    Log.w(TAG, "Consent info update failed: ${requestError.errorCode} ${requestError.message}")
                    // 실패해도 앱 기능은 막지 않는다. SDK가 보관한 이전 세션 상태와 직전 privacyOptionsRequired를 유지한다.
                    applyUpdateFailed(consentInfo)
                }
            )
        } catch (t: Throwable) {
            // 오프라인·SDK 예외 등으로 UMP 호출 자체가 실패해도 앱 기능은 막지 않는다.
            inFlight = false
            gatheringAttempted = false
            Log.w(TAG, "Consent gather failed", t)
            val stored = try {
                info?.canRequestAds() ?: false
            } catch (inner: Throwable) {
                Log.w(TAG, "Stored consent state read failed", inner)
                false
            }
            applyState(
                ConsentPolicy.onConsentInfoUpdateFailed(
                    storedCanRequestAds = stored,
                    previousState = _state.value
                )
            )
        }
    }

    /** 갱신 실패 폴백 — SDK가 보관한 이전 세션 동의와 직전 privacyOptionsRequired를 유지한다. */
    private fun applyUpdateFailed(info: ConsentInformation?) {
        val stored = try {
            info?.canRequestAds() ?: false
        } catch (t: Throwable) {
            Log.w(TAG, "Stored consent state read failed", t)
            false
        }
        applyState(
            ConsentPolicy.onConsentInfoUpdateFailed(
                storedCanRequestAds = stored,
                previousState = _state.value
            )
        )
    }

    /**
     * 설정의 '개인정보 보호 설정' — `privacyOptionsRequired == true`일 때만 호출한다.
     * 양식이 닫히면 동의 상태를 다시 읽어 광고 허용 여부와 항목 표시를 갱신한다.
     * [onDismissed]에는 실패 시 오류 메시지, 성공 시 null이 온다.
     */
    fun showPrivacyOptionsForm(activity: Activity, onDismissed: (String?) -> Unit = {}) {
        appContext = activity.applicationContext
        UserMessagingPlatform.showPrivacyOptionsForm(activity) { formError ->
            val info = consentInformation(activity)
            applyState(
                ConsentPolicy.onConsentInfoUpdated(
                    canRequestAds = info.canRequestAds(),
                    requirement = info.privacyRequirement()
                )
            )
            onDismissed(formError?.message)
        }
    }

    private fun applyState(newState: ConsentUiState) {
        _state.value = newState
        _privacyOptionsRequired.value = newState.privacyOptionsRequired
        maybeInitializeAds()
        // 레이스 방지: MobileAds 초기화 호출이 끝난 뒤에 광고 요청 허용을 발행한다.
        _canRequestAds.value = ConsentPolicy.shouldRequestAds(newState)
    }

    private fun maybeInitializeAds() {
        val context = appContext ?: return
        if (!ConsentPolicy.shouldInitializeAds(_state.value, adsInitialized)) return
        synchronized(initLock) {
            if (adsInitialized) return
            if (!ConsentPolicy.shouldInitializeAds(_state.value, alreadyInitialized = false)) return
            try {
                MobileAds.initialize(context)
                adsInitialized = true
            } catch (t: Throwable) {
                // 초기화 실패는 다음 상태 갱신 때 다시 시도한다. 앱 기능에는 영향 없다.
                Log.w(TAG, "MobileAds.initialize failed", t)
            }
        }
    }

    private fun ConsentInformation.privacyRequirement(): PrivacyOptionsRequirement = when (privacyOptionsRequirementStatus) {
        ConsentInformation.PrivacyOptionsRequirementStatus.REQUIRED -> PrivacyOptionsRequirement.REQUIRED
        ConsentInformation.PrivacyOptionsRequirementStatus.NOT_REQUIRED -> PrivacyOptionsRequirement.NOT_REQUIRED
        else -> PrivacyOptionsRequirement.UNKNOWN
    }
}

/** Compose의 LocalContext(Activity가 아닐 수 있는 ContextWrapper)에서 현재 Activity를 찾는다. */
tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
