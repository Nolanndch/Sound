@file:OptIn(ExperimentalFoundationApi::class, ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)

package com.onde.music.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.*
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.onde.music.data.*
import com.onde.music.ui.LocalApp
import com.onde.music.ui.theme.*

@Composable
fun TopBar(
    title: String = "",
    onBack: (() -> Unit)? = null,
    big: Boolean = false,
    actions: @Composable RowScope.() -> Unit = {},
) {
    Row(
        Modifier.fillMaxWidth().statusBarsPadding().height(if (big) 68.dp else 56.dp).padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (onBack != null) IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Retour") }
        else Spacer(Modifier.width(16.dp))
        Text(
            title,
            style = if (big) MaterialTheme.typography.headlineMedium else MaterialTheme.typography.titleLarge,
            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
        )
        actions()
    }
}

@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier, action: String? = null, onAction: () -> Unit = {}) {
    Row(
        modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 24.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text, style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
        if (action != null) TextButton(onClick = onAction) { Text(action) }
    }
}

@Composable
fun Pill(text: String, selected: Boolean, onClick: () -> Unit, icon: ImageVector? = null) {
    val bg by animateColorAsState(if (selected) MaterialTheme.colorScheme.primary else Surface2, label = "pill")
    val fg = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
    Surface(onClick = onClick, shape = CircleShape, color = bg, contentColor = fg) {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            if (icon != null) { Icon(icon, null, Modifier.size(16.dp)); Spacer(Modifier.width(6.dp)) }
            Text(text, style = MaterialTheme.typography.labelLarge)
        }
    }
}

@Composable
fun Panel(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier.padding(horizontal = 16.dp).fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(Surface1).padding(18.dp),
        content = content,
    )
}

@Composable
fun PlaybackPulse(
    playing: Boolean,
    modifier: Modifier = Modifier.size(18.dp),
    color: Color = MaterialTheme.colorScheme.primary,
    announce: Boolean = true,
) {
    val cycle = if (playing) rememberInfiniteTransition(label = "Lecture").animateFloat(
        0f, 1f, infiniteRepeatable(tween(1350, easing = LinearEasing)), label = "Ondes",
    ) else null
    val semantics = if (announce) Modifier.semantics { stateDescription = if (playing) "En lecture" else "En pause" } else Modifier
    Box(modifier.then(semantics).drawWithCache {
        val radius = size.minDimension / 2f
        val stroke = Stroke(width = radius * 0.13f)
        val glass = Brush.radialGradient(
            listOf(Color.White, color, color.copy(alpha = 0.72f)),
            center = Offset(size.width / 2f - radius * 0.13f, size.height / 2f - radius * 0.15f),
            radius = (radius * 0.56f).coerceAtLeast(1f),
        )
        onDrawBehind {
            if (cycle == null) {
                drawCircle(color, radius * 0.69f, alpha = 0.48f, style = stroke)
                drawCircle(color, radius * 0.27f, style = stroke)
            } else {
                val phase = cycle.value
                for (offset in 0..1) {
                    val wave = (phase + offset * 0.5f) % 1f
                    val fadeIn = (wave * 5f).coerceAtMost(1f)
                    val opacity = 0.80f * fadeIn * (1f - wave)
                    drawCircle(color, radius * (0.42f + wave * 0.5f), alpha = opacity, style = stroke)
                }
                drawCircle(glass, radius * 0.34f)
            }
        }
    })
}

