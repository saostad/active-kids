package com.activekids.game.motion

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.activekids.i18n.AppLocale
import com.activekids.i18n.tr
import java.io.ByteArrayInputStream
import java.io.File
import java.security.MessageDigest
import java.util.zip.ZipInputStream

data class GenesisRomInfo(
    val id: String,
    val title: String,
    val fileName: String,
    val filePath: String,
    val sizeBytes: Long,
    val hasSaveState: Boolean,
)

/**
 * Stores user-imported Sega Genesis / Mega Drive ROMs (`.md`, `.bin`, `.gen`, `.smd`, or `.zip`)
 * in app-private storage along with optional quick save-states.
 */
class GenesisRomLibrary(private val rootDir: File) {

    constructor(context: Context) : this(File(context.filesDir, "genesis_roms"))

    private val romsDir: File get() = rootDir.apply { mkdirs() }
    private val selectedFile: File get() = File(romsDir, "selected_rom.txt")

    fun listRoms(): List<GenesisRomInfo> {
        val files = romsDir.listFiles { f ->
            f.isFile && isSupportedRomExtension(f.name)
        }?.sortedByDescending { it.lastModified() }.orEmpty()
        return files.map { file ->
            val id = file.nameWithoutExtension
            val header = readHeaderTitle(file)
            val displayName = header ?: prettifyFileName(file.name)
            GenesisRomInfo(
                id = id,
                title = displayName,
                fileName = file.name,
                filePath = file.absolutePath,
                sizeBytes = file.length(),
                hasSaveState = stateFileFor(id).exists(),
            )
        }
    }

    fun selectedRom(): GenesisRomInfo? {
        val all = listRoms()
        if (all.isEmpty()) return null
        val savedId = selectedFile.takeIf { it.exists() }?.readText()?.trim()
        return all.firstOrNull { it.id == savedId } ?: all.first()
    }

    fun selectRom(id: String) {
        selectedFile.writeText(id)
    }

    fun deleteRom(id: String) {
        romsDir.listFiles { f -> f.isFile && f.nameWithoutExtension == id }?.forEach { it.delete() }
        stateFileFor(id).delete()
        if (selectedFile.exists() && selectedFile.readText().trim() == id) {
            selectedFile.delete()
        }
    }

    fun saveState(romId: String, data: ByteArray) {
        stateFileFor(romId).writeBytes(data)
    }

    fun loadState(romId: String): ByteArray? =
        stateFileFor(romId).takeIf { it.exists() }?.readBytes()

    fun clearState(romId: String) {
        stateFileFor(romId).delete()
    }

    fun importFromUri(context: Context, uri: Uri): Result<GenesisRomInfo> = runCatching {
        val rawName = queryDisplayName(context, uri) ?: "genesis_rom.md"
        val rawBytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
            ?: error(tr("Could not read selected file", "خواندن فایل انتخاب‌شده ممکن نشد"))
        importBytes(rawName, rawBytes).getOrThrow()
    }

    fun importBytes(fileName: String, rawBytes: ByteArray): Result<GenesisRomInfo> = runCatching {
        require(rawBytes.isNotEmpty()) { tr("Selected file is empty", "فایل انتخاب‌شده خالی است") }
        val (resolvedName, romBytes) = if (fileName.lowercase().endsWith(".zip")) {
            extractRomFromZip(rawBytes) ?: error(
                tr(
                    "No .md, .bin, .gen, .smd, .sms, or .gg ROM found inside ZIP",
                    "هیچ فایل رام .md, .bin, .gen, .smd, .sms یا .gg داخل ZIP پیدا نشد",
                ),
            )
        } else {
            fileName to rawBytes
        }
        require(romBytes.size in MIN_ROM_BYTES..MAX_ROM_BYTES) {
            tr(
                "File size (${romBytes.size / 1024} KB) does not look like a Sega Genesis ROM",
                "حجم فایل (${AppLocale.num(romBytes.size / 1024)} کیلوبایت) شبیه رام سگا جنسیس نیست",
            )
        }
        val ext = resolvedName.substringAfterLast('.', "md").lowercase()
            .takeIf { it in SUPPORTED_EXTENSIONS } ?: "md"
        val hash = sha1Hex(romBytes).take(12)
        val slug = (parseHeaderTitle(romBytes) ?: resolvedName.substringBeforeLast('.'))
            .lowercase()
            .replace(Regex("[^a-z0-9]+"), "_")
            .trim('_')
            .take(28)
            .ifEmpty { "rom" }
        val id = "${slug}_$hash"
        val dest = File(romsDir, "$id.$ext")
        dest.writeBytes(romBytes)
        selectRom(id)
        GenesisRomInfo(
            id = id,
            title = parseHeaderTitle(romBytes) ?: prettifyFileName(resolvedName),
            fileName = dest.name,
            filePath = dest.absolutePath,
            sizeBytes = dest.length(),
            hasSaveState = stateFileFor(id).exists(),
        )
    }

