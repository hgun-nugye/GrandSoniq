package ntu.ntth.grandsoniq.feature.player.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Bedtime
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ntu.ntth.grandsoniq.R
import ntu.ntth.grandsoniq.core.audio.AudioQuality
import ntu.ntth.grandsoniq.core.audio.SleepTimerPreset
import ntu.ntth.grandsoniq.core.audio.SleepTimerState
import ntu.ntth.grandsoniq.core.audio.availableAudioQualities
import ntu.ntth.grandsoniq.core.audio.resolveEffectiveQuality
import ntu.ntth.grandsoniq.core.common.DateTimeUtils
import ntu.ntth.grandsoniq.core.model.Song
import ntu.ntth.grandsoniq.ui.theme.GrandSoniqAccent
import ntu.ntth.grandsoniq.ui.theme.GrandSoniqDivider
import ntu.ntth.grandsoniq.ui.theme.GrandSoniqElevated
import ntu.ntth.grandsoniq.ui.theme.GrandSoniqPanel
import ntu.ntth.grandsoniq.ui.theme.GrandSoniqTextMuted
import ntu.ntth.grandsoniq.ui.theme.GrandSoniqTextPrimary

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SleepTimerSheet(
    sleepTimer: SleepTimerState,
    currentQuality: AudioQuality,
    currentSong: Song?,
    onSelectPreset: (SleepTimerPreset) -> Unit,
    onSelectQuality: (AudioQuality) -> Unit,
    onDismiss: () -> Unit,
    effectiveQuality: AudioQuality? = null,
    dataSaverEnabled: Boolean = false
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = GrandSoniqPanel,
        contentColor = GrandSoniqTextPrimary
    ) {
        SleepTimerSheetContent(
            sleepTimer = sleepTimer,
            currentQuality = currentQuality,
            currentSong = currentSong,
            onSelectPreset = { preset ->
                onSelectPreset(preset)
                onDismiss()
            },
            onSelectQuality = { quality ->
                onSelectQuality(quality)
                onDismiss()
            },
            effectiveQuality = effectiveQuality,
            dataSaverEnabled = dataSaverEnabled
        )
    }
}

@Composable
internal fun SleepTimerSheetContent(
    sleepTimer: SleepTimerState,
    currentQuality: AudioQuality,
    currentSong: Song?,
    onSelectPreset: (SleepTimerPreset) -> Unit,
    onSelectQuality: (AudioQuality) -> Unit,
    modifier: Modifier = Modifier,
    effectiveQuality: AudioQuality? = null,
    dataSaverEnabled: Boolean = false
) {
    val availableQualities = currentSong?.availableAudioQualities() ?: AudioQuality.entries
    val activeQuality = effectiveQuality
        ?: currentSong?.resolveEffectiveQuality(currentQuality, dataSaverEnabled)
        ?: AudioQuality.effectiveStreamQuality(currentQuality, dataSaverEnabled)

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp)
            .padding(bottom = 26.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                imageVector = Icons.Outlined.Bedtime,
                contentDescription = null,
                tint = GrandSoniqAccent,
                modifier = Modifier.size(22.dp)
            )
            Spacer(modifier = Modifier.width(10.dp))
            Text(
                text = stringResource(R.string.timer_sheet_title),
                color = GrandSoniqTextPrimary,
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold
            )
        }

        if (sleepTimer.isActive) {
            Spacer(modifier = Modifier.height(10.dp))
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = GrandSoniqAccent.copy(alpha = 0.14f),
                modifier = Modifier.fillMaxWidth()
            ) {
                val statusText = when {
                    sleepTimer.stopAfterCurrentSong -> stringResource(R.string.timer_active_end_song)
                    sleepTimer.remainingMs != null ->
                        stringResource(
                            R.string.timer_active_remaining,
                            DateTimeUtils.formatCountdown(sleepTimer.remainingMs)
                        )
                    else -> stringResource(R.string.timer_active_generic)
                }
                Text(
                    text = statusText,
                    color = GrandSoniqAccent,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
                )
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        SleepTimerPreset.entries.forEach { preset ->
            val isSelected = sleepTimer.isActive && sleepTimer.preset == preset
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .clickable { onSelectPreset(preset) }
                    .padding(horizontal = 8.dp, vertical = 11.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = stringResource(preset.labelRes),
                    color = if (isSelected) GrandSoniqAccent else GrandSoniqTextPrimary,
                    fontSize = 15.sp,
                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium
                )
                if (isSelected) {
                    Icon(
                        imageVector = Icons.Rounded.CheckCircle,
                        contentDescription = stringResource(R.string.timer_selected_desc),
                        tint = GrandSoniqAccent,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        }

        HorizontalDivider(
            color = GrandSoniqDivider,
            modifier = Modifier.padding(vertical = 12.dp)
        )

        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                imageVector = Icons.Rounded.GraphicEq,
                contentDescription = null,
                tint = GrandSoniqAccent,
                modifier = Modifier.size(22.dp)
            )
            Spacer(modifier = Modifier.width(10.dp))
            Text(
                text = stringResource(R.string.timer_quality_title),
                color = GrandSoniqTextPrimary,
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold
            )
        }

        Spacer(modifier = Modifier.height(10.dp))

        if (dataSaverEnabled) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = GrandSoniqAccent.copy(alpha = 0.14f),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = stringResource(
                        R.string.timer_data_saver_note,
                        stringResource(activeQuality.descriptionRes)
                    ),
                    color = GrandSoniqAccent,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp)
                )
            }
            Spacer(modifier = Modifier.height(8.dp))
        } else if (activeQuality != currentQuality) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = GrandSoniqElevated,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = stringResource(
                        R.string.timer_quality_note,
                        stringResource(currentQuality.labelRes),
                        stringResource(activeQuality.labelRes)
                    ),
                    color = GrandSoniqTextMuted,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp)
                )
            }
            Spacer(modifier = Modifier.height(8.dp))
        }

        availableQualities.forEach { quality ->
            val isSelected = activeQuality == quality
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(if (isSelected) GrandSoniqElevated else GrandSoniqPanel)
                    .clickable { onSelectQuality(quality) }
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(quality.labelRes),
                        color = if (isSelected) GrandSoniqAccent else GrandSoniqTextPrimary,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = stringResource(quality.descriptionRes),
                        color = GrandSoniqTextMuted,
                        fontSize = 12.sp
                    )
                }
                if (isSelected) {
                    Icon(
                        imageVector = Icons.Rounded.CheckCircle,
                        contentDescription = stringResource(R.string.timer_selected_desc),
                        tint = GrandSoniqAccent,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
            Spacer(modifier = Modifier.height(6.dp))
        }
    }
}
