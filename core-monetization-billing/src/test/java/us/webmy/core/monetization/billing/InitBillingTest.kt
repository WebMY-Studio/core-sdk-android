package us.webmy.core.monetization.billing

import android.app.Application
import org.junit.After
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Test
import us.webmy.core.WebMY
import us.webmy.core.WebMYConfig

class InitBillingTest {

    @Before
    fun setUp() = WebMY.init(WebMYConfig(application = Application(), isDebug = false))

    @After
    fun tearDown() = WebMY.resetForTests()

    @Test
    fun secondInitBillingIsIgnored() {
        WebMY.initBilling(premiumProductIds = setOf("yearly"))
        WebMY.initBilling(premiumProductIds = setOf("monthly"))
    }

    @Test
    fun consumablesWithoutDeliveryHandlerAreRejected() {
        assertThrows(IllegalArgumentException::class.java) {
            WebMY.initBilling(
                oneTimeProductIds = setOf("coins"),
                consumableProductIds = setOf("coins"),
            )
        }
    }
}
