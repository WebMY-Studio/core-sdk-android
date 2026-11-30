package us.webmy.core.monetization.ads

import android.widget.FrameLayout
import kotlinx.coroutines.flow.StateFlow

class InterstitialThrottleConfig(
    val firstSkipAdsAmount: Long,
    val skipAdsAmount: Long,
) {
    init {
        require(firstSkipAdsAmount >= 0) { "firstSkipAdsAmount must be >= 0, was $firstSkipAdsAmount" }
        require(skipAdsAmount >= 1) { "skipAdsAmount must be >= 1, was $skipAdsAmount" }
    }

    companion object {
        val Default = InterstitialThrottleConfig(firstSkipAdsAmount = 1, skipAdsAmount = 1)
    }
}

/** What happened to a rewarded ad. The SDK never grants anything: the app decides by the result. */
sealed interface RewardResult {
    /** Watched to the end: grant the reward. */
    data object Rewarded : RewardResult

    /** Closed before the end: no reward. */
    data object NotFinished : RewardResult

    /**
     * No ad was shown: none loaded (offline, no fill), another rewarded ad is on screen, no
     * resumed Activity, or Appodeal failed to show it. No reward; tell the user to try later.
     */
    data object Unavailable : RewardResult

    /** The user is premium, so no ad was shown. Grant the reward or hide the button for premium users. */
    data object Premium : RewardResult
}

interface DisplayAdUseCase {

    fun showBanner(container: FrameLayout)

    fun hideBanner(container: FrameLayout)

    fun showInterstitial(source: String? = null)

    /**
     * Shows a rewarded ad and suspends until it is closed. Cancelling the calling coroutine
     * (e.g. the ViewModel is cleared) drops the result; the ad itself stays on screen.
     */
    suspend fun showReward(placement: String? = null, source: String? = null): RewardResult

    /**
     * Whether a rewarded ad for [placement] can be shown now; false while offline or before an
     * ad is loaded. Collect it to show or enable the "watch ad" button. Updates when Appodeal
     * loads, shows, closes or expires a rewarded ad.
     */
    fun rewardReady(placement: String? = null): StateFlow<Boolean>
}
