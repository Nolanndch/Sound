package com.onde.music.playback

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.MediaStore
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.util.BitmapLoader
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSourceBitmapLoader
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.CacheBitmapLoader
import androidx.media3.session.CommandButton
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.MediaNotification
import androidx.media3.session.MediaSession
import androidx.media3.session.LibraryResult
import androidx.media3.session.MediaLibraryService
import androidx.media3.session.MediaLibraryService.LibraryParams
import androidx.media3.session.MediaLibraryService.MediaLibrarySession
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionResult
import com.google.common.collect.ImmutableList
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.MoreExecutors
import com.google.common.util.concurrent.SettableFuture
import com.onde.music.MainActivity
import com.onde.music.OndeApp
import com.onde.music.R
import com.onde.music.data.Library
import com.onde.music.data.MediaScanner
import com.onde.music.data.OndeDb
import com.onde.music.data.Song
import com.onde.music.data.decodeArtwork
import com.onde.music.data.searchSongs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import com.onde.music.ui.hasAudioPermission
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.Callable
import java.util.concurrent.Executors

/** Commandes personnalisées échangées entre l'interface et le service. */
object OndeCommands {
    const val LIKE = "onde.LIKE"
    const val PAUSE_AT_END = "onde.PAUSE_AT_END"
    const val ARG_ON = "on"
    val like = SessionCommand(LIKE, Bundle.EMPTY)
    val pauseAtEnd = SessionCommand(PAUSE_AT_END, Bundle.EMPTY)
}

fun Song.toMediaItem(): MediaItem = MediaItem.Builder()
    .setMediaId(id.toString())
    .setUri(uri)
    .setRequestMetadata(MediaItem.RequestMetadata.Builder().setMediaUri(uri).build())
    .setMediaMetadata(
        MediaMetadata.Builder()
            .setTitle(title)
            .setArtist(artist)
            .setAlbumTitle(album)
            .setAlbumArtist(artist)
            .setGenre(genre.ifBlank { null })
            .setDurationMs(duration.takeIf { it > 0 })
            // Pochette servie par ArtProvider : notification, écran de verrouillage, îlot HyperOS, Android Auto.
            .setArtworkUri(ArtProvider.uriFor(id))
            .setIsPlayable(true)
            .setIsBrowsable(false)
            .build()
    )
    .build()

@OptIn(UnstableApi::class)
class PlaybackService : MediaLibraryService() {
    private var session: MediaLibrarySession? = null
    private var tracker: ListeningTracker? = null
    private lateinit var player: ExoPlayer
    private lateinit var crossfader: Crossfader
    private val browser by lazy { AutoBrowser(app) }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val io = Executors.newSingleThreadExecutor()
    private val app get() = application as OndeApp

    override fun onCreate() {
        super.onCreate()
        val app = app
        player = ExoPlayer.Builder(this)
            .setAudioAttributes(
                AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build(),
                true,
            )
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_LOCAL)
            .build()

