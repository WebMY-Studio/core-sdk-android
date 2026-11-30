package us.webmy.core

import android.util.Log
import com.google.firebase.crashlytics.FirebaseCrashlytics

/**
 * Default [WebMYConfig.onError]: writes the error to logcat and records it in Crashlytics as a
 * non-fatal. If Firebase is not initialized, only the logcat line is written.
 */
fun logAndRecordToCrashlytics(error: SdkError) {
    Log.w("WebMY", error.message, error)
    runCatching { FirebaseCrashlytics.getInstance().recordException(error) }
}
