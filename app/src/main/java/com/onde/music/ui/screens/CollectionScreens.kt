@file:OptIn(ExperimentalMaterial3Api::class)

package com.onde.music.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.*
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.onde.music.data.*
import com.onde.music.ui.LocalApp
import com.onde.music.ui.Screen
import com.onde.music.ui.components.*
import com.onde.music.ui.theme.*

@Composable
private fun NotFound(text: String) {
    val app = LocalApp.current
    Column(Modifier.fillMaxSize()) {
        TopBar("", onBack = { app.back() })
        EmptyState(Icons.Rounded.SearchOff, text, "Il a peut-être été supprimé ou déplacé.")
    }
}

// ---------- Album ----------

@Composable
fun AlbumScreen(id: Long, pad: PaddingValues) {
    val app = LocalApp.current
    val lib by app.repo.library.collectAsState()
    val ps by app.player.state.collectAsState()
    val album = lib.albumById[id] ?: return NotFound("Album introuvable")
    val color = rememberArtColor(album.art, Surface2)
    val source = "Album · ${album.title}"
    val more = remember(lib, album) { lib.artistByName[album.artist]?.albums?.filter { it.id != album.id }.orEmpty() }
    LazyColumnWithPad(pad) {
        item {
            CollectionHeader(
                album.title, album.artist, color,
                art = { Artwork(album.art, album.title, Modifier.size(232.dp).shadow(24.dp, RoundedCornerShape(14.dp)), RoundedCornerShape(14.dp), px = 720) },
                onSubtitleClick = { app.open(Screen.ArtistS(album.artist)) },
                meta = listOfNotNull("Album", album.year.takeIf { it > 0 }?.toString(), songsSummary(album.songs.size, album.duration)).joinToString(" · "),
            )
        }
        item { CollectionActions(album.songs, source) }
        itemsIndexedSongs(album.songs, ps.songId, ps.isPlaying, onClick = { i -> app.player.play(album.songs, i, null, source) },
            onMore = { app.openSongMenu(it) }, numbered = true)
        if (more.isNotEmpty()) {
            item { SectionTitle("Plus de ${album.artist}") }
            item {
                LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    items(more, key = { it.id }) { a -> AlbumCard(a, Modifier.width(150.dp)) { app.open(Screen.AlbumS(a.id)) } }
                }
            }
        }
    }
}

// ---------- Artiste ----------

@Composable
fun ArtistScreen(name: String, pad: PaddingValues) {
    val app = LocalApp.current
    val lib by app.repo.library.collectAsState()
    val ps by app.player.state.collectAsState()
    val counts by app.repo.playCounts.collectAsState()
    val artist = lib.artistByName[name] ?: return NotFound("Artiste introuvable")
    val color = rememberArtColor(artist.art, Surface2)
    val source = "Artiste · ${artist.name}"
    val popular = remember(artist, counts) {
        artist.songs.filter { (counts[it.id] ?: 0) > 0 }.sortedByDescending { counts[it.id] ?: 0 }.take(5)
    }
    LazyColumnWithPad(pad) {
        item {
            CollectionHeader(
                artist.name, "Artiste", color,
                art = { Artwork(artist.art, artist.name, Modifier.size(200.dp).shadow(24.dp, CircleShape), CircleShape, px = 600) },
                meta = "${plural(artist.albums.size, "album")} · ${songsSummary(artist.songs.size, artist.songs.sumOf { it.duration })}",
            )
        }
        item { CollectionActions(artist.songs, source) }
        if (popular.isNotEmpty()) {
            item { SectionTitle("Populaires") }
            items(popular.size, key = { "pop${popular[it].id}" }) { i ->
                val s = popular[i]
                SongRow(s, s.id == ps.songId, ps.isPlaying, onClick = { app.player.play(popular, i, null, source) },
                    onMore = { app.openSongMenu(s) }, number = i + 1, subtitle = plural(counts[s.id] ?: 0, "écoute"))
            }
        }
        if (artist.albums.isNotEmpty()) {
            item { SectionTitle("Albums") }
            item {
                LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    items(artist.albums, key = { it.id }) { a -> AlbumCard(a, Modifier.width(150.dp)) { app.open(Screen.AlbumS(a.id)) } }
                }
            }
        }
        item { SectionTitle("Tous les titres") }
        itemsIndexedSongs(artist.songs, ps.songId, ps.isPlaying, onClick = { i -> app.player.play(artist.songs, i, null, source) },
            onMore = { app.openSongMenu(it) }, keyPrefix = "all")
    }
}

// ---------- Dossier / Genre / Listes intelligentes ----------

