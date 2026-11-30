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

    /** Starts Appodeal. Call once after `WebMY.initAds`. */
    fun init()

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
