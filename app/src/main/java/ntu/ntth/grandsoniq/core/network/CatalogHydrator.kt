package ntu.ntth.grandsoniq.core.network

import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldPath
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.async
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.tasks.await
import ntu.ntth.grandsoniq.R
import ntu.ntth.grandsoniq.core.locale.AppLocaleManager
import ntu.ntth.grandsoniq.core.model.Album
import ntu.ntth.grandsoniq.core.model.Artist
import ntu.ntth.grandsoniq.core.model.AudioUrls
import ntu.ntth.grandsoniq.core.model.ModerationStatus
import ntu.ntth.grandsoniq.core.model.Playlist
import ntu.ntth.grandsoniq.core.model.Publisher
import ntu.ntth.grandsoniq.core.model.Song
import ntu.ntth.grandsoniq.core.model.SongArtistCredit
import ntu.ntth.grandsoniq.core.model.SongArtistRole
import ntu.ntth.grandsoniq.core.network.FirestoreSchema.ArtistRoles
import ntu.ntth.grandsoniq.core.network.FirestoreSchema.AudioTiers
import ntu.ntth.grandsoniq.core.network.FirestoreSchema.Collections
import ntu.ntth.grandsoniq.core.network.FirestoreSchema.GenreFields
import ntu.ntth.grandsoniq.core.network.FirestoreSchema.PlaylistSongFields
import ntu.ntth.grandsoniq.core.network.FirestoreSchema.SongArtistFields
import ntu.ntth.grandsoniq.core.network.FirestoreSchema.SongAudioTierFields
import ntu.ntth.grandsoniq.core.network.FirestoreSchema.SongFields
import ntu.ntth.grandsoniq.core.network.FirestoreSchema.WHERE_IN_LIMIT
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Thành phần ghép dữ liệu Kho nhạc chuẩn 3NF (`songs`, `song_artists`, `song_audio_tiers`,
 * `artists`, `genres`, `publishers`, `playlists`, `playlist_songs`) cho toàn ứng dụng.
 *
 * Hỗ trợ đọc chéo cả 2 định dạng `song_audio_tiers`:
 * 1. Chuẩn 3NF (`song_id__tier` với `quality_tier` + `audio_url`) đang dùng trên Cloud DB & `LibraryRepository`.
 * 2. Định dạng gộp (`songId` với `normal_url`, `high_url`, `lossless_url`) từ `AdminGovernanceService` / `functions`.
 */
