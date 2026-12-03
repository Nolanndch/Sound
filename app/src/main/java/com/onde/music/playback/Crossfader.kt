package com.onde.music.playback

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.extractor.metadata.id3.TextInformationFrame
import com.onde.music.data.Settings
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Fondu enchaîné : quelques secondes avant la fin d'un titre, la fin est confiée à un second lecteur
 * qui baisse doucement pendant que le lecteur principal (celui de la session, vu par la notification,
 * l'îlot, Android Auto…) passe au titre suivant en montant. Courbe à puissance constante (sin/cos).
 */
@OptIn(UnstableApi::class)
class Crossfader(private val ctx: Context, private val main: ExoPlayer, private val settings: Settings) {
    private val handler = Handler(Looper.getMainLooper())
    private var fader: ExoPlayer? = null
    private var firedKey: String? = null
    private var fading = false
    private var fadeStart = 0L
    private var fadeMs = 1L

    private val tick = object : Runnable {
        override fun run() {
            runCatching { step() }
            handler.postDelayed(this, if (fading) 50 else 200)
        }
    }

    fun start() { handler.post(tick) }

    fun release() {
        handler.removeCallbacks(tick)
        endFade()
        fader?.release()
        fader = null
    }

    /** L'utilisateur change de titre pendant un fondu : on coupe proprement la fin de l'ancien. */
    fun onUserSkip() { if (fading && SystemClock.elapsedRealtime() - fadeStart > 300) endFade() }

    private fun step() {
        if (fading) { updateFade(); return }
        val secs = settings.crossfade.value
        if (secs <= 0 || !main.isPlaying || main.pauseAtEndOfMediaItems || main.repeatMode == Player.REPEAT_MODE_ONE) return
        val dur = main.duration
        if (dur == C.TIME_UNSET || dur <= 0) return
        val fade = (secs * 1000L).coerceAtMost(dur / 3)
        val left = dur - main.currentPosition
        if (left > fade + 1_000) { firedKey = null; return }
        if (left > fade || left < 400 || !main.hasNextMediaItem()) return
        val cur = main.currentMediaItem ?: return
        val key = "${main.currentMediaItemIndex}:${cur.mediaId}"
        if (key == firedKey) return
        firedKey = key
        if (settings.crossfadeKeepAlbums.value) {
            val next = main.getMediaItemAt(main.nextMediaItemIndex)
            val a = cur.mediaMetadata.albumTitle?.toString()
            if (!a.isNullOrBlank() && a != "Album inconnu" && a == next.mediaMetadata.albumTitle?.toString()) return
        }
        beginFade(cur, main.currentPosition, left)
    }

    private fun beginFade(item: MediaItem, position: Long, remaining: Long) {
        val f = fader ?: ExoPlayer.Builder(ctx)
            .setAudioAttributes(main.audioAttributes, false) // pas de prise de focus audio
            .build().also { fader = it }
        f.audioSessionId = main.audioSessionId // même égaliseur / volume uniforme
        f.setMediaItem(item)
        f.prepare()
        f.seekTo(position)
        f.volume = 1f
        f.playWhenReady = true
        main.volume = 0f
        main.seekToNextMediaItem()
        fadeStart = SystemClock.elapsedRealtime()
        fadeMs = remaining.coerceAtLeast(500)
        fading = true
    }

    private fun updateFade() {
        if (!main.playWhenReady) { endFade(); return } // pause, appel, casque débranché…
        val t = ((SystemClock.elapsedRealtime() - fadeStart).toFloat() / fadeMs).coerceIn(0f, 1f)
        main.volume = sin(t * PI / 2).toFloat()
        fader?.volume = cos(t * PI / 2).toFloat()
        if (t >= 1f) endFade()
    }

    private fun endFade() {
        fader?.run { stop(); clearMediaItems() }
        main.volume = 1f
        fading = false
    }
}

/** Gain ReplayGain (dB) du titre, lu dans les tags ID3 (TXXX) ou Vorbis/Opus. Null si absent. */
@OptIn(UnstableApi::class)
@Suppress("DEPRECATION")
fun replayGainDb(tracks: Tracks): Float? {
    for (group in tracks.groups) {
        if (group.type != C.TRACK_TYPE_AUDIO) continue
        for (i in 0 until group.length) {
            val md = group.getTrackFormat(i).metadata ?: continue
            for (j in 0 until md.length()) {
                val e = md.get(j)
                val (key, value) = when (e) {
                    is TextInformationFrame -> (e.description ?: "") to e.values.firstOrNull()
                    is androidx.media3.extractor.metadata.flac.VorbisComment -> e.key to e.value
                    else -> continue
                }
                val v = value?.trim() ?: continue
                when (key.uppercase()) {
                    "REPLAYGAIN_TRACK_GAIN" -> v.substringBefore("dB").substringBefore("DB").trim().replace(',', '.').toFloatOrNull()?.let { return it }
                    "R128_TRACK_GAIN" -> v.toIntOrNull()?.let { return it / 256f + 5f } // référence -23 LUFS → ReplayGain
                }
            }
        }
    }
    return null
}
