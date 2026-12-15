package ntu.ntth.grandsoniq.feature.player.service

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import ntu.ntth.grandsoniq.R
import ntu.ntth.grandsoniq.core.audio.AudioQuality
import ntu.ntth.grandsoniq.core.audio.SleepTimerManager
import ntu.ntth.grandsoniq.core.audio.resolveAudioUrl
import ntu.ntth.grandsoniq.core.audio.resolveEffectiveQuality
import ntu.ntth.grandsoniq.core.auth.PermissionCheckResult
import ntu.ntth.grandsoniq.core.locale.AppLocaleManager
import ntu.ntth.grandsoniq.core.auth.OfflinePlaybackAccess
import ntu.ntth.grandsoniq.core.auth.OfflinePlaybackNotice
import ntu.ntth.grandsoniq.core.auth.OfflinePlaybackResult
import ntu.ntth.grandsoniq.core.auth.OfflinePlaybackRoute
import ntu.ntth.grandsoniq.core.auth.chooseOfflinePlaybackRoute
import ntu.ntth.grandsoniq.core.auth.offlinePlaybackNotice
import ntu.ntth.grandsoniq.feature.auth.data.BillingRepository
import ntu.ntth.grandsoniq.feature.library.data.OfflineMusicRepository
import ntu.ntth.grandsoniq.core.model.Song
import ntu.ntth.grandsoniq.core.network.NetworkMonitor
import ntu.ntth.grandsoniq.feature.offline.data.OfflineRepository
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.abs

enum class QueueAddResult {
    ADDED_TO_QUEUE,
    STARTED_PLAYBACK,
    ALREADY_IN_QUEUE
}

enum class RepeatMode {
    OFF,
    ALL,
    ONE;

    val key: String
        get() = name.lowercase()

    companion object {
        fun fromKey(raw: String?): RepeatMode = when (raw?.trim()?.lowercase()) {
            "all" -> ALL
            "one" -> ONE
            else -> OFF
        }
    }
}

data class PlaybackUiSnapshot(
    val currentSong: Song? = null,
    val queue: List<Song> = emptyList(),
    val currentIndex: Int = -1,
    val userQueuedSongIds: Set<String> = emptySet(),
    val autoplaySongIds: Set<String> = emptySet(),
    val isPlaying: Boolean = false,
    val isShuffle: Boolean = false,
    val autoplayEnabled: Boolean = true,
    val progress: Float = 0f,
    val sourceTitle: String = "",
    val isBuffering: Boolean = false,
    val currentPositionMs: Long = 0L,
    val durationMs: Long = 0L,
    val repeatMode: RepeatMode = RepeatMode.OFF,
    val audioQuality: AudioQuality = AudioQuality.HIGH,
    val dataSaverEnabled: Boolean = false,
    val errorMessage: String? = null,
    val offlinePlaybackNotice: OfflinePlaybackNotice? = null,
    val downloadPlaybackBlock: OfflinePlaybackNotice? = null
) {
    val effectiveStreamQuality: AudioQuality
        get() = AudioQuality.effectiveStreamQuality(audioQuality, dataSaverEnabled)

    val actualCurrentQuality: AudioQuality
        get() = currentSong?.resolveEffectiveQuality(audioQuality, dataSaverEnabled)
            ?: effectiveStreamQuality
}

/**
 * Bộ điều phối phát nhạc toàn ứng dụng: quản lý hàng đợi, trộn bài, lặp lại, tua và đồng bộ Media3.
 */
