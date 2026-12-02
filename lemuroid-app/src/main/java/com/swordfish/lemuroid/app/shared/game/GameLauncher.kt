package com.swordfish.lemuroid.app.shared.game

import android.app.Activity
import android.content.Intent
import android.widget.Toast
import com.swordfish.lemuroid.R
import com.swordfish.lemuroid.app.shared.main.GameLaunchTaskHandler
import com.swordfish.lemuroid.app.shared.emucorex.EmuCoreXActivity
import com.swordfish.lemuroid.app.shared.emucorex.EmuCoreXSettings
import com.swordfish.lemuroid.common.displayToast
import com.swordfish.lemuroid.lib.core.CoresSelection
import com.swordfish.lemuroid.lib.library.GameSystem
import com.swordfish.lemuroid.lib.library.SystemID
import com.swordfish.lemuroid.lib.library.db.entity.Game
import kotlinx.coroutines.DelicateCoroutinesApi
import kotlinx.coroutines.GlobalScope
import kotlinx.coroutines.launch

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
            val system = GameSystem.findById(game.systemId)
            gameLaunchTaskHandler.handleGameStart(activity.applicationContext)

            if (system.id == SystemID.PS2 && EmuCoreXSettings.isEnabled(activity)) {
                if (loadSave) {
                    activity.runOnUiThread {
                        Toast.makeText(
                            activity,
                            "O EmuCoreX ainda não carrega os saves automáticos do ARMSX2.",
                            Toast.LENGTH_LONG,
                        ).show()
                    }
                    return@launch
                }
                activity.startActivityForResult(
                    Intent(activity, EmuCoreXActivity::class.java).putExtra(
                        EmuCoreXActivity.EXTRA_GAME,
                        game,
                    ),
                    BaseGameActivity.REQUEST_PLAY_GAME,
                )
                return@launch
            }

            val coreConfig = coresSelection.getCoreConfigForSystem(system)
            BaseGameActivity.launchGame(activity, coreConfig, game, loadSave, leanback)
        }

        return true
    }
}
