package us.webmy.core.monetization.billing

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import us.webmy.core.SdkError

interface BillingManager {

    /**
     * Connection to Google Play. Starts in `initBilling`. A failed connection is retried in the
     * background with growing delays; [retry] tries again right away.
     */
    val state: StateFlow<BillingState>

    /** Waits until the state is [BillingState.Ready] or [BillingState.Failed]. */
    suspend fun awaitInitialized(): Result<Unit>

    /** Reconnects now, e.g. from a "Try again" button on the paywall. */
    fun retry()

    fun subscribeProducts(): Flow<List<Product>>

    /**
     * @param offerToken one of `Product.Subscription.offers[].offerToken`; null buys
     * [Product.Subscription.defaultOffer]. Ignored for one-time products.
     *
     * For consumables, [PurchaseOutcome.Success] only reports the payment: deliver the item in
     * `onConsumablePurchased` passed to `initBilling`.
     */
    suspend fun purchase(productId: String, offerToken: String? = null): PurchaseOutcome

    fun canBePurchased(productId: String): Result<Boolean>
}

sealed interface BillingState {
    data object Connecting : BillingState
    data object Ready : BillingState

    /** Stays until a retry succeeds; the error has already been passed to `WebMYConfig.onError`. */
    data class Failed(val error: SdkError.Billing) : BillingState
}

/** A paid consumable the app has not delivered yet. */
class ConsumablePurchase(
    val productId: String,
    val quantity: Int,
    /** Unique per purchase: store delivered tokens to skip a purchase that arrives again. */
    val purchaseToken: String,
)
