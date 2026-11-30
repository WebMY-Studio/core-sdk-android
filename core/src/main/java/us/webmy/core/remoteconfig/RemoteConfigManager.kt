package us.webmy.core.remoteconfig

/**
 * Reads Firebase Remote Config values.
 *
 * Each getter waits for the first fetch attempt after app start. If that fetch fails, values
 * come from the last successful fetch or from `WebMYConfig.remoteConfigDefaults`, and the
 * fetch is retried in the background.
 *
 * Failures: [us.webmy.core.SdkError.RemoteConfig.MissingKey] when the key has no fetched and no
 * default value, [us.webmy.core.SdkError.RemoteConfig.WrongType] when the value cannot be read
 * as the requested type.
 */
interface RemoteConfigManager {

    suspend fun getString(key: String): Result<String>

    suspend fun getBoolean(key: String): Result<Boolean>

    suspend fun getLong(key: String): Result<Long>

    suspend fun getDouble(key: String): Result<Double>
}
