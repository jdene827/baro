package com.example.baro

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * UMP 동의 상태·개인정보 옵션 표시 조건 단위 테스트.
 * 실제 SDK 호출 없이 ConsentPolicy(순수 규칙)만 검증한다.
 */
class ConsentPolicyTest {

    @Test
    fun initialStateBlocksAdsAndHidesPrivacyOptions() {
        val state = ConsentUiState()

        assertFalse(state.canRequestAds)
        assertFalse(state.privacyOptionsRequired)
        assertFalse(state.gatheringFinished)
        assertFalse(ConsentPolicy.shouldRequestAds(state))
        assertFalse(ConsentPolicy.shouldInitializeAds(state, alreadyInitialized = false))
    }

    @Test
    fun privacyOptionsAreShownOnlyWhenRequirementIsRequired() {
        assertTrue(ConsentPolicy.shouldShowPrivacyOptions(PrivacyOptionsRequirement.REQUIRED))
        assertFalse(ConsentPolicy.shouldShowPrivacyOptions(PrivacyOptionsRequirement.NOT_REQUIRED))
        assertFalse(ConsentPolicy.shouldShowPrivacyOptions(PrivacyOptionsRequirement.UNKNOWN))
    }

    @Test
    fun koreaLikeRegionAllowsAdsImmediatelyWithoutPrivacyOptions() {
        // 비대상 지역(한국·미국 등): 정보 갱신이 성공하면 canRequestAds=true, 개인정보 옵션 항목은 숨김.
        val state = ConsentPolicy.onConsentInfoUpdated(
            canRequestAds = true,
            requirement = PrivacyOptionsRequirement.NOT_REQUIRED
        )

        assertTrue(state.canRequestAds)
        assertTrue(state.gatheringFinished)
        assertFalse(state.privacyOptionsRequired)
        assertTrue(ConsentPolicy.shouldRequestAds(state))
        assertTrue(ConsentPolicy.shouldInitializeAds(state, alreadyInitialized = false))
    }

    @Test
    fun eeaFirstLaunchBlocksAdsUntilConsentIsDecided() {
        // EEA·영국·스위스 첫 실행: 양식이 뜨기 전에는 광고를 요청하지 않고, 개인정보 옵션 항목은 보인다.
        val state = ConsentPolicy.onConsentInfoUpdated(
            canRequestAds = false,
            requirement = PrivacyOptionsRequirement.REQUIRED
        )

        assertFalse(state.canRequestAds)
        assertTrue(state.gatheringFinished)
        assertTrue(state.privacyOptionsRequired)
        assertFalse(ConsentPolicy.shouldRequestAds(state))
        assertFalse(ConsentPolicy.shouldInitializeAds(state, alreadyInitialized = false))
    }

    @Test
    fun eeaConsentGrantedAllowsAdsAndShowsPrivacyOptions() {
        val state = ConsentPolicy.onConsentInfoUpdated(
            canRequestAds = true,
            requirement = PrivacyOptionsRequirement.REQUIRED
        )

        assertTrue(state.canRequestAds)
        assertTrue(state.privacyOptionsRequired)
        assertTrue(ConsentPolicy.shouldRequestAds(state))
        assertTrue(ConsentPolicy.shouldInitializeAds(state, alreadyInitialized = false))
    }

    @Test
    fun eeaConsentRefusedBlocksAdsButDoesNotBlockApp() {
        // 사용자가 거부해도 동의 절차는 끝난 상태 — 광고만 요청하지 않고 앱 기능은 그대로 동작한다.
        val state = ConsentPolicy.onConsentInfoUpdated(
            canRequestAds = false,
            requirement = PrivacyOptionsRequirement.REQUIRED
        )

        assertFalse(state.canRequestAds)
        assertTrue(state.gatheringFinished)
        assertTrue(state.privacyOptionsRequired)
        assertFalse(ConsentPolicy.shouldRequestAds(state))
        assertFalse(ConsentPolicy.shouldInitializeAds(state, alreadyInitialized = false))
    }

    @Test
    fun returningUserWithStoredConsentCanRequestAdsRightAfterUpdate() {
        val state = ConsentPolicy.onConsentInfoUpdated(
            canRequestAds = true,
            requirement = PrivacyOptionsRequirement.REQUIRED
        )

        assertTrue(ConsentPolicy.shouldRequestAds(state))
        assertTrue(ConsentPolicy.shouldInitializeAds(state, alreadyInitialized = false))
        // AD_ID 등 민감한 기능은 아니지만, 이미 초기화한 뒤에는 다시 initialize 하지 않는다.
        assertFalse(ConsentPolicy.shouldInitializeAds(state, alreadyInitialized = true))
    }

