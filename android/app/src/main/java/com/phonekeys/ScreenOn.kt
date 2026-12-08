package com.phonekeys

import android.app.Activity
import android.view.WindowManager

/** Keep the phone's display awake while any PhoneKeys screen is in front (Settings → Keep screen on). */
object ScreenOn {
    fun apply(activity: Activity) {
        Prefs.init(activity)
        if (Prefs.keepScreenOn) activity.window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        else activity.window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }
}
