package ntu.ntth.grandsoniq.feature.player.service

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import androidx.annotation.OptIn
import androidx.core.app.NotificationCompat
import androidx.core.net.toUri
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Metadata
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.LibraryResult
import androidx.media3.session.MediaLibraryService
import androidx.media3.session.MediaSession
import androidx.media3.session.SessionError
import com.google.common.collect.ImmutableList
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.SettableFuture
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import ntu.ntth.grandsoniq.MainActivity
import ntu.ntth.grandsoniq.R
import ntu.ntth.grandsoniq.core.audio.CrossfadeCurve
import ntu.ntth.grandsoniq.core.audio.ReplayGainCalculator
import ntu.ntth.grandsoniq.core.auth.OfflinePlaybackNotice
import ntu.ntth.grandsoniq.core.locale.AppLocaleManager
import ntu.ntth.grandsoniq.core.notifications.GrandSoniqNotificationManager
import ntu.ntth.grandsoniq.core.notifications.PushNotificationCategory
import ntu.ntth.grandsoniq.core.notifications.PushNotificationParser
import ntu.ntth.grandsoniq.navigation.AppDestination
import ntu.ntth.grandsoniq.feature.library.data.LibraryRepository
import ntu.ntth.grandsoniq.feature.player.data.PlayerRepository
import ntu.ntth.grandsoniq.integration.auto.AutoMediaLibraryManager
import ntu.ntth.grandsoniq.integration.auto.AutoMediaTree
import ntu.ntth.grandsoniq.integration.widget.MusicAppWidget
import ntu.ntth.grandsoniq.integration.widget.WidgetPlaybackCache
import javax.inject.Inject

@OptIn(UnstableApi::class)
@AndroidEntryPoint
class PlaybackService : MediaLibraryService() {

    @Inject
    lateinit var audioAttributes: AudioAttributes

    @Inject
    lateinit var playbackController: PlaybackController

    @Inject
    lateinit var audioEngineHost: AudioEngineHost

    @Inject
    lateinit var widgetPlaybackCache: WidgetPlaybackCache

    @Inject
    lateinit var appLocaleManager: AppLocaleManager

    @Inject
    lateinit var playerRepository: PlayerRepository

    @Inject
    lateinit var libraryRepository: LibraryRepository

    @Inject
    lateinit var autoMediaLibraryManager: AutoMediaLibraryManager

    @Inject
    lateinit var notificationManager: GrandSoniqNotificationManager

    private val mainScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private var mediaSession: MediaLibrarySession? = null
    private var activePlayer: ExoPlayer? = null
    private var standbyPlayer: ExoPlayer? = null
    private var crossfadeJob: Job? = null

    private val activePlayerListener = object : Player.Listener {
        override fun onAudioSessionIdChanged(audioSessionId: Int) {
            audioEngineHost.onAudioSessionIdReady(audioSessionId)
        }

        override fun onMetadata(metadata: Metadata) {
            audioEngineHost.onTrackMetadata(metadata)
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            val player = activePlayer ?: return
            if (isPlaying) {
                if (player.audioSessionId > 0) {
                    audioEngineHost.onAudioSessionIdReady(player.audioSessionId)
                }
                if (!audioEngineHost.crossfadeController.config.value.isCrossfading) {
                    player.volume = audioEngineHost.replayGainController.currentVolumeScale()
                }
            }
        }
    }

    private val engineCallbacks = object : AudioEngineHost.ServiceCallbacks {
        override fun onApplyVolumeScale(volumeScale: Float) {
            mainScope.launch {
                if (!audioEngineHost.crossfadeController.config.value.isCrossfading) {
                    activePlayer?.volume = volumeScale.coerceIn(0f, 1f)
                }
            }
        }

        override fun onStartCrossfade(prepared: PreparedCrossfadeTrack) {
            mainScope.launch {
                startCrossfadeSequence(prepared)
            }
        }

        override fun onCancelCrossfade() {
            mainScope.launch {
                cancelCrossfadeSequence()
            }
        }
    }

