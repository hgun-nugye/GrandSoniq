package ntu.ntth.grandsoniq.feature.discover.data

import com.google.firebase.firestore.DocumentSnapshot
import ntu.ntth.grandsoniq.core.network.traceFirestoreRead
import com.google.firebase.firestore.FieldPath
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.Source
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.tasks.await
import ntu.ntth.grandsoniq.R
import ntu.ntth.grandsoniq.core.locale.AppLocaleManager
import ntu.ntth.grandsoniq.core.model.Album
import ntu.ntth.grandsoniq.core.model.Artist
import ntu.ntth.grandsoniq.core.model.HomeBanner
import ntu.ntth.grandsoniq.core.model.Playlist
import ntu.ntth.grandsoniq.core.model.Song
import ntu.ntth.grandsoniq.core.model.WeeklyRank
import ntu.ntth.grandsoniq.core.network.CatalogHydrator
import ntu.ntth.grandsoniq.core.network.FirestoreSchema.Collections
import ntu.ntth.grandsoniq.core.network.FirestoreSchema.GenreFields
import ntu.ntth.grandsoniq.core.network.FirestoreSchema.HomeBannerFields
import ntu.ntth.grandsoniq.core.network.FirestoreSchema.LibraryRelationFields
import ntu.ntth.grandsoniq.core.network.FirestoreSchema.PlaylistFields
import ntu.ntth.grandsoniq.core.network.FirestoreSchema.PlaylistSongFields
import ntu.ntth.grandsoniq.core.network.FirestoreSchema.SongArtistFields
import ntu.ntth.grandsoniq.core.network.FirestoreSchema.SongFields
import ntu.ntth.grandsoniq.core.network.FirestoreSchema.WHERE_IN_LIMIT
import ntu.ntth.grandsoniq.core.network.hydrateSongArtists
import ntu.ntth.grandsoniq.core.network.toAlbumSafe
import ntu.ntth.grandsoniq.core.network.toArtistSafe
import ntu.ntth.grandsoniq.core.network.toEpochMillis
import ntu.ntth.grandsoniq.core.network.toHomeBannerSafe
import ntu.ntth.grandsoniq.core.network.toPlaylistSafe
import ntu.ntth.grandsoniq.core.network.toSongSafe
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

internal data class UserPersonalizationSnapshot(
    val followingArtistIds: Set<String> = emptySet(),
    val favoriteSongIds: Set<String> = emptySet(),
    val recentSongIds: List<String> = emptyList(),
    val recentPlayCounts: Map<String, Int> = emptyMap(),
    val recentPlayedAtMs: Map<String, Long> = emptyMap(),
    val savedAlbumIds: Set<String> = emptySet(),
    val signalReferenceSongs: List<Song> = emptyList()
)

internal sealed interface BannerClickOutcome {
    data class NavigatePlaylist(val playlistId: String) : BannerClickOutcome
    data class NavigateAlbum(val albumId: String) : BannerClickOutcome
    data class NavigateArtist(val artistId: String) : BannerClickOutcome
    data class PlaySong(val song: Song) : BannerClickOutcome
    data class OpenNewsDetail(val banner: HomeBanner) : BannerClickOutcome
    data class Unavailable(val message: String) : BannerClickOutcome
}

/**
 * Repository tải dữ liệu Trang chủ và Khám phá kèm chiến lược Stale-While-Revalidate với [CatalogCacheStore].
 */
