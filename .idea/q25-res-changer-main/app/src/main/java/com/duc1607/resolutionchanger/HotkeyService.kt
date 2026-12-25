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
        private const val KEY_CHANGED = "hotkey_changed_resolution"
        private const val EXIT_CHECK_DELAY_MS = 500L
        private const val COOLDOWN_MS = 1500L // change this to adjust the cooldown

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

        val prefs = prefs()
        if (prefs.getBoolean(KEY_LEARNING, false)) {
            prefs.edit().putInt(KEY_HOTKEY, code).putBoolean(KEY_LEARNING, false).apply()
            heldKey = code
            Toast.makeText(this, "Hotkey saved: ${KeyEvent.keyCodeToString(code)}", Toast.LENGTH_SHORT).show()
            return true
        }

        if (code != prefs.getInt(KEY_HOTKEY, 0)) return false
        val app = rootInActiveWindow?.packageName?.toString()
        if (app !in ResolutionControl.getTargetApps(this)) return false
        if (isTyping()) return false
        heldKey = code
        val now = SystemClock.elapsedRealtime()
        if (event.repeatCount == 0 && now - lastTrigger >= COOLDOWN_MS) {
            lastTrigger = now
            prefs.edit().putBoolean(KEY_CHANGED, true).apply()
            worker.execute { ResolutionControl.toggleNext(applicationContext) }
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
        worker.shutdown()
        super.onDestroy()
    }
}
