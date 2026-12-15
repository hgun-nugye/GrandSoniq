package ntu.ntth.grandsoniq.integration.auto

import android.content.Context
import android.os.Bundle
import androidx.annotation.OptIn
import androidx.core.net.toUri
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.LibraryResult
import androidx.media3.session.MediaSession
import androidx.media3.session.SessionError
import com.google.common.collect.ImmutableList
import com.google.firebase.firestore.FirebaseFirestore
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import ntu.ntth.grandsoniq.R
import ntu.ntth.grandsoniq.core.audio.AudioQuality
import ntu.ntth.grandsoniq.core.audio.resolveAudioUrl
import ntu.ntth.grandsoniq.core.locale.AppLocaleManager
import ntu.ntth.grandsoniq.core.model.Playlist
import ntu.ntth.grandsoniq.core.model.Song
import ntu.ntth.grandsoniq.core.network.CatalogHydrator
import ntu.ntth.grandsoniq.core.network.FirestoreSchema.Collections
import ntu.ntth.grandsoniq.core.auth.OfflinePlaybackAccess
import ntu.ntth.grandsoniq.core.auth.OfflinePlaybackResult
import ntu.ntth.grandsoniq.core.network.NetworkMonitor
import ntu.ntth.grandsoniq.feature.auth.data.BillingRepository
import ntu.ntth.grandsoniq.core.network.toSongSafe
import ntu.ntth.grandsoniq.feature.discover.data.CatalogCacheStore
import ntu.ntth.grandsoniq.feature.discover.data.RecognitionMatcher
import ntu.ntth.grandsoniq.feature.library.data.LibraryRepository
import ntu.ntth.grandsoniq.feature.offline.data.OfflineRepository
import ntu.ntth.grandsoniq.feature.player.data.PlayerRepository
import ntu.ntth.grandsoniq.feature.player.service.AudioEngineHost
import ntu.ntth.grandsoniq.feature.player.service.PlaybackController
import ntu.ntth.grandsoniq.integration.widget.WidgetPlaybackCache
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Cấu trúc cây danh mục và bộ lọc tìm kiếm thuần Kotlin cho Android Auto & Google Assistant.
 */
object AutoMediaTree {
    const val ROOT_ID = "grandsoniq_root"
    const val NODE_FOR_YOU = "grandsoniq_for_you"
    const val NODE_FAVORITES = "grandsoniq_favorites"
    const val NODE_RECENT = "grandsoniq_recent"
    const val NODE_PLAYLISTS = "grandsoniq_playlists"
    const val NODE_OFFLINE = "grandsoniq_offline"
    const val PREFIX_PLAYLIST = "playlist:"

    fun rootMediaItem(context: Context? = null): MediaItem = toFolderMediaItem(
        id = ROOT_ID,
        title = "GrandSoniq",
        subtitle = str(context, R.string.auto_root_subtitle, "Thư viện nhạc cá nhân"),
        mediaType = MediaMetadata.MEDIA_TYPE_FOLDER_MIXED
    )

    fun topLevelCategories(context: Context? = null): List<MediaItem> = listOf(
        toFolderMediaItem(
            id = NODE_FOR_YOU,
            title = str(context, R.string.auto_for_you_title, "Nhạc cho hôm nay"),
            subtitle = str(context, R.string.auto_for_you_subtitle, "Gợi ý & Bảng xếp hạng"),
            mediaType = MediaMetadata.MEDIA_TYPE_FOLDER_MIXED
        ),
        toFolderMediaItem(
            id = NODE_FAVORITES,
            title = str(context, R.string.auto_favorites_title, "Bài hát yêu thích"),
            subtitle = str(context, R.string.auto_favorites_subtitle, "Danh sách đã thả tim"),
            mediaType = MediaMetadata.MEDIA_TYPE_FOLDER_MIXED
        ),
        toFolderMediaItem(
            id = NODE_RECENT,
            title = str(context, R.string.auto_recent_title, "Phát gần đây"),
            subtitle = str(context, R.string.auto_recent_subtitle, "Nghe tiếp những bài vừa phát"),
            mediaType = MediaMetadata.MEDIA_TYPE_FOLDER_MIXED
        ),
        toFolderMediaItem(
            id = NODE_PLAYLISTS,
            title = str(context, R.string.auto_playlists_title, "Playlist của bạn"),
            subtitle = str(context, R.string.auto_playlists_subtitle, "Các danh sách phát đã lưu"),
            mediaType = MediaMetadata.MEDIA_TYPE_FOLDER_PLAYLISTS
        ),
        toFolderMediaItem(
            id = NODE_OFFLINE,
            title = str(context, R.string.auto_offline_title, "Nhạc đã tải xuống"),
            subtitle = str(context, R.string.auto_offline_subtitle, "Phát không cần mạng"),
            mediaType = MediaMetadata.MEDIA_TYPE_FOLDER_MIXED
        )
    )