@Composable
fun FolderScreen(path: String, pad: PaddingValues) {
    val app = LocalApp.current
    val lib by app.repo.library.collectAsState()
    val folder = lib.folders.firstOrNull { it.path == path } ?: return NotFound("Dossier introuvable")
    val c = MaterialTheme.colorScheme.primary
    CollectionScreen(
        folder.name, prettyPath(folder.path), folder.songs, "Dossier · ${folder.name}", c.copy(alpha = 0.35f), pad,
        art = {
            Box(
                Modifier.size(180.dp).shadow(20.dp, RoundedCornerShape(28.dp)).clip(RoundedCornerShape(28.dp))
                    .background(Brush.linearGradient(listOf(c, c.copy(alpha = 0.4f)))),
                contentAlignment = Alignment.Center,
            ) { Icon(Icons.Rounded.Folder, null, tint = Color.White, modifier = Modifier.size(84.dp)) }
        },
        menu = { close ->
            DropdownMenuItem(
                text = { Text("Masquer ce dossier") },
                leadingIcon = { Icon(Icons.Rounded.VisibilityOff, null) },
                onClick = {
                    close()
                    app.settings.exclude(folder.path)
                    app.repo.refresh()
                    app.back()
                    app.toast("Dossier masqué — réaffichable dans les réglages")
                },
            )
        },
    )
}

@Composable
fun GenreScreen(name: String, pad: PaddingValues) {
    val app = LocalApp.current
    val lib by app.repo.library.collectAsState()
    val genre = lib.genres.firstOrNull { it.name == name } ?: return NotFound("Genre introuvable")
    val c = genreColor(genre.name)
    CollectionScreen(
        genre.name, "Genre", genre.songs, "Genre · ${genre.name}", c.copy(alpha = 0.6f), pad,
        art = {
            Box(
                Modifier.size(180.dp).shadow(20.dp, RoundedCornerShape(28.dp)).clip(RoundedCornerShape(28.dp))
                    .background(Brush.linearGradient(listOf(c, c.copy(alpha = 0.45f)))),
                contentAlignment = Alignment.Center,
            ) { Icon(Icons.Rounded.Category, null, tint = Color.White, modifier = Modifier.size(80.dp)) }
        },
    )
}

@Composable
fun SmartScreen(kind: SmartKind, pad: PaddingValues) {
    val app = LocalApp.current
    val lib by app.repo.library.collectAsState()
    val favs by app.repo.favorites.collectAsState()
    val counts by app.repo.playCounts.collectAsState()
    val ver by app.repo.statsVersion.collectAsState()
    val key: Any? = when (kind) {
        SmartKind.FAVORITES -> favs
        SmartKind.RECENT_PLAYED -> ver
        SmartKind.MOST_PLAYED, SmartKind.NEVER_PLAYED -> counts
        else -> null
    }
    val songs by produceState<List<Song>?>(null, kind, lib, key) { value = app.repo.smartSongs(kind) }
    CollectionScreen(
        kind.title, kind.subtitle, songs ?: emptyList(), kind.title, kind.colors().first().copy(alpha = 0.7f), pad,
        art = { Box(Modifier.shadow(20.dp, RoundedCornerShape(24.dp))) { SmartIcon(kind, 190.dp, 24.dp) } },
        loading = songs == null,
        emptyText = when (kind) {
            SmartKind.FAVORITES -> "Appuie sur ♥ pour liker un titre"
            SmartKind.MOST_PLAYED, SmartKind.RECENT_PLAYED -> "Écoute quelques titres, ils apparaîtront ici"
            else -> "Rien ici pour l'instant"
        },
    )
}

// ---------- Playlists ----------

