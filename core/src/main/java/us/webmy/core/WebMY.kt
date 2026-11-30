package us.webmy.core

import android.app.Application
import androidx.annotation.VisibleForTesting
import okhttp3.OkHttpClient
import us.webmy.core.network.NetworkApiCreator
import us.webmy.core.internal.InternalWebmyApi
import us.webmy.core.internal.SdkErrors
import us.webmy.core.internal.di.InitSteps
import us.webmy.core.internal.di.ServiceRegistry
import us.webmy.core.internal.di.registerCoreServices
import us.webmy.core.analytics.AnalyticsManager
import us.webmy.core.biometrics.BiometricsService
import us.webmy.core.prefs.Preferences
import us.webmy.core.remoteconfig.RemoteConfigManager
import us.webmy.core.sharing.SharingManager
import us.webmy.core.prefs.OnboardingShownPreferences
import us.webmy.core.theme.WebmyThemeController
import us.webmy.core.navigation.Router
import us.webmy.core.util.ActivityProvider

object WebMY {

    @Volatile
    private var _application: Application? = null

    val application: Application
        get() = _application ?: error("WebMY.init(...) not called")

    /** Thread-safe. Repeated calls log a warning and do nothing. */
    fun init(config: WebMYConfig) {
        InitSteps.runOnce("init") {
            SdkErrors.setHandler(config.onError)
            registerCoreServices(config)
            _application = config.application
        }
    }

    /** Forgets every init step and registered service, so a test can call `init` again. */
    @VisibleForTesting
    @InternalWebmyApi
    fun resetForTests() {
        InitSteps.reset()
        ServiceRegistry.clear()
        SdkErrors.resetHandler()
        _application = null
    }

    val analytics: AnalyticsManager get() = ServiceRegistry.resolve()

    val preferences: Preferences get() = ServiceRegistry.resolve()

    val sharing: SharingManager get() = ServiceRegistry.resolve()

    val biometrics: BiometricsService get() = ServiceRegistry.resolve()

    val network: NetworkApiCreator get() = ServiceRegistry.resolve()

    val httpClient: OkHttpClient get() = ServiceRegistry.resolve()

    val activityProvider: ActivityProvider get() = ServiceRegistry.resolve()

    val remoteConfig: RemoteConfigManager
        get() = ServiceRegistry.resolve(
            missingMessage = "WebMY: RemoteConfig is not enabled. " +
                "Pass remoteConfigUpdateInterval to WebMYConfig."
        )

    val theme: WebmyThemeController get() = ServiceRegistry.resolve(missingMessage = UI_NOT_INSTALLED)

    val router: Router get() = ServiceRegistry.resolve(missingMessage = UI_NOT_INSTALLED)

    val onboardingPreferences: OnboardingShownPreferences
        get() = ServiceRegistry.resolve(missingMessage = UI_NOT_INSTALLED)
}

private const val UI_NOT_INSTALLED =
    "WebMY: UI services not installed. Call WebMY.installUi() after WebMY.init()."
