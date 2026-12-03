package com.onde.music.ui.components

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.net.Uri
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.onde.music.ui.theme.Bg
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

class GlassArtwork internal constructor(internal val lens: (Size, Float, Color) -> ShaderBrush)

@Composable
fun rememberGlassArtwork(uri: Uri?): GlassArtwork? {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return null
    val context = LocalContext.current
    val artwork by produceState(ArtCache.peek(uri, 192), uri) {
        value = uri?.let { ArtCache.load(context, it, 192) }
    }
    return remember(artwork) { artwork?.let(::glassLens) }
}

fun Modifier.liquidGlass(shape: Shape, tint: Color, raised: Boolean = false, artwork: GlassArtwork? = null): Modifier =
    clip(shape).drawWithCache {
        val outline = shape.createOutline(size, layoutDirection, this)
        val lens = if (artwork != null && !size.isEmpty()) {
            val radius = (outline as? Outline.Rounded)?.roundRect?.topLeftCornerRadius?.x ?: 0f
            artwork.lens(size, radius, tint)
        } else null

        val depth = tint.copy(alpha = 0.30f).compositeOver(Bg)
        val top = Offset(size.width * 0.22f, -size.height * 0.08f)
        val bottom = Offset(size.width * 0.84f, size.height * 1.06f)
        val surface = Brush.linearGradient(listOf(depth.copy(alpha = 0.70f), depth.copy(alpha = 0.34f)), end = Offset(size.width, size.height))
        val upperLight = Brush.radialGradient(
            listOf(tint.copy(alpha = if (raised) 0.43f else 0.25f), Color.Transparent),
            top, (size.maxDimension * 0.76f).coerceAtLeast(1f),
        )
        val lowerLight = Brush.radialGradient(
            listOf(tint.copy(alpha = 0.32f), Color.Transparent), bottom, (size.maxDimension * 0.55f).coerceAtLeast(1f),
        )
        val rim = Brush.linearGradient(
            0f to Color.White.copy(alpha = if (raised) 0.96f else 0.66f),
            0.22f to Color.White.copy(alpha = 0.14f),
            0.34f to tint.copy(alpha = 0.74f),
            0.63f to Color.White.copy(alpha = 0.09f),
            0.91f to Color.White.copy(alpha = if (raised) 0.80f else 0.54f),
            1f to tint,
            end = Offset(size.width, size.height),
        )
        val rimWidth = if (raised) 1.35.dp.toPx() else 1.dp.toPx()
        val edgeGlow = Brush.linearGradient(
            0f to Color.White.copy(alpha = 0.22f), 0.42f to Color.Transparent,
            0.69f to Color.Transparent, 1f to tint.copy(alpha = 0.38f), end = Offset(size.width, size.height),
        )
        onDrawWithContent {
            drawRect(surface)
            if (lens != null) drawRect(lens)
            else {
                drawRect(upperLight)
                drawRect(lowerLight)
            }
            drawGlassRim(outline, edgeGlow, rimWidth * 5f)
            drawContent()
            drawGlassRim(outline, rim, rimWidth * 2f)
        }
    }

private fun DrawScope.drawGlassRim(outline: Outline, brush: Brush, width: Float) {
    drawOutline(outline, brush, style = Stroke(width))
}

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
private fun glassLens(artwork: Bitmap): GlassArtwork {
    val image = BitmapShader(artwork, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
        setFilterMode(BitmapShader.FILTER_MODE_LINEAR)
    }
    val shader = RuntimeShader(GLASS_LENS).apply {
        setInputShader("artwork", image)
        setFloatUniform("imageSize", artwork.width.toFloat(), artwork.height.toFloat())
    }
    val brush = ShaderBrush(shader)
    return GlassArtwork { size, radius, tint ->
        shader.setFloatUniform("extent", size.width, size.height)
        shader.setFloatUniform("radius", radius)
        shader.setFloatUniform("tint", tint.red, tint.green, tint.blue)
        brush
    }
}

