package ntu.ntth.grandsoniq.integration.widget

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.ImageProvider
import androidx.glance.LocalSize
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.appwidget.updateAll
import androidx.glance.background as glanceBackground
import androidx.glance.layout.Alignment as GlanceAlignment
import androidx.glance.layout.Column as GlanceColumn
import androidx.glance.layout.Row as GlanceRow
import androidx.glance.layout.Spacer as GlanceSpacer
import androidx.glance.layout.fillMaxSize as glanceFillMaxSize
import androidx.glance.layout.fillMaxWidth as glanceFillMaxWidth
import androidx.glance.layout.height as glanceHeight
import androidx.glance.layout.padding as glancePadding
import androidx.glance.layout.width as glanceWidth
import androidx.glance.text.FontWeight as GlanceFontWeight
import androidx.glance.text.Text as GlanceText
import androidx.glance.text.TextStyle as GlanceTextStyle
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import ntu.ntth.grandsoniq.R

/**
 * Widget Music DNA tuần (2x2, 4x2) hỗ trợ nền sáng/tối và hiển thị nút Đăng nhập khi chưa đăng nhập.
 */
class MusicDnaAppWidget : GlanceAppWidgetReceiver() {

    override val glanceAppWidget: GlanceAppWidget = MusicDnaGlanceWidget()

    companion object {
        private val widgetScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

        fun updateAllWidgets(context: Context) {
            val appContext = context.applicationContext
            widgetScope.launch {
                runCatching {
                    MusicDnaGlanceWidget().updateAll(appContext)
                }
            }
        }
    }
}

private class MusicDnaGlanceWidget : GlanceAppWidget() {

    companion object {
        private val SIZE_2X2 = DpSize(120.dp, 110.dp)
        private val SIZE_4X2 = DpSize(240.dp, 110.dp)
    }

    override val sizeMode: SizeMode = SizeMode.Responsive(setOf(SIZE_2X2, SIZE_4X2))

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val initialState = WidgetPlaybackCache(context).read()
        val openAuth = openAuthAction(context, uriSuffix = "dna_auth")
        val openDnaAction = openAppAction(
            context = context,
            destination = WidgetDeepLinks.DEST_MUSIC_DNA,
            uriSuffix = "music_dna_open"
        )
        val shareDnaAction = openAppAction(
            context = context,
            destination = WidgetDeepLinks.DEST_MUSIC_DNA,
            uriSuffix = "music_dna_share"
        )

        provideContent {
            val state by WidgetPlaybackCache.observe(context).collectAsState(initial = initialState)
            val size = LocalSize.current
            val isWide = size.width >= SIZE_4X2.width

            if (!state.isLoggedIn) {
                WidgetSignInCard(
                    title = context.getString(R.string.widget_dna_title),
                    message = context.getString(R.string.widget_login_prompt_dna),
                    loginLabel = context.getString(R.string.widget_login_button),
                    loginAction = openAuth
                )
            } else {
                GlanceColumn(
                    modifier = GlanceModifier
                        .glanceFillMaxSize()
                        .glanceBackground(ImageProvider(R.drawable.widget_bg))
                        .cornerRadius(18.dp)
                        .glancePadding(12.dp)
                        .clickable(openDnaAction)
                ) {
                    GlanceRow(
                        modifier = GlanceModifier.glanceFillMaxWidth(),
                        verticalAlignment = GlanceAlignment.Vertical.CenterVertically
                    ) {
                        GlanceText(
                            text = context.getString(R.string.widget_dna_title),
                            style = GlanceTextStyle(
                                color = WidgetColors.accent,
                                fontSize = 11.sp,
                                fontWeight = GlanceFontWeight.Bold
                            ),
                            maxLines = 1,
                            modifier = GlanceModifier.defaultWeight()
                        )
                        if (isWide) {
                            GlanceText(
                                text = context.getString(R.string.widget_dna_share_button),
                                style = GlanceTextStyle(
                                    color = WidgetColors.textPrimary,
                                    fontSize = 10.sp,
                                    fontWeight = GlanceFontWeight.Bold
                                ),
                                maxLines = 1,
                                modifier = GlanceModifier
                                    .glanceBackground(ImageProvider(R.drawable.widget_tile_bg))
                                    .cornerRadius(8.dp)
                                    .glancePadding(horizontal = 8.dp, vertical = 3.dp)
                                    .clickable(shareDnaAction)
                            )
                        }
                    }

                    GlanceSpacer(modifier = GlanceModifier.glanceHeight(6.dp))

                    val topArtistValue = state.dnaTopArtist.ifBlank { context.getString(R.string.widget_dna_none) }
                    val minutesValue = context.getString(R.string.widget_dna_minutes_value, state.dnaMinutes.toInt())
                    val topGenreValue = state.dnaTopGenre.ifBlank { context.getString(R.string.widget_dna_none) }

                    if (isWide) {
                        GlanceRow(modifier = GlanceModifier.glanceFillMaxWidth()) {
                            DnaMetricTile(
                                label = context.getString(R.string.widget_dna_top_artist),
                                value = topArtistValue,
                                modifier = GlanceModifier.defaultWeight()
                            )
                            GlanceSpacer(modifier = GlanceModifier.glanceWidth(6.dp))
                            DnaMetricTile(
                                label = context.getString(R.string.widget_dna_minutes),
                                value = minutesValue,
                                modifier = GlanceModifier.defaultWeight()
                            )
                            GlanceSpacer(modifier = GlanceModifier.glanceWidth(6.dp))
                            DnaMetricTile(
                                label = context.getString(R.string.widget_dna_top_genre),
                                value = topGenreValue,
                                modifier = GlanceModifier.defaultWeight()
                            )
                        }
                    } else {
                        GlanceText(
                            text = "${context.getString(R.string.widget_dna_top_artist)}: $topArtistValue",
                            style = GlanceTextStyle(
                                color = WidgetColors.textPrimary,
                                fontSize = 10.sp
                            ),
                            maxLines = 1
                        )
                        GlanceText(
                            text = "${context.getString(R.string.widget_dna_minutes)}: $minutesValue",
                            style = GlanceTextStyle(
                                color = WidgetColors.textMuted,
                                fontSize = 10.sp
                            ),
                            maxLines = 1
                        )
                        GlanceText(
                            text = "${context.getString(R.string.widget_dna_top_genre)}: $topGenreValue",
                            style = GlanceTextStyle(
                                color = WidgetColors.textMuted,
                                fontSize = 10.sp
                            ),
                            maxLines = 1
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun DnaMetricTile(
    label: String,
    value: String,
    modifier: GlanceModifier = GlanceModifier
) {
    GlanceColumn(
        modifier = modifier
            .glanceBackground(ImageProvider(R.drawable.widget_tile_bg))
            .cornerRadius(10.dp)
            .glancePadding(horizontal = 8.dp, vertical = 6.dp)
    ) {
        GlanceText(
            text = label,
            style = GlanceTextStyle(
                color = WidgetColors.textMuted,
                fontSize = 10.sp
            ),
            maxLines = 1
        )
        GlanceText(
            text = value,
            style = GlanceTextStyle(
                color = WidgetColors.textPrimary,
                fontSize = 11.sp,
                fontWeight = GlanceFontWeight.Bold
            ),
            maxLines = 1
        )
    }
}