    private fun str(context: Context?, resId: Int, fallback: String): String =
        context?.getString(resId) ?: fallback

    fun toFolderMediaItem(
        id: String,
        title: String,
        subtitle: String = "",
        mediaType: Int = MediaMetadata.MEDIA_TYPE_FOLDER_MIXED
    ): MediaItem {
        val metadata = MediaMetadata.Builder()
            .setTitle(title)
            .setSubtitle(subtitle)
            .setIsBrowsable(true)
            .setIsPlayable(false)
            .setMediaType(mediaType)
            .build()
        return MediaItem.Builder()
            .setMediaId(id)
            .setMediaMetadata(metadata)
            .build()
    }

    fun toPlaylistFolderItem(playlist: Playlist, context: Context? = null): MediaItem = toFolderMediaItem(
        id = "$PREFIX_PLAYLIST${playlist.id}",
        title = playlist.name.ifBlank { "Playlist" },
        subtitle = context?.getString(R.string.home_album_tracks_count, playlist.songIds.size)
            ?: "${playlist.songIds.size} bài hát",
        mediaType = MediaMetadata.MEDIA_TYPE_FOLDER_PLAYLISTS
    )

    fun toBrowseSongMediaItem(song: Song, context: Context? = null): MediaItem =
        toPlayableMediaItem(song = song, uri = null, context = context)

    fun toPlayableMediaItem(song: Song, uri: String?, context: Context? = null): MediaItem {
        val metadata = MediaMetadata.Builder()
            .setTitle(song.title.ifBlank { song.id })
            .setArtist(song.artistName.ifBlank { str(context, R.string.common_artist, "Nghệ sĩ") })
            .setAlbumTitle(song.albumId)
            .setIsBrowsable(false)
            .setIsPlayable(true)
            .setMediaType(MediaMetadata.MEDIA_TYPE_MUSIC)
            .apply {
                if (song.coverUrl.isNotBlank()) {
                    setArtworkUri(song.coverUrl.toUri())
                }
            }
            .build()
        return MediaItem.Builder()
            .setMediaId(song.id)
            .setMediaMetadata(metadata)
            .apply {
                if (!uri.isNullOrBlank()) {
                    setUri(uri)
                }
            }
            .build()
    }

