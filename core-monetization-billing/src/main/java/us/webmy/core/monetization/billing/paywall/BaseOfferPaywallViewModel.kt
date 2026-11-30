package us.webmy.core.monetization.billing.paywall

import kotlinx.coroutines.flow.mapNotNull
import us.webmy.core.analytics.AnalyticsManager
import us.webmy.core.monetization.billing.BillingManager
import us.webmy.core.monetization.billing.Product

abstract class BaseOfferPaywallViewModel(
    paywallPlace: String,
    private val config: OfferPaywallConfig,
    billingManager: BillingManager,
    analyticsManager: AnalyticsManager,
) : BasePaywallViewModel(paywallPlace, billingManager, analyticsManager) {

    val offerUiStateFlow = subscriptionsFlow
        .mapNotNull { subscriptions ->
            // The last phase is the recurring price; earlier phases are trials and intro prices
            val regularPrice = subscriptions.find { it.id == config.basePlanId }?.phases?.lastOrNull()
                ?: return@mapNotNull null
            val discountPrice = subscriptions.find { it.id == config.offerPlanId }?.phases?.firstOrNull()
                ?: return@mapNotNull null

            OfferUiState(regularPrice, discountPrice)
        }

    fun onContinueClick() {
        purchase(config.offerPlanId)
    }
}
