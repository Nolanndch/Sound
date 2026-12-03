@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class, ExperimentalFoundationApi::class)

package com.onde.music.ui.components

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.*
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.media3.common.Player
import com.onde.music.data.*
import com.onde.music.ui.LocalApp
import com.onde.music.ui.Screen
import com.onde.music.ui.theme.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt

@Composable
fun MenuRow(icon: ImageVector, text: String, onClick: () -> Unit, tint: androidx.compose.ui.graphics.Color = MaterialTheme.colorScheme.onSurface) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 24.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = tint.copy(alpha = 0.85f))
        Spacer(Modifier.width(18.dp))
        Text(text, style = MaterialTheme.typography.bodyLarge, color = tint)
    }
}

fun shareSong(ctx: Context, song: Song) {
    val i = Intent(Intent.ACTION_SEND).apply {
        type = song.mime.ifBlank { "audio/*" }
        putExtra(Intent.EXTRA_STREAM, song.uri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    runCatching { ctx.startActivity(Intent.createChooser(i, "Partager « ${song.title} »")) }
}

@Composable
fun SongMenuSheet(song: Song, playlistCtx: Pair<Long, Int>?, onDismiss: () -> Unit) {
    val app = LocalApp.current
    val ctx = LocalContext.current
    val favs by app.repo.favorites.collectAsState()
    val liked = favs.containsKey(song.id)
    val lyricsRepo = (ctx.applicationContext as com.onde.music.OndeApp).lyrics
    val scope = rememberCoroutineScope()
    val pickLrc = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            app.toast(if (lyricsRepo.import(song, uri)) "Paroles associées à « ${song.title} »" else "Ce fichier ne contient pas de paroles lisibles")
        }
    }
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = Surface1) {
        Row(Modifier.padding(horizontal = 24.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Artwork(song.uri, song.album, Modifier.size(56.dp), RoundedCornerShape(8.dp), px = 160)
            Spacer(Modifier.width(14.dp))
            Column {
                Text(song.title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text("${song.artist} · ${song.album}", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        HorizontalDivider(Modifier.padding(vertical = 10.dp), color = MaterialTheme.colorScheme.outlineVariant)
        MenuRow(Icons.AutoMirrored.Rounded.PlaylistPlay, "Lire ensuite", {
            onDismiss(); app.player.playNext(listOf(song)); app.toast("« ${song.title} » sera lu ensuite")
        })
        MenuRow(Icons.AutoMirrored.Rounded.QueueMusic, "Ajouter à la file d'attente", {
            onDismiss(); app.player.addToQueue(listOf(song)); app.toast("Ajouté à la file d'attente")
        })
        MenuRow(if (liked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder, if (liked) "Retirer des titres likés" else "Ajouter aux titres likés", {
            onDismiss(); app.repo.toggleFavorite(song.id); app.toast(if (liked) "Retiré des titres likés" else "Ajouté aux titres likés")
        })
        MenuRow(Icons.AutoMirrored.Rounded.PlaylistAdd, "Ajouter à une playlist", { onDismiss(); app.pickerSongs = listOf(song) })
        if (playlistCtx != null) MenuRow(Icons.Rounded.RemoveCircleOutline, "Retirer de cette playlist", {
            onDismiss(); app.repo.removeFromPlaylist(playlistCtx.first, playlistCtx.second); app.toast("Retiré de la playlist")
        })
        MenuRow(Icons.Rounded.Album, "Voir l'album", { onDismiss(); app.open(Screen.AlbumS(song.albumId)) })
        MenuRow(Icons.Rounded.Person, "Voir l'artiste", { onDismiss(); app.open(Screen.ArtistS(song.artist)) })
        MenuRow(Icons.Rounded.Lyrics, "Associer des paroles (.lrc)", { pickLrc.launch(arrayOf("*/*")) })
        MenuRow(Icons.Rounded.Share, "Partager le fichier", { onDismiss(); shareSong(ctx, song) })
        MenuRow(Icons.Rounded.Info, "Infos sur le titre", { onDismiss(); app.infoSong = song })
        Spacer(Modifier.height(12.dp))
    }
}

@Composable
fun AddToPlaylistDialog(songs: List<Song>, onDismiss: () -> Unit) {
    val app = LocalApp.current
    val playlists by app.repo.playlists.collectAsState()
    val lib by app.repo.library.collectAsState()
    var creating by remember { mutableStateOf(false) }
    if (creating) {
        TextInputDialog("Nouvelle playlist", "", "Créer", onDismiss = { creating = false }) { name ->
            app.repo.createPlaylist(name, songs.map { it.id }) { app.toast("Playlist « $name » créée") }
            onDismiss()
        }
        return
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Surface1,
        title = { Text(if (songs.size == 1) "Ajouter « ${songs.first().title} »" else "Ajouter ${songs.size} titres", maxLines = 2, overflow = TextOverflow.Ellipsis) },
        text = {
            LazyColumn(Modifier.heightIn(max = 400.dp)) {
                item {
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable { creating = true }.padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(Modifier.size(48.dp).clip(RoundedCornerShape(8.dp)).background(Surface3), contentAlignment = Alignment.Center) {
                            Icon(Icons.Rounded.Add, null, tint = MaterialTheme.colorScheme.primary)
                        }
                        Spacer(Modifier.width(12.dp))
                        Text("Nouvelle playlist", style = MaterialTheme.typography.titleSmall)
                    }
                }
                items(playlists, key = { it.id }) { p ->
                    val pSongs = remember(p, lib) { p.songIds.take(12).mapNotNull { lib.byId[it] } }
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable {
                            app.repo.addToPlaylist(p.id, songs.map { it.id }) { n ->
                                app.toast(if (n == 0) "Déjà dans « ${p.name} »" else "Ajouté à « ${p.name} »")
                            }
                            onDismiss()
                        }.padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Collage(pSongs, p.name, Modifier.size(48.dp), RoundedCornerShape(8.dp), 160)
                        Spacer(Modifier.width(12.dp))
                        Column {
                            Text(p.name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(plural(p.songIds.size, "titre"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Annuler") } },
    )
}

@Composable
fun TextInputDialog(title: String, initial: String, confirm: String, onDismiss: () -> Unit, onConfirm: (String) -> Unit) {
    var text by remember { mutableStateOf(initial) }
    val focus = remember { FocusRequester() }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Surface1,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value = text, onValueChange = { text = it }, singleLine = true,
                placeholder = { Text("Nom") }, shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth().focusRequester(focus),
            )
        },
        confirmButton = { TextButton(onClick = { onConfirm(text.trim()) }, enabled = text.isNotBlank()) { Text(confirm) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Annuler") } },
    )
    LaunchedEffect(Unit) { delay(200); runCatching { focus.requestFocus() } }
}

@Composable
fun ConfirmDialog(title: String, text: String, confirm: String, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Surface1,
        title = { Text(title) },
        text = { Text(text) },
        confirmButton = { TextButton(onClick = { onConfirm(); onDismiss() }) { Text(confirm, color = MaterialTheme.colorScheme.error) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Annuler") } },
    )
}

@Composable
fun SongInfoDialog(song: Song, onDismiss: () -> Unit) {
    val app = LocalApp.current
    val info by produceState<Pair<Int, Long>?>(null, song.id) { value = app.repo.songStats(song.id) }
    val date = remember(song) {
        DateTimeFormatter.ofPattern("d MMMM yyyy", Locale.FRENCH).format(Instant.ofEpochMilli(song.dateAdded).atZone(ZoneId.systemDefault()))
    }
    val kbps = if (song.duration > 0) (song.size * 8 / song.duration).toInt() else 0
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Surface1,
        title = { Text(song.title, maxLines = 2, overflow = TextOverflow.Ellipsis) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                InfoLine("Artiste", song.artist)
                InfoLine("Album", song.album)
                if (song.genre.isNotBlank()) InfoLine("Genre", song.genre)
                if (song.year > 0) InfoLine("Année", song.year.toString())
                if (song.trackNo > 0) InfoLine("Piste", song.trackNo.toString())
                InfoLine("Durée", formatDuration(song.duration))
                InfoLine("Format", song.mime.substringAfter('/').uppercase() + if (kbps > 0) " · ~$kbps kb/s" else "")
                InfoLine("Taille", String.format(Locale.FRENCH, "%.1f Mo", song.size / 1_048_576.0))
                info?.let {
                    InfoLine("Écoutes", it.first.toString())
                    InfoLine("Temps d'écoute", formatListen(it.second))
                }
                InfoLine("Ajouté le", date)
                InfoLine("Emplacement", prettyPath(song.path))
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Fermer") } },
    )
}

@Composable
private fun InfoLine(label: String, value: String) {
    Column(Modifier.padding(vertical = 5.dp)) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
fun SongPickerSheet(existing: Set<Long>, onDismiss: () -> Unit, onAdd: (List<Long>) -> Unit) {
    val app = LocalApp.current
    val lib by app.repo.library.collectAsState()
    var q by remember { mutableStateOf("") }
    val selected = remember { mutableStateListOf<Long>() }
    val list by produceState(lib.songs, q, lib) {
        value = if (q.isBlank()) lib.songs else withContext(Dispatchers.Default) {
            val t = q.normalized()
            lib.songs.filter { "${it.title} ${it.artist} ${it.album}".normalized().contains(t) }
        }
    }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = Surface1) {
        Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Ajouter des titres", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
            Button(onClick = { onAdd(selected.toList()) }, enabled = selected.isNotEmpty(), shape = CircleShape) {
                Text(if (selected.isEmpty()) "Ajouter" else "Ajouter (${selected.size})")
            }
        }
        SearchField(q, { q = it }, "Rechercher un titre", Modifier.padding(16.dp))
        LazyColumn(Modifier.fillMaxHeight(0.8f)) {
            items(list, key = { it.id }) { s ->
                val already = s.id in existing
                val checked = s.id in selected
                Row(
                    Modifier.fillMaxWidth().alpha(if (already) 0.45f else 1f)
                        .clickable(enabled = !already) { if (checked) selected.remove(s.id) else selected.add(s.id) }
                        .padding(horizontal = 16.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Artwork(s.uri, s.album, Modifier.size(44.dp), RoundedCornerShape(6.dp), px = 160)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(s.title, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(if (already) "Déjà dans la playlist" else s.artist, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                    }
                    Checkbox(checked = checked || already, onCheckedChange = null, enabled = !already)
                }
            }
        }
    }
}

// ---------- Lecture ----------

@Composable
fun QueueSheet(onDismiss: () -> Unit) {
    val app = LocalApp.current
    val ps by app.player.state.collectAsState()
    val lib by app.repo.library.collectAsState()
    var saving by remember { mutableStateOf(false) }
    val listState = rememberLazyListState(initialFirstVisibleItemIndex = (ps.currentIndex).coerceAtLeast(0))
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = Surface1) {
        Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("File d'attente", style = MaterialTheme.typography.titleLarge)
                val left = (ps.queue.size - ps.currentIndex - 1).coerceAtLeast(0)
                Text("${plural(left, "titre")} à suivre", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            TextButton(onClick = { saving = true }, enabled = ps.queue.isNotEmpty()) { Text("Enregistrer") }
            TextButton(onClick = { app.player.clearUpcoming(); app.toast("File vidée") }) { Text("Vider") }
        }
        Spacer(Modifier.height(8.dp))
        LazyColumn(Modifier.fillMaxHeight(0.85f), state = listState) {
            items(ps.queue.size, key = { "${it}-${ps.queue[it].mediaId}" }, contentType = { "queue-track" }) { i ->
                val e = ps.queue[i]
                val current = i == ps.currentIndex
                val accent = MaterialTheme.colorScheme.primary
                val shape = RoundedCornerShape(16.dp)
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 3.dp).clip(shape)
                        .background(if (current) accent.copy(alpha = 0.16f).compositeOver(Surface2) else Surface2)
                        .then(if (current) Modifier.border(1.dp, accent.copy(alpha = 0.24f), shape) else Modifier)
                        .clickable { app.player.skipTo(i) }
                        .padding(start = 8.dp, end = 4.dp, top = 5.dp, bottom = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.size(46.dp).alpha(if (i < ps.currentIndex) 0.64f else 1f)) {
                        Artwork(e.uri, e.title, Modifier.fillMaxSize(), RoundedCornerShape(10.dp), px = 160)
                        if (current) Box(Modifier.matchParentSize().clip(RoundedCornerShape(10.dp)).background(Color.Black.copy(alpha = 0.45f)), contentAlignment = Alignment.Center) {
                            PlaybackPulse(ps.isPlaying, Modifier.size(20.dp), Color.White)
                        }
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(e.title, style = MaterialTheme.typography.titleSmall, color = if (current) accent else MaterialTheme.colorScheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(e.artist, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    if (!current) {
                        IconButton(onClick = { app.player.move(i, i - 1) }, enabled = i > 0, modifier = Modifier.size(36.dp)) { Icon(Icons.Rounded.KeyboardArrowUp, "Monter") }
                        IconButton(onClick = { app.player.move(i, i + 1) }, enabled = i < ps.queue.lastIndex, modifier = Modifier.size(36.dp)) { Icon(Icons.Rounded.KeyboardArrowDown, "Descendre") }
                        IconButton(onClick = { app.player.removeAt(i) }, modifier = Modifier.size(36.dp)) { Icon(Icons.Rounded.Close, "Retirer") }
                    }
                }
            }
        }
    }
    if (saving) TextInputDialog("Enregistrer la file en playlist", "Ma file d'attente", "Enregistrer", { saving = false }) { name ->
        val ids = ps.queue.mapNotNull { it.mediaId.toLongOrNull()?.takeIf { id -> lib.byId.containsKey(id) } }
        app.repo.createPlaylist(name, ids) { app.toast("Playlist « $name » créée") }
        saving = false
    }
}

@Composable
fun SleepTimerDialog(onDismiss: () -> Unit) {
    val app = LocalApp.current
    val end by app.player.sleepEnd.collectAsState()
    val track by app.player.sleepEndOfTrack.collectAsState()
    val now by produceState(System.currentTimeMillis(), end) {
        while (end != null) { value = System.currentTimeMillis(); delay(1000) }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Surface1,
        icon = { Icon(Icons.Rounded.Bedtime, null) },
        title = { Text("Minuteur de veille") },
        text = {
            Column {
                val e = end
                if (e != null) Text("Arrêt dans ${formatDuration((e - now).coerceAtLeast(0))}", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.titleMedium)
                else if (track) Text("Arrêt à la fin du titre en cours", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.titleMedium)
                else Text("La musique s'arrêtera en douceur (fondu).", color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(16.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(5, 10, 15, 20, 30, 45, 60, 90, 120).forEach { m ->
                        Pill(if (m < 60) "$m min" else "${m / 60} h${if (m % 60 > 0) " ${m % 60}" else ""}", false, {
                            app.player.setSleep(m); app.toast("Arrêt de la musique dans $m min"); onDismiss()
                        })
                    }
                    Pill("Fin du titre", track, { app.player.sleepAfterTrack(); app.toast("Arrêt à la fin du titre"); onDismiss() })
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Fermer") } },
        dismissButton = {
            if (end != null || track) TextButton(onClick = { app.player.cancelSleep(); app.toast("Minuteur annulé"); onDismiss() }) { Text("Désactiver") }
        },
    )
}

@Composable
fun SpeedDialog(current: Float, onDismiss: () -> Unit) {
    val app = LocalApp.current
    var v by remember { mutableFloatStateOf(current) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Surface1,
        icon = { Icon(Icons.Rounded.Speed, null) },
        title = { Text("Vitesse de lecture") },
        text = {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(String.format(Locale.FRENCH, "%.2f×", v), style = MaterialTheme.typography.headlineMedium)
                Slider(value = v, onValueChange = { v = (it * 20).roundToInt() / 20f; app.player.setSpeed(v) }, valueRange = 0.5f..2f)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(0.75f, 1f, 1.25f, 1.5f, 2f).forEach { s ->
                        Pill(String.format(Locale.FRENCH, "%.2f×", s).replace(",00", ""), v == s, { v = s; app.player.setSpeed(s) })
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("OK") } },
    )
}

fun repeatLabel(mode: Int) = when (mode) {
    Player.REPEAT_MODE_ONE -> "Répéter le titre"
    Player.REPEAT_MODE_ALL -> "Répéter la file"
    else -> "Répétition désactivée"
}