@Singleton
class CatalogHydrator @Inject constructor(
    private val firestore: FirebaseFirestore,
    private val appLocaleManager: AppLocaleManager
) {
    private val artistCache = ConcurrentHashMap<String, Artist>()
    private val genreNameCache = ConcurrentHashMap<String, String>()
    private val publisherCache = ConcurrentHashMap<String, Publisher>()
    private val hydratedSongCache = ConcurrentHashMap<String, Song>()
    private val metadataCacheUpdatedMs = AtomicLong(0L)

    fun cachedApprovedSong(id: String): Song? {
        expireStaleCachesIfNeeded()
        return hydratedSongCache[id.trim()]
    }

    suspend fun hydrateSongs(
        rawSongs: List<Song>,
        includeUnapproved: Boolean = false
    ): List<Song> = coroutineScope {
        expireStaleCachesIfNeeded()
        val visible = rawSongs
            .filter { it.id.isNotBlank() }
            .distinctBy { it.id }
            .let { list ->
                if (includeUnapproved) list else list.filter { it.isPubliclyApproved }
            }
        if (visible.isEmpty()) return@coroutineScope emptyList()

        val remoteIds = visible
            .map { it.id }
            .filter { !it.startsWith("local_") }
            .distinct()

        val songArtistsDeferred = async { fetchSongArtistCreditRows(remoteIds) }
        val audioTiersDeferred = async { fetchAudioTierUrls(remoteIds) }

        val genreIds = visible
            .mapNotNull { it.genreID.trim().takeIf { id -> id.isNotBlank() && it.genre.isBlank() } }
            .distinct()
        val publisherIds = visible
            .mapNotNull { it.publisherId.trim().takeIf { id -> id.isNotBlank() } }
            .distinct()

        val genresDeferred = async { fetchGenresByIds(genreIds) }
        val publishersDeferred = async { fetchPublishersByIds(publisherIds) }

        val songArtistCredits = songArtistsDeferred.await()
        val audioTierUrlsBySong = audioTiersDeferred.await()

        val artistIds = (songArtistCredits.values.flatten().map { it.artistId } + visible.flatMap { it.resolvedArtistIds() })
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .distinct()
        val artistsById = fetchArtistsByIds(artistIds)
        val genresById = genresDeferred.await()
        val publishersById = publishersDeferred.await()

        val fallbackArtistLabel = runCatching {
            appLocaleManager.getString(R.string.common_artist)
        }.getOrDefault("Nghệ sĩ")

        applySongHydrationMaps(
            songs = visible,
            artistCreditsBySong = songArtistCredits,
            audioUrlsBySong = audioTierUrlsBySong,
            artistsById = artistsById,
            genresById = genresById,
            publishersById = publishersById,
            fallbackArtistLabel = fallbackArtistLabel
        ).also { hydrated ->
            hydrated.forEach { song ->
                if (song.id.isNotBlank() && !song.id.startsWith("local_") && song.isPubliclyApproved) {
                    hydratedSongCache[song.id] = song
                }
            }
        }
    }

    suspend fun fetchApprovedSongsByIds(ids: List<String>): List<Song> = coroutineScope {
        expireStaleCachesIfNeeded()
        val cleanIds = ids.map { it.trim() }.filter { it.isNotBlank() && !it.startsWith("local_") }.distinct()
        if (cleanIds.isEmpty()) return@coroutineScope emptyList()

        val cachedById = cleanIds.mapNotNull { id -> hydratedSongCache[id]?.let { id to it } }.toMap()
        val missingIds = cleanIds.filterNot { it in cachedById }
        val fetchedById = if (missingIds.isNotEmpty()) {
            val rawById = missingIds.map { id ->
                async {
                    runCatching {
                        firestore.collection(Collections.SONGS)
                            .document(id)
                            .get()
                            .await()
                            .takeIf { it.exists() }
                            ?.toSongSafe()
                    }.getOrNull()
                }
            }.awaitAll().filterNotNull().associateBy { it.id }

            val orderedRaw = missingIds.mapNotNull { rawById[it] }
            hydrateSongs(orderedRaw, includeUnapproved = false).associateBy { it.id }
        } else {
            emptyMap()
        }

        val combined = cachedById + fetchedById
        cleanIds.mapNotNull { combined[it] }
    }

    suspend fun hydrateAlbums(
        rawAlbums: List<Album>,
        includeUnapproved: Boolean = false
    ): List<Album> = coroutineScope {
        val visible = rawAlbums
            .filter { it.id.isNotBlank() }
            .distinctBy { it.id }
            .let { list ->
                if (includeUnapproved) list else list.filter { it.isPubliclyApproved }
            }
        if (visible.isEmpty()) return@coroutineScope emptyList()

        val artistIds = visible
            .mapNotNull { it.artistId.trim().takeIf(String::isNotBlank) }
            .distinct()
        val publisherIds = visible
            .mapNotNull { it.publisherId.trim().takeIf(String::isNotBlank) }
            .distinct()
        val albumIds = visible.map { it.id }.distinct()

        val artistsDeferred = async { fetchArtistsByIds(artistIds) }
        val publishersDeferred = async { fetchPublishersByIds(publisherIds) }
        val songsByAlbumDeferred = async { fetchSongIdsByAlbumIds(albumIds) }

        val artistsById = artistsDeferred.await()
        val publishersById = publishersDeferred.await()
        val songIdsByAlbum = songsByAlbumDeferred.await()

        val fallbackArtistLabel = runCatching {
            appLocaleManager.getString(R.string.common_artist)
        }.getOrDefault("Nghệ sĩ")
        val appName = runCatching {
            appLocaleManager.getString(R.string.app_name)
        }.getOrDefault("GrandSoniq")

        visible.map { album ->
            val resolvedArtistName = album.artistName.ifBlank {
                artistsById[album.artistId]?.name.orEmpty()
            }.ifBlank { fallbackArtistLabel }
            val resolvedSongIds = songIdsByAlbum[album.id]?.takeIf { it.isNotEmpty() } ?: album.songIds
            val resolvedPublisher = resolveAlbumPublisher(
                publisherId = album.publisherId,
                existing = album.publisher,
                fetched = publishersById[album.publisherId.trim()],
                appName = appName
            )
            album.copy(
                artistName = resolvedArtistName,
                songIds = resolvedSongIds,
                publisher = resolvedPublisher
            )
        }
    }

    suspend fun hydratePlaylistsForHome(rawDocs: List<DocumentSnapshot>): List<Playlist> = coroutineScope {
        val appName = runCatching {
            appLocaleManager.getString(R.string.app_name)
        }.getOrDefault("GrandSoniq")
        val parsed = rawDocs.mapNotNull { doc ->
            val playlist = doc.toPlaylistSafe() ?: return@mapNotNull null
            val hasExplicitCategory = (doc.data?.get("category") as? String)?.trim()?.isNotBlank() == true
            val resolved = resolvePlaylistForHome(playlist, hasExplicitCategory, appName)
            resolved.takeIf { it.isCuratedForHome }
        }
        if (parsed.isEmpty()) return@coroutineScope emptyList()

        val playlistIds = parsed.map { it.id }.distinct()
        val songIdsByPlaylist = playlistIds.chunked(WHERE_IN_LIMIT).map { chunk ->
            async { runCatching { fetchPlaylistSongIds(chunk) }.getOrDefault(emptyMap()) }
        }.awaitAll().fold(emptyMap<String, List<String>>()) { merged, chunk -> merged + chunk }

        val resolved = parsed.map { playlist ->
            val linkIds = songIdsByPlaylist[playlist.id].orEmpty()
            val resolvedOwnerName = resolvePlaylistDisplayOwnerName(playlist = playlist, appName = appName)
            playlist.copy(
                ownerName = resolvedOwnerName,
                songIds = if (linkIds.isNotEmpty()) linkIds else playlist.songIds
            )
        }
        val firstSongIdsForBlankCover = resolved
            .filter { it.coverUrl.isBlank() }
            .mapNotNull { it.songIds.firstOrNull { sid -> sid.isNotBlank() } }
            .distinct()
        val firstSongsById = if (firstSongIdsForBlankCover.isNotEmpty()) {
            runCatching { fetchApprovedSongsByIds(firstSongIdsForBlankCover) }
                .getOrDefault(emptyList())
                .associateBy { it.id }
        } else {
            emptyMap()
        }
        resolved.map { playlist ->
            if (playlist.coverUrl.isNotBlank()) {
                playlist
            } else {
                val fallbackCover = playlist.songIds
                    .firstNotNullOfOrNull { sid -> firstSongsById[sid]?.coverUrl?.takeIf(String::isNotBlank) }
                    .orEmpty()
                if (fallbackCover.isNotBlank()) playlist.copy(coverUrl = fallbackCover) else playlist
            }
        }
    }

    internal suspend fun fetchPlaylistSongIds(playlistIds: List<String>): Map<String, List<String>> {
        if (playlistIds.isEmpty()) return emptyMap()
        return firestore.collection(Collections.PLAYLIST_SONGS)
            .whereIn(PlaylistSongFields.PLAYLIST_ID, playlistIds)
            .get()
            .await()
            .documents
            .groupBy { it.getString(PlaylistSongFields.PLAYLIST_ID).orEmpty() }
            .mapValues { (_, docs) ->
                docs.sortedWith(
                    compareBy<DocumentSnapshot> { (it.get(PlaylistSongFields.POSITION) as? Number)?.toInt() ?: Int.MAX_VALUE }
                        .thenBy { it.get(PlaylistSongFields.ADDED_AT).toEpochMillis() }
                ).mapNotNull { it.getString(PlaylistSongFields.SONG_ID)?.takeIf(String::isNotBlank) }.distinct()
            }
    }

    suspend fun fetchArtistsByIds(ids: List<String>): Map<String, Artist> = coroutineScope {
        expireStaleCachesIfNeeded()
        val cleanIds = ids.map { it.trim() }.filter { it.isNotBlank() }.distinct()
        if (cleanIds.isEmpty()) return@coroutineScope emptyMap()

        val missing = cleanIds.filterNot { artistCache.containsKey(it) }
        if (missing.isNotEmpty()) {
            missing.chunked(WHERE_IN_LIMIT).map { chunk ->
                async {
                    runCatching {
                        firestore.collection(Collections.ARTISTS)
                            .whereIn(FieldPath.documentId(), chunk)
                            .get()
                            .await()
                            .documents
                            .mapNotNull { it.toArtistSafe() }
                    }.getOrDefault(emptyList())
                }
            }.awaitAll().flatten().forEach { artist ->
                if (artist.id.isNotBlank()) artistCache[artist.id] = artist
            }
        }
        cleanIds.mapNotNull { id -> artistCache[id]?.let { id to it } }.toMap()
    }

    suspend fun fetchGenresByIds(ids: List<String>): Map<String, String> = coroutineScope {
        expireStaleCachesIfNeeded()
        val cleanIds = ids.map { it.trim() }.filter { it.isNotBlank() }.distinct()
        if (cleanIds.isEmpty()) return@coroutineScope emptyMap()

        val missing = cleanIds.filterNot { genreNameCache.containsKey(it) }
        if (missing.isNotEmpty()) {
            missing.chunked(WHERE_IN_LIMIT).map { chunk ->
                async {
                    runCatching {
                        firestore.collection(Collections.GENRES)
                            .whereIn(FieldPath.documentId(), chunk)
                            .get()
                            .await()
                            .documents
                    }.getOrDefault(emptyList())
                }
            }.awaitAll().flatten().forEach { doc ->
                val name = doc.getString(GenreFields.NAME)?.trim().orEmpty()
                if (doc.id.isNotBlank() && name.isNotBlank()) genreNameCache[doc.id] = name
            }
        }
        cleanIds.mapNotNull { id -> genreNameCache[id]?.let { id to it } }.toMap()
    }

    suspend fun fetchPublishersByIds(ids: List<String>): Map<String, Publisher> = coroutineScope {
        expireStaleCachesIfNeeded()
        val cleanIds = ids.map { it.trim() }.filter { it.isNotBlank() }.distinct()
        if (cleanIds.isEmpty()) return@coroutineScope emptyMap()

        val missing = cleanIds.filterNot { id ->
            val cached = publisherCache[id]
            cached != null && !ntu.ntth.grandsoniq.core.model.isPlaceholderAvatarUrl(cached.logoUrl)
        }
        if (missing.isNotEmpty()) {
            val fetched = missing.chunked(WHERE_IN_LIMIT).map { chunk ->
                async {
                    runCatching {
                        firestore.collection(Collections.PUBLISHERS)
                            .whereIn(FieldPath.documentId(), chunk)
                            .get()
                            .await()
                            .documents
                            .mapNotNull { it.toPublisherSafe() }
                    }.getOrDefault(emptyList())
                }
            }.awaitAll().flatten()

            val repUidsNeedingAvatar = fetched
                .filter { ntu.ntth.grandsoniq.core.model.isPlaceholderAvatarUrl(it.logoUrl) && it.representativeUid.isNotBlank() }
                .map { it.representativeUid.trim() }
                .distinct()
            val repAvatarByUid = if (repUidsNeedingAvatar.isNotEmpty()) {
                repUidsNeedingAvatar.chunked(WHERE_IN_LIMIT).map { chunk ->
                    async {
                        runCatching {
                            firestore.collection("users")
                                .whereIn(FieldPath.documentId(), chunk)
                                .get()
                                .await()
                                .documents
                                .mapNotNull { doc ->
                                    val av = (doc.getString("avatar_url") ?: doc.getString("avatarUrl"))?.trim()
                                    if (!ntu.ntth.grandsoniq.core.model.isPlaceholderAvatarUrl(av)) {
                                        doc.id to av.orEmpty()
                                    } else {
                                        null
                                    }
                                }
                        }.getOrDefault(emptyList())
                    }
                }.awaitAll().flatten().toMap()
            } else {
                emptyMap()
            }

            fetched.forEach { pub ->
                if (pub.id.isNotBlank()) {
                    val syncedLogo = ntu.ntth.grandsoniq.core.model.pickRealAvatarUrl(
                        pub.logoUrl,
                        repAvatarByUid[pub.representativeUid.trim()]
                    )
                    publisherCache[pub.id] = pub.copy(logoUrl = syncedLogo)
                }
            }
        }
        cleanIds.mapNotNull { id -> publisherCache[id]?.let { id to it } }.toMap()
    }

    suspend fun fetchPublisherById(publisherId: String): Publisher? =
        if (publisherId.isBlank()) null else fetchPublishersByIds(listOf(publisherId))[publisherId.trim()]

    suspend fun fetchSongArtistIds(songId: String): List<String> =
        fetchSongArtistCredits(songId).map { it.artistId }

    suspend fun fetchSongArtistCredits(songId: String): List<SongArtistCredit> {
        val cleanId = songId.trim()
        if (cleanId.isBlank() || cleanId.startsWith("local_")) return emptyList()
        return fetchSongArtistCreditRows(listOf(cleanId))[cleanId].orEmpty()
    }

    suspend fun invalidate(
        songId: String? = null,
        artistId: String? = null,
        publisherId: String? = null
    ) {
        val cleanSongId = songId?.trim().orEmpty()
        if (cleanSongId.isNotBlank()) {
            hydratedSongCache.remove(cleanSongId)
            songLinks.invalidate(cleanSongId)
            audioLinks.invalidate(cleanSongId)
        }
        val cleanArtistId = artistId?.trim().orEmpty()
        if (cleanArtistId.isNotBlank()) {
            artistCache.remove(cleanArtistId)
        }
        val cleanPubId = publisherId?.trim().orEmpty()
        if (cleanPubId.isNotBlank()) {
            publisherCache.remove(cleanPubId)
            hydratedSongCache.entries.removeAll { (_, song) ->
                song.publisherId.trim() == cleanPubId || song.publisher?.id?.trim() == cleanPubId
            }
        }
    }

    private val songLinks = SongRelationCache<List<SongArtistCredit>>(CACHE_TTL_MS, WHERE_IN_LIMIT)
    private val audioLinks = SongRelationCache<AudioUrls>(CACHE_TTL_MS, WHERE_IN_LIMIT)

    private suspend fun fetchSongArtistCreditRows(songIds: List<String>): Map<String, List<SongArtistCredit>> =
        songLinks.resolve(songIds) { missing ->
            val docs = firestore.collection(Collections.SONG_ARTISTS)
                .whereIn(SongArtistFields.SONG_ID, missing).get().await().documents
            traceFirestoreRead("catalog.songArtists documents=${docs.size}")
            extractArtistCreditsBySong(docs.map { it.data.orEmpty() })
        }

    private suspend fun fetchAudioTierUrls(songIds: List<String>): Map<String, AudioUrls> =
        audioLinks.resolve(songIds) { missing ->
            val docs = firestore.collection(Collections.SONG_AUDIO_TIERS)
                .whereIn(SongAudioTierFields.SONG_ID, missing).get().await().documents
            traceFirestoreRead("catalog.audioTiers documents=${docs.size}")
            extractAudioUrlsBySong(docs.map { it.id to it.data.orEmpty() })
        }

    private suspend fun fetchSongIdsByAlbumIds(albumIds: List<String>): Map<String, List<String>> = coroutineScope {
        if (albumIds.isEmpty()) return@coroutineScope emptyMap()
        albumIds.chunked(WHERE_IN_LIMIT).map { chunk ->
            async {
                runCatching {
                    firestore.collection(Collections.SONGS)
                        .whereIn(SongFields.ALBUM_ID, chunk)
                        .get()
                        .await()
                        .documents
                }.getOrDefault(emptyList())
            }
        }.awaitAll().flatten()
            .filter { doc ->
                val status = (doc.get(SongFields.MODERATION_STATUS) as? String)?.trim()
                ModerationStatus.fromKey(status) == ModerationStatus.APPROVED
            }
            .groupBy { it.getString(SongFields.ALBUM_ID).orEmpty() }
            .mapValues { (_, docs) ->
                docs.sortedBy { (it.get(SongFields.TRACK_NUMBER) as? Number)?.toInt() ?: Int.MAX_VALUE }
                    .map { it.id }
            }
    }

    private fun expireStaleCachesIfNeeded() {
        val now = System.currentTimeMillis()
        val last = metadataCacheUpdatedMs.get()
        if (last == 0L || now - last > CACHE_TTL_MS) {
            if (metadataCacheUpdatedMs.compareAndSet(last, now)) {
                artistCache.clear()
                genreNameCache.clear()
                publisherCache.clear()
                hydratedSongCache.clear()
            }
        }
    }

    companion object {
        private const val CACHE_TTL_MS = 5 * 60 * 1000L

        internal fun extractArtistIdsBySong(rawRows: List<Map<String, Any?>>): Map<String, List<String>> =
            extractArtistCreditsBySong(rawRows).mapValues { (_, credits) ->
                credits.map { it.artistId }.distinct()
            }

        internal fun extractArtistCreditsBySong(rawRows: List<Map<String, Any?>>): Map<String, List<SongArtistCredit>> =
            rawRows
                .filter { !(it[SongArtistFields.SONG_ID] as? String).isNullOrBlank() }
                .groupBy { (it[SongArtistFields.SONG_ID] as String).trim() }
                .mapValues { (_, rows) ->
                    rows.mapNotNull { row ->
                        val aid = (row[SongArtistFields.ARTIST_ID] as? String)?.trim()?.takeIf { it.isNotBlank() }
                            ?: return@mapNotNull null
                        val rawRole = (row[SongArtistFields.ROLE] as? String)
                            ?: (row[SongArtistFields.ARTIST_ROLE] as? String)
                        val position = (row[SongArtistFields.POSITION] as? Number)?.toInt() ?: Int.MAX_VALUE
                        SongArtistCredit(
                            artistId = aid,
                            role = SongArtistRole.fromKey(rawRole),
                            position = position
                        )
                    }.sortedWith(
                        compareBy<SongArtistCredit> { it.role.sortOrder }
                            .thenBy { it.position }
                    ).distinctBy { it.artistId }
                }

        internal fun extractAudioUrlsBySong(
            rawEntries: List<Pair<String, Map<String, Any?>>>
        ): Map<String, AudioUrls> {
            val grouped = linkedMapOf<String, MutableMap<String, String>>()
            for ((docId, data) in rawEntries) {
                val songId = (data[SongAudioTierFields.SONG_ID] as? String)?.trim()
                    ?.takeIf { it.isNotBlank() }
                    ?: docId.substringBefore("__").takeIf { it.isNotBlank() }
                    ?: continue
                val urls = grouped.getOrPut(songId) { mutableMapOf() }

                val tier = (data[SongAudioTierFields.QUALITY_TIER] as? String)?.trim()?.lowercase()
                val singleUrl = (data[SongAudioTierFields.AUDIO_URL] as? String)?.trim().orEmpty()
                if (!tier.isNullOrBlank() && singleUrl.isNotBlank()) {
                    urls[tier] = singleUrl
                }

                // Hỗ trợ đọc thêm định dạng gộp (`normal_url`, `high_url`, `lossless_url`) nếu doc được ghi từ Governance/Functions.
                (data["normal_url"] as? String)?.trim()?.takeIf { it.isNotBlank() }?.let {
                    urls.putIfAbsent(AudioTiers.NORMAL, it)
                }
                (data["high_url"] as? String)?.trim()?.takeIf { it.isNotBlank() }?.let {
                    urls.putIfAbsent(AudioTiers.HIGH, it)
                }
                (data["lossless_url"] as? String)?.trim()?.takeIf { it.isNotBlank() }?.let {
                    urls.putIfAbsent(AudioTiers.LOSSLESS, it)
                }
            }
            return grouped.mapValues { (_, urls) ->
                AudioUrls(
                    normal = urls[AudioTiers.NORMAL].orEmpty(),
                    high = urls[AudioTiers.HIGH].orEmpty(),
                    lossless = urls[AudioTiers.LOSSLESS].orEmpty()
                )
            }
        }

        internal fun applySongHydrationMaps(
            songs: List<Song>,
            artistIdsBySong: Map<String, List<String>> = emptyMap(),
            artistCreditsBySong: Map<String, List<SongArtistCredit>> = emptyMap(),
            audioUrlsBySong: Map<String, AudioUrls>,
            artistsById: Map<String, Artist>,
            genresById: Map<String, String>,
            publishersById: Map<String, Publisher>,
            fallbackArtistLabel: String = "Nghệ sĩ"
        ): List<Song> = songs.map { song ->
            val credits = artistCreditsBySong[song.id]?.takeIf { it.isNotEmpty() }
                ?: artistIdsBySong[song.id]?.takeIf { it.isNotEmpty() }?.mapIndexed { idx, id ->
                    SongArtistCredit(
                        artistId = id,
                        role = if (idx == 0) SongArtistRole.MAIN else SongArtistRole.FEATURED,
                        position = idx + 1
                    )
                }
                ?: song.resolvedArtistCredits()
            val resolvedIds = credits.map { it.artistId }.ifEmpty { song.resolvedArtistIds() }
            val resolvedNames = resolvedIds
                .mapNotNull { id -> artistsById[id]?.name?.trim()?.takeIf { it.isNotBlank() } }
                .ifEmpty { song.resolvedArtistNames() }
            val performingCredits = credits.filter {
                it.role == SongArtistRole.MAIN || it.role == SongArtistRole.FEATURED
            }.ifEmpty { credits }
            val performingNames = performingCredits
                .mapNotNull { credit -> artistsById[credit.artistId]?.name?.trim()?.takeIf { it.isNotBlank() } }
                .ifEmpty { resolvedNames }
            val resolvedPrimaryId = credits.firstOrNull { it.role.isMainRole }?.artistId
                ?: resolvedIds.firstOrNull().orEmpty().ifBlank { song.artistId }
            val resolvedArtistName = performingNames
                .joinToString(", ")
                .ifBlank { song.artistName }
                .ifBlank { fallbackArtistLabel }

            val tierUrls = audioUrlsBySong[song.id]
            val mergedUrls = AudioUrls(
                normal = tierUrls?.normal?.ifBlank { song.audioUrls.normal } ?: song.audioUrls.normal,
                high = tierUrls?.high?.ifBlank { song.audioUrls.high } ?: song.audioUrls.high,
                lossless = tierUrls?.lossless?.ifBlank { song.audioUrls.lossless } ?: song.audioUrls.lossless
            )
            val fallbackAudioUrl = mergedUrls.high
                .ifBlank { mergedUrls.normal }
                .ifBlank { mergedUrls.lossless }
                .ifBlank { song.audioUrl }

            val resolvedGenre = song.genre.ifBlank {
                genresById[song.genreID.trim()].orEmpty()
            }.ifBlank { song.genreID }

            val resolvedPublisher = if (song.publisherId.isBlank()) {
                null
            } else {
                publishersById[song.publisherId.trim()] ?: song.publisher
            }
            val resolvedArtistCover = resolvedIds.firstNotNullOfOrNull { id ->
                artistsById[id]?.let { artist ->
                    ntu.ntth.grandsoniq.core.model.pickRealAvatarUrl(artist.avatarUrl, artist.coverUrl)
                }?.takeIf { it.isNotBlank() }
            } ?: artistsById[resolvedPrimaryId]?.let { artist ->
                ntu.ntth.grandsoniq.core.model.pickRealAvatarUrl(artist.avatarUrl, artist.coverUrl)
            }?.takeIf { it.isNotBlank() }
            val resolvedCoverUrl = song.coverUrl.ifBlank { resolvedArtistCover.orEmpty() }

            song.copy(
                artistId = resolvedPrimaryId,
                artistIds = resolvedIds,
                artistName = resolvedArtistName,
                artistNames = resolvedNames,
                artistCredits = credits,
                coverUrl = resolvedCoverUrl,
                genre = resolvedGenre,
                audioUrls = mergedUrls,
                audioUrl = fallbackAudioUrl,
                publisher = resolvedPublisher
            )
        }

        /**
         * Chuẩn hóa hiển thị tên đơn vị phát hành cho album; album do nghệ sĩ tự đăng (`publisherId` rỗng
         * và không có bản ghi `publisher`) sẽ trả về `null` để không gắn nhầm `GrandSoniq`.
         */
        internal fun resolveAlbumPublisher(
            publisherId: String,
            existing: Publisher?,
            fetched: Publisher?,
            appName: String = "GrandSoniq"
        ): Publisher? {
            val cleanAppName = appName.trim().ifBlank { "GrandSoniq" }
            val cleanPubId = publisherId.trim()
            val candidate = fetched?.takeIf { it.name.isNotBlank() }
                ?: existing?.takeIf { it.name.isNotBlank() }
            if (candidate != null) {
                return if (isLegacyOrDemoPublisherName(candidate.name)) {
                    candidate.copy(name = cleanAppName)
                } else {
                    candidate
                }
            }
            if (cleanPubId.isBlank()) return null
            return Publisher(
                id = cleanPubId,
                name = cleanAppName,
                isVerified = false
            )
        }

        internal fun isLegacyOrDemoPublisherName(rawName: String): Boolean {
            val trimmed = rawName.trim()
            return trimmed.isBlank() ||
                trimmed.equals("VSong", ignoreCase = true) ||
                trimmed.startsWith("Demo ", ignoreCase = true) ||
                trimmed.equals("Demo", ignoreCase = true)
        }

        /**
         * Playlist biên tập (Editor), hệ thống/curated, AI hoặc playlist cũ chưa gắn người tạo hợp lệ sẽ hiển thị tên ứng dụng.
         */
        internal fun resolvePlaylistDisplayOwnerName(
            playlist: Playlist,
            fetchedOwnerDisplayName: String = "",
            appName: String = "GrandSoniq"
        ): String {
            val cleanAppName = appName.trim().ifBlank { "GrandSoniq" }
            val isSystemOrGovernanceOwner = playlist.ownerId.isBlank() ||
                playlist.ownerId.equals("demo_admin_01", ignoreCase = true) ||
                playlist.ownerId.equals("demo_editor_free_01", ignoreCase = true) ||
                playlist.ownerId.equals("system", ignoreCase = true) ||
                playlist.ownerId.equals("user_demo_01", ignoreCase = true)
            if (!playlist.isPersonalUserPlaylist || isSystemOrGovernanceOwner) {
                return cleanAppName
            }
            val explicit = playlist.ownerName.trim().takeIf { it.isNotBlank() && !isLegacyOrDemoPublisherName(it) }
            if (explicit != null) return explicit
            val fetched = fetchedOwnerDisplayName.trim().takeIf { it.isNotBlank() && !isLegacyOrDemoPublisherName(it) }
            return fetched ?: cleanAppName
        }

        /**
         * Bảng `14. playlists` chuẩn 3NF không lưu cột `category`; suy xuất `"curated"` cho playlist hệ thống
         * khi thiếu `category` tường minh và `owner_id` thuộc admin/editor/system.
         */
        internal fun resolvePlaylistForHome(
            playlist: Playlist,
            hasExplicitCategory: Boolean,
            appName: String = "GrandSoniq"
        ): Playlist {
            val promoted = if (hasExplicitCategory) {
                playlist
            } else {
                val isSystemOwner = playlist.ownerId.equals("demo_admin_01", ignoreCase = true) ||
                    playlist.ownerId.equals("demo_editor_free_01", ignoreCase = true) ||
                    playlist.ownerId.equals("system", ignoreCase = true) ||
                    playlist.ownerId.isBlank()
                if (isSystemOwner && playlist.isPublic) {
                    playlist.copy(category = "curated")
                } else {
                    playlist
                }
            }
            val resolvedOwner = resolvePlaylistDisplayOwnerName(promoted, appName = appName)
            return if (resolvedOwner != promoted.ownerName) promoted.copy(ownerName = resolvedOwner) else promoted
        }
    }
}

