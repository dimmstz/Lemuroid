package com.swordfish.lemuroid.lib.library

import android.net.Uri
import com.swordfish.lemuroid.common.files.readLines
import com.swordfish.lemuroid.lib.storage.BaseStorageFile
import com.swordfish.lemuroid.lib.storage.GroupedStorageFiles
import com.swordfish.lemuroid.lib.storage.StorageProvider
import java.util.Locale

object StorageFilesMerger {
    /** Merge files which belong to the same game. This includes bin/cue files and m3u playlists.*/
    fun mergeDataFiles(
        storageProvider: StorageProvider,
        files: List<BaseStorageFile>,
    ): List<GroupedStorageFiles> {
        val allFiles =
            files
                .associateWith { listOf<BaseStorageFile>() }
                .toMutableMap()

        mergeBinCueFiles(allFiles, storageProvider)
        removeInvalidBinCuePairs(allFiles, storageProvider)
        mergeCompanionSbiFiles(allFiles)
        mergeM3UPlaylists(allFiles, storageProvider)
        removeInvalidM3UPlaylists(allFiles, storageProvider)

        return allFiles.map { GroupedStorageFiles(it.key, it.value) }
    }

    /**
     * Attach a LibCrypt SBI companion to its disc descriptor before the game
     * files are handed to Libretro. Without this association, the SBI remains
     * an independent library item and PCSX-ReARMed cannot read it with the game.
     */
    private fun mergeCompanionSbiFiles(
        allFiles: MutableMap<BaseStorageFile, List<BaseStorageFile>>,
    ) {
        val sbiFiles =
            allFiles.keys
                .filter { it.extension.equals("sbi", ignoreCase = true) }
                .toList()

        sbiFiles.forEach { sbiFile ->
            val targetStem = sbiFile.extensionlessName
            val parentEntry =
                allFiles.keys
                    .filter { !it.extension.equals("sbi", ignoreCase = true) }
                    .filter { it.extensionlessName.equals(targetStem, ignoreCase = true) }
                    .minByOrNull { primaryPriority(it.extension) }

            if (parentEntry != null) {
                allFiles[parentEntry] = allFiles[parentEntry].orEmpty() + sbiFile
            }
            allFiles.remove(sbiFile)
        }
    }

    private fun primaryPriority(extension: String): Int =
        when (extension.lowercase(Locale.ROOT)) {
            "m3u" -> 0
            "cue" -> 1
            "chd" -> 2
            "pbp" -> 3
            "iso" -> 4
            "bin", "img" -> 5
            else -> 6
        }

    private fun removeInvalidM3UPlaylists(
        allFiles: MutableMap<BaseStorageFile, List<BaseStorageFile>>,
        storageProvider: StorageProvider,
    ) {
        val toBeRemoved = mutableListOf<BaseStorageFile>()

        allFiles.keys
            .asSequence()
            .filter { it.extension == "m3u" }
            .forEach { m3uFile ->
                val m3uFiles: List<String> =
                    runCatching {
                        storageProvider.getInputStream(m3uFile.uri)?.readLines()
                    }.getOrNull() ?: listOf()

                val filesNames = allFiles[m3uFile]?.map { it.name } ?: listOf()

                if (!filesNames.containsAll(m3uFiles)) {
                    toBeRemoved.add(m3uFile)
                }
            }

        toBeRemoved.forEach { allFiles.remove(it) }
    }

    private fun mergeM3UPlaylists(
        allFiles: MutableMap<BaseStorageFile, List<BaseStorageFile>>,
        storageProvider: StorageProvider,
    ) {
        val toBeRemoved = mutableListOf<BaseStorageFile>()

        allFiles.keys
            .asSequence()
            .filter { it.extension == "m3u" }
            .forEach { m3uFile ->
                val m3uFiles =
                    runCatching {
                        storageProvider.getInputStream(m3uFile.uri)?.readLines()
                    }.getOrNull() ?: listOf()

                val dataFiles = allFiles.filter { it.key.name in m3uFiles }

                allFiles[m3uFile] = allFiles[m3uFile]!! +
                    dataFiles.flatMap {
                        listOf(it.key) + it.value
                    }
                toBeRemoved.addAll(dataFiles.keys)
            }

        toBeRemoved.forEach { allFiles.remove(it) }
    }

    private fun removeInvalidBinCuePairs(
        allFiles: MutableMap<BaseStorageFile, List<BaseStorageFile>>,
        storageProvider: StorageProvider,
    ) {
        val toBeRemoved = mutableListOf<BaseStorageFile>()

        allFiles.keys
            .asSequence()
            .filter { it.extension == "cue" }
            .forEach {
                val requestedFileNames = extractBinFiles(storageProvider, it.uri).toSet()
                val givenFileNames =
                    allFiles[it]?.map { normalizeCueFileName(it.name) }?.toSet() ?: setOf()

                if (requestedFileNames != givenFileNames) toBeRemoved.add(it)
            }

        toBeRemoved.forEach { allFiles.remove(it) }
    }

    private fun mergeBinCueFiles(
        allFiles: MutableMap<BaseStorageFile, List<BaseStorageFile>>,
        storageProvider: StorageProvider,
    ) {
        val toBeRemoved = mutableListOf<BaseStorageFile>()

        allFiles.keys
            .asSequence()
            .filter { it.extension == "cue" }
            .forEach { cueFile ->
                val requestedBinFiles = extractBinFiles(storageProvider, cueFile.uri)

                val binFiles =
                    allFiles
                        .filter { normalizeCueFileName(it.key.name) in requestedBinFiles }

                allFiles[cueFile] = (allFiles[cueFile] ?: listOf()) +
                    binFiles.flatMap {
                        listOf(it.key) + it.value
                    }
                toBeRemoved.addAll(binFiles.keys)
            }

        toBeRemoved.forEach { allFiles.remove(it) }
    }

    private fun extractBinFiles(
        storageProvider: StorageProvider,
        uri: Uri,
    ): List<String> {
        return runCatching {
            storageProvider.getInputStream(uri)?.readLines()
                ?.mapNotNull { line ->
                    val match = CUE_FILE_REGEX.find(line) ?: return@mapNotNull null
                    normalizeCueFileName(match.groupValues[1].ifBlank { match.groupValues[2] })
                }
                ?: listOf()
        }.getOrDefault(listOf())
    }

    /**
     * Cue sheets may use different casing and may reference files through
     * relative subdirectories. StorageProvider exposes referenced disc files
     * by display name, so compare normalized basenames.
     */
    private fun normalizeCueFileName(fileName: String): String =
        fileName
            .trim()
            .replace('\\', '/')
            .substringAfterLast('/')
            .lowercase(Locale.ROOT)

    private val CUE_FILE_REGEX =
        Regex("""(?i)^\s*FILE\s+(?:"([^"]+)"|(\S+))\s+\S+\s*$""")
}
