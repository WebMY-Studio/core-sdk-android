package us.webmy.core.presentation

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import us.webmy.core.SdkError
import us.webmy.core.WebMY
import us.webmy.core.internal.SdkErrors
import us.webmy.core.navigation.Navigation
import us.webmy.core.navigation.Router
import us.webmy.core.util.ActivityProvider

open class BaseViewModel : ViewModel() {

    private val router: Router get() = WebMY.router

    private val activityProvider: ActivityProvider get() = WebMY.activityProvider

    fun navigateTo(navigation: Navigation): Result<Unit> = router.go(navigation)

    /**
     * Waits until a [WebmyActivity] is resumed (e.g. after an interstitial or another app is
     * closed), then navigates. Nobody receives the result, so a failure goes to
     * `WebMYConfig.onError`. Cancelled with the ViewModel.
     */
    fun navigateWhenResumed(navigation: Navigation) {
        viewModelScope.launch {
            activityProvider.resumed.first { it is WebmyActivity }
            navigateTo(navigation).onFailure { error ->
                SdkErrors.report(error as? SdkError ?: SdkError.Unexpected(error))
            }
        }
    }
}
