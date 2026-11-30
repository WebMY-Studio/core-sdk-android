package us.webmy.core.monetization.billing

import com.apphud.sdk.Apphud
import us.webmy.core.WebMY
import us.webmy.core.internal.di.InitSteps
import us.webmy.core.internal.di.ServiceRegistry
import us.webmy.core.monetization.billing.PremiumUseCase
import us.webmy.core.monetization.billing.internal.registerBillingServices
import us.webmy.core.monetization.billing.BillingManager

private const val BILLING_NOT_INITIALIZED =
    "WebMY: Billing is not initialized. Call WebMY.initBilling(...) first."

val WebMY.billing: BillingManager
    get() = ServiceRegistry.resolve(missingMessage = BILLING_NOT_INITIALIZED)

val WebMY.premium: PremiumUseCase
    get() = ServiceRegistry.resolve(missingMessage = BILLING_NOT_INITIALIZED)

/** Thread-safe. Repeated calls log a warning and do nothing. */
fun WebMY.initApphud(key: String) {
    InitSteps.runOnce("initApphud") { Apphud.start(application, key) }
}

/**
 * Connects to Google Play right away: restores purchases, acknowledges unacknowledged ones and
 * hands undelivered consumables to [onConsumablePurchased].
 *
 * @param premiumProductIds products that make the user premium; empty = any purchased
 * non-consumable product.
 * @param onConsumablePurchased required when [consumableProductIds] is not empty. Called on a
 * background thread for every paid consumable: right after a purchase, after a pending payment
 * completes, and on app start for purchases not delivered earlier (app killed after payment,
 * paywall closed during payment). Deliver the item and return true; the SDK then consumes the
 * purchase. Return false or throw to keep the purchase and get it again on the next start.
 * A purchase can arrive twice (delivered, but consuming failed): store delivered
 * [ConsumablePurchase.purchaseToken]s, and for a known token return true without delivering again.
 *
 * Thread-safe. Repeated calls log a warning and do nothing.
 */
fun WebMY.initBilling(
    oneTimeProductIds: Set<String> = emptySet(),
    subscriptionProductIds: Set<String> = emptySet(),
    consumableProductIds: Set<String> = emptySet(),
    premiumProductIds: Set<String> = emptySet(),
    onConsumablePurchased: (suspend (ConsumablePurchase) -> Boolean)? = null,
) {
    InitSteps.runOnce("initBilling") {
        registerBillingServices(
            application = application,
            oneTimeProducts = oneTimeProductIds,
            subscriptionProducts = subscriptionProductIds,
            consumableProducts = consumableProductIds,
            premiumProductIds = premiumProductIds,
            onConsumablePurchased = onConsumablePurchased,
        )
    }
}
