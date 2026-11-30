package us.webmy.core.internal.navigation

import android.content.ActivityNotFoundException
import android.content.Intent
import androidx.core.net.toUri
import androidx.navigation3.runtime.NavBackStack
import androidx.navigation3.runtime.NavKey
import com.google.android.play.core.review.ReviewManagerFactory
import us.webmy.core.SdkError
import us.webmy.core.internal.SdkErrors
import us.webmy.core.navigation.ComposeSheetContent
import us.webmy.core.navigation.Navigation
import us.webmy.core.navigation.Router
import us.webmy.core.util.ActivityProvider

/**
 * Compose-only [Router]. `Navigation.Screen` mutates [backStack], which `WebmyActivity`
 * renders through a Navigation 3 `NavDisplay` — no fragments, no XML.
 *
 * Compose bottom sheets are routed through [sheetController] (rendered by the same
 * `setContent` tree in `WebmyActivity`).
 */
internal class WebmyRouter(
    private val activityProvider: ActivityProvider,
    val sheetController: SheetController,
) : Router {

    override val backStack: NavBackStack<NavKey> = NavBackStack()

    override fun go(nav: Navigation): Result<Unit> = when (nav) {
        is Navigation.Screen -> openScreen(nav)
        is Navigation.Root -> root(nav.key)
        is Navigation.Back -> back()
        is Navigation.PopUpTo -> popUpTo(nav.key, nav.inclusive)
        is Navigation.Browser -> startActivity(Intent(Intent.ACTION_VIEW, nav.url.toUri()))
        is Navigation.Email -> openEmail(nav)
        is Navigation.GooglePlay -> openGooglePlay(nav.applicationId)
        is Navigation.RateApp -> requestReview()
        is Navigation.Finish -> finish()
        is Navigation.Sheet -> sheet(nav.content)
        is Navigation.DismissSheet -> dismissSheet()
    }

    private fun dismissSheet(): Result<Unit> {
        sheetController.dismiss()
        return Result.success(Unit)
    }

    /**
     * No-op at the root: `NavDisplay` requires a non-empty stack, and back is left to the
     * system there (which finishes the Activity).
     */
    private fun back(): Result<Unit> {
        if (backStack.size > 1) backStack.removeLastOrNull()
        return Result.success(Unit)
    }

    private fun popUpTo(key: NavKey, inclusive: Boolean): Result<Unit> {
        val index = backStack.lastIndexOf(key)
        if (index < 0) return Result.failure(SdkError.Navigation.KeyNotInBackStack(key))
        val keepCount = (if (inclusive) index else index + 1).coerceAtLeast(1)
        while (backStack.size > keepCount) {
            backStack.removeLastOrNull()
        }
        return Result.success(Unit)
    }

    private fun sheet(content: ComposeSheetContent): Result<Unit> {
        sheetController.show(content)
        return Result.success(Unit)
    }

    private fun finish(): Result<Unit> {
        val activity = activityProvider.current
            ?: return Result.failure(SdkError.NoForegroundActivity())
        activity.finish()
        return Result.success(Unit)
    }

    private fun openScreen(nav: Navigation.Screen): Result<Unit> {
        if (!nav.addToBackStack) backStack.removeLastOrNull()
        backStack.add(nav.key)
        return Result.success(Unit)
    }

    private fun root(key: NavKey): Result<Unit> {
        backStack.clear()
        backStack.add(key)
        return Result.success(Unit)
    }

    private fun openEmail(nav: Navigation.Email): Result<Unit> {
        val intent = Intent(Intent.ACTION_SENDTO).apply {
            data = "mailto:${nav.email}".toUri()
            putExtra(Intent.EXTRA_SUBJECT, nav.subject)
            putExtra(Intent.EXTRA_TEXT, nav.text)
        }
        return startActivity(intent)
    }

    /** Opens the Play Store app; without it, opens the store page in a browser. */
    private fun openGooglePlay(applicationId: String): Result<Unit> {
        val storeAppIntent = Intent(Intent.ACTION_VIEW).apply {
            data = "market://details?id=$applicationId".toUri()
            setPackage("com.android.vending")
        }
        val result = startActivity(storeAppIntent)
        if (result.exceptionOrNull() !is SdkError.Navigation.NoAppFound) return result
        return startActivity(
            Intent(
                Intent.ACTION_VIEW,
                "https://play.google.com/store/apps/details?id=$applicationId".toUri()
            )
        )
    }

    private fun startActivity(intent: Intent): Result<Unit> {
        val activity = activityProvider.current
            ?: return Result.failure(SdkError.NoForegroundActivity())
        return try {
            activity.startActivity(intent)
            Result.success(Unit)
        } catch (e: ActivityNotFoundException) {
            Result.failure(SdkError.Navigation.NoAppFound(intent, e))
        }
    }

    /**
     * Succeeds once the request is sent. Play does not say whether the dialog was shown;
     * a failed request goes to `WebMYConfig.onError`.
     */
    private fun requestReview(): Result<Unit> {
        val activity = activityProvider.current
            ?: return Result.failure(SdkError.NoForegroundActivity())
        val manager = ReviewManagerFactory.create(activity)
        manager.requestReviewFlow().addOnCompleteListener { task ->
            if (task.isSuccessful) {
                manager.launchReviewFlow(activity, task.result)
                    .addOnFailureListener { SdkErrors.report(SdkError.Navigation.ReviewFlowFailed(it)) }
            } else {
                SdkErrors.report(SdkError.Navigation.ReviewFlowFailed(task.exception))
            }
        }
        return Result.success(Unit)
    }
}
