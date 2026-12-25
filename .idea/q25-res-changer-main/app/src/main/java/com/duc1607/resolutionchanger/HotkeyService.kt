package com.duc1607.resolutionchanger

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.view.KeyEvent
import android.view.accessibility.AccessibilityEvent
import android.widget.Toast
import kotlin.concurrent.thread

/** Toggles the ticked resolutions when the chosen key is pressed inside Instagram. */
class HotkeyService : AccessibilityService() {
    companion object {
        const val KEY_HOTKEY = "hotkey_code"
        const val KEY_LEARNING = "hotkey_learning"
        private const val TARGET_PACKAGE = "com.instagram.android"
    }

    /** Key whose release must also be swallowed. */
    private var heldKey = 0

    override fun onKeyEvent(event: KeyEvent): Boolean {
        val code = event.keyCode
        if (event.action == KeyEvent.ACTION_UP) {
            if (code != heldKey) return false
            heldKey = 0
            return true
        }
        if (code == KeyEvent.KEYCODE_BACK || code == KeyEvent.KEYCODE_HOME ||
            code == KeyEvent.KEYCODE_POWER) return false

        val prefs = getSharedPreferences(ResolutionControl.PREFS_NAME, Context.MODE_PRIVATE)
        if (prefs.getBoolean(KEY_LEARNING, false)) {
            prefs.edit().putInt(KEY_HOTKEY, code).putBoolean(KEY_LEARNING, false).apply()
            heldKey = code
            Toast.makeText(this, "Hotkey saved: ${KeyEvent.keyCodeToString(code)}", Toast.LENGTH_SHORT).show()
            return true
        }

        if (code != prefs.getInt(KEY_HOTKEY, 0)) return false
        if (rootInActiveWindow?.packageName?.toString() != TARGET_PACKAGE) return false
        heldKey = code
        if (event.repeatCount == 0) thread { ResolutionControl.toggleNext(applicationContext) }
        return true
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {}

    override fun onInterrupt() {}
}
