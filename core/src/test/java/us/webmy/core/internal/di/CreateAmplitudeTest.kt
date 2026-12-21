package us.webmy.core.internal.di

import android.app.Application
import org.junit.Assert.assertNull
import org.junit.Test
import us.webmy.core.WebMYConfig

class CreateAmplitudeTest {

    @Test
    fun debugBuildGetsNoAmplitudeEvenWithKey() {
        val config = WebMYConfig(
            application = Application(),
            isDebug = true,
            amplitudeKey = "test-key",
        )

        assertNull(createAmplitude(config))
    }

    @Test
    fun releaseBuildWithoutKeyGetsNoAmplitude() {
        val config = WebMYConfig(application = Application(), isDebug = false, amplitudeKey = null)

        assertNull(createAmplitude(config))
    }
}
