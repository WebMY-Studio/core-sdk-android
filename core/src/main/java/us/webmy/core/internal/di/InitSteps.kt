package us.webmy.core.internal.di

import android.util.Log
import androidx.annotation.VisibleForTesting
import us.webmy.core.internal.InternalWebmyApi

/**
 * Runs each WebMY init function (`init`, `installUi`, `initBilling`, `initApphud`, `initAds`)
 * at most once per process.
 *
 * Calls are serialized on this object, so concurrent calls from several threads run a step
 * once; every later call logs a warning and does nothing. A step that throws is not recorded
 * as done and can be called again.
 */
@InternalWebmyApi
object InitSteps {

    private val completedSteps = HashSet<String>()

    fun runOnce(stepName: String, step: () -> Unit) {
        synchronized(this) {
            if (stepName in completedSteps) {
                Log.w("WebMY", "$stepName() called more than once — ignoring")
                return
            }
            step()
            completedSteps += stepName
        }
    }

    @VisibleForTesting
    fun reset() = synchronized(this) { completedSteps.clear() }
}
