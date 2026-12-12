package ntu.ntth.grandsoniq.feature.discover.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import ntu.ntth.grandsoniq.R
import ntu.ntth.grandsoniq.core.auth.AccessControlManager
import ntu.ntth.grandsoniq.core.auth.AppPermission
import ntu.ntth.grandsoniq.core.auth.PermissionCheckResult
import ntu.ntth.grandsoniq.core.locale.AppLocaleManager
import ntu.ntth.grandsoniq.core.model.Playlist
import ntu.ntth.grandsoniq.core.model.RecognitionRecord
import ntu.ntth.grandsoniq.core.model.Song
import ntu.ntth.grandsoniq.feature.discover.data.RecognitionOutcome
import ntu.ntth.grandsoniq.feature.discover.data.RecognitionRepository
import ntu.ntth.grandsoniq.feature.player.service.PlaybackController
import javax.inject.Inject

enum class RecognitionPhase {
    IDLE,
    LISTENING,
    MATCHING,
    RESULT,
    ERROR
}

data class RecognitionUiState(
    val phase: RecognitionPhase = RecognitionPhase.IDLE,
    val amplitude: Float = 0f,
    val statusHint: String = "",
    val matchedRecord: RecognitionRecord? = null,
    val matchedSong: Song? = null,
    val queryText: String = "",
    val history: List<RecognitionRecord> = emptyList(),
    val editablePlaylists: List<Playlist> = emptyList(),
    val isLoadingPlaylists: Boolean = false,
    val pendingPlaylistRecord: RecognitionRecord? = null,
    val errorMessage: String? = null
)

sealed interface RecognitionUiEvent {
    data class ShowMessage(val message: String) : RecognitionUiEvent
    data object OpenPlayer : RecognitionUiEvent
}

/**
 * ViewModel cho chức năng Nhận diện bài hát xung quanh & Lịch sử nhận diện.
 */