    private fun stateFileFor(id: String): File = File(romsDir, "$id.state")

    private fun queryDisplayName(context: Context, uri: Uri): String? = runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
    }.getOrNull()

    companion object {
        private const val MIN_ROM_BYTES = 16 * 1024
        private const val MAX_ROM_BYTES = 32 * 1024 * 1024
        val SUPPORTED_EXTENSIONS = setOf("md", "bin", "gen", "smd", "sg", "sms", "gg")

        fun isSupportedRomExtension(name: String): Boolean {
            val ext = name.substringAfterLast('.', "").lowercase()
            return ext in SUPPORTED_EXTENSIONS
        }

        internal fun extractRomFromZip(zipBytes: ByteArray): Pair<String, ByteArray>? {
            ZipInputStream(ByteArrayInputStream(zipBytes)).use { zis ->
                while (true) {
                    val entry = zis.nextEntry ?: break
                    if (!entry.isDirectory && isSupportedRomExtension(entry.name)) {
                        val name = entry.name.substringAfterLast('/')
                        return name to zis.readBytes()
                    }
                }
            }
            return null
        }

        internal fun readHeaderTitle(file: File): String? = runCatching {
            val buf = ByteArray(0x200)
            val read = file.inputStream().use { it.read(buf) }
            if (read < 0x180) null else parseHeaderTitle(buf)
        }.getOrNull()

        /**
         * Reads the standard Sega Mega Drive / Genesis ROM header:
         * - 0x100..0x10F: Console name ("SEGA MEGA DRIVE ", "SEGA GENESIS    ", etc.)
         * - 0x150..0x17F: Overseas title (48 ASCII chars)
         * - 0x120..0x14F: Domestic title (48 ASCII chars)
         */
        internal fun parseHeaderTitle(rom: ByteArray): String? {
            if (rom.size < 0x180) return null
            val console = String(rom, 0x100, 16, Charsets.US_ASCII)
            if (!console.contains("SEGA", ignoreCase = true)) return null
            val overseas = cleanHeaderString(rom, 0x150, 48)
            val domestic = cleanHeaderString(rom, 0x120, 48)
            val chosen = overseas.ifEmpty { domestic }
            return chosen.takeIf { it.length >= 2 }
        }

        private fun cleanHeaderString(rom: ByteArray, offset: Int, len: Int): String {
            val sb = StringBuilder(len)
            for (i in offset until offset + len) {
                val ch = rom[i].toInt() and 0xFF
                if (ch in 0x20..0x7E) sb.append(ch.toChar()) else sb.append(' ')
            }
            return sb.toString().trim().replace(Regex("\\s+"), " ")
        }

        internal fun prettifyFileName(name: String): String =
            name.substringBeforeLast('.')
                .replace(Regex("_[0-9a-f]{12}$"), "")
                .replace('_', ' ')
                .replace(Regex("\\s+"), " ")
                .trim()
                .split(' ')
                .joinToString(" ") { word ->
                    if (word.any { it.isUpperCase() }) word
                    else word.replaceFirstChar { it.uppercaseChar() }
                }
                .ifEmpty { "Sega ROM" }

        private fun sha1Hex(bytes: ByteArray): String {
            val digest = MessageDigest.getInstance("SHA-1").digest(bytes)
            return digest.joinToString("") { "%02x".format(it) }
        }
    }
}
