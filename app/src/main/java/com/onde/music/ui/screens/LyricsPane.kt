package com.onde.music.ui.screens

import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.material.icons.rounded.UploadFile
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.onde.music.OndeApp
import com.onde.music.data.Lyrics
import com.onde.music.data.Song
import com.onde.music.ui.LocalApp
import kotlinx.coroutines.launch

/** Index de la ligne en cours (dernière ligne dont l'horodatage est passé), -1 avant la première. */
private fun currentLine(lyrics: Lyrics, posMs: Long): Int {
    var lo = 0
    var hi = lyrics.lines.lastIndex
    var ans = -1
    while (lo <= hi) {
        val mid = (lo + hi) / 2
        if (lyrics.lines[mid].timeMs <= posMs + 200) { ans = mid; lo = mid + 1 } else hi = mid - 1
    }
    return ans
}

@Composable
fun LyricsPane(song: Song?, modifier: Modifier = Modifier) {
    val app = LocalApp.current
    val ctx = LocalContext.current
    val repo = (ctx.applicationContext as OndeApp).lyrics
    val version by repo.version.collectAsState()
    val folder by app.settings.lyricsFolder.collectAsState()
    val scope = rememberCoroutineScope()
    var state by remember(song?.id) { mutableStateOf<Pair<Boolean, Lyrics?>>(true to null) }
    LaunchedEffect(song?.id, version, folder) {
        state = true to null
        state = false to song?.let { repo.get(it) }
    }

    val pickLrc = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null && song != null) scope.launch {
            app.toast(if (repo.import(song, uri)) "Paroles associées à « ${song.title} »" else "Ce fichier ne contient pas de paroles lisibles")
        }
    }
    val pickFolder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            runCatching { ctx.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            app.settings.setLyricsFolder(uri.toString())
            repo.reset()
            scope.launch { app.toast("${repo.folderCount()} fichiers .lrc trouvés") }
        }
    }

    val (loading, lyrics) = state
    Box(modifier, contentAlignment = Alignment.Center) {
        when {
            loading -> CircularProgressIndicator(color = Color.White)
            lyrics == null -> Column(
                Modifier.fillMaxWidth().padding(horizontal = 12.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Icon(Icons.Rounded.Lyrics, null, tint = Color.White.copy(alpha = 0.6f), modifier = Modifier.size(44.dp))
                Spacer(Modifier.height(12.dp))
                Text("Pas de paroles pour ce titre", style = MaterialTheme.typography.titleMedium, color = Color.White)
                Spacer(Modifier.height(6.dp))
                Text(
                    "Sound lit les paroles intégrées aux MP3 et les fichiers .lrc (synchronisés).",
                    style = MaterialTheme.typography.bodySmall, color = Color.White.copy(alpha = 0.7f), textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(16.dp))
                FilledTonalButton(onClick = { pickLrc.launch(arrayOf("*/*")) }, enabled = song != null, shape = CircleShape) {
                    Icon(Icons.Rounded.UploadFile, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text("Importer un .lrc pour ce titre")
                }
                Spacer(Modifier.height(8.dp))
                TextButton(onClick = { pickFolder.launch(null) }) {
                    Icon(Icons.Rounded.FolderOpen, null, Modifier.size(18.dp), tint = Color.White)
                    Spacer(Modifier.width(8.dp))
                    Text(if (folder == null) "Choisir mon dossier de .lrc" else "Changer de dossier de .lrc", color = Color.White)
                }
            }
            lyrics.synced -> SyncedLyrics(lyrics)
            else -> LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(vertical = 24.dp)) {
                items(lyrics.lines.size) { i ->
                    Text(
                        lyrics.lines[i].text, style = MaterialTheme.typography.titleMedium,
                        color = Color.White.copy(alpha = 0.88f), modifier = Modifier.padding(vertical = 4.dp),
                    )
                }
                item {
                    Text(lyrics.source, style = MaterialTheme.typography.labelSmall, color = Color.White.copy(alpha = 0.5f), modifier = Modifier.padding(top = 16.dp))
                }
            }
        }
    }
}

@Composable
private fun SyncedLyrics(lyrics: Lyrics) {
    val app = LocalApp.current
    val pos by app.player.position.collectAsState()
    val current = currentLine(lyrics, pos)
    val list = rememberLazyListState()
    var lastTouch by remember { mutableLongStateOf(0L) }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val topPad = maxHeight * 0.32f
        LaunchedEffect(current) {
            if (System.currentTimeMillis() - lastTouch > 3500) list.animateScrollToItem(current.coerceAtLeast(0))
        }
        LazyColumn(
            Modifier.fillMaxSize().pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    lastTouch = System.currentTimeMillis()
                }
            },
            state = list,
            contentPadding = PaddingValues(top = topPad, bottom = maxHeight * 0.6f),
        ) {
            items(lyrics.lines.size) { i ->
                val line = lyrics.lines[i]
                val color by animateColorAsState(
                    when {
                        i == current -> Color.White
                        i < current -> Color.White.copy(alpha = 0.45f)
                        else -> Color.White.copy(alpha = 0.32f)
                    },
                    tween(300), label = "lyric",
                )
                Text(
                    line.text.ifBlank { "♪" },
                    style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
                    color = color,
                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp))
                        .clickable { app.player.seekTo(line.timeMs); lastTouch = 0L }
                        .padding(vertical = 8.dp),
                )
            }
        }
    }
}
