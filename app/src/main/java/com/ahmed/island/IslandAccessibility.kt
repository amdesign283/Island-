package com.ahmed.island

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.view.accessibility.AccessibilityEvent

/**
 * Only hosts the island window (TYPE_ACCESSIBILITY_OVERLAY), which is the type that can
 * appear above the lock screen. It does not read the screen content.
 */
class IslandAccessibility : AccessibilityService() {

    override fun onServiceConnected() {
        super.onServiceConnected()
        IslandHub.setA11y(this)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {}

    override fun onInterrupt() {}

    override fun onUnbind(intent: Intent?): Boolean {
        IslandHub.setA11y(null)
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        IslandHub.setA11y(null)
        super.onDestroy()
    }
}
