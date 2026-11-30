package us.webmy.core.navigation

import androidx.navigation3.runtime.NavBackStack
import androidx.navigation3.runtime.NavKey

/**
 * Routes [Navigation] events to side-effects (Compose back stack mutations, system intents,
 * sheets).
 *
 * Called synchronously from ViewModels — order of [go] calls is preserved. Every failure is an
 * [us.webmy.core.SdkError]: `NoForegroundActivity` for intents without a resumed Activity,
 * `Navigation.NoAppFound` when no app handles the intent, `Navigation.KeyNotInBackStack` for
 * [Navigation.PopUpTo] with an unknown key.
 */
interface Router {
    fun go(nav: Navigation): Result<Unit>

    /**
     * The Compose back stack rendered by `WebmyActivity`'s `NavDisplay`. Owned by the
     * Router (a process-wide singleton), so it survives configuration changes.
     */
    val backStack: NavBackStack<NavKey>
}
