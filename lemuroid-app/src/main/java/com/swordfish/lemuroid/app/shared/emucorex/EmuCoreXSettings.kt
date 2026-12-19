package com.swordfish.lemuroid.app.shared.emucorex

import android.content.Context

object EmuCoreXSettings {
    private const val PREFERENCES = "emucorex_settings"
    // Versioned key: first install with the native engine packaged should use PCSX2
    // automatically instead of silently falling back to the ARMSX2 Libretro core.
    private const val KEY_PS2_BACKEND_ENABLED = "ps2_backend_emucorex_v2"

    fun isEnabled(context: Context): Boolean {
        val preferences = context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
        return preferences.getBoolean(
            KEY_PS2_BACKEND_ENABLED,
            EmuCoreXRuntime.isPackaged(context),
        )
    }

    fun setEnabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_PS2_BACKEND_ENABLED, enabled)
            .apply()
    }
}
