package us.webmy.core.monetization.ads

import us.webmy.core.WebMY
import us.webmy.core.internal.di.InitSteps
import us.webmy.core.internal.di.ServiceRegistry
import us.webmy.core.internal.util.isHostDebuggable
import us.webmy.core.monetization.ads.DisplayAdUseCase
import us.webmy.core.monetization.ads.InterstitialThrottleConfig
import us.webmy.core.monetization.ads.internal.registerAdsServices
import us.webmy.core.monetization.ads.AdsManager
import us.webmy.core.monetization.billing.PremiumUseCase

private const val ADS_NOT_INITIALIZED =
    "WebMY: Ads are not initialized. Call WebMY.initAds(...) first."

val WebMY.ads: AdsManager
    get() = ServiceRegistry.resolve(missingMessage = ADS_NOT_INITIALIZED)

val WebMY.displayAd: DisplayAdUseCase
    get() = ServiceRegistry.resolve(missingMessage = ADS_NOT_INITIALIZED)

/**
 * Registers the ads services. Appodeal itself starts on [AdsManager.init]: call
 * `WebMY.ads.init()` once after this function.
 *
 * @param testMode Appodeal test ads. Defaults to whether the app is debuggable, which is true
 * for the debug build type.
 *
 * Thread-safe. Repeated calls log a warning and do nothing.
 */
fun WebMY.initAds(
    appodealKey: String,
    testMode: Boolean = application.isHostDebuggable(),
    throttleConfigProvider: suspend () -> InterstitialThrottleConfig = { InterstitialThrottleConfig.Default },
) {
    InitSteps.runOnce("initAds") {
        check(ServiceRegistry.isRegistered(PremiumUseCase::class)) {
            "WebMY.initAds requires billing. Call WebMY.initBilling(...) before WebMY.initAds(...)."
        }
        registerAdsServices(application, appodealKey, testMode, throttleConfigProvider)
    }
}
