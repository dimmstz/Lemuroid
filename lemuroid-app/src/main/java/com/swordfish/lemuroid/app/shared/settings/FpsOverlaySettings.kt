package com.swordfish.lemuroid.app.shared.settings

import java.util.Locale

/**
 * Per-system/per-core preference for the host FPS overlay.
 */
object FpsOverlaySettings {
    fun preferenceKey(systemId: String, coreId: String): String =
        "pref_fps_overlay_${systemId.lowercase(Locale.ROOT)}_${coreId.lowercase(Locale.ROOT)}"
}
