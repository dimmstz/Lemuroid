package com.swordfish.lemuroid.lib.storage.scanner

import com.swordfish.lemuroid.common.files.FileUtils
import com.swordfish.lemuroid.common.kotlin.indexOf
import com.swordfish.lemuroid.common.kotlin.kiloBytes
import com.swordfish.lemuroid.common.kotlin.megaBytes
import com.swordfish.lemuroid.common.kotlin.startsWithAny
import com.swordfish.lemuroid.lib.library.SystemID
import timber.log.Timber
import java.io.InputStream
import java.nio.charset.Charset
import kotlin.math.ceil
import kotlin.math.roundToInt

object SerialScanner {
    private val READ_BUFFER_SIZE = 2.megaBytes()

    data class DiskInfo(val serial: String?, val systemID: SystemID?)

    @ExperimentalUnsignedTypes
    private val MAGIC_NUMBERS =
        listOf(
            MagicNumber(
                0x0010,
                ubyteArrayOf(
                    0x53U,
                    0x45U,
                    0x47U,
                    0x41U,
                    0x44U,
                    0x49U,
                    0x53U,
                    0x43U,
                    0x53U,
                    0x59U,
                    0x53U,
                    0x54U,
                    0x45U,
                    0x4dU,
                ).toByteArray(),
                SystemID.SEGACD,
            ),
            MagicNumber(
                0x8008,
                ubyteArrayOf(
                    0x50U,
                    0x4cU,
                    0x41U,
                    0x59U,
                    0x53U,
                    0x54U,
                    0x41U,
                    0x54U,
                    0x49U,
                    0x4fU,
                    0x4eU,
                ).toByteArray(),
                SystemID.PSX,
            ),
            MagicNumber(
                0x9320,
                ubyteArrayOf(
                    0x50U,
                    0x4cU,
                    0x41U,
                    0x59U,
                    0x53U,
                    0x54U,
                    0x41U,
                    0x54U,
                    0x49U,
                    0x4fU,
                    0x4eU,
                ).toByteArray(),
                SystemID.PSX,
            ),
            MagicNumber(
                0x8008,
                ubyteArrayOf(0x50U, 0x53U, 0x50U, 0x20U, 0x47U, 0x41U, 0x4dU, 0x45U).toByteArray(),
                SystemID.PSP,
            ),
        )

    private val SEGA_CD_REGEX = Regex("([A-Z]+)?-?([0-9]+) ?-?([0-9]*)")

    private val PS_SERIAL_REGEX = Regex("^([A-Z]+)-?([0-9]+)")
    private val PS_SERIAL_REGEX2 = Regex("^([A-Z]+)_?([0-9]{3})\\.([0-9]{2})")

    private const val PS_SERIAL_MAX_SIZE = 12

    private val PSX_BASE_SERIALS =
        listOf(
            "CPCS",
            "SCES",
            "SIPS",
            "SLKA",
            "SLPS",
            "SLUS",
            "ESPM",
            "SLED",
            "SCPS",
            "SCAJ",
            "PAPX",
            "SLES",
            "HPS",
            "LSP",
            "SLPM",
            "SCUS",
            "SCED",
        )

    private val PSP_BASE_SERIALS =
        listOf(
            "ULES",
            "ULUS",
            "ULJS",
            "ULEM",
            "ULUM",
            "ULJM",
            "ULKS",
            "ULAS",
            "UCES",
            "UCUS",
            "UCJS",
            "UCAS",
            "NPEH",
            "NPUH",
            "NPJH",
            "NPEG",
            "NPEX",
            "NPUG",
            "NPJG",
            "NPJJ",
            "NPHG",
            "NPEZ",
            "NPUZ",
            "NPJZ",
            "NPUF",
            "NPUZ",
            "NPUG",
            "NPUX",
        )