@Composable
fun SongRow(
    song: Song,
    active: Boolean,
    playing: Boolean,
    onClick: () -> Unit,
    onMore: () -> Unit,
    modifier: Modifier = Modifier,
    number: Int? = null,
    subtitle: String? = null,
    trailing: (@Composable () -> Unit)? = null,
) {
    val accent = MaterialTheme.colorScheme.primary
    val rowShape = RoundedCornerShape(16.dp)
    val artShape = RoundedCornerShape(11.dp)
    val rowColor = if (active) accent.copy(alpha = 0.17f).compositeOver(Surface1) else Surface1
    Row(
        modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 2.dp)
            .clip(rowShape).background(rowColor)
            .then(if (active) Modifier.border(1.dp, accent.copy(alpha = 0.25f), rowShape) else Modifier)
            .combinedClickable(onClick = onClick, onLongClick = onMore)
            .heightIn(min = 60.dp).padding(start = 8.dp, end = 2.dp, top = 5.dp, bottom = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (number != null) {
            Box(Modifier.width(36.dp), contentAlignment = Alignment.Center) {
                if (active) PlaybackPulse(playing)
                else Text("$number", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        } else {
            Box(Modifier.size(48.dp)) {
                Artwork(song.uri, song.album, Modifier.fillMaxSize(), artShape, px = 160)
                if (active) Box(
                    Modifier.matchParentSize().clip(artShape).background(Color.Black.copy(alpha = 0.45f)),
                    contentAlignment = Alignment.Center,
                ) { PlaybackPulse(playing, Modifier.size(21.dp), Color.White) }
            }
            Spacer(Modifier.width(10.dp))
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                song.title, style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
                color = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            Text(
                subtitle ?: "${song.artist} · ${song.album}", style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
        if (trailing != null) trailing()
        else if (song.duration > 0) Text(
            formatDuration(song.duration), modifier = Modifier.padding(start = 6.dp),
            style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        IconButton(onClick = onMore, modifier = Modifier.size(44.dp)) {
            Icon(Icons.Rounded.MoreVert, "Options", modifier = Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
fun SongCard(song: Song, onClick: () -> Unit, onLong: () -> Unit, width: Dp = 140.dp) {
    Column(Modifier.width(width).clip(RoundedCornerShape(12.dp)).combinedClickable(onClick = onClick, onLongClick = onLong)) {
        Artwork(song.uri, song.album, Modifier.size(width), RoundedCornerShape(12.dp), px = 360)
        Spacer(Modifier.height(8.dp))
        Text(song.title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(song.artist, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
fun AlbumCard(album: Album, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Column(modifier.clip(RoundedCornerShape(12.dp)).clickable(onClick = onClick)) {
        Artwork(album.art, album.title, Modifier.fillMaxWidth().aspectRatio(1f), RoundedCornerShape(12.dp), px = 360)
        Spacer(Modifier.height(8.dp))
        Text(album.title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(
            album.artist + if (album.year > 0) " · ${album.year}" else "",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
fun ArtistRow(artist: Artist, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Artwork(artist.art, artist.name, Modifier.size(56.dp), CircleShape, px = 160)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(artist.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                "${plural(artist.albums.size, "album")} · ${plural(artist.songs.size, "titre")}",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.width(8.dp))
    }
}

@Composable
fun EmptyState(
    icon: ImageVector,
    title: String,
    text: String?,
    modifier: Modifier = Modifier,
    action: String? = null,
    onAction: () -> Unit = {},
) {
    Column(modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = 40.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(84.dp).clip(CircleShape).background(Surface2), contentAlignment = Alignment.Center) {
            Icon(icon, null, Modifier.size(40.dp), tint = MaterialTheme.colorScheme.primary)
        }
        Spacer(Modifier.height(18.dp))
        Text(title, style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
        if (text != null) {
            Spacer(Modifier.height(6.dp))
            Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
        }
        if (action != null) {
            Spacer(Modifier.height(20.dp))
            Button(onClick = onAction, shape = CircleShape) { Text(action) }
        }
    }
}

@Composable
fun SearchField(value: String, onChange: (String) -> Unit, placeholder: String, modifier: Modifier = Modifier, onSearch: () -> Unit = {}) {
    TextField(
        value = value,
        onValueChange = onChange,
        modifier = modifier.fillMaxWidth(),
        placeholder = { Text(placeholder) },
        leadingIcon = { Icon(Icons.Rounded.Search, null) },
        trailingIcon = { if (value.isNotEmpty()) IconButton(onClick = { onChange("") }) { Icon(Icons.Rounded.Close, "Effacer") } },
        singleLine = true,
        shape = RoundedCornerShape(14.dp),
        colors = TextFieldDefaults.colors(
            focusedContainerColor = Surface2, unfocusedContainerColor = Surface2,
            focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent,
        ),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { onSearch() }),
    )
}

/** Barre de progression personnalisée (fine, avec pouce). */
@Composable
fun SeekBar(
    progress: Float,
    onSeek: (Float) -> Unit,
    modifier: Modifier = Modifier,
    onPreview: (Float?) -> Unit = {},
    color: Color = Color.White,
) {
    var drag by remember { mutableStateOf<Float?>(null) }
    val seek by rememberUpdatedState(onSeek)
    val preview by rememberUpdatedState(onPreview)
    val shown = (drag ?: progress).coerceIn(0f, 1f)
    Box(
        modifier.fillMaxWidth().height(30.dp)
            .pointerInput(Unit) { detectTapGestures { o -> seek((o.x / size.width).coerceIn(0f, 1f)) } }
            .pointerInput(Unit) {
                detectHorizontalDragGestures(
                    onDragStart = { o -> drag = (o.x / size.width).coerceIn(0f, 1f); preview(drag) },
                    onDragEnd = { drag?.let(seek); drag = null; preview(null) },
                    onDragCancel = { drag = null; preview(null) },
                ) { ch, _ ->
                    ch.consume()
                    drag = (ch.position.x / size.width).coerceIn(0f, 1f)
                    preview(drag)
                }
            },
        contentAlignment = Alignment.CenterStart,
    ) {
        Canvas(Modifier.fillMaxWidth().height(18.dp)) {
            val y = size.height / 2
            val w = size.width
            val stroke = 4.dp.toPx()
            drawLine(color.copy(alpha = 0.22f), Offset(0f, y), Offset(w, y), stroke, StrokeCap.Round)
            drawLine(color, Offset(0f, y), Offset(w * shown, y), stroke, StrokeCap.Round)
            drawCircle(color, radius = (if (drag != null) 8 else 6).dp.toPx(), center = Offset(w * shown, y))
        }
    }
}

/** Curseur vertical pour l'égaliseur. [value] entre 0 et 1, [center] = position du 0 dB. */
@Composable
fun VerticalSlider(value: Float, onChange: (Float) -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, center: Float = 0.5f) {
    val cb by rememberUpdatedState(onChange)
    val accent = MaterialTheme.colorScheme.primary
    val alpha = if (enabled) 1f else 0.35f
    Box(
        modifier.width(40.dp).fillMaxHeight()
            .pointerInput(enabled) {
                if (!enabled) return@pointerInput
                detectVerticalDragGestures { ch, _ -> ch.consume(); cb((1f - ch.position.y / size.height).coerceIn(0f, 1f)) }
            }
            .pointerInput(enabled) {
                if (!enabled) return@pointerInput
                detectTapGestures { o -> cb((1f - o.y / size.height).coerceIn(0f, 1f)) }
            }
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val x = size.width / 2
            val h = size.height
            val pad = 10.dp.toPx()
            val usable = h - pad * 2
            fun yOf(v: Float) = pad + usable * (1f - v)
            val stroke = 6.dp.toPx()
            drawLine(Color.White.copy(alpha = 0.12f * alpha), Offset(x, pad), Offset(x, h - pad), stroke, StrokeCap.Round)
            drawLine(accent.copy(alpha = alpha), Offset(x, yOf(center)), Offset(x, yOf(value)), stroke, StrokeCap.Round)
            drawCircle(Color.White.copy(alpha = alpha), radius = 9.dp.toPx(), center = Offset(x, yOf(value)))
        }
    }
}

@Composable
fun BarChart(
    values: List<Long>,
    labels: List<String>,
    showLabel: (Int) -> Boolean,
    highlight: Int,
    modifier: Modifier = Modifier,
    height: Dp = 150.dp,
) {
    val max = (values.maxOrNull() ?: 0L).coerceAtLeast(1L)
    var sel by remember(values) { mutableStateOf<Int?>(null) }
    val accent = MaterialTheme.colorScheme.primary
    val gap = if (values.size > 16) 2.dp else 6.dp
    Column(modifier.fillMaxWidth()) {
        Box(Modifier.fillMaxWidth().height(24.dp)) {
            val i = sel
            Text(
                if (i != null) "${labels[i]} · ${formatListen(values[i])}" else "Touchez une barre pour le détail",
                style = MaterialTheme.typography.labelLarge,
                color = if (i != null) accent else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
            )
        }
        Row(Modifier.fillMaxWidth().height(height), horizontalArrangement = Arrangement.spacedBy(gap), verticalAlignment = Alignment.Bottom) {
            values.forEachIndexed { i, v ->
                val target = if (v > 0) (v.toFloat() / max).coerceAtLeast(0.04f) else 0.02f
                val f by animateFloatAsState(target, tween(700, easing = FastOutSlowInEasing), label = "bar")
                val color = when {
                    sel == i -> accent
                    i == highlight -> accent.copy(alpha = 0.9f)
                    v > 0 -> accent.copy(alpha = 0.45f)
                    else -> Color.White.copy(alpha = 0.07f)
                }
                Box(
                    Modifier.weight(1f).fillMaxHeight()
                        .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {
                            sel = if (sel == i) null else i
                        },
                    contentAlignment = Alignment.BottomCenter,
                ) {
                    Box(
                        Modifier.fillMaxWidth().fillMaxHeight(f)
                            .clip(RoundedCornerShape(topStart = 5.dp, topEnd = 5.dp)).background(color)
                    )
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(gap)) {
            labels.forEachIndexed { i, l ->
                Text(
                    if (showLabel(i)) l else "", modifier = Modifier.weight(1f), textAlign = TextAlign.Center,
                    style = MaterialTheme.typography.labelSmall, maxLines = 1, softWrap = false,
                    color = if (i == highlight) accent else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
fun AlphabetScrubber(modifier: Modifier, onLetter: (Char) -> Unit) {
    val letters = "#ABCDEFGHIJKLMNOPQRSTUVWXYZ"
    var active by remember { mutableStateOf<Char?>(null) }
    val cb by rememberUpdatedState(onLetter)
    Box(modifier) {
        Column(
            Modifier.width(26.dp).fillMaxHeight().pointerInput(Unit) {
                awaitEachGesture {
                    fun pick(y: Float) {
                        val i = ((y / size.height) * letters.length).toInt().coerceIn(0, letters.lastIndex)
                        val c = letters[i]
                        if (c != active) { active = c; cb(c) }
                    }
                    val down = awaitFirstDown()
                    down.consume()
                    pick(down.position.y)
                    while (true) {
                        val ev = awaitPointerEvent()
                        val ch = ev.changes.firstOrNull() ?: break
                        if (!ch.pressed) break
                        ch.consume()
                        pick(ch.position.y)
                    }
                    active = null
                }
            },
            verticalArrangement = Arrangement.SpaceEvenly,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            letters.forEach {
                Text(
                    it.toString(), fontSize = 10.sp, fontWeight = FontWeight.Bold,
                    color = if (it == active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        val a = active
        if (a != null) {
            Box(
                Modifier.align(Alignment.Center).offset(x = (-64).dp).size(56.dp).clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primary),
                contentAlignment = Alignment.Center,
            ) { Text(a.toString(), style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.onPrimary) }
        }
    }
}

// ---------- Collections ----------

@Composable
fun CollectionHeader(
    title: String,
    subtitle: String,
    color: Color,
    art: @Composable () -> Unit,
    onSubtitleClick: (() -> Unit)? = null,
    meta: String? = null,
    menu: (@Composable ColumnScope.(close: () -> Unit) -> Unit)? = null,
) {
    val app = LocalApp.current
    Box(Modifier.fillMaxWidth().background(Brush.verticalGradient(listOf(color, Bg)))) {
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            TopBar("", onBack = { app.back() }) {
                if (menu != null) {
                    var open by remember { mutableStateOf(false) }
                    Box {
                        IconButton(onClick = { open = true }) { Icon(Icons.Rounded.MoreVert, "Plus") }
                        DropdownMenu(expanded = open, onDismissRequest = { open = false }) { menu(this) { open = false } }
                    }
                }
            }
            art()
            Spacer(Modifier.height(18.dp))
            Text(
                title, style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center, maxLines = 2,
                overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = 24.dp),
            )
            Spacer(Modifier.height(4.dp))
            Text(
                subtitle, style = MaterialTheme.typography.titleSmall,
                color = if (onSubtitleClick != null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center, maxLines = 2,
                modifier = Modifier.padding(horizontal = 24.dp).then(
                    if (onSubtitleClick != null) Modifier.clip(RoundedCornerShape(6.dp)).clickable(onClick = onSubtitleClick) else Modifier
                ),
            )
            if (meta != null) {
                Spacer(Modifier.height(2.dp))
                Text(meta, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}

@Composable
fun CollectionActions(songs: List<Song>, source: String, extra: @Composable RowScope.() -> Unit = {}) {
    val app = LocalApp.current
    Column {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Button(
                onClick = { app.player.play(songs, 0, false, source) },
                enabled = songs.isNotEmpty(), modifier = Modifier.weight(1f).height(50.dp), shape = CircleShape,
            ) {
                Icon(Icons.Rounded.PlayArrow, null); Spacer(Modifier.width(6.dp)); Text("Lecture")
            }
            FilledTonalButton(
                onClick = { app.player.play(songs, -1, true, source) },
                enabled = songs.isNotEmpty(), modifier = Modifier.weight(1f).height(50.dp), shape = CircleShape,
            ) {
                Icon(Icons.Rounded.Shuffle, null); Spacer(Modifier.width(6.dp)); Text("Aléatoire")
            }
        }
        Row(Modifier.padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { app.player.playNext(songs); app.toast("Sera lu ensuite") }, enabled = songs.isNotEmpty()) {
                Icon(Icons.AutoMirrored.Rounded.PlaylistPlay, "Lire ensuite")
            }
            IconButton(onClick = { app.player.addToQueue(songs); app.toast("${plural(songs.size, "titre")} ajouté(s) à la file") }, enabled = songs.isNotEmpty()) {
                Icon(Icons.AutoMirrored.Rounded.QueueMusic, "Ajouter à la file")
            }
            IconButton(onClick = { app.pickerSongs = songs }, enabled = songs.isNotEmpty()) {
                Icon(Icons.AutoMirrored.Rounded.PlaylistAdd, "Ajouter à une playlist")
            }
            Spacer(Modifier.weight(1f))
            extra()
        }
    }
}

@Composable
fun CollectionScreen(
    title: String,
    subtitle: String,
    songs: List<Song>,
    source: String,
    color: Color,
    pad: PaddingValues,
    art: @Composable () -> Unit,
    meta: String? = null,
    loading: Boolean = false,
    emptyText: String = "Aucun titre ici pour l'instant",
    menu: (@Composable ColumnScope.(close: () -> Unit) -> Unit)? = null,
) {
    val app = LocalApp.current
    val ps by app.player.state.collectAsState()
    LazyColumnWithPad(pad) {
        item { CollectionHeader(title, subtitle, color, art, meta = meta ?: songsSummary(songs.size, songs.sumOf { it.duration }), menu = menu) }
        item { CollectionActions(songs, source) }
        if (loading) item {
            Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        } else if (songs.isEmpty()) item { EmptyState(Icons.Rounded.MusicNote, emptyText, null) }
        itemsIndexedSongs(songs, ps.songId, ps.isPlaying, onClick = { i -> app.player.play(songs, i, null, source) }, onMore = { app.openSongMenu(it) })
    }
}

@Composable
fun LazyColumnWithPad(
    pad: PaddingValues,
    state: androidx.compose.foundation.lazy.LazyListState = androidx.compose.foundation.lazy.rememberLazyListState(),
    content: androidx.compose.foundation.lazy.LazyListScope.() -> Unit,
) {
    androidx.compose.foundation.lazy.LazyColumn(
        Modifier.fillMaxSize(), state = state,
        contentPadding = PaddingValues(bottom = pad.calculateBottomPadding() + 24.dp),
        content = content,
    )
}

fun androidx.compose.foundation.lazy.LazyListScope.itemsIndexedSongs(
    songs: List<Song>,
    currentId: Long,
    playing: Boolean,
    onClick: (Int) -> Unit,
    onMore: (Song) -> Unit,
    numbered: Boolean = false,
    keyPrefix: String = "s",
) {
    items(songs.size, key = { "$keyPrefix$it-${songs[it].id}" }, contentType = { "song" }) { i ->
        val s = songs[i]
        SongRow(
            s, s.id == currentId, playing,
            onClick = { onClick(i) }, onMore = { onMore(s) },
            number = if (numbered) (s.trackNo.takeIf { it > 0 } ?: (i + 1)) else null,
            subtitle = if (numbered) s.artist else null,
        )
    }
}

// ---------- Tuiles intelligentes ----------

fun SmartKind.colors(): List<Color> = when (this) {
    SmartKind.FAVORITES -> listOf(Color(0xFF6D28D9), Color(0xFFDB2777))
    SmartKind.DAILY_MIX -> listOf(Color(0xFFF59E0B), Color(0xFFEF4444))
    SmartKind.MOST_PLAYED -> listOf(Color(0xFF059669), Color(0xFF0EA5E9))
    SmartKind.RECENT_PLAYED -> listOf(Color(0xFF2563EB), Color(0xFF7C3AED))
    SmartKind.RECENT_ADDED -> listOf(Color(0xFFDB2777), Color(0xFFF97316))
    SmartKind.NEVER_PLAYED -> listOf(Color(0xFF0D9488), Color(0xFF65A30D))
}

fun SmartKind.icon(): ImageVector = when (this) {
    SmartKind.FAVORITES -> Icons.Rounded.Favorite
    SmartKind.DAILY_MIX -> Icons.Rounded.AutoAwesome
    SmartKind.MOST_PLAYED -> Icons.Rounded.LocalFireDepartment
    SmartKind.RECENT_PLAYED -> Icons.Rounded.History
    SmartKind.RECENT_ADDED -> Icons.Rounded.NewReleases
    SmartKind.NEVER_PLAYED -> Icons.Rounded.Explore
}

@Composable
fun SmartIcon(kind: SmartKind, size: Dp, corner: Dp = 12.dp) {
    Box(
        Modifier.size(size).clip(RoundedCornerShape(corner)).background(Brush.linearGradient(kind.colors())),
        contentAlignment = Alignment.Center,
    ) { Icon(kind.icon(), null, tint = Color.White, modifier = Modifier.size(size * 0.42f)) }
}

fun genreColor(name: String): Color {
    val h = ((name.hashCode() and 0x7fffffff) % 360).toFloat()
    return Color.hsv(h, 0.6f, 0.62f)
}
