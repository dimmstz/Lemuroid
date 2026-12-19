package com.sbro.emucorex.core

import android.view.Surface

/**
 * Minimal JNI contract for the pinned EmuCoreX native runtime.
 *
 * Keep this package and the @JvmStatic signatures aligned with
 * upstream native_app_jni.cpp. Optional integrations are safe no-op
 * callbacks until the Lemuroid host adapters are connected.
 */
object NativeApp {
    @JvmStatic external fun initialize(path: String, apiVer: Int)
    @JvmStatic external fun setSystemCaBundlePath(path: String)
    @JvmStatic external fun setNativeCrashLogFilePath(path: String)

    @JvmStatic external fun runVMThread(path: String): Boolean
    @JvmStatic external fun onNativeSurfaceCreated()
    @JvmStatic external fun onNativeSurfaceChanged(
        surface: Surface,
        width: Int,
        height: Int,
        refreshRate: Float,
        generation: Long,
    )
    @JvmStatic external fun onNativeSurfaceDestroyed(generation: Long)

    @JvmStatic external fun setPadButton(padIndex: Int, index: Int, range: Int, pressed: Boolean)
    @JvmStatic external fun onHostKeyEvent(keyCode: Int, pressed: Boolean)
    @JvmStatic external fun resetKeyStatus()
    @JvmStatic external fun pause()
    @JvmStatic external fun resume()
    @JvmStatic external fun shutdown()
    @JvmStatic external fun hasValidVm(): Boolean
    @JvmStatic external fun getGameSerial(): String?
    @JvmStatic external fun getSaveStatePathForFile(path: String, slot: Int): String?
    @JvmStatic external fun saveStateToSlot(slot: Int): Boolean
    @JvmStatic external fun loadStateFromSlot(slot: Int): Boolean
    @JvmStatic external fun getLastBootError(): String?

    // JNI callback contract. Haptics are wired to the host input manager later.
    @JvmStatic fun onPadVibration(index: Int, largeMotor: Float, smallMotor: Float) = Unit

    @JvmStatic fun onRetroAchievementsNotification(
        kind: String,
        title: String,
        description: String,
        image: String,
    ) = Unit

    @JvmStatic fun onRetroAchievementsNotificationV2(
        type: Int,
        title: String,
        description: String,
        duration: Int,
        image: String,
        sound: String,
        flags: Int,
    ) = Unit

    @JvmStatic fun onRetroAchievementsIndicator(
        state: Int,
        value: Int,
        active: Boolean,
        badge: String,
        title: String,
        description: String,
    ) = Unit

    @JvmStatic fun onRetroAchievementsSound(path: String) = Unit

    @JvmStatic fun resolveArcadeAssetUri(manifestUri: String, assetName: String): String? = null
    @JvmStatic fun openContentUri(filename: String): Int = -1
}
