package ntu.ntth.grandsoniq.feature.discover.data

import com.google.firebase.firestore.FieldPath
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.Source
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import ntu.ntth.grandsoniq.core.audio.resolveAudioUrl
import ntu.ntth.grandsoniq.core.model.Artist
import ntu.ntth.grandsoniq.core.model.Song
import ntu.ntth.grandsoniq.core.network.CatalogHydrator
import ntu.ntth.grandsoniq.core.network.FirestoreSchema.AlbumFields
import ntu.ntth.grandsoniq.core.network.FirestoreSchema.Collections
import ntu.ntth.grandsoniq.core.network.FirestoreSchema.GenreFields
import ntu.ntth.grandsoniq.core.network.FirestoreSchema.LibraryRelationFields
import ntu.ntth.grandsoniq.core.network.FirestoreSchema.ModerationStatus
import ntu.ntth.grandsoniq.core.network.FirestoreSchema.PlaylistFields
import ntu.ntth.grandsoniq.core.network.FirestoreSchema.SongFields
import ntu.ntth.grandsoniq.core.network.toAlbumSafe
import ntu.ntth.grandsoniq.core.network.toArtistSafe
import ntu.ntth.grandsoniq.core.network.toEpochMillis
import ntu.ntth.grandsoniq.core.network.toPlaylistSafe
import ntu.ntth.grandsoniq.core.network.toSongSafe
import javax.inject.Inject
import javax.inject.Singleton

internal data class UserPersonalizationSnapshot(
    val followingArtistIds: Set<String> = emptySet(),
    val favoriteSongIds: Set<String> = emptySet(),
    val recentSongIds: List<String> = emptyList(),
    val savedAlbumIds: Set<String> = emptySet()
)

/**
 * Repository tải dữ liệu Trang chủ và Khám phá chuẩn 31 bảng 3NF kèm chiến lược Stale-While-Revalidate với [CatalogCacheStore].
 */
