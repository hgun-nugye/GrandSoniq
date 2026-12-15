package ntu.ntth.grandsoniq.feature.auth.ui

import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.BottomSheetScaffold
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Text
import androidx.compose.material3.rememberBottomSheetScaffoldState
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.dismiss
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.HazeStyle
import dev.chrisbanes.haze.HazeTint
import dev.chrisbanes.haze.hazeEffect
import dev.chrisbanes.haze.hazeSource
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import ntu.ntth.grandsoniq.ui.theme.GrandSoniqTextPrimary
import ntu.ntth.grandsoniq.ui.theme.GrandSoniqTheme

private val CornerRadius = 32.dp
private val SheetShape = RoundedCornerShape(topStart = CornerRadius, topEnd = CornerRadius)
private val GlassScrim = Color.Black.copy(alpha = 0.28f)
private val GlassSurface = Color(0xFF1E2622)
private const val GlassOpacity = 0.74f
private const val FallbackGlassOpacity = 0.94f
private val GlassBlurRadius = 28.dp

private val GlassStyle = HazeStyle(
    backgroundColor = GlassSurface,
    tint = HazeTint(GlassSurface.copy(alpha = GlassOpacity)),
    blurRadius = GlassBlurRadius,
    noiseFactor = 0f,
    fallbackTint = HazeTint(GlassSurface.copy(alpha = FallbackGlassOpacity))
)

internal fun Modifier.profileSheetBackdrop(hazeState: HazeState): Modifier =
    hazeSource(hazeState)
        .drawWithContent {
            drawContent()
            drawRect(GlassScrim)
        }
        .clearAndSetSemantics { hideFromAccessibility() }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun GlassBottomSheet(
    title: String,
    onDismiss: () -> Unit,
    hazeState: HazeState,
    bottomPadding: Dp = 28.dp,
    content: @Composable ColumnScope.() -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val focusRequester = remember { FocusRequester() }
    val onDismissRequest by rememberUpdatedState(onDismiss)
    val scope = rememberCoroutineScope()
    val close: () -> Unit = {
        if (sheetState.isVisible) {
            scope.launch { sheetState.hide() }
        } else {
            onDismissRequest()
        }
    }

    BackHandler(onBack = close)
    if (sheetState.hasExpandedState) {
        LaunchedEffect(sheetState) { sheetState.show() }
    }
    LaunchedEffect(sheetState) {
        snapshotFlow { sheetState.isVisible }.first { it }
        focusRequester.requestFocus()
        snapshotFlow { sheetState.isVisible }.first { !it }
        onDismissRequest()
    }

    Box(Modifier.fillMaxSize()) {
        Box(Modifier.matchParentSize().pointerInput(Unit) {
            detectTapGestures { close() }
        })
        BottomSheetScaffold(
            modifier = Modifier.fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
                .imePadding(),
            scaffoldState = rememberBottomSheetScaffoldState(sheetState),
            sheetPeekHeight = 0.dp,
            sheetShape = SheetShape,
            sheetContainerColor = Color.Transparent,
            sheetContentColor = GrandSoniqTextPrimary,
            sheetShadowElevation = 0.dp,
            sheetDragHandle = null,
            sheetSwipeEnabled = sheetState.isVisible,
            containerColor = Color.Transparent,
            sheetContent = {
                GlassSheetBody(
                    title = title,
                    modifier = Modifier.hazeEffect(hazeState, GlassStyle) {
                        blurEnabled = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
                        forceInvalidateOnPreDraw = Build.VERSION.SDK_INT == Build.VERSION_CODES.S
                    }.navigationBarsPadding().semantics {
                        dismiss {
                            close()
                            true
                        }
                    },
                    titleModifier = Modifier.focusRequester(focusRequester).focusable(),
                    bottomPadding = bottomPadding,
                    content = content
                )
            }
        ) {}
    }
}

@Composable
private fun GlassSheetBody(
    title: String,
    modifier: Modifier = Modifier,
    titleModifier: Modifier = Modifier,
    bottomPadding: Dp,
    content: @Composable ColumnScope.() -> Unit
) {
    Column(
        modifier = modifier.fillMaxWidth()
            .semantics { paneTitle = title }
            .drawWithCache {
                val radius = CornerRadius.toPx()
                val inset = 0.5.dp.toPx()
                val path = Path().apply {
                    moveTo(inset, radius)
                    quadraticTo(inset, inset, radius, inset)
                    lineTo(size.width - radius, inset)
                    quadraticTo(size.width - inset, inset, size.width - inset, radius)
                }
                onDrawWithContent {
                    drawContent()
                    drawPath(path, Color.White.copy(alpha = 0.16f), style = Stroke(1.dp.toPx()))
                }
            }
            .verticalScroll(rememberScrollState())
            .padding(start = 20.dp, end = 20.dp, top = 10.dp, bottom = bottomPadding),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(Modifier.size(width = 40.dp, height = 4.dp)
            .background(Color.White.copy(alpha = 0.32f), CircleShape))
        Spacer(Modifier.height(16.dp))
        Text(
            title, titleModifier.semantics { heading() },
            color = GrandSoniqTextPrimary, fontSize = 22.sp, lineHeight = 28.sp,
            fontWeight = FontWeight.Bold, textAlign = TextAlign.Center
        )
        content()
    }
}

@Composable
internal fun GlassSheetPreview(
    title: String,
    bottomPadding: Dp = 28.dp,
    content: @Composable ColumnScope.() -> Unit
) {
    GrandSoniqTheme(darkTheme = true, dynamicColor = false) {
        Box(Modifier.background(GlassSurface.copy(alpha = FallbackGlassOpacity), SheetShape)) {
            GlassSheetBody(title, bottomPadding = bottomPadding, content = content)
        }
    }
}
