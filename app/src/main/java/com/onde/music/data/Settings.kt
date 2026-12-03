package com.onde.music.data

import android.content.Context
import android.content.SharedPreferences
import android.os.Build
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow

const val DYNAMIC_ACCENT = -1

class Settings(ctx: Context) {
    val prefs: SharedPreferences = ctx.getSharedPreferences("onde", Context.MODE_PRIVATE)

    /** -1 = couleurs Material You tirées du fond d'écran (Android 12+, comme sur les Pixel). */
    val accent = MutableStateFlow(prefs.getInt("accent", if (Build.VERSION.SDK_INT >= 31) DYNAMIC_ACCENT else 0))
    val minDuration = MutableStateFlow(prefs.getInt("min_dur", 30))
    val hideVoice = MutableStateFlow(prefs.getBoolean("hide_voice", true))
    val excluded = MutableStateFlow(prefs.getStringSet("excluded", emptySet())?.toSet() ?: emptySet())
    val skipSilence = MutableStateFlow(prefs.getBoolean("skip_silence", false))
    val weeklyGoal = MutableStateFlow(prefs.getInt("goal_h", 10))
    val songSort = MutableStateFlow(prefs.getInt("song_sort", 0))

    /** Durée du fondu enchaîné en secondes (0 = désactivé). */
    val crossfade = MutableStateFlow(prefs.getInt("crossfade", 6))
    /** Pas de fondu entre deux titres d'un même album (albums live / mixés restent continus). */
    val crossfadeKeepAlbums = MutableStateFlow(prefs.getBoolean("crossfade_albums", true))
    /** Volume uniforme : ReplayGain si présent dans le fichier, sinon compression douce. */
    val normalize = MutableStateFlow(prefs.getBoolean("normalize", true))
    /** Dossier (accès SAF) contenant des fichiers de paroles .lrc. */
    val lyricsFolder = MutableStateFlow(prefs.getString("lyrics_tree", null))

    fun setAccent(v: Int) { accent.value = v; prefs.edit { putInt("accent", v) } }
    fun setMinDuration(v: Int) { minDuration.value = v; prefs.edit { putInt("min_dur", v) } }
    fun setHideVoice(v: Boolean) { hideVoice.value = v; prefs.edit { putBoolean("hide_voice", v) } }
    fun setSkipSilence(v: Boolean) { skipSilence.value = v; prefs.edit { putBoolean("skip_silence", v) } }
    fun setWeeklyGoal(v: Int) { weeklyGoal.value = v; prefs.edit { putInt("goal_h", v) } }
    fun setSongSort(v: Int) { songSort.value = v; prefs.edit { putInt("song_sort", v) } }
    fun setCrossfade(v: Int) { crossfade.value = v; prefs.edit { putInt("crossfade", v) } }
    fun setCrossfadeKeepAlbums(v: Boolean) { crossfadeKeepAlbums.value = v; prefs.edit { putBoolean("crossfade_albums", v) } }
    fun setNormalize(v: Boolean) { normalize.value = v; prefs.edit { putBoolean("normalize", v) } }
    fun setLyricsFolder(v: String?) { lyricsFolder.value = v; prefs.edit { putString("lyrics_tree", v) } }

    fun exclude(path: String) {
        val s = excluded.value + path
        excluded.value = s
        prefs.edit { putStringSet("excluded", s) }
    }

    fun include(path: String) {
        val s = excluded.value - path
        excluded.value = s
        prefs.edit { putStringSet("excluded", s) }
    }
}