    @Test
    fun networkFailureFirstLaunchFallsBackWithoutBlockingAndHidesPrivacyOptions() {
        // 갱신 실패 + 저장된 동의 없음: 이번 실행에서는 광고를 요청하지 않지만 앱은 그대로 동작한다.
        val state = ConsentPolicy.onConsentInfoUpdateFailed(storedCanRequestAds = false)

        assertFalse(state.canRequestAds)
        assertFalse(state.privacyOptionsRequired)
        assertTrue(state.gatheringFinished)
        assertFalse(ConsentPolicy.shouldRequestAds(state))
        assertFalse(ConsentPolicy.shouldInitializeAds(state, alreadyInitialized = false))
    }

    @Test
    fun networkFailureKeepsPreviousSessionConsentWhenStored() {
        // 갱신 실패해도 SDK가 보관한 이전 세션 동의가 있으면 그 상태를 따른다.
        val state = ConsentPolicy.onConsentInfoUpdateFailed(storedCanRequestAds = true)

        assertTrue(state.canRequestAds)
        assertFalse(state.privacyOptionsRequired)
        assertTrue(state.gatheringFinished)
        assertTrue(ConsentPolicy.shouldRequestAds(state))
        assertTrue(ConsentPolicy.shouldInitializeAds(state, alreadyInitialized = false))
    }

    @Test
    fun networkFailureKeepsPreviousPrivacyOptionsRequiredState() {
        // 직전 상태가 REQUIRED(개인정보 옵션 진입점 노출)였다면 갱신 실패가 그 값을 false로 덮어쓰지 않는다.
        val previous = ConsentPolicy.onConsentInfoUpdated(
            canRequestAds = true,
            requirement = PrivacyOptionsRequirement.REQUIRED
        )

        val state = ConsentPolicy.onConsentInfoUpdateFailed(
            storedCanRequestAds = true,
            previousState = previous
        )

        assertTrue(state.canRequestAds)
        assertTrue(state.privacyOptionsRequired)
        assertTrue(state.gatheringFinished)
        assertTrue(ConsentPolicy.shouldRequestAds(state))
    }

    @Test
    fun networkFailureDoesNotTurnShownPrivacyOptionsOffWhenStoredConsentBlocked() {
        // 거부 등으로 광고가 막힌 REQUIRED 지역에서도 실패 시 진입점은 그대로 유지된다.
        val previous = ConsentPolicy.onConsentInfoUpdated(
            canRequestAds = false,
            requirement = PrivacyOptionsRequirement.REQUIRED
        )

        val state = ConsentPolicy.onConsentInfoUpdateFailed(
            storedCanRequestAds = false,
            previousState = previous
        )

        assertFalse(state.canRequestAds)
        assertTrue(state.privacyOptionsRequired)
        assertTrue(state.gatheringFinished)
        assertFalse(ConsentPolicy.shouldRequestAds(state))
    }

    @Test
    fun networkFailureBeforeAnySuccessKeepsPrivacyOptionsHidden() {
        // 첫 실행에서 성공한 적이 없으면 직전 상태는 기본값(false)이라 진입점을 숨긴다.
        val state = ConsentPolicy.onConsentInfoUpdateFailed(
            storedCanRequestAds = false,
            previousState = ConsentUiState()
        )

        assertFalse(state.canRequestAds)
        assertFalse(state.privacyOptionsRequired)
        assertTrue(state.gatheringFinished)
    }

    @Test
    fun initializeIsCalledOnlyOnceEvenWhenStateUpdatesRepeat() {
        val allowed = ConsentPolicy.onConsentInfoUpdated(
            canRequestAds = true,
            requirement = PrivacyOptionsRequirement.NOT_REQUIRED
        )

        assertTrue(ConsentPolicy.shouldInitializeAds(allowed, alreadyInitialized = false))
        assertFalse(ConsentPolicy.shouldInitializeAds(allowed, alreadyInitialized = true))

        val blocked = ConsentPolicy.onConsentInfoUpdated(
            canRequestAds = false,
            requirement = PrivacyOptionsRequirement.REQUIRED
        )
        assertFalse(ConsentPolicy.shouldInitializeAds(blocked, alreadyInitialized = false))
    }

    @Test
    fun withdrawingConsentFromPrivacyOptionsStopsAdRequestsButKeepsEntryPoint() {
        // 개인정보 옵션 양식에서 동의를 철회하면 광고 요청은 멈추고, 진입점은 REQUIRED라 계속 보인다.
        val afterWithdraw = ConsentPolicy.onConsentInfoUpdated(
            canRequestAds = false,
            requirement = PrivacyOptionsRequirement.REQUIRED
        )

        assertFalse(ConsentPolicy.shouldRequestAds(afterWithdraw))
        assertTrue(afterWithdraw.privacyOptionsRequired)
        assertEquals(
            ConsentUiState(canRequestAds = false, privacyOptionsRequired = true, gatheringFinished = true),
            afterWithdraw
        )
    }
}
