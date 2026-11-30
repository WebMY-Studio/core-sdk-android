package us.webmy.core.monetization.billing.internal

import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.launch
import us.webmy.core.internal.sdkScope
import us.webmy.core.monetization.billing.PremiumState
import us.webmy.core.monetization.billing.PremiumUseCase
import us.webmy.core.prefs.Preferences

private const val TAG = "PremiumUseCase"
private const val STORED_PREMIUM_STATE_KEY = "webmy_premium_state"

internal class RealPremiumUseCase(
    billingManager: RealBillingManager,
    private val premiumProductIds: Set<String>,
    private val consumableProductIds: Set<String>,
    private val preferences: Preferences,
) : PremiumUseCase {

    private val state = MutableStateFlow(readStoredState())
    override val premiumState: StateFlow<PremiumState> = state.asStateFlow()

    private val scope = sdkScope(Dispatchers.Default)

    init {
        if (premiumProductIds.isEmpty()) {
            Log.w(TAG, "premiumProductIds is empty: any purchased non-consumable product counts as premium")
        }
        scope.launch {
            billingManager.purchasedProductIds.filterNotNull().collect { purchasedIds ->
                val newState = if (hasPremiumPurchase(purchasedIds, premiumProductIds, consumableProductIds)) {
                    PremiumState.Premium
                } else {
                    PremiumState.Free
                }
                state.value = newState
                preferences.putString(STORED_PREMIUM_STATE_KEY, newState.name)
            }
        }
    }

    private fun readStoredState(): PremiumState {
        val stored = preferences.getString(STORED_PREMIUM_STATE_KEY) ?: return PremiumState.Unknown
        return PremiumState.entries.find { it.name == stored } ?: PremiumState.Unknown
    }
}

/** With no [premiumProductIds], any purchased non-consumable product counts as premium. */
internal fun hasPremiumPurchase(
    purchasedIds: Set<String>,
    premiumProductIds: Set<String>,
    consumableProductIds: Set<String>,
): Boolean =
    if (premiumProductIds.isEmpty()) {
        purchasedIds.any { it !in consumableProductIds }
    } else {
        purchasedIds.any { it in premiumProductIds }
    }