        player.addListener(object : Player.Listener {
            override fun onAudioSessionIdChanged(audioSessionId: Int) { app.effects.attach(audioSessionId) }

            // L'aléatoire d'Onde réordonne la file. Si un autre contrôleur (voiture, montre, Bluetooth)
            // active le mode aléatoire d'ExoPlayer, on le convertit pour éviter un double mélange.
            override fun onShuffleModeEnabledChanged(shuffleModeEnabled: Boolean) {
                if (shuffleModeEnabled) {
                    player.shuffleModeEnabled = false
                    app.player.toggleShuffle()
                }
            }

            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                if (reason == Player.PLAY_WHEN_READY_CHANGE_REASON_END_OF_MEDIA_ITEM) player.pauseAtEndOfMediaItems = false
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_ENDED) player.pauseAtEndOfMediaItems = false
            }

            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                refreshButtons()
                if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_SEEK) crossfader.onUserSkip()
            }

            // Volume uniforme : applique le ReplayGain du titre s'il est présent dans ses tags.
            override fun onTracksChanged(tracks: androidx.media3.common.Tracks) {
                app.effects.setTrackGain(replayGainDb(tracks))
            }

            // La file et la position sont sauvegardées ici (et pas seulement par l'interface) : ainsi la reprise
            // reste exacte même quand Onde a été relancé par un casque, une montre ou Gemini, sans écran ouvert.
            override fun onEvents(player: Player, events: Player.Events) {
                if (player.mediaItemCount == 0) return
                when {
                    events.contains(Player.EVENT_TIMELINE_CHANGED) -> saveQueueState(full = true)
                    events.containsAny(
                        Player.EVENT_MEDIA_ITEM_TRANSITION, Player.EVENT_IS_PLAYING_CHANGED, Player.EVENT_POSITION_DISCONTINUITY,
                    ) -> saveQueueState(full = false)
                }
            }
        })
        handler.postDelayed(saveTick, 5_000)
        app.effects.attach(player.audioSessionId)
        crossfader = Crossfader(this, player, app.settings).also { it.start() }
        scope.launch { app.settings.normalize.collect { app.effects.setNormalize(it) } }
        scope.launch { app.settings.skipSilence.collect { player.skipSilenceEnabled = it } }
        scope.launch { app.repo.favorites.collect { refreshButtons() } }

        val open = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        session = MediaLibrarySession.Builder(this, player, Callback())
            .setSessionActivity(open)
            .setBitmapLoader(CacheBitmapLoader(ArtBitmapLoader(this)))
            .setMediaButtonPreferences(buttons(false))
            .build()

        setMediaNotificationProvider(
            IslandNotificationProvider(
                DefaultMediaNotificationProvider.Builder(this).build().also { it.setSmallIcon(R.drawable.ic_notification) }
            )
        )
        tracker = ListeningTracker(app.db, player) { app.repo.notifyStatsChanged() }
        // Prépare la bibliothèque dès que le service démarre (même lancé par un casque ou par Gemini).
        if (hasAudioPermission(this)) app.repo.start()
    }

    private val handler = Handler(Looper.getMainLooper())
    private val saveTick = object : Runnable {
        override fun run() {
            if (player.isPlaying) saveQueueState(full = false)
            handler.postDelayed(this, 5_000)
        }
    }

    private fun saveQueueState(full: Boolean) {
        if (player.mediaItemCount == 0) return
        val e = app.settings.prefs.edit()
        if (full) e.putString("q_ids", (0 until player.mediaItemCount).joinToString(",") { player.getMediaItemAt(it).mediaId })
        e.putInt("q_index", player.currentMediaItemIndex)
        e.putLong("q_pos", player.currentPosition)
        e.apply()
    }

    private fun currentLiked(): Boolean {
        val id = if (::player.isInitialized) player.currentMediaItem?.mediaId?.toLongOrNull() else null
        return id != null && app.repo.favorites.value.containsKey(id)
    }

    private fun buttons(liked: Boolean): ImmutableList<CommandButton> = ImmutableList.of(
        CommandButton.Builder(if (liked) CommandButton.ICON_HEART_FILLED else CommandButton.ICON_HEART_UNFILLED)
            .setDisplayName(if (liked) "Retirer des titres likés" else "J'aime")
            .setSessionCommand(OndeCommands.like)
            .build()
    )

    private fun refreshButtons() {
        session?.setMediaButtonPreferences(buttons(currentLiked()))
    }

    private inner class Callback : MediaLibrarySession.Callback {
        // Racine de navigation (Android Auto, Bluetooth). La reprise depuis les réglages rapides du Pixel
        // (racine « récente ») est gérée par Media3, qui appelle onPlaybackResumption.
        override fun onGetLibraryRoot(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            params: LibraryParams?,
        ): ListenableFuture<LibraryResult<MediaItem>> =
            Futures.immediateFuture(LibraryResult.ofItem(this@PlaybackService.browser.root(), this@PlaybackService.browser.rootParams()))

        override fun onGetChildren(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            parentId: String,
            page: Int,
            pageSize: Int,
            params: LibraryParams?,
        ): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> = future {
            val all = this@PlaybackService.browser.children(parentId, awaitLibrary())
            LibraryResult.ofItemList(paged(all, page, pageSize), params)
        }

        override fun onGetItem(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            mediaId: String,
        ): ListenableFuture<LibraryResult<MediaItem>> = future {
            this@PlaybackService.browser.item(mediaId, awaitLibrary())?.let { LibraryResult.ofItem(it, null) }
                ?: LibraryResult.ofError(LibraryResult.RESULT_ERROR_BAD_VALUE)
        }

        // Recherche vocale en voiture (« Ok Google, mets Nova sur Sound » dans Android Auto).
        override fun onSearch(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            query: String,
            params: LibraryParams?,
        ): ListenableFuture<LibraryResult<Void>> = future {
            val n = searchSongs(awaitLibrary(), query).size
            session.notifySearchResultChanged(browser, query, n, params)
            LibraryResult.ofVoid(params)
        }

        override fun onGetSearchResult(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            query: String,
            page: Int,
            pageSize: Int,
            params: LibraryParams?,
        ): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> = future {
            val all = this@PlaybackService.browser.children("search:$query", awaitLibrary())
            LibraryResult.ofItemList(paged(all, page, pageSize), params)
        }

        // Un titre choisi dans un dossier (voiture, montre) lance tout le dossier à partir de ce titre.
        override fun onSetMediaItems(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            mediaItems: MutableList<MediaItem>,
            startIndex: Int,
            startPositionMs: Long,
        ): ListenableFuture<MediaSession.MediaItemsWithStartPosition> {
            val single = mediaItems.singleOrNull()?.mediaId
            if (single != null && single.contains('@')) return future {
                val expanded = this@PlaybackService.browser.expand(single, awaitLibrary())
                if (expanded != null) MediaSession.MediaItemsWithStartPosition(expanded.first, expanded.second, 0L)
                else MediaSession.MediaItemsWithStartPosition(resolveItems(awaitLibrary(), mediaItems), 0, 0L)
            }
            return Futures.transform(
                onAddMediaItems(mediaSession, controller, mediaItems),
                { items -> MediaSession.MediaItemsWithStartPosition(items, startIndex, startPositionMs) },
                MoreExecutors.directExecutor(),
            )
        }

        override fun onConnect(session: MediaSession, controller: MediaSession.ControllerInfo): MediaSession.ConnectionResult {
            val commands = MediaSession.ConnectionResult.DEFAULT_SESSION_AND_LIBRARY_COMMANDS.buildUpon()
                .add(OndeCommands.like)
                .add(OndeCommands.pauseAtEnd)
                .build()
            return MediaSession.ConnectionResult.AcceptedResultBuilder(session)
                .setAvailableSessionCommands(commands)
                .setMediaButtonPreferences(buttons(currentLiked()))
                .build()
        }

        override fun onCustomCommand(
            session: MediaSession,
            controller: MediaSession.ControllerInfo,
            customCommand: SessionCommand,
            args: Bundle,
        ): ListenableFuture<SessionResult> {
            when (customCommand.customAction) {
                OndeCommands.LIKE -> player.currentMediaItem?.mediaId?.toLongOrNull()?.let {
                    app.repo.toggleFavorite(it)
                    refreshButtons()
                }
                OndeCommands.PAUSE_AT_END -> player.pauseAtEndOfMediaItems = args.getBoolean(OndeCommands.ARG_ON, false)
                else -> return Futures.immediateFuture(SessionResult(SessionResult.RESULT_ERROR_NOT_SUPPORTED))
            }
            return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
        }

        override fun onAddMediaItems(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            mediaItems: MutableList<MediaItem>,
        ): ListenableFuture<MutableList<MediaItem>> {
            // Demandes venues de Gemini / Assistant, d'une voiture ou du Bluetooth : si l'appli vient d'être
            // lancée par la commande, on attend que la bibliothèque soit chargée avant de chercher.
            val needsLibrary = mediaItems.any { it.localConfiguration == null && it.requestMetadata.mediaUri == null }
            if (!needsLibrary) return Futures.immediateFuture(resolveItems(app.repo.library.value, mediaItems))
            return Futures.transform(libraryFuture(), { lib -> resolveItems(lib, mediaItems) }, MoreExecutors.directExecutor())
        }

        private fun resolveItems(lib: Library, mediaItems: List<MediaItem>): MutableList<MediaItem> {
            return mediaItems.flatMap { item ->
                val uri = item.requestMetadata.mediaUri
                val query = item.requestMetadata.searchQuery
                when {
                    item.localConfiguration != null -> listOf(item)
                    uri != null -> listOf(item.buildUpon().setUri(uri).build())
                    item.mediaId.substringBefore('@').toLongOrNull()?.let { lib.byId[it] } != null ->
                        listOf(lib.byId.getValue(item.mediaId.substringBefore('@').toLong()).toMediaItem())
                    query != null -> search(lib, query).map { it.toMediaItem() }
                    else -> emptyList() // élément sans source : ignoré plutôt que de faire planter ExoPlayer
                }
            }.toMutableList()
        }

        /** Relance après que l'appli a été tuée (bouton lecture d'un casque Bluetooth, etc.). */
        override fun onPlaybackResumption(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
        ): ListenableFuture<MediaSession.MediaItemsWithStartPosition> {
            val future = SettableFuture.create<MediaSession.MediaItemsWithStartPosition>()
            io.execute {
                try {
                    val prefs = app.settings.prefs
                    val lib = app.repo.library.value.takeIf { it.songs.isNotEmpty() } ?: Library.build(
                        MediaScanner.scan(this@PlaybackService, app.settings.minDuration.value, app.settings.hideVoice.value, app.settings.excluded.value)
                    )
                    val saved = restoreSavedPlayback(prefs, lib)
                    val songs = saved.songs.ifEmpty { lib.songs.shuffled().take(200) }
                    val items = songs.map { it.toMediaItem() }
                    if (items.isEmpty()) throw IOException("bibliothèque vide")
                    future.set(MediaSession.MediaItemsWithStartPosition(items, saved.index, saved.positionMs))
                } catch (t: Throwable) {
                    future.setException(t)
                }
            }
            return future
        }
    }

    /** Bibliothèque prête ; la charge si le service a été démarré sans l'interface (Gemini, Bluetooth, voiture). */
    private fun libraryFuture(): ListenableFuture<Library> {
        val now = app.repo.library.value
        if (now.songs.isNotEmpty()) return Futures.immediateFuture(now)
        val future = SettableFuture.create<Library>()
        scope.launch {
            if (hasAudioPermission(this@PlaybackService)) app.repo.start()
            val lib = withTimeoutOrNull(15_000) { app.repo.library.first { it.songs.isNotEmpty() } } ?: app.repo.library.value
            future.set(lib)
        }
        return future
    }

    private fun search(lib: Library, query: String): List<Song> = searchSongs(lib, query)

    private suspend fun awaitLibrary(): Library {
        val now = app.repo.library.value
        if (now.songs.isNotEmpty()) return now
        if (hasAudioPermission(this)) app.repo.start()
        return withTimeoutOrNull(15_000) { app.repo.library.first { it.songs.isNotEmpty() } } ?: app.repo.library.value
    }

    private fun <T> future(block: suspend () -> T): ListenableFuture<T> {
        val f = SettableFuture.create<T>()
        scope.launch { runCatching { block() }.onSuccess { f.set(it) }.onFailure { f.setException(it) } }
        return f
    }

    private fun <T> paged(all: List<T>, page: Int, pageSize: Int): List<T> {
        if (pageSize <= 0) return all
        val from = (page.toLong() * pageSize).coerceIn(0, all.size.toLong()).toInt()
        val to = (from.toLong() + pageSize).coerceAtMost(all.size.toLong()).toInt()
        return all.subList(from, to)
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaLibrarySession? = session


    override fun onTaskRemoved(rootIntent: Intent?) {
        if (!isPlaybackOngoing) pauseAllPlayersAndStopSelf()
    }

    override fun onDestroy() {
        handler.removeCallbacks(saveTick)
        if (::crossfader.isInitialized) crossfader.release()
        runCatching { saveQueueState(full = true) }
        tracker?.release()
        tracker = null
        scope.cancel()
        io.shutdown()
        app.effects.release()
        session?.run {
            player.release()
            release()
        }
        session = null
        super.onDestroy()
    }
}

