/*
 * LocalGameLibraryProvider.kt
 *
 * Copyright (C) 2017 Retrograde Project
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <http://www.gnu.org/licenses/>.
 */

package com.swordfish.lemuroid.lib.storage.local

import android.content.Context
import android.net.Uri
import androidx.core.net.toUri
import androidx.leanback.preference.LeanbackPreferenceFragment
import com.swordfish.lemuroid.common.kotlin.extractEntryToFile
import com.swordfish.lemuroid.common.kotlin.isZipped
import com.swordfish.lemuroid.lib.R
import com.swordfish.lemuroid.lib.library.db.entity.DataFile
import com.swordfish.lemuroid.lib.library.db.entity.Game
import com.swordfish.lemuroid.lib.preferences.SharedPreferencesHelper
import com.swordfish.lemuroid.lib.storage.BaseStorageFile
import com.swordfish.lemuroid.lib.storage.DirectoriesManager
import com.swordfish.lemuroid.lib.storage.RomFiles
import com.swordfish.lemuroid.lib.storage.StorageFile
import com.swordfish.lemuroid.lib.storage.StorageProvider
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import java.io.File
import java.io.InputStream
import java.util.zip.ZipInputStream
import java.util.zip.ZipFile
import timber.log.Timber

class LocalStorageProvider(
    private val context: Context,
    private val directoriesManager: DirectoriesManager,
) : StorageProvider {
    override val id: String = "local"

    override val name: String = context.getString(R.string.local_storage)

    override val uriSchemes = listOf("file")

    override val prefsFragmentClass: Class<LeanbackPreferenceFragment>? = null

    override val enabledByDefault = true

    override fun listBaseStorageFiles(): Flow<List<BaseStorageFile>> =
        walkDirectory(getExternalFolder() ?: directoriesManager.getInternalRomsDirectory())

    override fun getStorageFile(baseStorageFile: BaseStorageFile): StorageFile? {
        return DocumentFileParser.parseDocumentFile(context, baseStorageFile)
    }

    private fun getExternalFolder(): File? {
        val prefString = context.getString(R.string.pref_key_legacy_external_folder)
        val preferenceManager = SharedPreferencesHelper.getLegacySharedPreferences(context)
        return preferenceManager.getString(prefString, null)?.let { File(it) }
    }

    private fun walkDirectory(rootDirectory: File): Flow<List<BaseStorageFile>> =
        flow {
            val directories = mutableListOf(rootDirectory)

            while (directories.isNotEmpty()) {
                val directory = directories.removeAt(0)
                val groups =
                    directory.listFiles()
                        ?.filterNot { it.name.startsWith(".") }
                        ?.groupBy { it.isDirectory } ?: mapOf()

                val newDirectories = groups[true] ?: listOf()
                val newFiles = groups[false] ?: listOf()

                directories.addAll(newDirectories)
                emit((newFiles.map { BaseStorageFile(it.name, it.length(), it.toUri(), it.path) }))
            }
        }

    // There is no need to handle anything. Data file have to be in the same directory for detection we expect them
    // to still be there.
    private fun getDataFile(dataFile: DataFile): File {
        val dataFilePath = Uri.parse(dataFile.fileUri).path
        return File(dataFilePath)
    }

    private fun getGameRom(game: Game): File {
        val gamePath = Uri.parse(game.fileUri).path
        val originalFile = File(gamePath)
        if (!originalFile.isZipped() || originalFile.name == game.fileName) {
            return originalFile
        }

        val cacheFile = GameCacheUtils.getCacheFileForGame(LOCAL_STORAGE_CACHE_SUBFOLDER, context, game)
        if (cacheFile.exists()) {
            return cacheFile
        }

        if (originalFile.isZipped()) {
            val stream = ZipInputStream(originalFile.inputStream())
            stream.extractEntryToFile(game.fileName, cacheFile)
        }

        return cacheFile
    }

    private fun extractPlayStationCueSet(archive: File, game: Game): List<File> {
        if (!archive.isFile || !archive.name.endsWith(".zip", ignoreCase = true)) return emptyList()

        return runCatching {
            ZipFile(archive).use { zip ->
                val entries = zip.entries().asSequence().filterNot { it.isDirectory }.toList()
                val target = game.fileName.substringAfterLast('/').substringAfterLast('\\')
                val filePattern = Regex("""(?im)^\s*FILE\s+["']?([^"']+?)["']?\s+(?:BINARY|MOTOROLA|AIFF|WAVE)""")
                val cueEntry = if (target.endsWith(".cue", true)) {
                    entries.firstOrNull { it.name.substringAfterLast('/').equals(target, true) }
                } else {
                    entries.firstOrNull { entry ->
                        entry.name.endsWith(".cue", true) &&
                            zip.getInputStream(entry).bufferedReader().use { reader ->
                                filePattern.findAll(reader.readText()).any {
                                    it.groupValues[1].trim().substringAfterLast('/').equals(target, true)
                                }
                            }
                    }
                } ?: return@use emptyList()

                val cueText = zip.getInputStream(cueEntry).bufferedReader().use { it.readText() }
                val references = filePattern.findAll(cueText).map { it.groupValues[1].trim() }.toList()
                if (references.isEmpty()) return@use emptyList()

                val trackEntries = references.map { reference ->
                    entries.firstOrNull { it.name.equals(reference, true) }
                        ?: entries.firstOrNull {
                            it.name.substringAfterLast('/').equals(reference.substringAfterLast('/'), true)
                        }
                        ?: return@use emptyList()
                }
                val cacheDir = GameCacheUtils.getCacheDirectoryForGame(LOCAL_STORAGE_CACHE_SUBFOLDER, context, game)
                cacheDir.mkdirs()
                val cueName = cueEntry.name.substringAfterLast('/')
                val cueOutput = File(cacheDir, cueName)
                val trackOutputs = trackEntries.map { File(cacheDir, it.name.substringAfterLast('/')) }
                val cached = cueOutput.isFile && cueOutput.length() > 0L &&
                    trackOutputs.all { it.isFile && it.length() > 0L }
                if (!cached) {
                    val rewrittenCue = filePattern.replace(cueText) { match ->
                        match.groupValues[0].replace(
                            match.groupValues[1],
                            match.groupValues[1].substringBeforeLast('/', match.groupValues[1]),
                        )
                    }
                    cueOutput.writeText(rewrittenCue)
                    trackEntries.zip(trackOutputs).forEach { (entry, output) ->
                        zip.getInputStream(entry).use { input ->
                            output.outputStream().use { outputStream -> input.copyTo(outputStream) }
                        }
                    }
                }
                Timber.i("PS1 archive extracted as CUE set: cue=${cueOutput.name}, tracks=${trackOutputs.size}")
                listOf(cueOutput) + trackOutputs
            }
        }.onFailure { Timber.w(it, "Failed to extract PS1 CUE/BIN set from ZIP") }
            .getOrDefault(emptyList())
    }

    override fun getGameRomFiles(
        game: Game,
        dataFiles: List<DataFile>,
        allowVirtualFiles: Boolean,
    ): RomFiles {
        val archivedCueSet = if (game.systemId.equals("psx", ignoreCase = true)) {
            extractPlayStationCueSet(File(Uri.parse(game.fileUri).path), game)
        } else {
            emptyList()
        }
        val romFiles = if (archivedCueSet.isNotEmpty()) {
            archivedCueSet
        } else {
            listOf(getGameRom(game)) + dataFiles.map { getDataFile(it) }
        }
        return RomFiles.Standard(romFiles)
    }

    override fun getInputStream(uri: Uri): InputStream {
        return File(uri.path).inputStream()
    }

    companion object {
        const val LOCAL_STORAGE_CACHE_SUBFOLDER = "local-storage-games"
    }
}
