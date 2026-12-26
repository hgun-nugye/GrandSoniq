package ntu.ntth.grandsoniq.feature.player.service

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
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
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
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
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import ntu.ntth.grandsoniq.MainActivity
import ntu.ntth.grandsoniq.R
import ntu.ntth.grandsoniq.core.audio.CrossfadeCurve
import ntu.ntth.grandsoniq.core.audio.ReplayGainCalculator
import ntu.ntth.grandsoniq.core.audio.resolveAudioUrl
import ntu.ntth.grandsoniq.core.auth.OfflinePlaybackNotice
import ntu.ntth.grandsoniq.core.auth.OfflinePlaybackResult
import ntu.ntth.grandsoniq.core.auth.offlinePlaybackNotice
import ntu.ntth.grandsoniq.core.locale.AppLocaleManager
import ntu.ntth.grandsoniq.core.model.Song
import ntu.ntth.grandsoniq.core.network.NetworkMonitor
import ntu.ntth.grandsoniq.feature.auth.data.BillingRepository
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
internal fun playbackRenderersFactory(context: Context): DefaultRenderersFactory =
    DefaultRenderersFactory(context).setMediaCodecSelector { mimeType, secure, tunneling ->
        val decoders = MediaCodecSelector.DEFAULT.getDecoderInfos(mimeType, secure, tunneling)
        // Goldfish's H.264 decoder can fail after successful initialization.
        if (mimeType.startsWith("video/")) {
            decoders.sortedBy { it.name.startsWith("c2.goldfish.") }
        } else {
            decoders
        }
    }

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

    @Inject
    lateinit var billingRepository: BillingRepository

    @Inject
    lateinit var networkMonitor: NetworkMonitor

    private val mainScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private var mediaSession: MediaLibrarySession? = null
    private var activePlayer: ExoPlayer? = null
    private var standbyPlayer: ExoPlayer? = null
    private var crossfadeJob: Job? = null
    private var downloadExpiryJob: Job? = null

    private val listens = ListeningSession()
    private var listenTimer: Job? = null

    private fun trackListening(player: Player, completed: Boolean = false) {
        listenTimer?.cancel()
        val earned = listens.update(
            android.os.SystemClock.elapsedRealtime(), player.currentMediaItem?.mediaId,
            player.isPlaying, player.duration, completed || player.playbackState == Player.STATE_ENDED
        )
        if (earned != null && earned != DEMO_AD_MEDIA_ID) {
            serviceScope.launch { playerRepository.incrementPlayCount(earned) }
        }
        listens.remainingMs()?.let { remaining ->
            listenTimer = mainScope.launch {
                delay(remaining)
                if (activePlayer === player) trackListening(player)
            }
        }
    }

    private val activePlayerListener = object : Player.Listener {
        override fun onMediaItemTransition(mediaItem: androidx.media3.common.MediaItem?, reason: Int) {
            val player = activePlayer ?: return
            trackListening(player, completed = reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO ||
                reason == Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT)
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            activePlayer?.let { trackListening(it) }
        }

        override fun onAudioSessionIdChanged(audioSessionId: Int) {
            audioEngineHost.onAudioSessionIdReady(audioSessionId)
        }

        override fun onMetadata(metadata: Metadata) {
            audioEngineHost.onTrackMetadata(metadata)
        }

        override fun onEvents(player: Player, events: Player.Events) {
            if (player === activePlayer && events.containsAny(
                    Player.EVENT_TIMELINE_CHANGED,
                    Player.EVENT_MEDIA_ITEM_TRANSITION,
                    Player.EVENT_PLAY_WHEN_READY_CHANGED,
                    Player.EVENT_PLAYBACK_SUPPRESSION_REASON_CHANGED,
                    Player.EVENT_IS_PLAYING_CHANGED
                )
            ) {
                refreshDownloadPlaybackGuard()
            }
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            val player = activePlayer ?: return
            trackListening(player)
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
        mainScope.launch {
            combine(
                networkMonitor.status.map { it.isOnline }.distinctUntilChanged(),
                billingRepository.offlinePlaybackAccess,
                playbackController.snapshot.map { it.currentSong?.id }.distinctUntilChanged()
            ) { _, _, _ -> }.collect { refreshDownloadPlaybackGuard() }
        }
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

    private fun buildExoPlayer(handleAudioFocus: Boolean): ExoPlayer {
        val httpFactory = DefaultHttpDataSource.Factory()
            .setAllowCrossProtocolRedirects(true)
            .setConnectTimeoutMs(HTTP_CONNECT_TIMEOUT_MS)
            .setReadTimeoutMs(HTTP_READ_TIMEOUT_MS)
        val dataSourceFactory = DefaultDataSource.Factory(this, httpFactory)
        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(
                MIN_BUFFER_MS,
                MAX_BUFFER_MS,
                BUFFER_FOR_PLAYBACK_MS,
                BUFFER_FOR_PLAYBACK_AFTER_REBUFFER_MS
            )
            .build()

        return ExoPlayer.Builder(this, playbackRenderersFactory(this))
            .setMediaSourceFactory(DefaultMediaSourceFactory(dataSourceFactory))
            .setLoadControl(loadControl)
            .setAudioAttributes(audioAttributes, handleAudioFocus)
            .setHandleAudioBecomingNoisy(handleAudioFocus)
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .build()
    }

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
                } else if (allowPlayback(targetPlayer)) {
                    super.play()
                }
            }

            override fun setPlayWhenReady(playWhenReady: Boolean) {
                if (!playWhenReady || allowPlayback(targetPlayer)) {
                    super.setPlayWhenReady(playWhenReady)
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

    private fun MediaItem.requiresOfflinePremium(): Boolean =
        localConfiguration?.uri?.toString()?.let {
            PlaybackController.requiresOfflineEntitlement(mediaId, it, networkMonitor.currentStatus().isOnline)
        } == true

    private fun allowPlayback(player: ExoPlayer): Boolean {
        val item = player.currentMediaItem ?: return true
        if (!item.requiresOfflinePremium()) return true
        val access = billingRepository.currentOfflinePlaybackAccess()
        if (access.isOnline || access.result == OfflinePlaybackResult.Allowed) return true
        blockDownloadedPlayback(player, item, offlinePlaybackNotice(access) ?: OfflinePlaybackNotice.REAUTHENTICATE)
        return false
    }

    private fun blockDownloadedPlayback(player: ExoPlayer, item: MediaItem, notice: OfflinePlaybackNotice) {
        if (player !== activePlayer) return
        if (player.playWhenReady || crossfadeJob?.isActive == true) {
            cancelCrossfadeSequence()
            player.pause()
        }
        playbackController.onDownloadedPlaybackBlocked(item.mediaId, notice)
    }

    private fun refreshDownloadPlaybackGuard() {
        downloadExpiryJob?.cancel()
        downloadExpiryJob = null
        val player = activePlayer ?: return
        val currentItem = player.currentMediaItem
        val incoming = standbyPlayer?.takeIf { it !== player && it.playWhenReady }?.currentMediaItem
        val firstUpcomingIndex = if (currentItem == null) 0 else player.currentMediaItemIndex + 1
        val upcomingDownloads = (firstUpcomingIndex until player.mediaItemCount).filter {
            player.getMediaItemAt(it).requiresOfflinePremium()
        }
        val access = billingRepository.currentOfflinePlaybackAccess()
        if (access.isOnline || access.result == OfflinePlaybackResult.Allowed) {
            currentItem?.let { playbackController.clearDownloadPlaybackBlock(it.mediaId) }
        } else {
            val notice = offlinePlaybackNotice(access) ?: OfflinePlaybackNotice.REAUTHENTICATE
            if (incoming?.requiresOfflinePremium() == true) cancelCrossfadeSequence()
            if (currentItem?.requiresOfflinePremium() == true) blockDownloadedPlayback(player, currentItem, notice)
            // Gapless transitions run in ExoPlayer and may occur without a MediaSession Play command.
            upcomingDownloads.asReversed().forEach { player.removeMediaItem(it) }
            return
        }

        if (currentItem?.requiresOfflinePremium() != true &&
            incoming?.requiresOfflinePremium() != true && upcomingDownloads.isEmpty()
        ) return
        val deadline = access.validUntilMillis ?: return
        downloadExpiryJob = mainScope.launch {
            delay((deadline - System.currentTimeMillis()).coerceAtLeast(1L))
            refreshDownloadPlaybackGuard()
        }
    }

    private fun startCrossfadeSequence(prepared: PreparedCrossfadeTrack) {
        val outgoing = activePlayer ?: return
        val crossfadeSec = audioEngineHost.crossfadeController.config.value.crossfadeSeconds
        if (crossfadeSec <= 0 || !outgoing.isPlaying) return
        if (PlaybackController.requiresOfflineEntitlement(prepared.song.id, prepared.audioUrl, networkMonitor.currentStatus().isOnline)) {
            val access = billingRepository.currentOfflinePlaybackAccess()
            if (!access.isOnline && access.result != OfflinePlaybackResult.Allowed) {
                audioEngineHost.clearPreparedNext()
                return
            }
        }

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
            trackListening(incoming)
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
            refreshDownloadPlaybackGuard()
        }
        refreshDownloadPlaybackGuard()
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
                            playCachedSongWithQueue(
                                song = cached.queue[targetIndex],
                                queue = cached.queue,
                                targetIndex = targetIndex
                            )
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
                val songs = cached.favoriteSongs.takeIfPlayable()
                    ?: runCatching { libraryRepository.loadLibraryOverview().favoriteSongs }.getOrDefault(emptyList())
                if (songs.isNotEmpty()) {
                    mainScope.launch {
                        playbackController.playList(
                            songs = songs,
                            sourceTitle = appLocaleManager.getString(R.string.player_service_source_favorites)
                        )
                    }
                }
            }
            QUICK_KIND_RECENTS -> {
                val songs = cached.recentSongs.takeIfPlayable()
                    ?: runCatching { libraryRepository.loadLibraryOverview().recentSongs }.getOrDefault(emptyList())
                if (songs.isNotEmpty()) {
                    mainScope.launch {
                        playbackController.playList(
                            songs = songs,
                            sourceTitle = appLocaleManager.getString(R.string.player_service_source_recent)
                        )
                    }
                }
            }
            QUICK_KIND_PLAYLIST -> {
                if (playlistId.isBlank()) return
                val cachedPlaylist = cached.pinnedPlaylist?.takeIf { it.id == playlistId }
                    ?: cached.libraryPlaylists.firstOrNull { it.id == playlistId }
                val songs = cachedPlaylist?.songs?.takeIfPlayable()
                    ?: runCatching {
                        libraryRepository.loadPlaylistDetail(playlistId, includeAvailableSongs = false).songs
                    }.getOrDefault(emptyList())
                if (songs.isNotEmpty()) {
                    mainScope.launch {
                        playbackController.playList(
                            songs = songs,
                            sourceTitle = cachedPlaylist?.name ?: "Playlist"
                        )
                    }
                }
            }
            QUICK_KIND_DAILY_MIX -> {
                val songs = cached.dailyMixSongs.takeIfPlayable()
                    ?: (cached.favoriteSongs + cached.recentSongs).distinctBy { it.id }.takeIfPlayable()
                    ?: runCatching {
                        val overview = libraryRepository.loadLibraryOverview()
                        (overview.favoriteSongs + overview.recentSongs).distinctBy { it.id }
                    }.getOrDefault(emptyList())
                if (songs.isNotEmpty()) {
                    mainScope.launch {
                        playbackController.playList(
                            songs = songs,
                            sourceTitle = appLocaleManager.getString(R.string.widget_quick_daily_mix)
                        )
                    }
                }
            }
        }
    }

    private fun restoreAndPlayCachedSong() {
        val cached = widgetPlaybackCache.read()
        val song = cached.song ?: return
        val idx = cached.queue.indexOfFirst { it.id == song.id }
        playCachedSongWithQueue(song = song, queue = cached.queue, targetIndex = idx)
    }

    private fun playCachedSongWithQueue(song: Song, queue: List<Song>, targetIndex: Int) {
        if (song.resolveAudioUrl().isNotBlank()) {
            playbackController.playSong(song, queue)
            return
        }
        serviceScope.launch {
            val freshSong = playerRepository.getSongById(song.id).getOrNull()
                ?.takeIf { it.resolveAudioUrl().isNotBlank() }
                ?: song
            val updatedQueue = if (targetIndex in queue.indices) {
                queue.toMutableList().apply { set(targetIndex, freshSong) }
            } else {
                queue.map { if (it.id == freshSong.id) freshSong else it }
            }
            mainScope.launch {
                playbackController.playSong(freshSong, updatedQueue)
            }
        }
    }

    private fun List<Song>.takeIfPlayable(): List<Song>? =
        takeIf { list -> list.isNotEmpty() && list.any { it.resolveAudioUrl().isNotBlank() } }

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
        private const val HTTP_CONNECT_TIMEOUT_MS = 15_000
        private const val HTTP_READ_TIMEOUT_MS = 20_000
        private const val MIN_BUFFER_MS = 15_000
        private const val MAX_BUFFER_MS = 50_000
        private const val BUFFER_FOR_PLAYBACK_MS = 1_000
        private const val BUFFER_FOR_PLAYBACK_AFTER_REBUFFER_MS = 2_000
        const val EXTRA_OPEN_PLAYER = "extra_open_player"
        const val EXTRA_WIDGET_DESTINATION = "extra_widget_destination"
        const val EXTRA_WIDGET_NOTICE = "extra_widget_notice"
        const val EXTRA_QUEUE_INDEX = "extra_queue_index"
        const val EXTRA_QUICK_KIND = "extra_quick_kind"
        const val EXTRA_PLAYLIST_ID = "extra_playlist_id"
        const val QUICK_KIND_FAVORITES = "favorites"
        const val QUICK_KIND_RECENTS = "recents"
        const val QUICK_KIND_PLAYLIST = "playlist"
        const val QUICK_KIND_DAILY_MIX = "daily_mix"
        const val ACTION_WIDGET_PLAY_PAUSE = "ntu.ntth.grandsoniq.action.WIDGET_PLAY_PAUSE"
        const val ACTION_WIDGET_NEXT = "ntu.ntth.grandsoniq.action.WIDGET_NEXT"
        const val ACTION_WIDGET_PREV = "ntu.ntth.grandsoniq.action.WIDGET_PREV"
        const val ACTION_WIDGET_TOGGLE_FAVORITE = "ntu.ntth.grandsoniq.action.WIDGET_TOGGLE_FAVORITE"
        const val ACTION_WIDGET_PLAY_QUEUE_INDEX = "ntu.ntth.grandsoniq.action.WIDGET_PLAY_QUEUE_INDEX"
        const val ACTION_WIDGET_PLAY_QUICK_COLLECTION = "ntu.ntth.grandsoniq.action.WIDGET_PLAY_QUICK_COLLECTION"
    }
}
