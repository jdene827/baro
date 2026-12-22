package com.example.baro

import android.app.Activity
import android.content.Context
import com.google.android.play.core.review.ReviewManagerFactory

/**
 * Google Play 인앱 리뷰를 "조용히" 최대 1회 요청한다.
 *
 * 조건을 모두 만족할 때만 호출한다:
 *  - 설치(또는 첫 실행) 후 3일 이상 경과
 *  - 플로팅 버튼 사용 10회 이상
 *  - 이전에 리뷰를 한 번도 요청하지 않음
 *  - 보상형 광고가 닫힌 뒤 10분이 지남
 *
 * 리뷰를 유도하는 별도 팝업·토스트·설문은 표시하지 않는다(Play 정책).
 */
object InAppReviewManager {
    private const val MIN_INSTALL_DAYS = 3L
    private const val MIN_FLOATING_USES = 10
    private const val AD_QUIET_MILLIS = 10L * 60 * 1000 // 보상형 광고가 닫힌 뒤 10분 동안은 요청하지 않음
    private const val DAY_MILLIS = 24L * 60 * 60 * 1000

    fun maybeRequestReview(activity: Activity) {
        runCatching {
            if (activity.isFinishing || activity.isDestroyed) return
            val context = activity.applicationContext
            if (AppPrefs.isReviewPromptShown(context)) return
            if (AppPrefs.getFloatingUseCount(context) < MIN_FLOATING_USES) return

            val now = System.currentTimeMillis()
            val firstOpen = AppPrefs.ensureReviewFirstOpenTime(context)
            val installedAt = firstInstallTime(context)
            val baseline = listOf(installedAt, firstOpen).filter { it > 0L }.minOrNull() ?: return
            if (now - baseline < MIN_INSTALL_DAYS * DAY_MILLIS) return

            val lastAd = AppPrefs.getReviewLastAdTime(context)
            if (lastAd > 0L && now - lastAd < AD_QUIET_MILLIS) return

            // 호출 전에 먼저 기록해 평생 1회만 요청되게 한다.
            AppPrefs.setReviewPromptShown(context, true)

            val manager = ReviewManagerFactory.create(activity)
            manager.requestReviewFlow().addOnCompleteListener { task ->
                if (!task.isSuccessful) return@addOnCompleteListener
                runCatching { manager.launchReviewFlow(activity, task.result) }
            }
        }
        // 실패(스토어 미설치 기기·내부 테스트 빌드 등)는 조용히 무시 — 토스트/다이얼로그 없음
    }

    @Suppress("DEPRECATION")
    private fun firstInstallTime(context: Context): Long =
        runCatching { context.packageManager.getPackageInfo(context.packageName, 0).firstInstallTime }.getOrDefault(0L)
}