@Composable
fun PlaylistsScreen(pad: PaddingValues) {
    val app = LocalApp.current
    val playlists by app.repo.playlists.collectAsState()
    val lib by app.repo.library.collectAsState()
    val favs by app.repo.favorites.collectAsState()
    var creating by remember { mutableStateOf(false) }
    var menuFor by remember { mutableStateOf<Playlist?>(null) }
    var renaming by remember { mutableStateOf<Playlist?>(null) }
    var deleting by remember { mutableStateOf<Playlist?>(null) }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = pad.calculateBottomPadding() + 24.dp)) {
        item {
            TopBar("Playlists", big = true) {
                IconButton(onClick = { creating = true }) { Icon(Icons.Rounded.Add, "Créer une playlist") }
            }
        }
        item { SectionTitle("Mes playlists") }
        if (playlists.isEmpty()) item {
            EmptyState(Icons.AutoMirrored.Rounded.QueueMusic, "Aucune playlist", "Crée ta première playlist et ajoute-y tes titres préférés.",
                action = "Créer une playlist") { creating = true }
        }
        items(playlists, key = { it.id }, contentType = { "playlist" }) { p ->
            val songs = remember(p, lib) { p.songIds.mapNotNull { lib.byId[it] } }
            val duration = remember(songs) { songs.sumOf { it.duration } }
            PlaylistListRow(
                title = p.name, subtitle = songsSummary(songs.size, duration), tint = MaterialTheme.colorScheme.primary,
                onClick = { app.open(Screen.PlaylistDetail(p.id)) },
                artwork = { Collage(songs, p.name, Modifier.size(56.dp), RoundedCornerShape(14.dp), 160) },
            ) {
                IconButton(onClick = { menuFor = p }, modifier = Modifier.size(44.dp)) {
                    Icon(Icons.Rounded.MoreVert, "Options de ${p.name}", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        item { SectionTitle("Playlists automatiques") }
        items(SmartKind.entries, key = { it.name }, contentType = { "playlist" }) { kind ->
            SmartRow(kind, if (kind == SmartKind.FAVORITES) plural(favs.size, "titre") else kind.subtitle)
        }
    }

    if (creating) TextInputDialog("Nouvelle playlist", "", "Créer", { creating = false }) { name ->
        creating = false
        app.repo.createPlaylist(name) { id -> app.open(Screen.PlaylistDetail(id)) }
    }
    menuFor?.let { p ->
        val songs = p.songIds.mapNotNull { lib.byId[it] }
        ModalBottomSheet(onDismissRequest = { menuFor = null }, containerColor = Surface1) {
            Text(p.name, style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp))
            MenuRow(Icons.Rounded.PlayArrow, "Lecture", { menuFor = null; app.player.play(songs, 0, false, "Playlist · ${p.name}") })
            MenuRow(Icons.Rounded.Shuffle, "Lecture aléatoire", { menuFor = null; app.player.play(songs, -1, true, "Playlist · ${p.name}") })
            MenuRow(Icons.AutoMirrored.Rounded.QueueMusic, "Ajouter à la file d'attente", { menuFor = null; app.player.addToQueue(songs); app.toast("Ajouté à la file") })
            MenuRow(Icons.Rounded.Edit, "Renommer", { menuFor = null; renaming = p })
            MenuRow(Icons.Rounded.Delete, "Supprimer", { menuFor = null; deleting = p }, tint = MaterialTheme.colorScheme.error)
            Spacer(Modifier.height(12.dp))
        }
    }
    renaming?.let { p ->
        TextInputDialog("Renommer la playlist", p.name, "Renommer", { renaming = null }) { app.repo.renamePlaylist(p.id, it); renaming = null }
    }
    deleting?.let { p ->
        ConfirmDialog("Supprimer « ${p.name} » ?", "La playlist sera supprimée. Tes fichiers audio ne sont pas touchés.", "Supprimer", { deleting = null }) {
            app.repo.deletePlaylist(p.id); app.toast("Playlist supprimée")
        }
    }
}

@Composable
private fun SmartRow(kind: SmartKind, subtitle: String) {
    val app = LocalApp.current
    val tint = remember(kind) { kind.colors().first() }
    PlaylistListRow(kind.title, subtitle, tint, { app.open(Screen.SmartS(kind)) }, artwork = {
        SmartIcon(kind, 56.dp, 14.dp)
    }) {
        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, Modifier.size(24.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun PlaylistListRow(
    title: String,
    subtitle: String,
    tint: Color,
    onClick: () -> Unit,
    artwork: @Composable () -> Unit,
    trailing: @Composable () -> Unit,
) {
    val shape = RoundedCornerShape(20.dp)
    val surface = remember(tint) { Brush.horizontalGradient(listOf(tint.copy(alpha = 0.19f).compositeOver(Surface1), Surface1)) }
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 4.dp).clip(shape).background(surface)
            .border(1.dp, tint.copy(alpha = 0.19f), shape).clickable(onClick = onClick)
            .heightIn(min = 70.dp).padding(start = 8.dp, end = 8.dp, top = 7.dp, bottom = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        artwork()
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        Box(Modifier.width(44.dp), contentAlignment = Alignment.Center) {
            trailing()
        }
    }
}

@Composable
fun PlaylistScreen(id: Long, pad: PaddingValues) {
    val app = LocalApp.current
    val playlists by app.repo.playlists.collectAsState()
    val lib by app.repo.library.collectAsState()
    val ps by app.player.state.collectAsState()
    val pl = playlists.firstOrNull { it.id == id } ?: return NotFound("Playlist introuvable")
    val entries = remember(pl, lib) { pl.songIds.mapIndexedNotNull { i, sid -> lib.byId[sid]?.let { i to it } } }
    val songs = remember(entries) { entries.map { it.second } }
    var edit by remember { mutableStateOf(false) }
    var renaming by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    var picking by remember { mutableStateOf(false) }
    val color = rememberArtColor(songs.firstOrNull()?.uri, Surface2)
    val source = "Playlist · ${pl.name}"

    fun swap(a: Int, b: Int) {
        val l = pl.songIds.toMutableList()
        val t = l[a]; l[a] = l[b]; l[b] = t
        app.repo.setPlaylistSongs(pl.id, l)
    }

    LazyColumnWithPad(pad) {
        item {
            CollectionHeader(
                pl.name, "Playlist", color,
                art = { Box(Modifier.shadow(24.dp, RoundedCornerShape(14.dp))) { Collage(songs, pl.name, Modifier.size(220.dp), RoundedCornerShape(14.dp), 600) } },
                meta = songsSummary(songs.size, songs.sumOf { it.duration }),
                menu = { close ->
                    DropdownMenuItem(text = { Text("Renommer") }, leadingIcon = { Icon(Icons.Rounded.Edit, null) }, onClick = { close(); renaming = true })
                    DropdownMenuItem(text = { Text("Ajouter des titres") }, leadingIcon = { Icon(Icons.Rounded.Add, null) }, onClick = { close(); picking = true })
                    DropdownMenuItem(text = { Text("Supprimer la playlist") }, leadingIcon = { Icon(Icons.Rounded.Delete, null) }, onClick = { close(); deleting = true })
                },
            )
        }
        item {
            CollectionActions(songs, source) {
                IconButton(onClick = { picking = true }) { Icon(Icons.Rounded.Add, "Ajouter des titres") }
                IconButton(onClick = { edit = !edit }, enabled = songs.isNotEmpty()) {
                    Icon(if (edit) Icons.Rounded.Check else Icons.Rounded.Edit, if (edit) "Terminer" else "Modifier l'ordre",
                        tint = if (edit) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface)
                }
            }
        }
        if (songs.isEmpty()) item {
            EmptyState(Icons.AutoMirrored.Rounded.QueueMusic, "Playlist vide", "Ajoute des titres depuis ta bibliothèque.", action = "Ajouter des titres") { picking = true }
        }
        items(entries.size, key = { "${entries[it].first}-${entries[it].second.id}" }, contentType = { if (edit) "edit-song" else "song" }) { idx ->
            val (pos, s) = entries[idx]
            if (edit) {
                Row(Modifier.fillMaxWidth().padding(start = 16.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Artwork(s.uri, s.album, Modifier.size(44.dp), RoundedCornerShape(6.dp), px = 160)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(s.title, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(s.artist, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                    }
                    IconButton(onClick = { swap(pos, entries[idx - 1].first) }, enabled = idx > 0) { Icon(Icons.Rounded.KeyboardArrowUp, "Monter") }
                    IconButton(onClick = { swap(pos, entries[idx + 1].first) }, enabled = idx < entries.lastIndex) { Icon(Icons.Rounded.KeyboardArrowDown, "Descendre") }
                    IconButton(onClick = { app.repo.removeFromPlaylist(pl.id, pos) }) { Icon(Icons.Rounded.RemoveCircleOutline, "Retirer", tint = MaterialTheme.colorScheme.error) }
                }
            } else {
                SongRow(s, s.id == ps.songId, ps.isPlaying, onClick = { app.player.play(songs, idx, null, source) },
                    onMore = { app.openSongMenu(s, pl.id to pos) })
            }
        }
    }

    if (renaming) TextInputDialog("Renommer la playlist", pl.name, "Renommer", { renaming = false }) { app.repo.renamePlaylist(pl.id, it); renaming = false }
    if (deleting) ConfirmDialog("Supprimer « ${pl.name} » ?", "La playlist sera supprimée. Tes fichiers audio ne sont pas touchés.", "Supprimer", { deleting = false }) {
        app.repo.deletePlaylist(pl.id); app.back(); app.toast("Playlist supprimée")
    }
    if (picking) SongPickerSheet(pl.songIds.toSet(), onDismiss = { picking = false }) { ids ->
        picking = false
        app.repo.addToPlaylist(pl.id, ids) { n -> app.toast("${plural(n, "titre")} ajouté(s)") }
    }
}