@Singleton
internal class DiscoverRepository @Inject constructor(
    private val firestore: FirebaseFirestore,
    private val cacheStore: CatalogCacheStore,
    private val catalogHydrator: CatalogHydrator,
    private val appLocaleManager: AppLocaleManager
) {
    private data class CachedPersonalizationSignals(
        val fetchedAtMs: Long,
        val snapshot: UserPersonalizationSnapshot
    )

    private val personalizationCache = ConcurrentHashMap<String, CachedPersonalizationSignals>()
    private val personalizationMutexes = ConcurrentHashMap<String, Mutex>()
    suspend fun loadCachedHome(): HomeCatalogSnapshot? =
        cacheStore.readHomeSnapshot()?.let { snapshot ->
            val playableSongs = snapshot.songs.filterPlayableOrEmpty()
            snapshot.copy(
                songs = playableSongs,
                playlists = snapshot.playlists.filter { it.isCuratedForHome }
            ).takeUnless { it.isEmpty || playableSongs.isEmpty() }
        }

    suspend fun refreshHome(forceRefresh: Boolean = false): Result<HomeCatalogSnapshot> = coroutineScope {
        if (!forceRefresh) {
            cacheStore.readHomeSnapshotIfFresh(HOME_CACHE_TTL_MS)?.let { fresh ->
                val playable = fresh.songs.filterPlayableOrEmpty()
                if (playable.isNotEmpty()) {
                    return@coroutineScope Result.success(
                        fresh.copy(
                            songs = playable,
                            playlists = fresh.playlists.filter { it.isCuratedForHome }
                        )
                    )
                }
            }
        }
        val querySource = if (forceRefresh) Source.SERVER else Source.DEFAULT
        val songsDeferred = async {
            runCatching {
                val recentRawDeferred = async {
                    runCatching {
                        firestore.collection(Collections.SONGS)
                            .orderBy(SongFields.CREATED_AT, Query.Direction.DESCENDING)
                            .limit(50)
                            .get(querySource)
                            .await()
                            .mapNotNull { it.toSongSafe() }
                    }.getOrElse {
                        firestore.collection(Collections.SONGS)
                            .limit(60)
                            .get(querySource)
                            .await()
                            .mapNotNull { it.toSongSafe() }
                    }
                }
                val popularRawDeferred = async {
                    runCatching {
                        firestore.collection(Collections.SONGS)
                            .orderBy(SongFields.PLAY_COUNT, Query.Direction.DESCENDING)
                            .limit(40)
                            .get(querySource)
                            .await()
                            .mapNotNull { it.toSongSafe() }
                    }.getOrDefault(emptyList())
                }
                val combinedRaw = (recentRawDeferred.await() + popularRawDeferred.await())
                    .filter { it.id.isNotBlank() }
                    .distinctBy { it.id }
                catalogHydrator.hydrateSongs(combinedRaw, includeUnapproved = false)
                    .sortedByDescending { it.createdAt }
                    .take(80)
            }
        }
        val albumsDeferred = async {
            runCatching {
                val raw = firestore.collection(Collections.ALBUMS)
                    .limit(24)
                    .get(querySource)
                    .await()
                    .mapNotNull { it.toAlbumSafe() }
                catalogHydrator.hydrateAlbums(raw, includeUnapproved = false)
            }
        }
        val artistsDeferred = async {
            runCatching {
                firestore.collection(Collections.ARTISTS)
                    .limit(24)
                    .get(querySource)
                    .await()
                    .mapNotNull { it.toArtistSafe() }
            }
        }
        val playlistsDeferred = async {
            runCatching {
                val docs = firestore.collection(Collections.PLAYLISTS)
                    .whereEqualTo(PlaylistFields.IS_PUBLIC, true)
                    .limit(50)
                    .get(querySource)
                    .await()
                    .documents
                catalogHydrator.hydratePlaylistsForHome(docs)
            }
        }

        val songsRes = songsDeferred.await()
        val albumsRes = albumsDeferred.await()
        val artistsRes = artistsDeferred.await()
        val playlistsRes = playlistsDeferred.await()

        val allFailed = songsRes.isFailure && albumsRes.isFailure && artistsRes.isFailure && playlistsRes.isFailure
        if (allFailed) {
            return@coroutineScope Result.failure(
                songsRes.exceptionOrNull()
                    ?: albumsRes.exceptionOrNull()
                    ?: IllegalStateException(appLocaleManager.getString(R.string.home_load_failed))
            )
        }

        val cachedFallback = cacheStore.readHomeSnapshot()
        val snapshot = HomeCatalogSnapshot(
            songs = songsRes.getOrElse { cachedFallback?.songs?.filterPlayableOrEmpty().orEmpty() },
            albums = albumsRes.getOrElse { cachedFallback?.albums.orEmpty() },
            artists = artistsRes.getOrElse { cachedFallback?.artists.orEmpty() },
            playlists = playlistsRes.getOrElse {
                cachedFallback?.playlists?.filter { it.isCuratedForHome }.orEmpty()
            }
        )
        runCatching { cacheStore.saveHomeSnapshot(snapshot) }
        Result.success(snapshot)
    }

    private val bannersMutex = Mutex()
    private var cachedBanners: List<HomeBanner>? = null
    private var bannersLoadedAt = 0L

    suspend fun loadActiveHomeBanners(forceRefresh: Boolean = false): List<HomeBanner> = bannersMutex.withLock {
        if (!forceRefresh && System.currentTimeMillis() - bannersLoadedAt in 0 until HOME_CACHE_TTL_MS) {
            cachedBanners?.let { return@withLock it }
        }
        try {
            val querySource = if (forceRefresh) Source.SERVER else Source.DEFAULT
            val snapshot = firestore.collection(Collections.HOME_BANNERS)
                .whereEqualTo(HomeBannerFields.IS_ACTIVE, true)
                .limit(15)
                .get(querySource)
                .await()
            traceFirestoreRead("home.banners", snapshot)
            val raw = snapshot.documents
                .mapNotNull { it.toHomeBannerSafe() }
                .filter { it.isActive }
                .sortedByDescending { it.priority }
            hydrateBannerArtwork(raw).also {
                if (!snapshot.metadata.isFromCache) {
                    cachedBanners = it
                    bannersLoadedAt = System.currentTimeMillis()
                }
            }
        } catch (cancel: kotlinx.coroutines.CancellationException) {
            throw cancel
        } catch (_: Exception) {
            cachedBanners.orEmpty()
        }
    }

    fun observeActiveHomeBanners(): Flow<List<HomeBanner>> = callbackFlow {
        var hydrateJob: Job? = null
        val registration = firestore.collection(Collections.HOME_BANNERS)
            .whereEqualTo(HomeBannerFields.IS_ACTIVE, true)
            .limit(20)
            .addSnapshotListener { snap, error ->
                if (error != null || snap == null) return@addSnapshotListener
                val raw = snap.documents
                    .mapNotNull { it.toHomeBannerSafe() }
                    .filter { it.isActive }
                    .sortedByDescending { it.priority }
                hydrateJob?.cancel()
                hydrateJob = launch {
                    val hydrated = runCatching { hydrateBannerArtwork(raw) }.getOrDefault(raw)
                    trySend(hydrated)
                }
            }
        awaitClose {
            hydrateJob?.cancel()
            registration.remove()
        }
    }

    /**
     * Đồng bộ ảnh cho các banner liên kết Playlist / Album / Nghệ sĩ trực tiếp từ chính đối tượng đích.
     */
    private suspend fun hydrateBannerArtwork(banners: List<HomeBanner>): List<HomeBanner> = coroutineScope {
        val linked = banners.filter { !it.isNewsBanner && !it.isPremiumBanner && it.targetId.isNotBlank() }
        if (linked.isEmpty()) return@coroutineScope banners

        suspend fun fetchDocsByIds(collection: String, ids: List<String>): Map<String, DocumentSnapshot> =
            ids.distinct().chunked(WHERE_IN_LIMIT).map { chunk ->
                async {
                    runCatching {
                        firestore.collection(collection)
                            .whereIn(FieldPath.documentId(), chunk)
                            .get()
                            .await()
                            .documents
                    }.getOrDefault(emptyList())
                }
            }.awaitAll().flatten().associateBy { it.id }

        val albumIds = linked.filter { it.normalizedTargetType == HomeBanner.TARGET_ALBUM }.map { it.targetId.trim() }
        val artistIds = linked.filter { it.normalizedTargetType == HomeBanner.TARGET_ARTIST }.map { it.targetId.trim() }
        val playlistIds = linked.filter { it.normalizedTargetType == HomeBanner.TARGET_PLAYLIST }.map { it.targetId.trim() }
        val songIds = linked.filter { it.normalizedTargetType == HomeBanner.TARGET_SONG }.map { it.targetId.trim() }

        val albumsDef = async { fetchDocsByIds(Collections.ALBUMS, albumIds) }
        val artistsDef = async { catalogHydrator.fetchArtistsByIds(artistIds) }
        val playlistsDef = async { fetchDocsByIds(Collections.PLAYLISTS, playlistIds) }
        val songsDef = async { catalogHydrator.fetchApprovedSongsByIds(songIds).associateBy { it.id } }

        val albumDocs = albumsDef.await()
        val parsedAlbums = albumDocs.mapValues { (_, doc) -> doc.toAlbumSafe() }
        val albumArtistIds = parsedAlbums.values
            .filterNotNull()
            .filter { it.artistName.isBlank() && it.artistId.isNotBlank() }
            .map { it.artistId.trim() }
        val allArtistIds = (artistIds + albumArtistIds).distinct()
        val artistsById = if (allArtistIds == artistIds.distinct()) {
            artistsDef.await()
        } else {
            val baseArtists = artistsDef.await()
            val missingIds = albumArtistIds.filter { it !in baseArtists }
            if (missingIds.isEmpty()) baseArtists
            else baseArtists + catalogHydrator.fetchArtistsByIds(missingIds)
        }
        val playlistDocs = playlistsDef.await()
        val songsById = songsDef.await()

        val parsedPlaylists = playlistDocs.mapValues { (_, doc) -> doc.toPlaylistSafe() }
        val blankCoverPlaylistIds = parsedPlaylists.values
            .filterNotNull()
            .filter { it.coverUrl.isBlank() }
            .map { it.id }
        val playlistFallbackCovers = if (blankCoverPlaylistIds.isNotEmpty()) {
            val playlistSongIds = runCatching {
                catalogHydrator.fetchPlaylistSongIds(blankCoverPlaylistIds)
            }.getOrDefault(emptyMap())
            val firstIds = blankCoverPlaylistIds.mapNotNull { pid ->
                playlistSongIds[pid]?.firstOrNull()?.takeIf(String::isNotBlank)
                    ?: parsedPlaylists[pid]?.songIds?.firstOrNull()?.takeIf(String::isNotBlank)
            }.distinct()
            val firstSongs = runCatching { catalogHydrator.fetchApprovedSongsByIds(firstIds) }
                .getOrDefault(emptyList())
                .associateBy { it.id }
            blankCoverPlaylistIds.associateWith { pid ->
                val orderedIds = playlistSongIds[pid].orEmpty().ifEmpty { parsedPlaylists[pid]?.songIds.orEmpty() }
                orderedIds.firstNotNullOfOrNull { sid -> firstSongs[sid]?.coverUrl?.takeIf(String::isNotBlank) }.orEmpty()
            }
        } else {
            emptyMap()
        }

        banners.map { banner ->
            if (banner.isNewsBanner || banner.isPremiumBanner) return@map banner
            val tid = banner.targetId.trim()
            val album = parsedAlbums[tid]
            val targetImage = when (banner.normalizedTargetType) {
                HomeBanner.TARGET_ALBUM -> album?.coverUrl.orEmpty()
                HomeBanner.TARGET_ARTIST -> ntu.ntth.grandsoniq.core.model.pickRealAvatarUrl(artistsById[tid]?.avatarUrl)
                HomeBanner.TARGET_PLAYLIST -> {
                    val direct = parsedPlaylists[tid]?.coverUrl.orEmpty()
                    direct.ifBlank { playlistFallbackCovers[tid].orEmpty() }
                }
                HomeBanner.TARGET_SONG -> songsById[tid]?.coverUrl.orEmpty()
                else -> ""
            }
            val fallbackSubtitle = if (banner.subtitle.isNotBlank()) {
                banner.subtitle
            } else {
                when (banner.normalizedTargetType) {
                    HomeBanner.TARGET_ALBUM -> album?.artistName?.takeIf { it.isNotBlank() }
                        ?: artistsById[album?.artistId.orEmpty()]?.name.orEmpty()
                    HomeBanner.TARGET_ARTIST -> artistsById[tid]?.name.orEmpty()
                    HomeBanner.TARGET_PLAYLIST -> parsedPlaylists[tid]?.ownerName.orEmpty()
                    HomeBanner.TARGET_SONG -> songsById[tid]?.artistName.orEmpty()
                    else -> ""
                }
            }
            banner.copy(
                imageUrl = targetImage.ifBlank { banner.imageUrl },
                subtitle = fallbackSubtitle
            )
        }
    }

    /**
     * Xác thực đối tượng liên kết của banner trước khi điều hướng để tránh trỏ tới nội dung đã bị xóa/ẩn.
     */
    suspend fun resolveBannerClickOutcome(
        banner: HomeBanner,
        isOnline: Boolean,
        isPlaylistDeletedLocally: (String) -> Boolean,
        cachedSongs: List<Song>,
        cachedAlbums: List<Album>,
        cachedArtists: List<Artist>,
        cachedPlaylists: List<Playlist>
    ): BannerClickOutcome {
        if (banner.isNewsBanner) {
            return BannerClickOutcome.OpenNewsDetail(banner)
        }
        val targetId = banner.targetId.trim()
        val unavailableMsg = appLocaleManager.getString(R.string.home_banner_target_unavailable)
        if (targetId.isBlank()) {
            return BannerClickOutcome.Unavailable(unavailableMsg)
        }

        suspend fun fetchTargetDoc(collection: String): DocumentSnapshot? {
            return try {
                firestore.collection(collection).document(targetId).get(Source.SERVER).await()
            } catch (_: Throwable) {
                runCatching {
                    firestore.collection(collection).document(targetId).get(Source.DEFAULT).await()
                }.getOrNull()
            }
        }

        return when (banner.normalizedTargetType) {
            HomeBanner.TARGET_ALBUM -> {
                if (!isOnline) {
                    if (cachedAlbums.any { it.id == targetId && it.isPubliclyApproved }) {
                        BannerClickOutcome.NavigateAlbum(targetId)
                    } else {
                        BannerClickOutcome.Unavailable(unavailableMsg)
                    }
                } else {
                    val album = fetchTargetDoc(Collections.ALBUMS)
                        ?.takeIf { it.exists() }
                        ?.toAlbumSafe()
                    if (album != null && album.isPubliclyApproved) {
                        BannerClickOutcome.NavigateAlbum(targetId)
                    } else {
                        BannerClickOutcome.Unavailable(unavailableMsg)
                    }
                }
            }

            HomeBanner.TARGET_ARTIST -> {
                if (!isOnline) {
                    if (cachedArtists.any { it.id == targetId && it.name.isNotBlank() }) {
                        BannerClickOutcome.NavigateArtist(targetId)
                    } else {
                        BannerClickOutcome.Unavailable(unavailableMsg)
                    }
                } else {
                    val artist = fetchTargetDoc(Collections.ARTISTS)
                        ?.takeIf { it.exists() }
                        ?.toArtistSafe()
                    if (artist != null && artist.name.isNotBlank()) {
                        BannerClickOutcome.NavigateArtist(targetId)
                    } else {
                        BannerClickOutcome.Unavailable(unavailableMsg)
                    }
                }
            }

            HomeBanner.TARGET_SONG -> {
                val cachedSong = cachedSongs.firstOrNull { it.id == targetId && it.isPubliclyApproved }
                if (!isOnline) {
                    if (cachedSong != null) BannerClickOutcome.PlaySong(cachedSong)
                    else BannerClickOutcome.Unavailable(unavailableMsg)
                } else {
                    val raw = fetchTargetDoc(Collections.SONGS)
                        ?.takeIf { it.exists() }
                        ?.toSongSafe()
                    if (raw != null && raw.isPubliclyApproved) {
                        val hydrated = catalogHydrator.hydrateSongs(listOf(raw), includeUnapproved = false)
                            .firstOrNull()
                            ?: cachedSong
                        if (hydrated != null) BannerClickOutcome.PlaySong(hydrated)
                        else BannerClickOutcome.Unavailable(unavailableMsg)
                    } else {
                        BannerClickOutcome.Unavailable(unavailableMsg)
                    }
                }
            }

            else -> {
                if (isPlaylistDeletedLocally(targetId)) {
                    return BannerClickOutcome.Unavailable(unavailableMsg)
                }
                if (!isOnline) {
                    if (cachedPlaylists.any { it.id == targetId && it.isPublic }) {
                        BannerClickOutcome.NavigatePlaylist(targetId)
                    } else {
                        BannerClickOutcome.Unavailable(unavailableMsg)
                    }
                } else {
                    val playlist = fetchTargetDoc(Collections.PLAYLISTS)
                        ?.takeIf { it.exists() }
                        ?.toPlaylistSafe()
                    if (playlist != null && playlist.isPublic) {
                        BannerClickOutcome.NavigatePlaylist(targetId)
                    } else {
                        BannerClickOutcome.Unavailable(unavailableMsg)
                    }
                }
            }
        }
    }

    suspend fun readCachedChart(): List<Song> =
        cacheStore.readSongs(CatalogCacheStore.KEY_DISCOVER_CHART).filterPlayableOrEmpty()
            .filter { it.weeklyRank != null }

    private val chartMutex = Mutex()

    private suspend fun refreshChartPublishers(songs: List<Song>): Pair<List<Song>, Boolean> {
        if (songs.isEmpty()) return songs to false
        val pubIds = songs.mapNotNull { it.publisherId.trim().takeIf(String::isNotBlank) }.distinct()
        val publishersById = if (pubIds.isNotEmpty()) {
            runCatching { catalogHydrator.fetchPublishersByIds(pubIds) }.getOrDefault(emptyMap())
        } else {
            emptyMap()
        }
        var changed = false
        val updated = songs.map { song ->
            val targetPubId = song.publisherId.trim()
            val nextPublisher = if (targetPubId.isBlank()) {
                null
            } else {
                publishersById[targetPubId] ?: song.publisher
            }
            if (nextPublisher != song.publisher) {
                changed = true
                song.copy(publisher = nextPublisher)
            } else {
                song
            }
        }
        return updated to changed
    }

    suspend fun refreshChart(
        forceRefresh: Boolean = false,
        expanded: Boolean = false
    ): Result<List<Song>> = runCatching {
        chartMutex.withLock {
            val key = CatalogCacheStore.KEY_DISCOVER_CHART
            val fullKey = key + "_full"
            val now = System.currentTimeMillis()
            val (cached, checkedAt) = cacheStore.readSongsWithTimestamp(key) ?: (emptyList<Song>() to null)
            val publishedAt = cached.firstOrNull()?.weeklyRank?.publishedAt
            if (!forceRefresh && !expanded && canReuseChartPreview(checkedAt, publishedAt, now)) {
                val (refreshed, changed) = refreshChartPublishers(cached)
                if (changed && checkedAt != null) {
                    cacheStore.saveSongs(key, refreshed, checkedAt)
                }
                return@withLock refreshed
            }
            val ref = firestore.collection("weekly_charts").document("global")
            val doc = ref.get(Source.SERVER).await()
            val updatedAt = doc.getLong("updated_at")
            if (!forceRefresh && updatedAt != null && updatedAt == publishedAt) {
                val full = cacheStore.readTimestamp(fullKey) == checkedAt
                if (!expanded || full) {
                    val (refreshed, _) = refreshChartPublishers(cached)
                    cacheStore.saveSongs(key, refreshed, now)
                    if (full) cacheStore.saveSongs(fullKey, emptyList(), now)
                    return@withLock refreshed
                }
            }
            val rows = (doc.get("rows") as? List<*>).orEmpty().filterIsInstance<Map<*, *>>()
            if (rows.isEmpty()) {
                cacheStore.saveSongs(key, emptyList(), now)
                cacheStore.saveSongs(fullKey, emptyList(), now)
                return@withLock emptyList<Song>()
            }
            val date = updatedAt?.let { updated ->
                java.text.SimpleDateFormat("HH:mm dd/MM/yyyy", java.util.Locale.getDefault())
                    .format(java.util.Date(updated))
            } ?: doc.getString("date").orEmpty()
            val limit = if (expanded) 50 else 5
            val ranks = rows.take(limit).mapIndexedNotNull { index, row ->
                val id = row["id"] as? String ?: return@mapIndexedNotNull null
                id to WeeklyRank(index + 1, (row["previous"] as? Number)?.toInt(), date, updatedAt)
            }.toMap()
            val songs = catalogHydrator.fetchApprovedSongsByIds(ranks.keys.toList())
                .filterPlayableOrEmpty().map { it.copy(weeklyRank = ranks[it.id]) }
            check(ranks.isEmpty() || songs.isNotEmpty()) { "Chart songs unavailable" }
            val stamp = now
            cacheStore.saveSongs(key, songs, stamp)
            if ((expanded || rows.size <= limit) && songs.size == ranks.size) {
                cacheStore.saveSongs(fullKey, emptyList(), stamp)
            }
            songs
        }
    }

    suspend fun readCachedGenreSongs(genreId: String): List<Song> =
        genreSongs(cacheStore.readSongs(CatalogCacheStore.genreSongsKey(genreId)), genreId.trim())

    suspend fun loadGenreSongs(genreId: String): Result<List<Song>> = runCatching {
        val genre = genreId.trim()
        require(genre.isNotEmpty())
        val key = CatalogCacheStore.genreSongsKey(genre)
        if (cacheStore.isFresh(key, GENRE_CACHE_TTL_MS)) return@runCatching readCachedGenreSongs(genre)
        val raw = firestore.collection(Collections.SONGS)
            .whereEqualTo(SongFields.MODERATION_STATUS, "approved")
            .whereEqualTo(SongFields.GENRE_ID, genre)
            .limit(GENRE_SONG_LIMIT).get(Source.SERVER).await().mapNotNull { it.toSongSafe() }
        val songs = genreSongs(catalogHydrator.hydrateSongs(raw), genre)
        cacheStore.saveSongs(key, songs, System.currentTimeMillis())
        songs
    }

    suspend fun readCachedReleases(): List<Song> =
        selectReleases(cacheStore.readSongs(CatalogCacheStore.KEY_DISCOVER_RELEASES).filterPlayableOrEmpty(),
            System.currentTimeMillis())

    suspend fun refreshReleases(forceRefresh: Boolean = false): Result<List<Song>> = runCatching {
        val key = CatalogCacheStore.KEY_DISCOVER_RELEASES
        val now = System.currentTimeMillis()
        if (!forceRefresh) {
            if (cacheStore.isFresh(key, DISCOVER_CACHE_TTL_MS)) return@runCatching readCachedReleases()
            // Home already loads the newest 50 posts. Keep its original expiration time.
            cacheStore.readSongsWithTimestamp(CatalogCacheStore.KEY_HOME_SONGS)?.let { (songs, stamp) ->
                if (now - stamp in 0 until DISCOVER_CACHE_TTL_MS) {
                    val recent = selectReleases(songs.filterPlayableOrEmpty(), now)
                    if (recent.size == RELEASE_COUNT) {
                        cacheStore.saveSongs(key, recent, stamp)
                        return@runCatching recent
                    }
                }
            }
        }
        val collection = firestore.collection(Collections.SONGS)
        val recent = try {
            loadRecentPosts(collection.whereEqualTo(SongFields.MODERATION_STATUS, "approved"), now)
        } catch (error: FirebaseFirestoreException) {
            if (error.code != FirebaseFirestoreException.Code.FAILED_PRECONDITION) throw error
            // Same single-field query as Home while the composite index is unavailable.
            loadRecentPosts(collection, now)
        }
        cacheStore.saveSongs(key, recent)
        recent
    }

    private suspend fun loadRecentPosts(base: Query, now: Long): List<Song> {
        val ordered = base.orderBy(SongFields.CREATED_AT, Query.Direction.DESCENDING)
            .limit(RELEASE_COUNT.toLong())
        var page = ordered
        val candidates = mutableListOf<Song>()
        // Only request another page if a post was hidden or lacks playable audio.
        for (i in 1..3) {
            val docs = page.get(Source.SERVER).await().documents
            val raw = selectReleases(docs.mapNotNull { it.toSongSafe() }, now)
            candidates += catalogHydrator.hydrateSongs(raw).filterPlayableOrEmpty()
            if (candidates.size >= RELEASE_COUNT || docs.size < RELEASE_COUNT) break
            page = ordered.startAfter(docs.last())
        }
        return selectReleases(candidates, now)
    }

    suspend fun readCachedGenres(): List<Pair<String, String>> = cacheStore.readGenres()

    suspend fun refreshGenres(forceRefresh: Boolean = false): Result<List<Pair<String, String>>> {
        if (!forceRefresh && cacheStore.isFresh(CatalogCacheStore.KEY_DISCOVER_GENRES, DISCOVER_CACHE_TTL_MS)) {
            val cached = cacheStore.readGenres()
            if (cached.isNotEmpty()) return Result.success(cached)
        }
        val querySource = if (forceRefresh) Source.SERVER else Source.DEFAULT
        return fetchAndCache(
            save = { cacheStore.saveGenres(it) }
        ) {
            firestore.collection(Collections.GENRES)
                .limit(50)
                .get(querySource)
                .await()
                .mapNotNull { doc ->
                    val name = (doc.data[GenreFields.NAME] as? String)?.trim().orEmpty()
                    if (name.isBlank()) null else doc.id to name
                }
        }
    }

    suspend fun loadUserPersonalizationSignals(uid: String): UserPersonalizationSnapshot {
        val cleanUid = uid.trim()
        if (cleanUid.isBlank()) return UserPersonalizationSnapshot()

        val now = System.currentTimeMillis()
        personalizationCache[cleanUid]?.let { cached ->
            if (now - cached.fetchedAtMs < PERSONALIZATION_SIGNALS_TTL_MS) {
                return cached.snapshot
            }
        }

        val uidMutex = personalizationMutexes.getOrPut(cleanUid) { Mutex() }
        return uidMutex.withLock {
            val lockedNow = System.currentTimeMillis()
            personalizationCache[cleanUid]?.let { cached ->
                if (lockedNow - cached.fetchedAtMs < PERSONALIZATION_SIGNALS_TTL_MS) {
                    return@withLock cached.snapshot
                }
            }
            fetchUserPersonalizationSignalsFromFirestore(cleanUid).also { fresh ->
                personalizationCache[cleanUid] = CachedPersonalizationSignals(
                    fetchedAtMs = System.currentTimeMillis(),
                    snapshot = fresh
                )
            }
        }
    }

    private suspend fun fetchUserPersonalizationSignalsFromFirestore(
        cleanUid: String
    ): UserPersonalizationSnapshot = coroutineScope {
        val followingDef = async {
            runCatching {
                firestore.collection(Collections.USER_FOLLOWING_ARTISTS)
                    .whereEqualTo(LibraryRelationFields.USER_ID, cleanUid)
                    .limit(MAX_PERSONALIZATION_RELATION_LIMIT)
                    .get()
                    .await()
                    .documents
                    .mapNotNull { it.getString(LibraryRelationFields.ARTIST_ID)?.trim()?.takeIf(String::isNotBlank) }
                    .toSet()
            }.getOrDefault(emptySet())
        }
        val favDef = async {
            runCatching {
                firestore.collection(Collections.USER_FAVORITE_SONGS)
                    .whereEqualTo(LibraryRelationFields.USER_ID, cleanUid)
                    .limit(MAX_PERSONALIZATION_RELATION_LIMIT)
                    .get()
                    .await()
                    .documents
                    .mapNotNull { it.getString(LibraryRelationFields.SONG_ID)?.trim()?.takeIf(String::isNotBlank) }
                    .toSet()
            }.getOrDefault(emptySet())
        }
        val recentDef = async {
            runCatching {
                firestore.collection(Collections.USER_RECENT_PLAYS)
                    .whereEqualTo(LibraryRelationFields.USER_ID, cleanUid)
                    .limit(MAX_PERSONALIZATION_RECENT_LIMIT)
                    .get()
                    .await()
                    .documents
                    .mapNotNull { doc ->
                        val songId = doc.getString(LibraryRelationFields.SONG_ID)?.trim()
                            ?.takeIf(String::isNotBlank) ?: return@mapNotNull null
                        val playedAtMs = doc.get(LibraryRelationFields.PLAYED_AT).toEpochMillis()
                        val count = (doc.get(LibraryRelationFields.PLAY_COUNT_BY_USER) as? Number)
                            ?.toInt()
                            ?.coerceAtLeast(1)
                            ?: ((doc.get("playCount") as? Number)?.toInt()?.coerceAtLeast(1) ?: 1)
                        Triple(songId, playedAtMs, count)
                    }
                    .sortedByDescending { it.second }
            }.getOrDefault(emptyList())
        }
        val savedAlbDef = async {
            runCatching {
                firestore.collection(Collections.USER_SAVED_ALBUMS)
                    .whereEqualTo(LibraryRelationFields.USER_ID, cleanUid)
                    .limit(MAX_PERSONALIZATION_RELATION_LIMIT)
                    .get()
                    .await()
                    .documents
                    .mapNotNull { it.getString(LibraryRelationFields.ALBUM_ID)?.trim()?.takeIf(String::isNotBlank) }
                    .toSet()
            }.getOrDefault(emptySet())
        }

        val followingIds = followingDef.await()
        val favoriteIds = favDef.await()
        val recentEntries = recentDef.await()
        val savedAlbIds = savedAlbDef.await()

        val recentIds = recentEntries.map { it.first }.distinct()
        val recentPlayCounts = buildMap<String, Int> {
            recentEntries.forEach { (songId, _, count) ->
                put(songId, maxOf(get(songId) ?: 0, count))
            }
        }
        val recentPlayedAtMs = buildMap<String, Long> {
            recentEntries.forEach { (songId, playedAtMs, _) ->
                if (playedAtMs > 0L) {
                    put(songId, maxOf(get(songId) ?: 0L, playedAtMs))
                }
            }
        }

        val referenceSongIds = (recentIds.take(18) + favoriteIds.take(10)).distinct().take(25)
        val referenceSongs = if (referenceSongIds.isNotEmpty()) {
            runCatching { catalogHydrator.fetchApprovedSongsByIds(referenceSongIds) }
                .getOrDefault(emptyList())
        } else {
            emptyList()
        }

        UserPersonalizationSnapshot(
            followingArtistIds = followingIds,
            favoriteSongIds = favoriteIds,
            recentSongIds = recentIds,
            recentPlayCounts = recentPlayCounts,
            recentPlayedAtMs = recentPlayedAtMs,
            savedAlbumIds = savedAlbIds,
            signalReferenceSongs = referenceSongs
        )
    }

    /**
     * Truy vấn bổ sung các bài hát `approved` theo thể loại và nghệ sĩ ưa thích để mở rộng
     * pool gợi ý (tìm thêm bài hát mới cùng thể loại/nghệ sĩ ngoài batch Home mặc định).
     */
    suspend fun fetchPersonalizedCandidateSongs(
        genreIds: List<String>,
        artistIds: List<String>,
        excludeSongIds: Set<String> = emptySet(),
        limit: Int = 36
    ): List<Song> = coroutineScope {
        val cleanGenreIds = genreIds.map { it.trim() }.filter { it.isNotBlank() }.distinct().take(3)
        val cleanArtistIds = artistIds.map { it.trim() }.filter { it.isNotBlank() }.distinct().take(5)
        if (cleanGenreIds.isEmpty() && cleanArtistIds.isEmpty()) return@coroutineScope emptyList()

        val genreSongsDeferred = async {
            if (cleanGenreIds.isEmpty()) {
                emptyList()
            } else {
                val raw = cleanGenreIds.map { genreId ->
                    async {
                        runCatching {
                            firestore.collection(Collections.SONGS)
                                .whereEqualTo(SongFields.GENRE_ID, genreId)
                                .limit(20)
                                .get()
                                .await()
                                .mapNotNull { it.toSongSafe() }
                        }.getOrDefault(emptyList())
                    }
                }.let { deferreds ->
                    deferreds.flatMap { it.await() }
                }
                catalogHydrator.hydrateSongs(raw, includeUnapproved = false)
            }
        }

        val artistSongsDeferred = async {
            if (cleanArtistIds.isEmpty()) {
                emptyList()
            } else {
                val linkedSongIds = cleanArtistIds.chunked(WHERE_IN_LIMIT).flatMap { chunk ->
                    runCatching {
                        firestore.collection(Collections.SONG_ARTISTS)
                            .whereIn(SongArtistFields.ARTIST_ID, chunk)
                            .limit(45)
                            .get()
                            .await()
                            .documents
                            .mapNotNull { it.getString(SongArtistFields.SONG_ID)?.trim()?.takeIf(String::isNotBlank) }
                    }.getOrDefault(emptyList())
                }.distinct()

                val prioritizedIds = (linkedSongIds.filterNot { it in excludeSongIds } +
                    linkedSongIds.filter { it in excludeSongIds })
                    .distinct()
                    .take(24)

                if (prioritizedIds.isEmpty()) {
                    emptyList()
                } else {
                    catalogHydrator.fetchApprovedSongsByIds(prioritizedIds)
                }
            }
        }

        (genreSongsDeferred.await() + artistSongsDeferred.await())
            .filterPlayableOrEmpty()
            .filter { it.isPubliclyApproved }
            .distinctBy { it.id }
            .take(limit)
    }

    suspend fun readCachedGenreShowcase(): List<Triple<String, String, String>> =
        cacheStore.readGenreShowcase().ifEmpty {
            val cachedGenres = cacheStore.readGenres()
            if (cachedGenres.isEmpty()) {
                emptyList()
            } else {
                val cachedHome = cacheStore.readHomeSnapshot()
                val songs = (cachedHome?.songs.orEmpty() +
                    cacheStore.readSongs(CatalogCacheStore.KEY_DISCOVER_CHART) +
                    cacheStore.readSongs(CatalogCacheStore.KEY_DISCOVER_RELEASES))
                    .distinctBy { it.id }
                val artistsById = cachedHome?.artists.orEmpty().associateBy { it.id }
                cachedGenres.map { (id, name) ->
                    Triple(
                        id,
                        name,
                        resolveRepresentativeGenreImage(
                            genreId = id,
                            genreName = name,
                            docCoverUrl = "",
                            songs = songs,
                            artistsById = artistsById
                        )
                    )
                }
            }
        }

    suspend fun refreshGenreShowcase(forceRefresh: Boolean = false): Result<List<Triple<String, String, String>>> = coroutineScope {
        if (!forceRefresh && cacheStore.isFresh(CatalogCacheStore.KEY_DISCOVER_GENRES_SHOWCASE, DISCOVER_CACHE_TTL_MS)) {
            val cached = cacheStore.readGenreShowcase()
            if (cached.isNotEmpty()) return@coroutineScope Result.success(cached)
        }
        val querySource = if (forceRefresh) Source.SERVER else Source.DEFAULT
        fetchAndCache(
            save = { list ->
                cacheStore.saveGenreShowcase(list)
                cacheStore.saveGenres(list.map { it.first to it.second })
            }
        ) {
            val genresDeferred = async {
                firestore.collection(Collections.GENRES).limit(50).get(querySource).await().documents
            }
            val cachedHome = cacheStore.readHomeSnapshotIfFresh(DISCOVER_CACHE_TTL_MS)
            val songsDeferred: kotlinx.coroutines.Deferred<List<Song>>? =
                if (!forceRefresh && cachedHome != null && cachedHome.songs.size >= 20) {
                    null
                } else {
                    async {
                        runCatching {
                            val raw = firestore.collection(Collections.SONGS)
                                .orderBy(SongFields.PLAY_COUNT, Query.Direction.DESCENDING)
                                .limit(80)
                                .get(querySource)
                                .await()
                                .mapNotNull { it.toSongSafe() }
                            catalogHydrator.hydrateSongs(raw, includeUnapproved = false)
                        }.getOrDefault(emptyList())
                    }
                }
            val artistsDeferred: kotlinx.coroutines.Deferred<List<Artist>>? =
                if (!forceRefresh && cachedHome != null && cachedHome.artists.isNotEmpty()) {
                    null
                } else {
                    async {
                        runCatching {
                            firestore.collection(Collections.ARTISTS)
                                .limit(60)
                                .get(querySource)
                                .await()
                                .mapNotNull { it.toArtistSafe() }
                        }.getOrDefault(emptyList())
                    }
                }

            val genreDocs = genresDeferred.await()
            val allSongs = (songsDeferred?.await().orEmpty() + cachedHome?.songs.orEmpty()).distinctBy { it.id }
            val artistsById = (artistsDeferred?.await().orEmpty() + cachedHome?.artists.orEmpty())
                .distinctBy { it.id }
                .associateBy { it.id }
                .toMutableMap()

            val rawGenres = if (genreDocs.isNotEmpty()) {
                genreDocs.mapNotNull { doc ->
                    val name = (doc.data?.get(GenreFields.NAME) as? String)?.trim().orEmpty()
                    if (name.isBlank()) null else Triple(
                        doc.id,
                        name,
                        (doc.data?.get("coverUrl") as? String)?.trim()
                            ?: (doc.data?.get("cover_url") as? String)?.trim()
                            ?: (doc.data?.get("imageUrl") as? String)?.trim().orEmpty()
                    )
                }
            } else {
                allSongs
                    .filter { it.genre.isNotBlank() }
                    .distinctBy { it.genre.trim().lowercase() }
                    .map { song ->
                        val gName = song.genre.trim()
                        val gId = song.genreID.ifBlank { gName.lowercase() }
                        Triple(gId, gName, "")
                    }
            }

            rawGenres.map { (genreId, genreName, docCoverUrl) ->
                val resolved = resolveRepresentativeGenreImage(
                    genreId = genreId,
                    genreName = genreName,
                    docCoverUrl = docCoverUrl,
                    songs = allSongs,
                    artistsById = artistsById
                )
                if (resolved.isNotBlank()) {
                    Triple(genreId, genreName, resolved)
                } else {
                    // Chỉ lấy tối đa 5 bài đại diện thô để tìm cover, tránh hydrate 50 bài cho mỗi thể loại rỗng.
                    val rawSampleSongs = runCatching {
                        firestore.collection(Collections.SONGS)
                            .whereEqualTo(SongFields.GENRE_ID, genreId.trim().lowercase())
                            .limit(5)
                            .get(querySource)
                            .await()
                            .mapNotNull { it.toSongSafe() }
                            .filter { it.isPubliclyApproved }
                    }.getOrDefault(emptyList())
                    val sampleSongs = catalogHydrator.hydrateSongs(rawSampleSongs, includeUnapproved = false)
                        .ifEmpty { rawSampleSongs }
                    val sampleCover = sampleSongs.firstOrNull { it.coverUrl.isNotBlank() }?.coverUrl?.trim().orEmpty()
                    val finalUrl = if (sampleCover.isNotBlank()) {
                        sampleCover
                    } else {
                        val missingArtistIds = sampleSongs
                            .flatMap { it.resolvedArtistIds() }
                            .filter { it.isNotBlank() && it !in artistsById }
                            .distinct()
                            .take(10)
                        if (missingArtistIds.isNotEmpty()) {
                            runCatching {
                                firestore.collection(Collections.ARTISTS)
                                    .whereIn(FieldPath.documentId(), missingArtistIds)
                                    .get(querySource)
                                    .await()
                                    .documents
                                    .mapNotNull { it.toArtistSafe() }
                                    .forEach { artist -> artistsById[artist.id] = artist }
                            }
                        }
                        resolveRepresentativeGenreImage(
                            genreId = genreId,
                            genreName = genreName,
                            docCoverUrl = docCoverUrl,
                            songs = sampleSongs,
                            artistsById = artistsById
                        )
                    }
                    Triple(genreId, genreName, finalUrl)
                }
            }
        }
    }

    private fun resolveRepresentativeGenreImage(
        genreId: String,
        genreName: String,
        docCoverUrl: String,
        songs: List<Song>,
        artistsById: Map<String, ntu.ntth.grandsoniq.core.model.Artist>
    ): String {
        val cleanId = genreId.trim().lowercase()
        val cleanName = genreName.trim().lowercase()
        val nameTokens = cleanName
            .split("/", ",", "&", "-")
            .map { it.trim() }
            .filter { it.length >= 2 }

        val matchingSongs = songs
            .filter { song ->
                val sId = song.genreID.trim().lowercase()
                val sName = song.genre.trim().lowercase()
                (cleanId.isNotBlank() && sId == cleanId) ||
                    (cleanName.isNotBlank() && sName == cleanName) ||
                    (sName.isNotBlank() && nameTokens.any { token -> sName.contains(token) || cleanName.contains(sName) })
            }
            .sortedWith(
                compareByDescending<Song> { it.playCount }
                    .thenByDescending { it.coverUrl.isNotBlank() }
                    .thenByDescending { it.createdAt }
            )

        // Bảng 09. artists 3NF không còn follower_count; ưu tiên nghệ sĩ xuất hiện trong bài hát nhiều lượt nghe & có tích xanh.
        val artistFrequency = matchingSongs
            .flatMap { it.resolvedArtistIds() }
            .groupingBy { it }
            .eachCount()

        val representativeArtistImage = matchingSongs
            .asSequence()
            .flatMap { it.resolvedArtistIds().asSequence() }
            .distinct()
            .mapNotNull { artistId -> artistsById[artistId] }
            .sortedWith(
                compareByDescending<Artist> { it.isVerified }
                    .thenByDescending { artistFrequency[it.id] ?: 0 }
                    .thenByDescending { it.followerCount }
            )
            .map { it.avatarUrl.trim().ifBlank { it.coverUrl.trim() } }
            .firstOrNull { it.isNotBlank() }

        val representativeSongCover = matchingSongs
            .firstOrNull { it.coverUrl.isNotBlank() }
            ?.coverUrl
            ?.trim()

        return representativeArtistImage?.takeIf { it.isNotBlank() }
            ?: representativeSongCover?.takeIf { it.isNotBlank() }
            ?: docCoverUrl.trim()
    }

    suspend fun resolveSongsByIds(songIds: List<String>): List<Song> {
        val cleanIds = songIds.map { it.trim() }.filter { it.isNotBlank() }.distinct()
        if (cleanIds.isEmpty()) return emptyList()
        val cachedSongs = runCatching {
            (cacheStore.readSongs(CatalogCacheStore.KEY_HOME_SONGS) +
                cacheStore.readSongs(CatalogCacheStore.KEY_DISCOVER_CHART) +
                cacheStore.readSongs(CatalogCacheStore.KEY_DISCOVER_RELEASES))
                .associateBy { it.id }
        }.getOrDefault(emptyMap())
        val missingIds = cleanIds.filterNot { it in cachedSongs || it.startsWith("local_") }
        val remoteSongs = if (missingIds.isNotEmpty()) {
            runCatching { catalogHydrator.fetchApprovedSongsByIds(missingIds) }
                .getOrDefault(emptyList())
                .associateBy { it.id }
        } else {
            emptyMap()
        }
        val combined = cachedSongs + remoteSongs
        return cleanIds.mapNotNull { combined[it] }
    }

    private fun List<Song>.filterPlayableOrEmpty(): List<Song> = filter {
        it.audioUrl.isNotBlank() ||
            it.audioUrls.normal.isNotBlank() ||
            it.audioUrls.high.isNotBlank() ||
            it.audioUrls.lossless.isNotBlank()
    }

    private suspend fun <T> fetchAndCache(
        save: suspend (T) -> Unit,
        fetch: suspend () -> T
    ): Result<T> = runCatching {
        val data = fetch()
        runCatching { save(data) }
        data
    }

    private companion object {
        private const val GENRE_SONG_LIMIT = 50L
        private const val GENRE_CACHE_TTL_MS = 60L * 60_000L
        const val HOME_CACHE_TTL_MS = 15L * 60_000L
        const val DISCOVER_CACHE_TTL_MS = 15L * 60_000L
        const val PERSONALIZATION_SIGNALS_TTL_MS = 3L * 60_000L
        const val MAX_PERSONALIZATION_RELATION_LIMIT = 150L
        const val MAX_PERSONALIZATION_RECENT_LIMIT = 50L
    }
}

