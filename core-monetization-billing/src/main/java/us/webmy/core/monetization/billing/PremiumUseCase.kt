package us.webmy.core.monetization.billing

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

enum class PremiumState { Unknown, Premium, Free }

interface PremiumUseCase {

    /**
     * [PremiumState.Unknown] only on the first launch, until Google Play answers. After that the
     * last known value is stored on disk and kept across restarts and billing errors (offline,
     * Play unavailable) until Play answers again.
     *
     * Premium = a purchased product from `premiumProductIds`; if that set is empty, any
     * purchased non-consumable product.
     */
    val premiumState: StateFlow<PremiumState>
}

/**
 * Premium as a Boolean. While the state is [PremiumState.Unknown], waits up to
 * [unknownTimeout] for Play, then treats the user as not premium.
 */
suspend fun PremiumUseCase.isPremium(unknownTimeout: Duration = 2.seconds): Boolean =
    withTimeoutOrNull(unknownTimeout) {
        premiumState.first { it != PremiumState.Unknown }
    } == PremiumState.Premium

/** [PremiumUseCase.premiumState] as a Boolean; [PremiumState.Unknown] counts as not premium. */
val PremiumUseCase.isPremiumFlow: Flow<Boolean>
    get() = premiumState.map { it == PremiumState.Premium }