@HiltViewModel
class RecognitionViewModel @Inject constructor(
    private val recognitionRepository: RecognitionRepository,
    private val playbackController: PlaybackController,
    private val accessControlManager: AccessControlManager,
    private val appLocaleManager: AppLocaleManager
) : ViewModel() {

    private data class RecognitionSessionState(
        val phase: RecognitionPhase = RecognitionPhase.IDLE,
        val statusHint: String = "",
        val matchedRecord: RecognitionRecord? = null,
        val matchedSong: Song? = null,
        val queryText: String = "",
        val editablePlaylists: List<Playlist> = emptyList(),
        val isLoadingPlaylists: Boolean = false,
        val pendingPlaylistRecord: RecognitionRecord? = null,
        val errorMessage: String? = null
    )

    private val sessionState = MutableStateFlow(RecognitionSessionState())
    private var recognizeJob: Job? = null

    private val _events = MutableSharedFlow<RecognitionUiEvent>(extraBufferCapacity = 4)
    val events: SharedFlow<RecognitionUiEvent> = _events.asSharedFlow()

    val uiState: StateFlow<RecognitionUiState> = combine(
        sessionState,
        recognitionRepository.liveAmplitude,
        recognitionRepository.observeHistory().catch { emit(emptyList()) }
    ) { session, amplitude, history ->
        RecognitionUiState(
            phase = session.phase,
            amplitude = amplitude,
            statusHint = session.statusHint,
            matchedRecord = session.matchedRecord,
            matchedSong = session.matchedSong,
            queryText = session.queryText,
            history = history,
            editablePlaylists = session.editablePlaylists,
            isLoadingPlaylists = session.isLoadingPlaylists,
            pendingPlaylistRecord = session.pendingPlaylistRecord,
            errorMessage = session.errorMessage
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = RecognitionUiState()
    )

    fun updateQueryText(text: String) {
        sessionState.update { it.copy(queryText = text) }
    }

    fun startMicrophoneRecognition() {
        if (sessionState.value.phase == RecognitionPhase.LISTENING) return
        recognizeJob?.cancel()
        recognizeJob = viewModelScope.launch {
            sessionState.update {
                it.copy(
                    phase = RecognitionPhase.LISTENING,
                    statusHint = appLocaleManager.getString(R.string.rec_hint_listening),
                    matchedRecord = null,
                    matchedSong = null,
                    errorMessage = null
                )
            }
            val outcome = recognitionRepository.recognizeFromMicrophone()
            handleOutcome(outcome)
        }
    }

    fun stopListeningEarly() {
        if (sessionState.value.phase == RecognitionPhase.LISTENING) {
            sessionState.update {
                it.copy(
                    phase = RecognitionPhase.MATCHING,
                    statusHint = appLocaleManager.getString(R.string.rec_hint_analyzing)
                )
            }
            recognitionRepository.stopListeningEarly()
        }
    }

    fun cancelRecognition() {
        recognizeJob?.cancel()
        recognitionRepository.cancelCapture()
        sessionState.update {
            it.copy(
                phase = RecognitionPhase.IDLE,
                statusHint = appLocaleManager.getString(R.string.rec_hint_idle),
                errorMessage = null
            )
        }
    }

    fun recognizeByQuery(query: String = sessionState.value.queryText) {
        val clean = query.trim()
        if (clean.isBlank()) {
            _events.tryEmit(
                RecognitionUiEvent.ShowMessage(appLocaleManager.getString(R.string.rec_hint_query_prompt))
            )
            return
        }
        recognizeJob?.cancel()
        recognizeJob = viewModelScope.launch {
            sessionState.update {
                it.copy(
                    phase = RecognitionPhase.MATCHING,
                    statusHint = appLocaleManager.getString(R.string.rec_hint_matching),
                    errorMessage = null
                )
            }
            val outcome = recognitionRepository.recognizeByQuery(clean)
            handleOutcome(outcome)
        }
    }

    private fun handleOutcome(outcome: RecognitionOutcome) {
        when (outcome) {
            is RecognitionOutcome.Matched -> {
                sessionState.update {
                    it.copy(
                        phase = RecognitionPhase.RESULT,
                        statusHint = appLocaleManager.getString(R.string.rec_hint_matched),
                        matchedRecord = outcome.record,
                        matchedSong = outcome.song,
                        errorMessage = null
                    )
                }
            }
            is RecognitionOutcome.LowAudio -> {
                sessionState.update {
                    it.copy(
                        phase = RecognitionPhase.ERROR,
                        statusHint = outcome.message,
                        errorMessage = outcome.message
                    )
                }
            }
            is RecognitionOutcome.NoMatch -> {
                sessionState.update {
                    it.copy(
                        phase = RecognitionPhase.ERROR,
                        statusHint = outcome.message,
                        errorMessage = outcome.message
                    )
                }
            }
            is RecognitionOutcome.Error -> {
                sessionState.update {
                    it.copy(
                        phase = RecognitionPhase.ERROR,
                        statusHint = outcome.message,
                        errorMessage = outcome.message
                    )
                }
            }
        }
    }

    fun playRecord(record: RecognitionRecord) {
        viewModelScope.launch {
            val song = recognitionRepository.resolveSong(record)
            if (song == null || song.audioUrl.isBlank() &&
                song.audioUrls.normal.isBlank() &&
                song.audioUrls.high.isBlank() &&
                song.audioUrls.lossless.isBlank()
            ) {
                _events.tryEmit(
                    RecognitionUiEvent.ShowMessage(
                        appLocaleManager.getString(R.string.rec_no_stream_source, record.title)
                    )
                )
                return@launch
            }
            playbackController.playSong(
                song = song,
                queue = listOf(song),
                sourceTitle = appLocaleManager.getString(R.string.rec_source_title)
            )
            _events.tryEmit(RecognitionUiEvent.OpenPlayer)
        }
    }

    fun requestAddToPlaylist(record: RecognitionRecord) {
        val perm = accessControlManager.check(AppPermission.MANAGE_PERSONAL_LIBRARY, emitDenialEvent = true)
        if (perm is PermissionCheckResult.Denied) {
            _events.tryEmit(RecognitionUiEvent.ShowMessage(perm.localizedWith(appLocaleManager).message))
            return
        }
        sessionState.update {
            it.copy(pendingPlaylistRecord = record, isLoadingPlaylists = true)
        }
        viewModelScope.launch {
            recognitionRepository.loadEditablePlaylists()
                .onSuccess { list ->
                    sessionState.update {
                        it.copy(editablePlaylists = list, isLoadingPlaylists = false)
                    }
                }
                .onFailure { err ->
                    sessionState.update {
                        it.copy(isLoadingPlaylists = false, pendingPlaylistRecord = null)
                    }
                    _events.tryEmit(
                        RecognitionUiEvent.ShowMessage(
                            err.message ?: appLocaleManager.getString(R.string.rec_load_playlists_failed)
                        )
                    )
                }
        }
    }

    fun dismissPlaylistPicker() {
        sessionState.update { it.copy(pendingPlaylistRecord = null) }
    }

    fun confirmAddToPlaylist(playlist: Playlist) {
        val target = sessionState.value.pendingPlaylistRecord ?: return
        sessionState.update { it.copy(pendingPlaylistRecord = null) }
        viewModelScope.launch {
            recognitionRepository.addRecordToPlaylist(target, playlist.id)
                .onSuccess { added ->
                    val msg = if (added) {
                        appLocaleManager.getString(R.string.rec_added_to_playlist, target.title, playlist.name)
                    } else {
                        appLocaleManager.getString(R.string.rec_already_in_playlist, target.title, playlist.name)
                    }
                    _events.tryEmit(RecognitionUiEvent.ShowMessage(msg))
                }
                .onFailure { err ->
                    _events.tryEmit(
                        RecognitionUiEvent.ShowMessage(
                            err.message ?: appLocaleManager.getString(R.string.rec_add_playlist_failed)
                        )
                    )
                }
        }
    }

    fun deleteHistoryItem(id: Long) {
        viewModelScope.launch {
            recognitionRepository.deleteHistoryItem(id)
        }
    }

    fun clearHistory() {
        viewModelScope.launch {
            recognitionRepository.clearHistory()
            _events.tryEmit(
                RecognitionUiEvent.ShowMessage(appLocaleManager.getString(R.string.rec_history_cleared))
            )
        }
    }

    override fun onCleared() {
        recognitionRepository.cancelCapture()
    }
}
