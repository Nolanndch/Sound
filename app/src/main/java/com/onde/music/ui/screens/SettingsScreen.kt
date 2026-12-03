@file:OptIn(ExperimentalLayoutApi::class)

package com.onde.music.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.onde.music.data.*
import com.onde.music.ui.LocalApp
import com.onde.music.ui.Screen
import com.onde.music.ui.components.*
import com.onde.music.ui.theme.*
import kotlinx.coroutines.launch
import java.time.LocalDate
import androidx.compose.ui.res.stringResource
import com.onde.music.BuildConfig
import com.onde.music.R

@Composable
private fun Group(title: String, content: @Composable ColumnScope.() -> Unit) {
    Text(title.uppercase(), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary, letterSpacing = 1.2.sp,
        modifier = Modifier.padding(start = 20.dp, top = 22.dp, bottom = 8.dp))
    Column(Modifier.padding(horizontal = 16.dp).fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Surface1), content = content)
}

@Composable
private fun SRow(icon: ImageVector, title: String, sub: String? = null, danger: Boolean = false, onClick: (() -> Unit)? = null, trailing: (@Composable () -> Unit)? = null) {
    val c = if (danger) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface
    Row(Modifier.fillMaxWidth().then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier).padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = if (danger) c else MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, color = c)
            if (sub != null) Text(sub, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        trailing?.invoke()
    }
}

