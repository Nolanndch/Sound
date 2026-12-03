package com.onde.music.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.onde.music.data.*
import com.onde.music.ui.LocalApp
import com.onde.music.ui.Screen
import com.onde.music.ui.components.*
import com.onde.music.ui.theme.*
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

@Composable
fun StatsScreen(pad: PaddingValues) {
    val app = LocalApp.current
    var kind by rememberSaveable { mutableStateOf(PeriodKind.WEEK) }
    var offset by rememberSaveable { mutableIntStateOf(0) }
    val ver by app.repo.statsVersion.collectAsState()
    val lib by app.repo.library.collectAsState()
    val stats by produceState<PeriodStats?>(null, kind, offset, ver) { value = app.repo.periodStats(kind, offset) }
    val streaks by produceState(Streaks(0, 0, 0), ver) { value = app.repo.streaks() }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = pad.calculateBottomPadding() + 24.dp)) {
        item {
            TopBar("Statistiques", big = true) {
                IconButton(onClick = { app.open(Screen.History) }) { Icon(Icons.Rounded.History, "Historique") }
            }
        }
        item {
            LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(PeriodKind.entries) { k -> Pill(k.label, k == kind, { kind = k; offset = 0 }) }
            }
        }
        val st = stats ?: run {
            item { Box(Modifier.fillMaxWidth().padding(40.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() } }
            return@LazyColumn
        }
        item {
            Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                if (kind != PeriodKind.ALL) IconButton(onClick = { offset-- }) { Icon(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, "Précédent") }
                Text(st.title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f).padding(horizontal = 8.dp))
                if (kind != PeriodKind.ALL) IconButton(onClick = { offset++ }, enabled = offset < 0) { Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, "Suivant") }
            }
        }
        item {
            Panel {
                Text("TEMPS D'ÉCOUTE", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(formatListen(st.totalMs), style = MaterialTheme.typography.displaySmall)
                val prev = st.prevMs
                if (prev != null && prev > 0) {
                    val pct = ((st.totalMs - prev) * 100 / prev).toInt()
                    Text("${if (pct >= 0) "▲" else "▼"} ${kotlin.math.abs(pct)} % vs période précédente",
                        color = if (pct >= 0) Positive else Negative, style = MaterialTheme.typography.labelLarge)
                }
                Spacer(Modifier.height(14.dp))
                Row(Modifier.fillMaxWidth()) {
                    Mini("Écoutes", st.plays.toString(), Modifier.weight(1f))
                    Mini("Titres", st.songs.toString(), Modifier.weight(1f))
                    Mini("Artistes", st.artists.toString(), Modifier.weight(1f))
                    Mini("Jours", st.activeDays.toString(), Modifier.weight(1f))
                }
                Spacer(Modifier.height(10.dp))
                Text("En moyenne ${formatListen(st.avgPerDayMs)} par jour", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        item {
            Spacer(Modifier.height(12.dp))
            Panel {
                Text("Répartition", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(8.dp))
                BarChart(st.buckets, st.labels, { i -> st.labelStep == 1 || i == 0 || (i + 1) % st.labelStep == 0 }, st.highlight)
            }
        }
        item {
            Spacer(Modifier.height(12.dp))
            Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                StreakCard(Icons.Rounded.LocalFireDepartment, "Série en cours", plural(streaks.current, "jour"), Modifier.weight(1f))
                StreakCard(Icons.Rounded.EmojiEvents, "Record", plural(streaks.best, "jour"), Modifier.weight(1f))
            }
        }
        item {
            Spacer(Modifier.height(12.dp))
            Panel {
                Text("Moments d'écoute", style = MaterialTheme.typography.titleMedium)
                val parts = listOf("la nuit" to (0..5), "le matin" to (6..11), "l'après-midi" to (12..17), "le soir" to (18..23))
                val best = parts.maxByOrNull { (_, r) -> r.sumOf { st.hours[it] } }
                if (st.totalMs > 0 && best != null) Text("Tu écoutes surtout ${best.first}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(8.dp))
                BarChart(st.hours, (0..23).map { "${it}h" }, { it % 6 == 0 }, -1, height = 100.dp)
            }
        }
        if (st.topSongs.isNotEmpty()) {
            item { SectionTitle("Top titres") }
            items(st.topSongs.size, key = { "ts$it" }) { i ->
                val t = st.topSongs[i]
                val song = lib.byId[t.songId]
                TopRow(i + 1, song?.uri, t.title, t.artist, "${plural(t.plays, "écoute")} · ${formatListen(t.ms)}") {
                    val list = st.topSongs.mapNotNull { lib.byId[it.songId] }
                    song?.let { s -> app.player.play(list, list.indexOf(s).coerceAtLeast(0), null, "Top titres") }
                }
            }
        }
        if (st.topArtists.isNotEmpty()) {
            item { SectionTitle("Top artistes") }
            items(st.topArtists.size, key = { "ta$it" }) { i ->
                val t = st.topArtists[i]
                TopRow(i + 1, lib.artistByName[t.artist]?.art, t.artist, formatListen(t.ms), null, circle = true) {
                    if (lib.artistByName.containsKey(t.artist)) app.open(Screen.ArtistS(t.artist))
                }
            }
        }
        if (st.topAlbums.isNotEmpty()) {
            item { SectionTitle("Top albums") }
            items(st.topAlbums.size, key = { "tal$it" }) { i ->
                val t = st.topAlbums[i]
                val album = lib.byId[t.songId]?.let { lib.albumById[it.albumId] }
                TopRow(i + 1, album?.art, t.album, t.artist, formatListen(t.ms)) { album?.let { app.open(Screen.AlbumS(it.id)) } }
            }
        }
        if (st.totalMs == 0L) item { EmptyState(Icons.Rounded.BarChart, "Aucune écoute sur cette période", "Lance un titre : ton temps d'écoute sera compté ici.") }
    }
}

@Composable
private fun Mini(label: String, value: String, modifier: Modifier) {
    Column(modifier) {
        Text(value, style = MaterialTheme.typography.titleLarge)
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun StreakCard(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, value: String, modifier: Modifier) {
    Column(modifier.clip(RoundedCornerShape(20.dp)).background(Surface1).padding(16.dp)) {
        Icon(icon, null, tint = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.height(6.dp))
        Text(value, style = MaterialTheme.typography.titleLarge)
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun TopRow(rank: Int, uri: android.net.Uri?, title: String, sub: String, trailing: String?, circle: Boolean = false, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("$rank", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary, modifier = Modifier.width(30.dp))
        Artwork(uri, title, Modifier.size(48.dp), if (circle) androidx.compose.foundation.shape.CircleShape else RoundedCornerShape(8.dp), px = 160)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(sub, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
        }
        if (trailing != null) Text(trailing, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}


@Composable
fun HistoryScreen(pad: PaddingValues) {
    val app = LocalApp.current
    val ver by app.repo.statsVersion.collectAsState()
    val lib by app.repo.library.collectAsState()
    val records by produceState(emptyList<PlayRecord>(), ver) { value = app.repo.history(1000) }
    var confirm by remember { mutableStateOf(false) }
    val zone = ZoneId.systemDefault()
    val grouped = remember(records) { records.groupBy { Instant.ofEpochMilli(it.startedAt).atZone(zone).toLocalDate() } }
    val dayFmt = remember { DateTimeFormatter.ofPattern("EEEE d MMMM", Locale.FRENCH) }
    val timeFmt = remember { DateTimeFormatter.ofPattern("HH:mm") }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = pad.calculateBottomPadding() + 24.dp)) {
        item { TopBar("Historique", onBack = { app.back() }) { IconButton(onClick = { confirm = true }, enabled = records.isNotEmpty()) { Icon(Icons.Rounded.DeleteSweep, "Effacer") } } }
        if (records.isEmpty()) item { EmptyState(Icons.Rounded.History, "Aucune écoute pour l'instant", "Chaque écoute sera enregistrée ici.") }
        grouped.forEach { (day, list) ->
            item(key = "h$day") {
                val today = LocalDate.now()
                val label = when (day) { today -> "Aujourd'hui"; today.minusDays(1) -> "Hier"; else -> dayFmt.format(day).capitalizeFirst() }
                Text("$label · ${formatListen(list.sumOf { it.listenedMs })}", style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.padding(start = 16.dp, top = 18.dp, bottom = 6.dp))
            }
            items(list, key = { it.id }) { r ->
                val song = lib.byId[r.songId]
                Row(Modifier.fillMaxWidth().clickable(enabled = song != null) { song?.let { app.player.play(listOf(it), 0, false, "Historique") } }
                    .padding(horizontal = 16.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(timeFmt.format(Instant.ofEpochMilli(r.startedAt).atZone(zone)), style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.width(48.dp))
                    Artwork(song?.uri, r.album, Modifier.size(44.dp), RoundedCornerShape(6.dp), px = 160)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(r.title, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(r.artist, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                    }
                    Text(formatDuration(r.listenedMs), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
    if (confirm) ConfirmDialog("Effacer l'historique ?", "Toutes tes statistiques d'écoute seront supprimées définitivement.", "Effacer", { confirm = false }) {
        app.repo.clearHistory(); app.toast("Historique effacé")
    }
}
