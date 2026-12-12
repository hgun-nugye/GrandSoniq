package ntu.ntth.grandsoniq.feature.player.service

import android.content.ComponentName
import android.content.Context
import androidx.core.net.toUri
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.MoreExecutors
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import ntu.ntth.grandsoniq.R
import ntu.ntth.grandsoniq.core.locale.AppLocaleManager
import ntu.ntth.grandsoniq.core.model.Song
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Trừu tượng hóa cầu nối tới trình phát Media3 để tách biệt Engine khỏi logic hàng đợi và dễ Unit Test.
 */
interface MediaPlaybackBridge {
    interface Listener {
        fun onPlaybackStateChanged(
            isPlaying: Boolean,
            isBuffering: Boolean,
            currentPositionMs: Long,
            durationMs: Long
        )
        fun onPositionTick(currentPositionMs: Long, durationMs: Long)
        fun onTrackEnded()
        fun onAutoTransitionToPreparedNext(songId: String, currentPositionMs: Long, durationMs: Long) {}
        fun onPlaybackError(message: String)
    }

    fun setListener(listener: Listener?)
    fun loadAndPlay(song: Song, audioUrl: String, startPositionMs: Long = 0L, playWhenReady: Boolean = true)
    fun prepareNext(song: Song, audioUrl: String) {}
    fun clearPreparedNext() {}
    fun ensureConnected() {}
    fun play()
    fun pause()
    fun seekTo(positionMs: Long)
    fun stop()
}

