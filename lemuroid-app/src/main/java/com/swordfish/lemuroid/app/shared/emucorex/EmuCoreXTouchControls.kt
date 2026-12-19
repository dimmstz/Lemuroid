package com.swordfish.lemuroid.app.shared.emucorex

import android.view.KeyEvent
import androidx.compose.foundation.layout.Modifier
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.weight
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import com.swordfish.touchinput.radial.layouts.PSXLeft
import com.swordfish.touchinput.radial.layouts.PSXRight
import com.swordfish.touchinput.radial.settings.TouchControllerID
import com.swordfish.touchinput.radial.settings.TouchControllerSettingsManager
import gg.padkit.PadKit
import gg.padkit.inputevents.InputEvent

/**
 * Lemuroid's native PSX touch layout hosted over the PCSX2 surface.
 *
 * Button events are forwarded through the same Android-key bridge used by
 * physical keys. The PSX layout intentionally uses the digital D-pad; analog
 * axes are not advertised until the native analog-axis mapping is available.
 */
@Composable
internal fun EmuCoreXTouchControls(
    onInputEvents: (List<InputEvent>) -> Unit,
) {
    val settings = remember { TouchControllerSettingsManager.Settings() }
    val controller = remember { TouchControllerID.getConfig(TouchControllerID.PSX) }

    PadKit(
        modifier = Modifier.fillMaxSize(),
        onInputEvents = onInputEvents,
    ) {
        Row(modifier = Modifier.fillMaxSize()) {
            controller.leftComposable(
                Modifier.weight(1f).fillMaxHeight(),
                settings,
            )
            controller.rightComposable(
                Modifier.weight(1f).fillMaxHeight(),
                settings,
            )
        }
    }
}

/**
 * Convert Lemuroid's virtual-pad events to Android key events. NativeApp's
 * host-key JNI entry point is also used for hardware-key input in the activity.
 */
internal class EmuCoreXVirtualInput(
    private val dispatch: (Int, Boolean) -> Unit,
) {
    private val heldDpadKeys = mutableSetOf<Int>()

    fun handle(events: List<InputEvent>) {
        events.forEach { event ->
            when (event) {
                is InputEvent.Button -> dispatch(event.id, event.pressed)
                is InputEvent.DiscreteDirection -> updateDpad(event.direction.x, event.direction.y)
                is InputEvent.ContinuousDirection -> updateDpad(event.direction.x, event.direction.y)
            }
        }
    }

    fun releaseAll() {
        heldDpadKeys.toList().forEach { dispatch(it, false) }
        heldDpadKeys.clear()
    }

    private fun updateDpad(x: Float, y: Float) {
        val next = buildSet {
            if (y < -0.35f) add(KeyEvent.KEYCODE_DPAD_UP)
            if (y > 0.35f) add(KeyEvent.KEYCODE_DPAD_DOWN)
            if (x < -0.35f) add(KeyEvent.KEYCODE_DPAD_LEFT)
            if (x > 0.35f) add(KeyEvent.KEYCODE_DPAD_RIGHT)
        }
        (heldDpadKeys - next).forEach { dispatch(it, false) }
        (next - heldDpadKeys).forEach { dispatch(it, true) }
        heldDpadKeys.clear()
        heldDpadKeys.addAll(next)
    }
}