    private val librarySessionCallback = object : MediaLibrarySession.Callback {
        override fun onGetLibraryRoot(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            params: LibraryParams?
        ): ListenableFuture<LibraryResult<MediaItem>> =
            Futures.immediateFuture(
                LibraryResult.ofItem(AutoMediaTree.rootMediaItem(appLocaleManager.localizedContext()), params)
            )

        override fun onGetItem(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            mediaId: String
        ): ListenableFuture<LibraryResult<MediaItem>> {
            val future = SettableFuture.create<LibraryResult<MediaItem>>()
            serviceScope.launch {
                val res = runCatching { autoMediaLibraryManager.getItem(mediaId) }
                    .getOrElse { LibraryResult.ofError(SessionError.ERROR_UNKNOWN) }
                future.set(res)
            }
            return future
        }

        override fun onGetChildren(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            parentId: String,
            page: Int,
            pageSize: Int,
            params: LibraryParams?
        ): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> {
            val future = SettableFuture.create<LibraryResult<ImmutableList<MediaItem>>>()
            serviceScope.launch {
                val res = runCatching { autoMediaLibraryManager.getChildren(parentId, page, pageSize) }
                    .getOrElse { LibraryResult.ofError(SessionError.ERROR_IO) }
                future.set(res)
            }
            return future
        }

        override fun onSearch(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            query: String,
            params: LibraryParams?
        ): ListenableFuture<LibraryResult<Void>> {
            val future = SettableFuture.create<LibraryResult<Void>>()
            serviceScope.launch {
                val count = runCatching { autoMediaLibraryManager.performSearch(query) }.getOrDefault(0)
                mainScope.launch {
                    mediaSession?.notifySearchResultChanged(browser, query, count, params)
                }
                future.set(LibraryResult.ofVoid(params))
            }
            return future
        }

        override fun onGetSearchResult(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            query: String,
            page: Int,
            pageSize: Int,
            params: LibraryParams?
        ): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> {
            val future = SettableFuture.create<LibraryResult<ImmutableList<MediaItem>>>()
            serviceScope.launch {
                val items = runCatching { autoMediaLibraryManager.getSearchResult(query, page, pageSize) }
                    .getOrDefault(emptyList())
                future.set(LibraryResult.ofItemList(items, params))
            }
            return future
        }

        override fun onAddMediaItems(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            mediaItems: List<MediaItem>
        ): ListenableFuture<List<MediaItem>> {
            val isInternal = mediaItems.all {
                it.localConfiguration != null && it.requestMetadata.searchQuery.isNullOrBlank()
            }
            if (isInternal) {
                return super.onAddMediaItems(mediaSession, controller, mediaItems)
            }
            val future = SettableFuture.create<List<MediaItem>>()
            serviceScope.launch {
                val resolved = runCatching {
                    autoMediaLibraryManager.resolveForSessionPlayback(mediaItems, 0, 0L)?.mediaItems
                }.getOrNull()
                future.set(resolved ?: mediaItems)
            }
            return future
        }

        override fun onSetMediaItems(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            mediaItems: List<MediaItem>,
            startIndex: Int,
            startPositionMs: Long
        ): ListenableFuture<MediaSession.MediaItemsWithStartPosition> {
            val isInternal = mediaItems.all {
                it.localConfiguration != null && it.requestMetadata.searchQuery.isNullOrBlank()
            }
            if (isInternal) {
                return super.onSetMediaItems(mediaSession, controller, mediaItems, startIndex, startPositionMs)
            }
            val future = SettableFuture.create<MediaSession.MediaItemsWithStartPosition>()
            serviceScope.launch {
                val resolved = runCatching {
                    autoMediaLibraryManager.resolveForSessionPlayback(
                        requestedItems = mediaItems,
                        startIndex = startIndex,
                        startPositionMs = startPositionMs
                    )
                }.getOrNull()
                if (resolved != null) {
                    future.set(resolved)
                } else {
                    future.setException(IllegalArgumentException(appLocaleManager.getString(R.string.player_service_no_content)))
                }
            }
            return future
        }

        override fun onPlaybackResumption(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            isForPlay: Boolean
        ): ListenableFuture<MediaSession.MediaItemsWithStartPosition> {
            val future = SettableFuture.create<MediaSession.MediaItemsWithStartPosition>()
            serviceScope.launch {
                val resumed = runCatching { autoMediaLibraryManager.buildPlaybackResumptionItems() }.getOrNull()
                if (resumed != null) {
                    future.set(resumed)
                } else {
                    future.setException(IllegalStateException(appLocaleManager.getString(R.string.player_service_no_recent)))
                }
            }
            return future
        }
    }