    fun extractInfo(
        fileName: String,
        inputStream: InputStream,
        expectedSystem: SystemID? = null,
    ): DiskInfo {
        Timber.d("Extracting disk info for $fileName (path hint=$expectedSystem)")
        inputStream.buffered(READ_BUFFER_SIZE).use {
            return when (FileUtils.extractExtension(fileName).lowercase()) {
                "pbp" -> extractInfoForPBP(it)
                "iso", "bin" -> standardExtractInfo(it, expectedSystem, FileUtils.extractExtension(fileName).lowercase())
                "3ds" -> extractInfoFor3DS(it)
                else -> DiskInfo(null, null)
            }
        }
    }

    private fun standardExtractInfo(
        openedStream: InputStream,
        expectedSystem: SystemID? = null,
        fileExtension: String,
    ): DiskInfo {
        // PS1 and PS2 share the PLAYSTATION volume label. Inspect SYSTEM.CNF
        // for the BOOT2 directive before treating a disc as PS1.
        openedStream.mark(READ_BUFFER_SIZE)
        val header = readByteArray(openedStream, ByteArray(READ_BUFFER_SIZE))
        openedStream.reset()
        val playStationSystemFromDisc = detectPlayStationSystemFromDiscImage(openedStream)
        openedStream.reset()

        val headerText = String(header, Charsets.US_ASCII)
        // PS2 discs identify their executable with BOOT2 in SYSTEM.CNF.
        val hasPlayStationVolumeSignature =
            MAGIC_NUMBERS.any {
                it.systemID == SystemID.PSX &&
                    header.size >= it.offset + it.numbers.size &&
                    header.copyOfRange(it.offset, it.offset + it.numbers.size).contentEquals(it.numbers)
            }

        val signatureSystem =
            when {
                // SYSTEM.CNF is the authoritative distinction between PS1 BOOT and PS2 BOOT2.
                playStationSystemFromDisc != null -> playStationSystemFromDisc

                // The PLAYSTATION volume label is shared by PS1 and PS2.
                // Only classify as PS1 when a valid PS1 serial is present;
                // otherwise preserve a known folder hint or leave it unknown.
                hasPlayStationVolumeSignature -> {
                    val hasPsxSerial =
                        fileExtension == "bin" &&
                            PSX_BASE_SERIALS.any { prefix ->
                                Regex("""(?i)\b${Regex.escape(prefix)}[-_]?\d{3,}""")
                                    .containsMatchIn(headerText)
                            }
                    if (hasPsxSerial) SystemID.PSX else expectedSystem
                }

                else ->
                    MAGIC_NUMBERS
                        .firstOrNull {
                            it.systemID != SystemID.PSX &&
                                header.size >= it.offset + it.numbers.size &&
                                header.copyOfRange(it.offset, it.offset + it.numbers.size).contentEquals(it.numbers)
                        }
                        ?.systemID
            }

        // Do not turn an ambiguous PlayStation volume label into PS1.
        // A path hint is used only when the disc itself lacks a decisive marker.
        val detectedSystem = signatureSystem ?: expectedSystem

        Timber.d("SystemID detected via disc signature: $detectedSystem")

        openedStream.reset()

        return when (detectedSystem) {
            SystemID.SEGACD ->
                runCatching { extractInfoForSegaCD(openedStream) }
                    .getOrDefault(DiskInfo(null, SystemID.SEGACD))

            SystemID.PSX ->
                runCatching { extractInfoForPSX(openedStream) }
                    .getOrDefault(DiskInfo(null, SystemID.PSX))

            SystemID.PSP ->
                runCatching { extractInfoForPSP(openedStream) }
                    .getOrDefault(DiskInfo(null, SystemID.PSP))

            SystemID.PS2 -> DiskInfo(null, SystemID.PS2)

            else -> DiskInfo(null, null)
        }
    }

