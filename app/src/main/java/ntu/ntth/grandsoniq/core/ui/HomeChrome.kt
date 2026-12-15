package ntu.ntth.grandsoniq.core.ui

import android.os.Build
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.statusBars
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.layer.CompositingStrategy
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import ntu.ntth.grandsoniq.ui.theme.HomeDesign
import kotlin.math.roundToInt

internal fun Modifier.homeBackdrop(): Modifier = drawWithCache {
    val height = HomeDesign.GlowHeight.toPx().coerceAtMost(size.height)
    val radius = (size.width * 0.9f).coerceAtLeast(height)
    val purple = Brush.radialGradient(
        0f to HomeDesign.Violet.copy(alpha = 0.42f), 0.58f to Color.Transparent,
        center = Offset(size.width * 0.12f, 0f), radius = radius.coerceAtLeast(1f),
    )
    val lime = Brush.radialGradient(
        0f to HomeDesign.Lime.copy(alpha = 0.16f), 0.50f to Color.Transparent,
        center = Offset(size.width, height * 0.18f), radius = radius.coerceAtLeast(1f),
    )
    onDrawBehind {
        drawRect(HomeDesign.Background)
        drawRect(purple, size = Size(size.width, height))
        drawRect(lime, size = Size(size.width, height))
    }
}

@Composable
internal fun Modifier.tabStatusBarBackground(): Modifier {
    val statusHeight = WindowInsets.statusBars.getTop(LocalDensity.current).toFloat()
    if (statusHeight == 0f) return this
    return drawWithCache {
        val height = statusHeight + 20.dp.toPx()
        val color = HomeDesign.Background
        val brush = Brush.verticalGradient(
            0f to color,
            statusHeight / height to color,
            1f to color.copy(alpha = 0f),
            endY = height
        )
        onDrawBehind { drawRect(brush, size = Size(size.width, height.coerceAtMost(size.height))) }
    }
}

internal fun Modifier.homeEdgeTint(top: Boolean): Modifier = drawWithCache {
    val background = HomeDesign.Background
    val brush = if (top) {
        Brush.verticalGradient(
            0f to background.copy(alpha = 0.94f), 0.52f to background.copy(alpha = 0.82f),
            1f to background.copy(alpha = 0f)
        )
    } else {
        Brush.verticalGradient(
            0f to background.copy(alpha = 0f), 0.52f to background.copy(alpha = 0.90f),
            1f to background.copy(alpha = 0.97f)
        )
    }
    onDrawBehind { drawRect(brush) }
}

@Composable
internal fun Modifier.homeScrollBlur(
    blurTop: Boolean = true,
    blurBottom: Boolean = true,
    topFade: Dp = HomeDesign.HeaderFade
): Modifier {
    if ((Build.VERSION.SDK_INT < Build.VERSION_CODES.S) || LocalInspectionMode.current) return this
    val source = rememberGraphicsLayer()
    val blurred = rememberGraphicsLayer()
    val masked = rememberGraphicsLayer()
    val bottomBlurred = rememberGraphicsLayer()
    val bottomMasked = rememberGraphicsLayer()
    return drawWithCache {
        val width = size.width.roundToInt()
        val height = size.height.roundToInt()
        val top = topFade.roundToPx().coerceAtMost(height / 2)
        val bottom = HomeDesign.DockFade.roundToPx().coerceAtMost(height / 2)
        val blurRadius = 14.dp.toPx()
        val effect = BlurEffect(blurRadius, blurRadius, TileMode.Decal)
        val topMask = Brush.verticalGradient(listOf(Color.White, Color.Transparent), endY = top.toFloat())
        val bottomMask = Brush.verticalGradient(listOf(Color.Transparent, Color.White), endY = bottom.toFloat())
        onDrawWithContent {
            if (width <= 0 || top <= 0 || bottom <= 0 || !drawContext.canvas.nativeCanvas.isHardwareAccelerated) {
                drawContent()
            } else {
                source.record { this@onDrawWithContent.drawContent() }
                drawLayer(source)
                for (index in (if (blurTop) 0 else 1)..(if (blurBottom) 1 else 0)) {
                    val isTop = index == 0
                    val bandHeight = if (isTop) top else bottom
                    val start = if (isTop) 0f else (height - bandHeight).toFloat()
                    val band = if (isTop) blurred else bottomBlurred
                    val blend = if (isTop) masked else bottomMasked
                    val bandSize = IntSize(width, bandHeight)
                    band.renderEffect = effect
                    band.record(this, layoutDirection, bandSize) {
                        translate(top = -start) { drawLayer(source) }
                    }
                    blend.compositingStrategy = CompositingStrategy.Offscreen
                    blend.record(this, layoutDirection, bandSize) {
                        drawLayer(band)
                        drawRect(if (isTop) topMask else bottomMask, blendMode = BlendMode.DstIn)
                    }
                    clipRect(top = start, bottom = start + bandHeight) {
                        translate(top = start) { drawLayer(blend) }
                    }
                }
            }
        }
    }
}

@Composable
internal fun GrandSoniqTabLayout(
    header: @Composable () -> Unit,
    content: @Composable (headerHeight: Dp) -> Unit
) {
    val density = LocalDensity.current
    var headerHeight by remember { mutableStateOf(HomeDesign.Header) }
    Box(Modifier.fillMaxSize()) {
        content(headerHeight)
        Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(HomeDesign.DockFade).homeEdgeTint(top = false))
        Box(
            Modifier.align(Alignment.TopCenter).fillMaxWidth()
                .height(maxOf(HomeDesign.HeaderFade, headerHeight + 32.dp)).homeEdgeTint(top = true)
        )
        Box(Modifier.align(Alignment.TopCenter).onSizeChanged {
            headerHeight = with(density) { it.height.toDp() }
        }) { header() }
    }
}

@Composable
internal fun PlayerDockLayout(
    overlay: Boolean,
    content: @Composable () -> Unit,
    dock: @Composable () -> Unit
) {
    Layout(contents = listOf(content, dock), modifier = Modifier.fillMaxSize()) { slots, constraints ->
        val dockPlaceable = slots[1].single().measure(constraints.copy(minWidth = 0, minHeight = 0))
        val height = constraints.maxHeight
        val width = constraints.maxWidth
        val contentHeight = if (overlay) height else (height - dockPlaceable.height).coerceAtLeast(0)
        val body = slots[0].single().measure(constraints.copy(minHeight = contentHeight, maxHeight = contentHeight))
        layout(width, height) {
            body.placeRelative(0, 0)
            val x = Alignment.CenterHorizontally.align(dockPlaceable.width, width, layoutDirection)
            dockPlaceable.placeRelative(x, height - dockPlaceable.height)
        }
    }
}
