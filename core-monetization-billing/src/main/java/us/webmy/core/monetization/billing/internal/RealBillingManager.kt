package us.webmy.core.monetization.billing.internal

import android.app.Application
import android.util.Log
import com.android.billingclient.api.BillingClient
import com.android.billingclient.api.BillingFlowParams
import com.android.billingclient.api.BillingResult
import com.android.billingclient.api.ProductDetails
import com.android.billingclient.api.Purchase
import com.android.billingclient.api.PurchasesUpdatedListener
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import us.webmy.core.SdkError
import us.webmy.core.internal.SdkErrors
import us.webmy.core.internal.sdkScope
import us.webmy.core.monetization.billing.BillingManager
import us.webmy.core.monetization.billing.BillingState
import us.webmy.core.monetization.billing.ConsumablePurchase
import us.webmy.core.monetization.billing.Product
import us.webmy.core.monetization.billing.PurchaseOutcome
import us.webmy.core.util.ActivityProvider
import us.webmy.core.util.flatMap
import us.webmy.core.util.suspendRunCatching
import java.util.concurrent.ConcurrentHashMap

private const val TAG = "BillingManager"
private const val ACK_MAX_ATTEMPTS = 4
private const val ACK_INITIAL_DELAY_MS = 1_000L
private const val RECONNECT_FIRST_DELAY_MS = 1_000L
private const val RECONNECT_MAX_DELAY_MS = 5 * 60_000L

