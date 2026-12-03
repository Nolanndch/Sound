@file:OptIn(ExperimentalMaterial3Api::class)

package com.onde.music.ui

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings as AndroidSettings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.PredictiveBackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.*
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.semantics.Role
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.onde.music.R
import com.onde.music.ui.components.*
import com.onde.music.ui.screens.*
import com.onde.music.ui.theme.*
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

fun hasAudioPermission(ctx: Context): Boolean = ContextCompat.checkSelfPermission(
    ctx, if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_AUDIO else Manifest.permission.READ_EXTERNAL_STORAGE
) == PackageManager.PERMISSION_GRANTED

@Composable
fun AppRoot(app: AppController) {
    val ctx = LocalContext.current
    var granted by remember { mutableStateOf(hasAudioPermission(ctx)) }
    var asked by rememberSaveable { mutableStateOf(false) }
    val perms = if (Build.VERSION.SDK_INT >= 33)
        arrayOf(Manifest.permission.READ_MEDIA_AUDIO, Manifest.permission.POST_NOTIFICATIONS)
    else arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        granted = hasAudioPermission(ctx)
        asked = true
    }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { granted = hasAudioPermission(ctx) }
    LaunchedEffect(granted) { if (granted) app.repo.start() }

    CompositionLocalProvider(LocalApp provides app, LocalContentColor provides MaterialTheme.colorScheme.onBackground) {
        if (!granted) Onboarding(
            denied = asked,
            onGrant = { launcher.launch(perms) },
            onSettings = {
                ctx.startActivity(Intent(AndroidSettings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", ctx.packageName, null)))
            },
        ) else MainScaffold(app)
    }
}

@Composable
private fun Onboarding(denied: Boolean, onGrant: () -> Unit, onSettings: () -> Unit) {
    val accent = MaterialTheme.colorScheme.primary
    Box(
        Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(accent.copy(alpha = 0.35f), Bg, Bg)))
            .systemBarsPadding().padding(28.dp)
    ) {
        Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
            Box(
                Modifier.size(112.dp).clip(RoundedCornerShape(32.dp))
                    .background(Brush.linearGradient(listOf(Color(0xFF8B5CF6), Color(0xFFEC4899)))),
                contentAlignment = Alignment.Center,
            ) { PlaybackPulse(true, Modifier.size(52.dp), Color.White, announce = false) }
            Spacer(Modifier.height(28.dp))
            Text(stringResource(R.string.app_name), style = MaterialTheme.typography.displayMedium)
            Spacer(Modifier.height(8.dp))
            Text(
                "Ta musique. Sur ton téléphone.\nSans pub, sans abonnement, sans compte.",
                style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(36.dp))
            Feature(Icons.Rounded.LibraryMusic, "Tous tes MP3 classés par titre, album, artiste, dossier et genre")
            Feature(Icons.Rounded.QueueMusic, "Playlists, titres likés et mix automatiques")
            Feature(Icons.Rounded.BarChart, "Tes heures d'écoute par jour, semaine et année")
            Feature(Icons.Rounded.GraphicEq, "Égaliseur, minuteur de veille, vitesse de lecture")
        }
        Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth()) {
            Button(onClick = onGrant, modifier = Modifier.fillMaxWidth().height(56.dp), shape = CircleShape) {
                Text("Autoriser l'accès à ma musique", style = MaterialTheme.typography.titleMedium)
            }
            if (denied) TextButton(onClick = onSettings, modifier = Modifier.fillMaxWidth()) {
                Text("Ouvrir les réglages de l'application")
            }
        }
    }
}