/** Charge les pochettes depuis MediaStore (pour la notification, l'écran de verrouillage et l'îlot HyperOS). */
@OptIn(UnstableApi::class)
private class ArtBitmapLoader(private val ctx: Context) : BitmapLoader {
    private val exec = MoreExecutors.listeningDecorator(Executors.newSingleThreadExecutor())
    private val fallback = DataSourceBitmapLoader(ctx)

    override fun supportsMimeType(mimeType: String): Boolean = fallback.supportsMimeType(mimeType)

    override fun decodeBitmap(data: ByteArray): ListenableFuture<Bitmap> = fallback.decodeBitmap(data)

    override fun loadBitmap(uri: Uri): ListenableFuture<Bitmap> =
        if (uri.authority == ArtProvider.AUTHORITY) {
            exec.submit(Callable { ArtProvider.audioUri(uri)?.let { decodeArtwork(ctx, it, 512) } ?: throw IOException("pas de pochette") })
        } else if (uri.scheme == "content" && uri.authority == MediaStore.AUTHORITY || uri.scheme == "file") {
            exec.submit(Callable { decodeArtwork(ctx, uri, 512) ?: throw IOException("pas de pochette") })
        } else fallback.loadBitmap(uri)
}

/**
 * Notification média standard (MediaStyle + session) : HyperOS l'affiche automatiquement dans l'îlot (Hyper Island).
 * On y ajoute les données de « glisser pour partager » depuis l'îlot (clé Xiaomi `miui.focus.param.media`).
 */
