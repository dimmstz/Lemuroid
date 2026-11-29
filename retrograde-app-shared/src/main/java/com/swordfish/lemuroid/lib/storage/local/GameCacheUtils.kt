package com.swordfish.lemuroid.lib.storage.local

import android.content.Context
import com.swordfish.lemuroid.lib.library.db.entity.DataFile
import com.swordfish.lemuroid.lib.library.db.entity.Game
import java.io.File

object GameCacheUtils {
    fun getDataFileForGame(
        folderName: String,
        context: Context,
        game: Game,
        dataFile: DataFile,
    ): File {
        val gamesCacheDir =
            getCacheDirForGame(
                folderName,
                game,
                context,
                preferredFileNames = listOf(game.fileName, dataFile.fileName),
            )
        return File(gamesCacheDir, dataFile.fileName)
    }

    fun getCacheFileForGame(
        folderName: String,
        context: Context,
        game: Game,
        requiredSpace: Long = 0L,
    ): File {
        val gamesCacheDir =
            getCacheDirForGame(
                folderName,
                game,
                context,
                requiredSpace = requiredSpace,
                preferredFileNames = listOf(game.fileName),
            )
        return File(gamesCacheDir, game.fileName)
    }

    /**
     * Prefer the volume that already contains this game's cache. Otherwise choose
     * the app cache volume with the most usable space, including removable volumes.
     * This avoids rejecting large SAF ROMs just because the primary internal cache
     * partition is smaller than the ROM.
     */
    private fun getCacheDirForGame(
        folderName: String,
        game: Game,
        context: Context,
        requiredSpace: Long = 0L,
        preferredFileNames: List<String> = emptyList(),
    ): File {
        val gamesCachePath = buildPath(folderName, game.systemId)
        val roots =
            (
                listOf(context.cacheDir) +
                    context.externalCacheDirs.filterNotNull() +
                    context.getExternalFilesDirs("rom-cache").filterNotNull()
            ).distinctBy { it.absoluteFile.normalize().path }

        val candidates =
            roots.map { root ->
                File(root, gamesCachePath).apply { mkdirs() }
            }

        val existingCacheDir =
            candidates.firstOrNull { directory ->
                preferredFileNames.any { File(directory, it).exists() }
            }
        if (existingCacheDir != null) return existingCacheDir

        return candidates.maxByOrNull { it.usableSpace }
            ?: File(context.cacheDir, gamesCachePath).apply { mkdirs() }
    }

    private fun buildPath(vararg chunks: String): String {
        return chunks.joinToString(separator = File.separator)
    }
}
