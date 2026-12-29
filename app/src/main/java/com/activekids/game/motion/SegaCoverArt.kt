package com.activekids.game.motion

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors

/**
 * Resolves and caches Sega box-art cover images for [GenesisRomInfo] entries.
 *
 * Resolution order:
 * 1. Bundled offline WebP box-art in `assets/sega_covers/` (instant, zero network needed).
 * 2. Previously downloaded cover cached in `files/genesis_roms/covers/<rom.id>.png`.
 * 3. Background download from the public Libretro Thumbnails repository (saved to disk cache),
 *    invoking [onLoaded] once ready so the UI refreshes automatically.
 */
object SegaCoverArt {
    private val memoryCache = ConcurrentHashMap<String, Bitmap>()
    private val missingKeys = ConcurrentHashMap.newKeySet<String>()
    private val pendingDownloads = ConcurrentHashMap.newKeySet<String>()
    private val ioExecutor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "sega-cover-art").apply { isDaemon = true }
    }

    /** Returns a friendly console badge label for the ROM based on its extension. */
    fun consoleLabel(rom: GenesisRomInfo): String = when (rom.fileName.substringAfterLast('.', "").lowercase()) {
        "gg" -> "SEGA GAME GEAR"
        "sms" -> "SEGA MASTER SYSTEM"
        "sg" -> "SEGA SG-1000"
        else -> "SEGA GENESIS · 16-BIT"
    }

    /**
     * Maps a ROM's title and filename to one of the bundled cover keys in `assets/sega_covers/`,
     * or returns `null` if it's a title not bundled offline.
     */
    internal fun bundledAssetKey(title: String, fileName: String): String? {
        if (fileName == GenesisRomLibrary.PRACTICE_FILE && title == "Sky Relay") return "sky_relay"
        val norm = normalize("$title $fileName")
        val ext = fileName.substringAfterLast('.', "").lowercase()
        val isGameGear = ext == "gg" || norm.contains("game gear") || norm.endsWith(" gg") || norm.contains(" gg ")
        return when {
            norm.contains("sonic") && norm.contains("knuckles") -> "sonic_knuckles"
            norm.contains("sonic") && norm.contains("spinball") -> "sonic_spinball"
            norm.contains("sonic") && (norm.contains(" 3") || norm.contains("iii")) -> "sonic_3"
            norm.contains("sonic") && (norm.contains(" 2") || norm.contains("ii")) -> "sonic_2"
            norm.contains("sonic") && isGameGear -> "sonic_1_gg"
            norm.contains("sonic") && norm.contains("hedgehog") -> "sonic_1"
            norm.contains("flicky") -> "flicky"
            norm.contains("aladdin") -> "aladdin"
            norm.contains("lion king") -> "lion_king"
            norm.contains("castle of illusion") -> "castle_of_illusion"
            norm.contains("world of illusion") -> "world_of_illusion"
            norm.contains("alex kidd") -> "alex_kidd"
            norm.contains("ristar") -> "ristar"
            norm.contains("tiny toon") -> "tiny_toon"
            norm.contains("ecco") -> "ecco"
            norm.contains("kid chameleon") -> "kid_chameleon"
            norm.contains("quackshot") || norm.contains("quack shot") -> "quackshot"
            norm.contains("columns") -> "columns"
            norm.contains("bonanza") -> "bonanza_bros"
            norm.contains("taz") && norm.contains("mania") -> "taz_mania"
            norm.contains("dynamite headdy") -> "dynamite_headdy"
            norm.contains("mean bean") -> "mean_bean"
            else -> null
        }
    }

    /**
     * Returns the cached cover [Bitmap] immediately if available, or kicks off an asynchronous
     * load/fetch and invokes [onLoaded] when ready. Safe to call from 60fps `Canvas.onDraw`.
     */
    fun getOrLoad(context: Context, rom: GenesisRomInfo, onLoaded: (() -> Unit)? = null): Bitmap? {
        val assetKey = bundledAssetKey(rom.title, rom.fileName)
        val cacheKey = assetKey ?: rom.id
        memoryCache[cacheKey]?.let { return it }

        // Fast path: bundled offline cover in assets/sega_covers/
        if (assetKey != null && cacheKey !in missingKeys) {
            val bmp = runCatching {
                context.assets.open("sega_covers/$assetKey.webp").use(BitmapFactory::decodeStream)
            }.getOrNull()
            if (bmp != null) {
                memoryCache[cacheKey] = bmp
                return bmp
            }
            missingKeys += cacheKey
        }

        // Disk cache path: previously fetched cover for a custom user ROM
        val diskFile = coverCacheFile(context, rom.id)
        if (diskFile.exists() && cacheKey !in missingKeys) {
            val bmp = runCatching { BitmapFactory.decodeFile(diskFile.absolutePath) }.getOrNull()
            if (bmp != null) {
                memoryCache[cacheKey] = bmp
                return bmp
            }
        }

        // Background fetch from Libretro Thumbnails (attempted at most once per session per ROM)
        if (cacheKey !in missingKeys && pendingDownloads.add(cacheKey)) {
            val appCtx = context.applicationContext
            ioExecutor.execute {
                try {
                    val fetched = fetchRemoteCover(rom, diskFile)
                    if (fetched != null) {
                        memoryCache[cacheKey] = fetched
                        onLoaded?.invoke()
                    } else {
                        missingKeys += cacheKey
                    }
                } finally {
                    pendingDownloads.remove(cacheKey)
                }
            }
        }
        return null
    }

    private fun coverCacheFile(context: Context, romId: String): File {
        val dir = File(File(context.filesDir, "genesis_roms"), "covers").apply { mkdirs() }
        return File(dir, "$romId.png")
    }

    private fun fetchRemoteCover(rom: GenesisRomInfo, destFile: File): Bitmap? {
        val ext = rom.fileName.substringAfterLast('.', "").lowercase()
        val repo = when (ext) {
            "gg" -> "Sega_-_Game_Gear"
            "sms" -> "Sega_-_Master_System_-_Mark_III"
            else -> "Sega_-_Mega_Drive_-_Genesis"
        }
        val cleanTitle = cleanTitleForLibretro(rom.title)
        if (cleanTitle.length < 2) return null

        val regions = listOf("(USA, Europe)", "(World)", "(USA)", "(Europe)", "(Japan, USA)")
        val titleVariants = linkedSetOf(
            cleanTitle,
            toTitleCase(cleanTitle),
        )
        for (t in titleVariants) {
            for (region in regions) {
                val fileName = "$t $region.png"
                val encoded = URLEncoder.encode(fileName, "UTF-8").replace("+", "%20")
                val url = "https://raw.githubusercontent.com/libretro-thumbnails/$repo/master/Named_Boxarts/$encoded"
                val bytes = downloadBytes(url) ?: continue
                val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
                if (opts.outWidth <= 0 || opts.outHeight <= 0) continue
                val sampleSize = maxOf(1, maxOf(opts.outWidth / 360, opts.outHeight / 480))
                val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
                val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, decodeOpts) ?: continue
                runCatching { destFile.writeBytes(bytes) }
                return bmp
            }
        }
        return null
    }

    private fun downloadBytes(urlString: String): ByteArray? = runCatching {
        val conn = (URL(urlString).openConnection() as HttpURLConnection).apply {
            connectTimeout = 6_000
            readTimeout = 8_000
            setRequestProperty("User-Agent", "ActiveKids/1.0")
        }
        try {
            if (conn.responseCode != HttpURLConnection.HTTP_OK) return@runCatching null
            conn.inputStream.use { it.readBytes() }
        } finally {
            conn.disconnect()
        }
    }.getOrNull()

    private fun cleanTitleForLibretro(title: String): String =
        title.replace(Regex("\\s*\\([^)]*\\)"), "")
            .replace('&', '_')
            .replace(':', '_')
            .replace('/', '_')
            .replace(Regex("\\s+"), " ")
            .trim()

    private fun toTitleCase(text: String): String {
        val minor = setOf("of", "the", "in", "and", "to", "a", "an")
        return text.lowercase().split(' ').mapIndexed { idx, w ->
            if (w.isEmpty()) w
            else if (idx > 0 && w in minor) w
            else w.replaceFirstChar { it.uppercaseChar() }
        }.joinToString(" ")
    }

    private fun normalize(raw: String): String =
        raw.lowercase()
            .replace(Regex("[^a-z0-9]+"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
}
