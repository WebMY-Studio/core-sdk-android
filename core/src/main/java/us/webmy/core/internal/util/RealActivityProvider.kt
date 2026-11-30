package us.webmy.core.internal.util

import android.app.Activity
import android.app.Application
import android.os.Bundle
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import us.webmy.core.util.ActivityProvider

internal class RealActivityProvider(application: Application) : ActivityProvider {

    private val resumedActivity = MutableStateFlow<Activity?>(null)

    override val resumed: StateFlow<Activity?> = resumedActivity.asStateFlow()

    init {
        application.registerActivityLifecycleCallbacks(object :
            Application.ActivityLifecycleCallbacks {
            override fun onActivityResumed(activity: Activity) {
                resumedActivity.value = activity
            }

            override fun onActivityPaused(activity: Activity) {
                resumedActivity.compareAndSet(activity, null)
            }

            override fun onActivityDestroyed(activity: Activity) {
                resumedActivity.compareAndSet(activity, null)
            }

            override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit
            override fun onActivityStarted(activity: Activity) = Unit
            override fun onActivityStopped(activity: Activity) = Unit
            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
        })
    }
}
