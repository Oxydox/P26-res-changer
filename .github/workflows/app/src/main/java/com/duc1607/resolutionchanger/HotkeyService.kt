package com.duc1607.resolutionchanger

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import android.view.inputmethod.InputMethodManager
import android.view.KeyEvent
import android.view.accessibility.AccessibilityEvent
import android.widget.Toast
import java.util.concurrent.Executors

/**
 * Toggles the ticked resolutions when the chosen key is pressed inside a chosen app (not while
 * typing), and restores the default resolution after leaving those apps.
 */
class HotkeyService : AccessibilityService() {
    companion object {
        const val KEY_HOTKEY = "hotkey_code"
        const val KEY_LEARNING = "hotkey_learning"
        const val KEY_MODIFIER = "hotkey_modifier" // None, Shift, Alt or Ctrl
        const val KEY_PRESS = "hotkey_press" // Single, Double or Long
        const val KEY_LONG_MS = "hotkey_long_ms"
        const val KEY_DOUBLE_MS = "hotkey_double_ms"
        const val DEFAULT_LONG_MS = 500
        const val DEFAULT_DOUBLE_MS = 400
        private const val KEY_CHANGED = "hotkey_changed_resolution"
        private const val EXIT_CHECK_DELAY_MS = 500L
        const val KEY_COOLDOWN_MS = "hotkey_cooldown_ms"
        const val DEFAULT_COOLDOWN_MS = 1500

        /** System windows that can cover an app without the user leaving it. */
        private val OVERLAY_PACKAGES = setOf(
            "android",
            "com.android.systemui",
            "com.android.intentresolver",
            "com.android.permissioncontroller",
            "com.google.android.permissioncontroller",
            "com.android.providers.media.module",
            "com.google.android.providers.media.module",
            "com.google.android.photopicker",
        )
    }

    private val handler = Handler(Looper.getMainLooper())

    /** One thread, so resolution changes run in order. */
    private val worker = Executors.newSingleThreadExecutor()

    private val exitCheck = Runnable { restoreIfLeft() }

    private fun prefs() = getSharedPreferences(ResolutionControl.PREFS_NAME, Context.MODE_PRIVATE)

    private fun isTyping(): Boolean =
        windows.any { it.type == AccessibilityWindowInfo.TYPE_INPUT_METHOD } ||
            rootInActiveWindow?.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)?.isEditable == true

    private fun restoreIfLeft() {
        if (!prefs().getBoolean(KEY_CHANGED, false)) return
        val current = rootInActiveWindow?.packageName?.toString() ?: return
        if (current in ResolutionControl.getTargetApps(this) || current in OVERLAY_PACKAGES) return
        val keyboards = getSystemService(InputMethodManager::class.java).enabledInputMethodList
        if (keyboards.any { it.packageName == current }) return

        prefs().edit().putBoolean(KEY_CHANGED, false).apply()
        ResolutionControl.setCurrentIndex(this, 0)
        val default = ResolutionControl.allResolutions(this).first()
        worker.execute {
            val wm = ResolutionControl.getWindowManagerInterface(applicationContext)
            changeResolutionWithIWindowManager(wm, default.width, default.height)
        }
    }

    private var lastTrigger = 0L
    private var firstPressAt = 0L
    private var longPress: Runnable? = null

    private fun cancelLongPress() {
        longPress?.let { handler.removeCallbacks(it) }
        longPress = null
    }

    private fun modifierMatches(event: KeyEvent, modifier: String): Boolean {
        // A modifier key used as the hotkey sets its own meta state.
        if (KeyEvent.isModifierKey(event.keyCode)) return true
        return event.isShiftPressed == (modifier == "Shift") &&
            event.isAltPressed == (modifier == "Alt") &&
            event.isCtrlPressed == (modifier == "Ctrl")
    }

    private fun trigger() {
        if (rootInActiveWindow?.packageName?.toString() !in ResolutionControl.getTargetApps(this)) return
        val now = SystemClock.elapsedRealtime()
        if (now - lastTrigger < prefs().getInt(KEY_COOLDOWN_MS, DEFAULT_COOLDOWN_MS)) return
        lastTrigger = now
        prefs().edit().putBoolean(KEY_CHANGED, true).apply()
        worker.execute { ResolutionControl.toggleNext(applicationContext) }
    }

    /** Key whose release must also be swallowed. */
    private var heldKey = 0

    override fun onKeyEvent(event: KeyEvent): Boolean {
        val code = event.keyCode
        if (event.action == KeyEvent.ACTION_UP) {
            if (code != heldKey) return false
            heldKey = 0
            cancelLongPress()
            return true
        }
        if (code == KeyEvent.KEYCODE_BACK || code == KeyEvent.KEYCODE_HOME ||
            code == KeyEvent.KEYCODE_POWER) return false

        val prefs = prefs()
        val modifier = prefs.getString(KEY_MODIFIER, "None") ?: "None"
        if (prefs.getBoolean(KEY_LEARNING, false)) {
            // With a modifier chosen, wait for the key pressed along with it.
            if (modifier != "None" && KeyEvent.isModifierKey(code)) return false
            prefs.edit().putInt(KEY_HOTKEY, code).putBoolean(KEY_LEARNING, false).apply()
            heldKey = code
            Toast.makeText(this, "Hotkey saved: ${KeyEvent.keyCodeToString(code)}", Toast.LENGTH_SHORT).show()
            return true
        }

        if (code != prefs.getInt(KEY_HOTKEY, 0)) return false
        val app = rootInActiveWindow?.packageName?.toString()
        if (app !in ResolutionControl.getTargetApps(this)) return false
        if (isTyping() || !modifierMatches(event, modifier)) return false
        heldKey = code
        if (event.repeatCount > 0) return true

        when (prefs.getString(KEY_PRESS, "Single")) {
            "Long" -> {
                cancelLongPress()
                longPress = Runnable { trigger() }.also { handler.postDelayed(it, prefs.getInt(KEY_LONG_MS, DEFAULT_LONG_MS).toLong()) }
            }
            "Double" -> {
                val now = SystemClock.elapsedRealtime()
                if (now - firstPressAt <= prefs.getInt(KEY_DOUBLE_MS, DEFAULT_DOUBLE_MS)) {
                    firstPressAt = 0L
                    trigger()
                } else {
                    firstPressAt = now
                }
            }
            else -> trigger()
        }
        return true
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        handler.removeCallbacks(exitCheck)
        handler.postDelayed(exitCheck, EXIT_CHECK_DELAY_MS)
    }

    override fun onInterrupt() {}

    override fun onDestroy() {
        handler.removeCallbacks(exitCheck)
        cancelLongPress()
        worker.shutdown()
        super.onDestroy()
    }
}
