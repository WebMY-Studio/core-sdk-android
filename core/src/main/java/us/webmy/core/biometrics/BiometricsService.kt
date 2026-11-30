package us.webmy.core.biometrics

/**
 * Biometric or screen-lock authentication through BiometricPrompt. Safe to call from a
 * ViewModel `init`: waits up to 5 s for a resumed Activity. If the device has no screen lock,
 * opens the system settings to set one and continues when the user comes back.
 *
 * Never throws. Failures: [us.webmy.core.SdkError.NoForegroundActivity],
 * [us.webmy.core.SdkError.NotSupported] (Activity is not a FragmentActivity),
 * [us.webmy.core.SdkError.Biometrics.Unavailable], [us.webmy.core.SdkError.Biometrics.Failed]
 * (check `isCancelledByUser`).
 */
interface BiometricsService {
    /**
     * Performs a once-per-session authentication.
     * Returns immediately if the user has already authenticated in the current process.
     */
    suspend fun performSessionAuthentication(): Result<Unit>

    suspend fun performOneTimeAuthentication(): Result<Unit>
}