@OptIn(UnstableApi::class)
private class IslandNotificationProvider(private val delegate: DefaultMediaNotificationProvider) : MediaNotification.Provider {
    override fun createNotification(
        mediaSession: MediaSession,
        mediaButtonPreferences: ImmutableList<CommandButton>,
        actionFactory: MediaNotification.ActionFactory,
        onNotificationChangedCallback: MediaNotification.Provider.Callback,
    ): MediaNotification {
        val wrapped = MediaNotification.Provider.Callback { n ->
            decorate(mediaSession, n)
            onNotificationChangedCallback.onNotificationChanged(n)
        }
        return delegate.createNotification(mediaSession, mediaButtonPreferences, actionFactory, wrapped).also { decorate(mediaSession, it) }
    }

    override fun handleCustomCommand(session: MediaSession, action: String, extras: Bundle): Boolean =
        delegate.handleCustomCommand(session, action, extras)

    private fun decorate(session: MediaSession, n: MediaNotification) {
        runCatching {
            val md = session.player.mediaMetadata
            val title = md.title?.toString()?.takeIf { it.isNotBlank() } ?: return
            val artist = md.artist?.toString().orEmpty()
            val share = JSONObject()
                .put("title", title)
                .put("content", artist)
                .put("shareContent", if (artist.isBlank()) "♪ $title" else "♪ $title — $artist")
            val json = JSONObject().put("param_v2", JSONObject().put("param_island", JSONObject().put("shareData", share)))
            n.notification.extras.putString("miui.focus.param.media", json.toString())
        }
    }
}