    /**
     * Reads the ISO9660 primary volume descriptor and root SYSTEM.CNF entry.
     * Supports cooked 2048-byte ISO sectors and raw 2352-byte BIN sectors.
     * BOOT2 identifies PS2; BOOT identifies PS1.
     */
    private fun detectPlayStationSystemFromDiscImage(inputStream: InputStream): SystemID? {
        inputStream.mark(READ_BUFFER_SIZE)
        return try {
            for ((sectorSize, dataOffset) in listOf(2048 to 0, 2352 to 16)) {
                inputStream.reset()
                if (!skipFully(inputStream, 16L * sectorSize + dataOffset)) continue

                var primaryVolumeDescriptor: ByteArray? = null
                for (sector in 16..31) {
                    val descriptor = readExact(inputStream, 2048) ?: break
                    val identifier = String(descriptor, 1, 5, Charsets.US_ASCII)
                    if (identifier == "CD001" && descriptor[0].toInt() == 1) {
                        primaryVolumeDescriptor = descriptor
                        break
                    }
                    if ((descriptor[0].toInt() and 0xFF) == 255) break
                    if (sector < 31 && !skipFully(inputStream, (sectorSize - 2048).toLong())) break
                }

                val pvd = primaryVolumeDescriptor ?: continue
                val rootRecordOffset = 156
                if ((pvd[rootRecordOffset].toInt() and 0xFF) < 34) continue

                val rootExtent = readLittleEndianInt(pvd, rootRecordOffset + 2)
                val rootLength = readLittleEndianInt(pvd, rootRecordOffset + 10)
                if (rootExtent < 0 || rootLength <= 0 || rootLength > READ_BUFFER_SIZE / 2) continue
                if (isoPhysicalEnd(rootExtent, rootLength, sectorSize, dataOffset) > READ_BUFFER_SIZE) continue

                inputStream.reset()
                if (!skipFully(inputStream, rootExtent.toLong() * sectorSize + dataOffset)) continue
                val rootDirectory = readIsoDataBytes(inputStream, rootLength, sectorSize) ?: continue

                var offset = 0
                var systemCnfExtent: Int? = null
                var systemCnfLength = 0
                while (offset < rootDirectory.size) {
                    val recordLength = rootDirectory[offset].toInt() and 0xFF
                    if (recordLength == 0) {
                        offset = ((offset / 2048) + 1) * 2048
                        continue
                    }
                    if (offset + recordLength > rootDirectory.size || recordLength < 34) break

                    val identifierLength = rootDirectory[offset + 32].toInt() and 0xFF
                    if (identifierLength > 0 && offset + 33 + identifierLength <= rootDirectory.size) {
                        val identifier =
                            String(rootDirectory, offset + 33, identifierLength, Charsets.US_ASCII)
                                .substringBefore(';')
                        if (identifier.equals("SYSTEM.CNF", ignoreCase = true)) {
                            systemCnfExtent = readLittleEndianInt(rootDirectory, offset + 2)
                            systemCnfLength = readLittleEndianInt(rootDirectory, offset + 10)
                            break
                        }
                    }
                    offset += recordLength
                }

                val extent = systemCnfExtent ?: continue
                if (extent < 0 || systemCnfLength <= 0 || systemCnfLength > 64 * 1024) continue
                if (isoPhysicalEnd(extent, systemCnfLength, sectorSize, dataOffset) > READ_BUFFER_SIZE) continue

                inputStream.reset()
                if (!skipFully(inputStream, extent.toLong() * sectorSize + dataOffset)) continue
                val systemCnf = readIsoDataBytes(inputStream, systemCnfLength, sectorSize) ?: continue
                val configuration = String(systemCnf, Charsets.US_ASCII)
                when {
                    Regex("""(?im)^\s*BOOT2\s*=""").containsMatchIn(configuration) -> return SystemID.PS2
                    Regex("""(?im)^\s*BOOT\s*=""").containsMatchIn(configuration) -> return SystemID.PSX
                }
            }
            null
        } catch (_: Exception) {
            null
        } finally {
            runCatching { inputStream.reset() }
        }
    }

