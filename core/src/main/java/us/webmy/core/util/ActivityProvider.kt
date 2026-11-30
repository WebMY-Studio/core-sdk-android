package us.webmy.core.util

import android.app.Activity
import kotlinx.coroutines.flow.StateFlow
import us.webmy.core.SdkError

/**
 * Tracks the resumed Activity of this app. Used by managers that need an Activity
 * (BillingClient, Appodeal, BiometricPrompt, Share intents) without taking Activity
 * as a parameter on every call.
 */
interface ActivityProvider {

    /** The resumed Activity; null between its `onPause` and the next `onResume`. */
    val resumed: StateFlow<Activity?>

    val current: Activity? get() = resumed.value

    fun requireCurrent(): Activity = current ?: throw SdkError.NoForegroundActivity()
}
