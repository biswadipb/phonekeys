package com.phonekeys

import android.os.Build
import android.view.View
import android.view.WindowInsets

/**
 * Android 15 draws apps edge‑to‑edge. Pad [this] view so content stays clear of the
 * status bar, navigation bar and the on‑screen keyboard.
 */
fun View.padForSystemBars(edgeToEdge: () -> Boolean = { false }) {
    val base = intArrayOf(paddingLeft, paddingTop, paddingRight, paddingBottom)
    setOnApplyWindowInsetsListener { v, insets ->
        if (edgeToEdge()) {
            // Fill the whole screen, camera cutout included.
            v.setPadding(0, 0, 0, 0)
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val b = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.ime() or
                WindowInsets.Type.displayCutout())
            v.setPadding(base[0] + b.left, base[1] + b.top, base[2] + b.right, base[3] + b.bottom)
        } else {
            @Suppress("DEPRECATION")
            v.setPadding(base[0] + insets.systemWindowInsetLeft, base[1] + insets.systemWindowInsetTop,
                base[2] + insets.systemWindowInsetRight, base[3] + insets.systemWindowInsetBottom)
        }
        insets
    }
    requestApplyInsets()
}
