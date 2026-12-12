package ntu.ntth.grandsoniq.core.audio

import androidx.annotation.StringRes
import ntu.ntth.grandsoniq.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton

enum class SleepTimerPreset(
    val label: String,
    val minutes: Int?,
    @param:StringRes val labelRes: Int
) {
    FIFTEEN_MINUTES("15 phút", 15, R.string.sleep_timer_15m),
    THIRTY_MINUTES("30 phút", 30, R.string.sleep_timer_30m),
    FORTY_FIVE_MINUTES("45 phút", 45, R.string.sleep_timer_45m),
    SIXTY_MINUTES("60 phút", 60, R.string.sleep_timer_60m),
    END_OF_SONG("Hết bài hát này", null, R.string.sleep_timer_end_of_song),
    OFF("Tắt hẹn giờ", null, R.string.sleep_timer_off)
}

data class SleepTimerState(
    val isActive: Boolean = false,
    val preset: SleepTimerPreset = SleepTimerPreset.OFF,
    val remainingMs: Long? = null,
    val stopAfterCurrentSong: Boolean = false
)

/**
 * Quản lý bộ đếm hẹn giờ tắt nhạc.
 */
@Singleton
class SleepTimerManager internal constructor(
    private val scope: CoroutineScope
) {
    @Inject
    constructor() : this(CoroutineScope(SupervisorJob() + Dispatchers.Default))

    private val _state = MutableStateFlow(SleepTimerState())
    val state: StateFlow<SleepTimerState> = _state.asStateFlow()

    private val _timerElapsed = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val timerElapsed: SharedFlow<Unit> = _timerElapsed.asSharedFlow()

    private var countdownJob: Job? = null

    fun selectPreset(preset: SleepTimerPreset) {
        when (preset) {
            SleepTimerPreset.OFF -> cancel()
            SleepTimerPreset.END_OF_SONG -> startEndOfSong()
            else -> {
                val mins = preset.minutes ?: return
                startDuration(mins * 60_000L, preset)
            }
        }
    }

    fun startDuration(durationMs: Long, preset: SleepTimerPreset = SleepTimerPreset.THIRTY_MINUTES) {
        countdownJob?.cancel()
        if (durationMs <= 0L) {
            cancel()
            return
        }
        _state.value = SleepTimerState(
            isActive = true,
            preset = preset,
            remainingMs = durationMs,
            stopAfterCurrentSong = false
        )
        countdownJob = scope.launch {
            var remaining = durationMs
            while (remaining > 0L) {
                val step = minOf(1_000L, remaining)
                delay(step)
                remaining -= step
                if (remaining > 0L) {
                    _state.value = _state.value.copy(remainingMs = remaining)
                }
            }
            _state.value = SleepTimerState()
            _timerElapsed.tryEmit(Unit)
        }
    }

    fun startEndOfSong() {
        countdownJob?.cancel()
        _state.value = SleepTimerState(
            isActive = true,
            preset = SleepTimerPreset.END_OF_SONG,
            remainingMs = null,
            stopAfterCurrentSong = true
        )
    }

    fun onSongEnded() {
        if (_state.value.stopAfterCurrentSong) {
            _state.value = SleepTimerState()
            _timerElapsed.tryEmit(Unit)
        }
    }

    fun cancel() {
        countdownJob?.cancel()
        countdownJob = null
        _state.value = SleepTimerState()
    }
}
