package com.swordfish.lemuroid.app.shared.emucorex

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.sbro.emucorex.core.NativeApp
import com.swordfish.lemuroid.R

internal object EmuCoreXSettings {
    private const val PREFS = "pcsx2_runtime_settings"
    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun applySaved(context: Context) {
        val p = prefs(context)
        NativeApp.beginSettingsBatch()
        try {
            NativeApp.renderGpu(p.getInt("renderer", 14))
            NativeApp.renderUpscalemultiplier(p.getFloat("resolution", 1.0f))
            NativeApp.setAspectRatio(p.getInt("aspect_ratio", 1))
            setBool("EmuCore", "EnableWideScreenPatches", p.getBoolean("widescreen_patches", true))
            setBool("EmuCore/GS", "VsyncEnable", p.getBoolean("vsync", true))
            setBool("EmuCore/GS", "OsdShowFPS", p.getBoolean("show_fps", false))
            setInt("EmuCore/GS", "MaxAnisotropy", p.getInt("anisotropy", 0))
            setInt("EmuCore/GS", "TextureFiltering", p.getInt("texture_filtering", 2))
            setInt("EmuCore/GS", "AccurateBlendingUnit", p.getInt("blending", 1))
            setBool("EmuCore/GS", "Mipmap", p.getBoolean("mipmap", true))
            setBool("EmuCore/GS", "HWMipmap", p.getBoolean("hardware_mipmap", true))
            setBool("EmuCore", "EnableFastBoot", p.getBoolean("fast_boot", true))
            setBool("EmuCore/Speedhacks", "vuThread", p.getBoolean("mtvu", true))
            setInt("EmuCore/Speedhacks", "EECycleRate", p.getInt("cycle_rate", 0))
            setInt("EmuCore/Speedhacks", "EECycleSkip", p.getInt("cycle_skip", 0))
            setBool("EmuCore/CPU/Recompiler", "EnableEE", p.getBoolean("ee_recompiler", true))
            setBool("EmuCore/CPU/Recompiler", "EnableIOP", p.getBoolean("iop_recompiler", true))
            setBool("EmuCore/CPU/Recompiler", "EnableVU0", p.getBoolean("vu0_recompiler", true))
            setBool("EmuCore/CPU/Recompiler", "EnableVU1", p.getBoolean("vu1_recompiler", true))
            setBool("EmuCore/CPU/Recompiler", "EnableFastmem", p.getBoolean("fastmem", true))
            setBool("EmuCore/CPU/Recompiler", "EnableVUAot", p.getBoolean("vu_aot", true))
        } finally {
            NativeApp.endSettingsBatch()
        }
        NativeApp.setFrameLimitEnabled(p.getBoolean("frame_limit", true))
    }

    fun applyLiveOnly(context: Context) {
        val p = prefs(context)
        NativeApp.setFrameSkip(p.getInt("frame_skip", 0))
        NativeApp.setFrameLimitEnabled(p.getBoolean("frame_limit", true))
        NativeApp.setTurboModeEnabled(p.getBoolean("turbo", false))
    }

    fun saveInt(context: Context, key: String, value: Int) {
        prefs(context).edit().putInt(key, value).apply()
    }
    fun saveFloat(context: Context, key: String, value: Float) {
        prefs(context).edit().putFloat(key, value).apply()
    }
    fun saveBoolean(context: Context, key: String, value: Boolean) {
        prefs(context).edit().putBoolean(key, value).apply()
    }
    fun applySavedAfterEdit(context: Context) = applySaved(context)

    private fun setBool(section: String, key: String, value: Boolean) {
        NativeApp.setSetting(section, key, "bool", value.toString())
    }
    private fun setInt(section: String, key: String, value: Int) {
        NativeApp.setSetting(section, key, "int", value.toString())
    }
}

private data class PCSX2Choice(val label: String, val value: String)