@Singleton
class Media3PlaybackBridge @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val audioEngineHost: AudioEngineHost,
    private val appLocaleManager: AppLocaleManager
) : MediaPlaybackBridge {

    private val mainScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private var listener: MediaPlaybackBridge.Listener? = null
    private var controllerFuture: ListenableFuture<MediaController>? = null
    private var mediaController: MediaController? = null
    private var positionPollingJob: Job? = null
    private var pendingAction: ((MediaController) -> Unit)? = null

    init {
        audioEngineHost.setAutoTransitionListener { songId, posMs, durMs ->
            listener?.onAutoTransitionToPreparedNext(songId, posMs, durMs)
        }
    }

    private val playerListener = object : Player.Listener {
        override fun onIsPlayingChanged(isPlaying: Boolean) {
            emitState()
            if (isPlaying) startPositionPolling() else stopPositionPolling()
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            emitState()
            if (playbackState == Player.STATE_ENDED) {
                stopPositionPolling()
                listener?.onTrackEnded()
            }
        }

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO && mediaItem != null) {
                val controller = mediaController ?: return
                val pos = controller.currentPosition.coerceAtLeast(0L)
                val dur = controller.duration.takeIf { it > 0L } ?: 0L
                val curIdx = controller.currentMediaItemIndex
                if (curIdx > 0) {
                    runCatching { controller.removeMediaItems(0, curIdx) }
                }
                listener?.onAutoTransitionToPreparedNext(mediaItem.mediaId, pos, dur)
            }
        }

        override fun onPositionDiscontinuity(
            oldPosition: Player.PositionInfo,
            newPosition: Player.PositionInfo,
            reason: Int
        ) {
            if (reason == Player.DISCONTINUITY_REASON_SEEK ||
                reason == Player.DISCONTINUITY_REASON_SEEK_ADJUSTMENT
            ) {
                val controller = mediaController ?: return
                val duration = controller.duration.takeIf { it > 0L } ?: 0L
                listener?.onPositionTick(
                    currentPositionMs = newPosition.positionMs.coerceAtLeast(0L),
                    durationMs = duration
                )
            }
        }

        override fun onPlayerError(error: PlaybackException) {
            stopPositionPolling()
            audioEngineHost.cancelCrossfade()
            listener?.onPlaybackError(
                appLocaleManager.getString(R.string.player_err_play_code, error.errorCodeName)
            )
        }
    }

    override fun setListener(listener: MediaPlaybackBridge.Listener?) {
        this.listener = listener
    }

    override fun loadAndPlay(song: Song, audioUrl: String, startPositionMs: Long, playWhenReady: Boolean) {
        withController { controller ->
            audioEngineHost.cancelCrossfade()
            audioEngineHost.onTrackStarted(song)
            val mediaItem = buildMediaItem(
                song = song,
                resolvedUri = audioUrl
            )
            controller.setMediaItem(mediaItem, startPositionMs.coerceAtLeast(0L))
            controller.prepare()
            controller.playWhenReady = playWhenReady
            if (playWhenReady) {
                controller.play()
            }
        }
    }

    override fun prepareNext(song: Song, audioUrl: String) {
        withController { controller ->
            val resolvedUri = audioUrl
            if (resolvedUri.isBlank()) return@withController

            val cfConfig = audioEngineHost.crossfadeController.config.value
            if (cfConfig.crossfadeSeconds > 0) {
                trimPreparedItemsAfterCurrent(controller)
                audioEngineHost.setPreparedNextForCrossfade(song, resolvedUri)
            } else if (audioEngineHost.crossfadeController.shouldUseGaplessPreload()) {
                audioEngineHost.clearPreparedNext()
                val nextItem = buildMediaItem(song, resolvedUri)
                val curIdx = controller.currentMediaItemIndex
                if (curIdx >= 0 && curIdx + 1 < controller.mediaItemCount) {
                    if (controller.getMediaItemAt(curIdx + 1).mediaId != song.id) {
                        controller.replaceMediaItems(curIdx + 1, controller.mediaItemCount, listOf(nextItem))
                    }
                } else if (controller.mediaItemCount >= 1) {
                    controller.addMediaItem(nextItem)
                }
            } else {
                audioEngineHost.clearPreparedNext()
                trimPreparedItemsAfterCurrent(controller)
            }
        }
    }

    override fun clearPreparedNext() {
        audioEngineHost.clearPreparedNext()
        mediaController?.let { controller ->
            mainScope.launch {
                trimPreparedItemsAfterCurrent(controller)
            }
        }
    }

    override fun ensureConnected() {
        mainScope.launch {
            ensureConnectedInternal()
        }
    }

    override fun play() {
        withController { it.play() }
    }

    override fun pause() {
        audioEngineHost.cancelCrossfade()
        withController { it.pause() }
    }

    override fun seekTo(positionMs: Long) {
        audioEngineHost.cancelCrossfade()
        withController { controller ->
            controller.seekTo(positionMs.coerceAtLeast(0L))
        }
    }

    override fun stop() {
        stopPositionPolling()
        audioEngineHost.cancelCrossfade()
        audioEngineHost.clearPreparedNext()
        pendingAction = null
        mediaController?.let { controller ->
            mainScope.launch {
                controller.stop()
                controller.clearMediaItems()
            }
        }
    }

    private fun trimPreparedItemsAfterCurrent(controller: MediaController) {
        val curIdx = controller.currentMediaItemIndex
        val startRemove = if (curIdx >= 0) curIdx + 1 else 1
        if (startRemove < controller.mediaItemCount) {
            runCatching { controller.removeMediaItems(startRemove, controller.mediaItemCount) }
        }
    }

    private fun buildMediaItem(song: Song, resolvedUri: String): MediaItem {
        val metadata = MediaMetadata.Builder()
            .setTitle(song.title.ifBlank { song.id })
            .setArtist(song.artistName)
            .apply {
                if (song.coverUrl.isNotBlank()) {
                    setArtworkUri(song.coverUrl.toUri())
                }
            }
            .build()

        return MediaItem.Builder()
            .setMediaId(song.id)
            .setUri(resolvedUri)
            .setMediaMetadata(metadata)
            .build()
    }

    private fun withController(action: (MediaController) -> Unit) {
        mainScope.launch {
            val active = mediaController
            if (active != null) {
                action(active)
                return@launch
            }
            pendingAction = action
            ensureConnectedInternal()
        }
    }

    private fun ensureConnectedInternal() {
        if (controllerFuture != null) return
        val sessionToken = SessionToken(context, ComponentName(context, PlaybackService::class.java))
        val future = MediaController.Builder(context, sessionToken).buildAsync()
        controllerFuture = future
        future.addListener(
            {
                runCatching { future.get() }
                    .onSuccess { controller ->
                        mediaController = controller
                        controller.addListener(playerListener)
                        val action = pendingAction
                        pendingAction = null
                        action?.invoke(controller)
                    }
                    .onFailure { err ->
                        controllerFuture = null
                        pendingAction = null
                        listener?.onPlaybackError(
                            err.localizedMessage ?: appLocaleManager.getString(R.string.player_err_init_media3)
                        )
                    }
            },
            MoreExecutors.directExecutor()
        )
    }

    private fun emitState() {
        val controller = mediaController ?: return
        val duration = controller.duration.takeIf { it > 0L } ?: 0L
        val isBuffering = controller.playbackState == Player.STATE_BUFFERING
        val effectivePlaying = controller.isPlaying || (controller.playWhenReady && isBuffering)
        listener?.onPlaybackStateChanged(
            isPlaying = effectivePlaying,
            isBuffering = isBuffering,
            currentPositionMs = controller.currentPosition.coerceAtLeast(0L),
            durationMs = duration
        )
    }

    private fun emitPosition() {
        val controller = mediaController ?: return
        val duration = controller.duration.takeIf { it > 0L } ?: 0L
        val pos = controller.currentPosition.coerceAtLeast(0L)
        audioEngineHost.onPlaybackProgress(
            activeSongId = controller.currentMediaItem?.mediaId,
            positionMs = pos,
            durationMs = duration
        )
        listener?.onPositionTick(
            currentPositionMs = pos,
            durationMs = duration
        )
    }

    private fun startPositionPolling() {
        if (positionPollingJob?.isActive == true) return
        positionPollingJob = mainScope.launch {
            while (isActive) {
                emitPosition()
                delay(350L)
            }
        }
    }

    private fun stopPositionPolling() {
        positionPollingJob?.cancel()
        positionPollingJob = null
    }
}