@Composable
private fun Feature(icon: androidx.compose.ui.graphics.vector.ImageVector, text: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(40.dp).clip(CircleShape).background(Surface2), contentAlignment = Alignment.Center) {
            Icon(icon, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
        }
        Spacer(Modifier.width(14.dp))
        Text(text, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun MainScaffold(app: AppController) {
    val ps by app.player.state.collectAsState()
    val lib by app.repo.library.collectAsState()
    val holder = rememberSaveableStateHolder()
    val backdrop = rememberDockBackdrop()?.takeIf { ps.hasItem }
    val playerVisible = app.nowPlaying && ps.hasItem
    var backProgress by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(lib) { app.player.tryRestore() }
    LaunchedEffect(playerVisible) { if (playerVisible) backProgress = 0f }
    BackHandler(enabled = app.queueOpen || (app.nowPlaying && !playerVisible) || app.nav.size > 1 || app.tab != NavTab.HOME) { app.back() }
    PredictiveBackHandler(enabled = playerVisible && !app.queueOpen) { events ->
        try {
            events.collect { backProgress = it.progress }
            app.nowPlaying = false
        } finally {
            if (app.nowPlaying) backProgress = 0f
        }
    }

    // Écran large (Pixel Fold ouvert, Pixel Tablet, paysage) : rail de navigation à gauche.
    val wide = LocalConfiguration.current.screenWidthDp >= 600
    Box(Modifier.fillMaxSize().background(Bg)) {
      Row(Modifier.fillMaxSize()) {
        if (wide) SideRail(app)
        Scaffold(
            modifier = Modifier.weight(1f),
            containerColor = Bg,
            contentWindowInsets = WindowInsets(0),
            bottomBar = {
                Column(Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)),
                    horizontalAlignment = Alignment.CenterHorizontally) {
                    AnimatedVisibility(
                        ps.hasItem,
                        enter = expandVertically(clip = false) + scaleIn(initialScale = 0.88f, animationSpec = spring(dampingRatio = 0.57f)) + fadeIn(),
                        exit = shrinkVertically(clip = false) + fadeOut(),
                    ) { MiniPlayer(app, backdrop) }
                    if (wide) Spacer(Modifier.navigationBarsPadding()) else BottomNav(app)
                }
            },
        ) { inner ->
            val screen = app.nav.lastOrNull() ?: Screen.Home
            AnimatedContent(
                targetState = screen,
                transitionSpec = { (scaleIn(initialScale = 0.972f, animationSpec = spring(dampingRatio = 0.76f)) + fadeIn(tween(200))) togetherWith fadeOut(tween(130)) },
                label = "nav",
                modifier = Modifier.fillMaxSize().recordDockBackdrop(backdrop),
            ) { s ->
                holder.SaveableStateProvider(s.toString()) { ScreenContent(s, inner) }
            }
        }
      }

        AnimatedVisibility(
            visible = playerVisible,
            modifier = Modifier.graphicsLayer {
                val progress = backProgress
                scaleX = 1f - 0.06f * progress
                scaleY = scaleX
                translationY = 28.dp.toPx() * progress
                clip = progress > 0f
                shape = RoundedCornerShape((28f * progress).dp)
            },
            enter = slideInVertically(spring(dampingRatio = 0.65f, stiffness = 270f)) { it * 2 / 3 } +
                scaleIn(initialScale = 0.89f, animationSpec = spring(dampingRatio = 0.64f, stiffness = 270f)) + fadeIn(tween(180)),
            exit = slideOutVertically(tween(290)) { it * 2 / 3 } + scaleOut(targetScale = 0.93f) + fadeOut(tween(230)),
        ) { NowPlayingScreen() }

        // Au-dessus du lecteur plein écran pour que les confirmations restent visibles.
        SnackbarHost(
            app.snackbar,
            Modifier.align(Alignment.BottomCenter).navigationBarsPadding()
                .padding(bottom = if (app.nowPlaying) 24.dp else if (ps.hasItem) 136.dp else 72.dp),
        )

        app.menuSong?.let { s -> SongMenuSheet(s, app.menuPlaylist) { app.menuSong = null; app.menuPlaylist = null } }
        app.pickerSongs?.let { s -> AddToPlaylistDialog(s) { app.pickerSongs = null } }
        app.infoSong?.let { s -> SongInfoDialog(s) { app.infoSong = null } }
        if (app.queueOpen) QueueSheet { app.queueOpen = false }
    }
}

@Composable
private fun ScreenContent(s: Screen, pad: PaddingValues) {
    when (s) {
        Screen.Home -> HomeScreen(pad)
        Screen.Search -> SearchScreen(pad)
        Screen.Library -> LibraryScreen(pad)
        Screen.Playlists -> PlaylistsScreen(pad)
        Screen.Stats -> StatsScreen(pad)
        Screen.History -> HistoryScreen(pad)
        Screen.Settings -> SettingsScreen(pad)
        Screen.Equalizer -> EqualizerScreen(pad)
        is Screen.AlbumS -> AlbumScreen(s.id, pad)
        is Screen.ArtistS -> ArtistScreen(s.name, pad)
        is Screen.FolderS -> FolderScreen(s.path, pad)
        is Screen.GenreS -> GenreScreen(s.name, pad)
        is Screen.PlaylistDetail -> PlaylistScreen(s.id, pad)
        is Screen.SmartS -> SmartScreen(s.kind, pad)
    }
}