/** Only public song relations are shared. Failed batches stay eligible for retry. */
internal class SongRelationCache<T : Any>(
    private val ttlMs: Long,
    private val batchSize: Int,
    private val clock: () -> Long = System::currentTimeMillis
) {
    private val mutex = Mutex()
    private val entries = mutableMapOf<String, Pair<Long, T>>()

    suspend fun invalidate(id: String) = mutex.withLock {
        entries.remove(id.trim())
    }

    suspend fun clear() = mutex.withLock {
        entries.clear()
    }

    suspend fun resolve(
        ids: List<String>,
        fetch: suspend (List<String>) -> Map<String, T>
    ): Map<String, T> = mutex.withLock {
        val now = clock()
        entries.entries.removeAll { now - it.value.first !in 0 until ttlMs }
        val missing = ids.distinct().filterNot(entries::containsKey)
        val batches = coroutineScope {
            missing.chunked(batchSize).map { chunk ->
                async {
                    try {
                        fetch(chunk)
                    } catch (cancel: kotlinx.coroutines.CancellationException) {
                        throw cancel
                    } catch (_: com.google.firebase.firestore.FirebaseFirestoreException) {
                        emptyMap()
                    }
                }
            }.awaitAll()
        }
        val loadedAt = clock()
        for (batch in batches) {
            batch.forEach { (id, value) -> entries[id] = loadedAt to value }
        }
        ids.mapNotNull { id -> entries[id]?.let { id to it.second } }.toMap()
    }
}
