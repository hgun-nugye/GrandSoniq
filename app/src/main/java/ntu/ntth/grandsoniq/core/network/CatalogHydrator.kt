package ntu.ntth.grandsoniq.core.network

import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldPath
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import ntu.ntth.grandsoniq.core.model.Album
import ntu.ntth.grandsoniq.core.model.Artist
import ntu.ntth.grandsoniq.core.model.AudioUrls
import ntu.ntth.grandsoniq.core.model.Playlist
import ntu.ntth.grandsoniq.core.model.Publisher
import ntu.ntth.grandsoniq.core.model.Song
import ntu.ntth.grandsoniq.core.network.FirestoreSchema.AlbumFields
import ntu.ntth.grandsoniq.core.network.FirestoreSchema.ArtistFields
import ntu.ntth.grandsoniq.core.network.FirestoreSchema.ArtistRoles
import ntu.ntth.grandsoniq.core.network.FirestoreSchema.AudioTiers
import ntu.ntth.grandsoniq.core.network.FirestoreSchema.Collections
import ntu.ntth.grandsoniq.core.network.FirestoreSchema.GenreFields
import ntu.ntth.grandsoniq.core.network.FirestoreSchema.LibraryRelationFields
import ntu.ntth.grandsoniq.core.network.FirestoreSchema.ModerationStatus
import ntu.ntth.grandsoniq.core.network.FirestoreSchema.PlaylistSongFields
import ntu.ntth.grandsoniq.core.network.FirestoreSchema.SongArtistFields
import ntu.ntth.grandsoniq.core.network.FirestoreSchema.SongAudioTierFields
import ntu.ntth.grandsoniq.core.network.FirestoreSchema.SongFields
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

data class HydratedAlbumCatalog(
    val album: Album,
    val artist: Artist?,
    val publisher: Publisher?,
    val songs: List<Song>
)

data class HydratedArtistCatalog(
    val artist: Artist,
    val topSongs: List<Song>,
    val albums: List<Album>,
    val relatedPlaylists: List<Playlist>
)

/**
 * Bộ ghép dữ liệu chuẩn 3NF cho Kho nhạc GrandSoniq:
 * ghép `songs` + `song_artists` + `song_audio_tiers` + `artists` + `genres` + `publishers` + `albums`
 * về các Domain Model (`Song`, `Album`, `Artist`) để các màn hình Compose dùng trực tiếp.
 */
