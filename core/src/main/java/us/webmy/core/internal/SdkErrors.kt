package us.webmy.core.internal

import android.util.Log
import androidx.annotation.VisibleForTesting
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import us.webmy.core.SdkError

/**
 * Passes errors that no caller waits for to the app's [us.webmy.core.WebMYConfig.onError].
 * Before `WebMY.init` the errors only go to logcat.
 */
@InternalWebmyApi
object SdkErrors {

    @Volatile
    private var handler: (SdkError) -> Unit = ::logOnly

    fun setHandler(handler: (SdkError) -> Unit) {
        this.handler = handler
    }

    fun report(error: SdkError) {
        runCatching { handler(error) }
            .onFailure { Log.e("WebMY", "onError handler threw while handling $error", it) }
    }

    @VisibleForTesting
    fun resetHandler() {
        handler = ::logOnly
    }

    private fun logOnly(error: SdkError) {
        Log.w("WebMY", error.message, error)
    }
}

/**
 * Scope for SDK background work. An uncaught exception is reported as [SdkError.Unexpected]
 * instead of crashing the app, and does not cancel the other coroutines.
 */
@InternalWebmyApi
fun sdkScope(dispatcher: CoroutineDispatcher): CoroutineScope =
    CoroutineScope(
        SupervisorJob() + dispatcher + CoroutineExceptionHandler { _, error ->
            SdkErrors.report(SdkError.Unexpected(error))
        }
    )
