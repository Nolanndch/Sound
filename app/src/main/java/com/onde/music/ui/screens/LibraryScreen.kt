package com.onde.music.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Sort
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.onde.music.data.*
import com.onde.music.ui.LocalApp
import com.onde.music.ui.Screen
import com.onde.music.ui.components.*
import com.onde.music.ui.theme.*
import kotlinx.coroutines.launch

private val LIB_TABS = listOf("Titres", "Albums", "Artistes", "Dossiers", "Genres")

@Composable
fun LibraryScreen(pad: PaddingValues) {
    val app = LocalApp.current
    val lib by app.repo.library.collectAsState()
    val scanning by app.repo.scanning.collectAsState()
    val pager = rememberPagerState { LIB_TABS.size }
    val scope = rememberCoroutineScope()
    Column(Modifier.fillMaxSize()) {
        TopBar("Bibliothèque", big = true) {
            if (scanning) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
            IconButton(onClick = { app.repo.refresh(); app.toast("Analyse de la bibliothèque…") }) { Icon(Icons.Rounded.Refresh, "Rescanner") }
            IconButton(onClick = { app.open(Screen.Settings) }) { Icon(Icons.Rounded.Settings, "Réglages") }
        }
        LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            itemsIndexed(LIB_TABS) { i, t ->
                Pill(t, pager.currentPage == i, { scope.launch { pager.animateScrollToPage(i) } })
            }
        }
        Spacer(Modifier.height(8.dp))
        HorizontalPager(pager, Modifier.weight(1f)) { page ->
            when (page) {
                0 -> SongsTab(lib, pad)
                1 -> AlbumsTab(lib, pad)
                2 -> ArtistsTab(lib, pad)
                3 -> FoldersTab(lib, pad)
                else -> GenresTab(lib, pad)
            }
        }
    }
}

@Composable
private fun SongsTab(lib: Library, pad: PaddingValues) {
    val app = LocalApp.current
    val sort by app.settings.songSort.collectAsState()
    val counts by app.repo.playCounts.collectAsState()
    val ps by app.player.state.collectAsState()
    val songs = remember(lib, sort, if (sort == 5) counts else null) { sortSongs(lib.songs, sort, counts) }
    val total = remember(songs) { songs.sumOf { it.duration } }
    val state = rememberLazyListState()
    val scope = rememberCoroutineScope()
    var sortMenu by remember { mutableStateOf(false) }
    if (lib.songs.isEmpty()) {
        EmptyState(Icons.Rounded.MusicNote, "Aucun titre", "Ajoute des MP3 sur ton téléphone puis rescanne.", action = "Rescanner") { app.repo.refresh() }
        return
    }
    Box(Modifier.fillMaxSize()) {
        LazyColumn(Modifier.fillMaxSize(), state = state, contentPadding = PaddingValues(bottom = pad.calculateBottomPadding() + 16.dp)) {
            item(key = "head") {
                Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(songsSummary(songs.size, total), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
                    Box {
                        TextButton(onClick = { sortMenu = true }) {
                            Icon(Icons.AutoMirrored.Rounded.Sort, null, Modifier.size(18.dp)); Spacer(Modifier.width(4.dp)); Text(SORT_LABELS[sort])
                        }
                        DropdownMenu(expanded = sortMenu, onDismissRequest = { sortMenu = false }) {
                            SORT_LABELS.forEachIndexed { i, l ->
                                DropdownMenuItem(
                                    text = { Text(l) },
                                    onClick = { app.settings.setSongSort(i); sortMenu = false },
                                    trailingIcon = { if (i == sort) Icon(Icons.Rounded.Check, null) },
                                )
                            }
                        }
                    }
                    FilledIconButton(onClick = { app.player.play(songs, -1, true, "Tous les titres") }) { Icon(Icons.Rounded.Shuffle, "Aléatoire") }
                }
            }
            items(songs.size, key = { songs[it].id }, contentType = { "song" }) { i ->
                val s = songs[i]
                SongRow(
                    s, s.id == ps.songId, ps.isPlaying,
                    onClick = { app.player.play(songs, i, null, "Tous les titres") },
                    onMore = { app.openSongMenu(s) },
                    modifier = if (sort == 0 && songs.size > 40) Modifier.padding(end = 18.dp) else Modifier,
                )
            }
        }
        if (sort == 0 && songs.size > 40) {
            AlphabetScrubber(
                Modifier.align(Alignment.CenterEnd).padding(top = 48.dp, bottom = pad.calculateBottomPadding() + 8.dp).fillMaxHeight()
            ) { c ->
                val idx = songs.indexOfFirst { letterOf(it.title) >= c }.let { if (it < 0) songs.lastIndex else it }
                scope.launch { state.scrollToItem(idx + 1) }
            }
        }
    }
}