    fun scoreSongsForVoiceQuery(
        query: String,
        songs: List<Song>,
        artistQuery: String = "",
        albumQuery: String = "",
        limit: Int = 20
    ): List<Song> {
        val qNorm = RecognitionMatcher.normalizeText(query)
        val aNorm = RecognitionMatcher.normalizeText(artistQuery)
        val albNorm = RecognitionMatcher.normalizeText(albumQuery)
        if (qNorm.isBlank() && aNorm.isBlank() && albNorm.isBlank()) {
            return songs.take(limit)
        }
        val tokens = qNorm.split(' ').filter { it.length >= 2 }

        return songs.mapNotNull { song ->
            val sTitle = RecognitionMatcher.normalizeText(song.title)
            val sArtist = RecognitionMatcher.normalizeText(song.resolvedArtistNames().joinToString(" "))
            val sAlbum = RecognitionMatcher.normalizeText(song.albumId)
            val sLyrics = RecognitionMatcher.normalizeText(song.lyrics)
            var score = 0

            if (qNorm.isNotBlank()) {
                if (sTitle == qNorm) score += 120
                else if (sTitle.contains(qNorm)) score += 75
                if (sArtist == qNorm) score += 90
                else if (sArtist.contains(qNorm)) score += 60
                if (sLyrics.isNotBlank() && sLyrics.contains(qNorm)) score += 30
                tokens.forEach { token ->
                    if (sTitle.contains(token)) score += 16
                    if (sArtist.contains(token)) score += 14
                }
            }
            if (aNorm.isNotBlank() && sArtist.contains(aNorm)) {
                score += 65
            }
            if (albNorm.isNotBlank() && sAlbum.contains(albNorm)) {
                score += 40
            }
            if (score > 0) song to score else null
        }
            .sortedWith(compareByDescending<Pair<Song, Int>> { it.second }.thenByDescending { it.first.playCount })
            .map { it.first }
            .take(limit)
    }

    fun <T> pageList(items: List<T>, page: Int, pageSize: Int): List<T> {
        if (items.isEmpty() || page < 0 || pageSize <= 0) return emptyList()
        val fromIndex = (page.toLong() * pageSize.toLong()).coerceAtMost(items.size.toLong()).toInt()
        val toIndex = (fromIndex.toLong() + pageSize.toLong()).coerceAtMost(items.size.toLong()).toInt()
        return items.subList(fromIndex, toIndex)
    }
}

/**
 * Thành phần điều phối cây duyệt nhạc cho Android Auto và tìm kiếm/phát bằng giọng nói Google Assistant.
 */
