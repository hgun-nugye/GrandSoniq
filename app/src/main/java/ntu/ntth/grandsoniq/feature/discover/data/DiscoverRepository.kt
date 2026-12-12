package ntu.ntth.grandsoniq.feature.discover.data

import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.Source
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.tasks.await
import ntu.ntth.grandsoniq.R
import ntu.ntth.grandsoniq.core.locale.AppLocaleManager
import ntu.ntth.grandsoniq.core.model.Song
import ntu.ntth.grandsoniq.core.network.toAlbumSafe
import ntu.ntth.grandsoniq.core.network.toArtistSafe
import ntu.ntth.grandsoniq.core.network.toPlaylistSafe
import ntu.ntth.grandsoniq.core.network.toSongSafe
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Repository tải dữ liệu Trang chủ và Khám phá kèm chiến lược Stale-While-Revalidate với [CatalogCacheStore].
 */
@Singleton
internal class DiscoverRepository @Inject constructor(
    private val firestore: FirebaseFirestore,
    private val cacheStore: CatalogCacheStore,
    private val appLocaleManager: AppLocaleManager
) {
    suspend fun loadCachedHome(): HomeCatalogSnapshot? =
        cacheStore.readHomeSnapshot()?.let { snapshot ->
            snapshot.copy(
                playlists = snapshot.playlists.filter { it.isCuratedForHome }
            ).takeUnless { it.isEmpty }
        }

    suspend fun refreshHome(): Result<HomeCatalogSnapshot> = coroutineScope {
        val songsDeferred = async {
            runCatching {
                firestore.collection("songs").limit(50).get(Source.SERVER).await()
                    .mapNotNull { it.toSongSafe() }
                    .filter { it.isPubliclyApproved }
                    .sortedByDescending { it.createdAt }
            }
        }
        val albumsDeferred = async {
            runCatching {
                firestore.collection("albums").limit(24).get(Source.SERVER).await()
                    .mapNotNull { it.toAlbumSafe() }
                    .filter { it.isPubliclyApproved }
            }
        }
        val artistsDeferred = async {
            runCatching {
                firestore.collection("artists").limit(24).get(Source.SERVER).await()
                    .mapNotNull { it.toArtistSafe() }
            }
        }
        val playlistsDeferred = async {
            runCatching {
                firestore.collection("playlists")
                    .whereEqualTo("is_public", true)
                    .limit(50)
                    .get(Source.SERVER)
                    .await()
                    .mapNotNull { it.toPlaylistSafe() }
                    .filter { it.isCuratedForHome }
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
            songs = songsRes.getOrElse { cachedFallback?.songs.orEmpty() },
            albums = albumsRes.getOrElse { cachedFallback?.albums.orEmpty() },
            artists = artistsRes.getOrElse { cachedFallback?.artists.orEmpty() },
            playlists = playlistsRes.getOrElse {
                cachedFallback?.playlists?.filter { it.isCuratedForHome }.orEmpty()
            }
        )
        runCatching { cacheStore.saveHomeSnapshot(snapshot) }
        Result.success(snapshot)
    }

    suspend fun readCachedChart(): List<Song> =
        cacheStore.readSongs(CatalogCacheStore.KEY_DISCOVER_CHART)

    suspend fun refreshChart(): Result<List<Song>> = fetchAndCache(
        save = { cacheStore.saveSongs(CatalogCacheStore.KEY_DISCOVER_CHART, it) }
    ) {
        firestore.collection("songs")
            .orderBy("play_count", Query.Direction.DESCENDING)
            .limit(24)
            .get(Source.SERVER)
            .await()
            .mapNotNull { it.toSongSafe() }
            .filter { it.isPubliclyApproved }
    }

    suspend fun readCachedReleases(): List<Song> =
        cacheStore.readSongs(CatalogCacheStore.KEY_DISCOVER_RELEASES)

    suspend fun refreshReleases(): Result<List<Song>> = fetchAndCache(
        save = { cacheStore.saveSongs(CatalogCacheStore.KEY_DISCOVER_RELEASES, it) }
    ) {
        firestore.collection("songs")
            .orderBy("created_at", Query.Direction.DESCENDING)
            .limit(12)
            .get(Source.SERVER)
            .await()
            .mapNotNull { it.toSongSafe() }
            .filter { it.isPubliclyApproved }
            .take(2)
    }

    suspend fun readCachedGenres(): List<Pair<String, String>> = cacheStore.readGenres()

    suspend fun refreshGenres(): Result<List<Pair<String, String>>> = fetchAndCache(
        save = { cacheStore.saveGenres(it) }
    ) {
        firestore.collection("genres")
            .get(Source.SERVER)
            .await()
            .mapNotNull { doc ->
                val name = (doc.data["name"] as? String)?.trim().orEmpty()
                if (name.isBlank()) null else doc.id to name
            }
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

    suspend fun refreshGenreShowcase(): Result<List<Triple<String, String, String>>> = coroutineScope {
        fetchAndCache(
            save = { list ->
                cacheStore.saveGenreShowcase(list)
                cacheStore.saveGenres(list.map { it.first to it.second })
            }
        ) {
            val genresDeferred = async {
                firestore.collection("genres").get(Source.SERVER).await().documents
            }
            val cachedHome = cacheStore.readHomeSnapshot()
            val songsDeferred = async {
                runCatching {
                    firestore.collection("songs")
                        .orderBy("play_count", Query.Direction.DESCENDING)
                        .limit(80)
                        .get(Source.SERVER)
                        .await()
                        .mapNotNull { it.toSongSafe() }
                        .filter { it.isPubliclyApproved }
                }.getOrDefault(emptyList())
            }
            val artistsDeferred = async {
                runCatching {
                    firestore.collection("artists")
                        .limit(60)
                        .get(Source.SERVER)
                        .await()
                        .mapNotNull { it.toArtistSafe() }
                }.getOrDefault(emptyList())
            }

            val genreDocs = genresDeferred.await()
            val allSongs = (songsDeferred.await() + cachedHome?.songs.orEmpty()).distinctBy { it.id }
            val artistsById = (artistsDeferred.await() + cachedHome?.artists.orEmpty())
                .distinctBy { it.id }
                .associateBy { it.id }
                .toMutableMap()

            val rawGenres = if (genreDocs.isNotEmpty()) {
                genreDocs.mapNotNull { doc ->
                    val name = (doc.data?.get("name") as? String)?.trim().orEmpty()
                    if (name.isBlank()) null else Triple(
                        doc.id,
                        name,
                        (doc.data?.get("coverUrl") as? String)?.trim()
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
                    // Fallback truy vấn trực tiếp theo genreId/genre nếu top 80 bài hát chưa phủ đủ thể loại này
                    val remoteGenreSongs = runCatching {
                        loadTopGenreSongs(genreId = genreId, genreName = genreName).getOrDefault(emptyList())
                    }.getOrDefault(emptyList())
                    val missingArtistIds = remoteGenreSongs
                        .flatMap { it.resolvedArtistIds() }
                        .filter { it.isNotBlank() && it !in artistsById }
                        .distinct()
                        .take(10)
                    if (missingArtistIds.isNotEmpty()) {
                        runCatching {
                            firestore.collection("artists")
                                .whereIn(com.google.firebase.firestore.FieldPath.documentId(), missingArtistIds)
                                .get(Source.SERVER)
                                .await()
                                .documents
                                .mapNotNull { it.toArtistSafe() }
                                .forEach { artist -> artistsById[artist.id] = artist }
                        }
                    }
                    val finalUrl = resolveRepresentativeGenreImage(
                        genreId = genreId,
                        genreName = genreName,
                        docCoverUrl = docCoverUrl,
                        songs = remoteGenreSongs,
                        artistsById = artistsById
                    )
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

        // Ưu tiên ảnh đại diện nghệ sĩ tiêu biểu của thể loại đó (hợp khung tròn),
        // sau đó tới ảnh bìa bài hát tiêu biểu có lượt nghe cao nhất, rồi mới tới coverUrl trên doc genres.
        val representativeArtistImage = matchingSongs
            .asSequence()
            .flatMap { it.resolvedArtistIds().asSequence() }
            .mapNotNull { artistId -> artistsById[artistId] }
            .sortedWith(
                compareByDescending<ntu.ntth.grandsoniq.core.model.Artist> { it.isVerified }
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

    suspend fun readCachedGenreSongs(genreId: String): List<Song> =
        cacheStore.readSongs(CatalogCacheStore.genreSongsKey(genreId))
            .sortedWith(compareByDescending<Song> { it.playCount }.thenByDescending { it.createdAt })
            .take(50)

    suspend fun refreshGenreSongs(genreId: String): Result<List<Song>> = fetchAndCache(
        save = { cacheStore.saveSongs(CatalogCacheStore.genreSongsKey(genreId), it) }
    ) {
        firestore.collection("songs")
            .whereEqualTo("genre_id", genreId)
            .limit(50)
            .get(Source.SERVER)
            .await()
            .mapNotNull { it.toSongSafe() }
            .filter { it.isPubliclyApproved }
            .sortedWith(compareByDescending<Song> { it.playCount }.thenByDescending { it.createdAt })
            .take(50)
    }

    suspend fun loadTopGenreSongs(genreId: String, genreName: String): Result<List<Song>> = runCatching {
        val cleanId = genreId.trim().lowercase()
        val cleanName = genreName.trim()
        val cacheKey = cleanId.ifBlank { cleanName.lowercase() }

        val byId = if (cleanId.isNotBlank()) {
            firestore.collection("songs")
                .whereEqualTo("genre_id", cleanId)
                .limit(50)
                .get(Source.SERVER)
                .await()
                .mapNotNull { it.toSongSafe() }
                .filter { it.isPubliclyApproved }
        } else {
            emptyList()
        }

        val rawSongs = if (byId.isNotEmpty() || cleanName.isBlank()) {
            byId
        } else {
            firestore.collection("songs")
                .whereEqualTo("genre", cleanName)
                .limit(50)
                .get(Source.SERVER)
                .await()
                .mapNotNull { it.toSongSafe() }
                .filter { it.isPubliclyApproved }
        }

        val sorted = rawSongs
            .distinctBy { it.id }
            .sortedWith(compareByDescending<Song> { it.playCount }.thenByDescending { it.createdAt })
            .take(50)

        if (cacheKey.isNotBlank() && sorted.isNotEmpty()) {
            runCatching { cacheStore.saveSongs(CatalogCacheStore.genreSongsKey(cacheKey), sorted) }
        }
        sorted
    }.recoverCatching { err ->
        val cleanId = genreId.trim().lowercase()
        val cacheKey = cleanId.ifBlank { genreName.trim().lowercase() }
        val cached = if (cacheKey.isNotBlank()) readCachedGenreSongs(cacheKey) else emptyList()
        if (cached.isNotEmpty()) cached else throw err
    }

    private suspend fun <T> fetchAndCache(
        save: suspend (T) -> Unit,
        fetch: suspend () -> T
    ): Result<T> = runCatching {
        val data = fetch()
        runCatching { save(data) }
        data
    }
}
