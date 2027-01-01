package com.activekids.audio

import android.content.Context
import android.content.res.AssetFileDescriptor
import android.media.MediaPlayer
import com.activekids.game.GameKind
import com.activekids.game.Chapter
import com.activekids.game.instrumentals
import com.activekids.game.songs
import com.activekids.i18n.AppLanguage
import com.activekids.settings.AppSettings
import com.activekids.settings.PianoSong

/** Uses the project's device instrumentation with -e gameSongs true. */
internal class GameSongPlayback(private val context: Context) {
    fun checkAll(): Int {
        val files = mutableSetOf<String>()
        for (language in AppLanguage.entries) {
            val settings = AppSettings(language = language)
            for (kind in GameKind.entries) {
                if (kind == GameKind.MAGIC_PIANO) {
                    val path = checkNotNull(PianoSong.opening(language).audioAssetPath)
                    check(files.add(path))
                    context.assets.openFd(path).use(::prepare)
                } else {
                    val tracks = checkNotNull(kind.songs(settings))
                    check(tracks.first().language == language)
                    for (music in tracks) {
                        val name = context.resources.getResourceEntryName(music.resource)
                        val suffix = music.language?.code ?: "break"
                        check(name == "music_kids_${kind.name.lowercase()}_$suffix") { "Wrong song: $name" }
                        if (files.add(name)) context.resources.openRawResourceFd(music.resource).use(::prepare)
                    }
                }
            }
        }
        val encore = checkNotNull(PianoSong.STARLIGHT.audioAssetPath)
        check(files.add(encore))
        context.assets.openFd(encore).use(::prepare)
        for (chapter in Chapter.entries) {
            for (track in chapter.instrumentals.orEmpty()) {
                val name = context.resources.getResourceEntryName(track.resource)
                check(name.startsWith("music_kids_${chapter.game.name.lowercase()}_suite"))
                check(files.add(name))
                context.resources.openRawResourceFd(track.resource).use(::prepare)
            }
        }
        return files.size
    }

    private fun prepare(file: AssetFileDescriptor) {
        val player = MediaPlayer()
        try {
            player.setDataSource(file.fileDescriptor, file.startOffset, file.length)
            player.prepare()
            check(player.duration > 0)
        } finally {
            player.release()
        }
    }
}