// Refract the cover near the rounded edge. Separate the colour channels slightly in the rim.
private const val GLASS_LENS = """
    uniform shader artwork;
    uniform float2 extent;
    uniform float2 imageSize;
    uniform float radius;
    uniform float3 tint;

    half4 main(float2 p) {
        float2 local = p - extent * 0.5;
        float2 q = abs(local) - (extent * 0.5 - radius);
        float d = length(max(q, 0.0)) + min(max(q.x, q.y), 0.0) - radius;
        float edge = smoothstep(-max(7.0, radius * 0.62), 0.0, d);
        float2 normal = sign(local) * normalize(max(q, 0.01));
        float2 uv = p / extent;
        float2 samplePoint = (float2(0.13, 0.20) + uv * float2(0.74, 0.60) - normal * edge * 0.12) * imageSize;
        float2 prism = normal * edge * imageSize * 0.047;
        half3 colour = half3(
            artwork.eval(samplePoint + prism).r,
            artwork.eval(samplePoint).g,
            artwork.eval(samplePoint - prism).b
        );
        float light = clamp(edge * (0.32 - dot(normal, float2(0.17, 0.18))), 0.0, 0.55);
        half3 base = mix(colour * 0.39, half3(tint), 0.22) + half3(light);
        float opacity = mix(0.42, 0.91, edge);
        return half4(base * opacity, opacity);
    }
"""

class GlassPress internal constructor() {
    val interactions = MutableInteractionSource()
    internal val displacement = Animatable(0f)
    internal var touch by mutableStateOf(Offset.Unspecified)
}

@Composable
fun rememberGlassPress(): GlassPress {
    val press = remember { GlassPress() }
    LaunchedEffect(press) {
        var animation: Job? = null
        press.interactions.interactions.collect { event ->
            when (event) {
                is PressInteraction.Press -> {
                    animation?.cancel()
                    press.touch = event.pressPosition
                    animation = launch { press.displacement.animateTo(1f, tween(85)) }
                }
                is PressInteraction.Release -> {
                    animation?.cancel()
                    animation = launch {
                        if (press.displacement.value < 0.65f) press.displacement.animateTo(0.65f, tween(55))
                        press.displacement.animateTo(0f, spring(dampingRatio = 0.32f, stiffness = 330f))
                    }
                }
                is PressInteraction.Cancel -> {
                    animation?.cancel()
                    animation = launch { press.displacement.animateTo(0f, spring()) }
                }
            }
        }
    }
    return press
}

fun Modifier.glassBounce(press: GlassPress, compression: Float = 0.13f, shape: Shape = RectangleShape): Modifier = graphicsLayer {
    val displacement = press.displacement.value
    scaleX = 1f - displacement * compression
    scaleY = 1f - displacement * compression * 0.82f
}.drawWithCache {
    val radius = (size.maxDimension * 0.72f).coerceAtLeast(1f)
    val outline = shape.createOutline(size, layoutDirection, this)
    onDrawWithContent {
        drawContent()
        val strength = press.displacement.value.coerceIn(0f, 1f)
        if (strength > 0f) {
            val position = press.touch.takeIf { it != Offset.Unspecified } ?: center
            drawOutline(outline,
                Brush.radialGradient(listOf(Color.White.copy(alpha = 0.29f * strength), Color.Transparent), position, radius),
            )
        }
    }
}

@Composable
fun GlassIconButton(
    onClick: () -> Unit,
    tint: Color,
    modifier: Modifier = Modifier,
    raised: Boolean = false,
    content: @Composable () -> Unit,
) {
    val press = rememberGlassPress()
    IconButton(
        onClick = onClick,
        modifier = modifier.glassBounce(press, shape = CircleShape).liquidGlass(CircleShape, tint, raised),
        interactionSource = press.interactions,
        content = content,
    )
}
