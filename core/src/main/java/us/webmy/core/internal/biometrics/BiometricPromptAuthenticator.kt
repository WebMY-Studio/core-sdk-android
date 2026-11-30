package us.webmy.core.internal.biometrics

import android.app.KeyguardManager
import android.content.ActivityNotFoundException
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_WEAK
import androidx.biometric.BiometricManager.Authenticators.DEVICE_CREDENTIAL
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.dropWhile
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import us.webmy.core.R
import us.webmy.core.SdkError
import us.webmy.core.util.ActivityProvider
import kotlin.coroutines.resume
import kotlin.time.Duration.Companion.seconds

private const val ALLOWED_AUTHENTICATORS = BIOMETRIC_WEAK or DEVICE_CREDENTIAL

/** How long to wait for a resumed Activity, e.g. when called from a ViewModel during a cold start. */
private val RESUMED_ACTIVITY_TIMEOUT = 5.seconds

/** Shows BiometricPrompt (biometrics or screen lock) on the resumed Activity. */
internal class BiometricPromptAuthenticator(
    private val activityProvider: ActivityProvider,
) {

    suspend fun authenticate(): Result<Unit> = withContext(Dispatchers.Main) {
        val activity = awaitResumedFragmentActivity()
            .getOrElse { return@withContext Result.failure(it) }

        when (BiometricManager.from(activity).canAuthenticate(ALLOWED_AUTHENTICATORS)) {
            BiometricManager.BIOMETRIC_SUCCESS -> showPrompt(activity)
            BiometricManager.BIOMETRIC_ERROR_NONE_ENROLLED -> setUpScreenLockThenShowPrompt(activity)
            BiometricManager.BIOMETRIC_ERROR_NO_HARDWARE ->
                Result.failure(SdkError.Biometrics.Unavailable("no matching hardware"))
            BiometricManager.BIOMETRIC_ERROR_HW_UNAVAILABLE ->
                Result.failure(SdkError.Biometrics.Unavailable("hardware is busy or unavailable, try later"))
            else -> Result.failure(SdkError.Biometrics.Unavailable("unknown hardware state"))
        }
    }

    private suspend fun awaitResumedFragmentActivity(): Result<FragmentActivity> {
        val activity = withTimeoutOrNull(RESUMED_ACTIVITY_TIMEOUT) {
            activityProvider.resumed.filterNotNull().first()
        } ?: return Result.failure(SdkError.NoForegroundActivity())
        val fragmentActivity = activity as? FragmentActivity
            ?: return Result.failure(SdkError.NotSupported("BiometricPrompt requires a FragmentActivity"))
        return Result.success(fragmentActivity)
    }

    /**
     * Opens the system screen for adding a fingerprint or a screen lock and waits until the
     * user is back in the app. It waits for the next `onResume` instead of an activity result,
     * so it still finishes if the Activity is recreated while the user is in Settings.
     */
    private suspend fun setUpScreenLockThenShowPrompt(activity: FragmentActivity): Result<Unit> {
        try {
            activity.startActivity(screenLockSettingsIntent())
        } catch (e: ActivityNotFoundException) {
            return Result.failure(SdkError.Biometrics.Unavailable("no screen lock set and no settings screen to set it"))
        }
        // The Activity is still resumed right after startActivity; wait for it to pause, then resume
        activityProvider.resumed.dropWhile { it != null }.filterNotNull().first()

        val keyguardManager = activity.getSystemService(KeyguardManager::class.java)
        if (!keyguardManager.isDeviceSecure) {
            return Result.failure(SdkError.Biometrics.Unavailable("no screen lock set"))
        }
        val returnedActivity = awaitResumedFragmentActivity().getOrElse { return Result.failure(it) }
        return showPrompt(returnedActivity)
    }

    private fun screenLockSettingsIntent(): Intent =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Intent(Settings.ACTION_BIOMETRIC_ENROLL).apply {
                putExtra(Settings.EXTRA_BIOMETRIC_AUTHENTICATORS_ALLOWED, ALLOWED_AUTHENTICATORS)
            }
        } else {
            Intent(Settings.ACTION_SECURITY_SETTINGS)
        }

    private suspend fun showPrompt(activity: FragmentActivity): Result<Unit> =
        suspendCancellableCoroutine { continuation ->
            val prompt = BiometricPrompt(
                activity,
                ContextCompat.getMainExecutor(activity),
                object : BiometricPrompt.AuthenticationCallback() {
                    override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                        if (continuation.isActive) {
                            continuation.resume(Result.failure(SdkError.Biometrics.Failed(errorCode, errString)))
                        }
                    }

                    override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                        if (continuation.isActive) continuation.resume(Result.success(Unit))
                    }
                }
            )
            continuation.invokeOnCancellation { prompt.cancelAuthentication() }

            val promptInfo = BiometricPrompt.PromptInfo.Builder()
                .setTitle(activity.getString(R.string.authentication_title))
                .setDescription(activity.getString(R.string.authentication_description))
                .setAllowedAuthenticators(ALLOWED_AUTHENTICATORS)
                .build()
            prompt.authenticate(promptInfo)
        }
}
