package com.swordfish.lemuroid.app.shared.emucorex

import android.content.Context

object EmuCoreXSettings {
    private const val PREFERENCES = "emucorex_settings"
    private const val KEY_PS2_BACKEND_ENABLED = "ps2_backend_emucorex"

    fun isEnabled(context: Context): Boolean =
        context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
            .getBoolean(KEY_PS2_BACKEND_ENABLED, false)

    fun setEnabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_PS2_BACKEND_ENABLED, enabled)
            .apply()
    }
}
