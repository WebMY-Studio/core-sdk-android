package us.webmy.core.internal.remoteconfig

import android.util.Log
import com.google.firebase.Firebase
import com.google.firebase.remoteconfig.FirebaseRemoteConfig
import com.google.firebase.remoteconfig.FirebaseRemoteConfigValue
import com.google.firebase.remoteconfig.remoteConfig
import com.google.firebase.remoteconfig.remoteConfigSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import us.webmy.core.SdkError
import us.webmy.core.internal.SdkErrors
import us.webmy.core.internal.sdkScope
import us.webmy.core.internal.util.executeSuspend
import us.webmy.core.remoteconfig.RemoteConfigManager
import us.webmy.core.util.awaitTrue
import kotlin.time.Duration
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.seconds

private const val TAG = "RemoteConfig"
private val FIRST_RETRY_DELAY = 30.seconds
private val MAX_RETRY_DELAY = 1.hours

internal class RealRemoteConfigManager(
    minimumFetchIntervalSeconds: Long,
    defaults: Map<String, Any>,
) : RemoteConfigManager {

    private val remoteConfig = Firebase.remoteConfig

    /** True after the first fetch attempt, successful or not. */
    private val isReady = MutableStateFlow(false)

    private val scope = sdkScope(Dispatchers.IO)

    init {
        scope.launch {
            remoteConfig.setConfigSettingsAsync(
                remoteConfigSettings { minimumFetchIntervalInSeconds = minimumFetchIntervalSeconds }
            ).executeSuspend().onFailure { Log.w(TAG, "setConfigSettings failed", it) }

            if (defaults.isNotEmpty()) {
                remoteConfig.setDefaultsAsync(defaults).executeSuspend()
                    .onFailure { Log.w(TAG, "setDefaults failed", it) }
            }

            fetchUntilSuccess()
        }
    }

    /**
     * After a failed fetch Firebase still serves the last activated values or the defaults,
     * so readers are released after the first attempt either way. The first failure goes to
     * `onError`; later retries only log, so an offline device does not flood Crashlytics.
     */
    private suspend fun fetchUntilSuccess() {
        var retryDelay: Duration = FIRST_RETRY_DELAY
        var failureReported = false
        while (true) {
            val result = remoteConfig.fetchAndActivate().executeSuspend()
            isReady.value = true
            val error = result.exceptionOrNull() ?: return
            if (failureReported) {
                Log.w(TAG, "fetch retry failed", error)
            } else {
                SdkErrors.report(SdkError.RemoteConfig.FetchFailed(error))
                failureReported = true
            }
            delay(retryDelay)
            retryDelay = (retryDelay * 2).coerceAtMost(MAX_RETRY_DELAY)
        }
    }

    override suspend fun getString(key: String) = getValue(key) { it.asString() }

    override suspend fun getBoolean(key: String) = getValue(key) { it.asBoolean() }

    override suspend fun getLong(key: String) = getValue(key) { it.asLong() }

    override suspend fun getDouble(key: String) = getValue(key) { it.asDouble() }

    private suspend fun <R> getValue(key: String, read: (FirebaseRemoteConfigValue) -> R): Result<R> {
        isReady.awaitTrue()
        val value = remoteConfig.getValue(key)
        if (value.source == FirebaseRemoteConfig.VALUE_SOURCE_STATIC) {
            return Result.failure(SdkError.RemoteConfig.MissingKey(key))
        }
        return runCatching { read(value) }
            .fold(
                onSuccess = { Result.success(it) },
                onFailure = { Result.failure(SdkError.RemoteConfig.WrongType(key, it)) },
            )
    }
}