@Singleton
internal class DiscoverRepository @Inject constructor(
    private val firestore: FirebaseFirestore,
    private val cacheStore: CatalogCacheStore,
    private val catalogHydrator: CatalogHydrator
) {
    private fun List<Song>.filterPlayableOrEmpty(): List<Song> {
        if (isEmpty()) return emptyList()
        return if (all { it.resolveAudioUrl().isBlank() }) emptyList() else this
    }

    suspend fun loadCachedHome(): HomeCatalogSnapshot? =
        cacheStore.readHomeSnapshot()?.let { snapshot ->
            val validSongs = snapshot.songs.filterPlayableOrEmpty()
            if (snapshot.songs.isNotEmpty() && validSongs.isEmpty()) {
                return@let null
            }
            snapshot.copy(
                songs = validSongs,
                playlists = snapshot.playlists.filter { it.isCuratedForHome }
            ).takeUnless { it.isEmpty }
        }

    suspend fun refreshHome(): Result<HomeCatalogSnapshot> = coroutineScope {
        val songsDeferred = async {
            runCatching {
                val raw = firestore.collection(Collections.SONGS)
                    .whereEqualTo(SongFields.MODERATION_STATUS, ModerationStatus.APPROVED)
                    .limit(60)
                    .get(Source.SERVER)
                    .await()
                    .documents
                    .mapNotNull { it.toSongSafe() }
                catalogHydrator.hydrateSongs(raw, includeUnapproved = false)
                    .sortedByDescending { it.createdAt }
            }
        }
        val albumsDeferred = async {
            runCatching {
                val raw = firestore.collection(Collections.ALBUMS)
                    .whereEqualTo(AlbumFields.MODERATION_STATUS, ModerationStatus.APPROVED)
                    .limit(24)
                    .get(Source.SERVER)
                    .await()
                    .documents
                    .mapNotNull { it.toAlbumSafe() }
                catalogHydrator.hydrateAlbums(raw, includeUnapproved = false)
            }
        }
        val artistsDeferred = async {
            runCatching {
                firestore.collection(Collections.ARTISTS)
                    .limit(48)
                    .get(Source.SERVER)
                    .await()
                    .documents
                    .mapNotNull { it.toArtistSafe() }
            }
        }
        val playlistsDeferred = async {
            runCatching {
                val raw = firestore.collection(Collections.PLAYLISTS)
                    .whereEqualTo(PlaylistFields.IS_PUBLIC, true)
                    .limit(50)
                    .get(Source.SERVER)
                    .await()
                    .documents
                    .mapNotNull { it.toPlaylistSafe() }
                catalogHydrator.hydratePlaylistsWithSongIds(raw)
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
                    ?: IllegalStateException("Không thể tải dữ liệu Trang chủ")
            )
        }

        val cachedFallback = loadCachedHome()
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

    suspend fun loadUserPersonalizationSignals(uid: String): UserPersonalizationSnapshot =
        withContext(Dispatchers.IO) {
            if (uid.isBlank()) return@withContext UserPersonalizationSnapshot()
            coroutineScope {
                val followingDeferred = async {
                    runCatching {
                        firestore.collection(Collections.USER_FOLLOWING_ARTISTS)
                            .whereEqualTo(LibraryRelationFields.USER_ID, uid)
                            .get()
                            .await()
                            .documents
                            .mapNotNull { (it.data?.get(LibraryRelationFields.ARTIST_ID) as? String)?.trim() }
                            .filter { it.isNotBlank() }
                            .toSet()
                    }.getOrDefault(emptySet())
                }
                val favDeferred = async {
                    runCatching {
                        firestore.collection(Collections.USER_FAVORITE_SONGS)
                            .whereEqualTo(LibraryRelationFields.USER_ID, uid)
                            .get()
                            .await()
                            .documents
                            .mapNotNull { (it.data?.get(LibraryRelationFields.SONG_ID) as? String)?.trim() }
                            .filter { it.isNotBlank() }
                            .toSet()
                    }.getOrDefault(emptySet())
                }
                val recentDeferred = async {
                    runCatching {
                        firestore.collection(Collections.USER_RECENT_PLAYS)
                            .whereEqualTo(LibraryRelationFields.USER_ID, uid)
                            .get()
                            .await()
                            .documents
                            .mapNotNull { doc ->
                                val sid = (doc.data?.get(LibraryRelationFields.SONG_ID) as? String)?.trim().orEmpty()
                                val playedAt = doc.data?.get(LibraryRelationFields.PLAYED_AT).toEpochMillis()
                                if (sid.isBlank()) null else sid to playedAt
                            }
                            .sortedByDescending { it.second }
                            .map { it.first }
                            .distinct()
                            .take(30)
                    }.getOrDefault(emptyList())
                }
                val savedAlbumsDeferred = async {
                    runCatching {
                        firestore.collection(Collections.USER_SAVED_ALBUMS)
                            .whereEqualTo(LibraryRelationFields.USER_ID, uid)
                            .get()
                            .await()
                            .documents
                            .mapNotNull { (it.data?.get(LibraryRelationFields.ALBUM_ID) as? String)?.trim() }
                            .filter { it.isNotBlank() }
                            .toSet()
                    }.getOrDefault(emptySet())
                }

                UserPersonalizationSnapshot(
                    followingArtistIds = followingDeferred.await(),
                    favoriteSongIds = favDeferred.await(),
                    recentSongIds = recentDeferred.await(),
                    savedAlbumIds = savedAlbumsDeferred.await()
                )
            }
        }

    suspend fun readCachedChart(): List<Song> =
        cacheStore.readSongs(CatalogCacheStore.KEY_DISCOVER_CHART).filterPlayableOrEmpty()

    suspend fun refreshChart(): Result<List<Song>> = fetchAndCache(
        save = { cacheStore.saveSongs(CatalogCacheStore.KEY_DISCOVER_CHART, it) }
    ) {
        val raw = firestore.collection(Collections.SONGS)
            .orderBy(SongFields.PLAY_COUNT, Query.Direction.DESCENDING)
            .limit(40)
            .get(Source.SERVER)
            .await()
            .documents
            .mapNotNull { it.toSongSafe() }
        catalogHydrator.hydrateSongs(raw, includeUnapproved = false)
            .take(24)
    }

    suspend fun readCachedReleases(): List<Song> =
        cacheStore.readSongs(CatalogCacheStore.KEY_DISCOVER_RELEASES).filterPlayableOrEmpty()

    suspend fun refreshReleases(): Result<List<Song>> = fetchAndCache(
        save = { cacheStore.saveSongs(CatalogCacheStore.KEY_DISCOVER_RELEASES, it) }
    ) {
        val raw = firestore.collection(Collections.SONGS)
            .orderBy(SongFields.CREATED_AT, Query.Direction.DESCENDING)
            .limit(20)
            .get(Source.SERVER)
            .await()
            .documents
            .mapNotNull { it.toSongSafe() }
        catalogHydrator.hydrateSongs(raw, includeUnapproved = false)
            .take(2)
    }

    suspend fun readCachedGenres(): List<Pair<String, String>> = cacheStore.readGenres()

    suspend fun refreshGenres(): Result<List<Pair<String, String>>> = fetchAndCache(
        save = { cacheStore.saveGenres(it) }
    ) {
        firestore.collection(Collections.GENRES)
            .get(Source.SERVER)
            .await()
            .documents
            .mapNotNull { doc ->
                val name = (doc.data?.get(GenreFields.NAME) as? String)?.trim().orEmpty()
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
                firestore.collection(Collections.GENRES).get(Source.SERVER).await().documents
            }
            val cachedHome = loadCachedHome()
            val songsDeferred = async {
                runCatching {
                    val raw = firestore.collection(Collections.SONGS)
                        .orderBy(SongFields.PLAY_COUNT, Query.Direction.DESCENDING)
                        .limit(80)
                        .get(Source.SERVER)
                        .await()
                        .documents
                        .mapNotNull { it.toSongSafe() }
                    catalogHydrator.hydrateSongs(raw, includeUnapproved = false)
                }.getOrDefault(emptyList())
            }
            val artistsDeferred = async {
                runCatching {
                    firestore.collection(Collections.ARTISTS)
                        .limit(60)
                        .get(Source.SERVER)
                        .await()
                        .documents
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
                    val name = (doc.data?.get(GenreFields.NAME) as? String)?.trim().orEmpty()
                    if (name.isBlank()) null else Triple(doc.id, name, "")
                }
            } else {
                allSongs
                    .filter { it.genre.isNotBlank() || it.genreID.isNotBlank() }
                    .distinctBy { it.genreID.ifBlank { it.genre }.trim().lowercase() }
                    .map { song ->
                        val gId = song.genreID.ifBlank { song.genre.trim().lowercase() }
                        val gName = song.genre.ifBlank { gId.uppercase() }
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
                            firestore.collection(Collections.ARTISTS)
                                .whereIn(FieldPath.documentId(), missingArtistIds)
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
        artistsById: Map<String, Artist>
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

        val representativeArtistImage = matchingSongs
            .asSequence()
            .flatMap { it.resolvedArtistIds().asSequence() }
            .mapNotNull { artistId -> artistsById[artistId] }
            .sortedWith(
                compareByDescending<Artist> { it.isVerified }
                    .thenByDescending { it.avatarUrl.isNotBlank() }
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
            .filterPlayableOrEmpty()
            .sortedWith(compareByDescending<Song> { it.playCount }.thenByDescending { it.createdAt })
            .take(50)

    suspend fun refreshGenreSongs(genreId: String): Result<List<Song>> {
        val cleanId = genreId.trim().lowercase()
        return fetchAndCache(
            save = { cacheStore.saveSongs(CatalogCacheStore.genreSongsKey(cleanId), it) }
        ) {
            val raw = firestore.collection(Collections.SONGS)
                .whereEqualTo(SongFields.GENRE_ID, cleanId)
                .limit(50)
                .get(Source.SERVER)
                .await()
                .documents
                .mapNotNull { it.toSongSafe() }
            catalogHydrator.hydrateSongs(raw, includeUnapproved = false)
                .sortedWith(compareByDescending<Song> { it.playCount }.thenByDescending { it.createdAt })
                .take(50)
        }
    }

    suspend fun loadTopGenreSongs(genreId: String, genreName: String): Result<List<Song>> = runCatching {
        val cleanId = genreId.trim().lowercase()
        val cacheKey = cleanId.ifBlank { genreName.trim().lowercase() }

        val rawSongs = if (cleanId.isNotBlank()) {
            firestore.collection(Collections.SONGS)
                .whereEqualTo(SongFields.GENRE_ID, cleanId)
                .limit(50)
                .get(Source.SERVER)
                .await()
                .documents
                .mapNotNull { it.toSongSafe() }
        } else {
            emptyList()
        }

        val hydrated = catalogHydrator.hydrateSongs(rawSongs, includeUnapproved = false)
            .distinctBy { it.id }
            .sortedWith(compareByDescending<Song> { it.playCount }.thenByDescending { it.createdAt })
            .take(50)

        if (cacheKey.isNotBlank() && hydrated.isNotEmpty()) {
            runCatching { cacheStore.saveSongs(CatalogCacheStore.genreSongsKey(cacheKey), hydrated) }
        }
        hydrated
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
