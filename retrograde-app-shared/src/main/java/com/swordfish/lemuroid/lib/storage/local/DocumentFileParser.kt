package com.swordfish.lemuroid.lib.storage.local

import android.content.Context
import com.swordfish.lemuroid.common.kotlin.calculateCrc32
import com.swordfish.lemuroid.common.kotlin.toStringCRC32
import com.swordfish.lemuroid.lib.storage.BaseStorageFile
import com.swordfish.lemuroid.lib.storage.StorageFile
import com.swordfish.lemuroid.lib.storage.scanner.SerialScanner
import timber.log.Timber
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream

object DocumentFileParser {
    private const val MAX_CHECKED_ENTRIES = 3
    private const val SINGLE_ARCHIVE_THRESHOLD = 0.9
    private const val MAX_SIZE_CRC32 = 1_000_000_000

    fun parseDocumentFile(
        context: Context,
        baseStorageFile: BaseStorageFile,
    ): StorageFile {
        val fileName = baseStorageFile.name.lowercase()
        val pathSegments = baseStorageFile.path.orEmpty()
            .replace('\\', '/')
            .lowercase()
            .split('/')
        val isExcludedArchive =
            fileName.endsWith(".adpkg.zip") || fileName.startsWith("turnip") ||
                (fileName.startsWith("firmware") && fileName.endsWith(".zip")) ||
                pathSegments.any { it == "drivers" || it == "turnip" }
        if (isExcludedArchive) {
            Timber.i("Skipping non-game archive before ZIP inspection: " + baseStorageFile.name)
            return StorageFile(
                baseStorageFile.name,
                baseStorageFile.size,
                null,
                null,
                baseStorageFile.uri,
                baseStorageFile.path ?: baseStorageFile.uri.path,
                null,
            )
        }
        return if (baseStorageFile.extension.equals("zip", ignoreCase = true)) {
            Timber.d("Detected zip file. ${baseStorageFile.name}")
            parseZipFile(context, baseStorageFile)
        } else {
            Timber.d("Detected standard file. ${baseStorageFile.name}")
            parseStandardFile(context, baseStorageFile)
        }
    }

    private fun parseZipFile(
        context: Context,
        baseStorageFile: BaseStorageFile,
    ): StorageFile {
        val inputStream = context.contentResolver.openInputStream(baseStorageFile.uri)
        return ZipInputStream(inputStream).use {
            val gameEntry = findGameEntry(it, baseStorageFile.size)
            if (gameEntry != null) {
                Timber.d("Handing zip file as compressed game: ${baseStorageFile.name}")
                parseCompressedGame(baseStorageFile, gameEntry, it)
            } else {
                Timber.d("Handing zip file as standard: ${baseStorageFile.name}")
                parseStandardFile(context, baseStorageFile)
            }
        }
    }

    private fun parseCompressedGame(
        baseStorageFile: BaseStorageFile,
        entry: ZipEntry,
        zipInputStream: ZipInputStream,
    ): StorageFile {
        Timber.d("Processing zipped entry: ${entry.name}")

        val diskInfo = SerialScanner.extractInfo(
            entry.name,
            zipInputStream,
            expectedSystem = systemHintFromPath(baseStorageFile.path),
        )

        return StorageFile(
            entry.name,
            entry.size,
            entry.crc.toStringCRC32(),
            diskInfo.serial,
            baseStorageFile.uri,
            baseStorageFile.path ?: baseStorageFile.uri.path,
            diskInfo.systemID,
        )
    }

    private fun parseStandardFile(
        context: Context,
        baseStorageFile: BaseStorageFile,
    ): StorageFile {
        val diskInfo =
            context.contentResolver.openInputStream(baseStorageFile.uri)
                ?.let { inputStream ->
                    SerialScanner.extractInfo(
                        baseStorageFile.name,
                        inputStream,
                        expectedSystem = systemHintFromPath(baseStorageFile.path),
                    )
                }

        val crc32 =
            if (baseStorageFile.size < MAX_SIZE_CRC32 && diskInfo?.serial == null) {
                context.contentResolver.openInputStream(baseStorageFile.uri)?.calculateCrc32()
            } else {
                null
            }

        Timber.d("Parsed standard file: $baseStorageFile")

        return StorageFile(
            baseStorageFile.name,
            baseStorageFile.size,
            crc32,
            diskInfo?.serial,
            baseStorageFile.uri,
            baseStorageFile.path ?: baseStorageFile.uri.path,
            diskInfo?.systemID,
        )
    }

    private fun systemHintFromPath(path: String?): com.swordfish.lemuroid.lib.library.SystemID? {
        val segments = path.orEmpty()
            .replace('\\', '/')
            .substringAfter(':', path.orEmpty())
            .split('/')
            .map { it.trim().lowercase() }
        return if (segments.any { it == "ps2" || it == "playstation 2" || it == "playstation2" }) {
            com.swordfish.lemuroid.lib.library.SystemID.PS2
        } else {
            null
        }
    }

    /* Finds a zip entry which we assume is a game. Lemuroid only supports single archive games,
       so we are looking for an entry which occupies a large percentage of the archive space.
       This is very fast heuristic to compute and avoids reading the whole stream in most
       scenarios.*/
    fun findGameEntry(
        openedInputStream: ZipInputStream,
        fileSize: Long = -1,
    ): ZipEntry? {
        for (i in 0..MAX_CHECKED_ENTRIES) {
            val entry = openedInputStream.nextEntry ?: break
            if (!isGameEntry(entry, fileSize)) continue
            return entry
        }
        return null
    }

    private fun isGameEntry(
        entry: ZipEntry,
        fileSize: Long,
    ): Boolean {
        if (fileSize <= 0 || entry.compressedSize <= 0) return false
        return (entry.compressedSize.toFloat() / fileSize.toFloat()) > SINGLE_ARCHIVE_THRESHOLD
    }
}