private const val RELEASE_COUNT = 10

internal fun selectReleases(songs: List<Song>, now: Long): List<Song> =
    songs.filter { it.id.isNotBlank() && it.isPubliclyApproved && it.createdAt in 1..now && it.releaseAt <= now }
        .sortedWith(compareByDescending<Song> { it.createdAt }.thenByDescending { it.id })
        .distinctBy { it.id }
        .take(RELEASE_COUNT)

internal fun genreSongs(songs: List<Song>, genre: String, now: Long = System.currentTimeMillis()): List<Song> =
    songs.asSequence()
        .filter { it.id.isNotBlank() && it.isPubliclyApproved && it.releaseAt <= now }
        .filter { it.genreID.trim().equals(genre, ignoreCase = true) }
        .filter { it.audioUrl.isNotBlank() || it.audioUrls.normal.isNotBlank() ||
            it.audioUrls.high.isNotBlank() || it.audioUrls.lossless.isNotBlank() }
        .distinctBy { it.id }
        .map { it.copy(weeklyRank = null) }
        .sortedWith(
            compareByDescending<Song> { if (it.releaseAt > 0) it.releaseAt else it.createdAt }
                .thenByDescending { it.createdAt }
                .thenBy { it.id }
        )
        .toList()

// Expire at 00:45 Vietnam time, 30 minutes after the daily GitHub schedule.
private const val CHART_PERIOD = 24L * 3_600_000L
private const val CHART_OFFSET = 7L * 3_600_000L - 45L * 60_000L

internal fun untilNextChart(now: Long): Long =
    CHART_PERIOD - (now + CHART_OFFSET) % CHART_PERIOD

internal fun isChartFresh(saved: Long?, now: Long): Boolean =
    saved != null && saved <= now && now - saved < untilNextChart(saved)

internal const val CHART_RECHECK_MS = 15L * 60_000L

internal fun canReuseChartPreview(checkedAt: Long?, publishedAt: Long?, now: Long): Boolean {
    if (checkedAt == null || publishedAt == null || !isChartFresh(checkedAt, now)) return false
    // At 00:45 ICT expect a publication from 00:15 ICT or later. Retry delayed runs.
    val expected = now + untilNextChart(now) - CHART_PERIOD - 30L * 60_000L
    return publishedAt >= expected || now - checkedAt < CHART_RECHECK_MS
}
