package com.onde.music.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.onde.music.data.*
import com.onde.music.ui.LocalApp
import com.onde.music.ui.Screen
import com.onde.music.ui.components.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

private data class SearchResults(
    val songs: List<Song> = emptyList(),
    val artists: List<Artist> = emptyList(),
    val albums: List<Album> = emptyList(),
    val playlists: List<Playlist> = emptyList(),
) {
    val isEmpty get() = songs.isEmpty() && artists.isEmpty() && albums.isEmpty() && playlists.isEmpty()
}

private fun search(lib: Library, playlists: List<Playlist>, q: String): SearchResults {
    val terms = q.normalized().split(' ').filter { it.isNotBlank() }
    if (terms.isEmpty()) return SearchResults()
    fun match(text: String): Boolean { val n = text.normalized(); return terms.all { n.contains(it) } }
    val first = terms.first()
    val songs = lib.songs.filter { match("${it.title} ${it.artist} ${it.album}") }
        .sortedByDescending { it.title.normalized().startsWith(first) }
    return SearchResults(
        songs = songs.take(60),
        artists = lib.artists.filter { match(it.name) }.take(10),
        albums = lib.albums.filter { match("${it.title} ${it.artist}") }.take(12),
        playlists = playlists.filter { match(it.name) },
    )
}

@Composable
fun SearchScreen(pad: PaddingValues) {
    val app = LocalApp.current
    val lib by app.repo.library.collectAsState()
    val playlists by app.repo.playlists.collectAsState()
    val ps by app.player.state.collectAsState()
    var q by rememberSaveable { mutableStateOf("") }
    val results by produceState(SearchResults(), q, lib, playlists) {
        if (q.isBlank()) { value = SearchResults(); return@produceState }
        delay(120)
        value = withContext(Dispatchers.Default) { search(lib, playlists, q) }
    }
    val kb = LocalSoftwareKeyboardController.current

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = pad.calculateBottomPadding() + 24.dp)) {
        item { TopBar("Rechercher", big = true) }
        item { SearchField(q, { q = it }, "Titres, artistes, albums…", Modifier.padding(horizontal = 16.dp)) { kb?.hide() } }

        if (q.isBlank()) {
            if (lib.genres.isNotEmpty()) {
                item { SectionTitle("Parcourir par genre") }
                lib.genres.take(16).chunked(2).forEach { row ->
                    item {
                        Row(Modifier.padding(horizontal = 16.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            row.forEach { g -> GenreTile(g, Modifier.weight(1f)) { app.open(Screen.GenreS(g.name)) } }
                            if (row.size == 1) Spacer(Modifier.weight(1f))
                        }
                    }
                }
            }
            if (lib.folders.isNotEmpty()) {
                item { SectionTitle("Parcourir par dossier") }
                items(lib.folders.sortedByDescending { it.songs.size }.take(8), key = { "f" + it.path }) { f ->
                    Row(
                        Modifier.fillMaxWidth().clickable { app.open(Screen.FolderS(f.path)) }.padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Rounded.Folder, null, tint = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.width(14.dp))
                        Text(f.name, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("${f.songs.size}", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            return@LazyColumn
        }

        if (results.isEmpty) {
            item { EmptyState(Icons.Rounded.SearchOff, "Aucun résultat", "Essaie avec un autre mot-clé.") }
            return@LazyColumn
        }

        if (results.artists.isNotEmpty()) {
            item { SectionTitle("Artistes") }
            items(results.artists, key = { "a" + it.name }) { a -> ArtistRow(a) { app.open(Screen.ArtistS(a.name)) } }
        }
        if (results.albums.isNotEmpty()) {
            item { SectionTitle("Albums") }
            item {
                LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    items(results.albums, key = { it.id }) { a -> AlbumCard(a, Modifier.width(140.dp)) { app.open(Screen.AlbumS(a.id)) } }
                }
            }
        }
        if (results.playlists.isNotEmpty()) {
            item { SectionTitle("Playlists") }
            items(results.playlists, key = { "p${it.id}" }) { p ->
                val songs = remember(p, lib) { p.songIds.take(12).mapNotNull { lib.byId[it] } }
                Row(
                    Modifier.fillMaxWidth().clickable { app.open(Screen.PlaylistDetail(p.id)) }.padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Collage(songs, p.name, Modifier.size(52.dp), RoundedCornerShape(8.dp), 160)
                    Spacer(Modifier.width(14.dp))
                    Column {
                        Text(p.name, style = MaterialTheme.typography.titleMedium)
                        Text(plural(p.songIds.size, "titre"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
        if (results.songs.isNotEmpty()) {
            item { SectionTitle("Titres") }
            itemsIndexedSongs(results.songs, ps.songId, ps.isPlaying,
                onClick = { i -> kb?.hide(); app.player.play(results.songs, i, null, "Recherche · $q") },
                onMore = { app.openSongMenu(it) }, keyPrefix = "r")
        }
    }
}