@Composable
internal fun EmuCoreXSettingsScreen() {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("pcsx2_runtime_settings", Context.MODE_PRIVATE) }
    var renderer by remember { mutableStateOf(prefs.getInt("renderer", 14).toString()) }
    var resolution by remember { mutableStateOf(prefs.getFloat("resolution", 1.0f).toString()) }
    var aspect by remember { mutableStateOf(prefs.getInt("aspect_ratio", 1).toString()) }
    var widescreenPatches by remember { mutableStateOf(prefs.getBoolean("widescreen_patches", true)) }
    var frameSkip by remember { mutableStateOf(prefs.getInt("frame_skip", 0).toString()) }
    var anisotropy by remember { mutableStateOf(prefs.getInt("anisotropy", 0).toString()) }
    var textureFiltering by remember { mutableStateOf(prefs.getInt("texture_filtering", 2).toString()) }
    var blending by remember { mutableStateOf(prefs.getInt("blending", 1).toString()) }
    var cycleRate by remember { mutableStateOf(prefs.getInt("cycle_rate", 0).toString()) }
    var cycleSkip by remember { mutableStateOf(prefs.getInt("cycle_skip", 0).toString()) }
    var vsync by remember { mutableStateOf(prefs.getBoolean("vsync", true)) }
    var showFps by remember { mutableStateOf(prefs.getBoolean("show_fps", false)) }
    var mipmap by remember { mutableStateOf(prefs.getBoolean("mipmap", true)) }
    var hardwareMipmap by remember { mutableStateOf(prefs.getBoolean("hardware_mipmap", true)) }
    var fastBoot by remember { mutableStateOf(prefs.getBoolean("fast_boot", true)) }
    var frameLimit by remember { mutableStateOf(prefs.getBoolean("frame_limit", true)) }
    var turbo by remember { mutableStateOf(prefs.getBoolean("turbo", false)) }
    var mtvu by remember { mutableStateOf(prefs.getBoolean("mtvu", true)) }
    var eeRecompiler by remember { mutableStateOf(prefs.getBoolean("ee_recompiler", true)) }
    var iopRecompiler by remember { mutableStateOf(prefs.getBoolean("iop_recompiler", true)) }
    var vu0Recompiler by remember { mutableStateOf(prefs.getBoolean("vu0_recompiler", true)) }
    var vu1Recompiler by remember { mutableStateOf(prefs.getBoolean("vu1_recompiler", true)) }
    var fastmem by remember { mutableStateOf(prefs.getBoolean("fastmem", true)) }
    var vuAot by remember { mutableStateOf(prefs.getBoolean("vu_aot", true)) }

    val rendererValue = renderer.toInt()
    val maxScale = remember(rendererValue) {
        runCatching { NativeApp.getMaxUpscaleMultiplier(rendererValue) }.getOrDefault(1).coerceAtLeast(1)
    }
    val resolutionChoices = listOf("0.5", "0.75", "1.0", "1.5", "2.0", "3.0", "4.0", "5.0", "6.0", "8.0")
        .filter { it.toFloat() <= maxScale.toFloat() }
        .ifEmpty { listOf("1.0") }

    Column(
        modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        SettingsSectionTitle(stringResource(R.string.game_menu_performance))
        SettingsSwitch(stringResource(R.string.game_menu_fps_overlay), showFps) {
            showFps = it
            EmuCoreXSettings.saveBoolean(context, "show_fps", it)
            EmuCoreXSettings.applySavedAfterEdit(context)
        }

        SettingsSectionTitle("Vídeo e gráficos")
        SettingsDropdown("Renderizador", renderer, listOf(
            PCSX2Choice("Vulkan", "14"), PCSX2Choice("OpenGL", "12"), PCSX2Choice("Software", "13"),
        )) {
            renderer = it
            EmuCoreXSettings.saveInt(context, "renderer", it.toInt())
            EmuCoreXSettings.applySavedAfterEdit(context)
            val selectedRendererMax = runCatching {
                NativeApp.getMaxUpscaleMultiplier(it.toInt())
            }.getOrDefault(1).coerceAtLeast(1)
            if (resolution.toFloatOrNull()?.let { value -> value > selectedRendererMax.toFloat() } == true) {
                resolution = "1.0"
                EmuCoreXSettings.saveFloat(context, "resolution", 1.0f)
                EmuCoreXSettings.applySavedAfterEdit(context)
            }
        }
        SettingsDropdown("Resolução interna", resolution, resolutionChoices.map {
            PCSX2Choice(it + "x", it)
        }) {
            resolution = it
            EmuCoreXSettings.saveFloat(context, "resolution", it.toFloat())
            EmuCoreXSettings.applySavedAfterEdit(context)
        }
        SettingsDropdown("Proporção da tela", aspect, listOf(
            PCSX2Choice("Esticar", "0"), PCSX2Choice("Widescreen (automática)", "1"),
            PCSX2Choice("4:3", "2"), PCSX2Choice("16:9", "3"), PCSX2Choice("10:7", "4"),
        )) {
            aspect = it
            EmuCoreXSettings.saveInt(context, "aspect_ratio", it.toInt())
            EmuCoreXSettings.applySavedAfterEdit(context)
        }
        SettingsSwitch("Patches widescreen para jogos compatíveis", widescreenPatches) {
            widescreenPatches = it
            EmuCoreXSettings.saveBoolean(context, "widescreen_patches", it)
            EmuCoreXSettings.applySavedAfterEdit(context)
        }
        SettingsDropdown("Pulos de quadros", frameSkip, (0..4).map {
            PCSX2Choice(if (it == 0) "Desativado" else it.toString() + " quadro(s)", it.toString())
        }) {
            frameSkip = it
            EmuCoreXSettings.saveInt(context, "frame_skip", it.toInt())
            NativeApp.setFrameSkip(it.toInt())
        }
        SettingsSwitch("Sincronização vertical (VSync)", vsync) {
            vsync = it; EmuCoreXSettings.saveBoolean(context, "vsync", it); EmuCoreXSettings.applySavedAfterEdit(context)
        }
        SettingsDropdown("Filtragem de textura", textureFiltering, listOf(
            PCSX2Choice("Mais próxima", "0"), PCSX2Choice("Forçada", "1"),
            PCSX2Choice("Compatível com PS2", "2"), PCSX2Choice("Forçada (sprites)", "3"),
        )) {
            textureFiltering = it; EmuCoreXSettings.saveInt(context, "texture_filtering", it.toInt())
            EmuCoreXSettings.applySavedAfterEdit(context)
        }
        SettingsDropdown("Filtragem anisotrópica", anisotropy, listOf(
            PCSX2Choice("Desativada", "0"), PCSX2Choice("2x", "2"), PCSX2Choice("4x", "4"),
            PCSX2Choice("8x", "8"), PCSX2Choice("16x", "16"),
        )) {
            anisotropy = it; EmuCoreXSettings.saveInt(context, "anisotropy", it.toInt())
            EmuCoreXSettings.applySavedAfterEdit(context)
        }
        SettingsDropdown("Precisão de mistura", blending, listOf(
            PCSX2Choice("Mínima", "0"), PCSX2Choice("Básica", "1"), PCSX2Choice("Média", "2"),
            PCSX2Choice("Alta", "3"), PCSX2Choice("Completa", "4"), PCSX2Choice("Máxima", "5"),
        )) {
            blending = it; EmuCoreXSettings.saveInt(context, "blending", it.toInt())
            EmuCoreXSettings.applySavedAfterEdit(context)
        }
        SettingsSwitch("Mipmapping", mipmap) {
            mipmap = it; EmuCoreXSettings.saveBoolean(context, "mipmap", it); EmuCoreXSettings.applySavedAfterEdit(context)
        }
        SettingsSwitch("Mipmapping por hardware", hardwareMipmap) {
            hardwareMipmap = it; EmuCoreXSettings.saveBoolean(context, "hardware_mipmap", it)
            EmuCoreXSettings.applySavedAfterEdit(context)
        }

        SettingsSectionTitle("Desempenho")
        SettingsSwitch("Limitador de velocidade", frameLimit) {
            frameLimit = it; EmuCoreXSettings.saveBoolean(context, "frame_limit", it); NativeApp.setFrameLimitEnabled(it)
        }
        SettingsSwitch("Modo turbo", turbo) {
            turbo = it; EmuCoreXSettings.saveBoolean(context, "turbo", it); NativeApp.setTurboModeEnabled(it)
        }
        SettingsDropdown("Ciclo da EE", cycleRate, (-3..3).map {
            PCSX2Choice(if (it == 0) "Padrão" else it.toString(), it.toString())
        }) {
            cycleRate = it; EmuCoreXSettings.saveInt(context, "cycle_rate", it.toInt())
            EmuCoreXSettings.applySavedAfterEdit(context)
        }
        SettingsDropdown("Pulo de ciclo da EE", cycleSkip, (0..3).map {
            PCSX2Choice(if (it == 0) "Desativado" else it.toString(), it.toString())
        }) {
            cycleSkip = it; EmuCoreXSettings.saveInt(context, "cycle_skip", it.toInt())
            EmuCoreXSettings.applySavedAfterEdit(context)
        }
        SettingsSwitch("Fast Boot", fastBoot) {
            fastBoot = it; EmuCoreXSettings.saveBoolean(context, "fast_boot", it); EmuCoreXSettings.applySavedAfterEdit(context)
        }
        SettingsSwitch("MTVU (VU1 em outra thread)", mtvu) {
            mtvu = it; EmuCoreXSettings.saveBoolean(context, "mtvu", it); EmuCoreXSettings.applySavedAfterEdit(context)
        }

        SettingsSectionTitle("CPU e recompiladores")
        SettingsSwitch("Recompilador EE", eeRecompiler) {
            eeRecompiler = it; EmuCoreXSettings.saveBoolean(context, "ee_recompiler", it); EmuCoreXSettings.applySavedAfterEdit(context)
        }
        SettingsSwitch("Recompilador IOP", iopRecompiler) {
            iopRecompiler = it; EmuCoreXSettings.saveBoolean(context, "iop_recompiler", it); EmuCoreXSettings.applySavedAfterEdit(context)
        }
        SettingsSwitch("Recompilador VU0", vu0Recompiler) {
            vu0Recompiler = it; EmuCoreXSettings.saveBoolean(context, "vu0_recompiler", it); EmuCoreXSettings.applySavedAfterEdit(context)
        }
        SettingsSwitch("Recompilador VU1", vu1Recompiler) {
            vu1Recompiler = it; EmuCoreXSettings.saveBoolean(context, "vu1_recompiler", it); EmuCoreXSettings.applySavedAfterEdit(context)
        }
        SettingsSwitch("Fastmem", fastmem) {
            fastmem = it; EmuCoreXSettings.saveBoolean(context, "fastmem", it); EmuCoreXSettings.applySavedAfterEdit(context)
        }
        SettingsSwitch("VU AOT", vuAot) {
            vuAot = it; EmuCoreXSettings.saveBoolean(context, "vu_aot", it); EmuCoreXSettings.applySavedAfterEdit(context)
        }
        Text(
            "Algumas opções gráficas e de CPU podem exigir reiniciar o jogo para o PCSX2 reconstruir o renderizador ou o recompilador.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun SettingsSectionTitle(title: String) {
    Text(title, style = MaterialTheme.typography.titleMedium)
    Spacer(Modifier.fillMaxWidth().height(1.dp).background(MaterialTheme.colorScheme.outlineVariant))
}

@Composable
private fun SettingsDropdown(
    label: String,
    selected: String,
    options: List<PCSX2Choice>,
    onSelected: (String) -> Unit,
) {
    var expanded by remember(label) { mutableStateOf(false) }
    val selectedLabel = options.firstOrNull { it.value == selected }?.label ?: options.firstOrNull()?.label.orEmpty()
    Column {
        Text(label, style = MaterialTheme.typography.bodyMedium)
        Button(onClick = { expanded = true }, modifier = Modifier.fillMaxWidth()) {
            Text(selectedLabel)
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            options.forEach { option ->
                DropdownMenuItem(text = { Text(option.label) }, onClick = {
                    expanded = false
                    onSelected(option.value)
                })
            }
        }
    }
}

@Composable
private fun SettingsSwitch(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
