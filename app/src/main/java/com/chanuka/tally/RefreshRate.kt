package com.chanuka.tally

import android.app.Activity
import android.os.Build
import android.view.Display

/**
 * Asks the phone for its highest refresh rate (120 Hz or more where the screen
 * supports it) at the current resolution. Battery saver can still cap this.
 */
fun Activity.requestHighestRefreshRate() {
    val display: Display = (if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        display
    } else {
        @Suppress("DEPRECATION")
        windowManager.defaultDisplay
    }) ?: return

    val current = display.mode
    val best = display.supportedModes
        .filter { it.physicalWidth == current.physicalWidth && it.physicalHeight == current.physicalHeight }
        .maxByOrNull { it.refreshRate }
        ?: return

    window.attributes = window.attributes.apply { preferredDisplayModeId = best.modeId }
}
