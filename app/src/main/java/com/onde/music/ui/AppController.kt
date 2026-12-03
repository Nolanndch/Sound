package com.onde.music.ui

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.BarChart
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.vector.ImageVector
import com.onde.music.OndeApp
import com.onde.music.data.SmartKind
import com.onde.music.data.Song
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.launch

sealed interface Screen {
    data object Home : Screen
    data object Search : Screen
    data object Library : Screen
    data object Playlists : Screen
    data object Stats : Screen
    data object History : Screen
    data object Settings : Screen
    data object Equalizer : Screen
    data class AlbumS(val id: Long) : Screen
    data class ArtistS(val name: String) : Screen
    data class FolderS(val path: String) : Screen
    data class GenreS(val name: String) : Screen
    data class PlaylistDetail(val id: Long) : Screen
    data class SmartS(val kind: SmartKind) : Screen
}

enum class NavTab(val label: String, val icon: ImageVector, val root: Screen) {
    HOME("Accueil", Icons.Rounded.Home, Screen.Home),
    SEARCH("Recherche", Icons.Rounded.Search, Screen.Search),
    LIBRARY("Biblio", Icons.Rounded.LibraryMusic, Screen.Library),
    PLAYLISTS("Playlists", Icons.AutoMirrored.Rounded.QueueMusic, Screen.Playlists),
    STATS("Stats", Icons.Rounded.BarChart, Screen.Stats),
}

/** État global de l'interface (navigation, feuilles, messages). Survit à la recréation de l'activité. */
class AppController(val app: OndeApp) {
    val repo get() = app.repo
    val player get() = app.player
    val settings get() = app.settings
    val effects get() = app.effects
    val scope = MainScope()

    val nav = mutableStateListOf<Screen>(Screen.Home)
    private val savedStacks = mutableMapOf<NavTab, List<Screen>>()
    var tab by mutableStateOf(NavTab.HOME)
    var nowPlaying by mutableStateOf(false)
    var queueOpen by mutableStateOf(false)
    var menuSong by mutableStateOf<Song?>(null)
    var menuPlaylist by mutableStateOf<Pair<Long, Int>?>(null)
    var pickerSongs by mutableStateOf<List<Song>?>(null)
    var infoSong by mutableStateOf<Song?>(null)
    val snackbar = SnackbarHostState()

    fun open(s: Screen) {
        nowPlaying = false
        queueOpen = false
        if (nav.lastOrNull() != s) nav.add(s)
    }

    fun selectTab(t: NavTab, restoreStack: Boolean = false) {
        val next = if (restoreStack && t != tab) savedStacks.remove(t) else null
        if (t != tab) savedStacks[tab] = nav.toList()
        tab = t
        nav.clear()
        nav.addAll(next ?: listOf(t.root))
    }

    fun back(): Boolean {
        when {
            queueOpen -> queueOpen = false
            nowPlaying -> nowPlaying = false
            nav.size > 1 -> nav.removeAt(nav.lastIndex)
            tab != NavTab.HOME -> selectTab(NavTab.HOME)
            else -> return false
        }
        return true
    }

    fun toast(msg: String) {
        scope.launch {
            snackbar.currentSnackbarData?.dismiss()
            snackbar.showSnackbar(msg, duration = SnackbarDuration.Short)
        }
    }

    fun openSongMenu(song: Song, playlist: Pair<Long, Int>? = null) {
        menuPlaylist = playlist
        menuSong = song
    }
}

val LocalApp = staticCompositionLocalOf<AppController> { error("AppController absent") }