@Singleton
class PlaybackController internal constructor(
    private val mediaBridge: MediaPlaybackBridge,
    private val sleepTimerManager: SleepTimerManager,
    private val scope: CoroutineScope,
    private val localAudioPathResolver: suspend (String) -> String? = { null },
    private val isNetworkOnline: () -> Boolean = { true },
    private val legacyLocalAudioPathResolver: (String) -> String? = { null },
    private val offlinePlaybackAccessChecker: suspend (Long) -> OfflinePlaybackAccess? = { null },
    private val appLocaleManager: AppLocaleManager? = null
) : MediaPlaybackBridge.Listener {

    @Inject
    constructor(
        mediaBridge: MediaPlaybackBridge,
        sleepTimerManager: SleepTimerManager,
        offlineRepository: OfflineRepository,
        networkMonitor: NetworkMonitor,
        offlineMusic: OfflineMusicRepository,
        billingRepository: BillingRepository,
        appLocaleManager: AppLocaleManager
    ) : this(
        mediaBridge = mediaBridge,
        sleepTimerManager = sleepTimerManager,
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
        localAudioPathResolver = offlineRepository::getLocalAudioPathIfDownloaded,
        isNetworkOnline = { networkMonitor.currentStatus().isOnline },
        legacyLocalAudioPathResolver = offlineMusic::localPlaybackUrl,
        offlinePlaybackAccessChecker = billingRepository::refreshOfflinePlaybackAccess,
        appLocaleManager = appLocaleManager
    )

    private val _snapshot = MutableStateFlow(PlaybackUiSnapshot())
    val snapshot: StateFlow<PlaybackUiSnapshot> = _snapshot.asStateFlow()

    private var pendingSeekTargetMs: Long? = null
    private var pendingSeekDeadlineMs: Long = 0L
    private var trackRequestId: Long = 0L
    private var trackLoadJob: Job? = null
    private var preloadNextJob: Job? = null
    private var autoplayJob: Job? = null
    private var queuePreparationJob: Job? = null
    private var queuePreparationId: Long = 0L
    private var offlinePlaybackCheckJob: Job? = null
    private var activeTrackUsesLocalFile = false
    private var activeTrackUsesDeviceFile = false
    private var preparedNextSource: Pair<String, PlaybackSource>? = null

    /** Cổng kiểm tra quyền phát bài hát (do AccessControlManager gắn khi khởi động). */
    internal var songPermissionGate: ((Song) -> PermissionCheckResult)? = null
    internal var skipPermissionGate: (() -> PermissionCheckResult)? = null
    internal var previewLimitMsProvider: (() -> Long?)? = null
    internal var onPreviewLimitReached: ((Long) -> Unit)? = null
    internal var onPlaybackModesChanged: ((RepeatMode, Boolean) -> Unit)? = null
    internal var onAutoplayChanged: ((Boolean) -> Unit)? = null
    internal var autoplayResolver: (suspend (seedSong: Song, excludeIds: Set<String>) -> List<Song>)? = null

    init {
        mediaBridge.setListener(this)
        scope.launch {
            sleepTimerManager.timerElapsed.collect {
                pause()
            }
        }
    }

    fun playSong(
        song: Song,
        queue: List<Song> = listOf(song),
        sourceTitle: String = ""
    ) {
        playSongInternal(
            song = song,
            queue = queue,
            sourceTitle = sourceTitle,
            preserveQueueOrigins = false
        )
    }

    private fun playSongInternal(
        song: Song,
        queue: List<Song>,
        sourceTitle: String,
        preserveQueueOrigins: Boolean
    ) {
        val effectiveQueue = if (queue.any { it.id == song.id }) queue else listOf(song) + queue
        val index = effectiveQueue.indexOfFirst { it.id == song.id }.coerceAtLeast(0)
        val title = if (preserveQueueOrigins) {
            sourceTitle.ifBlank { _snapshot.value.sourceTitle }
        } else {
            sourceTitle
        }
        if (!preserveQueueOrigins) {
            _snapshot.update {
                it.copy(
                    userQueuedSongIds = emptySet(),
                    autoplaySongIds = emptySet()
                )
            }
        }
        if (isNetworkOnline()) {
            queuePreparationJob?.cancel()
            queuePreparationId++
            startTrackAt(effectiveQueue, index, title)
        } else {
            prepareOfflineQueue(effectiveQueue, index, title)
        }
    }

    fun playList(
        songs: List<Song>,
        shuffle: Boolean = false,
        sourceTitle: String = ""
    ) {
        if (songs.isEmpty()) return
        val playQueue = if (shuffle) songs.shuffled() else songs
        _snapshot.update { it.copy(isShuffle = shuffle) }
        onPlaybackModesChanged?.invoke(_snapshot.value.repeatMode, shuffle)
        playSong(playQueue.first(), playQueue, sourceTitle)
    }

    fun playQueueAt(index: Int) {
        val current = _snapshot.value
        val currentQueue = current.queue
        if (index !in currentQueue.indices) return
        playSongInternal(
            song = currentQueue[index],
            queue = currentQueue,
            sourceTitle = current.sourceTitle,
            preserveQueueOrigins = true
        )
    }

    fun addToQueue(song: Song) {
        enqueueSong(song, preventDuplicates = true)
    }

    private fun userQueueInsertionEndIndex(snapshot: PlaybackUiSnapshot): Int {
        val start = (snapshot.currentIndex + 1).coerceIn(0, snapshot.queue.size)
        var idx = start
        while (idx < snapshot.queue.size && snapshot.queue[idx].id in snapshot.userQueuedSongIds) {
            idx++
        }
        return idx
    }

    fun enqueueSong(song: Song, preventDuplicates: Boolean = true): QueueAddResult {
        val current = _snapshot.value
        if (current.currentSong == null) {
            playSong(song)
            return QueueAddResult.STARTED_PLAYBACK
        }
        val upcomingAndCurrent = current.queue.drop(current.currentIndex.coerceAtLeast(0))
        if (preventDuplicates && upcomingAndCurrent.any { it.id == song.id }) {
            return QueueAddResult.ALREADY_IN_QUEUE
        }
        val insertIndex = userQueueInsertionEndIndex(current)
        val updatedQueue = current.queue.toMutableList().apply {
            add(insertIndex, song)
        }
        _snapshot.update {
            it.copy(
                queue = updatedQueue,
                userQueuedSongIds = it.userQueuedSongIds + song.id,
                autoplaySongIds = it.autoplaySongIds - song.id
            )
        }
        refreshPreparedNextTrack()
        return QueueAddResult.ADDED_TO_QUEUE
    }

    fun removeLastFromQueueIfMatches(songId: String) {
        val current = _snapshot.value
        val upcomingIdx = ((current.currentIndex + 1).coerceAtLeast(0) until current.queue.size)
            .lastOrNull { idx -> current.queue[idx].id == songId }
        val targetIndex = upcomingIdx ?: current.queue.indexOfLast { it.id == songId }
        if (targetIndex >= 0 && targetIndex != current.currentIndex) {
            removeFromQueue(targetIndex)
        }
    }

    fun playNextInQueue(song: Song) {
        val current = _snapshot.value
        if (current.currentSong == null || current.currentIndex !in current.queue.indices) {
            playSong(song)
            return
        }
        val updatedQueue = current.queue.toMutableList()
        val insertIndex = (current.currentIndex + 1).coerceAtMost(updatedQueue.size)
        updatedQueue.add(insertIndex, song)
        _snapshot.update {
            it.copy(
                queue = updatedQueue,
                userQueuedSongIds = it.userQueuedSongIds + song.id,
                autoplaySongIds = it.autoplaySongIds - song.id
            )
        }
        refreshPreparedNextTrack()
    }

    fun removeFromQueue(index: Int) {
        val current = _snapshot.value
        if (index !in current.queue.indices) return
        val removedSongId = current.queue[index].id
        val updatedQueue = current.queue.toMutableList().apply { removeAt(index) }
        val stillInQueue = updatedQueue.any { it.id == removedSongId }
        val nextUserQueued = if (stillInQueue) current.userQueuedSongIds else current.userQueuedSongIds - removedSongId
        val nextAutoplay = if (stillInQueue) current.autoplaySongIds else current.autoplaySongIds - removedSongId
        if (updatedQueue.isEmpty()) {
            stopAndClearSession()
            return
        }
        if (index == current.currentIndex) {
            val nextIdx = index.coerceAtMost(updatedQueue.lastIndex)
            _snapshot.update {
                it.copy(
                    userQueuedSongIds = nextUserQueued,
                    autoplaySongIds = nextAutoplay
                )
            }
            startTrackAt(updatedQueue, nextIdx, current.sourceTitle)
        } else {
            val adjustedIndex = if (index < current.currentIndex) {
                current.currentIndex - 1
            } else {
                current.currentIndex
            }
            _snapshot.update {
                it.copy(
                    queue = updatedQueue,
                    currentIndex = adjustedIndex,
                    userQueuedSongIds = nextUserQueued,
                    autoplaySongIds = nextAutoplay
                )
            }
            refreshPreparedNextTrack()
        }
    }

    /**
     * Kéo thả đổi thứ tự bài hát trong hàng đợi và tự cập nhật lại [PlaybackUiSnapshot.currentIndex].
     */
    fun moveQueueItem(fromIndex: Int, toIndex: Int) {
        val current = _snapshot.value
        val q = current.queue
        if (fromIndex !in q.indices || toIndex !in q.indices || fromIndex == toIndex) return

        val updated = q.toMutableList()
        val moved = updated.removeAt(fromIndex)
        updated.add(toIndex, moved)

        val nextCurrentIndex = when {
            current.currentIndex == fromIndex -> toIndex
            fromIndex < current.currentIndex && toIndex >= current.currentIndex -> current.currentIndex - 1
            fromIndex > current.currentIndex && toIndex <= current.currentIndex -> current.currentIndex + 1
            else -> current.currentIndex
        }
        _snapshot.update { it.copy(queue = updated, currentIndex = nextCurrentIndex) }
        refreshPreparedNextTrack()
    }

    fun restorePlaybackPreferences(
        repeatModeKey: String,
        isShuffle: Boolean,
        autoplayEnabled: Boolean,
        audioQuality: AudioQuality,
        dataSaverEnabled: Boolean = false
    ) {
        val mode = RepeatMode.fromKey(repeatModeKey)
        _snapshot.update { current ->
            current.copy(
                repeatMode = mode,
                isShuffle = isShuffle,
                autoplayEnabled = autoplayEnabled,
                audioQuality = audioQuality,
                dataSaverEnabled = dataSaverEnabled
            )
        }
    }

    fun setAutoplayEnabled(enabled: Boolean) {
        if (_snapshot.value.autoplayEnabled == enabled) return
        _snapshot.update { it.copy(autoplayEnabled = enabled) }
        onAutoplayChanged?.invoke(enabled)
    }

    /** Khởi động sớm kết nối tới MediaLibraryService để phát bài đầu tiên nhanh hơn. */
    fun warmUpConnection() {
        mediaBridge.ensureConnected()
    }

    fun syncExternalSessionPlayback(
        songs: List<Song>,
        index: Int,
        sourceTitle: String,
        startPositionMs: Long = 0L,
        resolvedAudioUrl: String
    ) {
        val activeSong = songs.getOrNull(index) ?: return
        val duration = activeSong.duration.coerceAtLeast(0L)
        trackLoadJob?.cancel()
        preloadNextJob?.cancel()
        autoplayJob?.cancel()
        offlinePlaybackCheckJob?.cancel()
        preparedNextSource = null
        activeTrackUsesLocalFile = isLocalPlayableUri(resolvedAudioUrl)
        activeTrackUsesDeviceFile = activeTrackUsesLocalFile && isDeviceLocalSong(activeSong, resolvedAudioUrl)
        val requestId = ++trackRequestId
        _snapshot.update {
            it.copy(
                currentSong = activeSong,
                queue = songs,
                currentIndex = index,
                userQueuedSongIds = emptySet(),
                autoplaySongIds = emptySet(),
                sourceTitle = sourceTitle,
                downloadPlaybackBlock = null,
                offlinePlaybackNotice = null,
                isPlaying = true,
                isBuffering = false,
                currentPositionMs = startPositionMs.coerceAtLeast(0L),
                durationMs = duration,
                progress = computeProgress(startPositionMs, duration),
                errorMessage = null
            )
        }
        mediaBridge.ensureConnected()
        if (activeTrackUsesLocalFile && !activeTrackUsesDeviceFile) {
            startOfflinePlaybackChecks(activeSong, activeSong.resolveAudioUrl(_snapshot.value.actualCurrentQuality), requestId)
        }
        schedulePreloadNextTrack(requestId = requestId, snapshot = _snapshot.value)
    }

    fun toggleAutoplay() {
        setAutoplayEnabled(!_snapshot.value.autoplayEnabled)
    }

    fun togglePlayPause() {
        val current = _snapshot.value
        val song = current.currentSong ?: return
        if (current.isPlaying) {
            pause()
            return
        }
        val gateResult = songPermissionGate?.invoke(song)
        if (gateResult is PermissionCheckResult.Denied) {
            _snapshot.update { it.copy(isPlaying = false, isBuffering = false, errorMessage = deniedMessage(gateResult)) }
            return
        }
        val url = song.resolveAudioUrl(current.actualCurrentQuality)
        if (url.isBlank() && !activeTrackUsesLocalFile && current.downloadPlaybackBlock == null) {
            _snapshot.update {
                it.copy(
                    isPlaying = false,
                    errorMessage = missingAudioUrlMessage()
                )
            }
            return
        }
        if (current.errorMessage != null || current.downloadPlaybackBlock != null) {
            val idx = current.currentIndex.takeIf { it in current.queue.indices } ?: 0
            val activeQueue = current.queue.ifEmpty { listOf(song) }
            val startPos = previewLimitMsProvider?.invoke()?.let { limit ->
                if (current.currentPositionMs >= limit) 0L else current.currentPositionMs
            } ?: current.currentPositionMs
            loadResolvedTrack(
                song = song,
                queue = activeQueue,
                index = idx,
                sourceTitle = current.sourceTitle,
                startPositionMs = startPos,
                playWhenReady = true
            )
        } else {
            val previewLimit = effectivePreviewLimitMs()
            if (previewLimit != null && current.currentPositionMs >= previewLimit) {
                seekTo(0L)
            }
            if (activeTrackUsesLocalFile) {
                val idx = current.currentIndex.takeIf { it in current.queue.indices } ?: 0
                loadResolvedTrack(
                    song = song,
                    queue = current.queue.ifEmpty { listOf(song) },
                    index = idx,
                    sourceTitle = current.sourceTitle,
                    startPositionMs = current.currentPositionMs,
                    playWhenReady = true
                )
            } else {
                _snapshot.update { it.copy(errorMessage = null, offlinePlaybackNotice = null) }
                mediaBridge.play()
            }
        }
    }

    internal fun onDownloadedPlaybackBlocked(songId: String, notice: OfflinePlaybackNotice) {
        val current = _snapshot.value
        if (current.currentSong?.id != songId) return
        activeTrackUsesLocalFile = true
        activeTrackUsesDeviceFile = false
        _snapshot.update {
            it.copy(isPlaying = false, isBuffering = false, downloadPlaybackBlock = notice, offlinePlaybackNotice = notice)
        }
    }

    internal fun clearDownloadPlaybackBlock(songId: String) {
        val current = _snapshot.value
        if (current.currentSong?.id != songId || current.downloadPlaybackBlock == null) return
        _snapshot.update { it.copy(downloadPlaybackBlock = null, offlinePlaybackNotice = null) }
    }

    fun pause() {
        offlinePlaybackCheckJob?.cancel()
        mediaBridge.pause()
        _snapshot.update { it.copy(isPlaying = false, isBuffering = false) }
    }

    /** Dừng hẳn phát nhạc, dọn hàng đợi và đóng MiniPlayerBar đồng bộ với Media3/Service. */
    fun stopPlayback() {
        stopAndClearSession()
    }

    private fun stopAndClearSession() {
        val current = _snapshot.value
        ++trackRequestId
        autoplayJob?.cancel()
        offlinePlaybackCheckJob?.cancel()
        activeTrackUsesLocalFile = false
        activeTrackUsesDeviceFile = false
        trackLoadJob?.cancel()
        preloadNextJob?.cancel()
        pendingSeekTargetMs = null
        mediaBridge.stop()
        _snapshot.value = PlaybackUiSnapshot(
            isShuffle = current.isShuffle,
            autoplayEnabled = current.autoplayEnabled,
            repeatMode = current.repeatMode,
            audioQuality = current.audioQuality,
            dataSaverEnabled = current.dataSaverEnabled
        )
    }

    fun seekTo(positionMs: Long) {
        val current = _snapshot.value
        val duration = if (current.durationMs > 0L) {
            current.durationMs
        } else {
            (current.currentSong?.duration ?: 0L).coerceAtLeast(0L)
        }
        val previewLimit = effectivePreviewLimitMs()
        val hitPreviewCeiling = previewLimit != null && positionMs >= previewLimit
        val maxAllowed = previewLimit?.let { (it - 500L).coerceAtLeast(0L) } ?: duration
        val effectiveCeiling = if (duration > 0L) minOf(duration, maxAllowed) else maxAllowed
        val clamped = if (effectiveCeiling > 0L || previewLimit != null) {
            positionMs.coerceIn(0L, effectiveCeiling)
        } else {
            positionMs.coerceAtLeast(0L)
        }
        pendingSeekTargetMs = clamped
        pendingSeekDeadlineMs = System.currentTimeMillis() + SEEK_SETTLE_WINDOW_MS
        _snapshot.update {
            it.copy(
                currentPositionMs = clamped,
                durationMs = duration,
                progress = computeProgress(clamped, duration)
            )
        }
        mediaBridge.seekTo(clamped)
        if (hitPreviewCeiling && previewLimit != null) {
            onPreviewLimitReached?.invoke(previewLimit)
        }
    }

    fun toggleShuffle() {
        val nextShuffle = !_snapshot.value.isShuffle
        _snapshot.update { it.copy(isShuffle = nextShuffle) }
        onPlaybackModesChanged?.invoke(_snapshot.value.repeatMode, nextShuffle)
        refreshPreparedNextTrack()
    }

    fun cycleRepeatMode() {
        val nextMode = when (_snapshot.value.repeatMode) {
            RepeatMode.OFF -> RepeatMode.ALL
            RepeatMode.ALL -> RepeatMode.ONE
            RepeatMode.ONE -> RepeatMode.OFF
        }
        _snapshot.update { it.copy(repeatMode = nextMode) }
        onPlaybackModesChanged?.invoke(nextMode, _snapshot.value.isShuffle)
        refreshPreparedNextTrack()
    }

    fun setAudioQuality(quality: AudioQuality) {
        if (_snapshot.value.audioQuality == quality) return
        updateStreamQualityState { it.copy(audioQuality = quality) }
    }

    fun setDataSaverEnabled(enabled: Boolean) {
        if (_snapshot.value.dataSaverEnabled == enabled) return
        updateStreamQualityState { it.copy(dataSaverEnabled = enabled) }
    }

    private inline fun updateStreamQualityState(transform: (PlaybackUiSnapshot) -> PlaybackUiSnapshot) {
        val current = _snapshot.value
        val prevEffective = current.effectiveStreamQuality
        val prevActual = current.actualCurrentQuality
        val prevUrl = current.currentSong?.resolveAudioUrl(prevActual).orEmpty()
        _snapshot.update(transform)
        val next = _snapshot.value
        val nextActual = next.actualCurrentQuality
        val nextUrl = next.currentSong?.resolveAudioUrl(nextActual).orEmpty()
        if (prevActual != nextActual || prevUrl != nextUrl) {
            reloadActiveTrackAtCurrentPosition()
        } else if (prevEffective != next.effectiveStreamQuality) {
            refreshPreparedNextTrack()
        }
    }

    private fun reloadActiveTrackAtCurrentPosition() {
        val current = _snapshot.value
        val activeSong = current.currentSong ?: return
        val idx = current.currentIndex.takeIf { it in current.queue.indices } ?: 0
        loadResolvedTrack(
            song = activeSong,
            queue = current.queue.ifEmpty { listOf(activeSong) },
            index = idx,
            sourceTitle = current.sourceTitle,
            startPositionMs = current.currentPositionMs,
            playWhenReady = current.isPlaying
        )
    }

    fun skipNext() {
        val current = _snapshot.value
        val q = current.queue
        if (q.isEmpty()) return
        val skipGate = skipPermissionGate?.invoke()
        if (skipGate is PermissionCheckResult.Denied) {
            _snapshot.update { it.copy(errorMessage = deniedMessage(skipGate)) }
            return
        }
        if (!isNetworkOnline()) {
            advanceOfflineQueue(direction = 1, wrap = true)
            return
        }
        queuePreparationJob?.cancel()
        queuePreparationId++
        val immediateUserQueuedNext = (current.currentIndex + 1)
            .takeIf { it in q.indices && q[it].id in current.userQueuedSongIds }
        val nextIdx = when {
            immediateUserQueuedNext != null -> immediateUserQueuedNext
            current.isShuffle && q.size > 1 -> q.indices.filter { it != current.currentIndex }.random()
            else -> (current.currentIndex + 1) % q.size
        }
        startTrackAt(q, nextIdx, current.sourceTitle)
    }

    fun skipPrevious() {
        val current = _snapshot.value
        val q = current.queue
        if (q.isEmpty()) return
        if (current.currentPositionMs > RESTART_THRESHOLD_MS) {
            seekTo(0L)
            return
        }
        if (!isNetworkOnline()) {
            advanceOfflineQueue(direction = -1, wrap = true)
            return
        }
        queuePreparationJob?.cancel()
        queuePreparationId++
        val skipGate = skipPermissionGate?.invoke()
        if (skipGate is PermissionCheckResult.Denied) {
            _snapshot.update { it.copy(errorMessage = deniedMessage(skipGate)) }
            return
        }
        val prevIdx = if (current.currentIndex - 1 < 0) q.lastIndex else current.currentIndex - 1
        startTrackAt(q, prevIdx, current.sourceTitle)
    }

    fun clearError() {
        _snapshot.update { it.copy(errorMessage = null, offlinePlaybackNotice = null) }
    }

    override fun onPlaybackStateChanged(
        isPlaying: Boolean,
        isBuffering: Boolean,
        currentPositionMs: Long,
        durationMs: Long
    ) {
        _snapshot.update { current ->
            val effectiveDuration = if (durationMs > 0L) durationMs else current.durationMs
            val effectivePosition = resolveEffectivePosition(currentPositionMs, current.currentPositionMs)
            current.copy(
                isPlaying = isPlaying && current.downloadPlaybackBlock == null,
                isBuffering = isBuffering && current.downloadPlaybackBlock == null,
                currentPositionMs = effectivePosition,
                durationMs = effectiveDuration,
                progress = computeProgress(effectivePosition, effectiveDuration)
            )
        }
    }

    override fun onPositionTick(currentPositionMs: Long, durationMs: Long) {
        val previewLimit = effectivePreviewLimitMs()
        val shouldCapPreview = previewLimit != null &&
            currentPositionMs >= previewLimit &&
            _snapshot.value.isPlaying
        if (shouldCapPreview && previewLimit != null) {
            mediaBridge.pause()
            _snapshot.update { current ->
                val effectiveDuration = if (durationMs > 0L) durationMs else current.durationMs
                current.copy(
                    isPlaying = false,
                    isBuffering = false,
                    currentPositionMs = previewLimit,
                    durationMs = effectiveDuration,
                    progress = computeProgress(previewLimit, effectiveDuration)
                )
            }
            onPreviewLimitReached?.invoke(previewLimit)
            return
        }
        _snapshot.update { current ->
            val effectiveDuration = if (durationMs > 0L) durationMs else current.durationMs
            val effectivePosition = resolveEffectivePosition(currentPositionMs, current.currentPositionMs)
            current.copy(
                currentPositionMs = effectivePosition,
                durationMs = effectiveDuration,
                progress = computeProgress(effectivePosition, effectiveDuration)
            )
        }
    }

    override fun onAutoTransitionToPreparedNext(songId: String, currentPositionMs: Long, durationMs: Long) {
        val current = _snapshot.value
        val q = current.queue
        if (q.isEmpty()) return

        val nextIdx = resolveSequentialNextIndex(current) ?: return
        val nextSong = q.getOrNull(nextIdx) ?: return
        if (nextSong.id != songId) return

        pendingSeekTargetMs = null
        val effectiveDur = if (durationMs > 0L) durationMs else nextSong.duration.coerceAtLeast(0L)
        val effectivePos = currentPositionMs.coerceAtLeast(0L)
        val source = preparedNextSource?.takeIf { it.first == songId }?.second
        activeTrackUsesLocalFile = source?.isLocal == true
        activeTrackUsesDeviceFile = source?.isDeviceFile == true
        offlinePlaybackCheckJob?.cancel()
        _snapshot.update {
            it.copy(
                currentSong = nextSong,
                currentIndex = nextIdx,
                isPlaying = true,
                isBuffering = false,
                currentPositionMs = effectivePos,
                durationMs = effectiveDur,
                progress = computeProgress(effectivePos, effectiveDur),
                errorMessage = null,
                downloadPlaybackBlock = null,
                offlinePlaybackNotice = source?.notice
            )
        }
        if (activeTrackUsesLocalFile && !activeTrackUsesDeviceFile) {
            startOfflinePlaybackChecks(nextSong, nextSong.resolveAudioUrl(_snapshot.value.actualCurrentQuality), trackRequestId)
        }
        refreshPreparedNextTrack()
    }

    fun refreshPreparedNextTrack() {
        val current = _snapshot.value
        if (!current.isPlaying || current.currentSong == null) return
        schedulePreloadNextTrack(requestId = trackRequestId, snapshot = current)
    }

    private fun resolveSequentialNextIndex(snapshot: PlaybackUiSnapshot): Int? {
        if (sleepTimerManager.state.value.stopAfterCurrentSong) return null
        if (snapshot.repeatMode == RepeatMode.ONE) return null
        val q = snapshot.queue
        if (q.size <= 1 || snapshot.currentIndex !in q.indices) return null
        val nextPos = snapshot.currentIndex + 1
        if (nextPos in q.indices && q[nextPos].id in snapshot.userQueuedSongIds) {
            return nextPos
        }
        if (snapshot.isShuffle) return null
        return when {
            snapshot.currentIndex < q.lastIndex -> nextPos
            snapshot.repeatMode == RepeatMode.ALL -> 0
            else -> null
        }
    }

    private fun schedulePreloadNextTrack(requestId: Long, snapshot: PlaybackUiSnapshot) {
        preloadNextJob?.cancel()
        preparedNextSource = null
        val nextIdx = resolveSequentialNextIndex(snapshot) ?: run {
            mediaBridge.clearPreparedNext()
            return
        }
        val nextSong = snapshot.queue.getOrNull(nextIdx) ?: run {
            mediaBridge.clearPreparedNext()
            return
        }
        if (songPermissionGate?.invoke(nextSong) is PermissionCheckResult.Denied) {
            mediaBridge.clearPreparedNext()
            return
        }
        val nextQuality = nextSong.resolveEffectiveQuality(snapshot.audioQuality, snapshot.dataSaverEnabled)
        val fallbackUrl = nextSong.resolveAudioUrl(nextQuality)
        preloadNextJob = scope.launch {
            if (requestId != trackRequestId) return@launch
            val source = resolvePlaybackSource(nextSong, fallbackUrl)
            if (requestId != trackRequestId) return@launch
            if (source.blocked || source.url.isBlank() || (!source.isLocal && !isNetworkOnline())) {
                mediaBridge.clearPreparedNext()
            } else {
                preparedNextSource = nextSong.id to source
                mediaBridge.prepareNext(nextSong, source.url)
            }
        }
    }

    override fun onTrackEnded() {
        pendingSeekTargetMs = null
        val wasStoppedBySleepTimer = sleepTimerManager.state.value.stopAfterCurrentSong
        sleepTimerManager.onSongEnded()
        if (wasStoppedBySleepTimer) {
            _snapshot.update { it.copy(isPlaying = false, isBuffering = false) }
            return
        }

        val current = _snapshot.value
        val q = current.queue
        if (q.isEmpty()) return

        when (current.repeatMode) {
            RepeatMode.ONE -> {
                startTrackAt(q, current.currentIndex.coerceIn(q.indices), current.sourceTitle)
            }
            RepeatMode.ALL -> {
                skipNext()
            }
            RepeatMode.OFF -> {
                if (current.currentIndex in 0 until q.lastIndex) {
                    if (!isNetworkOnline()) {
                        advanceOfflineQueue(direction = 1, wrap = false)
                        return
                    }
                    val nextPos = current.currentIndex + 1
                    val nextIdx = if (current.isShuffle && q.size > 1 &&
                        q[nextPos].id !in current.userQueuedSongIds
                    ) {
                        q.indices.filter { it != current.currentIndex }.random()
                    } else {
                        nextPos
                    }
                    startTrackAt(q, nextIdx, current.sourceTitle)
                } else if (current.autoplayEnabled && autoplayResolver != null) {
                    triggerAutoplayFromQueueEnd(current)
                } else {
                    stopAtQueueEnd()
                }
            }
        }
    }

    private fun triggerAutoplayFromQueueEnd(snapshotAtEnd: PlaybackUiSnapshot) {
        val resolver = autoplayResolver ?: run {
            stopAtQueueEnd()
            return
        }
        val seedSong = snapshotAtEnd.currentSong ?: snapshotAtEnd.queue.lastOrNull() ?: run {
            stopAtQueueEnd()
            return
        }
        val requestId = ++trackRequestId
        val excludeIds = snapshotAtEnd.queue.map { it.id }.toSet()
        _snapshot.update { it.copy(isBuffering = true) }

        autoplayJob?.cancel()
        autoplayJob = scope.launch {
            val rawCandidates = runCatching { resolver(seedSong, excludeIds) }.getOrDefault(emptyList())
            if (requestId != trackRequestId) return@launch

            val latestSnapshot = _snapshot.value
            val playableCandidates = rawCandidates.filter { candidate ->
                candidate.id.isNotBlank() &&
                    candidate.id !in excludeIds &&
                    candidate.resolveAudioUrl(
                        candidate.resolveEffectiveQuality(
                            latestSnapshot.audioQuality,
                            latestSnapshot.dataSaverEnabled
                        )
                    ).isNotBlank() &&
                    songPermissionGate?.invoke(candidate) !is PermissionCheckResult.Denied
            }
            if (playableCandidates.isEmpty()) {
                stopAtQueueEnd()
                return@launch
            }

            val latestQueue = _snapshot.value.queue
            val appendedQueue = latestQueue + playableCandidates
            val nextIdx = latestQueue.size
            _snapshot.update {
                it.copy(autoplaySongIds = it.autoplaySongIds + playableCandidates.map { c -> c.id })
            }
            startTrackAt(
                queue = appendedQueue,
                index = nextIdx,
                sourceTitle = autoplaySourceTitle(seedSong.title)
            )
        }
    }

    private fun stopAtQueueEnd() {
        _snapshot.update {
            it.copy(
                isPlaying = false,
                isBuffering = false,
                currentPositionMs = 0L,
                progress = 0f
            )
        }
    }

    override fun onPlaybackError(message: String) {
        offlinePlaybackCheckJob?.cancel()
        val friendly = if (!isNetworkOnline()) {
            offlineUnavailableMessage()
        } else {
            message
        }
        _snapshot.update {
            it.copy(
                isPlaying = false,
                isBuffering = false,
                errorMessage = friendly
            )
        }
    }

    private fun prepareOfflineQueue(queue: List<Song>, requestedIndex: Int, sourceTitle: String) {
        queuePreparationJob?.cancel()
        val requestId = ++queuePreparationId
        queuePreparationJob = scope.launch {
            val deviceIds = queue.filter { isDeviceLocalSong(it) && hasLocalAudio(it) }.mapTo(mutableSetOf()) { it.id }
            val localIds = queue.filter { hasLocalAudio(it) }.mapTo(mutableSetOf()) { it.id }
            val downloadedIds = localIds - deviceIds
            val access = if (downloadedIds.isNotEmpty()) {
                offlinePlaybackAccessChecker(System.currentTimeMillis())
            } else {
                null
            }
            if (requestId != queuePreparationId) return@launch
            if (isNetworkOnline()) {
                startTrackAt(queue, requestedIndex, sourceTitle)
                return@launch
            }
            val allowedDownloadedIds = if (access == null || access.result == OfflinePlaybackResult.Allowed) {
                downloadedIds
            } else {
                emptySet()
            }
            val playableIds = deviceIds + allowedDownloadedIds
            val playableQueue = filterPlayableQueue(queue, isOnline = false, locallyAvailableIds = playableIds)
            if (playableQueue.isEmpty()) {
                stopForUnavailableQueue(
                    notice = when {
                        downloadedIds.isNotEmpty() && access != null -> offlinePlaybackNotice(access)
                        else -> OfflinePlaybackNotice.NETWORK_REQUIRED
                    } ?: OfflinePlaybackNotice.REAUTHENTICATE
                )
                return@launch
            }
            val selectedId = queue.getOrNull(requestedIndex)?.id
                ?.takeIf { it in playableIds }
                ?: nextPlayableIndex(
                    queueSize = queue.size,
                    currentIndex = requestedIndex.coerceIn(queue.indices),
                    playableIndices = queue.indices.filterTo(mutableSetOf()) { queue[it].id in playableIds },
                    direction = 1,
                    wrap = true
                )?.let { queue[it].id }
                ?: playableQueue.first().id
            startTrackAt(playableQueue, playableQueue.indexOfFirst { it.id == selectedId }, sourceTitle)
        }
    }

    private fun advanceOfflineQueue(direction: Int, wrap: Boolean) {
        val current = _snapshot.value
        val queue = current.queue
        if (queue.isEmpty() || current.currentIndex !in queue.indices) return
        queuePreparationJob?.cancel()
        val requestId = ++queuePreparationId
        queuePreparationJob = scope.launch {
            val deviceIds = queue.filter { isDeviceLocalSong(it) && hasLocalAudio(it) }.mapTo(mutableSetOf()) { it.id }
            val localIds = queue.filter { hasLocalAudio(it) }.mapTo(mutableSetOf()) { it.id }
            val downloadedIds = localIds - deviceIds
            val access = if (downloadedIds.isNotEmpty()) {
                offlinePlaybackAccessChecker(System.currentTimeMillis())
            } else {
                null
            }
            if (requestId != queuePreparationId) return@launch
            if (isNetworkOnline()) {
                val next = if (direction > 0) current.currentIndex + 1 else current.currentIndex - 1
                if (next in queue.indices) startTrackAt(queue, next, current.sourceTitle)
                return@launch
            }
            val allowedDownloadedIds = if (access == null || access.result == OfflinePlaybackResult.Allowed) {
                downloadedIds
            } else {
                emptySet()
            }
            val playableIds = deviceIds + allowedDownloadedIds
            val nextIndex = nextPlayableIndex(
                queueSize = queue.size,
                currentIndex = current.currentIndex,
                playableIndices = queue.indices.filterTo(mutableSetOf()) { queue[it].id in playableIds },
                direction = direction,
                wrap = wrap
            )
            if (nextIndex == null) {
                if (playableIds.isEmpty()) {
                    stopForUnavailableQueue(
                        notice = if (downloadedIds.isNotEmpty() && access != null) {
                            offlinePlaybackNotice(access) ?: OfflinePlaybackNotice.REAUTHENTICATE
                        } else {
                            OfflinePlaybackNotice.NETWORK_REQUIRED
                        }
                    )
                } else if (!wrap) {
                    stopAtQueueEnd()
                }
                return@launch
            }
            val filteredQueue = filterPlayableQueue(queue, isOnline = false, locallyAvailableIds = playableIds)
            val nextSongId = queue[nextIndex].id
            val filteredIndex = filteredQueue.indexOfFirst { it.id == nextSongId }
            startTrackAt(filteredQueue, filteredIndex, current.sourceTitle)
        }
    }

    private suspend fun hasLocalAudio(song: Song): Boolean {
        val current = _snapshot.value
        val url = song.resolveAudioUrl(song.resolveEffectiveQuality(current.audioQuality, current.dataSaverEnabled))
        if (isLocalPlayableUri(url)) return true
        if (runCatching { localAudioPathResolver(song.id) }.getOrNull().isNullOrBlank().not()) return true
        return !runCatching { legacyLocalAudioPathResolver(song.id) }.getOrNull().isNullOrBlank()
    }

    private fun stopForUnavailableQueue(notice: OfflinePlaybackNotice) {
        trackLoadJob?.cancel()
        preloadNextJob?.cancel()
        offlinePlaybackCheckJob?.cancel()
        mediaBridge.stop()
        activeTrackUsesLocalFile = false
        _snapshot.update {
            it.copy(
                currentSong = null,
                queue = emptyList(),
                currentIndex = -1,
                isPlaying = false,
                isBuffering = false,
                currentPositionMs = 0L,
                durationMs = 0L,
                progress = 0f,
                errorMessage = null,
                offlinePlaybackNotice = notice,
                downloadPlaybackBlock = null
            )
        }
    }

    private fun startTrackAt(queue: List<Song>, index: Int, sourceTitle: String) {
        if (index !in queue.indices) return
        autoplayJob?.cancel()
        pendingSeekTargetMs = null
        loadResolvedTrack(
            song = queue[index],
            queue = queue,
            index = index,
            sourceTitle = sourceTitle,
            startPositionMs = 0L,
            playWhenReady = true
        )
    }

    private fun loadResolvedTrack(
        song: Song,
        queue: List<Song>,
        index: Int,
        sourceTitle: String,
        startPositionMs: Long,
        playWhenReady: Boolean
    ) {
        if (playWhenReady) {
            val gateResult = songPermissionGate?.invoke(song)
            if (gateResult is PermissionCheckResult.Denied) {
                trackLoadJob?.cancel()
                mediaBridge.stop()
                _snapshot.update {
                    it.copy(
                        isPlaying = false,
                        isBuffering = false,
                        errorMessage = deniedMessage(gateResult)
                    )
                }
                return
            }
        }
        val requestId = ++trackRequestId
        val duration = song.duration.coerceAtLeast(0L)
        val currentSnapshot = _snapshot.value
        val fallbackUrl = song.resolveAudioUrl(
            song.resolveEffectiveQuality(currentSnapshot.audioQuality, currentSnapshot.dataSaverEnabled)
        )
        offlinePlaybackCheckJob?.cancel()
        activeTrackUsesLocalFile = false
        activeTrackUsesDeviceFile = false
        preparedNextSource = null

        _snapshot.update {
            it.copy(
                currentSong = song,
                queue = queue,
                currentIndex = index,
                sourceTitle = sourceTitle,
                isPlaying = playWhenReady,
                isBuffering = playWhenReady,
                currentPositionMs = startPositionMs,
                durationMs = duration,
                progress = computeProgress(startPositionMs, duration),
                errorMessage = null,
                downloadPlaybackBlock = null,
                offlinePlaybackNotice = null
            )
        }

        trackLoadJob?.cancel()
        preloadNextJob?.cancel()
        trackLoadJob = scope.launch {
            val source = resolvePlaybackSource(song, fallbackUrl)
            if (requestId != trackRequestId) return@launch
            if (source.blocked) {
                mediaBridge.stop()
                _snapshot.update {
                    it.copy(
                        isPlaying = false,
                        isBuffering = false,
                        offlinePlaybackNotice = source.notice,
                        downloadPlaybackBlock = source.notice
                    )
                }
                return@launch
            }
            val resolvedUrl = source.url
            if (resolvedUrl.isBlank()) {
                mediaBridge.stop()
                _snapshot.update {
                    it.copy(
                        isPlaying = false,
                        isBuffering = false,
                        errorMessage = missingAudioUrlMessage(),
                        offlinePlaybackNotice = source.notice
                    )
                }
                return@launch
            }
            if (!source.isLocal && !isNetworkOnline()) {
                mediaBridge.stop()
                _snapshot.update {
                    it.copy(
                        isPlaying = false,
                        isBuffering = false,
                        errorMessage = offlineUnavailableMessage()
                    )
                }
                return@launch
            }
            activeTrackUsesLocalFile = source.isLocal
            activeTrackUsesDeviceFile = source.isDeviceFile
            _snapshot.update { it.copy(offlinePlaybackNotice = source.notice) }
            mediaBridge.loadAndPlay(
                song = song,
                audioUrl = resolvedUrl,
                startPositionMs = startPositionMs,
                playWhenReady = playWhenReady
            )
            if (playWhenReady) {
                if (source.isLocal && !source.isDeviceFile) {
                    startOfflinePlaybackChecks(song, fallbackUrl, requestId)
                }
                schedulePreloadNextTrack(requestId = requestId, snapshot = _snapshot.value)
            } else {
                mediaBridge.clearPreparedNext()
            }
        }
    }

    private fun effectivePreviewLimitMs(): Long? =
        if (activeTrackUsesDeviceFile) null else previewLimitMsProvider?.invoke()

    private suspend fun resolvePlaybackSource(song: Song, fallbackUrl: String): PlaybackSource {
        if (isDeviceLocalSong(song, fallbackUrl) && isLocalPlayableUri(fallbackUrl)) {
            return PlaybackSource(fallbackUrl, isLocal = true, isDeviceFile = true)
        }
        val directLocalUrl = fallbackUrl.takeIf(::isLocalPlayableUri)
        val roomPath = if (directLocalUrl == null) {
            runCatching { localAudioPathResolver(song.id) }.getOrNull()
        } else null
        val legacyPath = if (directLocalUrl == null && roomPath == null) {
            runCatching { legacyLocalAudioPathResolver(song.id) }.getOrNull()
        } else null
        val localUrl = directLocalUrl ?: resolveLocalUri(roomPath) ?: resolveLocalUri(legacyPath)
            ?: return PlaybackSource(fallbackUrl, isLocal = false)
        val access = offlinePlaybackAccessChecker(System.currentTimeMillis())
            ?: return PlaybackSource(localUrl, isLocal = true)
        return when (chooseOfflinePlaybackRoute(access.result, access.isOnline)) {
            OfflinePlaybackRoute.LOCAL_FILE -> PlaybackSource(localUrl, isLocal = true)
            OfflinePlaybackRoute.STREAM -> {
                if (fallbackUrl.isNotBlank() && !isLocalPlayableUri(fallbackUrl)) {
                    PlaybackSource(fallbackUrl, isLocal = false, notice = offlinePlaybackNotice(access))
                } else {
                    PlaybackSource("", isLocal = false, notice = OfflinePlaybackNotice.STREAM_UNAVAILABLE)
                }
            }
            OfflinePlaybackRoute.BLOCK -> PlaybackSource(
                url = "",
                isLocal = false,
                notice = offlinePlaybackNotice(access),
                blocked = true
            )
        }
    }

    private fun startOfflinePlaybackChecks(song: Song, streamUrl: String, requestId: Long) {
        offlinePlaybackCheckJob?.cancel()
        offlinePlaybackCheckJob = scope.launch {
            while (true) {
                kotlinx.coroutines.delay(ntu.ntth.grandsoniq.core.auth.LAST_SEEN_UPDATE_INTERVAL_MILLIS)
                val beforeCheck = _snapshot.value
                if (requestId != trackRequestId || beforeCheck.currentSong?.id != song.id) return@launch
                if (!beforeCheck.isPlaying) continue
                val access = offlinePlaybackAccessChecker(System.currentTimeMillis()) ?: continue
                val current = _snapshot.value
                if (requestId != trackRequestId || current.currentSong?.id != song.id) return@launch
                if (!current.isPlaying) continue
                val route = chooseOfflinePlaybackRoute(access.result, access.isOnline)
                if (route == OfflinePlaybackRoute.LOCAL_FILE) continue

                val notice = offlinePlaybackNotice(access)
                if (route == OfflinePlaybackRoute.STREAM && streamUrl.isNotBlank() &&
                    !isLocalPlayableUri(streamUrl)
                ) {
                    _snapshot.update { it.copy(isBuffering = true, errorMessage = null, offlinePlaybackNotice = notice) }
                    activeTrackUsesLocalFile = false
                    mediaBridge.clearPreparedNext()
                    mediaBridge.loadAndPlay(song, streamUrl, current.currentPositionMs, playWhenReady = true)
                } else {
                    offlinePlaybackCheckJob = null
                    mediaBridge.stop()
                    if (route == OfflinePlaybackRoute.BLOCK) {
                        onDownloadedPlaybackBlocked(song.id, notice ?: OfflinePlaybackNotice.REAUTHENTICATE)
                    } else {
                        activeTrackUsesLocalFile = false
                        _snapshot.update {
                            it.copy(isPlaying = false, isBuffering = false, offlinePlaybackNotice = notice)
                        }
                    }
                }
                return@launch
            }
        }
    }

    private data class PlaybackSource(
        val url: String,
        val isLocal: Boolean,
        val isDeviceFile: Boolean = false,
        val notice: OfflinePlaybackNotice? = null,
        val blocked: Boolean = false
    )

    private fun resolveEffectivePosition(reportedPositionMs: Long, fallbackPositionMs: Long): Long {
        val target = pendingSeekTargetMs ?: return reportedPositionMs
        if (abs(reportedPositionMs - target) <= SEEK_MATCH_TOLERANCE_MS ||
            System.currentTimeMillis() >= pendingSeekDeadlineMs
        ) {
            pendingSeekTargetMs = null
            return reportedPositionMs
        }
        return fallbackPositionMs
    }

    private fun missingAudioUrlMessage(): String =
        appLocaleManager?.getString(R.string.player_err_missing_audio_url) ?: MISSING_AUDIO_URL_MESSAGE

    private fun offlineUnavailableMessage(): String =
        appLocaleManager?.getString(R.string.player_err_offline_unplayable) ?: OFFLINE_UNAVAILABLE_MESSAGE

    private fun deniedMessage(denied: PermissionCheckResult.Denied): String =
        appLocaleManager?.let { denied.localizedWith(it).message } ?: denied.message

    private fun autoplaySourceTitle(seedTitle: String): String =
        appLocaleManager?.getString(R.string.player_autoplay_source, seedTitle)
            ?: "Autoplay · Tương tự $seedTitle"

    companion object {
        private const val RESTART_THRESHOLD_MS = 3_000L
        private const val SEEK_MATCH_TOLERANCE_MS = 1_500L
        private const val SEEK_SETTLE_WINDOW_MS = 1_200L
        internal const val MISSING_AUDIO_URL_MESSAGE = "Bài hát chưa có đường dẫn âm thanh hợp lệ."
        internal const val OFFLINE_UNAVAILABLE_MESSAGE =
            "Bạn đang ngoại tuyến. Hãy tải bài hát về máy để nghe khi không có mạng."

        internal fun computeProgress(positionMs: Long, durationMs: Long): Float {
            if (durationMs <= 0L) return 0f
            return (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
        }

        internal fun isDeviceLocalSong(song: Song, fallbackUrl: String = song.audioUrl): Boolean =
            isDeviceLocalSource(song.id, fallbackUrl)

        internal fun isPremiumDownloadSource(songId: String, uri: String): Boolean =
            isLocalPlayableUri(uri) && !isDeviceLocalSource(songId, uri)

        private fun isDeviceLocalSource(songId: String, uri: String): Boolean =
            songId.startsWith("local_") || uri.trim().startsWith("content:", ignoreCase = true)

        internal fun isLocalPlayableUri(uri: String): Boolean {
            val trimmed = uri.trim()
            if (trimmed.isEmpty()) return false
            val lower = trimmed.lowercase()
            return lower.startsWith("file:") ||
                lower.startsWith("content:") ||
                lower.startsWith("/") ||
                (!lower.contains("://") && (trimmed.length >= 2 && trimmed[1] == ':'))
        }

        internal fun resolveLocalUri(localPath: String?): String? {
            val trimmed = localPath?.trim().orEmpty()
            if (trimmed.isEmpty()) return null
            return if (trimmed.contains("://")) trimmed else File(trimmed).toURI().toString()
        }
    }
}