/** Enregistre le temps réellement écouté pour chaque lecture (base des statistiques). */
class ListeningTracker(
    private val db: OndeDb,
    private val player: Player,
    private val onChanged: () -> Unit,
) : Player.Listener {
    private val handler = Handler(Looper.getMainLooper())
    private var open = false
    private var rowId = -1L
    private var rowMediaId: String? = null
    private var rowSongId = -1L
    private var rowTitle = ""
    private var rowArtist = ""
    private var rowAlbum = ""
    private var rowStart = 0L
    private var rowDuration = 0L
    private var listened = 0L
    private var lastStart = 0L

    private val tick = object : Runnable {
        override fun run() {
            if (player.isPlaying) { accumulate(); flush() }
            handler.postDelayed(this, 10_000)
        }
    }

    init {
        // Nettoie les écoutes fantômes (< 3 s) laissées par un arrêt brutal du processus.
        runCatching { db.deleteShortPlays() }
        player.addListener(this)
        handler.postDelayed(tick, 10_000)
        if (player.isPlaying) begin()
    }

    override fun onIsPlayingChanged(isPlaying: Boolean) {
        if (isPlaying) begin() else {
            accumulate()
            lastStart = 0L
            flush()
            onChanged()
        }
    }

    override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
        accumulate()
        finish()
        if (player.isPlaying) begin()
    }

    /** Un retour au début du même titre (bouton précédent, réécoute) compte comme une nouvelle écoute. */
    override fun onPositionDiscontinuity(oldPosition: Player.PositionInfo, newPosition: Player.PositionInfo, reason: Int) {
        if (reason == Player.DISCONTINUITY_REASON_SEEK && oldPosition.mediaItemIndex == newPosition.mediaItemIndex &&
            newPosition.positionMs < 2_000 && oldPosition.positionMs > 5_000
        ) {
            accumulate()
            finish()
            if (player.isPlaying) begin()
        }
    }

    override fun onPlaybackStateChanged(playbackState: Int) {
        if (playbackState == Player.STATE_ENDED) {
            accumulate()
            lastStart = 0L
            finish()
        }
    }

    private fun begin() {
        val item = player.currentMediaItem ?: return
        if (!open || rowMediaId != item.mediaId) {
            if (open) finish()
            val md = item.mediaMetadata
            open = true
            rowId = -1L
            rowMediaId = item.mediaId
            rowSongId = item.mediaId.toLongOrNull() ?: -1L
            rowTitle = md.title?.toString() ?: ""
            rowArtist = md.artist?.toString() ?: ""
            rowAlbum = md.albumTitle?.toString() ?: ""
            rowStart = System.currentTimeMillis()
            rowDuration = player.duration.takeIf { it > 0 } ?: 0L
            listened = 0L
        }
        lastStart = SystemClock.elapsedRealtime()
    }

    private fun accumulate() {
        if (lastStart > 0L) {
            val now = SystemClock.elapsedRealtime()
            listened += now - lastStart
            lastStart = now
        }
        if (open && player.currentMediaItem?.mediaId == rowMediaId) player.duration.takeIf { it > 0 }?.let { rowDuration = it }
    }

    /** La ligne n'est créée qu'après 3 s d'écoute : pas d'écoute fantôme en base. */
    private fun flush() {
        if (!open) return
        runCatching {
            if (rowId < 0) {
                if (listened >= 3_000) {
                    rowId = db.insertPlay(rowSongId, rowTitle, rowArtist, rowAlbum, rowStart, rowDuration)
                    db.updatePlay(rowId, listened, rowDuration)
                }
            } else db.updatePlay(rowId, listened, rowDuration)
        }
    }

    private fun finish() {
        if (open) {
            flush()
            if (rowId >= 0) onChanged()
        }
        open = false
        rowId = -1L
        rowMediaId = null
        listened = 0L
        lastStart = 0L
    }

    fun release() {
        accumulate()
        finish()
        handler.removeCallbacks(tick)
        player.removeListener(this)
    }
}
