package us.webmy.core.monetization.ads.internal

import android.app.Activity
import android.app.Application
import android.util.Log
import android.widget.FrameLayout
import androidx.core.view.isVisible
import com.appodeal.ads.Appodeal
import com.appodeal.ads.BannerCallbacks
import com.appodeal.ads.InterstitialCallbacks
import com.appodeal.ads.RewardedVideoCallbacks
import com.appodeal.ads.initializing.ApdInitializationCallback
import com.appodeal.ads.initializing.ApdInitializationError
import com.appodeal.ads.revenue.AdRevenueCallbacks
import com.appodeal.ads.revenue.RevenueInfo
import com.appodeal.consent.ConsentInfoUpdateCallback
import com.appodeal.consent.ConsentManager
import com.appodeal.consent.ConsentManagerError
import com.appodeal.consent.ConsentStatus
import com.appodeal.consent.ConsentUpdateRequestParameters
import com.google.firebase.analytics.FirebaseAnalytics
import com.google.firebase.analytics.logEvent
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import us.webmy.core.SdkError
import us.webmy.core.analytics.AnalyticsManager
import us.webmy.core.internal.SdkErrors
import us.webmy.core.internal.util.dpToPx
import us.webmy.core.internal.sdkScope
import us.webmy.core.monetization.ads.AdsManager
import us.webmy.core.monetization.ads.RewardResult
import us.webmy.core.util.ActivityProvider