@Composable
private fun AlbumsTab(lib: Library, pad: PaddingValues) {
    val app = LocalApp.current
    if (lib.albums.isEmpty()) { EmptyState(Icons.Rounded.Album, "Aucun album", null); return }
    LazyVerticalGrid(
        columns = GridCells.Adaptive(150.dp),
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = pad.calculateBottomPadding() + 16.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        items(lib.albums, key = { it.id }) { a -> AlbumCard(a, Modifier.fillMaxWidth()) { app.open(Screen.AlbumS(a.id)) } }
    }
}

@Composable
private fun ArtistsTab(lib: Library, pad: PaddingValues) {
    val app = LocalApp.current
    if (lib.artists.isEmpty()) { EmptyState(Icons.Rounded.Person, "Aucun artiste", null); return }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = pad.calculateBottomPadding() + 16.dp)) {
        items(lib.artists, key = { it.name }) { a -> ArtistRow(a) { app.open(Screen.ArtistS(a.name)) } }
    }
}

@Composable
private fun FoldersTab(lib: Library, pad: PaddingValues) {
    val app = LocalApp.current
    if (lib.folders.isEmpty()) { EmptyState(Icons.Rounded.Folder, "Aucun dossier", null); return }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = pad.calculateBottomPadding() + 16.dp)) {
        items(lib.folders, key = { it.path }) { f ->
            Row(
                Modifier.fillMaxWidth().clickable { app.open(Screen.FolderS(f.path)) }.padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.size(52.dp).clip(RoundedCornerShape(12.dp)).background(Surface2), contentAlignment = Alignment.Center) {
                    Icon(Icons.Rounded.Folder, null, tint = MaterialTheme.colorScheme.primary)
                }
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(f.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(prettyPath(f.path), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Text("${f.songs.size}", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.width(8.dp))
            }
        }
    }
}

@Composable
private fun GenresTab(lib: Library, pad: PaddingValues) {
    val app = LocalApp.current
    if (lib.genres.isEmpty()) {
        EmptyState(Icons.Rounded.Category, "Aucun genre", "Les genres proviennent des tags (ID3) de tes fichiers MP3.")
        return
    }
    LazyVerticalGrid(
        columns = GridCells.Fixed(2),
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = pad.calculateBottomPadding() + 16.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        items(lib.genres, key = { it.name }) { g -> GenreTile(g) { app.open(Screen.GenreS(g.name)) } }
    }
}

@Composable
fun GenreTile(g: Genre, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Box(
        modifier.fillMaxWidth().height(96.dp).clip(RoundedCornerShape(14.dp)).background(genreColor(g.name))
            .clickable(onClick = onClick).padding(14.dp)
    ) {
        Text(g.name, style = MaterialTheme.typography.titleLarge, color = Color.White, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Text(plural(g.songs.size, "titre"), style = MaterialTheme.typography.labelMedium, color = Color.White.copy(alpha = 0.8f), modifier = Modifier.align(Alignment.BottomStart))
    }
}
