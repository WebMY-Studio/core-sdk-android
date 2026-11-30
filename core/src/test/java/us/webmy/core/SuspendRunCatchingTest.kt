package us.webmy.core

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import us.webmy.core.util.suspendRunCatching

class SuspendRunCatchingTest {

    @Test
    fun cancellationStopsTheCoroutine() = runBlocking {
        val started = CompletableDeferred<Unit>()
        var continuedAfterCancel = false

        val job = launch {
            suspendRunCatching {
                started.complete(Unit)
                awaitCancellation()
            }
            continuedAfterCancel = true
        }
        started.await()
        job.cancel()
        job.join()

        assertFalse(continuedAfterCancel)
    }

    @Test
    fun otherExceptionsBecomeFailure() {
        val result = suspendRunCatching { error("boom") }

        assertTrue(result.isFailure)
    }
}
