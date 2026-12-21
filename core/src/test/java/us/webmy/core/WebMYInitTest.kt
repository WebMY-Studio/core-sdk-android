package us.webmy.core

import android.app.Application
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import us.webmy.core.internal.di.InitSteps
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread

class WebMYInitTest {

    @After
    fun tearDown() = WebMY.resetForTests()

    @Test
    fun secondInitIsIgnored() {
        val first = Application()
        WebMY.init(WebMYConfig(application = first, isDebug = false))
        WebMY.init(WebMYConfig(application = Application(), isDebug = false))

        assertSame(first, WebMY.application)
    }

    @Test
    fun secondInstallUiIsIgnored() {
        WebMY.init(WebMYConfig(application = Application(), isDebug = false))
        WebMY.installUi()
        WebMY.installUi()
    }

    @Test
    fun concurrentInitRegistersServicesOnce() {
        val applications = List(THREAD_COUNT) { Application() }
        val errors = ConcurrentLinkedQueue<Throwable>()

        runConcurrently { index ->
            runCatching { WebMY.init(WebMYConfig(application = applications[index], isDebug = false)) }
                .onFailure(errors::add)
        }

        assertTrue("init threw: $errors", errors.isEmpty())
        assertTrue(WebMY.application in applications)
    }

    @Test
    fun concurrentRunOnceRunsStepOnce() {
        val runCount = AtomicInteger()

        runConcurrently { InitSteps.runOnce("step") { runCount.incrementAndGet() } }

        assertEquals(1, runCount.get())
    }

    @Test
    fun failedStepCanRunAgain() {
        runCatching { InitSteps.runOnce("step") { error("boom") } }
        var secondRunHappened = false

        InitSteps.runOnce("step") { secondRunHappened = true }

        assertTrue(secondRunHappened)
    }

    private fun runConcurrently(action: (threadIndex: Int) -> Unit) {
        val startSignal = CountDownLatch(1)
        val threads = List(THREAD_COUNT) { index ->
            thread {
                startSignal.await()
                action(index)
            }
        }
        startSignal.countDown()
        threads.forEach { it.join() }
    }

    private companion object {
        const val THREAD_COUNT = 16
    }
}