    private fun isoPhysicalEnd(
        extent: Int,
        length: Int,
        sectorSize: Int,
        dataOffset: Int,
    ): Long {
        val extraSectorGaps = ((length - 1).coerceAtLeast(0) / 2048).toLong()
        return extent.toLong() * sectorSize + dataOffset + length + extraSectorGaps * (sectorSize - 2048)
    }

    private fun readIsoDataBytes(
        inputStream: InputStream,
        byteCount: Int,
        sectorSize: Int,
    ): ByteArray? {
        val result = ByteArray(byteCount)
        var offset = 0
        while (offset < byteCount) {
            val chunkSize = minOf(2048, byteCount - offset)
            val chunk = readExact(inputStream, chunkSize) ?: return null
            chunk.copyInto(result, offset)
            offset += chunkSize
            if (offset < byteCount && sectorSize > 2048) {
                if (!skipFully(inputStream, (sectorSize - 2048).toLong())) return null
            }
        }
        return result
    }

    private fun readLittleEndianInt(
        bytes: ByteArray,
        offset: Int,
    ): Int =
        (bytes[offset].toInt() and 0xFF) or
            ((bytes[offset + 1].toInt() and 0xFF) shl 8) or
            ((bytes[offset + 2].toInt() and 0xFF) shl 16) or
            ((bytes[offset + 3].toInt() and 0xFF) shl 24)

    private fun skipFully(
        inputStream: InputStream,
        byteCount: Long,
    ): Boolean {
        var remaining = byteCount
        while (remaining > 0) {
            val skipped = inputStream.skip(remaining)
            if (skipped > 0) {
                remaining -= skipped
            } else {
                if (inputStream.read() == -1) return false
                remaining--
            }
        }
        return true
    }

    private fun readExact(
        inputStream: InputStream,
        byteCount: Int,
    ): ByteArray? {
        val result = ByteArray(byteCount)
        var offset = 0
        while (offset < byteCount) {
            val count = inputStream.read(result, offset, byteCount - offset)
            if (count <= 0) return null
            offset += count
        }
        return result
    }

    private fun extractInfoFor3DS(openedStream: InputStream): DiskInfo {
        Timber.d("Parsing 3DS game")
        openedStream.mark(0x2000)
        openedStream.skip(0x1150)

        val rawSerial = String(readByteArray(openedStream, ByteArray(10)), Charsets.US_ASCII)

        openedStream.reset()

        Timber.d("Found 3DS serial: $rawSerial")
        return DiskInfo(rawSerial, SystemID.NINTENDO_3DS)
    }

    private fun extractInfoForSegaCD(openedStream: InputStream): DiskInfo {
        Timber.d("Parsing SegaCD game")
        openedStream.mark(20000)
        openedStream.skip(0x193)

        val rawSerial = String(readByteArray(openedStream, ByteArray(16)), Charsets.US_ASCII)

        Timber.d("Detected SegaCD raw serial read: $rawSerial")

        openedStream.reset()
        openedStream.skip(0x200)

        val regionID = String(readByteArray(openedStream, ByteArray(1)), Charsets.US_ASCII)

        Timber.d("Detected SegaCD region: $regionID")

        val groups = SEGA_CD_REGEX.find(rawSerial)?.groupValues

        // The following rules come from here: https://github.com/libretro/RetroArch/pull/11719/files
        // and some guess work. They are by no means complete.
        val prefix = groups?.get(1)
        val num = groups?.get(2)
        var postfix = groups?.get(3)

        if (regionID == "E") {
            postfix = "50"
        }

        if (postfix == "00") {
            postfix = null
        }

        val finalSerial =
            sequenceOf(prefix, num, postfix)
                .filterNotNull()
                .filter { it.isNotBlank() }
                .joinToString("-") { it.trim() }

        Timber.i("SegaCD final serial: $finalSerial")
        return DiskInfo(finalSerial, SystemID.SEGACD)
    }

