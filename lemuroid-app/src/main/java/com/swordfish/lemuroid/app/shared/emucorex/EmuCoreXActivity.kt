package com.swordfish.lemuroid.app.shared.emucorex

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.system.Os
import android.system.OsConstants
import android.util.Log
import android.view.KeyEvent
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.widget.FrameLayout
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import android.widget.TextView
import androidx.activity.OnBackPressedCallback
import com.sbro.emucorex.core.NativeApp
import com.swordfish.lemuroid.app.shared.ImmersiveActivity
import com.swordfish.lemuroid.app.mobile.feature.game.GameService
import com.swordfish.lemuroid.app.shared.game.BaseGameActivity
import com.swordfish.lemuroid.app.shared.GameMenuContract
import com.swordfish.lemuroid.app.mobile.feature.gamemenu.GameMenuActivity
import com.swordfish.lemuroid.lib.library.SystemCoreConfig
import com.swordfish.touchinput.radial.sensors.TiltConfiguration
import com.swordfish.lemuroid.lib.library.db.entity.Game
import com.swordfish.lemuroid.lib.storage.DirectoriesManager
import java.io.File
import java.util.concurrent.TimeUnit
import javax.inject.Inject

/**
 * Dedicated non-Libretro host for EmuCoreX. ARMSX2 continues to use GameActivity.
 * Native surface, VM, input and shutdown calls are serialized on one executor.
 */
class EmuCoreXActivity : ImmersiveActivity(), SurfaceHolder.Callback {
    @Inject lateinit var directoriesManager: DirectoriesManager

