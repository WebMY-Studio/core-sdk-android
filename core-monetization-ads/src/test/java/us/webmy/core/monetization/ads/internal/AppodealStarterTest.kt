package us.webmy.core.monetization.ads.internal

import com.appodeal.ads.initializing.ApdInitializationError
import com.appodeal.consent.ConsentStatus
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class AppodealStarterTest {

    private val consentStatus = CompletableDeferred<ConsentStatus>()
    private var initializeCalls = 0
    private val reportedFailures = mutableListOf<List<ApdInitializationError>>()

    private val starter = AppodealStarter(
        loadConsentStatus = { consentStatus.await() },
        initializeAppodeal = { initializeCalls++ },
        reportStartFailure = { errors -> reportedFailures += errors },
    )

    @Test
    fun withoutFormAppodealStartsWhenConsentIsNotRequired() = startsWithoutForm(ConsentStatus.NotRequired)

    @Test
    fun withoutFormAppodealStartsWhenUserAnsweredEarlier() = startsWithoutForm(ConsentStatus.Obtained)

    @Test
    fun withoutFormAppodealDoesNotStartWhenConsentIsRequired() = doesNotStartWithoutForm(ConsentStatus.Required)

    @Test
    fun withoutFormAppodealDoesNotStartWhenStatusIsUnknown() = doesNotStartWithoutForm(ConsentStatus.Unknown)

    @Test
    fun tapStartsAppodealAfterAppStartCouldNot() = runUnconfinedTest {
        consentStatus.complete(ConsentStatus.Required)
        assertFalse(starter.start(canShowConsentForm = false))

        val tap = async { starter.start(canShowConsentForm = true) }
        assertEquals(1, initializeCalls)
        assertFalse("waits until the form is closed", tap.isCompleted)

        starter.onInitializationFinished(emptyList())
        assertTrue(tap.await())
    }

    @Test
    fun tapWhileStatusIsLoadingStartsAppodealOnce() = runUnconfinedTest {
        val appStart = async { starter.start(canShowConsentForm = false) }
        val tap = async { starter.start(canShowConsentForm = true) }
        consentStatus.complete(ConsentStatus.Required)

        starter.onInitializationFinished(emptyList())
        assertTrue(appStart.await())
        assertTrue(tap.await())
        assertEquals(1, initializeCalls)
    }

    @Test
    fun laterCallReturnsResultWithoutSecondStart() = runUnconfinedTest {
        val first = async { starter.start(canShowConsentForm = true) }
        starter.onInitializationFinished(emptyList())
        first.await()

        assertTrue(starter.start(canShowConsentForm = false))
        assertTrue(starter.start(canShowConsentForm = true))
        assertEquals(1, initializeCalls)
    }

    @Test
    fun cancelledCallDoesNotStopTheStart() = runUnconfinedTest {
        val cancelled = async { starter.start(canShowConsentForm = true) }
        cancelled.cancel()

        val next = async { starter.start(canShowConsentForm = true) }
        starter.onInitializationFinished(emptyList())
        assertTrue(next.await())
        assertEquals(1, initializeCalls)
    }

    @Test
    fun analyticsServiceErrorIsNotAFailure() = runUnconfinedTest {
        val start = async { starter.start(canShowConsentForm = true) }
        starter.onInitializationFinished(
            listOf(ApdInitializationError.NonCritical.OtherError("Adjust", "no token"))
        )
        assertTrue(start.await())
        assertTrue(reportedFailures.isEmpty())
    }

    @Test
    fun appodealErrorIsAFailure() = runUnconfinedTest {
        val start = async { starter.start(canShowConsentForm = true) }
        val errors = listOf(
            ApdInitializationError.NonCritical.OtherError("Adjust", "no token"),
            ApdInitializationError.InternalError.SdkConfigurationError(),
        )
        starter.onInitializationFinished(errors)
        assertFalse(start.await())
        assertEquals(listOf(errors), reportedFailures)
    }

    private fun startsWithoutForm(status: ConsentStatus) = runUnconfinedTest {
        consentStatus.complete(status)
        val start = async { starter.start(canShowConsentForm = false) }
        assertEquals(1, initializeCalls)

        starter.onInitializationFinished(emptyList())
        assertTrue(start.await())
    }

    private fun doesNotStartWithoutForm(status: ConsentStatus) = runUnconfinedTest {
        consentStatus.complete(status)

        assertFalse(starter.start(canShowConsentForm = false))
        assertEquals(0, initializeCalls)
    }

    private fun runUnconfinedTest(test: suspend TestScope.() -> Unit) =
        runTest(UnconfinedTestDispatcher(), testBody = test)
}
