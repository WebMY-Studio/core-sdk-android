package us.webmy.core.monetization.ads

import org.junit.Assert.assertThrows
import org.junit.Test

class InterstitialThrottleConfigTest {

    @Test
    fun zeroSkipAmountIsRejected() {
        assertThrows(IllegalArgumentException::class.java) {
            InterstitialThrottleConfig(firstSkipAdsAmount = 1, skipAdsAmount = 0)
        }
    }

    @Test
    fun negativeFirstSkipAmountIsRejected() {
        assertThrows(IllegalArgumentException::class.java) {
            InterstitialThrottleConfig(firstSkipAdsAmount = -1, skipAdsAmount = 1)
        }
    }
}
