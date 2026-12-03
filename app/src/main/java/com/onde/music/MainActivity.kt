package com.onde.music

import android.content.Intent
import android.os.Build
import android.os.Bundle
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.ui.platform.LocalContext
import com.onde.music.data.DYNAMIC_ACCENT
import android.net.Uri
import android.app.SearchManager
import android.provider.MediaStore
import android.provider.OpenableColumns
import com.onde.music.data.searchSongs
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import com.onde.music.ui.AppRoot
import com.onde.music.ui.theme.Accents
import com.onde.music.ui.theme.OndeTheme

class MainActivity : ComponentActivity() {
    private val app get() = application as OndeApp

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
        )
        app.player.connect()
        if (savedInstanceState == null) handleIntent(intent)
        setContent {
            val accent by app.settings.accent.collectAsState()
            val ctx = LocalContext.current
            val color = if (accent == DYNAMIC_ACCENT && Build.VERSION.SDK_INT >= 31) dynamicDarkColorScheme(ctx).primary
            else Accents.getOrElse(accent) { Accents[0] }.color
            OndeTheme(color) {
                AppRoot(app.ui)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(intent: Intent?) {
        if (intent?.action == MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH) {
            playFromSearch(intent.getStringExtra(SearchManager.QUERY))
            return
        }
        if (intent?.action != Intent.ACTION_VIEW) return
        val uri = intent.data ?: return
        val name = runCatching {
            contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
                if (it.moveToFirst()) it.getString(0) else null
            }
        }.getOrNull() ?: uri.lastPathSegment ?: "Fichier audio"
        val persistable = intent.flags and Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION != 0
        if (uri.scheme == "content" && persistable &&
            runCatching { contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }.isSuccess
        ) {
            play(uri, name)
            return
        }
        // L'autorisation temporaire du gestionnaire de fichiers peut être révoquée : on copie le fichier en cache.
        lifecycleScope.launch {
            val local = withContext(Dispatchers.IO) {
                runCatching {
                    val dir = File(cacheDir, "ouverts").apply { mkdirs(); listFiles()?.forEach { it.delete() } }
                    val out = File(dir, name.replace('/', '_'))
                    contentResolver.openInputStream(uri)!!.use { input -> out.outputStream().use { input.copyTo(it) } }
                    Uri.fromFile(out)
                }.getOrNull()
            }
            play(local ?: uri, name)
        }
    }

    /** Assistant Google / Gemini : « mets Nova sur Sound ». Requête vide : lecture aléatoire. */
    private fun playFromSearch(query: String?) {
        lifecycleScope.launch {
            val lib = withTimeoutOrNull(15_000) { app.repo.library.first { it.songs.isNotEmpty() } } ?: return@launch
            val songs = searchSongs(lib, query)
            if (songs.isEmpty()) { app.ui.toast("Aucun titre trouvé pour « $query »"); return@launch }
            app.player.play(songs, if (query.isNullOrBlank()) -1 else 0, query.isNullOrBlank(), if (query.isNullOrBlank()) "Toute ta musique" else "Recherche · $query")
            app.ui.nowPlaying = true
        }
    }

    private fun play(uri: Uri, name: String) {
        app.player.playExternal(uri, name.substringBeforeLast('.'))
        app.ui.nowPlaying = true
    }

    override fun onDestroy() {
        // Appli fermée sans musique en cours : on libère le service (et sa notification).
        if (isFinishing && !app.player.state.value.isPlaying) app.player.release()
        super.onDestroy()
    }
}