@Composable
fun SettingsScreen(pad: PaddingValues) {
    val app = LocalApp.current
    val s = app.settings
    val accent by s.accent.collectAsState()
    val minDur by s.minDuration.collectAsState()
    val hideVoice by s.hideVoice.collectAsState()
    val excluded by s.excluded.collectAsState()
    val skip by s.skipSilence.collectAsState()
    val goal by s.weeklyGoal.collectAsState()
    val lib by app.repo.library.collectAsState()
    var clear by remember { mutableStateOf(false) }
    val crossfade by s.crossfade.collectAsState()
    val keepAlbums by s.crossfadeKeepAlbums.collectAsState()
    val normalize by s.normalize.collectAsState()
    val lyricsFolder by s.lyricsFolder.collectAsState()
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val lyricsRepo = (ctx.applicationContext as com.onde.music.OndeApp).lyrics
    val lyricsCount by produceState<Int?>(null, lyricsFolder) { value = if (lyricsFolder == null) 0 else lyricsRepo.folderCount() }
    val pickLyricsFolder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            runCatching { ctx.contentResolver.takePersistableUriPermission(uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            s.setLyricsFolder(uri.toString())
            lyricsRepo.reset()
        }
    }
    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) app.scope.launch { app.toast(if (app.repo.exportBackup(uri)) "Sauvegarde exportée" else "Échec de l'export") }
    }
    val import = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) app.scope.launch { app.toast(app.repo.importBackup(uri)) }
    }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = pad.calculateBottomPadding() + 32.dp)) {
        item { TopBar("Réglages", onBack = { app.back() }) }
        item {
            Group("Apparence") {
                Text("Couleur d'accent", style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(start = 16.dp, top = 14.dp))
                if (android.os.Build.VERSION.SDK_INT >= 31) Text(
                    "Le premier choix reprend les couleurs de ton fond d'écran (Material You).",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 2.dp),
                )
                FlowRow(Modifier.padding(16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (android.os.Build.VERSION.SDK_INT >= 31) {
                        val dyn = androidx.compose.material3.dynamicDarkColorScheme(androidx.compose.ui.platform.LocalContext.current)
                        val on = accent == DYNAMIC_ACCENT
                        Box(Modifier.size(38.dp).clip(CircleShape)
                            .background(androidx.compose.ui.graphics.Brush.sweepGradient(listOf(dyn.primary, dyn.tertiary, dyn.secondary, dyn.primary)))
                            .border(if (on) 3.dp else 0.dp, Color.White, CircleShape).clickable { s.setAccent(DYNAMIC_ACCENT) },
                            contentAlignment = Alignment.Center) {
                            Icon(if (on) Icons.Rounded.Check else Icons.Rounded.Wallpaper, "Couleurs du fond d'écran", tint = Color.Black)
                        }
                    }
                    Accents.forEachIndexed { i, a ->
                        Box(Modifier.size(38.dp).clip(CircleShape).background(a.color)
                            .border(if (i == accent) 3.dp else 0.dp, Color.White, CircleShape).clickable { s.setAccent(i) },
                            contentAlignment = Alignment.Center) { if (i == accent) Icon(Icons.Rounded.Check, a.name, tint = Color.Black) }
                    }
                }
            }
        }
        item {
            Group("Bibliothèque") {
                Text("Durée minimale des titres", style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(start = 16.dp, top = 14.dp))
                FlowRow(Modifier.padding(16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(0 to "Aucune", 10 to "10 s", 30 to "30 s", 60 to "1 min", 120 to "2 min").forEach { (v, l) ->
                        Pill(l, v == minDur, { s.setMinDuration(v); app.repo.refresh() })
                    }
                }
                SRow(Icons.Rounded.MicOff, "Masquer notes vocales et enregistrements", "WhatsApp, dictaphone, appels…",
                    onClick = { s.setHideVoice(!hideVoice); app.repo.refresh() }) {
                    Switch(checked = hideVoice, onCheckedChange = { s.setHideVoice(it); app.repo.refresh() })
                }
                SRow(Icons.Rounded.Refresh, "Rescanner la bibliothèque", plural(lib.songs.size, "titre") + " trouvés", onClick = { app.repo.refresh(); app.toast("Analyse en cours…") })
                excluded.forEach { path ->
                    SRow(Icons.Rounded.VisibilityOff, prettyPath(path), "Dossier masqué — toucher pour réafficher", onClick = { s.include(path); app.repo.refresh() })
                }
            }
        }
        item {
            Group("Lecture") {
                SRow(Icons.Rounded.GraphicEq, "Égaliseur", "Préréglages, basses, spatialisation", onClick = { app.open(Screen.Equalizer) })
                SRow(Icons.Rounded.FastForward, "Sauter les silences", onClick = { s.setSkipSilence(!skip) }) {
                    Switch(checked = skip, onCheckedChange = { s.setSkipSilence(it) })
                }
                SRow(
                    Icons.Rounded.SwapHoriz, "Fondu enchaîné",
                    if (crossfade > 0) "Les titres se fondent sur $crossfade s" else "Désactivé",
                    onClick = { s.setCrossfade(if (crossfade > 0) 0 else 6) },
                ) { Switch(checked = crossfade > 0, onCheckedChange = { s.setCrossfade(if (it) 6 else 0) }) }
                if (crossfade > 0) {
                    Slider(
                        value = crossfade.toFloat(), onValueChange = { s.setCrossfade(kotlin.math.round(it).toInt()) },
                        valueRange = 1f..12f, steps = 10, modifier = Modifier.padding(horizontal = 16.dp),
                    )
                    SRow(Icons.Rounded.Album, "Albums sans fondu", "Enchaînement continu entre deux titres d'un même album (live, mixes)",
                        onClick = { s.setCrossfadeKeepAlbums(!keepAlbums) }) {
                        Switch(checked = keepAlbums, onCheckedChange = { s.setCrossfadeKeepAlbums(it) })
                    }
                }
                SRow(Icons.Rounded.VolumeUp, "Volume uniforme", "ReplayGain si le fichier en contient, sinon compression douce",
                    onClick = { s.setNormalize(!normalize) }) {
                    Switch(checked = normalize, onCheckedChange = { s.setNormalize(it) })
                }
            }
        }
        item {
            Group("Paroles") {
                SRow(
                    Icons.Rounded.Lyrics,
                    if (lyricsFolder == null) "Choisir mon dossier de paroles (.lrc)" else "Dossier de paroles",
                    if (lyricsFolder == null) "Les paroles intégrées aux MP3 sont lues automatiquement"
                    else "${lyricsCount ?: "…"} fichiers .lrc trouvés · toucher pour changer",
                    onClick = { pickLyricsFolder.launch(null) },
                )
                if (lyricsFolder != null) SRow(Icons.Rounded.FolderOff, "Ne plus utiliser ce dossier", onClick = {
                    s.setLyricsFolder(null); lyricsRepo.reset()
                })
            }
        }
        item {
            Group("Statistiques") {
                Text("Objectif hebdomadaire : $goal h", style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(start = 16.dp, top = 14.dp))
                Slider(value = goal.toFloat(), onValueChange = { s.setWeeklyGoal(kotlin.math.round(it).toInt()) }, valueRange = 1f..40f, steps = 38, modifier = Modifier.padding(horizontal = 16.dp))
                SRow(Icons.Rounded.History, "Historique d'écoute", onClick = { app.open(Screen.History) })
                SRow(Icons.Rounded.DeleteSweep, "Effacer l'historique", danger = true, onClick = { clear = true })
            }
        }
        item {
            Group("Sauvegarde") {
                SRow(Icons.Rounded.Upload, "Exporter mes données", "Playlists, titres likés et statistiques", onClick = { export.launch("sound-sauvegarde-${LocalDate.now()}.json") })
                SRow(Icons.Rounded.Download, "Importer une sauvegarde", onClick = { import.launch(arrayOf("application/json", "*/*")) })
            }
        }
        item {
            Text("${stringResource(R.string.app_name)} ${BuildConfig.VERSION_NAME} · 100 % local, sans pub, sans compte.", style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(20.dp))
        }
    }
    if (clear) ConfirmDialog("Effacer l'historique ?", "Toutes tes statistiques d'écoute seront supprimées définitivement.", "Effacer", { clear = false }) {
        app.repo.clearHistory(); app.toast("Historique effacé")
    }
}

