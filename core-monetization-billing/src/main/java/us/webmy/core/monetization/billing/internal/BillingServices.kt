package us.webmy.core.monetization.billing.internal

import android.app.Application
import us.webmy.core.internal.di.ServiceRegistry
import us.webmy.core.monetization.billing.BillingManager
import us.webmy.core.monetization.billing.ConsumablePurchase
import us.webmy.core.monetization.billing.PremiumUseCase

internal fun registerBillingServices(
    application: Application,
    oneTimeProducts: Set<String>,
    subscriptionProducts: Set<String>,
    consumableProducts: Set<String>,
    premiumProductIds: Set<String>,
    onConsumablePurchased: (suspend (ConsumablePurchase) -> Boolean)?,
) = with(ServiceRegistry) {
    // Created right away: billing connects, restores and acknowledges purchases and delivers
    // consumables at app start, not on the first WebMY.billing access
    register<RealBillingManager>(eager = true) {
        RealBillingManager(
            application = application,
            activityProvider = resolve(),
            oneTimeProducts = oneTimeProducts,
            subscriptionProducts = subscriptionProducts,
            consumableProducts = consumableProducts,
            onConsumablePurchased = onConsumablePurchased,
        )
    }
    register<BillingManager> { resolve<RealBillingManager>() }

    // Lazy is enough: it reads the stored state on creation and then follows
    // purchasedProductIds, a StateFlow that keeps the latest value
    register<PremiumUseCase> {
        RealPremiumUseCase(
            billingManager = resolve(),
            premiumProductIds = premiumProductIds,
            consumableProductIds = consumableProducts,
            preferences = resolve(),
        )
    }
}
