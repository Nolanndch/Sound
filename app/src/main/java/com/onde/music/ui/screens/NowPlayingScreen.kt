@file:OptIn(ExperimentalFoundationApi::class)

package com.onde.music.ui.screens

import android.net.Uri
import android.os.Build
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.*
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.Player
import com.onde.music.data.formatDuration
import com.onde.music.ui.LocalApp
import com.onde.music.ui.Screen
import com.onde.music.ui.components.*
import com.onde.music.ui.theme.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Locale
import kotlin.math.abs

private data class PlayerCover(val mediaId: String, val artUri: Uri?, val seed: String, val index: Int)

@Composable
fun NowPlayingScreen() {
    val app = LocalApp.current
    val ctx = LocalContext.current
    val ps by app.player.state.collectAsState()
    val pos by app.player.position.collectAsState()
    val lib by app.repo.library.collectAsState()
    val favs by app.repo.favorites.collectAsState()
    val source by app.player.source.collectAsState()
    val sleepEnd by app.player.sleepEnd.collectAsState()
    val sleepTrack by app.player.sleepEndOfTrack.collectAsState()
    val song = lib.byId[ps.songId]
    val dur = if (ps.duration > 0) ps.duration else song?.duration ?: 0L
    val accent = MaterialTheme.colorScheme.primary
    val base = rememberArtColor(ps.artUri, accent.copy(alpha = 0.46f).compositeOver(Bg))
    val glassTint = accent.copy(alpha = 0.32f).compositeOver(base)
    val glassArtwork = rememberGlassArtwork(ps.artUri)
    var showSleep by remember { mutableStateOf(false) }
    var showSpeed by remember { mutableStateOf(false) }
    var showLyrics by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    var preview by remember { mutableStateOf<Float?>(null) }
    val dragY = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(app.nowPlaying) { if (app.nowPlaying) dragY.snapTo(0f) }
    val now by produceState(System.currentTimeMillis(), sleepEnd) {
        while (sleepEnd != null) { value = System.currentTimeMillis(); delay(1000) }
    }
    val dismissOnDrag = Modifier.pointerInput(Unit) {
        detectVerticalDragGestures(
            onDragEnd = {
                scope.launch {
                    if (dragY.value > 82.dp.toPx()) app.nowPlaying = false
                    else dragY.animateTo(0f, spring(dampingRatio = 0.55f, stiffness = 330f))
                }
            },
            onDragCancel = { scope.launch { dragY.animateTo(0f) } },
        ) { change, distance ->
            change.consume()
                scope.launch { dragY.snapTo((dragY.value + distance * 0.82f).coerceAtLeast(0f)) }
        }
    }

    Box(
        Modifier.fillMaxSize()
            .then(dismissOnDrag)
            .graphicsLayer { translationY = dragY.value }
            .background(Bg)
            .pointerInput(Unit) { detectTapGestures { } }
    ) {
        Box(Modifier.matchParentSize().background(Brush.linearGradient(listOf(base, Bg, glassTint.copy(alpha = 0.45f))))) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && ps.artUri != null) {
                Box(
                    Modifier.matchParentSize().graphicsLayer { alpha = 0.50f }
                        .blur(64.dp, BlurredEdgeTreatment.Rectangle),
                ) {
                    CrossfadeArtwork(ps.artUri, ps.album.ifBlank { ps.title }, Modifier.fillMaxSize(), RectangleShape, 192)
                }
            }
            Box(Modifier.matchParentSize().background(Brush.verticalGradient(0f to Bg.copy(alpha = 0.40f), 0.45f to Bg.copy(alpha = 0.15f), 1f to Bg)))
        }
        Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).padding(horizontal = 14.dp)) {
            Row(Modifier.fillMaxWidth().heightIn(min = 60.dp), verticalAlignment = Alignment.CenterVertically) {
                GlassIconButton(onClick = { app.nowPlaying = false }, tint = glassTint, modifier = Modifier.size(44.dp)) {
                    Icon(Icons.Rounded.KeyboardArrowDown, "Réduire le lecteur", Modifier.size(27.dp))
                }
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("EN LECTURE", style = MaterialTheme.typography.labelSmall, letterSpacing = 2.sp, color = Color.White.copy(alpha = 0.7f))
                    Text(source.ifBlank { "Ta bibliothèque" }, Modifier.padding(horizontal = 10.dp), style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Box {
                    GlassIconButton(onClick = { menu = true }, tint = glassTint, modifier = Modifier.size(44.dp)) {
                        Icon(Icons.Rounded.MoreVert, "Options de lecture")
                    }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        if (song != null) {
                            DropdownMenuItem(text = { Text("Ajouter à une playlist") }, leadingIcon = { Icon(Icons.AutoMirrored.Rounded.PlaylistAdd, null) },
                                onClick = { menu = false; app.pickerSongs = listOf(song) })
                            DropdownMenuItem(text = { Text("Voir l'album") }, leadingIcon = { Icon(Icons.Rounded.Album, null) },
                                onClick = { menu = false; app.open(Screen.AlbumS(song.albumId)) })
                            DropdownMenuItem(text = { Text("Voir l'artiste") }, leadingIcon = { Icon(Icons.Rounded.Person, null) },
                                onClick = { menu = false; app.open(Screen.ArtistS(song.artist)) })
                            DropdownMenuItem(text = { Text("Partager") }, leadingIcon = { Icon(Icons.Rounded.Share, null) },
                                onClick = { menu = false; shareSong(ctx, song) })
                            DropdownMenuItem(text = { Text("Infos sur le titre") }, leadingIcon = { Icon(Icons.Rounded.Info, null) },
                                onClick = { menu = false; app.infoSong = song })
                        }
                        DropdownMenuItem(text = { Text("Minuteur de veille") }, leadingIcon = { Icon(Icons.Rounded.Bedtime, null) },
                            onClick = { menu = false; showSleep = true })
                        DropdownMenuItem(text = { Text("Vitesse · ${String.format(Locale.FRENCH, "%.2f×", ps.speed).replace(",00", "")}") }, leadingIcon = { Icon(Icons.Rounded.Speed, null) },
                            onClick = { menu = false; showSpeed = true })
                        DropdownMenuItem(text = { Text("Égaliseur") }, leadingIcon = { Icon(Icons.Rounded.GraphicEq, null) },
                            onClick = { menu = false; app.open(Screen.Equalizer) })
                    }
                }
            }

            BoxWithConstraints(Modifier.weight(1f).fillMaxWidth().padding(bottom = 8.dp)) {
                val panelWidth = maxWidth
                val panelHeight = maxHeight
                val wide = panelWidth > panelHeight && panelWidth >= 520.dp
                val artBlock: @Composable (Dp) -> Unit = { artSize ->
                    // Pochette (glisser à gauche/droite pour changer de titre)
                    val offset = remember { Animatable(0f) }
                    val scale by animateFloatAsState(if (ps.isPlaying) 1f else 0.96f, spring(dampingRatio = 0.7f, stiffness = 300f), label = "scale")
                    val shape = RoundedCornerShape(28.dp)
                    Box(
                        Modifier.size(artSize)
                            .pointerInput(Unit) {
                                detectHorizontalDragGestures(
                                    onDragEnd = {
                                        scope.launch {
                                            val v = offset.value
                                            if (v < -60.dp.toPx()) app.player.next() else if (v > 60.dp.toPx()) app.player.previousTrack()
                                            offset.animateTo(0f, spring(dampingRatio = 0.48f, stiffness = 320f))
                                        }
                                    },
                                    onDragCancel = { scope.launch { offset.animateTo(0f) } },
                                ) { ch, d -> ch.consume(); scope.launch { offset.snapTo(offset.value + d) } }
                            }
                            .graphicsLayer {
                                translationX = offset.value
                                scaleX = scale; scaleY = scale
                                alpha = 1f - (abs(offset.value) / 1400f).coerceAtMost(0.5f)
                            }
                            .shadow(22.dp, shape)
                            .liquidGlass(shape, glassTint, raised = true)
                            .padding(2.dp)
                    ) {
                        AnimatedContent(
                            targetState = PlayerCover(ps.mediaId, ps.artUri, ps.album.ifBlank { ps.title }, ps.currentIndex),
                            modifier = Modifier.fillMaxSize().clip(RoundedCornerShape(26.dp)),
                            transitionSpec = {
                                val direction = if (targetState.index >= initialState.index) 1 else -1
                                (slideInHorizontally(spring(dampingRatio = 0.64f, stiffness = 235f)) { it / 2 * direction } +
                                    scaleIn(initialScale = 0.92f, animationSpec = spring(dampingRatio = 0.62f)) + fadeIn(tween(160))) togetherWith
                                    (slideOutHorizontally(tween(210)) { -it / 3 * direction } + fadeOut(tween(180)))
                            },
                            label = "Pochette du titre",
                        ) { cover ->
                            Artwork(cover.artUri, cover.seed, Modifier.fillMaxSize(), RectangleShape, 900)
                        }
                    }
                }
                val controls: @Composable (Modifier) -> Unit = { modifier ->
                  Column(modifier.liquidGlass(RoundedCornerShape(30.dp), glassTint, artwork = glassArtwork).padding(horizontal = 12.dp, vertical = 10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(ps.title, style = MaterialTheme.typography.headlineSmall, maxLines = 1, modifier = Modifier.basicMarquee())
                            Text(
                                ps.artist, style = MaterialTheme.typography.bodyLarge, color = Color.White.copy(alpha = 0.72f), maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.clip(RoundedCornerShape(4.dp)).clickable(enabled = song != null) { song?.let { app.open(Screen.ArtistS(it.artist)) } },
                            )
                        }
                        if (song != null) {
                            val liked = favs.containsKey(song.id)
                            val heart by animateFloatAsState(if (liked) 1.15f else 1f, spring(dampingRatio = 0.4f), label = "heart")
                            GlassIconButton(
                                onClick = { app.repo.toggleFavorite(song.id) },
                                tint = glassTint, modifier = Modifier.size(44.dp),
                            ) {
                                Icon(
                                    if (liked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                                    if (liked) "Retirer des favoris" else "Ajouter aux favoris",
                                    tint = if (liked) MaterialTheme.colorScheme.primary else Color.White,
                                    modifier = Modifier.size(30.dp).graphicsLayer { scaleX = heart; scaleY = heart },
                                )
                            }
                        }
                    }

                    Spacer(Modifier.height(5.dp))
                    SeekBar(
                        progress = if (dur > 0) pos.toFloat() / dur else 0f,
                        onSeek = { f -> app.player.seekTo((f * dur).toLong()) },
                        onPreview = { preview = it },
                    )
                    Row(Modifier.fillMaxWidth()) {
                        val shownPos = preview?.let { (it * dur).toLong() } ?: pos
                        Text(formatDuration(shownPos), style = MaterialTheme.typography.labelMedium, color = Color.White.copy(alpha = 0.7f))
                        Spacer(Modifier.weight(1f))
                        Text("-" + formatDuration((dur - shownPos).coerceAtLeast(0)), style = MaterialTheme.typography.labelMedium, color = Color.White.copy(alpha = 0.7f))
                    }

                    Spacer(Modifier.height(6.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        ToggleIcon(Icons.Rounded.Shuffle, "Aléatoire", ps.shuffle, glassTint) { app.player.toggleShuffle() }
                        GlassIconButton(onClick = { app.player.prev() }, tint = glassTint, modifier = Modifier.size(46.dp)) {
                            Icon(Icons.Rounded.SkipPrevious, "Précédent", Modifier.size(28.dp))
                        }
                        GlassIconButton(
                            onClick = { app.player.togglePlay() }, tint = accent,
                            modifier = Modifier.size(64.dp), raised = true,
                        ) {
                            Icon(if (ps.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                if (ps.isPlaying) "Pause" else "Lecture", tint = Color.White, modifier = Modifier.size(34.dp))
                        }
                        GlassIconButton(onClick = { app.player.next() }, tint = glassTint, modifier = Modifier.size(46.dp)) {
                            Icon(Icons.Rounded.SkipNext, "Suivant", Modifier.size(28.dp))
                        }
                        ToggleIcon(
                            if (ps.repeatMode == Player.REPEAT_MODE_ONE) Icons.Rounded.RepeatOne else Icons.Rounded.Repeat,
                            repeatLabel(ps.repeatMode), ps.repeatMode != Player.REPEAT_MODE_OFF, glassTint,
                        ) {
                            app.player.cycleRepeat()
                            val next = when (ps.repeatMode) { Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL; Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE; else -> Player.REPEAT_MODE_OFF }
                            app.toast(repeatLabel(next))
                        }
                    }

                    Spacer(Modifier.height(9.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        PlayerAction(
                            label = if (showLyrics) "Pochette" else "Paroles", icon = Icons.Rounded.Lyrics,
                            tint = if (showLyrics) accent else glassTint, modifier = Modifier.weight(1f),
                            onClick = { showLyrics = !showLyrics },
                        )
                        PlayerAction(
                            label = "File d’attente", icon = Icons.AutoMirrored.Rounded.QueueMusic,
                            tint = glassTint, modifier = Modifier.weight(1f), onClick = { app.queueOpen = true },
                        )
                    }
                    if (sleepEnd != null || sleepTrack) {
                        TextButton(onClick = { showSleep = true }, modifier = Modifier.align(Alignment.CenterHorizontally)) {
                            Icon(Icons.Rounded.Bedtime, "Minuteur", Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(sleepEnd?.let { formatDuration((it - now).coerceAtLeast(0)) } ?: "Fin du titre")
                        }
                    }
                  }
                }
                if (wide) {
                    Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(18.dp, Alignment.CenterHorizontally)) {
                        if (showLyrics) LyricsPane(song, Modifier.weight(1f).fillMaxHeight())
                        else artBlock(minOf(panelHeight, panelWidth * 0.42f, 450.dp))
                        Column(Modifier.weight(1f, fill = false).widthIn(max = 520.dp).verticalScroll(rememberScrollState())) { controls(Modifier.fillMaxWidth()) }
                    }
                } else {
                    Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        BoxWithConstraints(Modifier.weight(1f).widthIn(max = 480.dp).fillMaxWidth(), contentAlignment = Alignment.Center) {
                            val artSize = minOf(maxWidth - 8.dp, maxHeight - 4.dp).coerceAtLeast(0.dp)
                            AnimatedContent(
                                targetState = showLyrics, modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center,
                                transitionSpec = {
                                    val direction = if (targetState) 1 else -1
                                    (slideInHorizontally(spring(dampingRatio = 0.7f, stiffness = 270f)) { it / 4 * direction } + fadeIn(tween(190))) togetherWith
                                        (slideOutHorizontally(tween(200)) { -it / 4 * direction } + fadeOut(tween(160)))
                                },
                                label = "Pochette et paroles",
                            ) { lyrics ->
                                if (lyrics) LyricsPane(song, Modifier.fillMaxSize())
                                else Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { artBlock(artSize) }
                            }
                        }
                        val scroll = if (panelHeight < 410.dp) Modifier.heightIn(max = panelHeight * 0.72f).verticalScroll(rememberScrollState()) else Modifier
                        Column(Modifier.widthIn(max = 480.dp).fillMaxWidth().then(scroll)) { controls(Modifier.fillMaxWidth()) }
                    }
                }
            }
        }
    }
    if (showSleep) SleepTimerDialog { showSleep = false }
    if (showSpeed) SpeedDialog(ps.speed) { showSpeed = false }
}

@Composable
private fun ToggleIcon(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, active: Boolean, tint: Color, onClick: () -> Unit) {
    val accent = MaterialTheme.colorScheme.primary
    GlassIconButton(onClick = onClick, tint = if (active) accent else tint, modifier = Modifier.size(44.dp)) {
        Icon(icon, label, tint = if (active) accent else Color.White.copy(alpha = 0.9f), modifier = Modifier.size(21.dp))
    }
}

@Composable
private fun PlayerAction(label: String, icon: ImageVector, tint: Color, modifier: Modifier, onClick: () -> Unit) {
    val press = rememberGlassPress()
    TextButton(
        onClick = onClick,
        modifier = modifier.heightIn(min = 44.dp).glassBounce(press, compression = 0.09f, shape = CircleShape).liquidGlass(CircleShape, tint),
        interactionSource = press.interactions,
        colors = ButtonDefaults.textButtonColors(contentColor = Color.White),
        contentPadding = PaddingValues(horizontal = 5.dp),
    ) {
        Icon(icon, null, Modifier.size(18.dp))
        Spacer(Modifier.width(5.dp))
        Text(label, style = MaterialTheme.typography.labelMedium)
    }
}
