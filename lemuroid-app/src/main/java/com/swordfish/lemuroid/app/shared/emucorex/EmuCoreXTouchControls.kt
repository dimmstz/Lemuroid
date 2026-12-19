package com.swordfish.lemuroid.app.shared.emucorex

import android.view.KeyEvent
import android.os.Handler
import android.os.Looper
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.layout.layoutId
import androidx.compose.ui.platform.LocalConfiguration
import androidx.constraintlayout.compose.ConstraintLayout
import com.swordfish.lemuroid.app.mobile.feature.game.GameScreenLayout
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import com.swordfish.touchinput.radial.LemuroidPadTheme
import com.swordfish.touchinput.radial.LocalLemuroidPadTheme
import com.swordfish.touchinput.radial.settings.TouchControllerID
import com.swordfish.touchinput.radial.settings.TouchControllerSettingsManager
import gg.padkit.PadKit
import gg.padkit.inputevents.InputEvent

/**
 * DualShock touch layout for the PCSX2 host.
 * Reuses the exact PSX DualShock controls from Lemuroid's ARMSX2 touch UI.
 */
@Composable
internal fun EmuCoreXTouchControls(
    onInputEvents: (List<InputEvent>) -> Unit,
) {
    val settings = remember { TouchControllerSettingsManager.Settings() }
    val controller = remember { TouchControllerID.getConfig(TouchControllerID.PSX_DUALSHOCK) }
    val padTheme = remember { LemuroidPadTheme() }
    val configuration = LocalConfiguration.current
    val isLandscape = configuration.screenWidthDp > configuration.screenHeightDp

    // Use the same layout constraints as ARMSX2's MobileGameScreen.
    CompositionLocalProvider(LocalLemuroidPadTheme provides padTheme) {
        PadKit(
            modifier = Modifier.fillMaxSize(),
            onInputEvents = onInputEvents,
        ) {
            val padKitScope = this
            ConstraintLayout(
                modifier = Modifier.fillMaxSize(),
                constraintSet = GameScreenLayout.buildConstraintSet(isLandscape, true),
            ) {
                Box(Modifier.layoutId(GameScreenLayout.CONSTRAINTS_GAME_VIEW))
                with(padKitScope) {
                    controller.leftComposable(
                        padKitScope,
                        Modifier.layoutId(GameScreenLayout.CONSTRAINTS_LEFT_PAD),
                        settings,
                    )
                    controller.rightComposable(
                        padKitScope,
                        Modifier.layoutId(GameScreenLayout.CONSTRAINTS_RIGHT_PAD),
                        settings,
                    )
                }
            }
        }
    }
}

/**
 * Translate PadKit events into PCSX2 pad writes.
 * ARMSX2 uses the same DualShock layout and PCSX2 half-axis identifiers:
 * left 110..113 and right 120..123. Axis pressure is 0..255.
 */
internal class EmuCoreXVirtualInput(
    private val onMenuRequest: () -> Unit,
    private val dispatch: (Int, Int, Boolean) -> Unit,
) {
    private val mainHandler = Handler(Looper.getMainLooper())
    private var menuLongPressTriggered = false
    private val menuLongPress = Runnable {
        menuLongPressTriggered = true
        onMenuRequest()
    }
    private val heldDpadKeys = mutableSetOf<Int>()
    private val axisValues = mutableMapOf<Int, Int>()

    fun handle(events: List<InputEvent>) {
        events.forEach { event ->
            when (event) {
                is InputEvent.Button -> {
                    if (event.id == KeyEvent.KEYCODE_BUTTON_MODE) {
                        if (event.pressed) {
                            menuLongPressTriggered = false
                            mainHandler.removeCallbacks(menuLongPress)
                            mainHandler.postDelayed(menuLongPress, 500L)
                        } else {
                            mainHandler.removeCallbacks(menuLongPress)
                            // The menu control is a gesture, not a native PS2 pad button.
                        }
                    } else {
                        dispatch(event.id, 0, event.pressed)
                    }
                }
                is InputEvent.DiscreteDirection ->
                    updateDpad(event.direction.x, event.direction.y)
                is InputEvent.ContinuousDirection ->
                    updateStick(event.id, event.direction.x, event.direction.y)
            }
        }
    }

    fun releaseAll() {
        mainHandler.removeCallbacks(menuLongPress)
        menuLongPressTriggered = false
        heldDpadKeys.toList().forEach { dispatch(it, 0, false) }
        heldDpadKeys.clear()
        axisValues.keys.toList().forEach { code -> dispatch(code, 0, false) }
        axisValues.clear()
    }

    private fun updateDpad(x: Float, y: Float) {
        val next = buildSet {
            if (y < -0.35f) add(KeyEvent.KEYCODE_DPAD_UP)
            if (y > 0.35f) add(KeyEvent.KEYCODE_DPAD_DOWN)
            if (x < -0.35f) add(KeyEvent.KEYCODE_DPAD_LEFT)
            if (x > 0.35f) add(KeyEvent.KEYCODE_DPAD_RIGHT)
        }
        (heldDpadKeys - next).forEach { dispatch(it, 0, false) }
        (next - heldDpadKeys).forEach { dispatch(it, 0, true) }
        heldDpadKeys.clear()
        heldDpadKeys.addAll(next)
    }

    private fun updateStick(id: Int, x: Float, y: Float) {
        val codes = when (id) {
            1 -> intArrayOf(111, 113, 112, 110)
            2 -> intArrayOf(121, 123, 122, 120)
            else -> return
        }
        val nx = x.coerceIn(-1f, 1f)
        val ny = y.coerceIn(-1f, 1f)
        val next = intArrayOf(
            if (nx > 0f) (nx * 255f).toInt() else 0,
            if (nx < 0f) (-nx * 255f).toInt() else 0,
            if (ny > 0f) (ny * 255f).toInt() else 0,
            if (ny < 0f) (-ny * 255f).toInt() else 0,
        )
        codes.indices.forEach { index ->
            val code = codes[index]
            val value = next[index]
            if (axisValues[code] != value) {
                dispatch(code, value, value > 0)
                axisValues[code] = value
            }
        }
    }
}