@Singleton
class CatalogHydrator @Inject constructor(
    private val firestore: FirebaseFirestore
) {
    private val artistCache = ConcurrentHashMap<String, CacheEntry<Artist>>()
    private val genreCache = ConcurrentHashMap<String, CacheEntry<String>>()
    private val publisherCache = ConcurrentHashMap<String, CacheEntry<Publisher>>()

    @Volatile
    private var genresCatalogCachedAtMs: Long = 0L

    private data class CacheEntry<T>(
        val value: T,
        val cachedAtMs: Long = System.currentTimeMillis()
    ) {
        fun isFresh(nowMs: Long = System.currentTimeMillis()): Boolean =
            nowMs - cachedAtMs <= CACHE_TTL_MS
    }

    private data class SongArtistLink(
        val songId: String,
        val artistId: String,
        val role: String
    )

    private data class AudioTierRow(
        val songId: String,
        val qualityTier: String,
        val audioUrl: String
    )

    private data class PlaylistSongRow(
        val playlistId: String,
        val songId: String,
        val position: Int
    )

    suspend fun hydrateSongs(
        rawSongs: List<Song>,
        includeUnapproved: Boolean = false
    ): List<Song> = withContext(Dispatchers.IO) {
        val visibleSongs = rawSongs.filter { song ->
            song.id.isNotBlank() && (
                includeUnapproved ||
                    song.moderationStatus.isBlank() ||
                    song.moderationStatus.equals(ModerationStatus.APPROVED, ignoreCase = true)
                )
        }
        if (visibleSongs.isEmpty()) return@withContext emptyList()

        val songIds = visibleSongs.map { it.id }.distinct()
        coroutineScope {
            val artistLinksDeferred = async { fetchSongArtistLinks(songIds) }
            val audioTiersDeferred = async { fetchSongAudioTiers(songIds) }
            val genresDeferred = async { fetchAllGenresMap() }
            val publisherIds = visibleSongs.map { it.publisherId }.filter { it.isNotBlank() }.distinct()
            val publishersDeferred = async { fetchPublishersByIds(publisherIds) }

            val linksBySong = artistLinksDeferred.await().groupBy { it.songId }
            val tiersBySong = audioTiersDeferred.await().groupBy { it.songId }
            val genresById = genresDeferred.await()
            val publishersById = publishersDeferred.await()

            val neededArtistIds = buildSet {
                visibleSongs.forEach { song ->
                    song.artistIds.filterTo(this) { it.isNotBlank() }
                    if (song.artistId.isNotBlank()) add(song.artistId)
                }
                linksBySong.values.flatten().forEach { link ->
                    if (link.artistId.isNotBlank()) add(link.artistId)
                }
            }.toList()

            val artistsById = fetchArtistsByIds(neededArtistIds)

            visibleSongs.map { song ->
                val links = linksBySong[song.id].orEmpty()
                    .sortedWith(
                        compareBy<SongArtistLink>(
                            { if (it.role.equals(ArtistRoles.PRIMARY, ignoreCase = true)) 0 else 1 },
                            { it.artistId }
                        )
                    )
                val resolvedArtistIds = links
                    .map { it.artistId }
                    .filter { it.isNotBlank() }
                    .distinct()
                    .ifEmpty { song.resolvedArtistIds() }

                val resolvedArtistNames = if (resolvedArtistIds.isNotEmpty()) {
                    resolvedArtistIds.mapIndexed { index, artId ->
                        artistsById[artId]?.name?.takeIf { it.isNotBlank() }
                            ?: song.resolvedArtistNames().getOrNull(index)
                            ?: artId.removePrefix("art_").replace('_', ' ')
                    }
                } else {
                    song.resolvedArtistNames()
                }

                val tierRows = tiersBySong[song.id].orEmpty()
                val resolvedAudioUrls = if (tierRows.isNotEmpty()) {
                    val byTier = tierRows.associateBy { it.qualityTier.lowercase() }
                    AudioUrls(
                        normal = byTier[AudioTiers.NORMAL]?.audioUrl ?: song.audioUrls.normal,
                        high = byTier[AudioTiers.HIGH]?.audioUrl ?: song.audioUrls.high,
                        lossless = byTier[AudioTiers.LOSSLESS]?.audioUrl ?: song.audioUrls.lossless
                    )
                } else {
                    song.audioUrls
                }
                val resolvedAudioUrl = song.audioUrl.ifBlank {
                    resolvedAudioUrls.high
                        .ifBlank { resolvedAudioUrls.normal }
                        .ifBlank { resolvedAudioUrls.lossless }
                }

                val resolvedGenreName = song.genre.ifBlank {
                    genresById[song.genreID.lowercase()]
                        ?: genresById[song.genreID]
                        ?: ""
                }
                val resolvedPublisher = song.publisher ?: song.publisherId
                    .takeIf { it.isNotBlank() }
                    ?.let { publishersById[it] }

                song.copy(
                    artistId = resolvedArtistIds.firstOrNull() ?: song.artistId,
                    artistIds = resolvedArtistIds,
                    artistNames = resolvedArtistNames,
                    artistName = resolvedArtistNames.joinToString(", ").ifBlank { song.artistName },
                    genre = resolvedGenreName,
                    audioUrls = resolvedAudioUrls,
                    audioUrl = resolvedAudioUrl,
                    publisher = resolvedPublisher
                )
            }
        }
    }

    suspend fun fetchApprovedSongsByIds(ids: List<String>): List<Song> = withContext(Dispatchers.IO) {
        val cleanIds = ids.filter { it.isNotBlank() && !it.startsWith("local_") }.distinct()
        if (cleanIds.isEmpty()) return@withContext emptyList()
        val rawById = fetchDocsByIds(Collections.SONGS, cleanIds) { it.toSongSafe() }
        val hydrated = hydrateSongs(rawById.values.toList(), includeUnapproved = false)
            .associateBy { it.id }
        ids.mapNotNull { hydrated[it] }
    }

    suspend fun hydrateAlbums(
        rawAlbums: List<Album>,
        includeUnapproved: Boolean = false
    ): List<Album> = withContext(Dispatchers.IO) {
        val visibleAlbums = rawAlbums.filter { album ->
            album.id.isNotBlank() && (
                includeUnapproved ||
                    album.moderationStatus.isBlank() ||
                    album.moderationStatus.equals(ModerationStatus.APPROVED, ignoreCase = true)
                )
        }
        if (visibleAlbums.isEmpty()) return@withContext emptyList()

        val artistIds = visibleAlbums.map { it.artistId }.filter { it.isNotBlank() }.distinct()
        val publisherIds = visibleAlbums.map { it.publisherId }.filter { it.isNotBlank() }.distinct()
        coroutineScope {
            val artistsDeferred = async { fetchArtistsByIds(artistIds) }
            val publishersDeferred = async { fetchPublishersByIds(publisherIds) }
            val artistsById = artistsDeferred.await()
            val publishersById = publishersDeferred.await()

            visibleAlbums.map { album ->
                val resolvedArtistName = album.artistName.ifBlank {
                    artistsById[album.artistId]?.name.orEmpty()
                }
                val resolvedPublisher = album.publisher ?: album.publisherId
                    .takeIf { it.isNotBlank() }
                    ?.let { publishersById[it] }
                album.copy(
                    artistName = resolvedArtistName,
                    publisher = resolvedPublisher
                )
            }
        }
    }

    suspend fun fetchGenresList(): List<Pair<String, String>> = withContext(Dispatchers.IO) {
        fetchAllGenresMap()
            .entries
            .sortedBy { it.value.lowercase() }
            .map { it.key to it.value }
    }

    suspend fun fetchArtistsByIds(ids: List<String>): Map<String, Artist> = withContext(Dispatchers.IO) {
        val cleanIds = ids.filter { it.isNotBlank() }.distinct()
        if (cleanIds.isEmpty()) return@withContext emptyMap()
        val nowMs = System.currentTimeMillis()
        val result = LinkedHashMap<String, Artist>(cleanIds.size)
        val missing = mutableListOf<String>()
        for (id in cleanIds) {
            val hit = artistCache[id]
            if (hit != null && hit.isFresh(nowMs)) {
                result[id] = hit.value
            } else {
                missing += id
            }
        }
        if (missing.isNotEmpty()) {
            val fetched = fetchDocsByIds(Collections.ARTISTS, missing) { it.toArtistSafe() }
            fetched.forEach { (id, artist) ->
                artistCache[id] = CacheEntry(artist, nowMs)
                result[id] = artist
            }
        }
        result
    }

    suspend fun fetchPublishersByIds(ids: List<String>): Map<String, Publisher> = withContext(Dispatchers.IO) {
        val cleanIds = ids.filter { it.isNotBlank() }.distinct()
        if (cleanIds.isEmpty()) return@withContext emptyMap()
        val nowMs = System.currentTimeMillis()
        val result = LinkedHashMap<String, Publisher>(cleanIds.size)
        val missing = mutableListOf<String>()
        for (id in cleanIds) {
            val hit = publisherCache[id]
            if (hit != null && hit.isFresh(nowMs)) {
                result[id] = hit.value
            } else {
                missing += id
            }
        }
        if (missing.isNotEmpty()) {
            val fetched = fetchDocsByIds(Collections.PUBLISHERS, missing) { it.toPublisherSafe() }
            fetched.forEach { (id, publisher) ->
                publisherCache[id] = CacheEntry(publisher, nowMs)
                result[id] = publisher
            }
        }
        result
    }

    suspend fun loadAlbumDetailCatalog(albumId: String): HydratedAlbumCatalog = withContext(Dispatchers.IO) {
        coroutineScope {
            val albumDeferred = async {
                firestore.collection(Collections.ALBUMS).document(albumId).get().await().toAlbumSafe()
            }
            val rawSongsDeferred = async {
                firestore.collection(Collections.SONGS)
                    .whereEqualTo(SongFields.ALBUM_ID, albumId)
                    .get()
                    .await()
                    .documents
                    .mapNotNull { it.toSongSafe() }
            }

            val rawAlbum = albumDeferred.await() ?: error("Không tìm thấy album")
            val hydratedAlbum = hydrateAlbums(listOf(rawAlbum), includeUnapproved = true).firstOrNull() ?: rawAlbum
            val artist = hydratedAlbum.artistId
                .takeIf { it.isNotBlank() }
                ?.let { fetchArtistsByIds(listOf(it))[it] }
            val publisher = hydratedAlbum.publisher
                ?: hydratedAlbum.publisherId.takeIf { it.isNotBlank() }?.let { fetchPublishersByIds(listOf(it))[it] }

            val rawSongs = rawSongsDeferred.await().ifEmpty {
                if (hydratedAlbum.songIds.isNotEmpty()) {
                    fetchDocsByIds(Collections.SONGS, hydratedAlbum.songIds) { it.toSongSafe() }.values.toList()
                } else {
                    emptyList()
                }
            }
            val songs = hydrateSongs(rawSongs, includeUnapproved = false)
                .sortedWith(compareBy<Song>({ it.trackNumber ?: Int.MAX_VALUE }, { it.title.lowercase() }))

            HydratedAlbumCatalog(
                album = hydratedAlbum.copy(
                    artistName = artist?.name?.takeIf { it.isNotBlank() } ?: hydratedAlbum.artistName,
                    publisher = publisher,
                    songIds = songs.map { it.id }
                ),
                artist = artist,
                publisher = publisher,
                songs = songs
            )
        }
    }

    suspend fun loadArtistCatalog(artistId: String): HydratedArtistCatalog = withContext(Dispatchers.IO) {
        coroutineScope {
            val artistDeferred = async {
                firestore.collection(Collections.ARTISTS).document(artistId).get().await().toArtistSafe()
            }
            val followerCountDeferred = async {
                runCatching {
                    firestore.collection(Collections.USER_FOLLOWING_ARTISTS)
                        .whereEqualTo(LibraryRelationFields.ARTIST_ID, artistId)
                        .get()
                        .await()
                        .size()
                        .toLong()
                }.getOrDefault(0L)
            }
            val songArtistIdsDeferred = async {
                firestore.collection(Collections.SONG_ARTISTS)
                    .whereEqualTo(SongArtistFields.ARTIST_ID, artistId)
                    .get()
                    .await()
                    .documents
                    .mapNotNull { doc ->
                        (doc.data?.get(SongArtistFields.SONG_ID) as? String)?.takeIf { it.isNotBlank() }
                    }
                    .distinct()
            }
            val albumsDeferred = async {
                val rawAlbums = firestore.collection(Collections.ALBUMS)
                    .whereEqualTo(AlbumFields.ARTIST_ID, artistId)
                    .get()
                    .await()
                    .documents
                    .mapNotNull { it.toAlbumSafe() }
                hydrateAlbums(rawAlbums, includeUnapproved = false)
                    .sortedByDescending { it.releaseDate }
            }
            val publicPlaylistsDeferred = async {
                runCatching {
                    val pls = firestore.collection(Collections.PLAYLISTS)
                        .whereEqualTo(FirestoreSchema.PlaylistFields.IS_PUBLIC, true)
                        .limit(30)
                        .get()
                        .await()
                        .documents
                        .mapNotNull { it.toPlaylistSafe() }
                    hydratePlaylistsWithSongIds(pls)
                }.getOrDefault(emptyList())
            }

            val rawArtist = artistDeferred.await() ?: error("Không tìm thấy nghệ sĩ")
            val followerCount = followerCountDeferred.await()
            val songIds = songArtistIdsDeferred.await()
            val topSongs = fetchApprovedSongsByIds(songIds)
                .sortedByDescending { it.playCount }
            val artistSongIdSet = topSongs.map { it.id }.toSet()
            val relatedPlaylists = publicPlaylistsDeferred.await().filter { pl ->
                pl.ownerId == artistId || pl.songIds.any { it in artistSongIdSet }
            }

            val artistWithFollowers = if (followerCount > 0L || rawArtist.followerCount == 0L) {
                rawArtist.copy(followerCount = followerCount)
            } else {
                rawArtist
            }
            HydratedArtistCatalog(
                artist = artistWithFollowers,
                topSongs = topSongs,
                albums = albumsDeferred.await(),
                relatedPlaylists = relatedPlaylists
            )
        }
    }

    suspend fun hydratePlaylistsWithSongIds(rawPlaylists: List<Playlist>): List<Playlist> =
        withContext(Dispatchers.IO) {
            if (rawPlaylists.isEmpty()) return@withContext emptyList()
            val playlistIds = rawPlaylists.map { it.id }.filter { it.isNotBlank() }.distinct()
            if (playlistIds.isEmpty()) return@withContext rawPlaylists

            val rowsByPlaylist = fetchPlaylistSongs(playlistIds).groupBy { it.playlistId }
            rawPlaylists.map { pl ->
                val orderedSongIds = rowsByPlaylist[pl.id]
                    ?.sortedBy { it.position }
                    ?.map { it.songId }
                    ?.filter { it.isNotBlank() }
                    ?.distinct()
                    .orEmpty()
                if (orderedSongIds.isNotEmpty()) {
                    pl.copy(songIds = orderedSongIds)
                } else {
                    pl
                }
            }
        }

    private suspend fun fetchAllGenresMap(): Map<String, String> {
        val nowMs = System.currentTimeMillis()
        if (genreCache.isNotEmpty() && nowMs - genresCatalogCachedAtMs <= CACHE_TTL_MS) {
            return genreCache.mapValues { it.value.value }
        }
        val docs = runCatching {
            firestore.collection(Collections.GENRES).get().await().documents
        }.getOrDefault(emptyList())
        if (docs.isNotEmpty()) {
            docs.forEach { doc ->
                val name = (doc.data?.get(GenreFields.NAME) as? String)?.trim().orEmpty()
                if (name.isNotBlank()) {
                    genreCache[doc.id] = CacheEntry(name, nowMs)
                    genreCache[doc.id.lowercase()] = CacheEntry(name, nowMs)
                }
            }
            genresCatalogCachedAtMs = nowMs
        }
        return genreCache.mapValues { it.value.value }
    }

    private suspend fun fetchSongArtistLinks(songIds: List<String>): List<SongArtistLink> =
        fetchWhereIn(Collections.SONG_ARTISTS, SongArtistFields.SONG_ID, songIds) { doc ->
            val data = doc.data ?: return@fetchWhereIn null
            val sid = (data[SongArtistFields.SONG_ID] as? String)?.trim().orEmpty()
            val aid = (data[SongArtistFields.ARTIST_ID] as? String)?.trim().orEmpty()
            val role = (data[SongArtistFields.ARTIST_ROLE] as? String)?.trim().orEmpty().ifBlank { ArtistRoles.PRIMARY }
            if (sid.isBlank() || aid.isBlank()) null else SongArtistLink(sid, aid, role)
        }

    private suspend fun fetchSongAudioTiers(songIds: List<String>): List<AudioTierRow> =
        fetchWhereIn(Collections.SONG_AUDIO_TIERS, SongAudioTierFields.SONG_ID, songIds) { doc ->
            val data = doc.data ?: return@fetchWhereIn null
            val sid = (data[SongAudioTierFields.SONG_ID] as? String)?.trim().orEmpty()
            val tier = (data[SongAudioTierFields.QUALITY_TIER] as? String)?.trim().orEmpty()
            val url = (data[SongAudioTierFields.AUDIO_URL] as? String)?.trim().orEmpty()
            if (sid.isBlank() || tier.isBlank() || url.isBlank()) null else AudioTierRow(sid, tier, url)
        }

    private suspend fun fetchPlaylistSongs(playlistIds: List<String>): List<PlaylistSongRow> =
        fetchWhereIn(Collections.PLAYLIST_SONGS, PlaylistSongFields.PLAYLIST_ID, playlistIds) { doc ->
            val data = doc.data ?: return@fetchWhereIn null
            val pid = (data[PlaylistSongFields.PLAYLIST_ID] as? String)?.trim().orEmpty()
            val sid = (data[PlaylistSongFields.SONG_ID] as? String)?.trim().orEmpty()
            val pos = (data[PlaylistSongFields.POSITION] as? Number)?.toInt() ?: Int.MAX_VALUE
            if (pid.isBlank() || sid.isBlank()) null else PlaylistSongRow(pid, sid, pos)
        }

    private suspend fun <T> fetchWhereIn(
        collection: String,
        field: String,
        values: List<String>,
        mapper: (DocumentSnapshot) -> T?
    ): List<T> = coroutineScope {
        val distinct = values.filter { it.isNotBlank() }.distinct()
        if (distinct.isEmpty()) return@coroutineScope emptyList()
        distinct.chunked(FirestoreSchema.WHERE_IN_LIMIT).map { chunk ->
            async {
                runCatching {
                    firestore.collection(collection)
                        .whereIn(field, chunk)
                        .get()
                        .await()
                        .documents
                        .mapNotNull(mapper)
                }.getOrDefault(emptyList())
            }
        }.awaitAll().flatten()
    }

    private suspend fun <T> fetchDocsByIds(
        collection: String,
        ids: List<String>,
        mapper: (DocumentSnapshot) -> T?
    ): Map<String, T> = coroutineScope {
        val distinct = ids.filter { it.isNotBlank() }.distinct()
        if (distinct.isEmpty()) return@coroutineScope emptyMap()
        val docs = distinct.chunked(FirestoreSchema.WHERE_IN_LIMIT).map { chunk ->
            async {
                runCatching {
                    firestore.collection(collection)
                        .whereIn(FieldPath.documentId(), chunk)
                        .get()
                        .await()
                        .documents
                }.getOrDefault(emptyList())
            }
        }.awaitAll().flatten()

        buildMap {
            for (doc in docs) {
                mapper(doc)?.let { put(doc.id, it) }
            }
        }
    }

    companion object {
        private const val CACHE_TTL_MS = 5 * 60 * 1000L
    }
}
