package us.webmy.core.monetization.billing

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import us.webmy.core.R
import us.webmy.core.SdkError
import us.webmy.core.monetization.billing.paywall.PurchaseUiState
import us.webmy.core.monetization.billing.paywall.messageRes

class PurchaseMessageTest {

    @Test
    fun failedAndPendingHaveText() {
        val failed = PurchaseUiState.Failed(SdkError.Billing.FlowFailed("launchBillingFlow failed: 6"))

        assertEquals(R.string.paywall_purchase_failed, failed.messageRes)
        assertEquals(R.string.paywall_purchase_pending, PurchaseUiState.Pending.messageRes)
    }

    @Test
    fun idleAndInProgressHaveNoText() {
        assertNull(PurchaseUiState.Idle.messageRes)
        assertNull(PurchaseUiState.InProgress.messageRes)
    }
}
