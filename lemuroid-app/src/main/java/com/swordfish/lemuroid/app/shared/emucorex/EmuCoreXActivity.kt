package com.swordfish.lemuroid.app.shared.emucorex

import android.net.Uri
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.system.Os
import android.system.OsConstants
import android.view.KeyEvent
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.widget.FrameLayout
import android.widget.TextView
import com.sbro.emucorex.core.NativeApp
import com.swordfish.lemuroid.app.shared.ImmersiveActivity
import com.swordfish.lemuroid.lib.library.db.entity.Game
import com.swordfish.lemuroid.lib.storage.DirectoriesManager
import java.io.File
import java.util.concurrent.Executors
import javax.inject.Inject

/**
 * Dedicated non-Libretro host for EmuCoreX. ARMSX2 continues to use GameActivity.
 * This first host stage supports local paths, seekable SAF descriptors and physical keys.
 */
class EmuCoreXActivity : ImmersiveActivity(), SurfaceHolder.Callback {
    @Inject lateinit var directoriesManager: DirectoriesManager

    private val nativeExecutor = Executors.newSingleThreadExecutor()
    private lateinit var game: Game
    private lateinit var surfaceView: SurfaceView
    private var gameDescriptor: ParcelFileDescriptor? = null
    private var surfaceGeneration = 0L
    private var bootRequested = false
    private var destroyed = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        game = intent.getSerializableExtra(EXTRA_GAME) as? Game ?: run {
            finish()
            return
        }

        try {
            check(EmuCoreXRuntime.isPackaged(this)) {
                "EmuCoreX ainda não foi incluído neste APK."
            }
            val systemDirectory = directoriesManager.getSystemDirectory()
            val bios = File(systemDirectory, "pcsx2/bios/scph10000.bin")
            check(bios.isFile && bios.length() > 0L) {
                "BIOS do PlayStation 2 não encontrada. Importe scph10000.bin nas configurações do Lemuroid."
            }
            EmuCoreXRuntime.initialize(this, systemDirectory)
            surfaceView = SurfaceView(this).apply {
                keepScreenOn = true
                holder.addCallback(this@EmuCoreXActivity)
                isFocusable = true
                isFocusableInTouchMode = true
            }
            setContentView(FrameLayout(this).apply { addView(surfaceView) })
        } catch (error: Exception) {
            showFatalError(error.message ?: "Falha ao iniciar o EmuCoreX.")
        }
    }

    override fun surfaceCreated(holder: SurfaceHolder) {
        if (destroyed) return
        surfaceGeneration += 1
        runCatching { NativeApp.onNativeSurfaceCreated() }
            .onFailure { showFatalError("Falha ao criar a superfície gráfica: ${it.message}") }
    }

    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
        if (destroyed || width <= 0 || height <= 0) return
        val generation = surfaceGeneration
        runCatching {
            NativeApp.onNativeSurfaceChanged(
                holder.surface,
                width,
                height,
                windowManager.defaultDisplay.refreshRate,
                generation,
            )
        }.onFailure {
            showFatalError("Falha ao configurar a tela: ${it.message}")
            return
        }

        if (!bootRequested) {
            bootRequested = true
            nativeExecutor.execute {
                try {
                    val gamePath = resolveGamePath(game.fileUri)
                    val started = NativeApp.runVMThread(gamePath)
                    if (!started) {
                        val detail = NativeApp.getLastBootError().orEmpty()
                        runOnUiThread {
                            showFatalError(detail.ifBlank { "O EmuCoreX não conseguiu iniciar este jogo." })
                        }
                    }
                } catch (error: Exception) {
                    runOnUiThread {
                        showFatalError(error.message ?: "Não foi possível abrir o arquivo do jogo.")
                    }
                }
            }
        }
    }

    override fun surfaceDestroyed(holder: SurfaceHolder) {
        if (destroyed) return
        runCatching { NativeApp.onNativeSurfaceDestroyed(surfaceGeneration) }
    }

    override fun onPause() {
        if (runCatching { NativeApp.hasValidVm() }.getOrDefault(false)) {
            runCatching { NativeApp.pause() }
        }
        super.onPause()
    }

    override fun onResume() {
        super.onResume()
        if (runCatching { NativeApp.hasValidVm() }.getOrDefault(false)) {
            runCatching { NativeApp.resume() }
        }
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        if (runCatching { NativeApp.hasValidVm() }.getOrDefault(false)) {
            NativeApp.onHostKeyEvent(keyCode, true)
            return true
        }
        return super.onKeyDown(keyCode, event)
    }

    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean {
        if (runCatching { NativeApp.hasValidVm() }.getOrDefault(false)) {
            NativeApp.onHostKeyEvent(keyCode, false)
            return true
        }
        return super.onKeyUp(keyCode, event)
    }

    override fun onDestroy() {
        destroyed = true
        nativeExecutor.execute {
            runCatching { NativeApp.shutdown() }
            gameDescriptor?.close()
            gameDescriptor = null
        }
        nativeExecutor.shutdown()
        super.onDestroy()
    }

    private fun resolveGamePath(fileUri: String): String {
        val uri = Uri.parse(fileUri)
        return when (uri.scheme?.lowercase()) {
            null -> fileUri
            "file" -> uri.path ?: error("Caminho local do jogo inválido.")
            "content" -> {
                val descriptor = contentResolver.openFileDescriptor(uri, "r")
                    ?: error("O provedor não conseguiu abrir o arquivo do jogo.")
                try {
                    Os.lseek(descriptor.fileDescriptor, 0L, OsConstants.SEEK_CUR)
                } catch (error: Exception) {
                    descriptor.close()
                    error("Este arquivo está em um provedor sem acesso aleatório; copie a ISO para o armazenamento local.")
                }
                gameDescriptor?.close()
                gameDescriptor = descriptor
                "/proc/self/fd/${descriptor.fd}"
            }
            else -> error("Formato de URI não suportado: ${uri.scheme}")
        }
    }

    private fun showFatalError(message: String) {
        if (isFinishing || destroyed) return
        setContentView(TextView(this).apply {
            text = message
            textSize = 16f
            setPadding(32, 32, 32, 32)
        })
    }

    companion object {
        const val EXTRA_GAME = "com.swordfish.lemuroid.extra.EMUCOREX_GAME"
    }
}
