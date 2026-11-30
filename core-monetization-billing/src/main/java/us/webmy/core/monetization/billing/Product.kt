package us.webmy.core.monetization.billing

sealed class Product(
    open val id: String,
    open val isPurchased: Boolean,
    open val title: String,
) {
    data class OneTime(
        override val id: String,
        override val isPurchased: Boolean,
        override val title: String,
        val formattedPrice: String?,
        val consumable: Boolean = false,
    ) : Product(id, isPurchased, title)

    /** Has at least one offer: subscriptions without offers are not listed. */
    data class Subscription(
        override val id: String,
        override val isPurchased: Boolean,
        override val title: String,
        /** Base plans and offers the user is eligible for, in the order Play returned them. */
        val offers: List<Offer>,
    ) : Product(id, isPurchased, title) {

        /** What [BillingManager.purchase] buys without an offerToken: the first offer from Play. */
        val defaultOffer: Offer get() = offers.first()

        /** Phases of [defaultOffer]. */
        val phases: List<Phase> get() = defaultOffer.phases

        data class Offer(
            val basePlanId: String,
            /** Null for the base plan itself. */
            val offerId: String?,
            val offerToken: String,
            val phases: List<Phase>,
        )

        data class Phase(
            val formattedPrice: String,
            val billingPeriod: String,
            val priceMicros: Long,
            val currency: String,
            val cycles: Int
        )
    }
}

fun List<Product>.containsPurchased(productId: String) =
    find { it.id == productId }?.isPurchased ?: false
