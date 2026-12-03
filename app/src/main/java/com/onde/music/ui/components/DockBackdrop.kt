package com.onde.music.ui.components

import android.graphics.RenderEffect as AndroidRenderEffect
import android.graphics.RuntimeShader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.RenderEffect
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.onde.music.ui.theme.Bg
import kotlin.math.ceil

class DockBackdrop internal constructor(internal val page: GraphicsLayer) {
    internal var origin by mutableStateOf(Offset.Zero)
}

@Composable
fun rememberDockBackdrop(): DockBackdrop? {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return null
    val page = rememberGraphicsLayer()
    return remember(page) { DockBackdrop(page) }
}

fun Modifier.recordDockBackdrop(backdrop: DockBackdrop?): Modifier {
    if (backdrop == null) return this
    return onGloballyPositioned { backdrop.origin = it.positionInRoot() }.drawWithContent {
        backdrop.page.record {
            drawRect(Bg)
            this@drawWithContent.drawContent()
        }
        drawLayer(backdrop.page)
    }
}

@Composable
fun DockRefraction(backdrop: DockBackdrop?, modifier: Modifier = Modifier, displacement: () -> Offset = { Offset.Zero }) {
    if (backdrop == null) return
    val surface = rememberGraphicsLayer()
    var coordinates by remember { mutableStateOf<LayoutCoordinates?>(null) }
    Box(modifier.onGloballyPositioned { coordinates = it }.drawWithCache {
        // Text and borders are drawn at full resolution above this half-resolution backdrop.
        val sampleSize = IntSize(ceil(size.width * 0.5f).toInt(), ceil(size.height * 0.5f).toInt())
        val effect = when {
            size.isEmpty() -> null
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU ->
                dockLens(Size(sampleSize.width.toFloat(), sampleSize.height.toFloat()), 12.dp.toPx())
            else -> BlurEffect(4.dp.toPx(), 4.dp.toPx(), TileMode.Clamp)
        }
        surface.renderEffect = effect
        onDrawBehind {
            val anchor = coordinates?.takeIf { it.isAttached } ?: return@onDrawBehind
            val motion = displacement()
            val shift = backdrop.origin - anchor.localToRoot(Offset.Zero)
            // Read the gesture in the draw phase so the lens samples again while it moves.
            surface.alpha = if (motion.y < 0f) 0.84f else 0.92f
            surface.record(size = sampleSize) {
                drawRect(Bg)
                scale(0.5f, pivot = Offset.Zero) {
                    translate(shift.x, shift.y) { drawLayer(backdrop.page) }
                }
            }
            scale(2f, pivot = Offset.Zero) { drawLayer(surface) }
        }
    })
}

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
private fun dockLens(size: Size, radius: Float): RenderEffect {
    val shader = RuntimeShader(DOCK_LENS).apply {
        setFloatUniform("extent", size.width, size.height)
        setFloatUniform("radius", radius.coerceAtMost(size.minDimension * 0.5f))
    }
    return AndroidRenderEffect.createRuntimeShaderEffect(shader, "page").asComposeRenderEffect()
}

// The layer below holds the actual scrolling page. Bend its coordinates at the rounded edge.
private const val DOCK_LENS = """
    uniform shader page;
    uniform float2 extent;
    uniform float radius;

    half4 main(float2 p) {
        float2 centre = extent * 0.5;
        float2 local = p - centre;
        float2 q = abs(local) - (centre - radius);
        float edgeDistance = length(max(q, 0.0)) + min(max(q.x, q.y), 0.0) - radius;
        float edge = smoothstep(-radius * 0.87, 0.0, edgeDistance);
        float2 normal = sign(local) * normalize(max(q, 0.01));
        float2 warp = centre + local * float2(0.982, 0.81) - normal * edge * (radius * 0.67);
        float2 prism = normal * edge * (radius * 0.11);
        float2 blur = float2(1.9, 3.2);
        half3 lead = page.eval(warp + blur + prism).rgb;
        half3 middle = page.eval(warp).rgb;
        half3 tail = page.eval(warp - blur - prism).rgb;
        half3 softened = middle * 0.52 + (lead + tail) * 0.24;
        half3 split = half3(lead.r, middle.g, tail.b);
        half3 colour = mix(softened, split, edge * 0.52);
        float shine = edge * (0.16 - 0.07 * dot(normal, float2(0.7, 0.7)));
        return half4(colour * (0.55 + edge * 0.24) + half3(0.027, 0.025, 0.045) + half3(shine), 1.0);
    }
"""
