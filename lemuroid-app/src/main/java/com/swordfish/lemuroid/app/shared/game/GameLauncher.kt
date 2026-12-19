package com.swordfish.lemuroid.app.shared.game

import android.app.Activity
import android.content.Intent
import com.swordfish.lemuroid.R
import com.swordfish.lemuroid.app.shared.emucorex.EmuCoreXActivity
import com.swordfish.lemuroid.app.shared.emucorex.EmuCoreXRuntime
import com.swordfish.lemuroid.app.shared.emucorex.EmuCoreXSettings
import com.swordfish.lemuroid.app.shared.main.GameLaunchTaskHandler
import com.swordfish.lemuroid.common.displayToast
import com.swordfish.lemuroid.lib.core.CoresSelection
import com.swordfish.lemuroid.lib.library.GameSystem
import com.swordfish.lemuroid.lib.library.SystemID
import com.swordfish.lemuroid.lib.library.db.entity.Game
import kotlinx.coroutines.DelicateCoroutinesApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.GlobalScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import timber.log.Timber

class GameLauncher(
    private val coresSelection: CoresSelection,
    private val gameLaunchTaskHandler: GameLaunchTaskHandler,
) {
    @OptIn(DelicateCoroutinesApi::class)
    fun launchGameAsync(
        activity: Activity,
        game: Game,
        loadSave: Boolean,
        leanback: Boolean,
    ): Boolean {
        if (GameProcessLock.isHeldByAnotherProcess(activity.applicationContext)) {
            activity.displayToast(R.string.game_process_another_game_running)
            return false
        }

        GlobalScope.launch {
            try {
                val system = GameSystem.findById(game.systemId)
                gameLaunchTaskHandler.handleGameStart(activity.applicationContext)

                val isPs2 = system.id == SystemID.PS2
                val enginePackaged = isPs2 && EmuCoreXRuntime.isPackaged(activity)
                val useEmuCoreX = isPs2 && EmuCoreXSettings.isEnabled(activity)
                Timber.i(
                    "Game routing: game=${game.fileName}, system=${system.id.name}, " +
                        "enginePackaged=$enginePackaged, emuCoreXEnabled=$useEmuCoreX, " +
                        "destination=${if (useEmuCoreX) "EmuCoreXActivity/PCSX2" else "Libretro"}",
                )

                if (useEmuCoreX && !enginePackaged) {
                    withContext(Dispatchers.Main.immediate) {
                        activity.displayToast(com.swordfish.lemuroid.ext.R.string.game_loader_error_load_core)
                    }
                    Timber.e("PCSX2 was selected but its native libraries/resources are not packaged")
                    return@launch
                }

                val coreConfig = if (isPs2 && useEmuCoreX) {
                    null
                } else {
                    coresSelection.getCoreConfigForSystem(system)
                }

                withContext(Dispatchers.Main.immediate) {
                    if (useEmuCoreX) {
                        Timber.i("Launching PCSX2 through EmuCoreXActivity for ${game.fileName}")
                        activity.startActivityForResult(
                            Intent(activity, EmuCoreXActivity::class.java).apply {
                                putExtra(EmuCoreXActivity.EXTRA_GAME, game)
                                putExtra(EmuCoreXActivity.EXTRA_LOAD_SAVE, loadSave)
                            },
                            BaseGameActivity.REQUEST_PLAY_GAME,
                        )
                    } else {
                        val selectedCoreConfig = checkNotNull(coreConfig) {
                            "Libretro core configuration was not resolved for ${system.id.name}"
                        }
                        Timber.i(
                            "Launching Libretro core=${selectedCoreConfig.coreID.coreName} " +
                                "for ${game.fileName}",
                        )
                        BaseGameActivity.launchGame(activity, selectedCoreConfig, game, loadSave, leanback)
                    }
                }
            } catch (error: Throwable) {
                Timber.e(error, "Unable to route game launch for ${game.fileName}")
                withContext(Dispatchers.Main.immediate) {
                    activity.displayToast(R.string.game_loader_error_load_game)
                }
            }
        }

        return true
    }
}
