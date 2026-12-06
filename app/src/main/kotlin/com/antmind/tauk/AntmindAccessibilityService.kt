package com.antmind.tauk

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.view.accessibility.AccessibilityEvent
import android.widget.Toast

/**
 * Allows one immediate tap after the user confirms it in the floating assistant.
 * It never taps in response to a screen event or runs an action loop.
 */
class AntmindAccessibilityService : AccessibilityService() {

    @Volatile
    private var lastExternalPackage: String? = null

    @Volatile
    private var lastExternalPackageAt: Long = 0L

    @Volatile
    private var lastGestureAt: Long = 0L

    private val gestureCooldownMs = 1500L

    companion object {
        const val THE_ANTS_PACKAGE = "com.star.union.planetant"

        @Volatile
        var instance: AntmindAccessibilityService? = null
            private set
    }

    /** True only while Android reports The Ants as the foreground window. */
    fun isTheAntsForeground(): Boolean =
        lastExternalPackage == THE_ANTS_PACKAGE

    private fun canDispatchFor(expectedPackage: String?): Boolean {
        if (expectedPackage != THE_ANTS_PACKAGE) return false
        if (!isTheAntsForeground()) return false
        val now = android.os.SystemClock.elapsedRealtime()
        // The target must still be The Ants at the moment this gesture is requested.
        if (now - lastExternalPackageAt > 120_000L) return false
        if (now - lastGestureAt < gestureCooldownMs) return false
        lastGestureAt = now
        return true
    }

    /** Mark the actual ANTMIND dashboard Activity as foreground; overlays do not call this. */
    fun markAntmindDashboardVisible(visible: Boolean) {
        if (visible) {
            lastExternalPackage = packageName
            lastExternalPackageAt = android.os.SystemClock.elapsedRealtime()
        } else if (lastExternalPackage == packageName) {
            lastExternalPackage = null
            lastExternalPackageAt = 0L
        }
    }

    /** Refreshes the target timestamp only when The Ants is still the foreground app. */
    fun markTargetReviewed(expectedPackage: String): Boolean {
        if (expectedPackage != THE_ANTS_PACKAGE || !isTheAntsForeground()) return false
        lastExternalPackageAt = android.os.SystemClock.elapsedRealtime()
        return true
    }

    override fun onServiceConnected() {
        lastExternalPackage = null
        lastExternalPackageAt = 0L
        instance = this
        Toast.makeText(this, "ANTMIND accessibility connected. Open The Ants to activate.", Toast.LENGTH_SHORT).show()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // Window-state changes identify app switches. Ignore generic window changes,
        // which can be caused by ANTMIND's own floating overlay.
        if (event?.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return

        // Record every foreground-window change, including ANTMIND, launcher,
        // and System UI. Never keep The Ants as the target after switching away.
        val changedPackage = event.packageName?.toString()?.takeIf { it.isNotBlank() }
        // ANTMIND's floating TYPE_APPLICATION_OVERLAY belongs to this package too.
        // Ignore its window event; MainActivity explicitly marks itself as foreground.
        if (changedPackage == packageName) return
        lastExternalPackage = changedPackage
        lastExternalPackageAt = android.os.SystemClock.elapsedRealtime()
    }

    override fun onInterrupt() {
        // No queued or repeating actions exist.
    }

    override fun onDestroy() {
        if (instance === this) instance = null
        super.onDestroy()
    }

    fun targetAppPackage(): String? =
        THE_ANTS_PACKAGE.takeIf { isTheAntsForeground() }

    fun dispatchOneApprovedTap(xPercent: Int, yPercent: Int, expectedPackage: String): Boolean {
        if (!canDispatchFor(expectedPackage)) return false

        val metrics = android.util.DisplayMetrics()
        val manager = getSystemService(WINDOW_SERVICE) as android.view.WindowManager
        @Suppress("DEPRECATION")
        manager.defaultDisplay.getRealMetrics(metrics)

        val x = metrics.widthPixels * xPercent.coerceIn(0, 100) / 100f
        val y = metrics.heightPixels * yPercent.coerceIn(0, 100) / 100f
        val path = Path().apply { moveTo(x, y) }
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0, 100))
            .build()

        return dispatchGesture(gesture, object : GestureResultCallback() {
            override fun onCompleted(gestureDescription: GestureDescription?) {
                Toast.makeText(this@AntmindAccessibilityService, "Android completed the one-tap gesture", Toast.LENGTH_SHORT).show()
            }

            override fun onCancelled(gestureDescription: GestureDescription?) {
                Toast.makeText(this@AntmindAccessibilityService, "Android cancelled the tap gesture", Toast.LENGTH_LONG).show()
            }
        }, null)
    }

    fun dispatchOneScroll(expectedPackage: String): Boolean {
        if (!canDispatchFor(expectedPackage)) return false
        val metrics = android.util.DisplayMetrics()
        val manager = getSystemService(WINDOW_SERVICE) as android.view.WindowManager
        @Suppress("DEPRECATION")
        manager.defaultDisplay.getRealMetrics(metrics)
        val x = metrics.widthPixels * 0.5f
        val startY = metrics.heightPixels * 0.78f
        val endY = metrics.heightPixels * 0.32f
        val path = Path().apply {
            moveTo(x, startY)
            lineTo(x, endY)
        }
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0, 420))
            .build()
        return dispatchGesture(gesture, object : GestureResultCallback() {
            override fun onCompleted(gestureDescription: GestureDescription?) {
                Toast.makeText(this@AntmindAccessibilityService, "One screen scroll completed. ANTMIND will scan the new view.", Toast.LENGTH_SHORT).show()
            }
            override fun onCancelled(gestureDescription: GestureDescription?) {
                Toast.makeText(this@AntmindAccessibilityService, "Screen scroll was cancelled.", Toast.LENGTH_SHORT).show()
            }
        }, null)
    }

}