    private fun extractInfoForPSX(openedStream: InputStream): DiskInfo {
        val headerSize = 64.kiloBytes()
        if (openedStream.available() < headerSize) {
            return DiskInfo(null, null)
        }

        return textSearch(PSX_BASE_SERIALS, openedStream, PS_SERIAL_MAX_SIZE, headerSize)
            .mapNotNull { serial -> parsePSXSerial(serial) }
            .mapNotNull { serial -> DiskInfo(serial, SystemID.PSX) }
            .firstOrNull() ?: DiskInfo(null, SystemID.PSX)
    }

    private fun extractInfoForPSP(openedStream: InputStream): DiskInfo {
        val headerSize = 64.kiloBytes()
        if (openedStream.available() < headerSize) {
            return DiskInfo(null, null)
        }

        return textSearch(PSP_BASE_SERIALS, openedStream, PS_SERIAL_MAX_SIZE, headerSize)
            .mapNotNull { serial -> parsePSXSerial(serial) }
            .mapNotNull { serial -> DiskInfo(serial, SystemID.PSP) }
            .firstOrNull() ?: DiskInfo(null, SystemID.PSP)
    }

    private fun extractInfoForPBP(openedStream: InputStream): DiskInfo {
        val headerSize = 2.megaBytes()
        if (openedStream.available() < headerSize) {
            return DiskInfo(null, null)
        }

        val queries = (PSP_BASE_SERIALS + PSX_BASE_SERIALS)

        return textSearch(queries, openedStream, PS_SERIAL_MAX_SIZE, headerSize)
            .mapNotNull { serial -> parsePSXSerial(serial) }
            .mapNotNull { serial ->
                when {
                    serial.startsWithAny(PSX_BASE_SERIALS) -> DiskInfo(serial, SystemID.PSX)
                    serial.startsWithAny(PSP_BASE_SERIALS) -> DiskInfo(serial, SystemID.PSP)
                    else -> DiskInfo(serial, null)
                }
            }
            .firstOrNull() ?: DiskInfo(null, null)
    }

    private fun parsePSXSerial(serial: String): String? {
        return sequenceOf(
            PS_SERIAL_REGEX.find(serial)?.groupValues?.let { "${it[1]}-${it[2]}" },
            PS_SERIAL_REGEX2.find(serial)?.groupValues?.let { "${it[1]}-${it[2]}${it[3]}" },
        ).filter { it != null }
            .firstOrNull()
    }

    private fun textSearch(
        queries: List<String>,
        openedStream: InputStream,
        resultSize: Int,
        streamSize: Int,
        windowSize: Int = 8.kiloBytes(),
        skipSize: Int = windowSize - resultSize,
        charset: Charset = Charsets.US_ASCII,
    ): Sequence<String> {
        val byteQueries = queries.map { it.toByteArray(charset) }
        return movingWidnowSequence(openedStream, windowSize, (skipSize).toLong())
            .take(ceil(streamSize.toDouble() / skipSize.toDouble()).roundToInt())
            .flatMap { serial ->
                byteQueries.asSequence()
                    .map { serial.indexOf(it) }
                    .filter { it >= 0 }
                    .map { serial to it }
            }
            .map { (bytes, index) ->
                val serialBytes = bytes.copyOfRange(index, index + resultSize)
                String(serialBytes, charset)
            }
            .filterNotNull()
    }

    private fun movingWidnowSequence(
        inputStream: InputStream,
        windowSize: Int,
        windowSkip: Long,
    ) = sequence {
        val buffer = ByteArray(windowSize)
        do {
            inputStream.mark(windowSize)
            yield(readByteArray(inputStream, buffer))
            inputStream.reset()
        } while (inputStream.skip(windowSkip) != 0L)
    }

    private fun readByteArray(
        inputStream: InputStream,
        byteArray: ByteArray,
    ): ByteArray {
        val readBytes = inputStream.read(byteArray)
        return if (readBytes < byteArray.size) {
            byteArray.copyOf(readBytes)
        } else {
            byteArray
        }
    }
}
