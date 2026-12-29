package us.webmy.core.monetization.ads

import android.widget.FrameLayout
import kotlinx.coroutines.flow.StateFlow
import us.webmy.core.util.ActivityProvider

/**
 * Wraps Appodeal SDK with analytics + logging on all callbacks. Does not check premium:
 * use [DisplayAdUseCase] for that.
 *
 * Activity is pulled from [ActivityProvider]; callers (composables, ViewModels,
 * [DisplayAdUseCase][us.webmy.core.monetization.ads.DisplayAdUseCase]) do not pass it.
 */
interface AdsManager {

    /**
     * Starts Appodeal and returns whether it started. Call it after `WebMY.initAds`: on every app
     * start with [canShowConsentForm] = `false`, and with `true` when the user taps a "watch ad" button.
     *
     * Appodeal opens the consent form while starting if the user has to answer it (EEA, UK,
     * Switzerland) and has not done so yet. With [canShowConsentForm] = `false` Appodeal starts only
     * when no form is needed; otherwise, or if the consent status could not be loaded (offline),
     * nothing starts and the result is `false`. With `true` the form can appear, and the call
     * returns after it is closed. Any answer in the form, a refusal too, counts as started.
     *
     * Can be called many times: Appodeal starts once per process, later calls wait for that start
     * or return its result. With `true`, `false` means Appodeal failed to start, and it does not
     * try again until the app restarts.
     *
     * Offline Appodeal waits for the network without a limit, and this call with it, so check the
     * network before passing `true`. Cancelling the call does not stop the start.
     */
    suspend fun init(canShowConsentForm: Boolean): Boolean

    fun showBanner(container: FrameLayout): Boolean

    fun hideBanner(container: FrameLayout)

    /** Never returns [RewardResult.Premium]; see [DisplayAdUseCase.showReward]. */
    suspend fun showReward(
        source: String? = null,
        placement: String? = null,
    ): RewardResult

    /** See [DisplayAdUseCase.rewardReady]. */
    fun rewardReady(placement: String? = null): StateFlow<Boolean>

    fun showInter(source: String? = null)

    fun destroy()
}