    override fun onCreate() {
        super.onCreate()
        serviceScope.launch {
            playbackController.snapshot.map { it.offlinePlaybackNotice }.distinctUntilChanged().collect { notice ->
                notice ?: return@collect
                val message = appLocaleManager.getString(notice.messageResourceId())
                val targetRoute = when (notice) {
                    OfflinePlaybackNotice.NOT_SIGNED_IN -> AppDestination.Auth.route
                    OfflinePlaybackNotice.PREMIUM_EXPIRED -> AppDestination.PremiumManagement.route
                    else -> AppDestination.Offline.route
                }
                val category = when (notice) {
                    OfflinePlaybackNotice.NOT_SIGNED_IN -> PushNotificationCategory.ACCOUNT
                    OfflinePlaybackNotice.PREMIUM_MAY_HAVE_EXPIRED,
                    OfflinePlaybackNotice.PREMIUM_EXPIRED -> PushNotificationCategory.PREMIUM
                    else -> PushNotificationCategory.SYSTEM
                }
                notificationManager.handleIncomingMessage(
                    data = mapOf(
                        PushNotificationParser.EXTRA_NOTIF_ID to "offline_playback:${notice.name}",
                        PushNotificationParser.EXTRA_NOTIF_TYPE to category.wireKey,
                        PushNotificationParser.EXTRA_TITLE to getString(R.string.offline_locked_dialog_title),
                        PushNotificationParser.EXTRA_BODY to message,
                        PushNotificationParser.EXTRA_TARGET_ROUTE to targetRoute
                    )
                )
            }
        }
        val initialPlayer = buildExoPlayer(handleAudioFocus = true).also {
            it.addListener(activePlayerListener)
        }
        activePlayer = initialPlayer

        val launchIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_OPEN_PLAYER, true)
        }
        val sessionActivity = PendingIntent.getActivity(
            this,
            0,
            launchIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        mediaSession = MediaLibrarySession.Builder(
            this,
            createForwardingPlayer(initialPlayer),
            librarySessionCallback
        )
            .setId(SESSION_ID)
            .setSessionActivity(sessionActivity)
            .build()

        audioEngineHost.attachService(engineCallbacks)
        if (initialPlayer.audioSessionId > 0) {
            audioEngineHost.onAudioSessionIdReady(initialPlayer.audioSessionId)
        }
    }

    private fun buildExoPlayer(handleAudioFocus: Boolean): ExoPlayer =
        ExoPlayer.Builder(this)
            .setAudioAttributes(audioAttributes, handleAudioFocus)
            .setHandleAudioBecomingNoisy(handleAudioFocus)
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .build()

    private fun createForwardingPlayer(targetPlayer: ExoPlayer): ForwardingPlayer =
        object : ForwardingPlayer(targetPlayer) {
            override fun getAvailableCommands(): Player.Commands {
                val base = super.getAvailableCommands()
                return if (playbackController.snapshot.value.queue.isNotEmpty()) {
                    base.buildUpon()
                        .add(COMMAND_SEEK_TO_NEXT)
                        .add(COMMAND_SEEK_TO_NEXT_MEDIA_ITEM)
                        .add(COMMAND_SEEK_TO_PREVIOUS)
                        .add(COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM)
                        .build()
                } else {
                    base
                }
            }

            override fun isCommandAvailable(command: Int): Boolean {
                val hasQueue = playbackController.snapshot.value.queue.isNotEmpty()
                return when (command) {
                    COMMAND_SEEK_TO_NEXT,
                    COMMAND_SEEK_TO_NEXT_MEDIA_ITEM,
                    COMMAND_SEEK_TO_PREVIOUS,
                    COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM -> hasQueue || super.isCommandAvailable(command)
                    else -> super.isCommandAvailable(command)
                }
            }

            override fun play() {
                if (wrappedPlayer.mediaItemCount == 0 && playbackController.snapshot.value.currentSong == null) {
                    restoreAndPlayCachedSong()
                } else {
                    super.play()
                }
            }

            override fun pause() {
                cancelCrossfadeSequence()
                super.pause()
                if (playbackController.snapshot.value.isPlaying) {
                    playbackController.pause()
                }
            }

            override fun stop() {
                cancelCrossfadeSequence()
                super.stop()
                if (playbackController.snapshot.value.isPlaying) {
                    playbackController.pause()
                }
                widgetPlaybackCache.setPlaying(false)
                MusicAppWidget.updateAllWidgets(applicationContext)
            }

            override fun seekToNext() {
                cancelCrossfadeSequence()
                playbackController.skipNext()
            }

            override fun seekToNextMediaItem() {
                cancelCrossfadeSequence()
                playbackController.skipNext()
            }

            override fun seekToPrevious() {
                cancelCrossfadeSequence()
                playbackController.skipPrevious()
            }

            override fun seekToPreviousMediaItem() {
                cancelCrossfadeSequence()
                playbackController.skipPrevious()
            }
        }

    private fun startCrossfadeSequence(prepared: PreparedCrossfadeTrack) {
        val outgoing = activePlayer ?: return
        val crossfadeSec = audioEngineHost.crossfadeController.config.value.crossfadeSeconds
        if (crossfadeSec <= 0 || !outgoing.isPlaying) return

        crossfadeJob?.cancel()
        audioEngineHost.crossfadeController.setCrossfading(true)

        val incoming = standbyPlayer ?: buildExoPlayer(handleAudioFocus = false).also {
            standbyPlayer = it
        }
        incoming.stop()
        incoming.clearMediaItems()

        val metadata = MediaMetadata.Builder()
            .setTitle(prepared.song.title.ifBlank { prepared.song.id })
            .setArtist(prepared.song.artistName)
            .apply {
                if (prepared.song.coverUrl.isNotBlank()) {
                    setArtworkUri(prepared.song.coverUrl.toUri())
                }
            }
            .build()
        val mediaItem = MediaItem.Builder()
            .setMediaId(prepared.song.id)
            .setUri(prepared.audioUrl)
            .setMediaMetadata(metadata)
            .build()

        val outgoingBaseScale = audioEngineHost.replayGainController.currentVolumeScale()
        val incomingRgEnabled = audioEngineHost.replayGainController.state.value.enabled
        val incomingBaseScale = ReplayGainCalculator.computeAdjustment(
            trackGainDb = prepared.song.replayGainDb,
            enabled = incomingRgEnabled
        ).volumeScale

        incoming.volume = 0f
        incoming.setMediaItem(mediaItem)
        incoming.prepare()
        incoming.playWhenReady = true
        incoming.play()

        val totalFadeMs = (crossfadeSec * 1_000L).coerceAtLeast(500L)
        crossfadeJob = mainScope.launch {
            val startAtMs = System.currentTimeMillis()
            while (true) {
                val elapsed = System.currentTimeMillis() - startAtMs
                val progress = (elapsed.toFloat() / totalFadeMs.toFloat()).coerceIn(0f, 1f)
                val gains = CrossfadeCurve.gainsAt(progress)
                outgoing.volume = gains.outgoingVolume * outgoingBaseScale
                incoming.volume = gains.incomingVolume * incomingBaseScale

                if (progress >= 1f || outgoing.playbackState == Player.STATE_ENDED || outgoing.playbackState == Player.STATE_IDLE) {
                    break
                }
                delay(CROSSFADE_STEP_MS)
            }

            // Hoàn tất crossfade: chuyển MediaSession & AudioFocus sang incoming trước khi dừng outgoing
            outgoing.removeListener(activePlayerListener)
            incoming.addListener(activePlayerListener)
            incoming.setAudioAttributes(audioAttributes, true)
            incoming.setHandleAudioBecomingNoisy(true)
            outgoing.setAudioAttributes(audioAttributes, false)
            outgoing.setHandleAudioBecomingNoisy(false)

            mediaSession?.setPlayer(createForwardingPlayer(incoming))
            activePlayer = incoming
            standbyPlayer = outgoing

            outgoing.stop()
            outgoing.clearMediaItems()
            outgoing.volume = 1f

            audioEngineHost.onTrackStarted(prepared.song)
            if (incoming.audioSessionId > 0) {
                audioEngineHost.onAudioSessionIdReady(incoming.audioSessionId)
            }
            incoming.volume = audioEngineHost.replayGainController.currentVolumeScale()
            audioEngineHost.crossfadeController.setCrossfading(false)

            val pos = incoming.currentPosition.coerceAtLeast(0L)
            val dur = incoming.duration.takeIf { it > 0L } ?: prepared.song.duration
            audioEngineHost.notifyCrossfadeCompleted(prepared.song.id, pos, dur)
        }
    }

    private fun cancelCrossfadeSequence() {
        crossfadeJob?.cancel()
        crossfadeJob = null
        standbyPlayer?.let { standby ->
            if (standby !== activePlayer) {
                runCatching {
                    standby.stop()
                    standby.clearMediaItems()
                    standby.volume = 1f
                }
            }
        }
        audioEngineHost.crossfadeController.setCrossfading(false)
        activePlayer?.volume = audioEngineHost.replayGainController.currentVolumeScale()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val result = super.onStartCommand(intent, flags, startId)
        when (intent?.action) {
            ACTION_WIDGET_PLAY_PAUSE -> {
                ensureForegroundIfIdle()
                if (playbackController.snapshot.value.currentSong != null) {
                    playbackController.togglePlayPause()
                } else {
                    restoreAndPlayCachedSong()
                }
            }
            ACTION_WIDGET_NEXT -> {
                ensureForegroundIfIdle()
                if (playbackController.snapshot.value.queue.isNotEmpty()) {
                    playbackController.skipNext()
                } else {
                    restoreAndPlayCachedSong()
                }
            }
            ACTION_WIDGET_PREV -> {
                ensureForegroundIfIdle()
                if (playbackController.snapshot.value.queue.isNotEmpty()) {
                    playbackController.skipPrevious()
                } else {
                    restoreAndPlayCachedSong()
                }
            }
            ACTION_WIDGET_TOGGLE_FAVORITE -> {
                val songId = playbackController.snapshot.value.currentSong?.id
                    ?: widgetPlaybackCache.read().song?.id
                if (!songId.isNullOrBlank()) {
                    serviceScope.launch {
                        playerRepository.toggleFavoriteSong(songId)
                            .onSuccess { nowFav ->
                                widgetPlaybackCache.updateFavorite(nowFav)
                                MusicAppWidget.updateAllWidgets(applicationContext)
                            }
                    }
                }
            }
            ACTION_WIDGET_PLAY_QUEUE_INDEX -> {
                val targetIndex = intent.getIntExtra(EXTRA_QUEUE_INDEX, -1)
                if (targetIndex >= 0) {
                    ensureForegroundIfIdle()
                    val queue = playbackController.snapshot.value.queue
                    if (targetIndex in queue.indices) {
                        playbackController.playQueueAt(targetIndex)
                    } else {
                        val cached = widgetPlaybackCache.read()
                        if (targetIndex in cached.queue.indices) {
                            playbackController.playSong(cached.queue[targetIndex], cached.queue)
                        }
                    }
                }
            }
            ACTION_WIDGET_PLAY_QUICK_COLLECTION -> {
                val kind = intent.getStringExtra(EXTRA_QUICK_KIND).orEmpty()
                val playlistId = intent.getStringExtra(EXTRA_PLAYLIST_ID).orEmpty()
                ensureForegroundIfIdle()
                serviceScope.launch {
                    playQuickCollection(kind, playlistId)
                }
            }
        }
        return result
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaLibrarySession? =
        mediaSession

    override fun onTaskRemoved(rootIntent: Intent?) {
        val player = mediaSession?.player
        if (player == null || !player.playWhenReady || player.mediaItemCount == 0 ||
            player.playbackState == Player.STATE_ENDED
        ) {
            markPlaybackStoppedForWidget()
            stopSelf()
        }
    }

    override fun onDestroy() {
        markPlaybackStoppedForWidget()
        crossfadeJob?.cancel()
        audioEngineHost.detachService()
        audioEngineHost.equalizerController.release()
        audioEngineHost.replayGainController.release()
        mainScope.cancel()
        serviceScope.cancel()
        activePlayer?.removeListener(activePlayerListener)
        mediaSession?.release()
        mediaSession = null
        runCatching { activePlayer?.release() }
        runCatching { standbyPlayer?.release() }
        activePlayer = null
        standbyPlayer = null
        super.onDestroy()
    }

    private fun markPlaybackStoppedForWidget() {
        if (playbackController.snapshot.value.isPlaying) {
            playbackController.pause()
        }
        if (widgetPlaybackCache.read().isPlaying) {
            widgetPlaybackCache.setPlaying(false)
            MusicAppWidget.updateAllWidgets(applicationContext)
        }
    }

    private fun OfflinePlaybackNotice.messageResourceId(): Int = when (this) {
        OfflinePlaybackNotice.NOT_SIGNED_IN -> R.string.offline_notice_not_signed_in
        OfflinePlaybackNotice.REAUTHENTICATE -> R.string.offline_notice_reauthenticate
        OfflinePlaybackNotice.PREMIUM_MAY_HAVE_EXPIRED -> R.string.offline_notice_premium_may_expire
        OfflinePlaybackNotice.PREMIUM_EXPIRED -> R.string.offline_notice_premium_expired
        OfflinePlaybackNotice.NETWORK_REQUIRED -> R.string.song_needs_network
        OfflinePlaybackNotice.STREAM_UNAVAILABLE -> R.string.offline_notice_stream_unavailable
    }

    private suspend fun playQuickCollection(kind: String, playlistId: String) {
        val cached = widgetPlaybackCache.read()
        when (kind) {
            QUICK_KIND_FAVORITES -> {
                val songs = cached.favoriteSongs.ifEmpty {
                    runCatching { libraryRepository.loadLibraryOverview().favoriteSongs }.getOrDefault(emptyList())
                }
                if (songs.isNotEmpty()) {
                    playbackController.playList(songs, sourceTitle = appLocaleManager.getString(R.string.player_service_source_favorites))
                }
            }
            QUICK_KIND_RECENTS -> {
                val songs = cached.recentSongs.ifEmpty {
                    runCatching { libraryRepository.loadLibraryOverview().recentSongs }.getOrDefault(emptyList())
                }
                if (songs.isNotEmpty()) {
                    playbackController.playList(songs, sourceTitle = appLocaleManager.getString(R.string.player_service_source_recent))
                }
            }
            QUICK_KIND_PLAYLIST -> {
                if (playlistId.isBlank()) return
                val cachedPlaylist = cached.libraryPlaylists.firstOrNull { it.id == playlistId }
                val songs = cachedPlaylist?.songs?.takeIf { it.isNotEmpty() }
                    ?: runCatching { libraryRepository.loadPlaylistDetail(playlistId).songs }.getOrDefault(emptyList())
                if (songs.isNotEmpty()) {
                    playbackController.playList(
                        songs = songs,
                        sourceTitle = cachedPlaylist?.name ?: "Playlist"
                    )
                }
            }
        }
    }

    private fun restoreAndPlayCachedSong() {
        val cached = widgetPlaybackCache.read()
        val song = cached.song ?: return
        playbackController.playSong(song, cached.queue)
    }

    private fun ensureForegroundIfIdle() {
        val player = mediaSession?.player
        if (player != null && player.mediaItemCount > 0) return

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = getSystemService(NotificationManager::class.java)
            if (manager != null && manager.getNotificationChannel(FALLBACK_CHANNEL_ID) == null) {
                val channel = NotificationChannel(
                    FALLBACK_CHANNEL_ID,
                    appLocaleManager.getString(R.string.player_service_notification_name),
                    NotificationManager.IMPORTANCE_LOW
                )
                manager.createNotificationChannel(channel)
            }
            val cachedSong = widgetPlaybackCache.read().song
            val notification = NotificationCompat.Builder(this, FALLBACK_CHANNEL_ID)
                .setSmallIcon(R.drawable.logo)
                .setContentTitle(cachedSong?.title?.ifBlank { getString(R.string.app_name) } ?: getString(R.string.app_name))
                .setContentText(cachedSong?.artistName ?: getString(R.string.widget_subtitle_idle))
                .setOngoing(true)
                .build()
            startForeground(FALLBACK_NOTIFICATION_ID, notification)
        }
    }

    companion object {
        private const val SESSION_ID = "grandsoniq_media_session"
        private const val FALLBACK_CHANNEL_ID = "grandsoniq_playback_fallback"
        private const val FALLBACK_NOTIFICATION_ID = 2001
        private const val CROSSFADE_STEP_MS = 50L
        const val EXTRA_OPEN_PLAYER = "extra_open_player"
        const val EXTRA_WIDGET_DESTINATION = "extra_widget_destination"
        const val EXTRA_WIDGET_NOTICE = "extra_widget_notice"
        const val EXTRA_QUEUE_INDEX = "extra_queue_index"
        const val EXTRA_QUICK_KIND = "extra_quick_kind"
        const val EXTRA_PLAYLIST_ID = "extra_playlist_id"
        const val QUICK_KIND_FAVORITES = "favorites"
        const val QUICK_KIND_RECENTS = "recents"
        const val QUICK_KIND_PLAYLIST = "playlist"
        const val ACTION_WIDGET_PLAY_PAUSE = "ntu.ntth.grandsoniq.action.WIDGET_PLAY_PAUSE"
        const val ACTION_WIDGET_NEXT = "ntu.ntth.grandsoniq.action.WIDGET_NEXT"
        const val ACTION_WIDGET_PREV = "ntu.ntth.grandsoniq.action.WIDGET_PREV"
        const val ACTION_WIDGET_TOGGLE_FAVORITE = "ntu.ntth.grandsoniq.action.WIDGET_TOGGLE_FAVORITE"
        const val ACTION_WIDGET_PLAY_QUEUE_INDEX = "ntu.ntth.grandsoniq.action.WIDGET_PLAY_QUEUE_INDEX"
        const val ACTION_WIDGET_PLAY_QUICK_COLLECTION = "ntu.ntth.grandsoniq.action.WIDGET_PLAY_QUICK_COLLECTION"
    }
}
