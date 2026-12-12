package ntu.ntth.grandsoniq.feature.player.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Equalizer
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ntu.ntth.grandsoniq.R
import ntu.ntth.grandsoniq.core.audio.EqualizerController
import ntu.ntth.grandsoniq.core.audio.EqualizerState
import ntu.ntth.grandsoniq.core.audio.ReplayGainState
import ntu.ntth.grandsoniq.ui.theme.GrandSoniqAccent
import ntu.ntth.grandsoniq.ui.theme.GrandSoniqDivider
import ntu.ntth.grandsoniq.ui.theme.GrandSoniqElevated
import ntu.ntth.grandsoniq.ui.theme.GrandSoniqOnAccent
import ntu.ntth.grandsoniq.ui.theme.GrandSoniqPanel
import ntu.ntth.grandsoniq.ui.theme.GrandSoniqTextMuted
import ntu.ntth.grandsoniq.ui.theme.GrandSoniqTextPrimary
import kotlin.math.roundToInt

/**
 * Bottom sheet chỉnh Equalizer 5 dải tần, Crossfade, Phát liền mạch (Gapless) và ReplayGain.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EqualizerSheet(
    eqState: EqualizerState,
    crossfadeSeconds: Int,
    gaplessEnabled: Boolean,
    replayGainState: ReplayGainState,
    onToggleEqEnabled: (Boolean) -> Unit,
    onSelectPreset: (String) -> Unit,
    onChangeBandLevel: (bandIndex: Int, levelMb: Int) -> Unit,
    onResetFlat: () -> Unit,
    onCrossfadeChange: (Int) -> Unit,
    onToggleGapless: (Boolean) -> Unit,
    onToggleReplayGain: (Boolean) -> Unit,
    onDismiss: () -> Unit
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = GrandSoniqPanel,
        contentColor = GrandSoniqTextPrimary
    ) {
        EqualizerSheetContent(
            eqState = eqState,
            crossfadeSeconds = crossfadeSeconds,
            gaplessEnabled = gaplessEnabled,
            replayGainState = replayGainState,
            onToggleEqEnabled = onToggleEqEnabled,
            onSelectPreset = onSelectPreset,
            onChangeBandLevel = onChangeBandLevel,
            onResetFlat = onResetFlat,
            onCrossfadeChange = onCrossfadeChange,
            onToggleGapless = onToggleGapless,
            onToggleReplayGain = onToggleReplayGain
        )
    }
}

@Composable
internal fun EqualizerSheetContent(
    eqState: EqualizerState,
    crossfadeSeconds: Int,
    gaplessEnabled: Boolean,
    replayGainState: ReplayGainState,
    onToggleEqEnabled: (Boolean) -> Unit,
    onSelectPreset: (String) -> Unit,
    onChangeBandLevel: (Int, Int) -> Unit,
    onResetFlat: () -> Unit,
    onCrossfadeChange: (Int) -> Unit,
    onToggleGapless: (Boolean) -> Unit,
    onToggleReplayGain: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp)
            .padding(bottom = 26.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Outlined.Equalizer,
                    contentDescription = null,
                    tint = GrandSoniqAccent,
                    modifier = Modifier.size(22.dp)
                )
                Spacer(modifier = Modifier.width(10.dp))
                Column {
                    Text(
                        text = stringResource(R.string.eq_title),
                        color = GrandSoniqTextPrimary,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = if (eqState.enabled) {
                            stringResource(R.string.eq_status_on, eqState.presetName)
                        } else {
                            stringResource(R.string.eq_status_off)
                        },
                        color = GrandSoniqTextMuted,
                        fontSize = 12.sp
                    )
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(
                    onClick = onResetFlat,
                    modifier = Modifier.testTag("eq_reset_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Refresh,
                        contentDescription = stringResource(R.string.eq_reset_flat),
                        tint = GrandSoniqTextMuted
                    )
                }
                Switch(
                    checked = eqState.enabled,
                    onCheckedChange = onToggleEqEnabled,
                    modifier = Modifier.testTag("eq_enable_switch"),
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = GrandSoniqOnAccent,
                        checkedTrackColor = GrandSoniqAccent,
                        uncheckedTrackColor = GrandSoniqElevated
                    )
                )
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            EqualizerController.STANDARD_PRESETS.forEach { preset ->
                val selected = eqState.presetName == preset
                FilterChip(
                    selected = selected,
                    onClick = { onSelectPreset(preset) },
                    label = { Text(preset, fontSize = 12.sp, fontWeight = FontWeight.SemiBold) },
                    colors = FilterChipDefaults.filterChipColors(
                        containerColor = GrandSoniqElevated,
                        labelColor = GrandSoniqTextPrimary,
                        selectedContainerColor = GrandSoniqAccent,
                        selectedLabelColor = GrandSoniqOnAccent
                    )
                )
            }
            if (eqState.presetName == EqualizerController.PRESET_CUSTOM) {
                FilterChip(
                    selected = true,
                    onClick = {},
                    label = { Text(EqualizerController.PRESET_CUSTOM, fontSize = 12.sp, fontWeight = FontWeight.SemiBold) },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = GrandSoniqAccent,
                        selectedLabelColor = GrandSoniqOnAccent
                    )
                )
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(GrandSoniqElevated)
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            eqState.bands.forEach { band ->
                val dbText = formatDecibels(band.levelMb / 100f)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = EqualizerController.formatFreqLabel(band.centerFreqHz),
                        color = GrandSoniqTextMuted,
                        fontSize = 12.sp,
                        modifier = Modifier.width(62.dp)
                    )
                    Slider(
                        value = band.levelMb.toFloat(),
                        onValueChange = { value ->
                            onChangeBandLevel(band.index, value.roundToInt())
                        },
                        valueRange = band.minMb.toFloat()..band.maxMb.toFloat(),
                        modifier = Modifier.weight(1f),
                        colors = SliderDefaults.colors(
                            thumbColor = GrandSoniqAccent,
                            activeTrackColor = GrandSoniqAccent,
                            inactiveTrackColor = GrandSoniqPanel
                        )
                    )
                    Text(
                        text = dbText,
                        color = if (band.levelMb != 0) GrandSoniqAccent else GrandSoniqTextMuted,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.width(56.dp)
                    )
                }
            }
        }

        HorizontalDivider(color = GrandSoniqDivider, modifier = Modifier.padding(vertical = 14.dp))

        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                imageVector = Icons.Rounded.GraphicEq,
                contentDescription = null,
                tint = GrandSoniqAccent,
                modifier = Modifier.size(20.dp)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = stringResource(R.string.eq_transitions_title),
                color = GrandSoniqTextPrimary,
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold
            )
        }

        Spacer(modifier = Modifier.height(10.dp))

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(GrandSoniqElevated)
                .padding(horizontal = 14.dp, vertical = 10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    stringResource(R.string.eq_crossfade_label),
                    color = GrandSoniqTextPrimary,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium
                )
                Text(
                    text = if (crossfadeSeconds == 0) {
                        stringResource(R.string.eq_crossfade_off)
                    } else {
                        stringResource(R.string.eq_crossfade_seconds, crossfadeSeconds)
                    },
                    color = GrandSoniqAccent,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
            Slider(
                value = crossfadeSeconds.toFloat(),
                onValueChange = { onCrossfadeChange(it.roundToInt()) },
                valueRange = 0f..12f,
                steps = 11,
                colors = SliderDefaults.colors(
                    thumbColor = GrandSoniqAccent,
                    activeTrackColor = GrandSoniqAccent,
                    inactiveTrackColor = GrandSoniqPanel
                )
            )
        }

        Spacer(modifier = Modifier.height(8.dp))

        AudioToggleRow(
            title = stringResource(R.string.settings_gapless_title),
            subtitle = if (crossfadeSeconds > 0) {
                stringResource(R.string.eq_gapless_paused_subtitle, crossfadeSeconds)
            } else {
                stringResource(R.string.eq_gapless_ready_subtitle)
            },
            checked = gaplessEnabled,
            onCheckedChange = onToggleGapless
        )

        Spacer(modifier = Modifier.height(8.dp))

        val rgSubtitle = when {
            !replayGainState.enabled -> stringResource(R.string.eq_replaygain_off_subtitle)
            replayGainState.currentTrackGainDb != null -> stringResource(
                R.string.eq_replaygain_active_subtitle,
                formatDecibels(replayGainState.currentTrackGainDb)
            )
            else -> stringResource(R.string.eq_replaygain_idle_subtitle)
        }
        AudioToggleRow(
            title = stringResource(R.string.eq_replaygain_title),
            subtitle = rgSubtitle,
            checked = replayGainState.enabled,
            onCheckedChange = onToggleReplayGain
        )
    }
}

@Composable
private fun AudioToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(GrandSoniqElevated)
            .clickable { onCheckedChange(!checked) }
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                color = GrandSoniqTextPrimary,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium
            )
            Text(
                text = subtitle,
                color = GrandSoniqTextMuted,
                fontSize = 12.sp
            )
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = GrandSoniqOnAccent,
                checkedTrackColor = GrandSoniqAccent,
                uncheckedTrackColor = GrandSoniqPanel
            )
        )
    }
}

private fun formatDecibels(db: Float): String {
    val rounded = (db * 10f).roundToInt() / 10f
    return when {
        rounded > 0f -> "+$rounded dB"
        else -> "$rounded dB"
    }
}
