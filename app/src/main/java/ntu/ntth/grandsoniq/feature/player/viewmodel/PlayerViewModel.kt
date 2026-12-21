package ntu.ntth.grandsoniq.feature.player.viewmodel

import android.content.Context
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
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.SetOptions
import ntu.ntth.grandsoniq.R
import ntu.ntth.grandsoniq.feature.social.data.MusicDnaRepository
import ntu.ntth.grandsoniq.core.audio.AudioOutputDeviceInfo
import ntu.ntth.grandsoniq.core.audio.AudioOutputManager
import ntu.ntth.grandsoniq.core.audio.AudioOutputPickerLaunchResult
import ntu.ntth.grandsoniq.core.audio.AudioQuality
import ntu.ntth.grandsoniq.core.audio.CrossfadeConfig
import ntu.ntth.grandsoniq.core.audio.EqualizerState
import ntu.ntth.grandsoniq.core.audio.ReplayGainState
import ntu.ntth.grandsoniq.core.audio.SleepTimerManager
import ntu.ntth.grandsoniq.core.audio.availableAudioQualities
import ntu.ntth.grandsoniq.core.audio.resolveEffectiveQuality
import ntu.ntth.grandsoniq.core.audio.SleepTimerPreset
import ntu.ntth.grandsoniq.core.auth.AccessControlManager
import ntu.ntth.grandsoniq.core.auth.AppPermission
import ntu.ntth.grandsoniq.core.auth.PermissionCheckResult
import ntu.ntth.grandsoniq.core.common.GrandSoniqShareLinks
import ntu.ntth.grandsoniq.core.locale.AppLocaleManager
import ntu.ntth.grandsoniq.core.model.Artist
import ntu.ntth.grandsoniq.core.model.Playlist
import ntu.ntth.grandsoniq.core.model.Publisher
import ntu.ntth.grandsoniq.core.model.Song
import ntu.ntth.grandsoniq.core.network.NetworkMonitor
import ntu.ntth.grandsoniq.feature.media.data.LyricLine
import ntu.ntth.grandsoniq.feature.media.data.LyricsRepository
import ntu.ntth.grandsoniq.feature.offline.data.OfflineRepository
import ntu.ntth.grandsoniq.feature.library.data.OfflineMusicRepository
import ntu.ntth.grandsoniq.feature.auth.data.BillingRepository
import ntu.ntth.grandsoniq.feature.player.data.PlayerRepository
import ntu.ntth.grandsoniq.feature.player.data.PlayerRepositoryImpl
import ntu.ntth.grandsoniq.feature.player.service.AudioEngineHost
import ntu.ntth.grandsoniq.feature.player.service.PlaybackController
import ntu.ntth.grandsoniq.feature.player.service.QueueAddResult
import ntu.ntth.grandsoniq.feature.settings.data.SettingsRepository
import javax.inject.Inject

