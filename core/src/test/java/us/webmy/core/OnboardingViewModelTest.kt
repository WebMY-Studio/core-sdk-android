package us.webmy.core

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import us.webmy.core.prefs.Editor
import us.webmy.core.prefs.OnboardingShownPreferences
import us.webmy.core.prefs.Preferences
import us.webmy.core.presentation.BaseOnboardingViewModel

class OnboardingViewModelTest {

    private val preferences = BooleanOnlyPreferences()

    private class PagesViewModel(preferences: Preferences) :
        BaseOnboardingViewModel<String>(OnboardingShownPreferences(preferences)) {

        override val onboardingModels = listOf("welcome", "features")
        var navigatedNext = false

        override fun navigateNext() {
            navigatedNext = true
        }
    }

    @Test
    fun startsOnFirstPageWithoutOnItemSelected() = runBlocking {
        val viewModel = PagesViewModel(preferences)

        assertEquals("welcome", viewModel.currentItem.first())
    }

    @Test
    fun nextOnLastPageMarksShownAndNavigates() {
        val viewModel = PagesViewModel(preferences)

        viewModel.onNextClick()
        assertEquals(1, viewModel.currentPage.value)
        assertFalse(viewModel.navigatedNext)

        viewModel.onNextClick()
        assertTrue(viewModel.navigatedNext)
        assertTrue(preferences.getBoolean("Onboarding", false))
    }

    private class BooleanOnlyPreferences : Preferences {
        private val values = mutableMapOf<String, Boolean>()

        override fun putBoolean(field: String, value: Boolean) {
            values[field] = value
        }

        override fun getBoolean(field: String, defaultValue: Boolean) = values[field] ?: defaultValue

        override fun contains(field: String) = field in values
        override fun putString(field: String, value: String?) = error("not used")
        override fun getString(field: String, defaultValue: String) = error("not used")
        override fun getString(field: String): String? = error("not used")
        override fun putInt(field: String, value: Int) = error("not used")
        override fun getInt(field: String, defaultValue: Int) = error("not used")
        override fun putLong(field: String, value: Long) = error("not used")
        override fun getLong(field: String, defaultValue: Long) = error("not used")
        override fun putStringSet(field: String, value: Set<String>) = error("not used")
        override fun getStringSet(field: String): Set<String> = error("not used")
        override fun removeField(field: String) = error("not used")
        override fun stringFlow(field: String, initialValueProducer: (suspend () -> String)?): Flow<String?> = error("not used")
        override fun booleanFlow(field: String, defaultValue: Boolean): Flow<Boolean> = error("not used")
        override fun longFlow(field: String, defaultValue: Long): Flow<Long> = error("not used")
        override fun intFlow(field: String, defaultValue: Int): Flow<Int> = error("not used")
        override fun stringSetFlow(field: String): Flow<Set<String>> = error("not used")
        override fun keyFlow(key: String): Flow<String> = error("not used")
        override fun keysFlow(vararg keys: String): Flow<List<String>> = error("not used")
        override fun edit(): Editor = error("not used")
    }
}
