package us.webmy.core

import android.content.Intent
import androidx.biometric.BiometricPrompt
import androidx.navigation3.runtime.NavKey

/**
 * Every failure the SDK reports. Errors are either returned to the caller (`Result.failure`,
 * `PurchaseOutcome.Failed`) or, when no caller waits for them, passed to [WebMYConfig.onError].
 */
sealed class SdkError(message: String, cause: Throwable? = null) : Throwable(message, cause) {

    class NoForegroundActivity : SdkError("No foreground Activity available")

    class NotSupported(reason: String) : SdkError("Not supported: $reason")

    /** An exception the SDK did not expect, caught in one of its coroutines instead of crashing the app. */
    class Unexpected(cause: Throwable) : SdkError("Unexpected error inside WebMY SDK: $cause", cause)

    sealed class Navigation(message: String, cause: Throwable? = null) : SdkError(message, cause) {
        class KeyNotInBackStack(val key: NavKey) : Navigation("$key is not in the back stack")
        class NoAppFound(val intent: Intent, cause: Throwable) :
            Navigation("No app can handle ${intent.action} ${intent.data}", cause)
        class ReviewFlowFailed(cause: Throwable?) : Navigation("In-app review flow failed", cause)
    }

    sealed class Billing(message: String, cause: Throwable? = null) : SdkError(message, cause) {
        class FlowFailed(message: String, cause: Throwable? = null) : Billing(message, cause)

        /** Play returned no details (or no offer) for these ids; they are missing from `subscribeProducts()`. */
        class ProductsNotFound(val productIds: Set<String>) :
            Billing("Play returned no details or no offers for $productIds")

        class AcknowledgeFailed(val productIds: List<String>) :
            Billing("Acknowledge failed for $productIds, retrying on next start")

        class ConsumeFailed(val productIds: List<String>) :
            Billing("Consume failed for $productIds, retrying on next start")

        /** The app's `onConsumablePurchased` threw; the purchase stays unconsumed and is offered again. */
        class ConsumableDeliveryFailed(val productId: String, cause: Throwable) :
            Billing("onConsumablePurchased failed for $productId", cause)
    }

    sealed class Ads(message: String, cause: Throwable? = null) : SdkError(message, cause) {
        class InitializationFailed(val errorMessages: List<String?>) :
            Ads("Appodeal initialization errors: $errorMessages")

        class ShowFailed(val adType: String) : Ads("Ad failed to show: $adType")

        /** `throttleConfigProvider` threw; [us.webmy.core.monetization.ads.InterstitialThrottleConfig.Default] is used for this call. */
        class ThrottleConfigFailed(cause: Throwable) : Ads("throttleConfigProvider failed", cause)
    }

    sealed class RemoteConfig(message: String, cause: Throwable? = null) : SdkError(message, cause) {
        /** Values come from the last successful fetch or from the defaults; the fetch is retried later. */
        class FetchFailed(cause: Throwable) : RemoteConfig("Remote config fetch failed", cause)

        /** The key exists neither in the fetched config nor in `remoteConfigDefaults`. */
        class MissingKey(val key: String) : RemoteConfig("Remote config has no value for $key")

        /** The value exists but cannot be read as the requested type. */
        class WrongType(val key: String, cause: Throwable) : RemoteConfig("Remote config value of $key has a different type", cause)
    }

    sealed class Biometrics(message: String) : SdkError(message) {
        /** The device cannot authenticate now: no hardware, hardware busy, or no screen lock set. */
        class Unavailable(reason: String) : Biometrics("Authentication unavailable: $reason")

        /** BiometricPrompt reported an error; [errorCode] is one of the `BiometricPrompt.ERROR_*` constants. */
        class Failed(val errorCode: Int, errorMessage: CharSequence) :
            Biometrics("Authentication error $errorCode: $errorMessage") {

            val isCancelledByUser: Boolean
                get() = errorCode == BiometricPrompt.ERROR_USER_CANCELED ||
                    errorCode == BiometricPrompt.ERROR_NEGATIVE_BUTTON ||
                    errorCode == BiometricPrompt.ERROR_CANCELED
        }
    }
}
