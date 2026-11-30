package us.webmy.core.monetization.billing

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import us.webmy.core.monetization.billing.internal.hasPremiumPurchase
import kotlin.time.Duration.Companion.milliseconds

class PremiumTest {

    @Test
    fun premiumProductMakesPremium() {
        assertTrue(hasPremiumPurchase(setOf("yearly"), premiumProductIds = setOf("yearly"), consumableProductIds = emptySet()))
        assertFalse(hasPremiumPurchase(setOf("remove_ads"), premiumProductIds = setOf("yearly"), consumableProductIds = emptySet()))
    }

    @Test
    fun withoutPremiumIdsAnyNonConsumableMakesPremium() {
        assertTrue(hasPremiumPurchase(setOf("remove_ads"), premiumProductIds = emptySet(), consumableProductIds = setOf("coins")))
        assertFalse(hasPremiumPurchase(setOf("coins"), premiumProductIds = emptySet(), consumableProductIds = setOf("coins")))
    }

    @Test
    fun unknownStateCountsAsFreeAfterTimeout() = runBlocking {
        val premium = fakePremium(PremiumState.Unknown)

        assertFalse(premium.isPremium(unknownTimeout = 50.milliseconds))
    }

    @Test
    fun storedPremiumAnswersRightAway() = runBlocking {
        val premium = fakePremium(PremiumState.Premium)

        assertTrue(premium.isPremium(unknownTimeout = 50.milliseconds))
    }

    private fun fakePremium(state: PremiumState) = object : PremiumUseCase {
        override val premiumState = MutableStateFlow(state)
    }
}
