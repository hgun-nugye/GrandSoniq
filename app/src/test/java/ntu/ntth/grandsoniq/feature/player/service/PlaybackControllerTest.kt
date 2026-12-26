package ntu.ntth.grandsoniq.feature.player.service

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import ntu.ntth.grandsoniq.core.audio.AudioQuality
import ntu.ntth.grandsoniq.core.audio.SleepTimerManager
import ntu.ntth.grandsoniq.core.audio.SleepTimerPreset
import ntu.ntth.grandsoniq.core.auth.OfflinePlaybackAccess
import ntu.ntth.grandsoniq.core.auth.OfflinePlaybackResult
import ntu.ntth.grandsoniq.core.auth.PermissionCheckResult
import ntu.ntth.grandsoniq.core.auth.PermissionDenialReason
import ntu.ntth.grandsoniq.core.model.AudioUrls
import ntu.ntth.grandsoniq.core.model.Song
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackControllerTest {

    private class FakeMediaPlaybackBridge : MediaPlaybackBridge {
        data class LoadedTrack(
            val songId: String,
            val audioUrl: String,
            val startPositionMs: Long,
            val playWhenReady: Boolean
        )

        var listener: MediaPlaybackBridge.Listener? = null
            private set
        val loadedTracks = mutableListOf<LoadedTrack>()
        var playCalls = 0
        var pauseCalls = 0
        var stopCalls = 0
        var clearPreparedNextCalls = 0
        val seekCalls = mutableListOf<Long>()
        val repeatModes = mutableListOf<RepeatMode>()

        override fun setListener(listener: MediaPlaybackBridge.Listener?) {
            this.listener = listener
        }

        override fun setRepeatMode(mode: RepeatMode) {
            repeatModes += mode
        }

        override fun clearPreparedNext() {
            clearPreparedNextCalls++
        }

        override fun loadAndPlay(
            song: Song,
            audioUrl: String,
            startPositionMs: Long,
            playWhenReady: Boolean
        ) {
            loadedTracks += LoadedTrack(song.id, audioUrl, startPositionMs, playWhenReady)
            listener?.onPlaybackStateChanged(
                isPlaying = playWhenReady,
                isBuffering = false,
                currentPositionMs = startPositionMs,
                durationMs = song.duration.coerceAtLeast(180_000L)
            )
        }

        override fun play() {
            playCalls++
            listener?.onPlaybackStateChanged(true, false, 0L, 180_000L)
        }

        override fun pause() {
            pauseCalls++
            listener?.onPlaybackStateChanged(false, false, 0L, 180_000L)
        }

        override fun seekTo(positionMs: Long) {
            seekCalls += positionMs
        }

        override fun stop() {
            stopCalls++
        }

        fun completeCurrentTrack() {
            listener?.onTrackEnded()
        }
    }

    private fun song(
        id: String,
        url: String = "https://cdn/$id.mp3",
        losslessUrl: String = ""
    ) = Song(
        id = id,
        title = "Song $id",
        artistName = "Artist $id",
        audioUrl = url,
        audioUrls = AudioUrls(normal = url, high = url, lossless = losslessUrl),
        duration = 200_000L
    )

    private fun newController(
        bridge: FakeMediaPlaybackBridge = FakeMediaPlaybackBridge(),
        scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    ): Triple<PlaybackController, FakeMediaPlaybackBridge, SleepTimerManager> {
        val sleepTimer = SleepTimerManager(scope)
        val controller = PlaybackController(bridge, sleepTimer, scope)
        return Triple(controller, bridge, sleepTimer)
    }

    @Test
    fun `playSong sets queue sourceTitle and resolves audio url`() {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val (controller, bridge, _) = newController(scope = scope)
        val queue = listOf(song("s1"), song("s2"))

        controller.playSong(queue[1], queue = queue, sourceTitle = "Trang chủ")

        val snap = controller.snapshot.value
        assertEquals("s2", snap.currentSong?.id)
        assertEquals(1, snap.currentIndex)
        assertEquals("Trang chủ", snap.sourceTitle)
        assertTrue(snap.isPlaying)
        assertNull(snap.errorMessage)
        assertEquals("https://cdn/s2.mp3", bridge.loadedTracks.last().audioUrl)
        scope.cancel()
    }

    @Test
    fun `playSong with empty audioUrl sets errorMessage instead of crashing`() {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val (controller, bridge, _) = newController(scope = scope)

        controller.playSong(song("s_empty", url = ""))

        val snap = controller.snapshot.value
        assertFalse(snap.isPlaying)
        assertEquals(PlaybackController.MISSING_AUDIO_URL_MESSAGE, snap.errorMessage)
        assertEquals(1, bridge.stopCalls)
        scope.cancel()
    }

    @Test
    fun `previous plays the last reordered history entry even after seeking`() {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val (controller, bridge, _) = newController(scope = scope)
        val q = listOf(song("s1"), song("s2"), song("s3"))
        controller.playSong(q[2], queue = q)
        controller.moveQueueItem(0, 1)

        controller.seekTo(10_000L)
        assertEquals(10_000L, controller.snapshot.value.currentPositionMs)
        assertEquals(10_000L, bridge.seekCalls.last())

        controller.skipPrevious()
        assertEquals("s1", controller.snapshot.value.currentSong?.id)
        controller.skipPrevious()
        assertEquals("s2", controller.snapshot.value.currentSong?.id)
        controller.seekTo(5_000L)
        controller.skipPrevious()
        assertEquals(5_000L, controller.snapshot.value.currentPositionMs)
        controller.toggleShuffle()
        controller.moveQueueItem(2, 1)
        controller.skipNext()
        assertEquals("s3", controller.snapshot.value.currentSong?.id)
        scope.cancel()
    }

    @Test
    fun `onTrackEnded respects RepeatMode OFF ALL and ONE`() {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val (controller, bridge, sleepTimer) = newController(scope = scope)
        val q = listOf(song("s1"), song("s2"))
        controller.playSong(q[0], queue = q)

        // OFF advances to s2 then stops at end
        bridge.completeCurrentTrack()
        assertEquals("s2", controller.snapshot.value.currentSong?.id)
        bridge.completeCurrentTrack()
        assertFalse(controller.snapshot.value.isPlaying)

        // ALL wraps from last back to first
        controller.cycleRepeatMode()
        assertEquals(RepeatMode.ALL, controller.snapshot.value.repeatMode)
        controller.playSong(q[1], queue = q)
        bridge.completeCurrentTrack()
        assertEquals("s1", controller.snapshot.value.currentSong?.id)

        // ONE replays the same song and syncs repeat mode to MediaPlaybackBridge
        controller.cycleRepeatMode()
        assertEquals(RepeatMode.ONE, controller.snapshot.value.repeatMode)
        assertEquals(listOf(RepeatMode.ALL, RepeatMode.ONE), bridge.repeatModes)
        bridge.completeCurrentTrack()
        assertEquals("s1", controller.snapshot.value.currentSong?.id)

        // Works together with shuffle and stops at end when END_OF_SONG sleep timer is set
        controller.toggleShuffle()
        controller.seekTo(25_000L)
        bridge.listener?.onRepeatedCurrentTrack()
        assertEquals("s1", controller.snapshot.value.currentSong?.id)
        assertEquals(0L, controller.snapshot.value.currentPositionMs)
        assertTrue(controller.snapshot.value.isPlaying)

        sleepTimer.selectPreset(SleepTimerPreset.END_OF_SONG)
        bridge.listener?.onRepeatedCurrentTrack()
        assertFalse(controller.snapshot.value.isPlaying)
        assertFalse(sleepTimer.state.value.isActive)
        scope.cancel()
    }

    @Test
    fun `queue mutations insert next append to user queue before playlist and remove cleanly`() {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val (controller, _, _) = newController(scope = scope)
        val s1 = song("s1")
        val s2 = song("s2")
        val s3 = song("s3")
        val s4 = song("s4")

        controller.playSong(s1, queue = listOf(s1, s2), sourceTitle = "Playlist")
        controller.playNextInQueue(s3)
        controller.addToQueue(s4)

        assertEquals(listOf("s1", "s3", "s4", "s2"), controller.snapshot.value.queue.map { it.id })
        assertEquals(setOf("s3", "s4"), controller.snapshot.value.userQueuedSongIds)

        controller.removeFromQueue(1)
        assertEquals(listOf("s1", "s4", "s2"), controller.snapshot.value.queue.map { it.id })
        assertEquals(setOf("s4"), controller.snapshot.value.userQueuedSongIds)
        assertEquals(0, controller.snapshot.value.currentIndex)
        scope.cancel()
    }

    @Test
    fun `multiple playNextInQueue calls keep selection order right after current song`() {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        try {
            val (controller, _, _) = newController(scope = scope)
            val s1 = song("s1")
            val p1 = song("p1")
            val p2 = song("p2")
            val n1 = song("n1")
            val n2 = song("n2")
            val n3 = song("n3")
            val n4 = song("n4")
            val u1 = song("u1")

            controller.playSong(s1, queue = listOf(s1, p1, p2), sourceTitle = "Playlist")
            controller.addToQueue(u1)

            controller.playNextInQueue(n1)
            controller.playNextInQueue(n2)
            controller.playNextInQueue(n3)

            assertEquals(
                listOf("s1", "n1", "n2", "n3", "u1", "p1", "p2"),
                controller.snapshot.value.queue.map { it.id }
            )

            controller.skipNext()
            assertEquals("n1", controller.snapshot.value.currentSong?.id)
            assertEquals(1, controller.snapshot.value.currentIndex)

            controller.playNextInQueue(n4)
            assertEquals(
                listOf("s1", "n1", "n2", "n3", "n4", "u1", "p1", "p2"),
                controller.snapshot.value.queue.map { it.id }
            )

            controller.skipNext()
            assertEquals("n2", controller.snapshot.value.currentSong?.id)
            controller.skipNext()
            assertEquals("n3", controller.snapshot.value.currentSong?.id)
            controller.skipNext()
            assertEquals("n4", controller.snapshot.value.currentSong?.id)
            controller.skipNext()
            assertEquals("u1", controller.snapshot.value.currentSong?.id)
            controller.skipNext()
            assertEquals("p1", controller.snapshot.value.currentSong?.id)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `playQueueAt preserves preceding and remaining songs in queue without losing tracks`() {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        try {
            val (controller, _, _) = newController(scope = scope)
            val s0 = song("s0")
            val s1 = song("s1")
            val s2 = song("s2")
            val s3 = song("s3")

            controller.playSong(s0, queue = listOf(s0, s1, s2, s0, s3), sourceTitle = "Album")
            controller.playQueueAt(3)

            val snapAfterForwardJump = controller.snapshot.value
            assertEquals(3, snapAfterForwardJump.currentIndex)
            assertEquals("s0", snapAfterForwardJump.currentSong?.id)
            assertEquals(listOf("s0", "s1", "s2", "s0", "s3"), snapAfterForwardJump.queue.map { it.id })

            controller.playQueueAt(2)
            val snapAtS2 = controller.snapshot.value
            assertEquals(2, snapAtS2.currentIndex)
            assertEquals("s2", snapAtS2.currentSong?.id)
            assertEquals(listOf("s0", "s1", "s2", "s0", "s3"), snapAtS2.queue.map { it.id })

            controller.playQueueAt(0)
            val snapBackToStart = controller.snapshot.value
            assertEquals(0, snapBackToStart.currentIndex)
            assertEquals("s0", snapBackToStart.currentSong?.id)
            assertEquals(listOf("s0", "s1", "s2", "s0", "s3"), snapBackToStart.queue.map { it.id })
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `queueReorderPermissionGate blocks moveQueueItem for Free while allowing Premium`() {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        try {
            val (controller, _, _) = newController(scope = scope)
            var allowed = false
            controller.queueReorderPermissionGate = {
                if (allowed) {
                    PermissionCheckResult.Allowed
                } else {
                    PermissionCheckResult.Denied(
                        reason = PermissionDenialReason.PREMIUM_REQUIRED,
                        message = "Premium required"
                    )
                }
            }
            val songs = listOf(song("s0"), song("s1"), song("s2"))
            controller.playSong(songs[0], queue = songs)

            // Free bị chặn đổi thứ tự hàng đợi nhưng vẫn Shuffle bình thường
            controller.moveQueueItem(fromIndex = 2, toIndex = 1)
            assertEquals(listOf("s0", "s1", "s2"), controller.snapshot.value.queue.map { it.id })
            controller.toggleShuffle()
            assertTrue(controller.snapshot.value.isShuffle)

            // Nâng lên Premium -> cho phép đổi thứ tự
            allowed = true
            controller.moveQueueItem(fromIndex = 2, toIndex = 1)
            assertEquals(listOf("s0", "s2", "s1"), controller.snapshot.value.queue.map { it.id })
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `user queued songs play in FIFO order ahead of playlist tracks even when shuffle is active`() {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        try {
            val (controller, _, _) = newController(scope = scope)
            val p1 = song("p1")
            val p2 = song("p2")
            val p3 = song("p3")
            val u1 = song("u1")
            val u2 = song("u2")

            controller.playList(listOf(p1, p2, p3), shuffle = false, sourceTitle = "Chill")
            controller.toggleShuffle()
            assertTrue(controller.snapshot.value.isShuffle)

            controller.enqueueSong(u1)
            controller.enqueueSong(u2)

            assertEquals(listOf("p1", "u1", "u2", "p2", "p3"), controller.snapshot.value.queue.map { it.id })
            assertEquals(setOf("u1", "u2"), controller.snapshot.value.userQueuedSongIds)

            controller.skipNext()
            assertEquals("u1", controller.snapshot.value.currentSong?.id)
            controller.skipNext()
            assertEquals("u2", controller.snapshot.value.currentSong?.id)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `enqueueSong detects duplicates and supports undo removal`() {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        try {
            val (controller, _, _) = newController(scope = scope)
            val s1 = song("s1")
            val s2 = song("s2")
            val s3 = song("s3")

            assertEquals(QueueAddResult.STARTED_PLAYBACK, controller.enqueueSong(s1))
            assertEquals(QueueAddResult.ALREADY_IN_QUEUE, controller.enqueueSong(s1))

            assertEquals(QueueAddResult.ADDED_TO_QUEUE, controller.enqueueSong(s2))
            assertEquals(QueueAddResult.ADDED_TO_QUEUE, controller.enqueueSong(s3))
            assertEquals(QueueAddResult.ALREADY_IN_QUEUE, controller.enqueueSong(s2))
            assertEquals(listOf("s1", "s2", "s3"), controller.snapshot.value.queue.map { it.id })

            controller.removeLastFromQueueIfMatches("s3")
            assertEquals(listOf("s1", "s2"), controller.snapshot.value.queue.map { it.id })

            // Removing active song via undo is safely ignored
            controller.removeLastFromQueueIfMatches("s1")
            assertEquals(listOf("s1", "s2"), controller.snapshot.value.queue.map { it.id })
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `removing the only queued song stops playback and clears the current song`() {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        try {
            val (controller, bridge, _) = newController(scope = scope)
            val currentSong = song("s1")
            controller.playSong(currentSong)
            assertEquals(currentSong.id, controller.snapshot.value.currentSong?.id)
            assertTrue(controller.snapshot.value.isPlaying)

            controller.removeFromQueue(0)

            val snapshot = controller.snapshot.value
            assertTrue(snapshot.queue.isEmpty())
            assertNull(snapshot.currentSong)
            assertFalse(snapshot.isPlaying)
            assertEquals(1, bridge.stopCalls)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `stopPlayback stops bridge and clears queue and currentSong`() {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        try {
            val (controller, bridge, _) = newController(scope = scope)
            val s1 = song("s1")
            val s2 = song("s2")
            controller.playSong(s1, queue = listOf(s1, s2))
            assertTrue(controller.snapshot.value.isPlaying)
            assertEquals("s1", controller.snapshot.value.currentSong?.id)

            controller.stopPlayback()

            val snapshot = controller.snapshot.value
            assertNull(snapshot.currentSong)
            assertTrue(snapshot.queue.isEmpty())
            assertEquals(-1, snapshot.currentIndex)
            assertFalse(snapshot.isPlaying)
            assertEquals(1, bridge.stopCalls)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `setAudioQuality reloads active track with selected quality`() {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val (controller, bridge, _) = newController(scope = scope)
        val richSong = song("s1", url = "https://cdn/s1-high.mp3", losslessUrl = "https://cdn/s1.flac")

        controller.playSong(richSong)
        controller.seekTo(45_000L)
        controller.setAudioQuality(AudioQuality.LOSSLESS)

        val reloaded = bridge.loadedTracks.last()
        assertEquals("https://cdn/s1.flac", reloaded.audioUrl)
        assertEquals(45_000L, reloaded.startPositionMs)
        scope.cancel()
    }

    @Test
    fun `end of song sleep timer stops track completion instead of advancing`() {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val (controller, bridge, sleepTimer) = newController(scope = scope)
        val q = listOf(song("s1"), song("s2"))
        controller.playSong(q[0], queue = q)
        sleepTimer.selectPreset(SleepTimerPreset.END_OF_SONG)

        bridge.completeCurrentTrack()

        assertEquals("s1", controller.snapshot.value.currentSong?.id)
        assertFalse(controller.snapshot.value.isPlaying)
        assertFalse(sleepTimer.state.value.isActive)
        scope.cancel()
    }

    @Test
    fun `seekTo ignores immediate stale pre-seek ticks until player reaches target`() {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val (controller, bridge, _) = newController(scope = scope)
        controller.playSong(song("s1"))

        controller.seekTo(120_000L)
        assertEquals(120_000L, controller.snapshot.value.currentPositionMs)

        // Simulated stale tick emitted right before ExoPlayer finishes async seek
        bridge.listener?.onPositionTick(currentPositionMs = 2_500L, durationMs = 200_000L)
        assertEquals(120_000L, controller.snapshot.value.currentPositionMs)

        // Tick once player settles near the target position
        bridge.listener?.onPositionTick(currentPositionMs = 120_400L, durationMs = 200_000L)
        assertEquals(120_400L, controller.snapshot.value.currentPositionMs)
        scope.cancel()
    }

    @Test
    fun `playSong falls back to downloaded local file when offline`() {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val bridge = FakeMediaPlaybackBridge()
        val sleepTimer = SleepTimerManager(scope)
        val controller = PlaybackController(
            mediaBridge = bridge,
            sleepTimerManager = sleepTimer,
            scope = scope,
            localAudioPathResolver = { songId ->
                if (songId == "s1") "/data/user/0/app/files/offline_music/s1.mp3" else null
            },
            isNetworkOnline = { false }
        )

        controller.playSong(song("s1", url = "https://cdn/s1.mp3"))

        val snap = controller.snapshot.value
        assertTrue(snap.isPlaying)
        assertNull(snap.errorMessage)
        assertTrue(bridge.loadedTracks.last().audioUrl.startsWith("file:/"))
        scope.cancel()
    }

    @Test
    fun `offline playlist queue keeps only downloaded songs and skips unavailable entries`() {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val bridge = FakeMediaPlaybackBridge()
        val controller = PlaybackController(
            mediaBridge = bridge,
            sleepTimerManager = SleepTimerManager(scope),
            scope = scope,
            localAudioPathResolver = { songId ->
                if (songId == "saved-1" || songId == "saved-2") "/offline/$songId.mp3" else null
            },
            isNetworkOnline = { false }
        )
        val songs = listOf(song("stream"), song("saved-1"), song("saved-2"))

        controller.playSong(songs[0], songs)

        assertEquals("saved-1", controller.snapshot.value.currentSong?.id)
        assertEquals(listOf("saved-1", "saved-2"), controller.snapshot.value.queue.map { it.id })
        controller.skipNext()
        assertEquals("saved-2", controller.snapshot.value.currentSong?.id)
        assertTrue(bridge.loadedTracks.last().audioUrl.startsWith("file:"))
        scope.cancel()
    }

    @Test
    fun `expired downloaded song streams online and cannot resume after disconnect`() {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val bridge = FakeMediaPlaybackBridge()
        var online = true
        val controller = PlaybackController(
            mediaBridge = bridge,
            sleepTimerManager = SleepTimerManager(scope),
            scope = scope,
            localAudioPathResolver = { "/data/user/0/app/files/offline_music/s1.mp3" },
            isNetworkOnline = { online },
            offlinePlaybackAccessChecker = {
                OfflinePlaybackAccess(OfflinePlaybackResult.PremiumExpired, isOnline = online, serverVerified = online)
            }
        )

        controller.playSong(song("s1"))

        assertEquals("https://cdn/s1.mp3", bridge.loadedTracks.last().audioUrl)
        assertTrue(controller.snapshot.value.isPlaying)
        assertEquals(ntu.ntth.grandsoniq.core.auth.OfflinePlaybackNotice.PREMIUM_EXPIRED,
            controller.snapshot.value.offlinePlaybackNotice)
        controller.togglePlayPause()
        online = false
        controller.togglePlayPause()
        assertFalse(controller.snapshot.value.isPlaying)
        assertEquals(1, bridge.loadedTracks.size)
        assertEquals(ntu.ntth.grandsoniq.core.auth.OfflinePlaybackNotice.PREMIUM_MAY_HAVE_EXPIRED,
            controller.snapshot.value.downloadPlaybackBlock)
        scope.cancel()
    }

    @Test
    fun `expired downloaded song is blocked when offline`() {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val bridge = FakeMediaPlaybackBridge()
        val controller = PlaybackController(
            mediaBridge = bridge,
            sleepTimerManager = SleepTimerManager(scope),
            scope = scope,
            localAudioPathResolver = { "/data/user/0/app/files/offline_music/s1.mp3" },
            isNetworkOnline = { false },
            offlinePlaybackAccessChecker = {
                OfflinePlaybackAccess(OfflinePlaybackResult.PremiumExpired, isOnline = false, serverVerified = false)
            }
        )

        controller.playSong(song("s1"))

        assertFalse(controller.snapshot.value.isPlaying)
        assertTrue(bridge.loadedTracks.isEmpty())
        assertEquals(1, bridge.stopCalls)
        assertEquals(ntu.ntth.grandsoniq.core.auth.OfflinePlaybackNotice.PREMIUM_MAY_HAVE_EXPIRED,
            controller.snapshot.value.offlinePlaybackNotice)
        scope.cancel()
    }

    @Test
    fun `playSong reports network required for un-downloaded track when offline`() {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val bridge = FakeMediaPlaybackBridge()
        val sleepTimer = SleepTimerManager(scope)
        val controller = PlaybackController(
            mediaBridge = bridge,
            sleepTimerManager = sleepTimer,
            scope = scope,
            localAudioPathResolver = { null },
            isNetworkOnline = { false }
        )

        controller.playSong(song("s_remote", url = "https://cdn/s_remote.mp3"))

        val snap = controller.snapshot.value
        assertFalse(snap.isPlaying)
        assertNull(snap.errorMessage)
        assertEquals(
            ntu.ntth.grandsoniq.core.auth.OfflinePlaybackNotice.NETWORK_REQUIRED,
            snap.offlinePlaybackNotice
        )
        assertEquals(1, bridge.stopCalls)
        assertTrue(bridge.loadedTracks.isEmpty())
        scope.cancel()
    }

    @Test
    fun `blocked active download stays visible and cannot resume after expiry`() {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val bridge = FakeMediaPlaybackBridge()
        var result: OfflinePlaybackResult = OfflinePlaybackResult.Allowed
        val controller = PlaybackController(
            mediaBridge = bridge,
            sleepTimerManager = SleepTimerManager(scope),
            scope = scope,
            isNetworkOnline = { false },
            offlinePlaybackAccessChecker = {
                OfflinePlaybackAccess(result, isOnline = false, serverVerified = false)
            }
        )
        val download = song("saved-1", url = "file:///offline/saved-1.mp3")
        val notice = ntu.ntth.grandsoniq.core.auth.OfflinePlaybackNotice.PREMIUM_MAY_HAVE_EXPIRED
        controller.playSong(download)

        result = OfflinePlaybackResult.PremiumExpired
        controller.onDownloadedPlaybackBlocked(download.id, notice)
        assertEquals(download.id, controller.snapshot.value.currentSong?.id)
        assertEquals(notice, controller.snapshot.value.downloadPlaybackBlock)
        bridge.listener?.onPlaybackStateChanged(true, false, 10_000L, 200_000L)
        assertFalse(controller.snapshot.value.isPlaying)

        controller.togglePlayPause()

        assertFalse(controller.snapshot.value.isPlaying)
        assertEquals(1, bridge.loadedTracks.size)
        assertEquals(0, bridge.playCalls)
        assertEquals(notice, controller.snapshot.value.downloadPlaybackBlock)
        scope.cancel()
    }

    @Test
    fun `resume after automatic transition checks rights for the new downloaded source`() {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val bridge = FakeMediaPlaybackBridge()
        var online = true
        var result: OfflinePlaybackResult = OfflinePlaybackResult.Allowed
        val controller = PlaybackController(
            mediaBridge = bridge,
            sleepTimerManager = SleepTimerManager(scope),
            scope = scope,
            isNetworkOnline = { online },
            offlinePlaybackAccessChecker = {
                OfflinePlaybackAccess(result, isOnline = online, serverVerified = false)
            }
        )
        val streamed = song("streamed")
        val downloaded = song("downloaded", url = "file:///offline/downloaded.mp3")
        controller.playSong(streamed, listOf(streamed, downloaded))
        bridge.listener?.onAutoTransitionToPreparedNext(downloaded.id, 0L, 200_000L)
        assertEquals(downloaded.id, controller.snapshot.value.currentSong?.id)
        controller.pause()

        online = false
        result = OfflinePlaybackResult.PremiumExpired
        controller.togglePlayPause()

        assertEquals(0, bridge.playCalls)
        assertFalse(controller.snapshot.value.isPlaying)
        assertEquals(
            ntu.ntth.grandsoniq.core.auth.OfflinePlaybackNotice.PREMIUM_MAY_HAVE_EXPIRED,
            controller.snapshot.value.downloadPlaybackBlock
        )
        scope.cancel()
    }

    @Test
    fun `expired download signal cannot stop a different current song`() {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val (controller, _, _) = newController(scope = scope)
        controller.playSong(song("playing"))
        controller.onDownloadedPlaybackBlocked(
            "previous",
            ntu.ntth.grandsoniq.core.auth.OfflinePlaybackNotice.PREMIUM_MAY_HAVE_EXPIRED
        )
        assertTrue(controller.snapshot.value.isPlaying)
        assertNull(controller.snapshot.value.downloadPlaybackBlock)
        scope.cancel()
    }

    @Test
    fun `downloaded and buffered catalog tracks require entitlement offline but device files do not`() {
        assertTrue(PlaybackController.requiresOfflineEntitlement("song", "https://cdn/song.mp3", online = false))
        assertFalse(PlaybackController.requiresOfflineEntitlement("song", "https://cdn/song.mp3", online = true))
        assertFalse(PlaybackController.requiresOfflineEntitlement("local_42", "file:///music/song.mp3", online = false))
        assertTrue(PlaybackController.isPremiumDownloadSource("download", "file:///offline/song.mp3"))
        assertFalse(PlaybackController.isPremiumDownloadSource("download", "https://cdn/song.mp3"))
        assertFalse(PlaybackController.isPremiumDownloadSource("local_42", "file:///music/song.mp3"))
        assertFalse(PlaybackController.isPremiumDownloadSource("media-42", "content://media/external/audio/media/42"))
    }

    @Test
    fun `device local songs play freely for guest and free users both online and offline without preview limit`() {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val bridge = FakeMediaPlaybackBridge()
        var previewReached = false
        val controller = PlaybackController(
            mediaBridge = bridge,
            sleepTimerManager = SleepTimerManager(scope),
            scope = scope,
            isNetworkOnline = { false },
            offlinePlaybackAccessChecker = {
                OfflinePlaybackAccess(OfflinePlaybackResult.NotSignedIn, isOnline = false, serverVerified = false)
            }
        ).apply {
            previewLimitMsProvider = { 30_000L }
            onPreviewLimitReached = { previewReached = true }
        }

        val deviceSong = Song(
            id = "local_42",
            title = "My Device MP3",
            artistName = "Unknown",
            audioUrl = "content://media/external/audio/media/42",
            duration = 240_000L
        )
        controller.playSong(deviceSong, queue = listOf(deviceSong))

        val snap = controller.snapshot.value
        assertTrue(snap.isPlaying)
        assertNull(snap.offlinePlaybackNotice)
        assertNull(snap.errorMessage)
        assertEquals("content://media/external/audio/media/42", bridge.loadedTracks.last().audioUrl)

        // Should NOT stop at 30s preview cap for user's own local file
        bridge.listener?.onPositionTick(currentPositionMs = 45_000L, durationMs = 240_000L)
        assertTrue(controller.snapshot.value.isPlaying)
        assertFalse(previewReached)
        scope.cancel()
    }

    @Test
    fun `continueIfCurrentSong keeps position and queue when same song is playing and resumes when paused`() {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val bridge = FakeMediaPlaybackBridge()
        val controller = PlaybackController(
            mediaBridge = bridge,
            sleepTimerManager = SleepTimerManager(scope),
            scope = scope
        )

        val song1 = Song(id = "s1", title = "Song 1", audioUrl = "https://cdn/s1.mp3", duration = 200_000L)
        val song2 = Song(id = "s2", title = "Song 2", audioUrl = "https://cdn/s2.mp3", duration = 180_000L)
        controller.playSong(song1, queue = listOf(song1, song2), sourceTitle = "My Playlist")
        val initialLoadCount = bridge.loadedTracks.size

        bridge.listener?.onPositionTick(currentPositionMs = 72_000L, durationMs = 200_000L)

        // Mở link trùng bài đang phát: không nạp lại track, giữ nguyên vị trí 72s & hàng đợi 2 bài
        assertTrue(controller.continueIfCurrentSong("s1"))
        assertEquals(initialLoadCount, bridge.loadedTracks.size)
        assertEquals(0, bridge.playCalls)
        assertEquals(72_000L, controller.snapshot.value.currentPositionMs)
        assertEquals(listOf("s1", "s2"), controller.snapshot.value.queue.map { it.id })
        assertTrue(controller.snapshot.value.isPlaying)

        // Nếu đang tạm dừng cùng bài: gọi resume (`mediaBridge.play()`) thay vì nạp lại track từ đầu
        controller.pause()
        assertFalse(controller.snapshot.value.isPlaying)
        assertTrue(controller.continueIfCurrentSong("s1"))
        assertEquals(initialLoadCount, bridge.loadedTracks.size)
        assertEquals(1, bridge.playCalls)
        assertTrue(controller.snapshot.value.isPlaying)

        // Mở link bài khác: trả về false để ViewModel tải bài mới
        assertFalse(controller.continueIfCurrentSong("s2"))
        scope.cancel()
    }
}
