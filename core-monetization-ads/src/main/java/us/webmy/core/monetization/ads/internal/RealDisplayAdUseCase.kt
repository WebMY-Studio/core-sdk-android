package us.webmy.core.monetization.ads.internal

import android.widget.FrameLayout
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import us.webmy.core.SdkError
import us.webmy.core.internal.SdkErrors
import us.webmy.core.internal.sdkScope
import us.webmy.core.monetization.ads.AdsManager
import us.webmy.core.monetization.ads.DisplayAdUseCase
import us.webmy.core.monetization.ads.InterstitialThrottleConfig
import us.webmy.core.monetization.ads.RewardResult
import us.webmy.core.monetization.billing.PremiumUseCase
import us.webmy.core.monetization.billing.isPremium
import us.webmy.core.util.suspendRunCatching
import java.util.concurrent.atomic.AtomicLong

internal class RealDisplayAdUseCase(
    private val adsManager: AdsManager,
    private val premiumUseCase: PremiumUseCase,
    private val throttleConfigProvider: suspend () -> InterstitialThrottleConfig,
) : DisplayAdUseCase {

    private val scope = sdkScope(Dispatchers.Main.immediate)
    private val interCount = AtomicLong(0L)

    @Volatile
    private var throttleConfig: InterstitialThrottleConfig? = null

    override fun showBanner(container: FrameLayout) {
        scope.launch {
            if (premiumUseCase.isPremium()) {
                adsManager.hideBanner(container)
            } else {
                adsManager.showBanner(container)
            }
        }
    }

    override fun hideBanner(container: FrameLayout) {
        adsManager.hideBanner(container)
    }

    override fun showInterstitial(source: String?) {
        scope.launch {
            if (premiumUseCase.isPremium()) return@launch
            val cfg = throttleConfig ?: loadThrottleConfig() ?: InterstitialThrottleConfig.Default
            val count = interCount.incrementAndGet()
            if (count < cfg.firstSkipAdsAmount) return@launch
            val offset = count - cfg.firstSkipAdsAmount
            if (offset % cfg.skipAdsAmount == 0L) {
                adsManager.showInter(source = source)
            }
        }
    }

    /**
     * The first successful result is kept for the process lifetime. On failure this call uses
     * the default config and the next call asks the provider again.
     */
    private suspend fun loadThrottleConfig(): InterstitialThrottleConfig? =
        suspendRunCatching { throttleConfigProvider() }
            .onSuccess { throttleConfig = it }
            .onFailure { SdkErrors.report(SdkError.Ads.ThrottleConfigFailed(it)) }
            .getOrNull()

    override suspend fun showReward(placement: String?, source: String?): RewardResult {
        if (premiumUseCase.isPremium()) return RewardResult.Premium
        return adsManager.showReward(source = source, placement = placement)
    }

    override fun rewardReady(placement: String?): StateFlow<Boolean> = adsManager.rewardReady(placement)
}
