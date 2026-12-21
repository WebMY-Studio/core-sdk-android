package us.webmy.core.monetization.ads

import android.app.Application
import org.junit.After
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import us.webmy.core.WebMY
import us.webmy.core.WebMYConfig
import us.webmy.core.internal.di.ServiceRegistry
import us.webmy.core.monetization.billing.initBilling

class InitAdsTest {

    @Before
    fun setUp() = WebMY.init(WebMYConfig(application = Application(), isDebug = false))

    @After
    fun tearDown() = WebMY.resetForTests()

    @Test
    fun secondInitAdsIsIgnored() {
        WebMY.initBilling()
        WebMY.initAds(appodealKey = "key", testMode = true)
        WebMY.initAds(appodealKey = "other", testMode = true)
    }

    @Test
    fun initAdsBeforeBillingFailsAndCanBeRetried() {
        assertThrows(IllegalStateException::class.java) {
            WebMY.initAds(appodealKey = "key", testMode = true)
        }

        WebMY.initBilling()
        WebMY.initAds(appodealKey = "key", testMode = true)

        assertTrue(ServiceRegistry.isRegistered(DisplayAdUseCase::class))
    }
}
