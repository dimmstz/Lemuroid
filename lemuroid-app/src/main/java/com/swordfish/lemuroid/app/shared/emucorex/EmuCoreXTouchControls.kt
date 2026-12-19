package com.swordfish.lemuroid.app.shared.emucorex

import android.view.KeyEvent
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import com.swordfish.touchinput.radial.settings.TouchControllerID
import com.swordfish.touchinput.radial.settings.TouchControllerSettingsManager
import gg.padkit.PadKit
import gg.padkit.inputevents.InputEvent

/**
 * DualShock touch layout for the PCSX2 host.
 *
 * Uses Lemuroid's PSX DualShock layout (both analog sticks, stick clicks,
 * pressure buttons, shoulders, face buttons, Start and Select) and the same
 * half-axis codes/range convention used by ARMSX2's Android touch controls.
 */
@Composable
internal fun EmuCoreXTouchControls(
    onInputEvents: (List<InputEvent>) -> Unit,
) {
    val settings = remember { TouchControllerSettingsManager.Settings() }
    val controller = remember { TouchControllerID.getConfig(TouchControllerID.PSX_DUALSHOCK) }

    PadKit(
        modifier = Modifier.fillMaxSize(),
        onInputEvents = onInputEvents,
    ) {
        val padKitScope = this
        Row(modifier = Modifier.fillMaxSize()) {
            val leftModifier = Modifier.weight(1f).fillMaxHeight()
            val rightModifier = Modifier.weight(1f).fillMaxHeight()
            with(padKitScope) {
                controller.leftComposable(padKitScope, leftModifier, settings)
                controller.rightComposable(padKitScope, rightModifier, settings)
            }
        }
    }
}

/**
 * Translate PadKit events into PCSX2 pad writes.
 *
 * ARMSX2 uses these PCSX2 half-axis identifiers for its DualShock 2 sticks:
 * left 110..113 and right 120..123. Axis pressure is 0..32767.
 */
internal class EmuCoreXVirtualInput(
    private val dispatch: (Int, Int, Boolean) -> Unit,
) {
    private val heldDpadKeys = mutableSetOf<Int>()
    private val axisValues = mutableMapOf<Int, Int>()

    fun handle(events: List<InputEvent>) {
        events.forEach { event ->
            when (event) {
                is InputEvent.Button -> dispatch(event.id, 0, event.pressed)
                is InputEvent.DiscreteDirection ->
                    updateDpad(event.direction.x, event.direction.y)
                is InputEvent.ContinuousDirection ->
                    updateStick(event.id, event.direction.x, event.direction.y)
            }
        }
    }

    fun releaseAll() {
        heldDpadKeys.toList().forEach { dispatch(it, 0, false) }
        heldDpadKeys.clear()
        axisValues.toMap().forEach { (code, value) ->
            if (value != 0) dispatch(code, 0, false)
        }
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
            1 -> intArrayOf(111, 113, 112, 110) // left: +X, -X, +Y, -Y
            2 -> intArrayOf(121, 123, 122, 120) // right: +X, -X, +Y, -Y
            else -> return
        }
        val nx = x.coerceIn(-1f, 1f)
        val ny = y.coerceIn(-1f, 1f)
        val next = intArrayOf(
            if (nx > 0f) (nx * 32767f).toInt() else 0,
            if (nx < 0f) (-nx * 32767f).toInt() else 0,
            if (ny > 0f) (ny * 32767f).toInt() else 0,
            if (ny < 0f) (-ny * 32767f).toInt() else 0,
        )
        codes.indices.forEach { index ->
            val code = codes[index]
            val value = next[index]
            if (axisValues[code] != value) {
                dispatch(code, ((value * 255f) / 32767f).toInt(), value > 0)
                axisValues[code] = value
            }
        }
    }
}
