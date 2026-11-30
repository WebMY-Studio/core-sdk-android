package us.webmy.core.internal.util

import us.webmy.core.internal.InternalWebmyApi
import android.app.Application

/** True for builds with `android:debuggable`, which AGP sets for the debug build type. */
@InternalWebmyApi
fun Application.isHostDebuggable(): Boolean {
    return (applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) != 0
}