internal class RealAdsManager(
    private val key: String,
    private val testMode: Boolean,
    private val application: Application,
    private val activityProvider: ActivityProvider,
    private val analyticsManager: AnalyticsManager,
    private val firebaseAnalytics: FirebaseAnalytics,
) : AdsManager, AdRevenueCallbacks, ApdInitializationCallback {

    companion object {
        private const val DEFAULT_PLACEMENT = "default"
        private const val TAG = "AdsManager"
    }

    private val scope = sdkScope(Dispatchers.Main.immediate)

    /** The `showReward` call waiting for the rewarded ad on screen to close; touched on the main thread only. */
    private var waitingReward: CompletableDeferred<RewardResult>? = null

    /** Bumped on every rewarded-ad callback, so [rewardReady] asks Appodeal again. */
    private val rewardedAdChanges = MutableStateFlow(0L)

    private val adTypes = Appodeal.INTERSTITIAL or Appodeal.REWARDED_VIDEO or Appodeal.BANNER_VIEW

    private val appodealStarter = AppodealStarter(
        loadConsentStatus = ::loadConsentStatus,
        initializeAppodeal = ::initializeAppodeal,
        reportStartFailure = ::reportStartFailure,
    )

    override suspend fun init(canShowConsentForm: Boolean): Boolean =
        withContext(Dispatchers.Main.immediate) { appodealStarter.start(canShowConsentForm) }

    private fun initializeAppodeal() {
        Appodeal.setTesting(testMode = testMode)
        Appodeal.initialize(
            context = application,
            appKey = key,
            adTypes = adTypes,
            callback = this
        )
        Appodeal.setAdRevenueCallbacks(this)

        setBannerCallbacks()
        setInterstitialCallbacks()
        setRewardedVideoCallbacks()
    }

    /**
     * Asks Appodeal and Google whether the consent form is needed, without showing it. They keep the
     * user's answer between launches, but the status is known only after this request.
     */
    private suspend fun loadConsentStatus(): ConsentStatus {
        val activity = activityProvider.resumed.filterNotNull().first()
        val requestFinished = CompletableDeferred<Unit>()
        ConsentManager.requestConsentInfoUpdate(
            // The same values Appodeal sends when it makes this request while starting
            parameters = ConsentUpdateRequestParameters(
                activity = activity,
                key = key,
                tagForUnderAgeOfConsent = false,
                sdk = "appodeal",
                sdkVersion = Appodeal.getVersion(),
            ),
            callback = object : ConsentInfoUpdateCallback {
                override fun onUpdated() {
                    requestFinished.complete(Unit)
                }

                override fun onFailed(error: ConsentManagerError) {
                    Log.w(TAG, "consent status not loaded: ${error.message}")
                    requestFinished.complete(Unit)
                }
            },
        )
        requestFinished.await()
        return ConsentManager.status
    }

    override fun onAdRevenueReceive(revenueInfo: RevenueInfo) {
        firebaseAnalytics.logEvent(FirebaseAnalytics.Event.AD_IMPRESSION) {
            param(FirebaseAnalytics.Param.AD_PLATFORM, revenueInfo.platform)
            param(FirebaseAnalytics.Param.SOURCE, revenueInfo.networkName)
            param(FirebaseAnalytics.Param.AD_FORMAT, revenueInfo.adTypeString)
            param(FirebaseAnalytics.Param.AD_UNIT_NAME, revenueInfo.adUnitName)
            param(FirebaseAnalytics.Param.CURRENCY, revenueInfo.currency)
            param(FirebaseAnalytics.Param.VALUE, revenueInfo.revenue)
        }
    }

    override fun onInitializationFinished(errors: List<ApdInitializationError>?) {
        errors.orEmpty().forEachIndexed { index, error ->
            Log.w(TAG, "init error #$index: ${error.message}")
        }
        onRewardedAdChanged()
        appodealStarter.onInitializationFinished(errors.orEmpty())
    }

    private fun reportStartFailure(errors: List<ApdInitializationError>) {
        val messages = errors.map { it.message }
        analyticsManager.logEvent(
            "ad_initialization_error",
            messages.withIndex().associate { (index, message) -> "error_$index" to message },
        )
        SdkErrors.report(SdkError.Ads.InitializationFailed(messages))
    }

    override fun showBanner(container: FrameLayout): Boolean {
        val activity = currentActivityOrNull() ?: return false
        val adView = Appodeal.getBannerView(container.context)
        container.addView(adView)
        container.setPadding(0, 0, 0, 16.dpToPx())

        val isShown = Appodeal.show(activity, Appodeal.BANNER_VIEW)
        container.isVisible = isShown
        return isShown
    }

    override fun hideBanner(container: FrameLayout) {
        container.isVisible = false
        val activity = currentActivityOrNull() ?: return
        Appodeal.hide(activity, Appodeal.BANNER_VIEW)
    }

    override suspend fun showReward(source: String?, placement: String?): RewardResult =
        withContext(Dispatchers.Main.immediate) {
            val waiting = startReward(source, placement) ?: return@withContext RewardResult.Unavailable
            try {
                waiting.await()
            } finally {
                if (waitingReward === waiting) waitingReward = null
            }
        }

    /** Shows the ad; null if it was not shown. Runs on the main thread. */
    private fun startReward(source: String?, placement: String?): CompletableDeferred<RewardResult>? {
        if (waitingReward != null) {
            Log.w(TAG, "a rewarded ad is already on screen")
            return null
        }
        val activity = currentActivityOrNull() ?: return null
        val placementName = placement ?: DEFAULT_PLACEMENT

        val canShow = Appodeal.canShow(Appodeal.REWARDED_VIDEO, placementName)
        // Set before show(), so a callback that arrives right away finds it
        val waiting = CompletableDeferred<RewardResult>()
        waitingReward = waiting
        val isShown = canShow && Appodeal.show(activity, Appodeal.REWARDED_VIDEO, placementName)

        sendAnalytics(
            canShow = canShow,
            isShown = isShown,
            adType = Appodeal.REWARDED_VIDEO,
            source = source
        )
        if (!isShown) {
            waitingReward = null
            return null
        }
        return waiting
    }

    private fun finishReward(result: RewardResult) {
        waitingReward?.complete(result)
        waitingReward = null
    }

    override fun rewardReady(placement: String?): StateFlow<Boolean> {
        val placementName = placement ?: DEFAULT_PLACEMENT
        return rewardedAdChanges
            .map { Appodeal.canShow(Appodeal.REWARDED_VIDEO, placementName) }
            .stateIn(
                scope = scope,
                started = SharingStarted.WhileSubscribed(),
                initialValue = Appodeal.canShow(Appodeal.REWARDED_VIDEO, placementName),
            )
    }

    private fun onRewardedAdChanged() {
        rewardedAdChanges.update { it + 1 }
    }

    override fun showInter(source: String?) {
        val activity = currentActivityOrNull() ?: return
        val canShow = Appodeal.canShow(Appodeal.INTERSTITIAL)
        val isShown = if (canShow) {
            Appodeal.show(activity, Appodeal.INTERSTITIAL)
        } else {
            false
        }

        sendAnalytics(
            canShow = canShow,
            isShown = isShown,
            adType = Appodeal.INTERSTITIAL,
            source = source
        )
    }

    override fun destroy() {
        Appodeal.destroy(adTypes)
    }

    private fun currentActivityOrNull(): Activity? {
        val a = activityProvider.current
        if (a == null) Log.w(TAG, "no foreground Activity — ad call skipped")
        return a
    }

    private fun setInterstitialCallbacks() {
        Appodeal.setInterstitialCallbacks(object : InterstitialCallbacks {
            override fun onInterstitialLoaded(isPrecache: Boolean) {
                Log.d(TAG, "interstitial loaded (precache=$isPrecache)")
            }

            override fun onInterstitialFailedToLoad() {
                Log.w(TAG, "interstitial failed to load")
                analyticsManager.logEvent("ad_load_failed", mapOf("type" to "inter"))
            }

            override fun onInterstitialShown() {
                Log.d(TAG, "interstitial shown")
            }

            override fun onInterstitialShowFailed() {
                Log.w(TAG, "interstitial show failed")
                analyticsManager.logEvent("ad_show_failed", mapOf("type" to "inter"))
                SdkErrors.report(SdkError.Ads.ShowFailed("inter"))
            }

            override fun onInterstitialClicked() {
                analyticsManager.logEvent("ad_clicked", mapOf("type" to "inter"))
            }

            override fun onInterstitialClosed() {
                Log.d(TAG, "interstitial closed")
            }

            override fun onInterstitialExpired() {
                Log.w(TAG, "interstitial expired")
            }
        })
    }

    private fun setBannerCallbacks() {
        Appodeal.setBannerCallbacks(object : BannerCallbacks {
            override fun onBannerLoaded(height: Int, isPrecache: Boolean) {
                Log.d(TAG, "banner loaded height=$height precache=$isPrecache")
            }

            override fun onBannerFailedToLoad() {
                Log.w(TAG, "banner failed to load")
                analyticsManager.logEvent("ad_load_failed", mapOf("type" to "banner"))
            }

            override fun onBannerShown() {
                Log.d(TAG, "banner shown")
            }

            override fun onBannerShowFailed() {
                Log.w(TAG, "banner show failed")
                analyticsManager.logEvent("ad_show_failed", mapOf("type" to "banner"))
                SdkErrors.report(SdkError.Ads.ShowFailed("banner"))
            }

            override fun onBannerClicked() {
                analyticsManager.logEvent("ad_clicked", mapOf("type" to "banner"))
            }

            override fun onBannerExpired() {
                Log.w(TAG, "banner expired")
            }
        })
    }

    private fun setRewardedVideoCallbacks() {
        Appodeal.setRewardedVideoCallbacks(object : RewardedVideoCallbacks {
            override fun onRewardedVideoLoaded(isPrecache: Boolean) {
                Log.d(TAG, "reward loaded precache=$isPrecache")
                onRewardedAdChanged()
            }

            override fun onRewardedVideoFailedToLoad() {
                Log.w(TAG, "reward failed to load")
                analyticsManager.logEvent("ad_load_failed", mapOf("type" to "reward"))
                onRewardedAdChanged()
            }

            override fun onRewardedVideoShown() {
                Log.d(TAG, "reward shown")
                onRewardedAdChanged()
            }

            override fun onRewardedVideoShowFailed() {
                Log.w(TAG, "reward show failed")
                analyticsManager.logEvent("ad_show_failed", mapOf("type" to "reward"))
                SdkErrors.report(SdkError.Ads.ShowFailed("reward"))
                finishReward(RewardResult.Unavailable)
                onRewardedAdChanged()
            }

            override fun onRewardedVideoFinished(amount: Double, currency: String) {
                Log.d(TAG, "reward finished amount=$amount $currency")
                analyticsManager.logEvent(
                    "ad_reward_finished",
                    mapOf("amount" to amount, "currency" to currency)
                )
            }

            override fun onRewardedVideoClosed(finished: Boolean) {
                finishReward(if (finished) RewardResult.Rewarded else RewardResult.NotFinished)
                onRewardedAdChanged()
            }

            override fun onRewardedVideoExpired() {
                Log.w(TAG, "reward expired")
                onRewardedAdChanged()
            }

            override fun onRewardedVideoClicked() {
                analyticsManager.logEvent("ad_clicked", mapOf("type" to "reward"))
            }
        })
    }

    private fun sendAnalytics(canShow: Boolean, isShown: Boolean, adType: Int, source: String?) {
        val error = when {
            !canShow -> "cant_show"
            !isShown -> "not_shown"
            else -> null
        }

        val analyticsAdType = when (adType) {
            Appodeal.INTERSTITIAL -> "inter"
            Appodeal.REWARDED_VIDEO -> "reward"
            else -> null
        }

        val props = mutableMapOf(
            "placement" to source,
            "type" to analyticsAdType
        )
        if (error == null) {
            analyticsManager.logEvent("ad_shown", props)
        } else {
            props["error"] = error
            analyticsManager.logEvent("ad_error", props)
        }
    }
}