@Composable
fun EqualizerScreen(pad: PaddingValues) {
    val app = LocalApp.current
    val st by app.effects.state.collectAsState()
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = pad.calculateBottomPadding() + 32.dp)) {
        item { TopBar("Égaliseur", onBack = { app.back() }) { Switch(checked = st.enabled, onCheckedChange = { app.effects.setEnabled(it) }); Spacer(Modifier.width(12.dp)) } }
        if (!st.available) {
            item { EmptyState(Icons.Rounded.GraphicEq, "Égaliseur en attente", "Lance une chanson : l'égaliseur s'active dès que la lecture démarre.") }
            return@LazyColumn
        }
        item {
            LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                itemsIndexed(st.presets) { i, name -> Pill(name, st.preset == i, { app.effects.usePreset(i) }) }
            }
        }
        item {
            Panel(Modifier.padding(top = 16.dp)) {
                Row(Modifier.fillMaxWidth().height(260.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
                    val span = (st.max - st.min).coerceAtLeast(1)
                    st.bands.forEachIndexed { i, b ->
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text("${if (b.level > 0) "+" else ""}${b.level / 100}", style = MaterialTheme.typography.labelSmall)
                            VerticalSlider((b.level - st.min).toFloat() / span, { f -> app.effects.setBand(i, (st.min + f * span).toInt()) },
                                Modifier.weight(1f), enabled = st.enabled, center = (-st.min).toFloat() / span)
                            Text(if (b.centerHz >= 1000) "${b.centerHz / 1000}k" else "${b.centerHz}", style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }
        if (st.bassSupported) item {
            Panel(Modifier.padding(top = 12.dp)) {
                Text("Basses", style = MaterialTheme.typography.titleSmall)
                Slider(value = st.bass.toFloat(), onValueChange = { app.effects.setBass(it.toInt()) }, valueRange = 0f..1000f, enabled = st.enabled)
            }
        }
        if (st.virtSupported) item {
            Panel(Modifier.padding(top = 12.dp)) {
                Text("Spatialisation", style = MaterialTheme.typography.titleSmall)
                Slider(value = st.virt.toFloat(), onValueChange = { app.effects.setVirt(it.toInt()) }, valueRange = 0f..1000f, enabled = st.enabled)
            }
        }
        item { TextButton(onClick = { app.effects.reset() }, modifier = Modifier.padding(16.dp)) { Text("Réinitialiser") } }
    }
}
