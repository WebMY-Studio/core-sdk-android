package us.webmy.core.monetization.ads.internal

import com.appodeal.ads.initializing.ApdInitializationError
import com.appodeal.consent.ConsentStatus
import kotlinx.coroutines.CompletableDeferred

/**
 * Starts Appodeal once per process and keeps the result for later calls.
 *
 * `Appodeal.initialize` opens the consent form by itself when the user has to answer it, and has no
 * option to turn that off. So when the form must not appear, the consent status is checked first.
 *
 * Use on the main thread only.
 */
internal class AppodealStarter(
    private val loadConsentStatus: suspend () -> ConsentStatus,
    private val initializeAppodeal: () -> Unit,
    private val reportStartFailure: (List<ApdInitializationError>) -> Unit,
) {

    /** Null until Appodeal is started. */
    private var startResult: CompletableDeferred<Boolean>? = null

    /** See [us.webmy.core.monetization.ads.AdsManager.init]. */
    suspend fun start(canShowConsentForm: Boolean): Boolean {
        val isStartAllowed = startResult != null || canShowConsentForm || !isConsentFormNeeded()

        // Read again: another call could start Appodeal while the consent status was loading
        startResult?.let { return it.await() }
        if (!isStartAllowed) return false

        val result = CompletableDeferred<Boolean>()
        startResult = result
        initializeAppodeal()
        return result.await()
    }

    fun onInitializationFinished(errors: List<ApdInitializationError>) {
        // NonCritical errors are about analytics services such as Adjust: ads work without them
        val isStarted = errors.all { it is ApdInitializationError.NonCritical }
        if (!isStarted) reportStartFailure(errors)
        startResult?.complete(isStarted)
    }

    /** An unknown status counts as needed: Appodeal could open the form once it learns the status. */
    private suspend fun isConsentFormNeeded(): Boolean = when (loadConsentStatus()) {
        ConsentStatus.NotRequired, ConsentStatus.Obtained -> false
        ConsentStatus.Required, ConsentStatus.Unknown -> true
    }
}
