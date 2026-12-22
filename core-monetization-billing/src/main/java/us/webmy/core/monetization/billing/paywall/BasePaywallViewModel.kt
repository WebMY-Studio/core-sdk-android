package us.webmy.core.monetization.billing.paywall

import androidx.annotation.StringRes
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import us.webmy.core.R
import us.webmy.core.SdkError
import us.webmy.core.analytics.AnalyticsManager
import us.webmy.core.monetization.billing.BillingManager
import us.webmy.core.monetization.billing.BillingState
import us.webmy.core.monetization.billing.Product
import us.webmy.core.monetization.billing.PurchaseOutcome
import us.webmy.core.navigation.Navigation
import us.webmy.core.presentation.BaseViewModel

sealed interface PurchaseUiState {
    data object Idle : PurchaseUiState
    data object InProgress : PurchaseUiState

    /** Payment started but not completed (e.g. cash payment); access comes when it completes. */
    data object Pending : PurchaseUiState

    /** Show the error, then call [BasePaywallViewModel.onPurchaseErrorShown]. */
    data class Failed(val error: SdkError.Billing) : PurchaseUiState
}

/**
 * Translated text to show the user under the purchase button, or null when there is nothing to
 * say. [PurchaseUiState.Failed] gives a generic "try again" text: the error does not tell a
 * network failure from Play being unavailable. A failed purchase stays on screen until the next
 * tap, which moves the state to [PurchaseUiState.InProgress].
 */
@get:StringRes
val PurchaseUiState.messageRes: Int?
    get() = when (this) {
        is PurchaseUiState.Failed -> R.string.paywall_purchase_failed
        PurchaseUiState.Pending -> R.string.paywall_purchase_pending
        PurchaseUiState.Idle, PurchaseUiState.InProgress -> null
    }

/**
 * @param paywallPlace sent as `paywall_place` with every paywall analytics event.
 */
abstract class BasePaywallViewModel(
    private val paywallPlace: String,
    private val billingManager: BillingManager,
    private val analyticsManager: AnalyticsManager,
) : BaseViewModel() {

    init {
        logPaywallEvent(eventName = "paywall_shown", productId = null)
    }

    protected val subscriptionsFlow = billingManager.subscribeProducts()
        .map { it.filterIsInstance<Product.Subscription>() }

    /** Connection to Google Play; on [BillingState.Failed] show an error with a button calling [onRetryClick]. */
    val billingState: StateFlow<BillingState> = billingManager.state

    private val purchaseStateFlow = MutableStateFlow<PurchaseUiState>(PurchaseUiState.Idle)
    val purchaseState: StateFlow<PurchaseUiState> = purchaseStateFlow.asStateFlow()

    /** Ignored while another purchase is in progress. */
    protected fun purchase(productId: String, offerToken: String? = null) {
        if (purchaseStateFlow.value == PurchaseUiState.InProgress) return
        purchaseStateFlow.value = PurchaseUiState.InProgress
        viewModelScope.launch {
            val outcome = billingManager.purchase(productId, offerToken)
            purchaseStateFlow.value = when (outcome) {
                PurchaseOutcome.Success, PurchaseOutcome.Cancelled -> PurchaseUiState.Idle
                PurchaseOutcome.Pending -> PurchaseUiState.Pending
                is PurchaseOutcome.Failed -> PurchaseUiState.Failed(outcome.error)
            }
            when (outcome) {
                PurchaseOutcome.Success -> {
                    logPaywallEvent(eventName = "purchase_success", productId = productId)
                    onPurchaseSuccess(productId)
                }
                PurchaseOutcome.Pending -> logPaywallEvent(eventName = "purchase_pending", productId = productId)
                PurchaseOutcome.Cancelled -> logPaywallEvent(eventName = "purchase_cancelled", productId = productId)
                is PurchaseOutcome.Failed -> logPaywallEvent(
                    eventName = "purchase_failed",
                    productId = productId,
                    errorMessage = outcome.error.message,
                )
            }
        }
    }

    /** Called after a successful purchase. Default: closes the paywall. */
    protected open fun onPurchaseSuccess(productId: String) {
        navigateTo(Navigation.Back)
    }

    fun onPurchaseErrorShown() {
        if (purchaseStateFlow.value is PurchaseUiState.Failed) {
            purchaseStateFlow.value = PurchaseUiState.Idle
        }
    }

    fun onRetryClick() {
        billingManager.retry()
    }

    fun onCloseClick() {
        logPaywallEvent(eventName = "paywall_closed", productId = null)
        navigateTo(Navigation.Back)
    }

    private fun logPaywallEvent(eventName: String, productId: String?, errorMessage: String? = null) {
        val props = mutableMapOf<String, Any?>(
            "paywall_place" to paywallPlace,
            "product_id" to productId,
        )
        if (errorMessage != null) props["error"] = errorMessage
        analyticsManager.logEvent(eventName = eventName, props = props)
    }
}