@OptIn(UnstableApi::class)
@Singleton
class AutoMediaLibraryManager @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val catalogCacheStore: CatalogCacheStore,
    private val libraryRepository: LibraryRepository,
    private val playerRepository: PlayerRepository,
    private val offlineRepository: OfflineRepository,
    private val firestore: FirebaseFirestore,
    private val catalogHydrator: CatalogHydrator,
    private val networkMonitor: NetworkMonitor,
    private val billingRepository: BillingRepository,
    private val playbackController: PlaybackController,
    private val audioEngineHost: AudioEngineHost,
    private val widgetPlaybackCache: WidgetPlaybackCache,
    private val appLocaleManager: AppLocaleManager
) {
    @Volatile
    private var lastSearchQuery: String = ""

    @Volatile
    private var lastSearchSongs: List<Song> = emptyList()

    suspend fun getChildren(parentId: String, page: Int, pageSize: Int): LibraryResult<ImmutableList<MediaItem>> =
        withContext(Dispatchers.IO) {
            val locCtx = appLocaleManager.localizedContext(context)
            val items: List<MediaItem> = when {
                parentId == AutoMediaTree.ROOT_ID -> AutoMediaTree.topLevelCategories(locCtx)
                parentId == AutoMediaTree.NODE_FOR_YOU -> loadForYouSongs().map { AutoMediaTree.toBrowseSongMediaItem(it, locCtx) }
                parentId == AutoMediaTree.NODE_FAVORITES -> loadFavoriteSongs().map { AutoMediaTree.toBrowseSongMediaItem(it, locCtx) }
                parentId == AutoMediaTree.NODE_RECENT -> loadRecentSongs().map { AutoMediaTree.toBrowseSongMediaItem(it, locCtx) }
                parentId == AutoMediaTree.NODE_PLAYLISTS -> loadPlaylists().map { AutoMediaTree.toPlaylistFolderItem(it, locCtx) }
                parentId == AutoMediaTree.NODE_OFFLINE -> loadOfflineSongs().map { AutoMediaTree.toBrowseSongMediaItem(it, locCtx) }
                parentId.startsWith(AutoMediaTree.PREFIX_PLAYLIST) -> {
                    val playlistId = parentId.removePrefix(AutoMediaTree.PREFIX_PLAYLIST)
                    loadPlaylistSongs(playlistId).map { AutoMediaTree.toBrowseSongMediaItem(it, locCtx) }
                }
                else -> return@withContext LibraryResult.ofError(SessionError.ERROR_BAD_VALUE)
            }
            val paged = AutoMediaTree.pageList(items, page, pageSize)
            LibraryResult.ofItemList(paged, null)
        }

    suspend fun getItem(mediaId: String): LibraryResult<MediaItem> = withContext(Dispatchers.IO) {
        val locCtx = appLocaleManager.localizedContext(context)
        if (mediaId == AutoMediaTree.ROOT_ID) {
            return@withContext LibraryResult.ofItem(AutoMediaTree.rootMediaItem(locCtx), null)
        }
        AutoMediaTree.topLevelCategories(locCtx).firstOrNull { it.mediaId == mediaId }?.let {
            return@withContext LibraryResult.ofItem(it, null)
        }
        if (mediaId.startsWith(AutoMediaTree.PREFIX_PLAYLIST)) {
            val playlistId = mediaId.removePrefix(AutoMediaTree.PREFIX_PLAYLIST)
            val playlist = loadPlaylists().firstOrNull { it.id == playlistId }
            if (playlist != null) {
                return@withContext LibraryResult.ofItem(AutoMediaTree.toPlaylistFolderItem(playlist, locCtx), null)
            }
        }
        val song = findSongById(mediaId)
        if (song != null) {
            LibraryResult.ofItem(AutoMediaTree.toBrowseSongMediaItem(song, locCtx), null)
        } else {
            LibraryResult.ofError(SessionError.ERROR_BAD_VALUE)
        }
    }

    suspend fun performSearch(query: String): Int = withContext(Dispatchers.IO) {
        val pool = collectCatalogPool()
        val matches = AutoMediaTree.scoreSongsForVoiceQuery(query, pool, limit = 25)
        lastSearchQuery = query
        lastSearchSongs = matches
        matches.size
    }

    suspend fun getSearchResult(query: String, page: Int, pageSize: Int): List<MediaItem> =
        withContext(Dispatchers.IO) {
            val locCtx = appLocaleManager.localizedContext(context)
            val results = if (query == lastSearchQuery && lastSearchSongs.isNotEmpty()) {
                lastSearchSongs
            } else {
                val pool = collectCatalogPool()
                AutoMediaTree.scoreSongsForVoiceQuery(query, pool, limit = 25).also {
                    lastSearchQuery = query
                    lastSearchSongs = it
                }
            }
            AutoMediaTree.pageList(results, page, pageSize).map { AutoMediaTree.toBrowseSongMediaItem(it, locCtx) }
        }

    /**
     * Xử lý yêu cầu phát từ Android Auto hoặc Google Assistant (`onSetMediaItems` / `onAddMediaItems`).
     */
    suspend fun resolveForSessionPlayback(
        requestedItems: List<MediaItem>,
        startIndex: Int,
        startPositionMs: Long,
        sourceTitleOverride: String? = null
    ): MediaSession.MediaItemsWithStartPosition? = withContext(Dispatchers.IO) {
        val searchReq = requestedItems.firstOrNull { !it.requestMetadata.searchQuery.isNullOrBlank() }
        val (songs, resolvedStartIdx, resolvedTitle) = if (searchReq != null) {
            val q = searchReq.requestMetadata.searchQuery.orEmpty()
            val extras: Bundle? = searchReq.requestMetadata.extras
            val artist = extras?.getString(android.provider.MediaStore.EXTRA_MEDIA_ARTIST).orEmpty()
            val album = extras?.getString(android.provider.MediaStore.EXTRA_MEDIA_ALBUM).orEmpty()
            val matches = AutoMediaTree.scoreSongsForVoiceQuery(
                query = q,
                songs = collectCatalogPool(),
                artistQuery = artist,
                albumQuery = album,
                limit = 20
            )
            if (matches.isEmpty()) return@withContext null
            Triple(matches, 0, sourceTitleOverride ?: appLocaleManager.getString(R.string.auto_voice_search))
        } else {
            val firstId = requestedItems.firstOrNull()?.mediaId.orEmpty()
            when {
                firstId == AutoMediaTree.NODE_FAVORITES ->
                    Triple(loadFavoriteSongs(), 0, appLocaleManager.getString(R.string.auto_favorites_title))
                firstId == AutoMediaTree.NODE_RECENT ->
                    Triple(loadRecentSongs(), 0, appLocaleManager.getString(R.string.auto_recent_title))
                firstId == AutoMediaTree.NODE_FOR_YOU ->
                    Triple(loadForYouSongs(), 0, appLocaleManager.getString(R.string.auto_for_you_title))
                firstId == AutoMediaTree.NODE_OFFLINE ->
                    Triple(loadOfflineSongs(), 0, appLocaleManager.getString(R.string.auto_offline_title))
                firstId.startsWith(AutoMediaTree.PREFIX_PLAYLIST) -> {
                    val plId = firstId.removePrefix(AutoMediaTree.PREFIX_PLAYLIST)
                    val songs = loadPlaylistSongs(plId)
                    Triple(songs, 0, appLocaleManager.getString(R.string.auto_playlist_source))
                }
                else -> {
                    val resolvedList = requestedItems.mapNotNull { findSongById(it.mediaId) }
                    if (resolvedList.isEmpty()) return@withContext null
                    val expandedQueue = if (resolvedList.size == 1) {
                        val tapped = resolvedList.first()
                        val pool = loadForYouSongs()
                        if (pool.any { it.id == tapped.id }) pool else listOf(tapped) + pool.take(15)
                    } else {
                        resolvedList
                    }
                    val targetIdx = expandedQueue.indexOfFirst { it.id == resolvedList.first().id }
                        .coerceAtLeast(startIndex.coerceIn(0, expandedQueue.lastIndex))
                    Triple(expandedQueue, targetIdx, sourceTitleOverride ?: "Android Auto")
                }
            }
        }

        if (songs.isEmpty()) return@withContext null
        val quality = playbackController.snapshot.value.effectiveStreamQuality
        val playableEntries = buildPlayableItemsAndSongs(songs, quality)
        if (playableEntries.isEmpty()) return@withContext null

        val safeIndex = resolvedStartIdx.coerceIn(0, playableEntries.lastIndex)
        val filteredSongs = playableEntries.map { it.first }
        val mediaItems = playableEntries.map { it.second }
        val activeSong = filteredSongs[safeIndex]

        withContext(Dispatchers.Main.immediate) {
            playbackController.syncExternalSessionPlayback(
                songs = filteredSongs,
                index = safeIndex,
                sourceTitle = resolvedTitle,
                startPositionMs = startPositionMs.coerceAtLeast(0L),
                resolvedAudioUrl = mediaItems[safeIndex].localConfiguration?.uri?.toString().orEmpty()
            )
            audioEngineHost.onTrackStarted(activeSong)
        }

        MediaSession.MediaItemsWithStartPosition(
            mediaItems,
            safeIndex,
            startPositionMs.coerceAtLeast(0L)
        )
    }

    /**
     * Khôi phục hàng đợi phát gần nhất cho Android Auto / Bluetooth Playback Resumption.
     */
    suspend fun buildPlaybackResumptionItems(): MediaSession.MediaItemsWithStartPosition? =
        withContext(Dispatchers.IO) {
            val snapshot = playbackController.snapshot.value
            val cached = widgetPlaybackCache.read()
            val queue = snapshot.queue.ifEmpty { cached.queue }.ifEmpty { listOfNotNull(cached.song) }
            if (queue.isEmpty()) return@withContext null

            val quality = snapshot.effectiveStreamQuality
            val playable = buildPlayableItemsAndSongs(queue, quality)
            if (playable.isEmpty()) return@withContext null

            val targetIdx = snapshot.currentIndex
                .takeIf { it in playable.indices }
                ?: cached.currentIndex.coerceIn(0, playable.lastIndex)
            val resumePos = snapshot.currentPositionMs
                .takeIf { it > 0L }
                ?: cached.currentPositionMs.coerceAtLeast(0L)

            withContext(Dispatchers.Main.immediate) {
                playbackController.syncExternalSessionPlayback(
                    songs = playable.map { it.first },
                    index = targetIdx,
                    sourceTitle = snapshot.sourceTitle.ifBlank { appLocaleManager.getString(R.string.auto_resume_source) },
                    startPositionMs = resumePos,
                    resolvedAudioUrl = playable[targetIdx].second.localConfiguration?.uri?.toString().orEmpty()
                )
            }
            MediaSession.MediaItemsWithStartPosition(
                playable.map { it.second },
                targetIdx,
                resumePos
            )
        }

    /**
     * Kích hoạt phát trực tiếp từ Google Assistant `MEDIA_PLAY_FROM_SEARCH` trong MainActivity.
     */
    suspend fun playFromVoiceSearch(
        query: String,
        artistQuery: String = "",
        albumQuery: String = ""
    ): Result<Song> = withContext(Dispatchers.IO) {
        val pool = collectCatalogPool()
        val matches = AutoMediaTree.scoreSongsForVoiceQuery(
            query = query,
            songs = pool,
            artistQuery = artistQuery,
            albumQuery = albumQuery,
            limit = 20
        )
        val queue = matches.ifEmpty { pool.take(15) }
        val first = queue.firstOrNull()
            ?: return@withContext Result.failure(
                IllegalStateException(appLocaleManager.getString(R.string.auto_err_no_songs))
            )

        withContext(Dispatchers.Main.immediate) {
            playbackController.playList(
                songs = queue,
                shuffle = false,
                sourceTitle = if (query.isNotBlank()) {
                    appLocaleManager.getString(R.string.auto_voice_search_named, query)
                } else {
                    appLocaleManager.getString(R.string.auto_voice_play)
                }
            )
        }
        Result.success(first)
    }

    private suspend fun buildPlayableItemsAndSongs(
        songs: List<Song>,
        quality: AudioQuality
    ): List<Pair<Song, MediaItem>> {
        var offlineAccess: OfflinePlaybackAccess? = null
        return songs.mapNotNull { song ->
            val localPath = runCatching { offlineRepository.getLocalAudioPathIfDownloaded(song.id) }.getOrNull()
            val localUri = PlaybackController.resolveLocalUri(localPath)
            val fallbackUri = song.resolveAudioUrl(quality)
            val online = networkMonitor.currentStatus().isOnline
            val fileUri = localUri ?: fallbackUri.takeIf {
                PlaybackController.isDeviceLocalSong(song, it) && PlaybackController.isLocalPlayableUri(it)
            }
            val uri = when {
                fileUri != null && PlaybackController.isPremiumDownloadSource(song.id, fileUri) && !online -> {
                    val access = offlineAccess ?: billingRepository.refreshOfflinePlaybackAccess().also { offlineAccess = it }
                    fileUri.takeIf { access.result == OfflinePlaybackResult.Allowed }.orEmpty()
                }
                fileUri != null -> fileUri
                online && !PlaybackController.isLocalPlayableUri(fallbackUri) -> fallbackUri
                else -> ""
            }
            if (uri.isBlank()) null
            else song to AutoMediaTree.toPlayableMediaItem(song, uri)
        }
    }

    private suspend fun loadForYouSongs(): List<Song> {
        val home = runCatching { catalogCacheStore.readSongs(CatalogCacheStore.KEY_HOME_SONGS) }.getOrDefault(emptyList())
        val chart = runCatching { catalogCacheStore.readSongs(CatalogCacheStore.KEY_DISCOVER_CHART) }.getOrDefault(emptyList())
        val base = (home + chart)
            .distinctBy { it.id }
            .onlyPlayableSongs()
        if (base.isNotEmpty() || !networkMonitor.currentStatus().isOnline) return base
        return fetchOnlineHydratedSongs(limit = 25)
    }

    private suspend fun loadFavoriteSongs(): List<Song> {
        val cached = widgetPlaybackCache.read().favoriteSongs
        val remote = runCatching { libraryRepository.loadLibraryOverview().favoriteSongs }.getOrDefault(emptyList())
        return (remote + cached).distinctBy { it.id }
    }

    private suspend fun loadRecentSongs(): List<Song> {
        val cached = widgetPlaybackCache.read().recentSongs
        val remote = runCatching { libraryRepository.loadLibraryOverview().recentSongs }.getOrDefault(emptyList())
        return (remote + cached).distinctBy { it.id }
    }

    private suspend fun loadPlaylists(): List<Playlist> {
        return runCatching { libraryRepository.loadLibraryOverview().playlists }.getOrDefault(emptyList())
    }

    private suspend fun loadPlaylistSongs(playlistId: String): List<Song> {
        val cachedPlaylist = widgetPlaybackCache.read().libraryPlaylists.firstOrNull { it.id == playlistId }
        val remoteSongs = runCatching { libraryRepository.loadPlaylistDetail(playlistId).songs }.getOrDefault(emptyList())
        return (remoteSongs + cachedPlaylist?.songs.orEmpty()).distinctBy { it.id }
    }

    private suspend fun loadOfflineSongs(): List<Song> {
        val downloaded = runCatching { offlineRepository.observeDownloadedSongs().first() }.getOrDefault(emptyList())
        return downloaded.map { dl ->
            Song(
                id = dl.songId,
                title = dl.title,
                artistName = dl.artistName,
                coverUrl = dl.localCoverPath,
                audioUrl = dl.localAudioPath
            )
        }
    }

    private suspend fun collectCatalogPool(): List<Song> {
        val offline = loadOfflineSongs()
        val home = runCatching { catalogCacheStore.readSongs(CatalogCacheStore.KEY_HOME_SONGS) }.getOrDefault(emptyList())
        val chart = runCatching { catalogCacheStore.readSongs(CatalogCacheStore.KEY_DISCOVER_CHART) }.getOrDefault(emptyList())
        val releases = runCatching { catalogCacheStore.readSongs(CatalogCacheStore.KEY_DISCOVER_RELEASES) }.getOrDefault(emptyList())
        val cached = widgetPlaybackCache.read()
        val onlineSongs = if (networkMonitor.currentStatus().isOnline) {
            fetchOnlineHydratedSongs(limit = 80)
        } else {
            emptyList()
        }
        return (offline + cached.favoriteSongs + cached.recentSongs + onlineSongs + home + chart + releases)
            .filter { it.id.isNotBlank() && it.title.isNotBlank() }
            .distinctBy { it.id }
    }

    private suspend fun fetchOnlineHydratedSongs(limit: Long): List<Song> =
        runCatching {
            val raw = firestore.collection(Collections.SONGS)
                .limit(limit)
                .get()
                .await()
                .documents
                .mapNotNull { it.toSongSafe() }
            catalogHydrator.hydrateSongs(raw, includeUnapproved = false)
        }.getOrDefault(emptyList())

    private fun List<Song>.onlyPlayableSongs(): List<Song> = filter {
        it.audioUrl.isNotBlank() ||
            it.audioUrls.normal.isNotBlank() ||
            it.audioUrls.high.isNotBlank() ||
            it.audioUrls.lossless.isNotBlank()
    }

    private suspend fun findSongById(songId: String): Song? {
        if (songId.isBlank()) return null
        playbackController.snapshot.value.queue.firstOrNull { it.id == songId }?.let { return it }
        collectCatalogPool().firstOrNull { it.id == songId }?.let { return it }
        return if (networkMonitor.currentStatus().isOnline) {
            playerRepository.getSongById(songId).getOrNull()
        } else {
            null
        }
    }
}
