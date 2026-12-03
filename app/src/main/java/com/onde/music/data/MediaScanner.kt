package com.onde.music.data

import android.content.ContentUris
import android.content.Context
import android.os.Build
import android.provider.MediaStore

object MediaScanner {
    private val VOICE_HINTS = listOf(
        "voice notes", "/recordings/", "/recorder/", "/call/", "callrecord", "sound_recorder",
        "/ringtones/", "/notifications/", "/alarms/", "/ui/", "whatsapp audio/private",
    )

    fun scan(ctx: Context, minDurationSec: Int, hideVoice: Boolean, excluded: Set<String>): List<Song> {
        val uri = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
        val cols = mutableListOf(
            MediaStore.Audio.Media._ID,
            MediaStore.Audio.Media.TITLE,
            MediaStore.Audio.Media.ARTIST,
            MediaStore.Audio.Media.ALBUM,
            MediaStore.Audio.Media.ALBUM_ID,
            MediaStore.Audio.Media.DURATION,
            MediaStore.Audio.Media.DATA,
            MediaStore.Audio.Media.DATE_ADDED,
            MediaStore.Audio.Media.TRACK,
            MediaStore.Audio.Media.YEAR,
            MediaStore.Audio.Media.SIZE,
            MediaStore.Audio.Media.DISPLAY_NAME,
            MediaStore.Audio.Media.RELATIVE_PATH,
            MediaStore.Audio.Media.MIME_TYPE,
        )
        val hasGenre = Build.VERSION.SDK_INT >= 30
        if (hasGenre) cols += MediaStore.Audio.Media.GENRE

        val durationClause = if (minDurationSec > 0) "${MediaStore.Audio.Media.DURATION} >= ? AND " else ""
        val selection = durationClause +
            "${MediaStore.Audio.Media.IS_RINGTONE} = 0 AND " +
            "${MediaStore.Audio.Media.IS_NOTIFICATION} = 0 AND " +
            "${MediaStore.Audio.Media.IS_ALARM} = 0"
        val args = if (minDurationSec > 0) arrayOf((minDurationSec * 1000L).toString()) else null

        val out = ArrayList<Song>()
        ctx.contentResolver.query(uri, cols.toTypedArray(), selection, args, null)?.use { c ->
            val iId = c.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
            val iTitle = c.getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE)
            val iArtist = c.getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST)
            val iAlbum = c.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM)
            val iAlbumId = c.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM_ID)
            val iDur = c.getColumnIndexOrThrow(MediaStore.Audio.Media.DURATION)
            val iData = c.getColumnIndexOrThrow(MediaStore.Audio.Media.DATA)
            val iAdded = c.getColumnIndexOrThrow(MediaStore.Audio.Media.DATE_ADDED)
            val iTrack = c.getColumnIndexOrThrow(MediaStore.Audio.Media.TRACK)
            val iYear = c.getColumnIndexOrThrow(MediaStore.Audio.Media.YEAR)
            val iSize = c.getColumnIndexOrThrow(MediaStore.Audio.Media.SIZE)
            val iName = c.getColumnIndexOrThrow(MediaStore.Audio.Media.DISPLAY_NAME)
            val iRel = c.getColumnIndexOrThrow(MediaStore.Audio.Media.RELATIVE_PATH)
            val iMime = c.getColumnIndexOrThrow(MediaStore.Audio.Media.MIME_TYPE)
            val iGenre = if (hasGenre) c.getColumnIndex(MediaStore.Audio.Media.GENRE) else -1

            while (c.moveToNext()) {
                val id = c.getLong(iId)
                val name = c.getString(iName) ?: ""
                val path = c.getString(iData)
                    ?: ("/storage/emulated/0/" + (c.getString(iRel) ?: "") + name)
                val folder = path.substringBeforeLast('/', "")
                if (excluded.any { folder == it || folder.startsWith("$it/") }) continue
                if (hideVoice) {
                    val low = path.lowercase()
                    if (VOICE_HINTS.any { low.contains(it) }) continue
                }
                val rawArtist = c.getString(iArtist)
                val artist = if (rawArtist.isNullOrBlank() || rawArtist == "<unknown>") "Artiste inconnu" else rawArtist.trim()
                val rawAlbum = c.getString(iAlbum)
                val album = if (rawAlbum.isNullOrBlank() || rawAlbum == "<unknown>") "Album inconnu" else rawAlbum.trim()
                val title = c.getString(iTitle)?.takeIf { it.isNotBlank() } ?: name.substringBeforeLast('.')
                out += Song(
                    id = id,
                    title = title.trim(),
                    artist = artist,
                    album = album,
                    albumId = c.getLong(iAlbumId),
                    duration = c.getLong(iDur),
                    uri = ContentUris.withAppendedId(uri, id),
                    path = path,
                    folder = folder,
                    dateAdded = c.getLong(iAdded) * 1000L,
                    track = c.getInt(iTrack),
                    year = c.getInt(iYear),
                    genre = if (iGenre >= 0) c.getString(iGenre) ?: "" else "",
                    size = c.getLong(iSize),
                    mime = c.getString(iMime) ?: "audio/mpeg",
                )
            }
        }
        return out
    }
}
