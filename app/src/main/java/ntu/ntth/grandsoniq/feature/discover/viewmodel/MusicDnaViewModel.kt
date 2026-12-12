package ntu.ntth.grandsoniq.feature.discover.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import ntu.ntth.grandsoniq.R
import ntu.ntth.grandsoniq.core.locale.AppLocaleManager
import ntu.ntth.grandsoniq.feature.discover.data.MusicDnaRepository
import ntu.ntth.grandsoniq.feature.discover.data.WeeklyMusicDna
import javax.inject.Inject

internal data class MusicDnaUiState(
    val isLoading: Boolean = true,
    val dna: WeeklyMusicDna = WeeklyMusicDna(),
    val errorMessage: String? = null
)

@HiltViewModel
internal class MusicDnaViewModel @Inject constructor(
    private val musicDnaRepository: MusicDnaRepository,
    private val appLocaleManager: AppLocaleManager
) : ViewModel() {

    private val _uiState = MutableStateFlow(MusicDnaUiState())
    val uiState: StateFlow<MusicDnaUiState> = _uiState.asStateFlow()

    init {
        observeWeeklyDna()
    }

    fun refresh() {
        viewModelScope.launch {
            runCatching { musicDnaRepository.loadWeeklyMusicDna() }
                .onSuccess { dna ->
                    _uiState.update { it.copy(isLoading = false, dna = dna, errorMessage = null) }
                }
                .onFailure { err ->
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            errorMessage = err.localizedMessage
                                ?: appLocaleManager.getString(R.string.dna_load_failed)
                        )
                    }
                }
        }
    }

    private fun observeWeeklyDna() {
        viewModelScope.launch {
            musicDnaRepository.observeWeeklyMusicDna()
                .catch { err ->
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            errorMessage = err.localizedMessage
                                ?: appLocaleManager.getString(R.string.dna_load_failed)
                        )
                    }
                }
                .collect { dna ->
                    _uiState.update { it.copy(isLoading = false, dna = dna, errorMessage = null) }
                }
        }
    }
}
