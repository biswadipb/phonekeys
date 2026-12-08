package com.phonekeys

import android.content.Context
import android.content.SharedPreferences

/** All user settings, stored in SharedPreferences. Call [init] once (done in each Activity). */
object Prefs {
    const val MODE_PHONE = "phone"
    const val MODE_QWERTY = "qwerty"
    /** Landscape, full laptop layout (MacBook or PC). */
    const val MODE_LAPTOP = "laptop"

    private lateinit var sp: SharedPreferences

    fun init(context: Context) {
        if (!::sp.isInitialized) {
            sp = context.applicationContext.getSharedPreferences("settings", Context.MODE_PRIVATE)
        }
    }

    private fun bool(key: String, def: Boolean) = sp.getBoolean(key, def)
    private fun setBool(key: String, v: Boolean) = sp.edit().putBoolean(key, v).apply()

    /** "phone" = the phone's own keyboard app; "qwerty" = PhoneKeys' built‑in full‑screen keyboard. */
    var typingMode: String
        get() = sp.getString("typing_mode", MODE_QWERTY) ?: MODE_QWERTY
        set(v) = sp.edit().putString("typing_mode", v).apply()

    var themeId: String
        get() = sp.getString("theme", "dark") ?: "dark"
        set(v) = sp.edit().putString("theme", v).apply()

    /** Built‑in keyboard height as a percentage of the screen height. */
    var keyboardHeightPct: Int
        get() = sp.getInt("kb_height", 46)
        set(v) = sp.edit().putInt("kb_height", v.coerceIn(MIN_HEIGHT, MAX_HEIGHT)).apply()

    var glideTyping: Boolean
        get() = bool("glide", true)
        set(v) = setBool("glide", v)
    var glideTrail: Boolean
        get() = bool("glide_trail", true)
        set(v) = setBool("glide_trail", v)
    var suggestions: Boolean
        get() = bool("suggestions", true)
        set(v) = setBool("suggestions", v)
    var autocorrect: Boolean
        get() = bool("autocorrect", true)
        set(v) = setBool("autocorrect", v)
    var autoCapitalize: Boolean
        get() = bool("autocap", true)
        set(v) = setBool("autocap", v)
    var doubleSpacePeriod: Boolean
        get() = bool("double_space", true)
        set(v) = setBool("double_space", v)
    var numberRow: Boolean
        get() = bool("number_row", false)
        set(v) = setBool("number_row", v)
    var keyPopup: Boolean
        get() = bool("key_popup", true)
        set(v) = setBool("key_popup", v)
    var vibrate: Boolean
        get() = bool("vibrate", true)
        set(v) = setBool("vibrate", v)
    var sound: Boolean
        get() = bool("sound", false)
        set(v) = setBool("sound", v)
    var macRows: Boolean
        get() = bool("mac_rows", true)
        set(v) = setBool("mac_rows", v)
    var rgbMode: String
        get() = sp.getString("rgb_mode", RgbLighting.OFF) ?: RgbLighting.OFF
        set(v) = sp.edit().putString("rgb_mode", v).apply()
    var rgbColor: Int
        get() = sp.getInt("rgb_color", RgbLighting.colors[4])
        set(v) = sp.edit().putInt("rgb_color", v).apply()
    /** 1 (slow) … 5 (fast). */
    var rgbSpeed: Int
        get() = sp.getInt("rgb_speed", 3)
        set(v) = sp.edit().putInt("rgb_speed", v).apply()
    var rgbLabels: Boolean
        get() = bool("rgb_labels", true)
        set(v) = setBool("rgb_labels", v)
    var keepScreenOn: Boolean
        get() = bool("keep_screen_on", true)
        set(v) = setBool("keep_screen_on", v)
    var hideSystemBars: Boolean
        get() = bool("immersive", true)
        set(v) = setBool("immersive", v)

    /** "mac", "windows" or "linux": picks key labels and shortcuts. Wi‑Fi sets it automatically. */
    var computerOs: String
        get() = sp.getString("computer_os", "mac") ?: "mac"
        set(v) = sp.edit().putString("computer_os", v).apply()

    /** Let the phone's own keyboard app predict and autocorrect (phone‑keyboard mode). */
    var phoneImeSuggestions: Boolean
        get() = bool("ime_suggestions", false)
        set(v) = setBool("ime_suggestions", v)

    /** Words the user typed that weren't in the dictionary, so they stop being "corrected". */
    var learnedWords: Set<String>
        get() = sp.getStringSet("learned", emptySet()) ?: emptySet()
        set(v) = sp.edit().putStringSet("learned", v).apply()

    const val MIN_HEIGHT = 28
    const val MAX_HEIGHT = 80
}
