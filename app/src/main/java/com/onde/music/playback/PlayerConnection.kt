package com.onde.music.playback

import android.content.ComponentName
import android.net.Uri
import android.os.Bundle
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.ListenableFuture
import com.onde.music.OndeApp
import com.onde.music.data.Song
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.random.Random

data class QueueEntry(val index: Int, val mediaId: String, val title: String, val artist: String, val uri: Uri?)

data class PlayerState(
    val connected: Boolean = false,
    val hasItem: Boolean = false,
    val mediaId: String = "",
    val songId: Long = -1L,
    val title: String = "",
    val artist: String = "",
    val album: String = "",
    val artUri: Uri? = null,
    val isPlaying: Boolean = false,
    val duration: Long = 0L,
    val repeatMode: Int = Player.REPEAT_MODE_OFF,
    val shuffle: Boolean = false,
    val queue: List<QueueEntry> = emptyList(),
    val currentIndex: Int = -1,
    val speed: Float = 1f,
)

/** Pont entre l'interface et le service de lecture (MediaController). */
class PlayerConnection(private val app: OndeApp) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val prefs get() = app.settings.prefs

    val state = MutableStateFlow(PlayerState())
    val position = MutableStateFlow(0L)
    val sleepEnd = MutableStateFlow<Long?>(null)
    val sleepEndOfTrack = MutableStateFlow(false)
    val source = MutableStateFlow(prefs.getString("q_source", "") ?: "")

    private var controller: MediaController? = null
    private var future: ListenableFuture<MediaController>? = null
    private val pending = mutableListOf<(MediaController) -> Unit>()
    private var shuffle = prefs.getBoolean("q_shuffle", false)
    private var original: List<String> = (prefs.getString("q_original", "") ?: "").split(',').filter { it.isNotBlank() }
    private var restored = false
    private var sleepJob: Job? = null
    private var ticker: Job? = null

    private val listener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) {
            val timeline = events.contains(Player.EVENT_TIMELINE_CHANGED)
            refresh(timeline)
            if (timeline || events.contains(Player.EVENT_MEDIA_ITEM_TRANSITION)) saveQueue()
            if (events.contains(Player.EVENT_IS_PLAYING_CHANGED) && !player.isPlaying) savePosition()
        }

        // « Fin du titre » : le service met ExoPlayer en pause exactement à la fin du morceau.
        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
            if (!playWhenReady && reason == Player.PLAY_WHEN_READY_CHANGE_REASON_END_OF_MEDIA_ITEM) sleepEndOfTrack.value = false
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            if (playbackState == Player.STATE_ENDED && sleepEndOfTrack.value) {
                sleepEndOfTrack.value = false
                sendPauseAtEnd(false)
            }
        }
    }

    fun connect() {
        if (controller != null || future != null) return
        val token = SessionToken(app, ComponentName(app, PlaybackService::class.java))
        val f = MediaController.Builder(app, token)
            .setListener(object : MediaController.Listener {
                override fun onDisconnected(controller: MediaController) {
                    this@PlayerConnection.controller = null
                    future = null
                    state.value = state.value.copy(connected = false, isPlaying = false)
                }
            })
            .buildAsync()
        future = f
        f.addListener({
            val c = runCatching { f.get() }.getOrNull()
            if (c == null) { future = null; return@addListener }
            controller = c
            c.addListener(listener)
            val todo = pending.toList()
            pending.clear()
            todo.forEach { it(c) }
            refresh(true)
            tryRestore()
        }, ContextCompat.getMainExecutor(app))

        if (ticker == null) ticker = scope.launch {
            var n = 0
            while (isActive) {
                val c = controller
                if (c != null) {
                    position.value = c.currentPosition
                    if (c.isPlaying && ++n % 20 == 0) savePosition()
                }
                delay(250)
            }
        }
    }

    private fun exec(block: (MediaController) -> Unit) {
        val c = controller
        if (c != null && c.isConnected) block(c) else {
            pending += block
            connect()
        }
    }

    private fun refresh(full: Boolean) {
        val c = controller ?: return
        val item = c.currentMediaItem
        val md: MediaMetadata = c.mediaMetadata
        val queue = if (full || state.value.queue.size != c.mediaItemCount) (0 until c.mediaItemCount).map { i ->
            val it = c.getMediaItemAt(i)
            QueueEntry(i, it.mediaId, it.mediaMetadata.title?.toString() ?: "", it.mediaMetadata.artist?.toString() ?: "",
                it.requestMetadata.mediaUri ?: it.localConfiguration?.uri)
        } else state.value.queue
        state.value = PlayerState(
            connected = true,
            hasItem = item != null,
            mediaId = item?.mediaId ?: "",
            songId = item?.mediaId?.toLongOrNull() ?: -1L,
            title = (item?.mediaMetadata?.title ?: md.title)?.toString() ?: "",
            artist = (item?.mediaMetadata?.artist ?: md.artist)?.toString() ?: "",
            album = (item?.mediaMetadata?.albumTitle ?: md.albumTitle)?.toString() ?: "",
            artUri = item?.requestMetadata?.mediaUri ?: item?.localConfiguration?.uri,
            isPlaying = c.isPlaying,
            duration = c.duration.coerceAtLeast(0L),
            repeatMode = c.repeatMode,
            shuffle = shuffle,
            queue = queue,
            currentIndex = c.currentMediaItemIndex,
            speed = c.playbackParameters.speed,
        )
        position.value = c.currentPosition
    }

    // ---------- Persistance de la file ----------

    private fun saveQueue() {
        val c = controller ?: return
        val ids = (0 until c.mediaItemCount).joinToString(",") { c.getMediaItemAt(it).mediaId }
        prefs.edit {
            putString("q_ids", ids)
            putInt("q_index", c.currentMediaItemIndex)
            putLong("q_pos", c.currentPosition)
            putBoolean("q_shuffle", shuffle)
            putString("q_original", original.joinToString(","))
            putString("q_source", source.value)
        }
    }

    private fun savePosition() {
        val c = controller ?: return
        prefs.edit { putLong("q_pos", c.currentPosition); putInt("q_index", c.currentMediaItemIndex) }
    }

    fun tryRestore() {
        if (restored) return
        val c = controller ?: return
        val lib = app.repo.library.value
        if (lib.songs.isEmpty()) return
        restored = true
        if (c.mediaItemCount > 0) return
        val saved = restoreSavedPlayback(prefs, lib)
        if (saved.songs.isEmpty()) return
        c.setMediaItems(saved.songs.map { it.toMediaItem() }, saved.index, saved.positionMs)
        c.prepare()
    }

    private fun itemFor(id: String, fallback: Map<String, MediaItem>): MediaItem? =
        id.toLongOrNull()?.let { app.repo.library.value.byId[it] }?.toMediaItem() ?: fallback[id]

    // ---------- Commandes ----------

    /** [start] < 0 avec shuffle = départ aléatoire. [shuffled] null = garde le mode actuel. */
    fun play(songs: List<Song>, start: Int = 0, shuffled: Boolean? = null, source: String = "") {
        if (songs.isEmpty()) return
        val sh = shuffled ?: shuffle
        val items = songs.map { it.toMediaItem() }
        original = items.map { it.mediaId }
        shuffle = sh
        val list: List<MediaItem>
        val idx: Int
        if (sh) {
            val s = if (start !in items.indices) Random.nextInt(items.size) else start
            list = listOf(items[s]) + items.filterIndexed { i, _ -> i != s }.shuffled()
            idx = 0
        } else {
            list = items
            idx = start.coerceIn(0, items.lastIndex)
        }
        this.source.value = source
        exec { c ->
            c.setMediaItems(list, idx, 0L)
            c.prepare()
            c.play()
        }
    }

    fun playExternal(uri: Uri, title: String) {
        val item = MediaItem.Builder()
            .setMediaId("ext:$uri")
            .setUri(uri)
            .setRequestMetadata(MediaItem.RequestMetadata.Builder().setMediaUri(uri).build())
            .setMediaMetadata(MediaMetadata.Builder().setTitle(title).setArtist("Fichier externe").setArtworkUri(uri).build())
            .build()
        shuffle = false
        original = listOf(item.mediaId)
        source.value = "Fichier ouvert"
        exec { c -> c.setMediaItem(item); c.prepare(); c.play() }
    }

    fun playNext(songs: List<Song>) {
        if (songs.isEmpty()) return
        exec { c ->
            if (c.mediaItemCount == 0) { play(songs, 0, false); return@exec }
            val items = songs.map { it.toMediaItem() }
            val at = c.currentMediaItemIndex + 1
            val ended = c.playbackState == Player.STATE_ENDED
            c.addMediaItems(at, items)
            if (ended) { c.seekToDefaultPosition(at); c.prepare() }
            if (shuffle) {
                val pos = original.indexOf(c.currentMediaItem?.mediaId)
                original = original.toMutableList().apply { addAll(if (pos >= 0) pos + 1 else size, items.map { it.mediaId }) }
            }
        }
    }

    fun addToQueue(songs: List<Song>) {
        if (songs.isEmpty()) return
        exec { c ->
            if (c.mediaItemCount == 0) { play(songs, 0, false); return@exec }
            val items = songs.map { it.toMediaItem() }
            val ended = c.playbackState == Player.STATE_ENDED
            val at = c.mediaItemCount
            c.addMediaItems(items)
            if (ended) { c.seekToDefaultPosition(at); c.prepare() }
            if (shuffle) original = original + items.map { it.mediaId }
        }
    }

    fun togglePlay() = exec { c ->
        if (c.isPlaying) c.pause() else {
            if (c.playbackState == Player.STATE_IDLE) c.prepare()
            if (c.playbackState == Player.STATE_ENDED || (c.duration > 0L && c.currentPosition >= c.duration)) {
                // Des titres ajoutés après la fin de la file sont joués en priorité.
                val next = c.currentMediaItemIndex + 1
                c.seekToDefaultPosition(if (next < c.mediaItemCount) next else 0)
            }
            c.play()
        }
    }

    fun next() = exec { it.seekToNext() }
    fun prev() = exec { it.seekToPrevious() }
    fun previousTrack() = exec { it.seekToPreviousMediaItem() }
    fun seekTo(ms: Long) = exec { it.seekTo(ms) }
    fun skipTo(index: Int) = exec { c ->
        if (index in 0 until c.mediaItemCount) { c.seekToDefaultPosition(index); c.play() }
    }

    fun cycleRepeat() = exec { c ->
        c.repeatMode = when (c.repeatMode) {
            Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
            Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
            else -> Player.REPEAT_MODE_OFF
        }
    }

    fun setSpeed(speed: Float) = exec { it.setPlaybackSpeed(speed) }

    fun removeAt(index: Int) = exec { c ->
        if (index !in 0 until c.mediaItemCount) return@exec
        val id = c.getMediaItemAt(index).mediaId
        c.removeMediaItem(index)
        if (shuffle) original = original.toMutableList().apply { remove(id) }
    }

    fun move(from: Int, to: Int) = exec { c ->
        if (from in 0 until c.mediaItemCount && to in 0 until c.mediaItemCount) c.moveMediaItem(from, to)
    }

    fun clearUpcoming() = exec { c ->
        val cur = c.currentMediaItemIndex
        if (cur + 1 < c.mediaItemCount) c.removeMediaItems(cur + 1, c.mediaItemCount)
        original = (0 until c.mediaItemCount).map { c.getMediaItemAt(it).mediaId }
    }

    fun toggleShuffle() = exec { c ->
        val count = c.mediaItemCount
        if (count <= 1) {
            if (!shuffle) original = (0 until count).map { c.getMediaItemAt(it).mediaId }
            shuffle = !shuffle
            refresh(false); saveQueue()
            return@exec
        }
        val all = (0 until count).map { c.getMediaItemAt(it) }
        val byId = all.associateBy { it.mediaId }
        val cur = c.currentMediaItemIndex
        val curId = c.currentMediaItem?.mediaId
        if (!shuffle) {
            original = all.map { it.mediaId }
            val others = all.filterIndexed { i, _ -> i != cur }.shuffled()
                .map { itemFor(it.mediaId, byId) ?: it }
            if (cur + 1 < count) c.removeMediaItems(cur + 1, count)
            if (cur > 0) c.removeMediaItems(0, cur)
            c.addMediaItems(others)
            shuffle = true
        } else {
            val pos = original.indexOf(curId)
            if (pos >= 0) {
                val before = original.subList(0, pos).mapNotNull { itemFor(it, byId) }
                val after = original.subList(pos + 1, original.size).mapNotNull { itemFor(it, byId) }
                if (cur + 1 < count) c.removeMediaItems(cur + 1, count)
                if (cur > 0) c.removeMediaItems(0, cur)
                if (before.isNotEmpty()) c.addMediaItems(0, before)
                if (after.isNotEmpty()) c.addMediaItems(after)
            }
            shuffle = false
        }
        refresh(true)
        saveQueue()
    }

    // ---------- Minuteur de veille ----------

    fun setSleep(minutes: Int) {
        cancelSleep()
        val end = System.currentTimeMillis() + minutes * 60_000L
        sleepEnd.value = end
        sleepJob = scope.launch {
            val fade = 12_000L
            // Horloge murale : reste juste même si le téléphone s'est mis en veille profonde.
            while (true) {
                val left = end - System.currentTimeMillis()
                if (left <= fade) break
                delay(minOf(left - fade, 1_000L))
            }
            val steps = 24
            for (i in steps downTo 1) {
                controller?.volume = i / steps.toFloat()
                delay(fade / steps)
            }
            controller?.pause()
            controller?.volume = 1f
            sleepEnd.value = null
        }
    }

    fun sleepAfterTrack() {
        cancelSleep()
        sleepEndOfTrack.value = true
        sendPauseAtEnd(true)
    }

    fun cancelSleep() {
        sleepJob?.cancel()
        sleepJob = null
        controller?.volume = 1f
        sleepEnd.value = null
        if (sleepEndOfTrack.value) sendPauseAtEnd(false)
        sleepEndOfTrack.value = false
    }

    private fun sendPauseAtEnd(on: Boolean) = exec { c ->
        c.sendCustomCommand(OndeCommands.pauseAtEnd, Bundle().apply { putBoolean(OndeCommands.ARG_ON, on) })
    }

    /** Libère la connexion au service (appelé quand l'appli est fermée sans lecture en cours). */
    fun release() {
        runCatching { savePosition() }
        controller?.removeListener(listener)
        future?.let { MediaController.releaseFuture(it) }
        controller = null
        future = null
        restored = false
        state.value = state.value.copy(connected = false)
    }
}
