package us.webmy.core

import android.app.Activity
import androidx.navigation3.runtime.NavKey
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import us.webmy.core.internal.navigation.SheetController
import us.webmy.core.internal.navigation.WebmyRouter
import us.webmy.core.navigation.Navigation
import us.webmy.core.util.ActivityProvider

class RouterTest {

    private object HomeKey : NavKey
    private object DetailsKey : NavKey
    private object UnknownKey : NavKey

    private val noActivity = object : ActivityProvider {
        override val resumed = MutableStateFlow<Activity?>(null)
    }

    private val router = WebmyRouter(noActivity, SheetController()).apply {
        backStack.add(HomeKey)
        backStack.add(DetailsKey)
    }

    @Test
    fun popUpToUnknownKeyFailsAndKeepsStack() {
        val result = router.go(Navigation.PopUpTo(UnknownKey))

        assertTrue(result.exceptionOrNull() is SdkError.Navigation.KeyNotInBackStack)
        assertEquals(listOf(HomeKey, DetailsKey), router.backStack.toList())
    }

    @Test
    fun popUpToKnownKeyPopsAbove() {
        router.go(Navigation.PopUpTo(HomeKey))

        assertEquals(listOf(HomeKey), router.backStack.toList())
    }

    @Test
    fun intentWithoutActivityFailsInsteadOfThrowing() {
        val result = router.go(Navigation.GooglePlay("us.webmy.app"))

        assertTrue(result.exceptionOrNull() is SdkError.NoForegroundActivity)
    }

    @Test
    fun backAtRootKeepsRoot() {
        router.go(Navigation.Back)
        router.go(Navigation.Back)

        assertEquals(listOf(HomeKey), router.backStack.toList())
    }
}
