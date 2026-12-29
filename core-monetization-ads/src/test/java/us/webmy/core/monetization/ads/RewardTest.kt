package us.webmy.core.monetization.ads

import android.widget.FrameLayout
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import us.webmy.core.monetization.ads.internal.RealDisplayAdUseCase
import us.webmy.core.monetization.billing.PremiumState
import us.webmy.core.monetization.billing.PremiumUseCase

@OptIn(ExperimentalCoroutinesApi::class)
class RewardTest {

    @Before
    fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @After
    fun tearDown() = Dispatchers.resetMain()

    @Test
    fun premiumUserGetsPremiumWithoutAd() = runBlocking {
        val ads = FakeAdsManager(RewardResult.Rewarded)
        val useCase = useCase(ads, PremiumState.Premium)

        assertEquals(RewardResult.Premium, useCase.showReward(placement = "coins"))
        assertEquals(0, ads.showRewardCalls)
    }

    @Test
    fun freeUserGetsAdResult() = runBlocking {
        val ads = FakeAdsManager(RewardResult.Unavailable)
        val useCase = useCase(ads, PremiumState.Free)

        assertEquals(RewardResult.Unavailable, useCase.showReward(placement = "coins"))
        assertEquals(1, ads.showRewardCalls)
    }

    private fun useCase(ads: AdsManager, premiumState: PremiumState) = RealDisplayAdUseCase(
        adsManager = ads,
        premiumUseCase = object : PremiumUseCase {
            override val premiumState = MutableStateFlow(premiumState)
        },
        throttleConfigProvider = { InterstitialThrottleConfig.Default },
    )

    private class FakeAdsManager(private val rewardResult: RewardResult) : AdsManager {
        var showRewardCalls = 0

        override suspend fun showReward(source: String?, placement: String?): RewardResult {
            showRewardCalls++
            return rewardResult
        }

        override fun rewardReady(placement: String?): StateFlow<Boolean> = MutableStateFlow(true)
        override suspend fun init(canShowConsentForm: Boolean) = true
        override fun showBanner(container: FrameLayout) = false
        override fun hideBanner(container: FrameLayout) = Unit
        override fun showInter(source: String?) = Unit
        override fun destroy() = Unit
    }
}