internal class RealBillingManager(
    application: Application,
    private val activityProvider: ActivityProvider,
    private val oneTimeProducts: Set<String>,
    private val subscriptionProducts: Set<String>,
    private val consumableProducts: Set<String>,
    private val onConsumablePurchased: (suspend (ConsumablePurchase) -> Boolean)?,
) : BillingManager, PurchasesUpdatedListener {

    init {
        require(consumableProducts.all { it in oneTimeProducts }) {
            "consumableProducts must be a subset of oneTimeProducts"
        }
        require(consumableProducts.isEmpty() || onConsumablePurchased != null) {
            "onConsumablePurchased is required when consumableProductIds is not empty"
        }
    }

    private val scope = sdkScope(Dispatchers.IO)

    private val stateFlow = MutableStateFlow<BillingState>(BillingState.Connecting)
    override val state: StateFlow<BillingState> = stateFlow.asStateFlow()

    private val connectLock = Any()
    private var connectJob: Job? = null
    private val purchaseMutex = Mutex()

    private val productsState = MutableStateFlow<List<Product>>(emptyList())

    private val purchasedIdsState = MutableStateFlow<Set<String>?>(null)

    /**
     * Ids of products with a PURCHASED purchase (consumables until consumed); null until Play
     * has answered once in this process. Source of the premium state.
     */
    val purchasedProductIds: StateFlow<Set<String>?> = purchasedIdsState.asStateFlow()

    @Volatile
    private var oneTimeDetails: Map<String, ProductDetails> = emptyMap()

    @Volatile
    private var subscriptionDetails: Map<String, ProductDetails> = emptyMap()

    private class PurchaseFlowResult(
        val billingResult: BillingResult,
        val purchases: List<Purchase>,
    )

    /** The `purchase()` call waiting for Play's answer about [productId]. */
    private class WaitingPurchase(
        val productId: String,
        /** The subscription offer being bought; null for one-time products. */
        val offerToken: String?,
        val result: CompletableDeferred<PurchaseFlowResult> = CompletableDeferred(),
    )

    @Volatile
    private var waitingPurchase: WaitingPurchase? = null

    private val acknowledgingTokens = ConcurrentHashMap.newKeySet<String>()
    private val deliveringTokens = ConcurrentHashMap.newKeySet<String>()

    private val fbEvents = FacebookEventsLogger(application)

    /** Created on the first connect attempt, on a background thread, not in `initBilling`. */
    private val billing by lazy {
        BillingClientWrapper(
            application = application,
            listener = this,
            onDisconnected = {
                Log.w(TAG, "billing service disconnected, reconnecting")
                startConnecting(restartRunning = false, firstDelayMs = RECONNECT_FIRST_DELAY_MS)
            }
        )
    }

    init {
        scope.launch { fbEvents.logFirstOpenIfNeeded() }
        startConnecting(restartRunning = false, firstDelayMs = 0)
    }

    override fun subscribeProducts(): Flow<List<Product>> = productsState.asStateFlow()

    override suspend fun awaitInitialized(): Result<Unit> =
        when (val terminal = stateFlow.first { it !is BillingState.Connecting }) {
            is BillingState.Failed -> Result.failure(terminal.error)
            else -> Result.success(Unit)
        }

    override fun retry() {
        startConnecting(restartRunning = true, firstDelayMs = 0)
    }

    private fun startConnecting(restartRunning: Boolean, firstDelayMs: Long) {
        synchronized(connectLock) {
            val running = connectJob
            if (running != null && running.isActive) {
                if (!restartRunning) return
                running.cancel()
            }
            connectJob = scope.launch { connectUntilSuccess(firstDelayMs) }
        }
    }

    /**
     * Connects and loads purchases and products, retrying with growing delays. The first failure
     * of a series becomes [BillingState.Failed] and goes to `onError`; later attempts only log.
     */
    private suspend fun connectUntilSuccess(firstDelayMs: Long) {
        if (stateFlow.value !is BillingState.Failed) stateFlow.value = BillingState.Connecting
        var delayMs = firstDelayMs
        var attempt = 0
        while (true) {
            delay(delayMs)
            attempt++
            val error = suspendRunCatching { billing.connect() }
                .flatMap { it }
                .flatMap { fetchProducts() }
                .exceptionOrNull()
            if (error == null) {
                stateFlow.value = BillingState.Ready
                return
            }
            if (stateFlow.value is BillingState.Failed) {
                Log.w(TAG, "billing connect attempt $attempt failed", error)
            } else {
                val billingError = error as? SdkError.Billing
                    ?: SdkError.Billing.FlowFailed("Billing setup failed: ${error.message}", error)
                stateFlow.value = BillingState.Failed(billingError)
                SdkErrors.report(billingError)
            }
            delayMs = (RECONNECT_FIRST_DELAY_MS shl (attempt - 1).coerceAtMost(8))
                .coerceAtMost(RECONNECT_MAX_DELAY_MS)
        }
    }

    override suspend fun purchase(productId: String, offerToken: String?): PurchaseOutcome =
        purchaseMutex.withLock {
            val currentState = stateFlow.value
            if (currentState !is BillingState.Ready) {
                return PurchaseOutcome.Failed(SdkError.Billing.FlowFailed("Billing is not connected: $currentState"))
            }
            val activity = activityProvider.current
                ?: return PurchaseOutcome.Failed(SdkError.Billing.FlowFailed("No foreground Activity"))
            val details = oneTimeDetails[productId] ?: subscriptionDetails[productId]
                ?: return PurchaseOutcome.Failed(SdkError.Billing.FlowFailed("Product $productId not found"))

            val productParamsBuilder = BillingFlowParams.ProductDetailsParams.newBuilder()
                .setProductDetails(details)
            val offers = details.subscriptionOfferDetails
            var boughtOfferToken: String? = null
            if (offers != null) {
                val token = offerToken ?: offers.firstOrNull()?.offerToken
                    ?: return PurchaseOutcome.Failed(SdkError.Billing.FlowFailed("Subscription $productId has no offers"))
                if (offers.none { it.offerToken == token }) {
                    return PurchaseOutcome.Failed(SdkError.Billing.FlowFailed("offerToken is not an offer of $productId"))
                }
                productParamsBuilder.setOfferToken(token)
                boughtOfferToken = token
            }
            val flowParams = BillingFlowParams.newBuilder()
                .setProductDetailsParamsList(listOf(productParamsBuilder.build()))
                .build()

            val waiting = WaitingPurchase(productId, boughtOfferToken)
            waitingPurchase = waiting
            try {
                val launchResult = withContext(Dispatchers.Main) {
                    billing.launchBillingFlow(activity, flowParams)
                }
                when (launchResult.responseCode) {
                    BillingClient.BillingResponseCode.OK -> toOutcome(productId, waiting.result.await())
                    BillingClient.BillingResponseCode.ITEM_ALREADY_OWNED -> restoreOwnedProduct(productId)
                    else -> PurchaseOutcome.Failed(
                        SdkError.Billing.FlowFailed("launchBillingFlow failed: ${launchResult.responseCode}")
                    )
                }
            } finally {
                waitingPurchase = null
            }
        }

    private suspend fun toOutcome(productId: String, result: PurchaseFlowResult): PurchaseOutcome {
        val billingResult = result.billingResult
        return when (billingResult.responseCode) {
            BillingClient.BillingResponseCode.OK -> {
                when (result.purchases.firstOrNull { productId in it.products }?.purchaseState) {
                    Purchase.PurchaseState.PURCHASED -> PurchaseOutcome.Success
                    Purchase.PurchaseState.PENDING -> PurchaseOutcome.Pending
                    else -> PurchaseOutcome.Failed(
                        SdkError.Billing.FlowFailed("Unknown purchase state")
                    )
                }
            }

            BillingClient.BillingResponseCode.USER_CANCELED -> PurchaseOutcome.Cancelled
            BillingClient.BillingResponseCode.ITEM_ALREADY_OWNED -> restoreOwnedProduct(productId)
            else -> PurchaseOutcome.Failed(
                SdkError.Billing.FlowFailed("Purchase failed: ${billingResult.responseCode} ${billingResult.debugMessage}")
            )
        }
    }

    /**
     * Google Play answers ITEM_ALREADY_OWNED when it holds a purchase of this product
     * that the app has not picked up, e.g. one left unacknowledged or undelivered by an earlier
     * session. Reading purchases again grants the product (or delivers the consumable).
     */
    private suspend fun restoreOwnedProduct(productId: String): PurchaseOutcome {
        fetchProducts().onFailure {
            return PurchaseOutcome.Failed(
                SdkError.Billing.FlowFailed("Item already owned, refresh failed: ${it.message}", it)
            )
        }
        val owned = purchasedIdsState.value.orEmpty().contains(productId)
        return if (owned) {
            PurchaseOutcome.Success
        } else {
            PurchaseOutcome.Failed(
                SdkError.Billing.FlowFailed("Item already owned, but no purchase of $productId found")
            )
        }
    }

    override fun canBePurchased(productId: String): Result<Boolean> = runCatching {
        val product = productsState.value.find { it.id == productId }
            ?: throw SdkError.NotSupported("Product $productId not found")
        !product.isPurchased
    }

    private suspend fun fetchProducts(): Result<Unit> = suspendRunCatching {
        val oneTimePurchases = if (oneTimeProducts.isEmpty()) emptyList()
        else billing.queryPurchases(BillingClient.ProductType.INAPP).getOrThrow()
        val subscriptionPurchases = if (subscriptionProducts.isEmpty()) emptyList()
        else billing.queryPurchases(BillingClient.ProductType.SUBS).getOrThrow()

        fbEvents.checkTrialConversions(subscriptionPurchases)
        val oneTimeList =
            billing.queryProductDetails(oneTimeProducts, BillingClient.ProductType.INAPP)
                .getOrThrow()
        val subscriptionList =
            billing.queryProductDetails(subscriptionProducts, BillingClient.ProductType.SUBS)
                .getOrThrow()

        // Access is granted on PURCHASED, acknowledged or not. A purchase that is
        // never acknowledged is refunded by Google Play after 3 days and then drops
        // out of queryPurchases, which removes the access on the next refresh.
        val completedPurchases = (oneTimePurchases + subscriptionPurchases)
            .filter { it.purchaseState == Purchase.PurchaseState.PURCHASED }
        oneTimeDetails = oneTimeList.associateBy { it.productId }
        subscriptionDetails = subscriptionList.associateBy { it.productId }
        purchasedIdsState.value = completedPurchases.flatMap { it.products }.toSet()

        emitProducts()
        reportMissingProducts()

        // A purchase stays unacknowledged or undelivered when the app died or lost the billing
        // connection right after payment, when the paywall was closed during payment, or when
        // a pending payment completed while nobody waited for it.
        completedPurchases.forEach { purchase ->
            if (purchase.products.any { it in consumableProducts }) {
                scope.launch { deliverConsumable(purchase) }
            } else if (!purchase.isAcknowledged) {
                scope.launch { acknowledgeWithRetry(purchase) }
            }
        }
    }

    private fun reportMissingProducts() {
        val listedIds = productsState.value.map { it.id }.toSet()
        val missingIds = (oneTimeProducts + subscriptionProducts) - listedIds
        if (missingIds.isNotEmpty()) SdkErrors.report(SdkError.Billing.ProductsNotFound(missingIds))
    }

    private fun emitProducts() {
        productsState.update { buildProducts() }
    }

    private fun buildProducts(): List<Product> = buildList {
        val purchasedIds = purchasedIdsState.value.orEmpty()
        oneTimeDetails.values.forEach { detail ->
            val offer = detail.oneTimePurchaseOfferDetails ?: return@forEach
            val isConsumable = detail.productId in consumableProducts
            add(
                Product.OneTime(
                    id = detail.productId,
                    title = detail.name,
                    formattedPrice = offer.formattedPrice,
                    isPurchased = !isConsumable && detail.productId in purchasedIds,
                    consumable = isConsumable,
                )
            )
        }
        subscriptionDetails.values.forEach { detail ->
            val offers = detail.subscriptionOfferDetails.orEmpty().map { offer ->
                Product.Subscription.Offer(
                    basePlanId = offer.basePlanId,
                    offerId = offer.offerId,
                    offerToken = offer.offerToken,
                    phases = offer.pricingPhases.pricingPhaseList.map {
                        Product.Subscription.Phase(
                            formattedPrice = it.formattedPrice,
                            priceMicros = it.priceAmountMicros,
                            currency = it.priceCurrencyCode,
                            billingPeriod = it.billingPeriod,
                            cycles = it.billingCycleCount,
                        )
                    },
                )
            }
            if (offers.isEmpty()) return@forEach
            add(
                Product.Subscription(
                    id = detail.productId,
                    title = detail.name,
                    isPurchased = detail.productId in purchasedIds,
                    offers = offers,
                )
            )
        }
    }

    override fun onPurchasesUpdated(
        billingResult: BillingResult,
        purchases: MutableList<Purchase>?
    ) {
        // Purchases are handled before the waiting purchase() resumes, so the
        // product is already marked purchased when the caller gets Success
        if (billingResult.responseCode == BillingClient.BillingResponseCode.OK) {
            purchases?.forEach(::handlePurchase)
        }
        // Another purchase (a pending payment completing, a promo code) can arrive while
        // purchase() waits; only an error or a purchase of the waiting product answers it
        val waiting = waitingPurchase ?: return
        val answersWaitingPurchase =
            billingResult.responseCode != BillingClient.BillingResponseCode.OK ||
                purchases.orEmpty().any { waiting.productId in it.products }
        if (answersWaitingPurchase) {
            waiting.result.complete(PurchaseFlowResult(billingResult, purchases.orEmpty()))
        }
    }

    private fun handlePurchase(purchase: Purchase) {
        if (purchase.purchaseState != Purchase.PurchaseState.PURCHASED) return
        // Only fresh purchases reach this point unacknowledged; restored ones are
        // already acknowledged and must not be re-logged to Meta
        if (!purchase.isAcknowledged) {
            val details = purchase.products.firstNotNullOfOrNull {
                oneTimeDetails[it] ?: subscriptionDetails[it]
            }
            // Purchase has no offer token; known only when purchase() for this product waits
            val offerToken = waitingPurchase
                ?.takeIf { it.productId in purchase.products }
                ?.offerToken
            fbEvents.logNewPurchase(purchase, details, offerToken)
        }
        purchasedIdsState.update { it.orEmpty() + purchase.products }
        emitProducts()
        if (purchase.products.any { it in consumableProducts }) {
            scope.launch { deliverConsumable(purchase) }
        } else if (!purchase.isAcknowledged) {
            scope.launch { acknowledgeWithRetry(purchase) }
        }
    }

    /**
     * Hands the purchase to the app's `onConsumablePurchased` and consumes it only after the
     * app confirms delivery. An undelivered purchase stays with Play and comes back on the next
     * start.
     */
    private suspend fun deliverConsumable(purchase: Purchase) {
        val deliver = onConsumablePurchased ?: return
        // fetchProducts() and onPurchasesUpdated can both start one for the same purchase
        if (!deliveringTokens.add(purchase.purchaseToken)) return
        try {
            val productId = purchase.products.first { it in consumableProducts }
            val delivered = suspendRunCatching {
                deliver(ConsumablePurchase(productId, purchase.quantity, purchase.purchaseToken))
            }
                .onFailure { SdkErrors.report(SdkError.Billing.ConsumableDeliveryFailed(productId, it)) }
                .getOrDefault(false)
            if (delivered) consumeWithRetry(purchase)
        } finally {
            deliveringTokens.remove(purchase.purchaseToken)
        }
    }

    private suspend fun acknowledgeWithRetry(purchase: Purchase) {
        // fetchProducts() and onPurchasesUpdated can both start one for the same purchase
        if (!acknowledgingTokens.add(purchase.purchaseToken)) return
        try {
            var delayMs = ACK_INITIAL_DELAY_MS
            repeat(ACK_MAX_ATTEMPTS) {
                val ok = suspendRunCatching { billing.acknowledge(purchase.purchaseToken) }.getOrDefault(false)
                if (ok) return
                delay(delayMs)
                delayMs *= 2
            }
            SdkErrors.report(SdkError.Billing.AcknowledgeFailed(purchase.products))
        } finally {
            acknowledgingTokens.remove(purchase.purchaseToken)
        }
    }

    private suspend fun consumeWithRetry(purchase: Purchase) {
        var delayMs = ACK_INITIAL_DELAY_MS
        repeat(ACK_MAX_ATTEMPTS) {
            val ok = suspendRunCatching { billing.consume(purchase.purchaseToken) }.getOrDefault(false)
            if (ok) {
                purchasedIdsState.update { it?.minus(purchase.products.toSet()) }
                emitProducts()
                return
            }
            delay(delayMs)
            delayMs *= 2
        }
        SdkErrors.report(SdkError.Billing.ConsumeFailed(purchase.products))
    }
}
