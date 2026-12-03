package com.onde.music.playback

import android.content.SharedPreferences
import com.onde.music.data.Library
import com.onde.music.data.Song

internal data class SavedPlayback(val songs: List<Song>, val index: Int, val positionMs: Long)

internal fun restoreSavedPlayback(prefs: SharedPreferences, library: Library): SavedPlayback {
    val savedIndex = prefs.getInt("q_index", 0)
    val savedPosition = prefs.getLong("q_pos", 0L).coerceAtLeast(0L)
    val songs = mutableListOf<Song>()
    var match = -1
    val savedIds = prefs.getString("q_ids", "").orEmpty().split(',')
    savedIds.forEachIndexed { index, id ->
        val song = id.toLongOrNull()?.let { library.byId[it] } ?: return@forEachIndexed
        if (index == savedIndex) match = songs.size
        songs += song
    }
    if (match < 0) return SavedPlayback(songs, 0, 0L)

    val duration = songs[match].duration
    if (duration > 0L && savedPosition >= duration) {
        return SavedPlayback(songs, (match + 1) % songs.size, 0L)
    }
    return SavedPlayback(songs, match, savedPosition)
}
