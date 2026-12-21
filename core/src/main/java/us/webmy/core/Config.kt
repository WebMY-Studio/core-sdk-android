package us.webmy.core

import android.app.Application
import okhttp3.Interceptor
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

class WebMYConfig(
    val application: Application,
    /**
     * Pass the app's `BuildConfig.DEBUG`. When true, the SDK sends no analytics: Amplitude is not
     * created even with [amplitudeKey], and Firebase Analytics collection is turned off.
     * Crashlytics and Remote Config work as in release.
     */
    val isDebug: Boolean,
    val amplitudeKey: String? = null,
    /** Amplitude data center that receives the events. Must match the Amplitude project's region. */
    val amplitudeServerZone: AmplitudeServerZone = AmplitudeServerZone.EU,
    /** Enables Remote Config; Firebase fetches new values at most once per this interval. */
    val remoteConfigUpdateInterval: Duration? = null,
    /** Values returned before the first successful fetch and for keys missing in the console. */
    val remoteConfigDefaults: Map<String, Any> = emptyMap(),
    val network: NetworkConfig = NetworkConfig(),
    /**
     * Receives errors that no caller waits for: failed billing reconnects, unacknowledged
     * purchases, remote config fetch failures, ad show failures, crashes inside SDK coroutines.
     * Errors returned to a caller (`Result.failure`, `PurchaseOutcome.Failed`) are not passed here.
     * Called on the thread where the error happened.
     */
    val onError: (SdkError) -> Unit = ::logAndRecordToCrashlytics,
)

enum class AmplitudeServerZone { US, EU }

class NetworkConfig(
    val connectTimeout: Duration = 20.seconds,
    val readTimeout: Duration = 20.seconds,
    val writeTimeout: Duration = 20.seconds,
    val cacheSizeBytes: Long = 50L * 1024L * 1024L,
    val interceptors: List<Interceptor> = emptyList(),
    val enableHttpLogging: Boolean = false,
)
