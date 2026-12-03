package com.onde.music.ui.components

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.util.LruCache
import android.util.Size
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.palette.graphics.Palette
import com.onde.music.data.Song
import com.onde.music.data.decodeArtwork
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.withContext

object ArtCache {
    private val NONE = Any()
    private val cache = object : LruCache<String, Any>(48 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Any): Int = (value as? Bitmap)?.allocationByteCount ?: 64
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    private val io = Dispatchers.IO.limitedParallelism(4)
    private val colors = LruCache<String, Int>(300)

    private fun key(uri: Uri, px: Int) = "$uri#$px"

    fun peek(uri: Uri?, px: Int): Bitmap? = uri?.let { cache.get(key(it, px)) as? Bitmap }

    suspend fun load(ctx: Context, uri: Uri, px: Int): Bitmap? {
        val k = key(uri, px)
        cache.get(k)?.let { return it as? Bitmap }
        val bmp = withContext(io) { decode(ctx, uri, px) }
        cache.put(k, bmp ?: NONE)
        return bmp
    }

    suspend fun color(ctx: Context, uri: Uri): Int? {
        colors.get(uri.toString())?.let { return it }
        val bmp = load(ctx, uri, 256) ?: return null
        val rgb = withContext(Dispatchers.Default) {
            val p = Palette.from(bmp).maximumColorCount(16).generate()
            (p.vibrantSwatch ?: p.darkVibrantSwatch ?: p.dominantSwatch ?: p.mutedSwatch)?.rgb
        } ?: return null
        colors.put(uri.toString(), rgb)
        return rgb
    }

    private fun decode(ctx: Context, uri: Uri, px: Int): Bitmap? = decodeArtwork(ctx, uri, px)
}

@Composable
fun placeholderBrush(seed: String): Brush = remember(seed) {
    val h = ((seed.hashCode() and 0x7fffffff) % 360).toFloat()
    Brush.linearGradient(
        listOf(Color.hsv(h, 0.55f, 0.55f), Color.hsv((h + 45f) % 360f, 0.65f, 0.25f))
    )
}

@Composable
fun Artwork(
    uri: Uri?,
    seed: String,
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(8.dp),
    px: Int = 256,
) {
    val ctx = LocalContext.current
    val bmp by produceState(ArtCache.peek(uri, px), uri, px) {
        value = ArtCache.peek(uri, px)
        if (value == null && uri != null) value = ArtCache.load(ctx, uri, px)
    }
    Box(modifier.clip(shape).background(placeholderBrush(seed)), contentAlignment = Alignment.Center) {
        val b = bmp
        if (b != null) {
            val img = remember(b) { b.asImageBitmap() }
            Image(img, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        } else {
            Icon(
                Icons.Rounded.MusicNote, null,
                tint = Color.White.copy(alpha = 0.55f),
                modifier = Modifier.fillMaxSize(0.42f),
            )
        }
    }
}

@Composable
fun CrossfadeArtwork(uri: Uri?, seed: String, modifier: Modifier, shape: Shape, px: Int) {
    Crossfade(targetState = uri to seed, animationSpec = tween(350), label = "art") { (u, s) ->
        Artwork(u, s, modifier, shape, px)
    }
}

/** Mosaïque composée des pochettes des albums d'une playlist. */
@Composable
fun Collage(songs: List<Song>, seed: String, modifier: Modifier, shape: Shape = RoundedCornerShape(10.dp), px: Int = 360) {
    val picks = remember(songs) { songs.distinctBy { it.albumId }.take(4) }
    val tile: @Composable (Song, Modifier, Int) -> Unit = { song, cell, resolution ->
        Artwork(song.uri, song.album, cell, RectangleShape, resolution)
    }
    when (picks.size) {
        0, 1 -> Artwork(picks.firstOrNull()?.uri, seed, modifier, shape, px)
        2 -> Row(modifier.clip(shape)) {
            picks.forEach { song -> tile(song, Modifier.weight(1f).fillMaxHeight(), px) }
        }
        3 -> Row(modifier.clip(shape)) {
            tile(picks[0], Modifier.weight(1f).fillMaxHeight(), px)
            Column(Modifier.weight(1f).fillMaxHeight()) {
                tile(picks[1], Modifier.weight(1f).fillMaxWidth(), px / 2)
                tile(picks[2], Modifier.weight(1f).fillMaxWidth(), px / 2)
            }
        }
        else -> Column(modifier.clip(shape)) {
            Row(Modifier.weight(1f)) {
                tile(picks[0], Modifier.weight(1f).fillMaxHeight(), px / 2)
                tile(picks[1], Modifier.weight(1f).fillMaxHeight(), px / 2)
            }
            Row(Modifier.weight(1f)) {
                tile(picks[2], Modifier.weight(1f).fillMaxHeight(), px / 2)
                tile(picks[3], Modifier.weight(1f).fillMaxHeight(), px / 2)
            }
        }
    }
}

/** Couleur dominante (assombrie) de la pochette, animée. */
@Composable
fun rememberArtColor(uri: Uri?, fallback: Color): Color {
    val ctx = LocalContext.current
    val c by produceState(fallback, uri) {
        val rgb = uri?.let { ArtCache.color(ctx, it) }
        value = if (rgb == null) fallback else {
            val hsv = FloatArray(3)
            android.graphics.Color.colorToHSV(rgb, hsv)
            hsv[1] = hsv[1].coerceAtMost(0.75f)
            hsv[2] = 0.42f
            Color(android.graphics.Color.HSVToColor(hsv))
        }
    }
    return animateColorAsState(c, tween(600), label = "artColor").value
}
