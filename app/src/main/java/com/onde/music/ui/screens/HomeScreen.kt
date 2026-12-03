package com.onde.music.ui.screens

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.onde.music.data.*
import com.onde.music.ui.LocalApp
import com.onde.music.ui.NavTab
import com.onde.music.ui.Screen
import com.onde.music.ui.components.*
import com.onde.music.ui.theme.*
import java.time.LocalDate
import java.time.LocalTime
import kotlin.random.Random

private fun greeting(): String {
    val h = LocalTime.now().hour
    return when {
        h < 5 -> "Bonne nuit"
        h < 12 -> "Bonjour"
        h < 18 -> "Bon après-midi"
        else -> "Bonsoir"
    }
}

@Composable
fun HomeScreen(pad: PaddingValues) {
    val app = LocalApp.current
    val lib by app.repo.library.collectAsState()
    val ver by app.repo.statsVersion.collectAsState()
    val playlists by app.repo.playlists.collectAsState()
    val favs by app.repo.favorites.collectAsState()
    val goal by app.settings.weeklyGoal.collectAsState()
    val scanning by app.repo.scanning.collectAsState()
    val scanned by app.repo.scanned.collectAsState()
    val ps by app.player.state.collectAsState()
    val home by produceState(HomeData(), lib, ver) { value = app.repo.homeData(lib) }
    val recentAlbums = remember(lib) { lib.albums.sortedByDescending { it.latestAdded }.take(12) }
    val rediscover = remember(lib) { lib.albums.shuffled(Random(LocalDate.now().toEpochDay())).take(12) }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = pad.calculateBottomPadding() + 24.dp)) {
        item {
            Row(
                Modifier.fillMaxWidth().statusBarsPadding().padding(start = 20.dp, end = 4.dp, top = 14.dp, bottom = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(greeting(), style = MaterialTheme.typography.headlineMedium)
                    Text(
                        if (scanning && lib.songs.isEmpty()) "Recherche de ta musique…" else "${plural(lib.songs.size, "titre")} · ${plural(lib.albums.size, "album")}",
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (scanning) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                IconButton(onClick = { app.open(Screen.History) }) { Icon(Icons.Rounded.History, "Historique") }
                IconButton(onClick = { app.open(Screen.Settings) }) { Icon(Icons.Rounded.Settings, "Réglages") }
            }
        }

        if (scanned && lib.songs.isEmpty()) {
            item {
                EmptyState(
                    Icons.Rounded.LibraryMusic, "Aucune musique trouvée",
                    "Sound lit les fichiers audio de ton téléphone (dossiers Music, Download…). " +
                        "Vérifie qu'ils sont bien copiés, ou baisse la durée minimale dans les réglages.",
                    action = "Rescanner", onAction = { app.repo.refresh() },
                )
            }
            return@LazyColumn
        }

        val lastPlayed = home.recent.firstOrNull()
        if (ps.hasItem || lastPlayed != null) {
            item {
                val playing = ps.hasItem && ps.isPlaying
                ResumeCard(
                    title = if (ps.hasItem) ps.title else lastPlayed?.title.orEmpty(),
                    artist = if (ps.hasItem) ps.artist else lastPlayed?.artist.orEmpty(),
                    art = if (ps.hasItem) ps.artUri else lastPlayed?.uri,
                    playing = playing,
                ) {
                    when {
                        playing -> app.nowPlaying = true
                        ps.hasItem -> app.player.togglePlay()
                        else -> app.player.play(home.recent, 0, false, "Écoutés récemment")
                    }
                }
            }
        }

        item {
            Column(Modifier.padding(horizontal = 16.dp).padding(top = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    QuickTile("Titres likés", "${favs.size}", SmartKind.FAVORITES, Modifier.weight(1f)) { app.open(Screen.SmartS(SmartKind.FAVORITES)) }
                    QuickTile("Mix du jour", "Renouvelé chaque jour", SmartKind.DAILY_MIX, Modifier.weight(1f)) { app.open(Screen.SmartS(SmartKind.DAILY_MIX)) }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    QuickTile("Les plus écoutés", "Top 100", SmartKind.MOST_PLAYED, Modifier.weight(1f)) { app.open(Screen.SmartS(SmartKind.MOST_PLAYED)) }
                    QuickTile("Tout en aléatoire", "${lib.songs.size}", null, Modifier.weight(1f)) {
                        app.player.play(lib.songs, -1, true, "Toute ta musique")
                    }
                }
            }
        }

        if (home.recent.isNotEmpty()) {
            item { SectionTitle("Écoutés récemment", action = "Tout voir") { app.open(Screen.SmartS(SmartKind.RECENT_PLAYED)) } }
            item {
                LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    itemsIndexed(home.recent, key = { _, s -> s.id }) { i, s ->
                        SongCard(s, onClick = { app.player.play(home.recent, i, null, "Écoutés récemment") }, onLong = { app.openSongMenu(s) })
                    }
                }
            }
        }

        if (playlists.isNotEmpty()) {
            item(key = "playlists-title") { SectionTitle("Tes playlists", action = "Tout voir") { app.selectTab(NavTab.PLAYLISTS) } }
            item(key = "playlists-row") {
                LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    items(playlists, key = { it.id }, contentType = { "playlist-card" }) { p ->
                        val songs = remember(p, lib) { p.songIds.take(16).mapNotNull { lib.byId[it] } }
                        Column(Modifier.width(152.dp).clip(RoundedCornerShape(19.dp)).background(Surface2)
                            .clickable { app.open(Screen.PlaylistDetail(p.id)) }) {
                            Collage(songs, p.name, Modifier.fillMaxWidth().aspectRatio(1.13f), RoundedCornerShape(0.dp))
                            Column(Modifier.padding(horizontal = 10.dp, vertical = 9.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Text(p.name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(plural(p.songIds.size, "titre"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            }
        }

        item { SectionTitle("Faits pour toi") }
        item {
            LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                items(listOf(SmartKind.DAILY_MIX, SmartKind.NEVER_PLAYED, SmartKind.MOST_PLAYED, SmartKind.RECENT_ADDED), key = { it.name }) { k ->
                    MixCard(k) { app.open(Screen.SmartS(k)) }
                }
            }
        }

        if (home.top.isNotEmpty()) {
            item { SectionTitle("En boucle ces 30 derniers jours") }
            val top = home.top.take(5)
            items(top.size, key = { "top$it" }) { i ->
                val s = top[i]
                SongRow(s, s.id == ps.songId, ps.isPlaying, onClick = { app.player.play(home.top, i, null, "En boucle") }, onMore = { app.openSongMenu(s) })
            }
        }

        if (recentAlbums.isNotEmpty()) {
            item { SectionTitle("Ajouts récents", action = "Tout voir") { app.open(Screen.SmartS(SmartKind.RECENT_ADDED)) } }
            item {
                LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    items(recentAlbums, key = { it.id }) { a -> AlbumCard(a, Modifier.width(150.dp)) { app.open(Screen.AlbumS(a.id)) } }
                }
            }
        }

        item { ListeningCard(home, goal) { app.selectTab(NavTab.STATS) } }

        if (rediscover.size >= 4) {
            item { SectionTitle("À redécouvrir") }
            item {
                LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    items(rediscover, key = { it.id }) { a -> AlbumCard(a, Modifier.width(150.dp)) { app.open(Screen.AlbumS(a.id)) } }
                }
            }
        }
    }
}

@Composable
private fun ResumeCard(title: String, artist: String, art: android.net.Uri?, playing: Boolean, onClick: () -> Unit) {
    val accent = MaterialTheme.colorScheme.primary
    val tint = rememberArtColor(art, accent.copy(alpha = 0.42f).compositeOver(Bg))
    val artwork = rememberGlassArtwork(art)
    val press = rememberGlassPress()
    val shape = RoundedCornerShape(26.dp)
    Row(
        Modifier.padding(horizontal = 16.dp).fillMaxWidth().glassBounce(press, compression = 0.055f, shape = shape)
            .liquidGlass(shape, tint, raised = true, artwork = artwork)
            .clickable(interactionSource = press.interactions, indication = null, onClick = onClick).padding(10.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CrossfadeArtwork(art, title, Modifier.size(64.dp), RoundedCornerShape(19.dp), 192)
        Column(Modifier.weight(1f)) {
            Text(if (playing) "En lecture" else "Reprendre l’écoute", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (artist.isNotBlank()) Text(artist, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Box(Modifier.size(44.dp).liquidGlass(CircleShape, accent, raised = true), contentAlignment = Alignment.Center) {
            Icon(if (playing) Icons.Rounded.OpenInFull else Icons.Rounded.PlayArrow, null, Modifier.size(24.dp))
        }
    }
}

@Composable
private fun ListeningCard(home: HomeData, goalH: Int, onClick: () -> Unit) {
    val accent = MaterialTheme.colorScheme.primary
    val progress = (home.weekMs / (goalH * 3_600_000f)).coerceIn(0f, 1f)
    val anim by animateFloatAsState(progress, tween(900), label = "goal")
    Row(
        Modifier.padding(horizontal = 16.dp, vertical = 16.dp).fillMaxWidth().liquidGlass(RoundedCornerShape(24.dp), accent)
            .clickable(onClick = onClick).padding(20.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text("CETTE SEMAINE", style = MaterialTheme.typography.labelMedium, letterSpacing = 1.5.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(formatListen(home.weekMs), style = MaterialTheme.typography.headlineLarge)
            Spacer(Modifier.height(4.dp))
            Text(
                "Aujourd'hui ${formatListen(home.todayMs)} · En ${LocalDate.now().year} : ${formatHours(home.yearMs)}",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Box(Modifier.size(78.dp), contentAlignment = Alignment.Center) {
            Canvas(Modifier.fillMaxSize()) {
                val st = 8.dp.toPx()
                val tl = Offset(st / 2, st / 2)
                val sz = Size(size.width - st, size.height - st)
                drawArc(Color.White.copy(alpha = 0.12f), -90f, 360f, false, tl, sz, style = Stroke(st, cap = StrokeCap.Round))
                drawArc(accent, -90f, 360f * anim, false, tl, sz, style = Stroke(st, cap = StrokeCap.Round))
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text("${(progress * 100).toInt()}%", style = MaterialTheme.typography.titleMedium)
                Text("de ${goalH} h", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun QuickTile(title: String, sub: String, kind: SmartKind?, modifier: Modifier, onClick: () -> Unit) {
    Row(
        modifier.height(58.dp).clip(RoundedCornerShape(12.dp)).background(Surface2).clickable(onClick = onClick),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (kind != null) SmartIcon(kind, 58.dp, 0.dp)
        else Box(
            Modifier.size(58.dp).background(Brush.linearGradient(listOf(MaterialTheme.colorScheme.primary, MaterialTheme.colorScheme.primary.copy(alpha = 0.5f)))),
            contentAlignment = Alignment.Center,
        ) { Icon(Icons.Rounded.Shuffle, null, tint = Color.White) }
        Column(Modifier.padding(horizontal = 10.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(sub, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun MixCard(kind: SmartKind, onClick: () -> Unit) {
    Column(Modifier.width(150.dp).clip(RoundedCornerShape(14.dp)).clickable(onClick = onClick)) {
        Box(Modifier.size(150.dp).clip(RoundedCornerShape(14.dp)).background(Brush.linearGradient(kind.colors())).padding(14.dp)) {
            Icon(kind.icon(), null, tint = Color.White.copy(alpha = 0.9f), modifier = Modifier.size(30.dp))
            Text(kind.title, style = MaterialTheme.typography.titleLarge, color = Color.White, modifier = Modifier.align(Alignment.BottomStart))
        }
        Spacer(Modifier.height(8.dp))
        Text(kind.subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

@Suppress("unused")
private val unusedIcon: ImageVector? = null