@Composable
private fun SideRail(app: AppController) {
    Column(
        Modifier.fillMaxHeight().width(88.dp).background(Surface1).statusBarsPadding().navigationBarsPadding().padding(vertical = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
    ) {
        NavTab.entries.forEach { t ->
            val sel = app.tab == t
            val press = rememberGlassPress()
            Column(
                Modifier.glassBounce(press, compression = 0.10f, shape = RoundedCornerShape(16.dp)).clip(RoundedCornerShape(16.dp))
                    .selectable(selected = sel, interactionSource = press.interactions, indication = null, role = Role.Tab) { app.selectTab(t, restoreStack = true) }
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(
                    Modifier.clip(CircleShape)
                        .background(if (sel) MaterialTheme.colorScheme.primary.copy(alpha = 0.18f) else Color.Transparent)
                        .padding(horizontal = 18.dp, vertical = 6.dp)
                ) { Icon(t.icon, t.label, tint = if (sel) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant) }
                Spacer(Modifier.height(4.dp))
                Text(t.label, style = MaterialTheme.typography.labelSmall,
                    color = if (sel) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun BottomNav(app: AppController) {
    val accent = MaterialTheme.colorScheme.primary
    val selectedIndex = animateFloatAsState(app.tab.ordinal.toFloat(), spring(dampingRatio = 0.53f, stiffness = 320f), label = "Position de la bulle")
    BoxWithConstraints(
        Modifier.fillMaxWidth().navigationBarsPadding().padding(start = 8.dp, end = 8.dp, bottom = 4.dp)
            .liquidGlass(RoundedCornerShape(26.dp), Surface3).heightIn(min = 60.dp).selectableGroup(),
    ) {
        val cell = maxWidth / NavTab.entries.size
        val bubbleWidth = minOf(cell - 8.dp, 52.dp).coerceAtLeast(0.dp)
        Box(
            Modifier.offset {
                val x = cell.toPx() * (selectedIndex.value + 0.5f) - bubbleWidth.toPx() / 2f
                IntOffset(x.roundToInt(), 6.dp.roundToPx())
            }.size(width = bubbleWidth, height = 30.dp).liquidGlass(CircleShape, accent, raised = true),
        )
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            NavTab.entries.forEach { t ->
                val sel = app.tab == t
                val press = rememberGlassPress()
                val color by animateColorAsState(
                    if (sel) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant, label = "tab"
                )
                Column(
                    Modifier.weight(1f).heightIn(min = 60.dp).padding(horizontal = 1.dp)
                        .glassBounce(press, compression = 0.11f, shape = RoundedCornerShape(18.dp)).clip(RoundedCornerShape(18.dp))
                        .selectable(selected = sel, interactionSource = press.interactions, indication = null, role = Role.Tab) { app.selectTab(t, restoreStack = true) },
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Box(Modifier.width(45.dp).height(28.dp), contentAlignment = Alignment.Center) {
                        Icon(t.icon, null, modifier = Modifier.size(20.dp), tint = color)
                    }
                    Spacer(Modifier.height(2.dp))
                    Text(t.label, style = MaterialTheme.typography.labelSmall, color = color, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

@Composable
private fun MiniPlayer(app: AppController, backdrop: DockBackdrop?) {
    val ps by app.player.state.collectAsState()
    val pos by app.player.position.collectAsState()
    val lib by app.repo.library.collectAsState()
    val dur = if (ps.duration > 0) ps.duration else lib.byId[ps.songId]?.duration ?: 0L
    val accent = MaterialTheme.colorScheme.primary
    val color = rememberArtColor(ps.artUri, accent.copy(alpha = 0.30f))
    val artwork = if (backdrop == null) rememberGlassArtwork(ps.artUri) else null
    val press = rememberGlassPress()
    val scope = rememberCoroutineScope()
    val shape = RoundedCornerShape(25.dp)
    var displacement by remember { mutableStateOf(Offset.Zero) }
    Box(
        Modifier.padding(horizontal = 8.dp).padding(bottom = 6.dp).widthIn(max = 720.dp).fillMaxWidth().height(66.dp)
            .pointerInput(app) {
                var axis: PlayerDragAxis? = null
                var distance = 0f
                var returnMotion: Job? = null

                fun release() {
                    val start = displacement
                    returnMotion = scope.launch {
                        animate(1f, 0f, animationSpec = spring(dampingRatio = 0.48f, stiffness = 330f)) { scale, _ ->
                            displacement = start * scale
                        }
                    }
                }

                detectDragGestures(
                    onDragStart = {
                        returnMotion?.cancel()
                        axis = null
                        distance = 0f
                    },
                    onDragEnd = {
                        when (axis) {
                            PlayerDragAxis.Vertical -> if (distance < -24.dp.toPx()) app.nowPlaying = true
                            PlayerDragAxis.Horizontal -> when {
                                distance < -51.dp.toPx() -> app.player.next()
                                distance > 51.dp.toPx() -> app.player.previousTrack()
                            }
                            null -> Unit
                        }
                        release()
                    },
                    onDragCancel = { release() },
                ) { change, delta ->
                    if (axis == null && delta != Offset.Zero) {
                        axis = if (abs(delta.x) > abs(delta.y)) PlayerDragAxis.Horizontal else PlayerDragAxis.Vertical
                    }
                    when (axis) {
                        PlayerDragAxis.Horizontal -> {
                            distance += delta.x
                            displacement = Offset((distance * 0.54f).coerceIn(-100.dp.toPx(), 100.dp.toPx()), 0f)
                        }
                        PlayerDragAxis.Vertical -> {
                            distance += delta.y
                            displacement = Offset(0f, (distance * 0.83f).coerceIn(-128.dp.toPx(), 9.dp.toPx()))
                        }
                        null -> Unit
                    }
                    change.consume()
                }
            }
            .graphicsLayer {
                translationX = displacement.x
                translationY = displacement.y
            }
            .glassBounce(press, compression = 0.052f, shape = shape).liquidGlass(shape, color, raised = true, artwork = artwork)
            .clickable(interactionSource = press.interactions, indication = null, onClickLabel = "Ouvrir le lecteur") { app.nowPlaying = true }
    ) {
        DockRefraction(backdrop, Modifier.matchParentSize()) { displacement }
        Box(Modifier.align(Alignment.TopCenter).padding(top = 3.dp).size(width = 23.dp, height = 2.dp)
            .clip(CircleShape).background(Color.White.copy(alpha = 0.30f)))
        Row(Modifier.fillMaxSize().padding(start = 8.dp, end = 8.dp, bottom = 3.dp), verticalAlignment = Alignment.CenterVertically) {
            CrossfadeArtwork(ps.artUri, ps.album.ifBlank { ps.title }, Modifier.size(46.dp), RoundedCornerShape(15.dp), 160)
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(ps.title, style = MaterialTheme.typography.titleSmall, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(ps.artist, style = MaterialTheme.typography.bodySmall, color = Color.White.copy(alpha = 0.7f), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            val liked = app.repo.favorites.collectAsState().value.containsKey(ps.songId)
            if (ps.songId >= 0) GlassIconButton(onClick = { app.repo.toggleFavorite(ps.songId) }, tint = color, modifier = Modifier.size(44.dp)) {
                Icon(if (liked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder, if (liked) "Retirer des favoris" else "Ajouter aux favoris",
                    tint = if (liked) MaterialTheme.colorScheme.primary else Color.White)
            }
            GlassIconButton(onClick = { app.player.togglePlay() }, tint = color, modifier = Modifier.size(44.dp), raised = true) {
                Icon(if (ps.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, if (ps.isPlaying) "Pause" else "Lecture", tint = Color.White, modifier = Modifier.size(26.dp))
            }
        }
        Box(Modifier.align(Alignment.BottomStart).padding(horizontal = 10.dp).fillMaxWidth().height(2.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.2f))) {
            Box(Modifier.fillMaxWidth(if (dur > 0) (pos.toFloat() / dur).coerceIn(0f, 1f) else 0f).fillMaxHeight().background(Color.White))
        }
    }
}

private enum class PlayerDragAxis { Horizontal, Vertical }