@HiltViewModel
class PlayerViewModel @Inject constructor(
    private val playbackController: PlaybackController,
    private val playerRepository: PlayerRepository,
    private val lyricsRepository: LyricsRepository,
    private val sleepTimerManager: SleepTimerManager,
    private val offlineRepository: OfflineRepository,
    private val offlineMusicRepository: OfflineMusicRepository,
    private val billingRepository: BillingRepository,
    private val settingsRepository: SettingsRepository,
    private val networkMonitor: NetworkMonitor,
    private val accessControlManager: AccessControlManager,
    private val audioEngineHost: AudioEngineHost,
    private val audioOutputManager: AudioOutputManager,
    private val appLocaleManager: AppLocaleManager
) : ViewModel() {

    private val musicDnaRepository = MusicDnaRepository(FirebaseAuth.getInstance(), FirebaseFirestore.getInstance())
    private var lastRecordedPlayKey: String? = null
    val offlinePlaybackAccess = billingRepository.offlinePlaybackAccess

    private data class AudioDspUiBundle(
        val eqState: EqualizerState = EqualizerState(),
        val crossfadeConfig: CrossfadeConfig = CrossfadeConfig(),
        val replayGainState: ReplayGainState = ReplayGainState(),
        val outputDevice: AudioOutputDeviceInfo = AudioOutputDeviceInfo()
    )

    private data class PlayerAuxState(
        val playlists: List<Playlist> = emptyList(),
        val isLoadingPlaylists: Boolean = false,
        val downloadedIds: Set<String> = emptySet(),
        val downloadingIds: Set<String> = emptySet(),
        val isOnline: Boolean = true,
        val dsp: AudioDspUiBundle = AudioDspUiBundle(),
        val followingArtistIds: Set<String> = emptySet(),
        val songArtists: SongArtistsCache = SongArtistsCache()
    )

    private data class SongArtistsCache(
        val songId: String = "",
        val artists: List<Artist> = emptyList(),
        val publisher: Publisher? = null,
        val isLoading: Boolean = false,
        val isLoaded: Boolean = false
    )

    private data class ParsedLyricsCache(
        val songId: String = "",
        val rawLyrics: String = "",
        val lines: List<LyricLine> = emptyList(),
        val hasSyncedLyrics: Boolean = false
    )

    private val localFavoriteOverrides = MutableStateFlow<Map<String, Boolean>>(emptyMap())
    private val localFollowOverrides = MutableStateFlow<Map<String, Boolean>>(emptyMap())
    private val userPlaylistsState = MutableStateFlow<List<Playlist>>(emptyList())
    private val isLoadingPlaylistsState = MutableStateFlow(false)
    private val parsedLyricsState = MutableStateFlow(ParsedLyricsCache())
    private val songArtistsState = MutableStateFlow(SongArtistsCache())
    private val _inspectedCredits = MutableStateFlow(InspectedSongCreditsState())
    val inspectedCredits: StateFlow<InspectedSongCreditsState> = _inspectedCredits.asStateFlow()
    private var loadArtistsJob: Job? = null
    private var loadInspectedCreditsJob: Job? = null
    private var isSavingQueuePlaylist = false

    private val _events = MutableSharedFlow<PlayerUiEvent>(extraBufferCapacity = 4)
    val events: SharedFlow<PlayerUiEvent> = _events.asSharedFlow()

    private val remoteFavoriteIdsFlow = playerRepository.observeFavoriteSongIds()
        .catch { emit(emptySet()) }

    private val remoteFollowingArtistIdsFlow = playerRepository.observeFollowingArtistIds()
        .catch { emit(emptySet()) }

    private val effectiveFavoriteIdsFlow = combine(
        remoteFavoriteIdsFlow,
        localFavoriteOverrides
    ) { remoteIds, overrides ->
        val merged = remoteIds.toMutableSet()
        overrides.forEach { (songId, isFav) ->
            if (isFav) merged += songId else merged -= songId
        }
        merged.toSet()
    }

    private val effectiveFollowingArtistIdsFlow = combine(
        remoteFollowingArtistIdsFlow,
        localFollowOverrides
    ) { remoteIds, overrides ->
        val merged = remoteIds.toMutableSet()
        overrides.forEach { (artistId, isFollowing) ->
            if (isFollowing) merged += artistId else merged -= artistId
        }
        merged.toSet()
    }

    private val dspBundleFlow = combine(
        audioEngineHost.equalizerController.state,
        audioEngineHost.crossfadeController.config,
        audioEngineHost.replayGainController.state,
        audioOutputManager.currentDevice
    ) { eqState, cfConfig, rgState, outputDevice ->
        AudioDspUiBundle(
            eqState = eqState,
            crossfadeConfig = cfConfig,
            replayGainState = rgState,
            outputDevice = outputDevice
        )
    }

    private val baseUiState: StateFlow<PlayerUiState> = combine(
        playbackController.snapshot,
        sleepTimerManager.state,
        effectiveFavoriteIdsFlow,
        parsedLyricsState,
        combine(
            combine(
                userPlaylistsState,
                isLoadingPlaylistsState,
                combine(
                    offlineRepository.observeDownloadedSongIds().catch { emit(emptySet()) },
                    offlineMusicRepository.downloadedSongIds
                ) { roomIds, legacyIds -> roomIds + legacyIds },
                offlineRepository.downloadingSongIds,
                networkMonitor.status.map { it.isOnline }.distinctUntilChanged()
            ) { playlists, loading, downloadedIds, downloadingIds, isOnline ->
                PlayerAuxState(
                    playlists = playlists,
                    isLoadingPlaylists = loading,
                    downloadedIds = downloadedIds,
                    downloadingIds = downloadingIds,
                    isOnline = isOnline
                )
            },
            dspBundleFlow,
            effectiveFollowingArtistIdsFlow,
            songArtistsState
        ) { aux, dsp, followingArtistIds, artistsCache ->
            aux.copy(
                dsp = dsp,
                followingArtistIds = followingArtistIds,
                songArtists = artistsCache
            )
        }
    ) { snapshot, sleepTimer, favoriteIds, lyricsCache, aux ->
        val currentSong = snapshot.currentSong
        val lines = if (currentSong != null && lyricsCache.songId == currentSong.id) {
            lyricsCache.lines
        } else {
            emptyList()
        }
        val hasSynced = if (currentSong != null && lyricsCache.songId == currentSong.id) {
            lyricsCache.hasSyncedLyrics
        } else {
            false
        }
        val activeLyricIndex = if (lines.isNotEmpty() && hasSynced) {
            lyricsRepository.findActiveLineIndex(lines, snapshot.currentPositionMs)
        } else {
            -1
        }
        PlayerUiState(
            currentSong = currentSong,
            queue = snapshot.queue,
            currentIndex = snapshot.currentIndex,
            isPlaying = snapshot.isPlaying,
            isBuffering = snapshot.isBuffering,
            isShuffle = snapshot.isShuffle,
            repeatMode = snapshot.repeatMode,
            autoplayEnabled = snapshot.autoplayEnabled,
            currentPositionMs = snapshot.currentPositionMs,
            durationMs = snapshot.durationMs,
            progress = snapshot.progress,
            sourceTitle = snapshot.sourceTitle,
            audioQuality = snapshot.audioQuality,
            effectiveQuality = snapshot.actualCurrentQuality,
            dataSaverEnabled = snapshot.dataSaverEnabled,
            isFavorite = currentSong != null && currentSong.id in favoriteIds,
            favoriteSongIds = favoriteIds,
            downloadedSongIds = aux.downloadedIds,
            downloadingSongIds = aux.downloadingIds,
            isOnline = aux.isOnline,
            sleepTimer = sleepTimer,
            lyrics = lines,
            hasSyncedLyrics = hasSynced,
            activeLyricIndex = activeLyricIndex,
            userPlaylists = aux.playlists,
            isLoadingPlaylists = aux.isLoadingPlaylists,
            songArtists = if (currentSong != null && aux.songArtists.songId == currentSong.id) {
                aux.songArtists.artists
            } else {
                emptyList()
            },
            songPublisher = if (currentSong != null && aux.songArtists.songId == currentSong.id) {
                aux.songArtists.publisher ?: currentSong.publisher
            } else {
                currentSong?.publisher
            },
            songArtistsSongId = if (currentSong != null) aux.songArtists.songId else "",
            isLoadingSongArtists = currentSong != null &&
                aux.songArtists.songId == currentSong.id &&
                aux.songArtists.isLoading,
            followingArtistIds = aux.followingArtistIds,
            equalizerState = aux.dsp.eqState,
            crossfadeSeconds = aux.dsp.crossfadeConfig.crossfadeSeconds,
            gaplessEnabled = aux.dsp.crossfadeConfig.gaplessEnabled,
            replayGainState = aux.dsp.replayGainState,
            outputDeviceLabel = aux.dsp.outputDevice.label,
            isExternalOutputDevice = aux.dsp.outputDevice.isExternal,
            isBluetoothOutputDevice = aux.dsp.outputDevice.isBluetooth,
            errorMessage = snapshot.errorMessage,
            offlinePlaybackNotice = snapshot.offlinePlaybackNotice
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = PlayerUiState()
    )

    val uiState: StateFlow<PlayerUiState> = combine(
        baseUiState,
        billingRepository.offlinePlaybackAccess,
        settingsRepository.privateListeningEnabled
    ) { state, access, isPrivate ->
        state.copy(
            offlinePlaybackAccess = access,
            isPrivateListening = isPrivate
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = PlayerUiState()
    )

    init {
        observeCurrentSongChanges()
    }

    private fun observeCurrentSongChanges() {
        viewModelScope.launch {
            playbackController.snapshot
                .map { it.currentSong }
                .distinctUntilChangedBy { song -> song?.id to song?.lyrics }
                .collect { song ->
                    if (song == null) {
                        parsedLyricsState.value = ParsedLyricsCache()
                        return@collect
                    }
                    val parsedLines = lyricsRepository.parseLyrics(song.lyrics)
                    parsedLyricsState.value = ParsedLyricsCache(
                        songId = song.id,
                        rawLyrics = song.lyrics,
                        lines = parsedLines,
                        hasSyncedLyrics = lyricsRepository.isSyncedLyrics(parsedLines)
                    )
                }
        }

        viewModelScope.launch {
            playbackController.snapshot
                .map { it.currentSong?.id }
                .distinctUntilChanged()
                .filterNotNull()
                .collect { songId ->
                    playerRepository.incrementPlayCount(songId)
                    val isPrivate = runCatching {
                        settingsRepository.privateListeningEnabled.first()
                    }.getOrDefault(false)
                    if (!isPrivate) {
                        playerRepository.recordRecentSong(songId)
                    }
                }
        }
        // 3. Đồng bộ trạng thái "Đang nghe" lên Tab Bạn bè & tính lượt nghe hợp lệ (>= 30s) cho Music DNA
        viewModelScope.launch {
            playbackController.snapshot.collect { snap ->
                val song = snap.currentSong
                val uid = FirebaseAuth.getInstance().currentUser?.uid ?: return@collect
                val isPrivate = runCatching {
                    settingsRepository.privateListeningEnabled.first()
                }.getOrDefault(false)

                // Cập nhật trạng thái đang nghe hiển thị trên Card Bạn bè
                val statusUpdates = if (song != null && snap.isPlaying && !isPrivate) {
                    mapOf(
                        "isPrivateListening" to false,
                        "currentSongId" to song.id,
                        "currentSongTitle" to song.title,
                        "currentSongArtist" to song.artistName.ifBlank { appLocaleManager.getString(R.string.common_artist) }
                    )
                } else {
                    mapOf(
                        "isPrivateListening" to isPrivate,
                        "currentSongId" to null,
                        "currentSongTitle" to null,
                        "currentSongArtist" to null
                    )
                }
                FirebaseFirestore.getInstance().collection("users").document(uid)
                    .set(statusUpdates, SetOptions.merge())

                // Ghi nhận Music DNA khi nghe thực tế >= 30 giây (mỗi lượt nghe ghi 1 lần)
                val playKey = "${song?.id}_${snap.currentIndex}"
                if (song != null && snap.isPlaying && !isPrivate &&
                    snap.currentPositionMs >= 30_000L && lastRecordedPlayKey != playKey
                ) {
                    lastRecordedPlayKey = playKey
                    musicDnaRepository.recordValidPlayIfEligible(
                        songId = song.id,
                        artistName = song.artistName.ifBlank { appLocaleManager.getString(R.string.common_artist) },
                        genre = "V-Pop",
                        actualPlayedMs = snap.currentPositionMs
                    )
                }
            }
        }
    }

    fun playSong(
        song: Song,
        queue: List<Song> = listOf(song),
        sourceTitle: String = ""
    ) {
        playbackController.playSong(song = song, queue = queue, sourceTitle = sourceTitle)
    }

    fun playQueue(
        songs: List<Song>,
        startSong: Song? = null,
        sourceTitle: String = ""
    ) {
        if (songs.isEmpty()) return
        val targetSong = startSong ?: songs.first()
        playbackController.playSong(song = targetSong, queue = songs, sourceTitle = sourceTitle)
    }

    fun togglePlayPause() {
        playbackController.togglePlayPause()
    }

    fun refreshAudioOutputDevice() {
        audioOutputManager.refreshCurrentDevice()
    }

    fun openAudioOutputPicker(context: Context) {
        val result = audioOutputManager.openSystemOutputPicker(context)
        if (result is AudioOutputPickerLaunchResult.Failed) {
            _events.tryEmit(PlayerUiEvent.ShowMessage(result.message))
        }
    }

    fun seekTo(positionMs: Long) {
        playbackController.seekTo(positionMs)
    }

    fun skipNext() {
        playbackController.skipNext()
    }

    fun skipPrevious() {
        playbackController.skipPrevious()
    }

    fun toggleShuffle() {
        playbackController.toggleShuffle()
    }

    fun cycleRepeatMode() {
        playbackController.cycleRepeatMode()
    }

    fun setAudioQuality(quality: AudioQuality) {
        val currentSong = uiState.value.currentSong
        if (currentSong != null && quality !in currentSong.availableAudioQualities()) {
            _events.tryEmit(
                PlayerUiEvent.ShowMessage(
                    appLocaleManager.getString(
                        R.string.player_quality_unavailable,
                        appLocaleManager.getString(quality.labelRes)
                    )
                )
            )
            return
        }
        val permission = accessControlManager.checkAudioQuality(quality, emitDenialEvent = true)
        if (permission is PermissionCheckResult.Denied) {
            _events.tryEmit(PlayerUiEvent.ShowMessage(permission.localizedWith(appLocaleManager).message))
            return
        }
        playbackController.setAudioQuality(quality)
        viewModelScope.launch {
            settingsRepository.setAudioQuality(quality)
        }
        val resolvedQuality = currentSong?.resolveEffectiveQuality(quality, uiState.value.dataSaverEnabled)
            ?: AudioQuality.effectiveStreamQuality(quality, uiState.value.dataSaverEnabled)
        val suffix = if (uiState.value.dataSaverEnabled && quality != AudioQuality.NORMAL) {
            appLocaleManager.getString(
                R.string.player_data_saver_limit_suffix,
                appLocaleManager.getString(resolvedQuality.labelRes)
            )
        } else {
            ""
        }
        _events.tryEmit(
            PlayerUiEvent.ShowMessage(
                appLocaleManager.getString(
                    R.string.player_quality_changed,
                    appLocaleManager.getString(quality.labelRes),
                    suffix
                )
            )
        )
    }

    fun selectSleepTimerPreset(preset: SleepTimerPreset) {
        sleepTimerManager.selectPreset(preset)
        playbackController.refreshPreparedNextTrack()
        val persistedEndMs = when (preset) {
            SleepTimerPreset.FIFTEEN_MINUTES -> System.currentTimeMillis() + 15 * 60_000L
            SleepTimerPreset.THIRTY_MINUTES -> System.currentTimeMillis() + 30 * 60_000L
            SleepTimerPreset.FORTY_FIVE_MINUTES -> System.currentTimeMillis() + 45 * 60_000L
            SleepTimerPreset.SIXTY_MINUTES -> System.currentTimeMillis() + 60 * 60_000L
            SleepTimerPreset.END_OF_SONG,
            SleepTimerPreset.OFF -> null
        }
        viewModelScope.launch {
            settingsRepository.updatePlayerPreferences { it.copy(sleepTimerEndMs = persistedEndMs) }
        }
        val message = when (preset) {
            SleepTimerPreset.OFF -> appLocaleManager.getString(R.string.player_timer_off_msg)
            SleepTimerPreset.END_OF_SONG -> appLocaleManager.getString(R.string.player_timer_end_of_song_msg)
            else -> appLocaleManager.getString(
                R.string.player_timer_set_msg,
                appLocaleManager.getString(preset.labelRes)
            )
        }
        _events.tryEmit(PlayerUiEvent.ShowMessage(message))
    }

    fun setEqualizerEnabled(enabled: Boolean) {
        audioEngineHost.equalizerController.setEnabled(enabled)
        viewModelScope.launch {
            settingsRepository.updatePlayerPreferences { it.copy(equalizerEnabled = enabled) }
        }
    }

    fun selectEqualizerPreset(presetName: String) {
        audioEngineHost.equalizerController.selectPreset(presetName)
        val encoded = audioEngineHost.equalizerController.encodeCurrentBandsJson()
        val enabled = audioEngineHost.equalizerController.state.value.enabled
        viewModelScope.launch {
            settingsRepository.updatePlayerPreferences {
                it.copy(equalizerEnabled = enabled, eqPreset = presetName, eqBandsJson = encoded)
            }
        }
    }

    fun setEqualizerBandLevel(bandIndex: Int, levelMb: Int) {
        audioEngineHost.equalizerController.setBandLevel(bandIndex, levelMb)
        val state = audioEngineHost.equalizerController.state.value
        val encoded = audioEngineHost.equalizerController.encodeCurrentBandsJson()
        viewModelScope.launch {
            settingsRepository.updatePlayerPreferences {
                it.copy(equalizerEnabled = state.enabled, eqPreset = state.presetName, eqBandsJson = encoded)
            }
        }
    }

    fun resetEqualizerFlat() {
        audioEngineHost.equalizerController.resetToFlat()
        val encoded = audioEngineHost.equalizerController.encodeCurrentBandsJson()
        viewModelScope.launch {
            settingsRepository.updatePlayerPreferences {
                it.copy(eqPreset = ntu.ntth.grandsoniq.core.audio.EqualizerController.PRESET_FLAT, eqBandsJson = encoded)
            }
        }
    }

    fun setCrossfadeSeconds(seconds: Int) {
        val clamped = seconds.coerceIn(0, 12)
        val gapless = audioEngineHost.crossfadeController.config.value.gaplessEnabled
        audioEngineHost.crossfadeController.updateSettings(clamped, gapless)
        playbackController.refreshPreparedNextTrack()
        viewModelScope.launch {
            settingsRepository.updatePlayerPreferences { it.copy(crossfadeSeconds = clamped) }
        }
    }

    fun setGaplessEnabled(enabled: Boolean) {
        val cfSeconds = audioEngineHost.crossfadeController.config.value.crossfadeSeconds
        audioEngineHost.crossfadeController.updateSettings(cfSeconds, enabled)
        playbackController.refreshPreparedNextTrack()
        viewModelScope.launch {
            settingsRepository.updatePlayerPreferences { it.copy(gaplessEnabled = enabled) }
        }
    }

    fun setReplayGainEnabled(enabled: Boolean) {
        audioEngineHost.replayGainController.setEnabled(enabled)
        audioEngineHost.refreshVolumeScale()
        viewModelScope.launch {
            settingsRepository.updatePlayerPreferences { it.copy(replayGainEnabled = enabled) }
        }
    }

    fun toggleFavorite(targetSong: Song? = null) {
        val permission = accessControlManager.check(AppPermission.MANAGE_PERSONAL_LIBRARY, emitDenialEvent = true)
        if (permission is PermissionCheckResult.Denied) {
            _events.tryEmit(PlayerUiEvent.ShowMessage(permission.localizedWith(appLocaleManager).message))
            return
        }
        val song = targetSong ?: uiState.value.currentSong ?: return
        val currentlyFavorite = song.id in uiState.value.favoriteSongIds
        val optimisticNext = !currentlyFavorite

        localFavoriteOverrides.update { it + (song.id to optimisticNext) }

        viewModelScope.launch {
            playerRepository.toggleFavoriteSong(song.id)
                .onSuccess { confirmed ->
                    localFavoriteOverrides.update { it - song.id }
                    val msg = if (confirmed) {
                        appLocaleManager.getString(R.string.player_fav_added, song.title)
                    } else {
                        appLocaleManager.getString(R.string.player_fav_removed, song.title)
                    }
                    _events.tryEmit(PlayerUiEvent.ShowMessage(msg))
                }
                .onFailure {
                    // Giữ trải nghiệm mượt nếu thiết bị offline / chưa mở quyền ghi Firestore, vẫn báo nhẹ cho user
                    _events.tryEmit(
                        PlayerUiEvent.ShowMessage(
                            appLocaleManager.getString(
                                if (optimisticNext) R.string.player_local_fav_added else R.string.player_local_fav_removed
                            )
                        )
                    )
                }
        }
    }

    fun loadArtistsForSong(song: Song) {
        val currentCache = songArtistsState.value
        if (currentCache.songId == song.id && (currentCache.isLoading || currentCache.isLoaded)) {
            return
        }
        val fallbackArtists = PlayerRepositoryImpl.mergeResolvedArtists(song, emptyMap())
        songArtistsState.value = SongArtistsCache(
            songId = song.id,
            artists = fallbackArtists,
            publisher = song.publisher,
            isLoading = true,
            isLoaded = false
        )
        loadArtistsJob?.cancel()
        loadArtistsJob = viewModelScope.launch {
            playerRepository.getCreditsForSong(song)
                .onSuccess { credits ->
                    if (songArtistsState.value.songId == song.id) {
                        songArtistsState.value = SongArtistsCache(
                            songId = song.id,
                            artists = credits.artists,
                            publisher = credits.publisher ?: song.publisher,
                            isLoading = false,
                            isLoaded = true
                        )
                    }
                }
                .onFailure {
                    if (songArtistsState.value.songId == song.id) {
                        songArtistsState.value = songArtistsState.value.copy(
                            isLoading = false,
                            isLoaded = true
                        )
                    }
                }
        }
    }

    fun openCreditsSheetForSong(song: Song) {
        val existingCurrent = songArtistsState.value
        if (existingCurrent.songId == song.id && existingCurrent.isLoaded) {
            _inspectedCredits.value = InspectedSongCreditsState(
                song = song,
                artists = existingCurrent.artists,
                publisher = existingCurrent.publisher ?: song.publisher,
                isLoading = false
            )
            return
        }
        val fallbackArtists = PlayerRepositoryImpl.mergeResolvedArtists(song, emptyMap())
        _inspectedCredits.value = InspectedSongCreditsState(
            song = song,
            artists = fallbackArtists,
            publisher = song.publisher,
            isLoading = true
        )
        loadInspectedCreditsJob?.cancel()
        loadInspectedCreditsJob = viewModelScope.launch {
            playerRepository.getCreditsForSong(song)
                .onSuccess { credits ->
                    if (_inspectedCredits.value.song?.id == song.id) {
                        _inspectedCredits.value = InspectedSongCreditsState(
                            song = song,
                            artists = credits.artists,
                            publisher = credits.publisher ?: song.publisher,
                            isLoading = false
                        )
                    }
                }
                .onFailure {
                    if (_inspectedCredits.value.song?.id == song.id) {
                        _inspectedCredits.value = _inspectedCredits.value.copy(isLoading = false)
                    }
                }
        }
    }

    fun closeCreditsSheetForSong() {
        loadInspectedCreditsJob?.cancel()
        _inspectedCredits.value = InspectedSongCreditsState()
    }

    fun toggleFollowArtist(artist: Artist) {
        if (artist.id.isBlank()) {
            _events.tryEmit(PlayerUiEvent.ShowMessage(appLocaleManager.getString(R.string.player_artist_no_profile)))
            return
        }
        val permission = accessControlManager.check(AppPermission.SOCIAL_INTERACT, emitDenialEvent = true)
        if (permission is PermissionCheckResult.Denied) {
            _events.tryEmit(PlayerUiEvent.ShowMessage(permission.localizedWith(appLocaleManager).message))
            return
        }
        val currentlyFollowing = artist.id in uiState.value.followingArtistIds
        val optimisticNext = !currentlyFollowing
        localFollowOverrides.update { it + (artist.id to optimisticNext) }

        viewModelScope.launch {
            playerRepository.toggleFollowArtist(artist.id)
                .onSuccess { confirmed ->
                    localFollowOverrides.update { it - artist.id }
                    val msg = if (confirmed) {
                        appLocaleManager.getString(R.string.artist_followed_msg, artist.name)
                    } else {
                        appLocaleManager.getString(R.string.artist_unfollowed_msg, artist.name)
                    }
                    _events.tryEmit(PlayerUiEvent.ShowMessage(msg))
                }
                .onFailure { error ->
                    localFollowOverrides.update { it - artist.id }
                    _events.tryEmit(
                        PlayerUiEvent.ShowMessage(
                            error.message ?: appLocaleManager.getString(R.string.artist_follow_failed_msg)
                        )
                    )
                }
        }
    }

    fun addToQueue(song: Song) {
        when (playbackController.enqueueSong(song)) {
            QueueAddResult.ADDED_TO_QUEUE ->
                _events.tryEmit(PlayerUiEvent.ShowMessage(appLocaleManager.getString(R.string.queue_added)))
            QueueAddResult.STARTED_PLAYBACK ->
                _events.tryEmit(PlayerUiEvent.ShowMessage(appLocaleManager.getString(R.string.queue_started_playback, song.title)))
            QueueAddResult.ALREADY_IN_QUEUE ->
                _events.tryEmit(PlayerUiEvent.ShowMessage(appLocaleManager.getString(R.string.queue_already_in_queue, song.title)))
        }
    }

    fun playNextInQueue(song: Song) {
        playbackController.playNextInQueue(song)
        _events.tryEmit(PlayerUiEvent.ShowMessage(appLocaleManager.getString(R.string.player_play_next_msg, song.title)))
    }

    fun downloadSong(targetSong: Song? = null) {
        val song = targetSong ?: uiState.value.currentSong ?: return
        if (song.id in offlineRepository.downloadingSongIds.value) {
            _events.tryEmit(PlayerUiEvent.ShowMessage(appLocaleManager.getString(R.string.player_song_downloading_msg, song.title)))
            return
        }
        viewModelScope.launch {
            _events.tryEmit(PlayerUiEvent.ShowMessage(appLocaleManager.getString(R.string.player_song_downloading_start, song.title)))
            offlineRepository.downloadSong(song)
                .onSuccess {
                    _events.tryEmit(PlayerUiEvent.ShowMessage(appLocaleManager.getString(R.string.player_song_download_done, song.title)))
                }
                .onFailure { error ->
                    _events.tryEmit(
                        PlayerUiEvent.ShowMessage(
                            error.message ?: appLocaleManager.getString(R.string.player_song_download_err)
                        )
                    )
                }
        }
    }

    fun deleteDownloadedSong(targetSong: Song? = null) {
        val song = targetSong ?: uiState.value.currentSong ?: return
        viewModelScope.launch {
            runCatching {
                offlineRepository.deleteDownloadedSong(song.id)
                if (song.id in offlineMusicRepository.downloadedSongIds.value) {
                    offlineMusicRepository.toggle(listOf(song))
                }
            }
                .onSuccess {
                    _events.tryEmit(PlayerUiEvent.ShowMessage(appLocaleManager.getString(R.string.player_song_download_deleted, song.title)))
                }
                .onFailure { error ->
                    _events.tryEmit(
                        PlayerUiEvent.ShowMessage(
                            error.message ?: appLocaleManager.getString(R.string.player_song_download_delete_err)
                        )
                    )
                }
        }
    }

    fun removeFromQueue(index: Int) {
        playbackController.removeFromQueue(index)
    }

    fun moveQueueItem(fromIndex: Int, toIndex: Int) {
        playbackController.moveQueueItem(fromIndex, toIndex)
    }

    fun setAutoplayEnabled(enabled: Boolean) {
        playbackController.setAutoplayEnabled(enabled)
        viewModelScope.launch {
            settingsRepository.updatePlayerPreferences { it.copy(autoplayEnabled = enabled) }
        }
        _events.tryEmit(
            PlayerUiEvent.ShowMessage(
                appLocaleManager.getString(
                    if (enabled) R.string.player_autoplay_on else R.string.player_autoplay_off
                )
            )
        )
    }

    fun saveQueueAsPlaylist(name: String, description: String, isPublic: Boolean) {
        if (isSavingQueuePlaylist) return
        val currentQueue = uiState.value.queue
        if (currentQueue.isEmpty()) {
            _events.tryEmit(PlayerUiEvent.ShowMessage(appLocaleManager.getString(R.string.player_queue_empty_msg)))
            return
        }
        val coverUrl = uiState.value.currentSong?.coverUrl?.takeIf { it.isNotBlank() }
            ?: currentQueue.firstOrNull { it.coverUrl.isNotBlank() }?.coverUrl.orEmpty()
        isSavingQueuePlaylist = true
        viewModelScope.launch {
            try {
                playerRepository.createPlaylistFromQueue(
                    name = name,
                    description = description,
                    isPublic = isPublic,
                    songIds = currentQueue.map { it.id },
                    fallbackCoverUrl = coverUrl
                ).onSuccess { playlist ->
                    _events.tryEmit(
                        PlayerUiEvent.ShowMessage(
                            appLocaleManager.getString(
                                R.string.player_queue_saved_msg,
                                playlist.songIds.size,
                                playlist.name
                            )
                        )
                    )
                    loadUserPlaylists()
                }.onFailure { err ->
                    _events.tryEmit(
                        PlayerUiEvent.ShowMessage(
                            err.localizedMessage ?: appLocaleManager.getString(R.string.player_queue_save_err)
                        )
                    )
                }
            } finally {
                isSavingQueuePlaylist = false
            }
        }
    }

    fun playQueueAt(index: Int) {
        playbackController.playQueueAt(index)
    }

    fun loadUserPlaylists() {
        viewModelScope.launch {
            isLoadingPlaylistsState.value = true
            playerRepository.loadEditablePlaylists()
                .onSuccess { playlists ->
                    userPlaylistsState.value = playlists
                }
                .onFailure { error ->
                    _events.tryEmit(
                        PlayerUiEvent.ShowMessage(
                            error.message ?: appLocaleManager.getString(R.string.player_err_load_playlists)
                        )
                    )
                }
            isLoadingPlaylistsState.value = false
        }
    }

    fun addSongToPlaylist(playlist: Playlist, song: Song) {
        viewModelScope.launch {
            playerRepository.addSongToPlaylist(playlist.id, song.id)
                .onSuccess { added ->
                    val message = if (added) {
                        appLocaleManager.getString(R.string.player_playlist_song_added, song.title, playlist.name)
                    } else {
                        appLocaleManager.getString(R.string.player_playlist_song_exists, song.title, playlist.name)
                    }
                    _events.tryEmit(PlayerUiEvent.ShowMessage(message))
                }
                .onFailure { error ->
                    _events.tryEmit(
                        PlayerUiEvent.ShowMessage(
                            error.message ?: appLocaleManager.getString(R.string.player_err_add_to_playlist)
                        )
                    )
                }
        }
    }

    fun shareSong(song: Song? = null) {
        val target = song ?: uiState.value.currentSong ?: return
        val shareText = GrandSoniqShareLinks.songShareText(
            context = appLocaleManager.localizedContext(),
            title = target.title,
            artistName = target.artistName,
            songId = target.id
        )
        _events.tryEmit(PlayerUiEvent.ShareSong(shareText))
    }

    fun playSongById(songId: String) {
        if (songId.isBlank()) return
        viewModelScope.launch {
            playerRepository.getSongById(songId)
                .onSuccess { song -> playSong(song) }
                .onFailure { err ->
                    _events.tryEmit(
                        PlayerUiEvent.ShowMessage(
                            err.localizedMessage ?: appLocaleManager.getString(R.string.player_err_song_missing)
                        )
                    )
                }
        }
    }

    fun refreshCurrentSongDetails(songId: String) {
        viewModelScope.launch {
            playerRepository.getSongById(songId).onSuccess { freshSong ->
                if (freshSong.lyrics.isNotBlank()) {
                    val parsed = lyricsRepository.parseLyrics(freshSong.lyrics)
                    if (uiState.value.currentSong?.id == freshSong.id) {
                        parsedLyricsState.value = ParsedLyricsCache(
                            songId = freshSong.id,
                            rawLyrics = freshSong.lyrics,
                            lines = parsed,
                            hasSyncedLyrics = lyricsRepository.isSyncedLyrics(parsed)
                        )
                    }
                }
                if (uiState.value.currentSong?.id == freshSong.id &&
                    (freshSong.publisher != null || freshSong.resolvedArtistIds().isNotEmpty())
                ) {
                    val existing = songArtistsState.value
                    val needsRefresh = existing.songId != freshSong.id ||
                        (existing.publisher == null && freshSong.publisher != null) ||
                        (existing.artists.all { it.id.isBlank() } && freshSong.resolvedArtistIds().isNotEmpty())
                    if (needsRefresh) {
                        songArtistsState.value = SongArtistsCache()
                        loadArtistsForSong(freshSong)
                    }
                }
            }
        }
    }

    fun clearError() {
        playbackController.clearError()
    }
}
