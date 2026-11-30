package us.webmy.core.presentation

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import us.webmy.core.prefs.OnboardingShownPreferences

/** Onboarding pager. Starts on the first page of [onboardingModels]. */
abstract class BaseOnboardingViewModel<T>(
    private val onboardingShownPreferences: OnboardingShownPreferences,
) : BaseViewModel() {

    abstract val onboardingModels: List<T>

    abstract fun navigateNext()

    private val currentPageIndex = MutableStateFlow(0)

    /** Index of the shown page in [onboardingModels]; bind the pager to it. */
    val currentPage: StateFlow<Int> = currentPageIndex.asStateFlow()

    /**
     * The shown page. [onboardingModels] is read on collection, after the subclass has
     * initialized it.
     */
    val currentItem: Flow<T> = currentPageIndex.map { onboardingModels[it] }

    fun onCloseClick() {
        onboardingShownPreferences.setValue(true)
        navigateNext()
    }

    fun onNextClick() {
        val nextPage = currentPageIndex.value + 1
        if (nextPage > onboardingModels.lastIndex) {
            onCloseClick()
        } else {
            currentPageIndex.value = nextPage
        }
    }

    /** Call when the user swipes the pager. */
    open fun onItemSelected(page: Int) {
        currentPageIndex.value = page.coerceIn(0, onboardingModels.lastIndex)
    }
}
