package us.webmy.core.monetization.billing.paywall

import android.os.Bundle
import androidx.navigation3.runtime.NavBackStack
import androidx.navigation3.runtime.NavKey
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import us.webmy.core.analytics.AnalyticsManager
import us.webmy.core.internal.di.ServiceRegistry
import us.webmy.core.monetization.billing.BillingManager
import us.webmy.core.monetization.billing.BillingState
import us.webmy.core.monetization.billing.Product
import us.webmy.core.monetization.billing.PurchaseOutcome
import us.webmy.core.navigation.Navigation
import us.webmy.core.navigation.Router

class PaywallCloseTest {

    private val router = RecordingRouter()
    private val analytics = RecordingAnalytics()

    @Before
    fun setUp() = ServiceRegistry.register<Router> { router }

    @After
    fun tearDown() = ServiceRegistry.clear()

    @Test
    fun closeIsLoggedWithPaywallPlaceAndGoesBack() {
        TestPaywallViewModel(analytics).onCloseClick()

        assertEquals(listOf("paywall_shown", "paywall_closed"), analytics.events.map { it.first })
        assertEquals("onboarding", analytics.events.last().second?.get("paywall_place"))
        assertEquals(listOf<Navigation>(Navigation.Back), router.navigations)
    }

    private class TestPaywallViewModel(analytics: AnalyticsManager) :
        BasePaywallViewModel("onboarding", NoProductsBillingManager(), analytics)

    private class RecordingAnalytics : AnalyticsManager {
        val events = mutableListOf<Pair<String, Map<String, Any?>?>>()

        override fun logEvent(eventName: String, props: Map<String, Any?>?) {
            events += eventName to props
        }

        override fun logFirebase(eventName: String, bundle: Bundle) = Unit
    }

    private class RecordingRouter : Router {
        val navigations = mutableListOf<Navigation>()

        override val backStack: NavBackStack<NavKey> get() = error("not used")

        override fun go(nav: Navigation): Result<Unit> {
            navigations += nav
            return Result.success(Unit)
        }
    }

    private class NoProductsBillingManager : BillingManager {
        override val state = MutableStateFlow<BillingState>(BillingState.Ready)
        override suspend fun awaitInitialized() = Result.success(Unit)
        override fun retry() = Unit
        override fun subscribeProducts(): Flow<List<Product>> = flowOf(emptyList())
        override suspend fun purchase(productId: String, offerToken: String?) = PurchaseOutcome.Cancelled
        override fun canBePurchased(productId: String) = Result.success(true)
    }
}