    private val nativeExecutor = java.util.concurrent.Executors.newSingleThreadExecutor()
    private val virtualInput by lazy {
        EmuCoreXVirtualInput(onMenuRequest = { openGameMenu() }) { index, range, pressed ->
            if (bootRequested && !destroyed) {
                nativeExecutor.execute {
                    runCatching { NativeApp.setPadButton(0, index, range, pressed) }
                        .onFailure { Log.e(tag, "Virtual pad input dispatch failed", it) }
                }
            }
        }
    }
    private val startGameTime = System.currentTimeMillis()
    private val tag = "EmuCoreXActivity"
    private lateinit var game: Game
    private lateinit var systemCoreConfig: SystemCoreConfig
    private var shouldLoadAutoSave = false
    private lateinit var surfaceView: SurfaceView
    private var gameDescriptor: ParcelFileDescriptor? = null
    private var surfaceGeneration = 0L
    @Volatile private var bootRequested = false
    @Volatile private var autoSaveQueued = false
    @Volatile private var destroyed = false
    @Volatile private var nativeSurfaceCreated = false
    @Volatile private var nativeSurfaceDestroyed = false
    @Volatile private var fatalError: String? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Match BaseGameActivity: keep the game process lifecycle under GameService.
        GameService.startService(applicationContext, intent)
        shouldLoadAutoSave = intent.getBooleanExtra(EXTRA_LOAD_SAVE, false)
        systemCoreConfig = intent.getSerializableExtra(EXTRA_SYSTEM_CORE_CONFIG) as? SystemCoreConfig ?: run {
            setResult(Activity.RESULT_CANCELED)
            finish()
            return
        }
        game = intent.getSerializableExtra(EXTRA_GAME) as? Game ?: run {
            setResult(Activity.RESULT_CANCELED)
            finish()
            return
        }

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (fatalError != null) finish() else finishSuccessfully()
            }
        })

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
            EmuCoreXSettings.applySaved(this)
            surfaceView = SurfaceView(this).apply {
                keepScreenOn = true
                holder.addCallback(this@EmuCoreXActivity)
                isFocusable = true
                isFocusableInTouchMode = true
            }
            val touchControlsView = ComposeView(this).apply {
                setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
                setContent {
                    EmuCoreXTouchControls { events -> virtualInput.handle(events) }
                }
            }
            val gameContainer = FrameLayout(this).apply {
                    addView(
                        surfaceView,
                        FrameLayout.LayoutParams(
                            FrameLayout.LayoutParams.MATCH_PARENT,
                            FrameLayout.LayoutParams.MATCH_PARENT,
                        ),
                    )
                    addView(
                        touchControlsView,
                        FrameLayout.LayoutParams(
                            FrameLayout.LayoutParams.MATCH_PARENT,
                            FrameLayout.LayoutParams.MATCH_PARENT,
                        ),
                    )
                    touchControlsView.bringToFront()
                }
            setContentView(gameContainer)
        } catch (error: LinkageError) {
            Log.e(tag, "Native/JNI linkage failed during EmuCoreX initialization", error)
            showFatalError("Falha ao carregar a ponte JNI do EmuCoreX: ${error.message}")
        } catch (error: Exception) {
            Log.e(tag, "EmuCoreX initialization failed", error)
            showFatalError(error.message ?: "Falha ao iniciar o EmuCoreX.")
        }
    }

    override fun surfaceCreated(holder: SurfaceHolder) {
        if (destroyed) return
        surfaceGeneration += 1
        nativeSurfaceCreated = true
        nativeSurfaceDestroyed = false
        nativeExecutor.execute {
            runCatching { NativeApp.onNativeSurfaceCreated() }
                .onFailure { error ->
                    runOnUiThread { showFatalError("Falha ao criar a superfície gráfica: ${error.message}") }
                }
        }
    }

    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
        if (destroyed || width <= 0 || height <= 0) return
        val generation = surfaceGeneration
        nativeExecutor.execute {
            if (destroyed) return@execute
            try {
                NativeApp.onNativeSurfaceChanged(
                    holder.surface,
                    width,
                    height,
                    windowManager.defaultDisplay.refreshRate,
                    generation,
                )
                if (!bootRequested) {
                    bootRequested = true
                    val gamePath = resolveGamePath(game.fileUri)
                    val started = NativeApp.runVMThread(gamePath)
                    if (!started) {
                        val detail = NativeApp.getLastBootError().orEmpty()
                        Log.e(tag, "Native VM boot failed: ${detail.ifBlank { "no native detail" }}")
                        runOnUiThread {
                            showFatalError(detail.ifBlank { "O EmuCoreX não conseguiu iniciar este jogo." })
                        }
                    } else {
                        EmuCoreXSettings.applyLiveOnly(this)
                        // Match Lemuroid's loadSave request; do not load a state on every cold boot.
                        if (shouldLoadAutoSave) {
                            val loaded = EmuCoreXRuntime.tryLoadAutoSave(gamePath)
                            Log.i(tag, "VM started; requested automatic slot-0 save load=$loaded")
                        } else {
                            Log.i(tag, "VM started without an automatic save-load request")
                        }
                    }
                }
            } catch (error: LinkageError) {
                Log.e(tag, "Native/JNI linkage failed while starting game", error)
                runOnUiThread {
                    showFatalError("Falha de ligação JNI do EmuCoreX: ${error.message}")
                }
            } catch (error: Exception) {
                Log.e(tag, "EmuCoreX game startup failed", error)
                runOnUiThread {
                    showFatalError(error.message ?: "Não foi possível abrir o arquivo do jogo.")
                }
            }
        }
    }

    override fun surfaceDestroyed(holder: SurfaceHolder) {
        if (!nativeSurfaceCreated || nativeSurfaceDestroyed) return
        val generation = surfaceGeneration
        try {
            // SurfaceHolder may release the native window as soon as this callback
            // returns. Wait until the native runtime has detached that generation.
            nativeExecutor.submit { NativeApp.onNativeSurfaceDestroyed(generation) }
                .get(10, TimeUnit.SECONDS)
            nativeSurfaceDestroyed = true
        } catch (error: Exception) {
            showFatalError("Falha ao liberar a superfície gráfica: ${error.message}")
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (!hasFocus && bootRequested && !destroyed) {
            virtualInput.releaseAll()
            nativeExecutor.execute { runCatching { NativeApp.resetKeyStatus() } }
        }
    }

    override fun onPause() {
        if (bootRequested && !destroyed) {
            virtualInput.releaseAll()
            if (!autoSaveQueued) {
                autoSaveQueued = true
                nativeExecutor.execute {
                    runCatching { NativeApp.resetKeyStatus() }
                    val saved = runCatching { NativeApp.saveStateToSlot(0) }.getOrDefault(false)
                    Log.i(tag, "Automatic save slot=0 on pause result=$saved")
                    runCatching { NativeApp.pause() }
                }
            } else {
                nativeExecutor.execute {
                    runCatching { NativeApp.resetKeyStatus() }
                    runCatching { NativeApp.pause() }
                }
            }
        }
        super.onPause()
    }

    override fun onResume() {
        super.onResume()
        autoSaveQueued = false
        if (bootRequested && !destroyed) {
            nativeExecutor.execute { runCatching { NativeApp.resume() } }
        }
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        if (keyCode == KeyEvent.KEYCODE_BACK) {
            if (event.repeatCount == 0) finishSuccessfully()
            return true
        }
        // Hardware volume keys belong to Android's audio stream, not the PS2 pad.
        if (keyCode == KeyEvent.KEYCODE_VOLUME_UP ||
            keyCode == KeyEvent.KEYCODE_VOLUME_DOWN ||
            keyCode == KeyEvent.KEYCODE_VOLUME_MUTE
        ) return super.onKeyDown(keyCode, event)

        if (bootRequested && !destroyed) {
            nativeExecutor.execute { runCatching { NativeApp.onHostKeyEvent(keyCode, true) } }
            return true
        }
        return super.onKeyDown(keyCode, event)
    }

    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean {
        if (keyCode == KeyEvent.KEYCODE_BACK) return true
        if (keyCode == KeyEvent.KEYCODE_VOLUME_UP ||
            keyCode == KeyEvent.KEYCODE_VOLUME_DOWN ||
            keyCode == KeyEvent.KEYCODE_VOLUME_MUTE
        ) return super.onKeyUp(keyCode, event)

        if (bootRequested && !destroyed) {
            nativeExecutor.execute { runCatching { NativeApp.onHostKeyEvent(keyCode, false) } }
            return true
        }
        return super.onKeyUp(keyCode, event)
    }

    override fun onDestroy() {
        destroyed = true
        val shutdown = nativeExecutor.submit {
            try {
                // Persist the final game state before detaching the surface or shutting down PCSX2.
                if (bootRequested && runCatching { NativeApp.hasValidVm() }.getOrDefault(false)) {
                    val saved = runCatching { NativeApp.saveStateToSlot(0) }.getOrDefault(false)
                    Log.i(tag, "Final automatic save slot=0 before shutdown result=$saved")
                }
                if (nativeSurfaceCreated && !nativeSurfaceDestroyed) {
                    runCatching { NativeApp.onNativeSurfaceDestroyed(surfaceGeneration) }
                    nativeSurfaceDestroyed = true
                }
                runCatching { NativeApp.shutdown() }
                    .onFailure { Log.e(tag, "Native PCSX2 shutdown failed", it) }
            } finally {
                runCatching { gameDescriptor?.close() }
                gameDescriptor = null
            }
        }
        nativeExecutor.shutdown()
        try {
            // Do not ask GameService to terminate the :game process until native cleanup has completed.
            shutdown.get(30, TimeUnit.SECONDS)
        } catch (error: Exception) {
            Log.e(tag, "Timed out waiting for PCSX2 shutdown; requesting game-process termination", error)
        } finally {
            GameService.requestTermination()
        }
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
        runOnUiThread {
            if (isFinishing || destroyed || fatalError != null) return@runOnUiThread
            fatalError = message
            setResult(
                BaseGameActivity.RESULT_ERROR,
                Intent().putExtra(BaseGameActivity.PLAY_GAME_RESULT_ERROR, message),
            )
            setContentView(TextView(this).apply {
                text = "$message\n\nToque para fechar."
                textSize = 16f
                setPadding(32, 32, 32, 32)
                setOnClickListener { finish() }
            })
        }
    }


    private fun openGameMenu() {
        if (isFinishing || destroyed || fatalError != null || !bootRequested) return
        val menuIntent = Intent(this, GameMenuActivity::class.java).apply {
            putExtra(GameMenuContract.EXTRA_CORE_OPTIONS, emptyArray<com.swordfish.lemuroid.app.shared.coreoptions.LemuroidCoreOption>())
            putExtra(GameMenuContract.EXTRA_ADVANCED_CORE_OPTIONS, emptyArray<com.swordfish.lemuroid.app.shared.coreoptions.LemuroidCoreOption>())
            putExtra(GameMenuContract.EXTRA_GAME, game)
            putExtra(GameMenuContract.EXTRA_SYSTEM_CORE_CONFIG, systemCoreConfig)
            putExtra(GameMenuContract.EXTRA_AUDIO_ENABLED, true)
            putExtra(GameMenuContract.EXTRA_FAST_FORWARD_SUPPORTED, false)
            putExtra(GameMenuContract.EXTRA_FAST_FORWARD, false)
            putExtra(GameMenuContract.EXTRA_DISKS, 0)
            putExtra(GameMenuContract.EXTRA_CURRENT_DISK, 0)
            putExtra(GameMenuContract.EXTRA_CURRENT_TILT_CONFIG, TiltConfiguration.Disabled)
            putExtra(GameMenuContract.EXTRA_TILT_ALL_CONFIGS, emptyArray<TiltConfiguration>())
        }
        startActivityForResult(menuIntent, BaseGameActivity.DIALOG_REQUEST)
        overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out)
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != BaseGameActivity.DIALOG_REQUEST || resultCode != Activity.RESULT_OK) return
        if (data?.getBooleanExtra(GameMenuContract.RESULT_QUIT, false) == true) {
            finishSuccessfully()
        }
    }

    private fun finishSuccessfully() {
        if (isFinishing || fatalError != null) return
        setResult(
            Activity.RESULT_OK,
            Intent().apply {
                putExtra(BaseGameActivity.PLAY_GAME_RESULT_SESSION_DURATION, System.currentTimeMillis() - startGameTime)
                putExtra(BaseGameActivity.PLAY_GAME_RESULT_GAME, game)
                putExtra(BaseGameActivity.PLAY_GAME_RESULT_LEANBACK, false)
            },
        )
        finish()
    }

    companion object {
        const val EXTRA_GAME = "com.swordfish.lemuroid.extra.EMUCOREX_GAME"
        const val EXTRA_LOAD_SAVE = "com.swordfish.lemuroid.extra.EMUCOREX_LOAD_SAVE"
        const val EXTRA_SYSTEM_CORE_CONFIG = "com.swordfish.lemuroid.extra.EMUCOREX_SYSTEM_CORE_CONFIG"
    }
}
