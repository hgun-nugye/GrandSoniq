package ntu.ntth.grandsoniq.feature.governance.data

import ntu.ntth.grandsoniq.core.network.traceFirestoreRead
import android.net.Uri
import com.google.firebase.FirebaseApp
import com.google.firebase.Timestamp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseAuthException
import com.google.firebase.auth.UserProfileChangeRequest
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldPath
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.SetOptions
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import java.io.IOException
import ntu.ntth.grandsoniq.R
import ntu.ntth.grandsoniq.core.auth.AccessControlManager
import ntu.ntth.grandsoniq.core.auth.AdminRole
import ntu.ntth.grandsoniq.core.auth.AppPermission
import ntu.ntth.grandsoniq.core.auth.PermissionDeniedException
import ntu.ntth.grandsoniq.core.auth.PermissionChecker
import ntu.ntth.grandsoniq.core.auth.TierQuotaConfig
import ntu.ntth.grandsoniq.core.common.GrandSoniqShareLinks
import ntu.ntth.grandsoniq.core.common.PlaylistSyncCoordinator
import ntu.ntth.grandsoniq.core.locale.AppLocaleManager
import ntu.ntth.grandsoniq.core.model.Album
import ntu.ntth.grandsoniq.core.model.Artist
import ntu.ntth.grandsoniq.core.model.ArtistAnalyticsSummary
import ntu.ntth.grandsoniq.core.model.AudioTierUploadInput
import ntu.ntth.grandsoniq.core.model.AudioUrls
import ntu.ntth.grandsoniq.core.model.AuditLogEntry
import ntu.ntth.grandsoniq.core.model.CatalogSubmission
import ntu.ntth.grandsoniq.core.model.DataExportLogEntry
import ntu.ntth.grandsoniq.core.model.FeedbackReport
import ntu.ntth.grandsoniq.core.model.GenreItem
import ntu.ntth.grandsoniq.core.model.HomeBanner
import ntu.ntth.grandsoniq.core.model.ModerationStatus
import ntu.ntth.grandsoniq.core.model.OpenLiveJamSummary
import ntu.ntth.grandsoniq.core.model.PaymentOrderRecord
import ntu.ntth.grandsoniq.core.model.Playlist
import ntu.ntth.grandsoniq.core.model.Publisher
import ntu.ntth.grandsoniq.core.model.PublisherAnalyticsSummary
import ntu.ntth.grandsoniq.core.model.PublisherStatus
import ntu.ntth.grandsoniq.core.model.ReportStatus
import ntu.ntth.grandsoniq.core.model.Song
import ntu.ntth.grandsoniq.core.model.SongArtistCredit
import ntu.ntth.grandsoniq.core.model.SongArtistRole
import ntu.ntth.grandsoniq.core.model.SubmissionTrackPreview
import ntu.ntth.grandsoniq.core.model.Subscription
import ntu.ntth.grandsoniq.core.model.User
import ntu.ntth.grandsoniq.core.network.AvatarScope
import ntu.ntth.grandsoniq.core.network.CatalogHydrator
import ntu.ntth.grandsoniq.core.network.CloudinaryImageUploader
import ntu.ntth.grandsoniq.core.network.CloudinaryMediaFolders
import ntu.ntth.grandsoniq.core.network.FirestoreSchema
import ntu.ntth.grandsoniq.core.network.FirestoreSchemaGuard
import ntu.ntth.grandsoniq.core.network.UploadedAudioMedia
import ntu.ntth.grandsoniq.core.network.UploadedAttachmentMedia
import ntu.ntth.grandsoniq.core.network.UploadedVideoMedia
import ntu.ntth.grandsoniq.core.network.hydrateSongArtists
import ntu.ntth.grandsoniq.core.network.toAlbumSafe
import ntu.ntth.grandsoniq.core.network.toArtistSafe
import ntu.ntth.grandsoniq.core.network.toAuditLogSafe
import ntu.ntth.grandsoniq.core.network.toEpochMillis
import ntu.ntth.grandsoniq.core.network.toFeedbackReportSafe
import ntu.ntth.grandsoniq.core.network.toHomeBannerSafe
import ntu.ntth.grandsoniq.core.network.toPaymentOrderSafe
import ntu.ntth.grandsoniq.core.network.toPlaylistSafe
import ntu.ntth.grandsoniq.core.network.toPublisherSafe
import ntu.ntth.grandsoniq.core.network.toSongSafe
import ntu.ntth.grandsoniq.core.network.toSubscriptionSafe
import ntu.ntth.grandsoniq.core.network.toUserRoleSafe
import ntu.ntth.grandsoniq.core.network.toUserSafe
import ntu.ntth.grandsoniq.core.notifications.AppNotificationTriggers
import ntu.ntth.grandsoniq.core.notifications.PushNavigationRequest
import ntu.ntth.grandsoniq.core.notifications.PushNotificationCategory
import ntu.ntth.grandsoniq.core.notifications.UserNotificationRepository
import ntu.ntth.grandsoniq.navigation.AppDestination
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Service điều phối các nghiệp vụ Publisher, Editor và Admin theo đúng CSDL 31 bảng trên Firestore:
 * - Publisher: quản lý đơn vị phát hành đại diện (`publishers.representative_uid`) & gửi bài hát/album chờ duyệt (`pending`).
 * - Editor: kiểm duyệt nội dung (`songs`/`albums`), quản lý hồ sơ `artists`, xử lý `feedback_reports`.
 * - Admin: quản lý `users`, cấp/thu hồi `user_roles`, quản lý `publishers`, `artists`, `tier_policies`, `subscriptions` & `payment_orders`.
 */
data class GovernanceCatalogOptions(
    val genres: List<Pair<String, String>> = emptyList(),
    val artists: List<Artist> = emptyList(),
    val albums: List<Album> = emptyList(),
    val songs: List<Song> = emptyList(),
    val playlists: List<Playlist> = emptyList()
)

data class EditorModerationDirectory(
    val publisherNamesById: Map<String, String> = emptyMap(),
    val artistNamesById: Map<String, String> = emptyMap(),
    val userNamesByUid: Map<String, String> = emptyMap(),
    val genreNamesById: Map<String, String> = emptyMap()
)

data class BannerTargetStatus(
    val isAvailable: Boolean = true,
    val displayName: String = "",
    val imageUrl: String = ""
)

data class AuditLogPage(
    val items: List<AuditLogEntry> = emptyList(),
    val nextCursor: DocumentSnapshot? = null,
    val hasMore: Boolean = false
)

data class ArtistChartEntry(
    val song: Song,
    val rank: Int,
    val previousRank: Int? = null,
    val rankDelta: Int = 0
)

internal fun computeArtistChartEntries(
    topSongs: List<Song>,
    artistIds: Set<String>,
    previousRanks: Map<String, Int>
): List<ArtistChartEntry> {
    val normalizedArtistIds = artistIds.map { it.trim() }.filter { it.isNotEmpty() }.toSet()
    if (normalizedArtistIds.isEmpty() || topSongs.isEmpty()) return emptyList()
    return topSongs.mapIndexedNotNull { index, song ->
        val songArtistIds = buildSet {
            song.resolvedArtistIds().forEach { id ->
                val clean = id.trim()
                if (clean.isNotEmpty()) add(clean)
            }
            song.artistCredits.forEach { credit ->
                val clean = credit.artistId.trim()
                if (clean.isNotEmpty()) add(clean)
            }
        }
        if (songArtistIds.none { it in normalizedArtistIds }) return@mapIndexedNotNull null
        val rank = index + 1
        val prev = previousRanks[song.id]?.takeIf { it > 0 }
        val delta = if (prev != null) prev - rank else 0
        ArtistChartEntry(
            song = song,
            rank = rank,
            previousRank = prev,
            rankDelta = delta
        )
    }
}

@Singleton
class AdminGovernanceService private constructor(
    private val accessControlManager: AccessControlManager,
    private val appLocaleManager: AppLocaleManager,
    private val auth: FirebaseAuth,
    private val firestore: FirebaseFirestore,
    private val cloudinaryImageUploader: CloudinaryImageUploader,
    private val userNotificationRepository: UserNotificationRepository,
    private val playlistSyncCoordinator: PlaylistSyncCoordinator,
    private val catalogHydrator: CatalogHydrator?,
    @Suppress("UNUSED_PARAMETER") internalMarker: Unit
) {
    @Inject
    constructor(
        accessControlManager: AccessControlManager,
        appLocaleManager: AppLocaleManager,
        auth: FirebaseAuth,
        firestore: FirebaseFirestore,
        cloudinaryImageUploader: CloudinaryImageUploader,
        userNotificationRepository: UserNotificationRepository,
        playlistSyncCoordinator: PlaylistSyncCoordinator,
        catalogHydrator: CatalogHydrator
    ) : this(
        accessControlManager = accessControlManager,
        appLocaleManager = appLocaleManager,
        auth = auth,
        firestore = firestore,
        cloudinaryImageUploader = cloudinaryImageUploader,
        userNotificationRepository = userNotificationRepository,
        playlistSyncCoordinator = playlistSyncCoordinator,
        catalogHydrator = catalogHydrator,
        internalMarker = Unit
    )

    internal constructor(
        accessControlManager: AccessControlManager,
        appLocaleManager: AppLocaleManager,
        auth: FirebaseAuth,
        firestore: FirebaseFirestore,
        cloudinaryImageUploader: CloudinaryImageUploader,
        userNotificationRepository: UserNotificationRepository,
        playlistSyncCoordinator: PlaylistSyncCoordinator
    ) : this(
        accessControlManager = accessControlManager,
        appLocaleManager = appLocaleManager,
        auth = auth,
        firestore = firestore,
        cloudinaryImageUploader = cloudinaryImageUploader,
        userNotificationRepository = userNotificationRepository,
        playlistSyncCoordinator = playlistSyncCoordinator,
        catalogHydrator = null,
        internalMarker = Unit
    )
    @Volatile private var cachedGenrePairs: List<Pair<String, String>>? = null
    @Volatile private var cachedGenresAtMs: Long = 0L

    private fun invalidateGenreCache() {
        cachedGenrePairs = null
        cachedGenresAtMs = 0L
    }

    suspend fun uploadImageMedia(
        imageUri: Uri,
        folder: String
    ): Result<String> = cloudinaryImageUploader.uploadImage(imageUri = imageUri, folder = folder)

    suspend fun uploadAvatarMedia(
        imageUri: Uri,
        scope: AvatarScope,
        ownerId: String = ""
    ): Result<String> = cloudinaryImageUploader.uploadAvatar(
        imageUri = imageUri,
        scope = scope,
        ownerId = ownerId
    )

    suspend fun uploadAudioMedia(
        audioUri: Uri,
        folder: String = CloudinaryMediaFolders.AUDIO_TRACKS
    ): Result<UploadedAudioMedia> = cloudinaryImageUploader.uploadAudio(audioUri = audioUri, folder = folder)

    suspend fun uploadShortVideoMedia(
        videoUri: Uri,
        folder: String = CloudinaryMediaFolders.CANVAS_VIDEOS
    ): Result<UploadedVideoMedia> = cloudinaryImageUploader.uploadShortVideo(videoUri = videoUri, folder = folder)

    suspend fun uploadBannerAttachment(
        fileUri: Uri,
        folder: String = CloudinaryMediaFolders.BANNER_ATTACHMENTS
    ): Result<UploadedAttachmentMedia> = cloudinaryImageUploader.uploadBannerAttachment(fileUri = fileUri, folder = folder)

    suspend fun readLyricsMedia(
        lyricsUri: Uri
    ): Result<String> = cloudinaryImageUploader.readLyricsFile(uri = lyricsUri)

    private suspend fun catalogDocuments(collection: String, limit: Long) =
        firestore.collection(collection).limit(limit).get().await()
            .also { traceFirestoreRead("governance.$collection", it) }.documents

    suspend fun loadGovernanceCatalogOptions(
        includeGenres: Boolean = true,
        includeAlbums: Boolean = true,
        includePlaylists: Boolean = true,
        includeAudio: Boolean = true
    ): Result<GovernanceCatalogOptions> = withContext(Dispatchers.IO) {
        runCatching {
            coroutineScope {
                val genresDeferred = async {
                    if (!includeGenres) return@async emptyList()
                    val nowMs = System.currentTimeMillis()
                    val freshCached = cachedGenrePairs?.takeIf { (nowMs - cachedGenresAtMs) < GENRE_CACHE_TTL_MS }
                    if (freshCached != null) return@async freshCached
                    runCatching {
                        catalogDocuments("genres", 80).mapNotNull { doc ->
                            val id = (doc.getString("id") ?: doc.id).trim().lowercase()
                            val name = doc.getString("name")?.trim().orEmpty().ifBlank { id }
                            id.takeIf { it.isNotBlank() }?.let { it to name }
                        }.also { loaded ->
                            if (loaded.isNotEmpty()) {
                                cachedGenrePairs = loaded
                                cachedGenresAtMs = nowMs
                            }
                        }
                    }.getOrDefault(emptyList())
                }
                val artistsDeferred = async {
                    runCatching {
                        catalogDocuments("artists", 150)
                            .mapNotNull { it.toArtistSafe() }
                            .sortedBy { it.name.lowercase() }
                    }.getOrDefault(emptyList())
                }
                val albumsDeferred = async {
                    if (!includeAlbums) return@async emptyList()
                    runCatching {
                        catalogDocuments("albums", 60)
                            .mapNotNull { it.toAlbumSafe() }
                            .sortedBy { it.title.lowercase() }
                    }.getOrDefault(emptyList())
                }
                val songsDeferred = async {
                    runCatching {
                        val rawSongs = catalogDocuments("songs", 80)
                            .mapNotNull { it.toSongSafe() }
                        val audioUrlsById = if (includeAudio) fetchAudioUrlsBySongIds(rawSongs.map { it.id }) else emptyMap()
                        val names = artistsDeferred.await().associate { it.id to it.name }
                        firestore.hydrateSongArtists(rawSongs, names)
                            .map { song ->
                                val fetchedTiers = audioUrlsById[song.id]
                                if (fetchedTiers != null) {
                                    song.copy(
                                        audioUrls = AudioUrls(
                                            normal = fetchedTiers.normal.ifBlank { song.audioUrls.normal },
                                            high = fetchedTiers.high.ifBlank { song.audioUrls.high },
                                            lossless = fetchedTiers.lossless.ifBlank { song.audioUrls.lossless }
                                        )
                                    )
                                } else song
                            }
                            .sortedBy { it.title.lowercase() }
                    }.getOrDefault(emptyList())
                }
                val playlistsDeferred = async {
                    if (!includePlaylists) return@async emptyList()
                    runCatching {
                        catalogDocuments("playlists", 40)
                            .mapNotNull { it.toPlaylistSafe() }
                            .sortedBy { it.name.lowercase() }
                    }.getOrDefault(emptyList())
                }

                val loadedGenres = genresDeferred.await().ifEmpty {
                    listOf(
                        "vpop" to "V-Pop",
                        "pop" to "Pop",
                        "ballad" to "Ballad",
                        "rap" to "Rap / Hip-Hop",
                        "rnb" to "R&B",
                        "indie" to "Indie",
                        "edm" to "EDM"
                    )
                }.distinctBy { it.first }

                val loadedSongs = songsDeferred.await()
                val songsById = loadedSongs.associateBy { it.id }
                val rawPlaylists = playlistsDeferred.await()
                val blankPlaylists = rawPlaylists.filter { it.coverUrl.isBlank() }
                val playlistFirstSongIds = if (blankPlaylists.isNotEmpty()) {
                    val linksMap = blankPlaylists.map { it.id }.chunked(10).map { chunk ->
                        async {
                            runCatching {
                                firestore.collection("playlist_songs")
                                    .whereIn("playlist_id", chunk)
                                    .get()
                                    .await()
                                    .documents
                                    .groupBy { it.getString("playlist_id").orEmpty() }
                                    .mapValues { (_, docs) ->
                                        docs.sortedBy { (it.get("position") as? Number)?.toInt() ?: Int.MAX_VALUE }
                                            .mapNotNull { it.getString("song_id")?.takeIf(String::isNotBlank) }
                                    }
                            }.getOrDefault(emptyMap())
                        }
                    }.awaitAll().fold(emptyMap<String, List<String>>()) { acc, m -> acc + m }

                    blankPlaylists.associate { pl ->
                        val orderedIds = linksMap[pl.id].orEmpty().ifEmpty { pl.songIds }
                        val firstSongId = orderedIds.firstOrNull { it.isNotBlank() }
                        val cachedCover = orderedIds.firstNotNullOfOrNull { sid ->
                            songsById[sid]?.coverUrl?.takeIf(String::isNotBlank)
                        }.orEmpty()
                        pl.id to (cachedCover to firstSongId)
                    }
                } else {
                    emptyMap()
                }
                val missingCoverSongIds = playlistFirstSongIds.values
                    .filter { (cover, firstId) -> cover.isBlank() && !firstId.isNullOrBlank() }
                    .mapNotNull { it.second }
                    .distinct()
                val fetchedCoverSongsById = if (missingCoverSongIds.isNotEmpty()) {
                    firestore.hydrateSongArtists(resolveSongsByIds(missingCoverSongIds)).associateBy { it.id }
                } else {
                    emptyMap()
                }
                val loadedPlaylists = rawPlaylists.map { pl ->
                    if (pl.coverUrl.isNotBlank()) pl
                    else {
                        val (cachedCover, firstId) = playlistFirstSongIds[pl.id] ?: ("" to null)
                        val resolvedCover = cachedCover.ifBlank {
                            firstId?.let { fetchedCoverSongsById[it]?.coverUrl.orEmpty() }.orEmpty()
                        }
                        pl.copy(coverUrl = resolvedCover)
                    }
                }

                val loadedAlbums = if (!includeAlbums) {
                    emptyList()
                } else {
                    val rawAlbums = albumsDeferred.await()
                    val loadedByAlbumId = loadedSongs
                        .filter { it.albumId.isNotBlank() }
                        .groupBy { it.albumId }
                    rawAlbums.map { alb ->
                        val resolvedTracks = buildList {
                            val byIds = alb.songIds.mapNotNull { sid -> songsById[sid] }
                            addAll(byIds)
                            val seen = byIds.mapTo(mutableSetOf()) { it.id }
                            loadedByAlbumId[alb.id].orEmpty()
                                .filter { it.id !in seen }
                                .sortedWith(compareBy<Song> { it.createdAt }.thenBy { it.title.lowercase() })
                                .forEach { add(it) }
                        }
                        val mergedSongIds = alb.songIds.ifEmpty { resolvedTracks.map { it.id } }
                        val resolvedCover = alb.coverUrl.ifBlank {
                            resolvedTracks.firstOrNull { it.coverUrl.isNotBlank() }?.coverUrl.orEmpty()
                        }
                        alb.copy(
                            coverUrl = resolvedCover,
                            songIds = mergedSongIds,
                            tracks = resolvedTracks
                        )
                    }
                }

                GovernanceCatalogOptions(
                    genres = loadedGenres,
                    artists = artistsDeferred.await(),
                    albums = loadedAlbums,
                    songs = loadedSongs,
                    playlists = loadedPlaylists
                )
            }
        }
    }

    // region Artist Operations

    suspend fun loadMyArtistOverview(): Result<Pair<List<ArtistAnalyticsSummary>, List<CatalogSubmission>>> =
        withContext(Dispatchers.IO) {
            runCatching {
                val user = accessControlManager.requireFresh(AppPermission.VIEW_OWN_ARTIST_ANALYTICS)
                    ?: error(appLocaleManager.getString(R.string.gov_err_not_signed_in))
                val isAdmin = PermissionChecker.hasAdminRole(user, AdminRole.ADMIN)
                val artistDocs = if (isAdmin && user.managedArtistIds.isEmpty()) {
                    firestore.collection("artists").limit(20).get().await().documents
                        .mapNotNull { it.toArtistSafe() }
                } else {
                    val byOwner = firestore.collection("artists")
                        .whereEqualTo("owner_uid", user.uid)
                        .get()
                        .await()
                        .documents
                        .mapNotNull { it.toArtistSafe() }
                    val extraIds = user.managedArtistIds.filter { id -> byOwner.none { it.id == id } }.take(10)
                    val byManaged = if (extraIds.isNotEmpty()) {
                        runCatching {
                            firestore.collection("artists")
                                .whereIn(FieldPath.documentId(), extraIds)
                                .get()
                                .await()
                                .documents
                                .mapNotNull { it.toArtistSafe() }
                        }.getOrDefault(emptyList())
                    } else {
                        emptyList()
                    }
                    (byOwner + byManaged).distinctBy { it.id }
                }
                val resolvedArtistDocs = if (artistDocs.isEmpty() && !isAdmin && AdminRole.ARTIST in PermissionChecker.summarize(user).adminRoles) {
                    val docRef = firestore.collection("artists").document()
                    val now = Timestamp.now()
                    val targetName = user.displayName.trim()
                        .ifBlank { user.email.substringBefore("@").trim() }
                        .ifBlank { "GrandSoniq Artist" }
                    val payload = FirestoreSchemaGuard.assertSnakeCasePayload(
                        hashMapOf<String, Any?>(
                            "id" to docRef.id,
                            "name" to targetName,
                            "name_lowercase" to targetName.lowercase(),
                            "bio" to "",
                            "avatar_url" to null,
                            "cover_url" to null,
                            "is_verified" to false,
                            "follower_count" to 0L,
                            "owner_uid" to user.uid,
                            "publisher_id" to "",
                            "created_at" to now,
                            "updated_at" to now
                        ),
                        "artists/${docRef.id}"
                    )
                    docRef.set(payload).await()
                    accessControlManager.fetchFreshUser(includeAdminMetadata = true)
                    playlistSyncCoordinator.notifyLibraryRefreshNeeded()
                    listOf(
                        Artist(
                            id = docRef.id,
                            name = targetName,
                            nameLowercase = targetName.lowercase(),
                            avatarUrl = "",
                            coverUrl = "",
                            bio = "",
                            followerCount = 0L,
                            isVerified = false,
                            ownerUid = user.uid
                        )
                    )
                } else {
                    artistDocs
                }
                if (resolvedArtistDocs.isEmpty()) {
                    return@runCatching emptyList<ArtistAnalyticsSummary>() to emptyList()
                }

                val artistIds = resolvedArtistDocs.map { it.id }.take(10)
                val junctionLinks = runCatching {
                    firestore.collection("song_artists")
                        .whereIn("artist_id", artistIds)
                        .get()
                        .await()
                        .documents
                }.getOrDefault(emptyList())
                val junctionSongIdsByArtist = junctionLinks
                    .mapNotNull { doc ->
                        val aid = doc.getString("artist_id")?.trim().orEmpty()
                        val sid = doc.getString("song_id")?.trim().orEmpty()
                        if (aid.isNotBlank() && sid.isNotBlank()) aid to sid else null
                    }
                    .groupBy({ it.first }, { it.second })
                    .mapValues { it.value.toSet() }
                val allJunctionSongIds = junctionSongIdsByArtist.values.flatten().distinct()
                val songsFromJunction = if (allJunctionSongIds.isEmpty()) {
                    emptyList()
                } else {
                    allJunctionSongIds.chunked(10).flatMap { chunk ->
                        runCatching {
                            firestore.collection("songs")
                                .whereIn(FieldPath.documentId(), chunk)
                                .get()
                                .await()
                                .documents
                                .mapNotNull { it.toSongSafe() }
                        }.getOrDefault(emptyList())
                    }
                }
                val songsByMainArtistApproved = runCatching {
                    firestore.collection("songs")
                        .whereIn("artist_id", artistIds)
                        .whereEqualTo("moderation_status", ModerationStatus.APPROVED.key)
                        .get()
                        .await()
                        .documents
                        .mapNotNull { it.toSongSafe() }
                }.getOrDefault(emptyList())
                val songsByMainArtistAll = runCatching {
                    firestore.collection("songs")
                        .whereIn("artist_id", artistIds)
                        .get()
                        .await()
                        .documents
                        .mapNotNull { it.toSongSafe() }
                }.getOrDefault(emptyList())
                val songsByContributingArtist = runCatching {
                    firestore.collection("songs")
                        .whereArrayContainsAny("artist_ids", artistIds)
                        .get()
                        .await()
                        .documents
                        .mapNotNull { it.toSongSafe() }
                }.getOrDefault(emptyList())
                val songsByLegacyArray = runCatching {
                    firestore.collection("songs")
                        .whereArrayContainsAny("artistIds", artistIds)
                        .whereEqualTo("moderation_status", ModerationStatus.APPROVED.key)
                        .get()
                        .await()
                        .documents
                        .mapNotNull { it.toSongSafe() }
                }.getOrDefault(emptyList())
                val songsBySubmitter = runCatching {
                    firestore.collection("songs")
                        .whereEqualTo("submitted_by_uid", user.uid)
                        .get()
                        .await()
                        .documents
                        .mapNotNull { it.toSongSafe() }
                }.getOrDefault(emptyList())
                val rawSongDocs = (
                    songsFromJunction +
                        songsByMainArtistApproved +
                        songsByMainArtistAll +
                        songsByContributingArtist +
                        songsByLegacyArray +
                        songsBySubmitter
                    ).distinctBy { it.id }
                val songDocs = firestore.hydrateSongArtists(rawSongDocs)
                val albumsByArtistApproved = runCatching {
                    firestore.collection("albums")
                        .whereIn("artist_id", artistIds)
                        .whereEqualTo("moderation_status", ModerationStatus.APPROVED.key)
                        .get()
                        .await()
                        .documents
                        .mapNotNull { it.toAlbumSafe() }
                }.getOrDefault(emptyList())
                val albumsByArtistAll = runCatching {
                    firestore.collection("albums")
                        .whereIn("artist_id", artistIds)
                        .get()
                        .await()
                        .documents
                        .mapNotNull { it.toAlbumSafe() }
                }.getOrDefault(emptyList())
                val albumsByLegacyArtist = runCatching {
                    firestore.collection("albums")
                        .whereIn("artistId", artistIds)
                        .get()
                        .await()
                        .documents
                        .mapNotNull { it.toAlbumSafe() }
                }.getOrDefault(emptyList())
                val albumsBySubmitter = runCatching {
                    firestore.collection("albums")
                        .whereEqualTo("submitted_by_uid", user.uid)
                        .get()
                        .await()
                        .documents
                        .mapNotNull { it.toAlbumSafe() }
                }.getOrDefault(emptyList())
                val albumDocs = (albumsByArtistApproved + albumsByArtistAll + albumsByLegacyArtist + albumsBySubmitter)
                    .distinctBy { it.id }

                val artistNames = artistDocs.associate { it.id to it.name }
                val summaries = artistDocs.map { art ->
                    val artJunctionIds = junctionSongIdsByArtist[art.id].orEmpty()
                    val artSongs = songDocs.filter {
                        it.artistId == art.id ||
                            art.id in it.artistIds ||
                            it.id in artJunctionIds ||
                            it.submittedByUid == user.uid
                    }
                    val artAlbums = albumDocs.filter { it.artistId == art.id || it.submittedByUid == user.uid }
                    ArtistAnalyticsSummary(
                        artistId = art.id,
                        artistName = art.name,
                        avatarUrl = art.avatarUrl,
                        coverUrl = art.coverUrl,
                        bio = art.bio,
                        isVerified = art.isVerified,
                        totalSongs = artSongs.size,
                        approvedSongs = artSongs.count { it.moderationStatus == ModerationStatus.APPROVED },
                        pendingSongs = artSongs.count { it.moderationStatus == ModerationStatus.PENDING },
                        rejectedSongs = artSongs.count { it.moderationStatus == ModerationStatus.REJECTED },
                        removedSongs = artSongs.count { it.moderationStatus == ModerationStatus.REMOVED },
                        totalAlbums = artAlbums.size,
                        totalSongPlays = artSongs.sumOf { it.playCount },
                        topSongs = artSongs.sortedByDescending { it.playCount }.take(5)
                    )
                }

                val audioUrlsById = fetchAudioUrlsBySongIds(songDocs.map { it.id })
                val songsById = songDocs.associateBy { it.id }
                val songsByAlbumId = songDocs.filter { it.albumId.isNotBlank() }.groupBy { it.albumId }
                val submissions = (songDocs.map { s ->
                    val mergedAudioUrls = audioUrlsById[s.id]?.let { fetched ->
                        AudioUrls(
                            normal = fetched.normal.ifBlank { s.audioUrls.normal },
                            high = fetched.high.ifBlank { s.audioUrls.high },
                            lossless = fetched.lossless.ifBlank { s.audioUrls.lossless }
                        )
                    } ?: s.audioUrls
                    CatalogSubmission(
                        id = s.id,
                        type = "song",
                        title = s.title,
                        publisherId = s.publisherId,
                        publisherName = artistNames[s.artistId].orEmpty(),
                        artistId = s.artistId,
                        artistName = s.artistName.ifBlank { artistNames[s.artistId].orEmpty() },
                        coverUrl = s.coverUrl,
                        audioUrl = s.audioUrl,
                        audioUrls = mergedAudioUrls,
                        lyrics = s.lyrics,
                        durationMs = s.duration,
                        genreId = s.genreID,
                        artistCredits = s.artistCredits,
                        shortVideoUrl = s.shortVideoUrl,
                        submittedByUid = s.submittedByUid,
                        moderationStatus = s.moderationStatus,
                        reviewedBy = s.reviewedBy,
                        reviewedAt = s.reviewedAt,
                        reviewNote = s.reviewNote,
                        playCount = s.playCount,
                        createdAt = s.createdAt
                    )
                } + albumDocs.map { a ->
                    val orderedFromIds = a.songIds.mapNotNull { songsById[it] }
                    val extraFromAlbumId = songsByAlbumId[a.id].orEmpty()
                        .filter { extra -> orderedFromIds.none { it.id == extra.id } }
                        .sortedBy { if (it.trackNumber > 0) it.trackNumber else Int.MAX_VALUE }
                    val albumSongs = orderedFromIds + extraFromAlbumId
                    val tracks = albumSongs.map { track ->
                        val mergedTrackAudio = audioUrlsById[track.id] ?: track.audioUrls
                        val trackAudio = mergedTrackAudio.high.ifBlank {
                            mergedTrackAudio.normal.ifBlank { mergedTrackAudio.lossless.ifBlank { track.audioUrl } }
                        }
                        SubmissionTrackPreview(
                            id = track.id,
                            title = track.title,
                            artistName = track.artistName,
                            coverUrl = track.coverUrl,
                            audioUrl = trackAudio,
                            durationMs = track.duration
                        )
                    }
                    val resolvedCover = a.coverUrl.ifBlank {
                        albumSongs.firstOrNull { it.coverUrl.isNotBlank() }?.coverUrl.orEmpty()
                    }
                    CatalogSubmission(
                        id = a.id,
                        type = "album",
                        title = a.title,
                        publisherId = a.publisherId,
                        publisherName = artistNames[a.artistId].orEmpty(),
                        artistId = a.artistId,
                        artistName = a.artistName.ifBlank { artistNames[a.artistId].orEmpty() },
                        coverUrl = resolvedCover,
                        songIds = a.songIds.ifEmpty { albumSongs.map { it.id } },
                        albumTracks = tracks,
                        submittedByUid = a.submittedByUid,
                        moderationStatus = a.moderationStatus,
                        reviewedBy = a.reviewedBy,
                        reviewedAt = a.reviewedAt,
                        reviewNote = a.reviewNote,
                        playCount = albumSongs.sumOf { it.playCount },
                        createdAt = a.createdAt
                    )
                }).sortedByDescending { it.createdAt }

                summaries to submissions
            }
        }

    suspend fun updateOwnArtistProfile(
        artistId: String,
        bio: String,
        avatarUrl: String,
        coverUrl: String,
        name: String = ""
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            require(artistId.isNotBlank()) { appLocaleManager.getString(R.string.gov_err_artist_id_required) }
            val freshUser = accessControlManager.requireFresh(
                permission = AppPermission.MANAGE_OWN_ARTIST_PROFILE,
                targetArtistId = artistId.trim()
            ) ?: error(appLocaleManager.getString(R.string.gov_err_not_signed_in))

            val artistSnap = firestore.collection("artists").document(artistId.trim()).get().await()
            val artist = artistSnap.toArtistSafe()
            when (val check = PermissionChecker.checkArtistCanEditProfile(freshUser, artist)) {
                is ntu.ntth.grandsoniq.core.auth.PermissionCheckResult.Denied -> throw PermissionDeniedException(check)
                ntu.ntth.grandsoniq.core.auth.PermissionCheckResult.Allowed -> Unit
            }

            val cleanName = name.trim()
            val cleanBio = bio.trim()
            val cleanAvatar = avatarUrl.trim()
            val cleanCover = coverUrl.trim()
            val nameChanged = cleanName.isNotBlank() && cleanName != artist?.name.orEmpty().trim()
            val bioChanged = cleanBio != artist?.bio.orEmpty().trim()
            val avatarChanged = cleanAvatar != artist?.avatarUrl.orEmpty().trim()
            val coverChanged = cleanCover != artist?.coverUrl.orEmpty().trim()
            val payload = JSONObject().apply {
                put("artistId", artistId.trim())
                if (nameChanged) put("name", cleanName)
                put("bio", cleanBio)
                put("avatarUrl", cleanAvatar)
                put("coverUrl", cleanCover)
            }
            when (val res = callCloudFunctionOrCheckNotDeployed("updateOwnArtistProfile", payload)) {
                is CloudCallOutcome.Success -> {
                    if (nameChanged) syncFirebaseAuthDisplayName(cleanName)
                    accessControlManager.fetchFreshUser(includeAdminMetadata = true)
                    playlistSyncCoordinator.notifyLibraryRefreshNeeded()
                    return@runCatching
                }
                is CloudCallOutcome.ServerRejected -> throw IllegalStateException(res.message)
                CloudCallOutcome.NotDeployed -> Unit
            }

            val now = Timestamp.now()
            val artistUpdates = mutableMapOf<String, Any?>(
                "updated_at" to now
            )
            if (nameChanged) {
                artistUpdates["name"] = cleanName
                artistUpdates["name_lowercase"] = cleanName.lowercase()
            }
            if (bioChanged || artist == null) {
                artistUpdates["bio"] = cleanBio
            }
            if (avatarChanged || artist == null) {
                artistUpdates["avatar_url"] = cleanAvatar.ifBlank { null }
            }
            if (coverChanged || artist == null) {
                artistUpdates["cover_url"] = cleanCover.ifBlank { null }
            }
            firestore.collection("artists").document(artistId.trim()).update(artistUpdates).await()

            val userUpdates = buildMap<String, Any> {
                if (nameChanged) put("display_name", cleanName)
                if (avatarChanged && cleanAvatar.isNotBlank()) put("avatar_url", cleanAvatar)
                if (nameChanged || (avatarChanged && cleanAvatar.isNotBlank())) put("updated_at", now)
            }
            if (userUpdates.isNotEmpty()) {
                runCatching {
                    firestore.collection("users").document(freshUser.uid).update(userUpdates).await()
                }
            }
            if (nameChanged) {
                syncFirebaseAuthDisplayName(cleanName)
                runCatching {
                    val songDocs = firestore.collection("songs")
                        .whereEqualTo("artist_id", artistId.trim())
                        .get()
                        .await()
                        .documents
                    val albumDocs = firestore.collection("albums")
                        .whereEqualTo("artist_id", artistId.trim())
                        .get()
                        .await()
                        .documents
                    (songDocs + albumDocs).chunked(400).forEach { chunk ->
                        firestore.runBatch { batch ->
                            chunk.forEach { doc ->
                                batch.update(doc.reference, mapOf("artist_name" to cleanName, "updated_at" to now))
                            }
                        }.await()
                    }
                }
            }
            recordAuditLog(
                actor = freshUser,
                action = "UPDATE_OWN_ARTIST_PROFILE",
                targetType = "artist",
                targetId = artistId.trim(),
                summary = "Cập nhật thông tin hồ sơ nghệ sĩ"
            )
            accessControlManager.fetchFreshUser(includeAdminMetadata = true)
            playlistSyncCoordinator.notifyLibraryRefreshNeeded()
            Unit
        }
    }

    suspend fun submitArtistSong(
        artistId: String,
        title: String,
        genreId: String,
        audioUrl: String,
        coverUrl: String,
        lyrics: String = "",
        albumId: String = "",
        isPremium: Boolean = false,
        durationMs: Long = 210_000L,
        participatingArtistIds: List<String> = emptyList(),
        audioTiers: AudioTierUploadInput = AudioTierUploadInput(),
        shortVideoUrl: String = "",
        artistCredits: List<SongArtistCredit> = emptyList(),
        additionalArtistNames: List<String> = emptyList()
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            require(title.isNotBlank()) { appLocaleManager.getString(R.string.gov_err_empty_song_title) }
            val cleanArtistId = artistId.trim()
            require(cleanArtistId.isNotBlank()) { appLocaleManager.getString(R.string.gov_err_artist_id_required) }
            val resolvedTiers = resolveAudioTierUploadInput(audioUrl, audioTiers)
            require(resolvedTiers.hasAnyUrl) { appLocaleManager.getString(R.string.gov_err_missing_audio_file) }
            val freshUser = accessControlManager.requireFresh(
                permission = AppPermission.SUBMIT_ARTIST_CONTENT,
                targetArtistId = cleanArtistId
            ) ?: error(appLocaleManager.getString(R.string.gov_err_not_signed_in))

            when (val check = PermissionChecker.checkArtistCanSubmitOrEditContent(freshUser, cleanArtistId)) {
                is ntu.ntth.grandsoniq.core.auth.PermissionCheckResult.Denied -> throw PermissionDeniedException(check)
                ntu.ntth.grandsoniq.core.auth.PermissionCheckResult.Allowed -> Unit
            }

            val cleanGenreId = genreId.trim().lowercase().ifBlank { "vpop" }
            val cleanDurationMs = durationMs.takeIf { it > 0L } ?: 210_000L
            val cleanShortVideoUrl = shortVideoUrl.trim()
            val autoCreatedExtraArtists = resolveOrCreateArtistsByNames(
                names = additionalArtistNames,
                actorUid = freshUser.uid,
                publisherId = ""
            )
            val normalizedCredits = normalizeArtistCreditsForSave(
                primaryArtistId = cleanArtistId,
                explicitArtistIds = (participatingArtistIds + autoCreatedExtraArtists.map { it.id }).distinct(),
                rawCredits = artistCredits
            )
            val allArtistIds = normalizedCredits.map { it.artistId }
            val mainArtistId = cleanArtistId
            val payload = JSONObject().apply {
                put("artistId", mainArtistId)
                put("artistIds", JSONArray(allArtistIds))
                put("artistCredits", artistCreditsToJsonArray(normalizedCredits))
                put("title", title.trim())
                put("genreId", cleanGenreId)
                put("albumId", albumId.trim())
                put("audioUrl", resolvedTiers.primaryFallbackUrl())
                if (resolvedTiers.normalUrl.isNotBlank()) put("normalAudioUrl", resolvedTiers.normalUrl)
                if (resolvedTiers.highUrl.isNotBlank()) put("highAudioUrl", resolvedTiers.highUrl)
                if (resolvedTiers.losslessUrl.isNotBlank()) put("losslessAudioUrl", resolvedTiers.losslessUrl)
                put("coverUrl", coverUrl.trim())
                if (cleanShortVideoUrl.isNotBlank()) put("shortVideoUrl", cleanShortVideoUrl)
                put("lyrics", lyrics)
                put("isPremium", isPremium)
                put("durationMs", cleanDurationMs)
            }
            when (val res = callCloudFunctionOrCheckNotDeployed("submitArtistSong", payload)) {
                is CloudCallOutcome.Success -> {
                    val id = res.data.optString("songId")
                    if (id.isNotBlank()) {
                        catalogHydrator?.invalidate(songId = id)
                        playlistSyncCoordinator.notifyLibraryRefreshNeeded()
                        return@runCatching id
                    }
                }
                is CloudCallOutcome.ServerRejected -> throw IllegalStateException(res.message)
                CloudCallOutcome.NotDeployed -> Unit
            }

            val namesById = resolveArtistNamesByIds(allArtistIds)
            val autoNamesById = autoCreatedExtraArtists.associate { it.id to it.name }
            val displayCredits = normalizedCredits.filter { it.role.isPerforming }.ifEmpty { normalizedCredits }
            val artistName = displayCredits.mapNotNull { credit ->
                namesById[credit.artistId]?.takeIf(String::isNotBlank)
                    ?: autoNamesById[credit.artistId]?.takeIf(String::isNotBlank)
            }.joinToString(", ")
            val resolvedCoverUrl = coverUrl.trim().ifBlank { resolveArtistCoverUrl(allArtistIds) }
            assertNoDuplicateSong(
                title = title.trim(),
                targetArtistIds = allArtistIds,
                targetArtistName = artistName
            )
            val docRef = firestore.collection("songs").document()
            val songId = docRef.id
            val now = Timestamp.now()
            firestore.runBatch { batch ->
                batch.set(
                    docRef,
                    hashMapOf(
                        "id" to songId,
                        "title" to title.trim(),
                        "title_lowercase" to title.trim().lowercase(),
                        "artist_id" to mainArtistId,
                        "artist_ids" to allArtistIds,
                        "artist_name" to artistName,
                        "genre_id" to cleanGenreId,
                        "album_id" to albumId.trim().ifBlank { null },
                        "track_number" to 0,
                        "publisher_id" to "",
                        "cover_url" to resolvedCoverUrl.ifBlank { null },
                        "short_video_url" to cleanShortVideoUrl.ifBlank { null },
                        "duration_ms" to cleanDurationMs,
                        "play_count" to 0L,
                        "lyrics" to lyrics,
                        "is_premium" to isPremium,
                        "moderation_status" to ModerationStatus.PENDING.key,
                        "submitted_by_uid" to freshUser.uid,
                        "reviewed_by" to null,
                        "reviewed_at" to null,
                        "review_note" to null,
                        "created_at" to now,
                        "updated_at" to now
                    )
                )
                normalizedCredits.forEachIndexed { idx, credit ->
                    batch.set(
                        firestore.collection("song_artists").document("${songId}__${credit.artistId}"),
                        mapOf(
                            "song_id" to songId,
                            "artist_id" to credit.artistId,
                            "role" to credit.role.key,
                            "position" to idx + 1
                        )
                    )
                }
                if (resolvedTiers.hasAnyUrl) {
                    batch.set(
                        firestore.collection("song_audio_tiers").document(songId),
                        mapOf(
                            "song_id" to songId,
                            "normal_url" to resolvedTiers.normalUrl.ifBlank { null },
                            "high_url" to resolvedTiers.highUrl.ifBlank { null },
                            "lossless_url" to resolvedTiers.losslessUrl.ifBlank { null },
                            "updated_at" to now
                        )
                    )
                }
            }.await()
            recordAuditLog(
                actor = freshUser,
                action = "SUBMIT_ARTIST_SONG",
                targetType = "song",
                targetId = songId,
                summary = "Đăng bài hát '${title.trim()}' chờ duyệt",
                details = mapOf("artist_id" to mainArtistId, "artist_ids" to allArtistIds.joinToString(","))
            )
            catalogHydrator?.invalidate(songId = songId)
            playlistSyncCoordinator.notifyLibraryRefreshNeeded()
            songId
        }
    }

    suspend fun updateArtistSong(
        songId: String,
        title: String,
        genreId: String,
        audioUrl: String,
        coverUrl: String,
        lyrics: String = "",
        durationMs: Long? = null,
        participatingArtistIds: List<String>? = null,
        audioTiers: AudioTierUploadInput = AudioTierUploadInput(),
        shortVideoUrl: String? = null,
        artistCredits: List<SongArtistCredit>? = null
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val cleanSongId = songId.trim()
            require(cleanSongId.isNotBlank()) { appLocaleManager.getString(R.string.gov_err_song_id_required) }
            val freshUser = accessControlManager.requireFresh(AppPermission.MANAGE_OWN_ARTIST_CONTENT)
                ?: error(appLocaleManager.getString(R.string.gov_err_not_signed_in))

            val songSnap = firestore.collection("songs").document(cleanSongId).get().await()
            val song = songSnap.toSongSafe() ?: error(appLocaleManager.getString(R.string.gov_err_submission_not_found))
            when (val check = PermissionChecker.checkArtistCanSubmitOrEditContent(
                user = freshUser,
                artistId = song.artistId,
                submittedByUid = song.submittedByUid,
                isEdit = true
            )) {
                is ntu.ntth.grandsoniq.core.auth.PermissionCheckResult.Denied -> throw PermissionDeniedException(check)
                ntu.ntth.grandsoniq.core.auth.PermissionCheckResult.Allowed -> Unit
            }

            val normalizedCredits = when {
                artistCredits != null -> normalizeArtistCreditsForSave(
                    primaryArtistId = song.artistId,
                    explicitArtistIds = participatingArtistIds.orEmpty(),
                    rawCredits = artistCredits
                )
                participatingArtistIds != null -> normalizeArtistCreditsForSave(
                    primaryArtistId = song.artistId,
                    explicitArtistIds = participatingArtistIds,
                    rawCredits = emptyList()
                )
                else -> null
            }
            val allArtistIds = normalizedCredits?.map { it.artistId }
            val resolvedTiers = resolveAudioTierUploadInput(audioUrl, audioTiers)

            val payload = JSONObject().apply {
                put("songId", cleanSongId)
                if (title.isNotBlank()) put("title", title.trim())
                if (genreId.isNotBlank()) put("genreId", genreId.trim().lowercase())
                put("coverUrl", coverUrl.trim())
                if (shortVideoUrl != null) put("shortVideoUrl", shortVideoUrl.trim())
                put("lyrics", lyrics)
                if (resolvedTiers.primaryFallbackUrl().isNotBlank()) put("audioUrl", resolvedTiers.primaryFallbackUrl())
                if (resolvedTiers.normalUrl.isNotBlank()) put("normalAudioUrl", resolvedTiers.normalUrl)
                if (resolvedTiers.highUrl.isNotBlank()) put("highAudioUrl", resolvedTiers.highUrl)
                if (resolvedTiers.losslessUrl.isNotBlank()) put("losslessAudioUrl", resolvedTiers.losslessUrl)
                if (durationMs != null && durationMs > 0L) put("durationMs", durationMs)
                if (allArtistIds != null) put("artistIds", JSONArray(allArtistIds))
                if (normalizedCredits != null) put("artistCredits", artistCreditsToJsonArray(normalizedCredits))
            }
            when (val res = callCloudFunctionOrCheckNotDeployed("updateArtistSong", payload)) {
                is CloudCallOutcome.Success -> {
                    catalogHydrator?.invalidate(songId = cleanSongId)
                    playlistSyncCoordinator.notifyLibraryRefreshNeeded()
                    return@runCatching
                }
                is CloudCallOutcome.ServerRejected -> throw IllegalStateException(res.message)
                CloudCallOutcome.NotDeployed -> Unit
            }

            val now = Timestamp.now()
            val targetArtistIdsForCover = allArtistIds ?: song.resolvedArtistIds()
            val resolvedCoverUrl = coverUrl.trim().ifBlank {
                song.coverUrl.trim().ifBlank { resolveArtistCoverUrl(targetArtistIdsForCover) }
            }
            val updates = mutableMapOf<String, Any?>(
                "cover_url" to resolvedCoverUrl.ifBlank { null },
                "lyrics" to lyrics,
                "updated_at" to now
            )
            if (shortVideoUrl != null) {
                updates["short_video_url"] = shortVideoUrl.trim().ifBlank { null }
            }
            if (title.isNotBlank()) {
                updates["title"] = title.trim()
                updates["title_lowercase"] = title.trim().lowercase()
            }
            if (genreId.isNotBlank()) {
                updates["genre_id"] = genreId.trim().lowercase()
            }
            if (durationMs != null && durationMs > 0L) {
                updates["duration_ms"] = durationMs
            }
            if (normalizedCredits != null && allArtistIds != null && allArtistIds.isNotEmpty()) {
                val namesById = resolveArtistNamesByIds(allArtistIds)
                val displayCredits = normalizedCredits.filter { it.role.isPerforming }.ifEmpty { normalizedCredits }
                val joinedNames = displayCredits.mapNotNull { namesById[it.artistId]?.takeIf(String::isNotBlank) }.joinToString(", ")
                updates["artist_ids"] = allArtistIds
                if (joinedNames.isNotBlank()) {
                    updates["artist_name"] = joinedNames
                }
            }
            val oldArtistLinks = if (normalizedCredits != null) {
                firestore.collection("song_artists").whereEqualTo("song_id", cleanSongId).get().await().documents
            } else {
                emptyList()
            }
            firestore.runBatch { batch ->
                batch.update(firestore.collection("songs").document(cleanSongId), updates)
                if (normalizedCredits != null && allArtistIds != null) {
                    oldArtistLinks.forEach { link ->
                        if (link.getString("artist_id") !in allArtistIds) {
                            batch.delete(link.reference)
                        }
                    }
                    normalizedCredits.forEachIndexed { idx, credit ->
                        batch.set(
                            firestore.collection("song_artists").document("${cleanSongId}__${credit.artistId}"),
                            mapOf(
                                "song_id" to cleanSongId,
                                "artist_id" to credit.artistId,
                                "role" to credit.role.key,
                                "position" to idx + 1
                            ),
                            SetOptions.merge()
                        )
                    }
                }
                if (resolvedTiers.hasAnyUrl) {
                    val tierMap = mutableMapOf<String, Any?>(
                        "song_id" to cleanSongId,
                        "updated_at" to now
                    )
                    if (resolvedTiers.normalUrl.isNotBlank()) tierMap["normal_url"] = resolvedTiers.normalUrl
                    if (resolvedTiers.highUrl.isNotBlank()) tierMap["high_url"] = resolvedTiers.highUrl
                    if (resolvedTiers.losslessUrl.isNotBlank()) tierMap["lossless_url"] = resolvedTiers.losslessUrl
                    batch.set(
                        firestore.collection("song_audio_tiers").document(cleanSongId),
                        tierMap,
                        SetOptions.merge()
                    )
                }
            }.await()
            recordAuditLog(
                actor = freshUser,
                action = "UPDATE_ARTIST_SONG",
                targetType = "song",
                targetId = cleanSongId,
                summary = "Cập nhật bài hát '${title.trim().ifBlank { song.title }}'"
            )
            catalogHydrator?.invalidate(songId = cleanSongId)
            playlistSyncCoordinator.notifyLibraryRefreshNeeded()
            Unit
        }
    }

    suspend fun submitArtistAlbum(
        artistId: String,
        title: String,
        coverUrl: String,
        songIds: List<String> = emptyList()
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            require(title.isNotBlank()) { appLocaleManager.getString(R.string.gov_err_empty_album_title) }
            val cleanArtistId = artistId.trim()
            require(cleanArtistId.isNotBlank()) { appLocaleManager.getString(R.string.gov_err_artist_id_required) }
            val freshUser = accessControlManager.requireFresh(
                permission = AppPermission.SUBMIT_ARTIST_CONTENT,
                targetArtistId = cleanArtistId
            ) ?: error(appLocaleManager.getString(R.string.gov_err_not_signed_in))

            when (val check = PermissionChecker.checkArtistCanSubmitOrEditContent(freshUser, cleanArtistId)) {
                is ntu.ntth.grandsoniq.core.auth.PermissionCheckResult.Denied -> throw PermissionDeniedException(check)
                ntu.ntth.grandsoniq.core.auth.PermissionCheckResult.Allowed -> Unit
            }

            val cleanSongIds = songIds.map { it.trim() }.filter { it.isNotBlank() }.distinct()
            val selectedSongs = resolveSongsByIds(cleanSongIds)
            val resolvedCoverUrl = coverUrl.trim()
                .ifBlank { selectedSongs.firstOrNull { it.coverUrl.isNotBlank() }?.coverUrl.orEmpty() }

            val payload = JSONObject().apply {
                put("artistId", cleanArtistId)
                put("title", title.trim())
                put("coverUrl", resolvedCoverUrl)
                put("songIds", JSONArray(cleanSongIds))
            }
            when (val res = callCloudFunctionOrCheckNotDeployed("submitArtistAlbum", payload)) {
                is CloudCallOutcome.Success -> {
                    val id = res.data.optString("albumId")
                    if (id.isNotBlank()) {
                        playlistSyncCoordinator.notifyLibraryRefreshNeeded()
                        return@runCatching id
                    }
                }
                is CloudCallOutcome.ServerRejected -> throw IllegalStateException(res.message)
                CloudCallOutcome.NotDeployed -> Unit
            }

            val artistName = firestore.collection("artists").document(cleanArtistId).get().await()
                .toArtistSafe()?.name.orEmpty()
            val isAdmin = PermissionChecker.hasAdminRole(freshUser, AdminRole.ADMIN)
            val docRef = firestore.collection("albums").document()
            val now = Timestamp.now()
            firestore.runBatch { batch ->
                batch.set(
                    docRef,
                    hashMapOf(
                        "id" to docRef.id,
                        "title" to title.trim(),
                        "title_lowercase" to title.trim().lowercase(),
                        "artist_id" to cleanArtistId,
                        "artist_name" to artistName,
                        "publisher_id" to "",
                        "cover_url" to resolvedCoverUrl.ifBlank { null },
                        "song_ids" to cleanSongIds,
                        "release_date" to now,
                        "moderation_status" to ModerationStatus.PENDING.key,
                        "submitted_by_uid" to freshUser.uid,
                        "reviewed_by" to null,
                        "reviewed_at" to null,
                        "review_note" to null,
                        "created_at" to now,
                        "updated_at" to now
                    )
                )
                selectedSongs.forEachIndexed { idx, song ->
                    if (isAdmin || song.artistId == cleanArtistId || song.submittedByUid == freshUser.uid) {
                        batch.update(
                            firestore.collection("songs").document(song.id),
                            mapOf(
                                "album_id" to docRef.id,
                                "track_number" to idx + 1,
                                "updated_at" to now
                            )
                        )
                    }
                }
            }.await()
            recordAuditLog(
                actor = freshUser,
                action = "SUBMIT_ARTIST_ALBUM",
                targetType = "album",
                targetId = docRef.id,
                summary = "Đăng album '${title.trim()}' chờ duyệt",
                details = mapOf("artist_id" to cleanArtistId, "song_count" to cleanSongIds.size)
            )
            playlistSyncCoordinator.notifyLibraryRefreshNeeded()
            docRef.id
        }
    }

    suspend fun updateArtistAlbum(
        albumId: String,
        title: String,
        coverUrl: String,
        songIds: List<String>? = null
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val cleanAlbumId = albumId.trim()
            require(cleanAlbumId.isNotBlank()) { appLocaleManager.getString(R.string.gov_err_album_id_required) }
            val freshUser = accessControlManager.requireFresh(AppPermission.MANAGE_OWN_ARTIST_CONTENT)
                ?: error(appLocaleManager.getString(R.string.gov_err_not_signed_in))

            val albumSnap = firestore.collection("albums").document(cleanAlbumId).get().await()
            val album = albumSnap.toAlbumSafe() ?: error(appLocaleManager.getString(R.string.gov_err_submission_not_found))
            when (val check = PermissionChecker.checkArtistCanSubmitOrEditContent(
                user = freshUser,
                artistId = album.artistId,
                submittedByUid = album.submittedByUid,
                isEdit = true
            )) {
                is ntu.ntth.grandsoniq.core.auth.PermissionCheckResult.Denied -> throw PermissionDeniedException(check)
                ntu.ntth.grandsoniq.core.auth.PermissionCheckResult.Allowed -> Unit
            }

            val cleanSongIds = songIds?.map { it.trim() }?.filter { it.isNotBlank() }?.distinct()
            val selectedSongs = if (cleanSongIds != null) resolveSongsByIds(cleanSongIds) else emptyList()
            val resolvedCoverUrl = coverUrl.trim().ifBlank {
                selectedSongs.firstOrNull { it.coverUrl.isNotBlank() }?.coverUrl.orEmpty()
            }

            val payload = JSONObject().apply {
                put("albumId", cleanAlbumId)
                if (title.isNotBlank()) put("title", title.trim())
                put("coverUrl", resolvedCoverUrl)
                if (cleanSongIds != null) {
                    put("songIds", JSONArray(cleanSongIds))
                }
            }
            when (val res = callCloudFunctionOrCheckNotDeployed("updateArtistAlbum", payload)) {
                is CloudCallOutcome.Success -> {
                    playlistSyncCoordinator.notifyLibraryRefreshNeeded()
                    return@runCatching
                }
                is CloudCallOutcome.ServerRejected -> throw IllegalStateException(res.message)
                CloudCallOutcome.NotDeployed -> Unit
            }

            val isAdmin = PermissionChecker.hasAdminRole(freshUser, AdminRole.ADMIN)
            val now = Timestamp.now()
            val updates = mutableMapOf<String, Any?>(
                "cover_url" to resolvedCoverUrl.ifBlank { null },
                "updated_at" to now
            )
            if (title.isNotBlank()) {
                updates["title"] = title.trim()
                updates["title_lowercase"] = title.trim().lowercase()
            }
            if (album.moderationStatus == ModerationStatus.REJECTED) {
                updates["moderation_status"] = ModerationStatus.PENDING.key
                updates["review_note"] = null
            }
            if (cleanSongIds != null) {
                updates["song_ids"] = cleanSongIds
                val removedSongIds = album.songIds.map { it.trim() }
                    .filter { it.isNotBlank() && it !in cleanSongIds }
                    .distinct()
                val removedSongs = resolveSongsByIds(removedSongIds)
                firestore.runBatch { batch ->
                    batch.update(firestore.collection("albums").document(cleanAlbumId), updates)
                    selectedSongs.forEachIndexed { idx, song ->
                        val canTouch = isAdmin ||
                            song.artistId == album.artistId ||
                            song.submittedByUid == freshUser.uid ||
                            song.artistId in freshUser.managedArtistIds
                        if (canTouch) {
                            batch.update(
                                firestore.collection("songs").document(song.id),
                                mapOf(
                                    "album_id" to cleanAlbumId,
                                    "track_number" to idx + 1,
                                    "updated_at" to now
                                )
                            )
                        }
                    }
                    removedSongs.forEach { song ->
                        val canTouch = isAdmin ||
                            song.artistId == album.artistId ||
                            song.submittedByUid == freshUser.uid ||
                            song.artistId in freshUser.managedArtistIds
                        if (canTouch && song.albumId == cleanAlbumId) {
                            batch.update(
                                firestore.collection("songs").document(song.id),
                                mapOf(
                                    "album_id" to "",
                                    "track_number" to 0,
                                    "updated_at" to now
                                )
                            )
                        }
                    }
                }.await()
            } else {
                firestore.collection("albums").document(cleanAlbumId).update(updates).await()
            }
            recordAuditLog(
                actor = freshUser,
                action = "UPDATE_ARTIST_ALBUM",
                targetType = "album",
                targetId = cleanAlbumId,
                summary = "Cập nhật album '${title.trim().ifBlank { album.title }}'"
            )
            playlistSyncCoordinator.notifyLibraryRefreshNeeded()
            Unit
        }
    }

    /**
     * Artist toàn quyền xóa bài hát thuộc sở hữu của chính mình (hoặc do chính tài khoản gửi lên).
     */
    suspend fun deleteArtistSong(songId: String): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val cleanId = songId.trim()
            require(cleanId.isNotBlank()) { appLocaleManager.getString(R.string.gov_err_submission_not_found) }
            val freshUser = accessControlManager.requireFresh(AppPermission.MANAGE_OWN_ARTIST_CONTENT)
                ?: error(appLocaleManager.getString(R.string.gov_err_not_signed_in))

            val songSnap = firestore.collection("songs").document(cleanId).get().await()
            val song = songSnap.toSongSafe()
                ?: error(appLocaleManager.getString(R.string.gov_err_submission_not_found))
            when (val check = PermissionChecker.checkArtistCanSubmitOrEditContent(
                user = freshUser,
                artistId = song.artistId,
                submittedByUid = song.submittedByUid,
                isEdit = true
            )) {
                is ntu.ntth.grandsoniq.core.auth.PermissionCheckResult.Denied -> throw PermissionDeniedException(check)
                ntu.ntth.grandsoniq.core.auth.PermissionCheckResult.Allowed -> Unit
            }

            val payload = JSONObject().apply { put("songId", cleanId) }
            when (val res = callCloudFunctionOrCheckNotDeployed("deleteArtistSong", payload)) {
                is CloudCallOutcome.Success -> {
                    playlistSyncCoordinator.notifyLibraryRefreshNeeded()
                    return@runCatching
                }
                is CloudCallOutcome.ServerRejected -> throw IllegalStateException(res.message)
                CloudCallOutcome.NotDeployed -> Unit
            }

            val artistLinks = runCatching {
                firestore.collection("song_artists")
                    .whereEqualTo("song_id", cleanId)
                    .get()
                    .await()
                    .documents
            }.getOrDefault(emptyList())

            val albumRefsToClean = runCatching {
                firestore.collection("albums")
                    .whereArrayContains("song_ids", cleanId)
                    .get()
                    .await()
                    .documents
                    .filter { doc ->
                        val ownerArtist = doc.getString("artist_id").orEmpty()
                        val submitter = doc.getString("submitted_by_uid").orEmpty()
                        PermissionChecker.hasAdminRole(freshUser, AdminRole.ADMIN) ||
                            ownerArtist in freshUser.managedArtistIds ||
                            submitter == freshUser.uid
                    }
                    .map { it.reference }
            }.getOrDefault(emptyList())

            val now = Timestamp.now()
            firestore.runBatch { batch ->
                batch.delete(firestore.collection("songs").document(cleanId))
                batch.delete(firestore.collection("song_audio_tiers").document(cleanId))
                artistLinks.forEach { batch.delete(it.reference) }
                albumRefsToClean.forEach { albumRef ->
                    batch.update(
                        albumRef,
                        mapOf(
                            "song_ids" to FieldValue.arrayRemove(cleanId),
                            "updated_at" to now
                        )
                    )
                }
            }.await()

            runCatching {
                val playlistLinks = firestore.collection("playlist_songs")
                    .whereEqualTo("song_id", cleanId)
                    .get()
                    .await()
                    .documents
                if (playlistLinks.isNotEmpty()) {
                    firestore.runBatch { batch ->
                        playlistLinks.forEach { batch.delete(it.reference) }
                    }.await()
                }
            }

            recordAuditLog(
                actor = freshUser,
                action = "ARTIST_DELETE_SONG",
                targetType = "song",
                targetId = cleanId,
                summary = "Nghệ sĩ xóa bài hát '${song.title.ifBlank { cleanId }}'"
            )
            playlistSyncCoordinator.notifyLibraryRefreshNeeded()
            Unit
        }
    }

    // endregion

    // region Publisher Operations

    suspend fun loadMyPublishers(): Result<List<Publisher>> = withContext(Dispatchers.IO) {
        runCatching {
            val user = accessControlManager.requireFresh(AppPermission.VIEW_OWN_PUBLISHER_ANALYTICS)
            val uid = user?.uid ?: auth.currentUser?.uid ?: error(appLocaleManager.getString(R.string.gov_err_not_signed_in))
            val isAdmin = PermissionChecker.hasAdminRole(user, AdminRole.ADMIN)
            val snap = if (isAdmin) {
                firestore.collection("publishers").limit(30).get().await()
            } else {
                firestore.collection("publishers")
                    .whereEqualTo("representative_uid", uid)
                    .get()
                    .await()
            }
            snap.documents.mapNotNull { it.toPublisherSafe() }
        }
    }

    suspend fun updatePublisherProfile(
        publisherId: String,
        name: String,
        logoUrl: String? = null
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val cleanName = name.trim()
            require(publisherId.isNotBlank()) { appLocaleManager.getString(R.string.gov_err_missing_pub_id) }
            require(cleanName.isNotBlank()) { appLocaleManager.getString(R.string.gov_err_empty_pub_name) }
            val actor = accessControlManager.requireFresh(
                permission = AppPermission.MANAGE_OWN_PUBLISHER_PROFILE,
                targetPublisherId = publisherId
            ) ?: error(appLocaleManager.getString(R.string.gov_err_not_signed_in))

            val existingPublisher = firestore.collection("publishers")
                .document(publisherId)
                .get()
                .await()
                .toPublisherSafe()
            val oldName = existingPublisher?.name.orEmpty().trim()
            val repUid = existingPublisher?.representativeUid.orEmpty().trim()

            val payload = JSONObject().apply {
                put("publisherId", publisherId)
                put("name", cleanName)
                if (logoUrl != null) put("logoUrl", logoUrl.trim())
            }
            when (val res = callCloudFunctionOrCheckNotDeployed("updatePublisherProfile", payload)) {
                is CloudCallOutcome.Success -> {
                    if (repUid == auth.currentUser?.uid) {
                        syncFirebaseAuthProfile(cleanName, logoUrl)
                    }
                    catalogHydrator?.invalidate(publisherId = publisherId)
                    accessControlManager.fetchFreshUser(includeAdminMetadata = true)
                    playlistSyncCoordinator.notifyLibraryRefreshNeeded()
                    return@runCatching
                }
                is CloudCallOutcome.ServerRejected -> throw IllegalStateException(res.message)
                CloudCallOutcome.NotDeployed -> Unit
            }

            val now = Timestamp.now()
            val updates = mutableMapOf<String, Any?>("name" to cleanName)
            if (logoUrl != null) {
                updates["logo_url"] = logoUrl.trim().ifBlank { null }
            }
            firestore.collection("publishers").document(publisherId).update(updates).await()

            val linkedArtists = buildList {
                val byPublisher = runCatching {
                    firestore.collection("artists")
                        .whereEqualTo("publisher_id", publisherId)
                        .get()
                        .await()
                        .documents
                        .mapNotNull { it.toArtistSafe() }
                }.getOrDefault(emptyList())
                addAll(byPublisher)
                if (byPublisher.isEmpty() && oldName.isNotBlank() && repUid.isNotBlank()) {
                    val byOwner = runCatching {
                        firestore.collection("artists")
                            .whereEqualTo("owner_uid", repUid)
                            .get()
                            .await()
                            .documents
                            .mapNotNull { it.toArtistSafe() }
                    }.getOrDefault(emptyList())
                    ArtistSearchMatcher.findExactMatch(oldName, byOwner)?.let(::add)
                }
            }.distinctBy { it.id }

            val linkedArtistIds = linkedArtists.map { it.id }.toSet()
            val oldAutoBio = if (oldName.isNotBlank()) {
                appLocaleManager.getString(R.string.gov_pub_auto_artist_bio, oldName)
            } else {
                ""
            }
            linkedArtists.forEach { artist ->
                val artistUpdates = mutableMapOf<String, Any?>(
                    "name" to cleanName,
                    "name_lowercase" to cleanName.lowercase(),
                    "publisher_id" to publisherId,
                    "updated_at" to now
                )
                if (artist.bio.isBlank() || (oldAutoBio.isNotBlank() && artist.bio == oldAutoBio)) {
                    artistUpdates["bio"] = appLocaleManager.getString(R.string.gov_pub_auto_artist_bio, cleanName)
                }
                if (logoUrl != null) {
                    val cleanLogo = logoUrl.trim().ifBlank { null }
                    artistUpdates["avatar_url"] = cleanLogo
                }
                runCatching {
                    firestore.collection("artists")
                        .document(artist.id)
                        .update(FirestoreSchemaGuard.assertSnakeCasePayload(artistUpdates, "artists/${artist.id}"))
                        .await()
                }
            }

            if (linkedArtistIds.isNotEmpty()) {
                val pubSongs = runCatching {
                    firestore.collection("songs")
                        .whereEqualTo("publisher_id", publisherId)
                        .get()
                        .await()
                        .documents
                        .mapNotNull { it.toSongSafe() }
                }.getOrDefault(emptyList())
                pubSongs.filter { it.artistId in linkedArtistIds && it.resolvedArtistIds().size <= 1 }
                    .forEach { song ->
                        runCatching {
                            firestore.collection("songs")
                                .document(song.id)
                                .update(mapOf("artist_name" to cleanName, "updated_at" to now))
                                .await()
                        }
                    }

                val pubAlbums = runCatching {
                    firestore.collection("albums")
                        .whereEqualTo("publisher_id", publisherId)
                        .get()
                        .await()
                        .documents
                        .mapNotNull { it.toAlbumSafe() }
                }.getOrDefault(emptyList())
                pubAlbums.filter { it.artistId in linkedArtistIds }
                    .forEach { album ->
                        runCatching {
                            firestore.collection("albums")
                                .document(album.id)
                                .update(mapOf("artist_name" to cleanName, "updated_at" to now))
                                .await()
                        }
                    }
            }

            if (repUid.isNotBlank()) {
                val cleanLogo = logoUrl?.trim()?.ifBlank { null }
                val repDoc = runCatching {
                    firestore.collection("users").document(repUid).get().await().toUserSafe()
                }.getOrNull()
                val oldRepName = repDoc?.displayName.orEmpty().trim()
                val shouldSyncUserDisplay = repUid == actor.uid ||
                    oldRepName.isBlank() ||
                    (oldName.isNotBlank() && normalizeDuplicateKey(oldRepName) == normalizeDuplicateKey(oldName))
                val repUserUpdates = buildMap<String, Any?> {
                    if (shouldSyncUserDisplay) put("display_name", cleanName)
                    if (cleanLogo != null) put("avatar_url", cleanLogo)
                    if (shouldSyncUserDisplay || cleanLogo != null) put("updated_at", now)
                }
                if (repUserUpdates.isNotEmpty()) {
                    runCatching {
                        firestore.collection("users")
                            .document(repUid)
                            .update(
                                FirestoreSchemaGuard.assertSnakeCasePayload(
                                    repUserUpdates,
                                    "users/$repUid"
                                )
                            )
                            .await()
                    }
                    if (repUid == auth.currentUser?.uid) {
                        syncFirebaseAuthProfile(
                            displayName = cleanName.takeIf { shouldSyncUserDisplay },
                            avatarUrl = cleanLogo
                        )
                    }
                }
            }

            recordAuditLog(
                actor = actor,
                action = "UPDATE_PUBLISHER_PROFILE",
                targetType = "publisher",
                targetId = publisherId,
                summary = "Đổi tên Nhà phát hành '$oldName' -> '$cleanName'"
            )
            catalogHydrator?.invalidate(publisherId = publisherId)
            accessControlManager.fetchFreshUser(includeAdminMetadata = true)
            playlistSyncCoordinator.notifyLibraryRefreshNeeded()
            Unit
        }
    }

    private suspend fun syncFirebaseAuthDisplayName(displayName: String) {
        syncFirebaseAuthProfile(displayName = displayName, avatarUrl = null)
    }

    private suspend fun syncFirebaseAuthProfile(displayName: String?, avatarUrl: String?) {
        val current = auth.currentUser ?: return
        runCatching {
            val req = UserProfileChangeRequest.Builder().apply {
                displayName?.takeIf { it.isNotBlank() }?.let { setDisplayName(it) }
                avatarUrl?.takeIf { it.isNotBlank() }?.let { setPhotoUri(Uri.parse(it)) }
            }.build()
            current.updateProfile(req).await()
        }
    }

    private fun normalizeDuplicateKey(value: String): String =
        normalizeSongDuplicateKey(value)

    private suspend fun findExistingArtistForPublisher(
        publisher: Publisher,
        preferredArtistId: String,
        preferredArtistName: String = ""
    ): Artist? {
        val cleanId = preferredArtistId.trim()
        if (cleanId.isNotBlank()) {
            val existingById = firestore.collection("artists").document(cleanId).get().await().toArtistSafe()
            if (existingById != null) return existingById
        }
        val targetName = preferredArtistName.trim().ifBlank { publisher.name.trim() }
            .ifBlank { "GrandSoniq Artist" }
        val isPublisherIdentityArtist = preferredArtistName.isBlank()
        if (isPublisherIdentityArtist) {
            val byPublisher = runCatching {
                firestore.collection("artists")
                    .whereEqualTo("publisher_id", publisher.id)
                    .limit(30)
                    .get()
                    .await()
                    .documents
                    .mapNotNull { it.toArtistSafe() }
            }.getOrDefault(emptyList())
            ArtistSearchMatcher.findExactMatch(targetName, byPublisher)?.let { return it }
        }
        val exactByLower = runCatching {
            firestore.collection("artists")
                .whereEqualTo("name_lowercase", targetName.lowercase())
                .limit(1)
                .get()
                .await()
                .documents
                .firstNotNullOfOrNull { it.toArtistSafe() }
        }.getOrNull()
        if (exactByLower != null) return exactByLower

        val recentArtists = runCatching {
            firestore.collection("artists").limit(150).get().await().documents.mapNotNull { it.toArtistSafe() }
        }.getOrDefault(emptyList())
        return ArtistSearchMatcher.findExactMatch(targetName, recentArtists)
    }

    /**
     * Chỉ chặn trùng bài hát khi trùng CẢ tên bài hát VÀ nghệ sĩ (còn trùng tên bài nhưng khác nghệ sĩ vẫn cho phép).
     */
    private suspend fun assertNoDuplicateSong(
        title: String,
        targetArtistIds: List<String>,
        targetArtistName: String
    ) {
        val cleanTitle = title.trim()
        val normalizedTitle = normalizeDuplicateKey(cleanTitle)
        if (normalizedTitle.isBlank()) return

        val cleanTargetIds = targetArtistIds.map { it.trim() }.filter { it.isNotBlank() }.distinct()
        val primaryTargetId = cleanTargetIds.firstOrNull().orEmpty()

        val byTitleDocs = runCatching {
            firestore.collection("songs")
                .whereEqualTo("moderation_status", ModerationStatus.APPROVED.key)
                .whereEqualTo("title_lowercase", cleanTitle.lowercase())
                .limit(30)
                .get()
                .await()
                .documents
                .mapNotNull { it.toSongSafe() }
        }.getOrDefault(emptyList())

        val byArtistDocs = if (primaryTargetId.isNotBlank()) {
            runCatching {
                firestore.collection("songs")
                    .whereEqualTo("artist_id", primaryTargetId)
                    .limit(100)
                    .get()
                    .await()
                    .documents
                    .mapNotNull { it.toSongSafe() }
            }.getOrDefault(emptyList())
        } else {
            emptyList()
        }

        val candidates = (byTitleDocs + byArtistDocs).distinctBy { it.id }
        val duplicate = candidates.firstOrNull { existing ->
            isDuplicateSongMatch(
                existing = existing,
                title = cleanTitle,
                targetArtistIds = cleanTargetIds,
                targetArtistName = targetArtistName
            )
        }

        if (duplicate != null) {
            val displayArtist = targetArtistName.ifBlank { duplicate.artistName }.ifBlank { "-" }
            throw IllegalStateException(
                appLocaleManager.getString(
                    R.string.gov_err_duplicate_song_artist,
                    cleanTitle,
                    displayArtist
                )
            )
        }
    }

    suspend fun ensurePublisherArtistProfile(
        publisherId: String,
        customArtistName: String = "",
        fallbackCoverUrl: String = ""
    ): Result<Artist> = withContext(Dispatchers.IO) {
        runCatching {
            val cleanPubId = publisherId.trim()
            require(cleanPubId.isNotBlank()) { appLocaleManager.getString(R.string.gov_err_select_pub) }
            val freshUser = accessControlManager.requireFresh(
                permission = AppPermission.SUBMIT_PUBLISHER_CONTENT,
                targetPublisherId = cleanPubId
            ) ?: error(appLocaleManager.getString(R.string.gov_err_not_signed_in))
            val publisher = firestore.collection("publishers")
                .document(cleanPubId)
                .get()
                .await()
                .toPublisherSafe()
            when (val submitCheck = PermissionChecker.checkPublisherCanSubmitContent(freshUser, publisher)) {
                is ntu.ntth.grandsoniq.core.auth.PermissionCheckResult.Denied ->
                    throw PermissionDeniedException(submitCheck)
                ntu.ntth.grandsoniq.core.auth.PermissionCheckResult.Allowed -> Unit
            }
            val created = resolveOrCreateArtistForPublisher(
                publisher = requireNotNull(publisher),
                actorUid = freshUser.uid,
                preferredArtistId = "",
                preferredArtistName = customArtistName,
                fallbackCoverUrl = fallbackCoverUrl
            )
            catalogHydrator?.invalidate(artistId = created.id)
            created
        }
    }

    suspend fun ensureArtistCollaboratorProfile(
        customArtistName: String
    ): Result<Artist> = withContext(Dispatchers.IO) {
        runCatching {
            val cleanName = customArtistName.trim()
            require(cleanName.isNotBlank()) { appLocaleManager.getString(R.string.gov_err_artist_id_required) }
            val freshUser = accessControlManager.requireFresh(AppPermission.SUBMIT_ARTIST_CONTENT)
                ?: error(appLocaleManager.getString(R.string.gov_err_not_signed_in))
            val created = resolveOrCreateArtistsByNames(
                names = listOf(cleanName),
                actorUid = freshUser.uid,
                publisherId = ""
            ).first()
            catalogHydrator?.invalidate(artistId = created.id)
            playlistSyncCoordinator.notifyLibraryRefreshNeeded()
            created
        }
    }

    /** Tự động tạo hồ sơ nghệ sĩ còn thiếu theo tên với `avatar_url = null`, `cover_url = null`, `is_verified = false`. */
    private suspend fun resolveOrCreateArtistsByNames(
        names: List<String>,
        actorUid: String,
        publisherId: String
    ): List<Artist> {
        val cleanNames = names.map { it.trim() }.filter { it.isNotBlank() }.distinctBy { it.lowercase() }
        if (cleanNames.isEmpty()) return emptyList()
        val recentArtists = runCatching {
            firestore.collection("artists").limit(150).get().await().documents.mapNotNull { it.toArtistSafe() }
        }.getOrDefault(emptyList())
        val result = mutableListOf<Artist>()
        for (targetName in cleanNames) {
            val exact = ArtistSearchMatcher.findExactMatch(targetName, recentArtists) ?: runCatching {
                firestore.collection("artists")
                    .whereEqualTo("name_lowercase", targetName.lowercase())
                    .limit(1)
                    .get()
                    .await()
                    .documents
                    .firstNotNullOfOrNull { it.toArtistSafe() }
            }.getOrNull()
            if (exact != null) {
                result += exact
                continue
            }
            val docRef = firestore.collection("artists").document()
            val now = Timestamp.now()
            val payload = FirestoreSchemaGuard.assertSnakeCasePayload(
                hashMapOf<String, Any?>(
                    "id" to docRef.id,
                    "name" to targetName,
                    "name_lowercase" to targetName.lowercase(),
                    "bio" to "",
                    "avatar_url" to null,
                    "cover_url" to null,
                    "is_verified" to false,
                    "follower_count" to 0L,
                    "owner_uid" to "",
                    "publisher_id" to publisherId,
                    "created_at" to now,
                    "updated_at" to now
                ),
                "artists/${docRef.id}"
            )
            docRef.set(payload).await()
            result += Artist(
                id = docRef.id,
                name = targetName,
                nameLowercase = targetName.lowercase(),
                avatarUrl = "",
                coverUrl = "",
                bio = "",
                followerCount = 0L,
                isVerified = false,
                ownerUid = ""
            )
        }
        return result
    }

    private suspend fun resolveOrCreateArtistForPublisher(
        publisher: Publisher,
        actorUid: String,
        preferredArtistId: String,
        preferredArtistName: String = "",
        fallbackCoverUrl: String = ""
    ): Artist {
        val cleanId = preferredArtistId.trim()
        if (cleanId.isNotBlank()) {
            val existingById = firestore.collection("artists").document(cleanId).get().await().toArtistSafe()
            if (existingById != null) return existingById
        }

        val targetName = preferredArtistName.trim().ifBlank { publisher.name.trim() }
            .ifBlank { "GrandSoniq Artist" }
        val isPublisherIdentityArtist = preferredArtistName.isBlank()

        if (isPublisherIdentityArtist) {
            val byPublisher = runCatching {
                firestore.collection("artists")
                    .whereEqualTo("publisher_id", publisher.id)
                    .limit(30)
                    .get()
                    .await()
                    .documents
                    .mapNotNull { it.toArtistSafe() }
            }.getOrDefault(emptyList())
            ArtistSearchMatcher.findExactMatch(targetName, byPublisher)?.let { return it }
        }

        val exactByLower = runCatching {
            firestore.collection("artists")
                .whereEqualTo("name_lowercase", targetName.lowercase())
                .limit(1)
                .get()
                .await()
                .documents
                .firstNotNullOfOrNull { it.toArtistSafe() }
        }.getOrNull()
        if (exactByLower != null) return exactByLower

        val recentArtists = runCatching {
            firestore.collection("artists").limit(150).get().await().documents.mapNotNull { it.toArtistSafe() }
        }.getOrDefault(emptyList())
        ArtistSearchMatcher.findExactMatch(targetName, recentArtists)?.let { return it }

        val docRef = firestore.collection("artists").document()
        val now = Timestamp.now()
        val ownerUid = if (isPublisherIdentityArtist) actorUid.trim() else ""
        val bio = if (isPublisherIdentityArtist) {
            appLocaleManager.getString(R.string.gov_pub_auto_artist_bio, targetName)
        } else {
            ""
        }
        val payload = FirestoreSchemaGuard.assertSnakeCasePayload(
            hashMapOf<String, Any?>(
                "id" to docRef.id,
                "name" to targetName,
                "name_lowercase" to targetName.lowercase(),
                "bio" to bio,
                "avatar_url" to null,
                "cover_url" to null,
                "is_verified" to false,
                "follower_count" to 0L,
                "owner_uid" to ownerUid,
                "publisher_id" to publisher.id,
                "created_at" to now,
                "updated_at" to now
            ),
            "artists/${docRef.id}"
        )
        docRef.set(payload).await()
        return Artist(
            id = docRef.id,
            name = targetName,
            nameLowercase = targetName.lowercase(),
            avatarUrl = "",
            coverUrl = "",
            bio = bio,
            followerCount = 0L,
            isVerified = false,
            ownerUid = ownerUid
        )
    }

    suspend fun submitSongForReview(
        publisherId: String,
        artistId: String,
        title: String,
        genreId: String,
        audioUrl: String,
        coverUrl: String,
        isPremium: Boolean = false,
        durationMs: Long = 210_000L,
        participatingArtistIds: List<String> = emptyList(),
        customArtistName: String = "",
        lyrics: String = "",
        audioTiers: AudioTierUploadInput = AudioTierUploadInput(),
        shortVideoUrl: String = "",
        artistCredits: List<SongArtistCredit> = emptyList(),
        additionalArtistNames: List<String> = emptyList()
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            require(title.isNotBlank()) { appLocaleManager.getString(R.string.gov_err_empty_song_title) }
            require(publisherId.isNotBlank()) { appLocaleManager.getString(R.string.gov_err_select_pub) }
            val resolvedTiers = resolveAudioTierUploadInput(audioUrl, audioTiers)
            require(resolvedTiers.hasAnyUrl) { appLocaleManager.getString(R.string.gov_err_missing_audio_file) }

            val freshUser = accessControlManager.requireFresh(
                permission = AppPermission.SUBMIT_PUBLISHER_CONTENT,
                targetPublisherId = publisherId
            ) ?: error(appLocaleManager.getString(R.string.gov_err_not_signed_in))
            val publisher = firestore.collection("publishers")
                .document(publisherId)
                .get()
                .await()
                .toPublisherSafe()
            when (val submitCheck = PermissionChecker.checkPublisherCanSubmitContent(freshUser, publisher)) {
                is ntu.ntth.grandsoniq.core.auth.PermissionCheckResult.Denied ->
                    throw PermissionDeniedException(submitCheck)
                ntu.ntth.grandsoniq.core.auth.PermissionCheckResult.Allowed -> Unit
            }

            val uid = freshUser.uid
            val cleanGenreId = genreId.trim().lowercase().ifBlank { "vpop" }
            val cleanShortVideoUrl = shortVideoUrl.trim()
            val autoExtraArtists = resolveOrCreateArtistsByNames(
                names = additionalArtistNames,
                actorUid = uid,
                publisherId = publisherId
            )
            val seedCredits = normalizeArtistCreditsForSave(
                primaryArtistId = artistId.trim(),
                explicitArtistIds = (participatingArtistIds + autoExtraArtists.map { it.id }).distinct(),
                rawCredits = artistCredits
            )
            val explicitArtistIds = seedCredits.map { it.artistId }
            val cleanDurationMs = durationMs.takeIf { it > 0L } ?: 210_000L

            val payload = JSONObject().apply {
                put("publisherId", publisherId)
                put("artistId", explicitArtistIds.firstOrNull().orEmpty())
                put("artistIds", JSONArray(explicitArtistIds))
                if (seedCredits.isNotEmpty()) put("artistCredits", artistCreditsToJsonArray(seedCredits))
                put("customArtistName", customArtistName.trim())
                put("title", title.trim())
                put("genreId", cleanGenreId)
                put("audioUrl", resolvedTiers.primaryFallbackUrl())
                if (resolvedTiers.normalUrl.isNotBlank()) put("normalAudioUrl", resolvedTiers.normalUrl)
                if (resolvedTiers.highUrl.isNotBlank()) put("highAudioUrl", resolvedTiers.highUrl)
                if (resolvedTiers.losslessUrl.isNotBlank()) put("losslessAudioUrl", resolvedTiers.losslessUrl)
                put("coverUrl", coverUrl.trim())
                if (cleanShortVideoUrl.isNotBlank()) put("shortVideoUrl", cleanShortVideoUrl)
                put("lyrics", lyrics)
                put("isPremium", isPremium)
                put("durationMs", cleanDurationMs)
            }
            when (val res = callCloudFunctionOrCheckNotDeployed("submitPublisherSong", payload)) {
                is CloudCallOutcome.Success -> {
                    val id = res.data.optString("songId")
                    if (id.isNotBlank()) {
                        catalogHydrator?.invalidate(songId = id)
                        playlistSyncCoordinator.notifyLibraryRefreshNeeded()
                        return@runCatching id
                    }
                }
                is CloudCallOutcome.ServerRejected -> throw IllegalStateException(res.message)
                CloudCallOutcome.NotDeployed -> Unit
            }

            val pub = requireNotNull(publisher)
            val preResolvedArtist = if (explicitArtistIds.isEmpty() || customArtistName.isNotBlank()) {
                findExistingArtistForPublisher(
                    publisher = pub,
                    preferredArtistId = if (customArtistName.isBlank()) explicitArtistIds.firstOrNull().orEmpty() else "",
                    preferredArtistName = customArtistName
                )
            } else {
                null
            }
            val candidateArtistIds = buildList {
                preResolvedArtist?.id?.takeIf { it.isNotBlank() }?.let(::add)
                addAll(explicitArtistIds)
            }.distinct()
            val preNamesById = resolveArtistNamesByIds(candidateArtistIds)
            val candidateArtistName = if (candidateArtistIds.isNotEmpty()) {
                candidateArtistIds.mapNotNull { aid ->
                    preNamesById[aid]?.takeIf(String::isNotBlank)
                        ?: preResolvedArtist?.takeIf { it.id == aid }?.name
                }.joinToString(", ")
            } else {
                customArtistName.trim().ifBlank { pub.name.trim() }
            }
            assertNoDuplicateSong(
                title = title.trim(),
                targetArtistIds = candidateArtistIds,
                targetArtistName = candidateArtistName
            )

            val resolvedPrimaryArtist = preResolvedArtist ?: if (explicitArtistIds.isEmpty() || customArtistName.isNotBlank()) {
                resolveOrCreateArtistForPublisher(
                    publisher = pub,
                    actorUid = uid,
                    preferredArtistId = if (customArtistName.isBlank()) explicitArtistIds.firstOrNull().orEmpty() else "",
                    preferredArtistName = customArtistName,
                    fallbackCoverUrl = coverUrl
                )
            } else {
                null
            }
            val finalCredits = normalizeArtistCreditsForSave(
                primaryArtistId = resolvedPrimaryArtist?.id.orEmpty(),
                explicitArtistIds = explicitArtistIds,
                rawCredits = seedCredits
            )
            val allArtistIds = finalCredits.map { it.artistId }
            val primaryArtistId = finalCredits.firstOrNull { it.role == SongArtistRole.MAIN }?.artistId
                ?: allArtistIds.firstOrNull().orEmpty()

            val namesById = resolveArtistNamesByIds(allArtistIds)
            val autoNamesById = autoExtraArtists.associate { it.id to it.name }
            val displayCredits = finalCredits.filter { it.role.isPerforming }.ifEmpty { finalCredits }
            val artistName = displayCredits.mapNotNull { credit ->
                namesById[credit.artistId]?.takeIf(String::isNotBlank)
                    ?: autoNamesById[credit.artistId]?.takeIf(String::isNotBlank)
                    ?: resolvedPrimaryArtist?.takeIf { it.id == credit.artistId }?.name
            }.joinToString(", ")
            val resolvedCoverUrl = coverUrl.trim().ifBlank {
                resolvedPrimaryArtist?.avatarUrl?.trim()?.ifBlank { resolvedPrimaryArtist.coverUrl.trim() }.orEmpty()
                    .ifBlank { resolveArtistCoverUrl(allArtistIds) }
            }
            val docRef = firestore.collection("songs").document()
            val songId = docRef.id
            val now = Timestamp.now()

            try {
                firestore.runBatch { batch ->
                    batch.set(
                        docRef,
                        hashMapOf(
                            "id" to songId,
                            "title" to title.trim(),
                            "title_lowercase" to title.trim().lowercase(),
                            "artist_id" to primaryArtistId,
                            "artist_ids" to allArtistIds,
                            "artist_name" to artistName,
                            "genre_id" to cleanGenreId,
                            "album_id" to null,
                            "track_number" to 0,
                            "publisher_id" to publisherId,
                            "cover_url" to resolvedCoverUrl.ifBlank { null },
                            "short_video_url" to cleanShortVideoUrl.ifBlank { null },
                            "duration_ms" to cleanDurationMs,
                            "play_count" to 0L,
                            "lyrics" to lyrics,
                            "is_premium" to isPremium,
                            "moderation_status" to ModerationStatus.PENDING.key,
                            "submitted_by_uid" to uid,
                            "reviewed_by" to null,
                            "reviewed_at" to null,
                            "review_note" to null,
                            "created_at" to now
                        )
                    )
                    finalCredits.forEachIndexed { idx, credit ->
                        batch.set(
                            firestore.collection("song_artists").document("${songId}__${credit.artistId}"),
                            mapOf(
                                "song_id" to songId,
                                "artist_id" to credit.artistId,
                                "role" to credit.role.key,
                                "position" to idx + 1
                            )
                        )
                    }
                    if (resolvedTiers.hasAnyUrl) {
                        batch.set(
                            firestore.collection("song_audio_tiers").document(songId),
                            mapOf(
                                "song_id" to songId,
                                "normal_url" to resolvedTiers.normalUrl.ifBlank { null },
                                "high_url" to resolvedTiers.highUrl.ifBlank { null },
                                "lossless_url" to resolvedTiers.losslessUrl.ifBlank { null },
                                "updated_at" to now
                            )
                        )
                    }
                }.await()
            } catch (error: FirebaseFirestoreException) {
                if (error.code == FirebaseFirestoreException.Code.PERMISSION_DENIED) {
                    throw IllegalStateException(
                        appLocaleManager.getString(R.string.gov_err_permission_submit_song),
                        error
                    )
                }
                throw error
            }
            catalogHydrator?.invalidate(songId = songId)
            playlistSyncCoordinator.notifyLibraryRefreshNeeded()
            songId
        }
    }

    suspend fun submitAlbumForReview(
        publisherId: String,
        artistId: String,
        title: String,
        coverUrl: String,
        songIds: List<String> = emptyList(),
        customArtistName: String = ""
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            require(title.isNotBlank()) { appLocaleManager.getString(R.string.gov_err_empty_album_title) }
            require(publisherId.isNotBlank()) { appLocaleManager.getString(R.string.gov_err_select_pub) }

            val freshUser = accessControlManager.requireFresh(
                permission = AppPermission.SUBMIT_PUBLISHER_CONTENT,
                targetPublisherId = publisherId
            ) ?: error(appLocaleManager.getString(R.string.gov_err_not_signed_in))
            val publisher = firestore.collection("publishers")
                .document(publisherId)
                .get()
                .await()
                .toPublisherSafe()
            when (val submitCheck = PermissionChecker.checkPublisherCanSubmitContent(freshUser, publisher)) {
                is ntu.ntth.grandsoniq.core.auth.PermissionCheckResult.Denied ->
                    throw PermissionDeniedException(submitCheck)
                ntu.ntth.grandsoniq.core.auth.PermissionCheckResult.Allowed -> Unit
            }

            val cleanSongIds = songIds.map { it.trim() }.filter { it.isNotBlank() }.distinct()
            val selectedSongs = resolveSongsByIds(cleanSongIds)
            val explicitArtistId = artistId.trim()
                .ifBlank { selectedSongs.firstOrNull { it.artistId.isNotBlank() }?.artistId.orEmpty() }
            val resolvedCoverUrl = coverUrl.trim()
                .ifBlank { selectedSongs.firstOrNull { it.coverUrl.isNotBlank() }?.coverUrl.orEmpty() }

            val payload = JSONObject().apply {
                put("publisherId", publisherId)
                put("artistId", explicitArtistId)
                put("customArtistName", customArtistName.trim())
                put("title", title.trim())
                put("coverUrl", resolvedCoverUrl)
                put("songIds", JSONArray(cleanSongIds))
            }
            when (val res = callCloudFunctionOrCheckNotDeployed("submitPublisherAlbum", payload)) {
                is CloudCallOutcome.Success -> {
                    val id = res.data.optString("albumId")
                    if (id.isNotBlank()) return@runCatching id
                }
                is CloudCallOutcome.ServerRejected -> throw IllegalStateException(res.message)
                CloudCallOutcome.NotDeployed -> Unit
            }

            val resolvedArtist = resolveOrCreateArtistForPublisher(
                publisher = requireNotNull(publisher),
                actorUid = freshUser.uid,
                preferredArtistId = if (customArtistName.isBlank()) explicitArtistId else "",
                preferredArtistName = customArtistName,
                fallbackCoverUrl = resolvedCoverUrl
            )
            val cleanArtistId = resolvedArtist.id
            val artistName = resolvedArtist.name
                .ifBlank { selectedSongs.firstOrNull { it.artistName.isNotBlank() }?.artistName.orEmpty() }
            val isAdmin = PermissionChecker.hasAdminRole(freshUser, AdminRole.ADMIN)
            val docRef = firestore.collection("albums").document()
            val now = Timestamp.now()
            firestore.runBatch { batch ->
                batch.set(
                    docRef,
                    hashMapOf(
                        "id" to docRef.id,
                        "title" to title.trim(),
                        "title_lowercase" to title.trim().lowercase(),
                        "artist_id" to cleanArtistId.ifBlank { null },
                        "artist_name" to artistName,
                        "publisher_id" to publisherId,
                        "cover_url" to resolvedCoverUrl.ifBlank { null },
                        "song_ids" to cleanSongIds,
                        "release_date" to now,
                        "moderation_status" to ModerationStatus.PENDING.key,
                        "submitted_by_uid" to freshUser.uid,
                        "reviewed_by" to null,
                        "reviewed_at" to null,
                        "review_note" to null,
                        "created_at" to now,
                        "updated_at" to now
                    )
                )
                selectedSongs.forEachIndexed { idx, song ->
                    if (isAdmin || song.publisherId == publisherId) {
                        batch.update(
                            firestore.collection("songs").document(song.id),
                            mapOf(
                                "album_id" to docRef.id,
                                "track_number" to idx + 1,
                                "updated_at" to now
                            )
                        )
                    }
                }
            }.await()
            playlistSyncCoordinator.notifyLibraryRefreshNeeded()
            docRef.id
        }
    }

    suspend fun updatePublisherAlbum(
        albumId: String,
        publisherId: String,
        artistId: String,
        title: String,
        coverUrl: String,
        songIds: List<String>
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val cleanAlbumId = albumId.trim()
            val cleanTitle = title.trim()
            require(cleanAlbumId.isNotBlank()) { appLocaleManager.getString(R.string.gov_err_submission_not_found) }
            require(cleanTitle.isNotBlank()) { appLocaleManager.getString(R.string.gov_err_album_title_required) }
            val actor = accessControlManager.requireFresh(AppPermission.MANAGE_PUBLISHER_CONTENT)
                ?: error(appLocaleManager.getString(R.string.gov_err_not_signed_in))
            val summary = PermissionChecker.summarize(actor)
            val isAdmin = AdminRole.ADMIN in summary.adminRoles
            if (!isAdmin && publisherId !in summary.activePublisherIds) {
                error(appLocaleManager.getString(R.string.gov_err_permission_denied))
            }
            val cleanSongIds = songIds.map { it.trim() }.filter { it.isNotBlank() }.distinct()
            val artistName = if (artistId.isNotBlank()) {
                resolveArtistNamesByIds(listOf(artistId))[artistId].orEmpty()
            } else ""
            val now = Timestamp.now()
            val albumUpdates = mutableMapOf<String, Any?>(
                "title" to cleanTitle,
                "title_lowercase" to cleanTitle.lowercase(),
                "cover_url" to coverUrl.trim().ifBlank { null },
                "song_ids" to cleanSongIds,
                "updated_at" to now
            )
            if (artistId.isNotBlank()) {
                albumUpdates["artist_id"] = artistId.trim()
                if (artistName.isNotBlank()) albumUpdates["artist_name"] = artistName
            }
            firestore.collection("albums").document(cleanAlbumId)
                .update(FirestoreSchemaGuard.assertSnakeCasePayload(albumUpdates, "albums/$cleanAlbumId"))
                .await()
            cleanSongIds.forEachIndexed { idx, sid ->
                runCatching {
                    val sSnap = firestore.collection("songs").document(sid).get().await()
                    val sPub = sSnap.getString("publisher_id").orEmpty()
                    if (isAdmin || sPub == publisherId) {
                        firestore.collection("songs").document(sid).update(
                            mapOf(
                                "album_id" to cleanAlbumId,
                                "track_number" to idx + 1,
                                "updated_at" to now
                            )
                        ).await()
                    }
                }
            }
            recordAuditLog(
                actor = actor,
                action = "UPDATE_PUBLISHER_ALBUM",
                targetType = "album",
                targetId = cleanAlbumId,
                summary = "Nhà phát hành cập nhật album '$cleanTitle'",
                details = mapOf("publisher_id" to publisherId, "song_count" to cleanSongIds.size)
            )
            playlistSyncCoordinator.notifyLibraryRefreshNeeded()
            Unit
        }
    }

    /**
     * Publisher tự xóa bài hát thuộc quyền quản lý của mình mà không cần chờ duyệt lại.
     */
    suspend fun updatePublisherSong(
        songId: String,
        title: String,
        genreId: String,
        audioUrl: String,
        coverUrl: String,
        lyrics: String = "",
        durationMs: Long? = null,
        participatingArtistIds: List<String>? = null,
        audioTiers: AudioTierUploadInput? = null,
        shortVideoUrl: String? = null,
        artistCredits: List<SongArtistCredit>? = null
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val cleanSongId = songId.trim()
            require(cleanSongId.isNotBlank()) { appLocaleManager.getString(R.string.gov_err_submission_not_found) }
            val actor = accessControlManager.requireFresh(AppPermission.MANAGE_PUBLISHER_CONTENT)
                ?: error(appLocaleManager.getString(R.string.gov_err_not_signed_in))
            val summary = PermissionChecker.summarize(actor)
            val songSnap = firestore.collection("songs").document(cleanSongId).get().await()
            val song = songSnap.toSongSafe()
                ?: error(appLocaleManager.getString(R.string.gov_err_submission_not_found))
            val pubId = song.publisherId.trim()
            val isAdmin = AdminRole.ADMIN in summary.adminRoles
            if (!isAdmin && pubId !in summary.activePublisherIds) {
                error(appLocaleManager.getString(R.string.gov_err_permission_denied))
            }
            val resolvedTiers = audioTiers ?: AudioTierUploadInput(highUrl = audioUrl.trim())
            val normalizedCredits = when {
                artistCredits != null -> normalizeArtistCreditsForSave(
                    primaryArtistId = song.artistId,
                    explicitArtistIds = participatingArtistIds.orEmpty(),
                    rawCredits = artistCredits
                )
                participatingArtistIds != null -> normalizeArtistCreditsForSave(
                    primaryArtistId = song.artistId,
                    explicitArtistIds = participatingArtistIds,
                    rawCredits = emptyList()
                )
                else -> null
            }
            val allArtistIds = normalizedCredits?.map { it.artistId }?.distinct()
                ?: participatingArtistIds?.map { it.trim() }?.filter { it.isNotBlank() }?.distinct()
            val now = Timestamp.now()
            val updates = mutableMapOf<String, Any?>(
                "cover_url" to coverUrl.trim().ifBlank { song.coverUrl.trim() }.ifBlank { null },
                "lyrics" to lyrics,
                "updated_at" to now
            )
            if (shortVideoUrl != null) {
                updates["short_video_url"] = shortVideoUrl.trim().ifBlank { null }
            }
            if (title.isNotBlank()) {
                updates["title"] = title.trim()
                updates["title_lowercase"] = title.trim().lowercase()
            }
            if (genreId.isNotBlank()) {
                updates["genre_id"] = genreId.trim().lowercase()
            }
            if (durationMs != null && durationMs > 0L) {
                updates["duration_ms"] = durationMs
            }
            if (normalizedCredits != null && allArtistIds != null && allArtistIds.isNotEmpty()) {
                val namesById = resolveArtistNamesByIds(allArtistIds)
                val displayCredits = normalizedCredits.filter { it.role.isPerforming }.ifEmpty { normalizedCredits }
                val joinedNames = displayCredits.mapNotNull { namesById[it.artistId]?.takeIf(String::isNotBlank) }.joinToString(", ")
                updates["artist_ids"] = allArtistIds
                if (joinedNames.isNotBlank()) {
                    updates["artist_name"] = joinedNames
                }
            }
            val oldArtistLinks = if (normalizedCredits != null) {
                firestore.collection("song_artists").whereEqualTo("song_id", cleanSongId).get().await().documents
            } else {
                emptyList()
            }
            firestore.runBatch { batch ->
                batch.update(
                    firestore.collection("songs").document(cleanSongId),
                    FirestoreSchemaGuard.assertSnakeCasePayload(updates, "songs/$cleanSongId")
                )
                if (normalizedCredits != null && allArtistIds != null) {
                    oldArtistLinks.forEach { link ->
                        if (link.getString("artist_id") !in allArtistIds) {
                            batch.delete(link.reference)
                        }
                    }
                    normalizedCredits.forEachIndexed { idx, credit ->
                        batch.set(
                            firestore.collection("song_artists").document("${cleanSongId}__${credit.artistId}"),
                            mapOf(
                                "song_id" to cleanSongId,
                                "artist_id" to credit.artistId,
                                "role" to credit.role.key,
                                "position" to idx + 1
                            ),
                            SetOptions.merge()
                        )
                    }
                }
                if (resolvedTiers.hasAnyUrl) {
                    val tierMap = mutableMapOf<String, Any?>(
                        "song_id" to cleanSongId,
                        "updated_at" to now
                    )
                    if (resolvedTiers.normalUrl.isNotBlank()) tierMap["normal_url"] = resolvedTiers.normalUrl
                    if (resolvedTiers.highUrl.isNotBlank()) tierMap["high_url"] = resolvedTiers.highUrl
                    if (resolvedTiers.losslessUrl.isNotBlank()) tierMap["lossless_url"] = resolvedTiers.losslessUrl
                    batch.set(
                        firestore.collection("song_audio_tiers").document(cleanSongId),
                        tierMap,
                        SetOptions.merge()
                    )
                }
            }.await()
            recordAuditLog(
                actor = actor,
                action = "UPDATE_PUBLISHER_SONG",
                targetType = "song",
                targetId = cleanSongId,
                summary = "Nhà phát hành cập nhật bài hát '${title.ifBlank { song.title }}'",
                details = mapOf("publisher_id" to pubId)
            )
            catalogHydrator?.invalidate(songId = cleanSongId)
            playlistSyncCoordinator.notifyLibraryRefreshNeeded()
            Unit
        }
    }

    suspend fun deletePublisherSong(songId: String): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val cleanId = songId.trim()
            require(cleanId.isNotBlank()) {
                appLocaleManager.getString(R.string.gov_err_submission_not_found)
            }
            val actor = accessControlManager.requireFresh(AppPermission.MANAGE_PUBLISHER_CONTENT)
                ?: error(appLocaleManager.getString(R.string.gov_err_not_signed_in))
            val summary = PermissionChecker.summarize(actor)
            val songSnap = firestore.collection("songs").document(cleanId).get().await()
            val song = songSnap.toSongSafe()
                ?: error(appLocaleManager.getString(R.string.gov_err_submission_not_found))
            val isAdmin = AdminRole.ADMIN in summary.adminRoles
            if (!isAdmin && song.publisherId !in summary.activePublisherIds) {
                error(appLocaleManager.getString(R.string.gov_err_permission_denied))
            }

            val artistLinks = runCatching {
                firestore.collection("song_artists")
                    .whereEqualTo("song_id", cleanId)
                    .get()
                    .await()
                    .documents
            }.getOrDefault(emptyList())

            val albumRefsToClean = if (song.publisherId.isNotBlank()) {
                runCatching {
                    firestore.collection("albums")
                        .whereEqualTo("publisher_id", song.publisherId)
                        .whereArrayContains("song_ids", cleanId)
                        .get()
                        .await()
                        .documents
                        .map { it.reference }
                }.getOrDefault(emptyList())
            } else {
                emptyList()
            }

            val now = Timestamp.now()
            firestore.runBatch { batch ->
                batch.delete(firestore.collection("songs").document(cleanId))
                batch.delete(firestore.collection("song_audio_tiers").document(cleanId))
                artistLinks.forEach { batch.delete(it.reference) }
                albumRefsToClean.forEach { albumRef ->
                    batch.update(
                        albumRef,
                        mapOf(
                            "song_ids" to FieldValue.arrayRemove(cleanId),
                            "updated_at" to now
                        )
                    )
                }
            }.await()

            runCatching {
                val playlistLinks = firestore.collection("playlist_songs")
                    .whereEqualTo("song_id", cleanId)
                    .get()
                    .await()
                    .documents
                if (playlistLinks.isNotEmpty()) {
                    firestore.runBatch { batch ->
                        playlistLinks.forEach { batch.delete(it.reference) }
                    }.await()
                }
            }

            recordAuditLog(
                actor = actor,
                action = "PUBLISHER_DELETE_SONG",
                targetType = "song",
                targetId = cleanId,
                summary = "Nhà phát hành xóa bài hát ${song.title.ifBlank { cleanId }}"
            )
            playlistSyncCoordinator.notifyLibraryRefreshNeeded()
            Unit
        }
    }

    suspend fun loadMyPublisherOverview(): Result<Pair<List<PublisherAnalyticsSummary>, List<CatalogSubmission>>> =
        withContext(Dispatchers.IO) {
            runCatching {
                val user = accessControlManager.requireFresh(AppPermission.VIEW_OWN_PUBLISHER_ANALYTICS)
                    ?: error(appLocaleManager.getString(R.string.gov_err_not_signed_in))
                val rawPublishers = if (user.representedPublishers.isNotEmpty()) {
                    user.representedPublishers
                } else {
                    loadMyPublishers().getOrThrow()
                }
                if (rawPublishers.isEmpty()) {
                    return@runCatching emptyList<PublisherAnalyticsSummary>() to emptyList()
                }
                val primaryPub = ntu.ntth.grandsoniq.core.model.resolvePrimaryPublisher(rawPublishers, user.displayName)
                val publishers = if (primaryPub != null) {
                    listOf(primaryPub) + rawPublishers.filterNot { it.id == primaryPub.id }
                } else {
                    rawPublishers
                }

                val pubIds = publishers.map { it.id }.take(10)
                val rawSongDocs = firestore.collection("songs")
                    .whereIn("publisher_id", pubIds)
                    .get()
                    .await()
                    .documents
                    .mapNotNull { it.toSongSafe() }
                val songDocs = firestore.hydrateSongArtists(rawSongDocs)
                val albumDocs = firestore.collection("albums")
                    .whereIn("publisher_id", pubIds)
                    .get()
                    .await()
                    .documents
                    .mapNotNull { it.toAlbumSafe() }

                val tracksByAlbumId = resolveTracksByAlbum(albumDocs, seedSongs = songDocs)
                val albumSongsList = tracksByAlbumId.values.flatten().distinctBy { it.id }

                val allCreditArtistIds = (songDocs + albumSongsList)
                    .flatMap { song ->
                        song.artistCredits.map { it.artistId } + song.resolvedArtistIds()
                    }
                    .plus(albumDocs.map { it.artistId })
                    .filter { it.isNotBlank() }
                    .distinct()
                val artistNamesById = if (allCreditArtistIds.isEmpty()) {
                    emptyMap()
                } else {
                    allCreditArtistIds.chunked(10).map { chunk ->
                        async {
                            runCatching {
                                firestore.collection("artists")
                                    .whereIn(FieldPath.documentId(), chunk)
                                    .get()
                                    .await()
                                    .documents
                                    .mapNotNull { doc ->
                                        val artistName = doc.getString("name")?.trim().orEmpty()
                                        if (artistName.isNotBlank()) doc.id to artistName else null
                                    }
                                    .toMap()
                            }.getOrDefault(emptyMap())
                        }
                    }.awaitAll().fold(emptyMap<String, String>()) { acc, m -> acc + m }
                }

                val audioUrlsBySongId = fetchAudioUrlsBySongIds(songDocs.map { it.id })
                val pubNames = publishers.associate { it.id to it.name }
                val summaries = publishers.map { pub ->
                    val pubSongs = songDocs.filter { it.publisherId == pub.id }
                    val pubAlbums = albumDocs.filter { it.publisherId == pub.id }
                    PublisherAnalyticsSummary(
                        publisherId = pub.id,
                        publisherName = pub.name,
                        status = pub.status,
                        isVerified = pub.isVerified,
                        totalSongs = pubSongs.size,
                        approvedSongs = pubSongs.count { it.moderationStatus == ModerationStatus.APPROVED },
                        pendingSongs = pubSongs.count { it.moderationStatus == ModerationStatus.PENDING },
                        rejectedSongs = pubSongs.count { it.moderationStatus == ModerationStatus.REJECTED },
                        totalAlbums = pubAlbums.size,
                        totalSongPlays = pubSongs.sumOf { it.playCount },
                        topSongs = pubSongs.sortedByDescending { it.playCount }.take(5)
                    )
                }

                val submissions = (songDocs.map { s ->
                    val tierUrls = audioUrlsBySongId[s.id] ?: s.audioUrls
                    val mergedTiers = AudioUrls(
                        normal = tierUrls.normal.ifBlank { s.audioUrls.normal },
                        high = tierUrls.high.ifBlank { s.audioUrls.high },
                        lossless = tierUrls.lossless.ifBlank { s.audioUrls.lossless }
                    )
                    val resolvedAudio = mergedTiers.high.ifBlank {
                        mergedTiers.normal.ifBlank { mergedTiers.lossless.ifBlank { s.audioUrl } }
                    }
                    val credits = s.artistCredits.ifEmpty {
                        s.resolvedArtistIds().mapIndexed { idx, id ->
                            SongArtistCredit(
                                artistId = id,
                                role = if (idx == 0) SongArtistRole.MAIN else SongArtistRole.FEATURED
                            )
                        }
                    }
                    val creditNames = credits.associate { credit ->
                        val fallbackPosName = s.resolvedArtistIds().indexOf(credit.artistId)
                            .takeIf { it >= 0 }
                            ?.let { s.resolvedArtistNames().getOrNull(it) }
                            .orEmpty()
                        credit.artistId to (artistNamesById[credit.artistId]
                            ?: fallbackPosName.ifBlank { credit.artistId })
                    }
                    CatalogSubmission(
                        id = s.id,
                        type = "song",
                        title = s.title,
                        publisherId = s.publisherId,
                        publisherName = pubNames[s.publisherId].orEmpty(),
                        artistId = s.artistId,
                        artistName = s.artistName,
                        coverUrl = s.coverUrl,
                        audioUrl = resolvedAudio,
                        audioUrls = mergedTiers,
                        lyrics = s.lyrics,
                        durationMs = s.duration,
                        genreId = s.genreID,
                        submittedByUid = s.submittedByUid,
                        moderationStatus = s.moderationStatus,
                        reviewedBy = s.reviewedBy,
                        reviewedAt = s.reviewedAt,
                        reviewNote = s.reviewNote,
                        playCount = s.playCount,
                        createdAt = s.createdAt,
                        artistCredits = credits,
                        artistCreditNames = creditNames,
                        shortVideoUrl = s.shortVideoUrl
                    )
                } + albumDocs.map { a ->
                    val albumSongs = tracksByAlbumId[a.id].orEmpty()
                    val tracks = albumSongs.map { track ->
                        val trackAudio = track.audioUrls.high.ifBlank {
                            track.audioUrls.normal.ifBlank { track.audioUrls.lossless.ifBlank { track.audioUrl } }
                        }
                        SubmissionTrackPreview(
                            id = track.id,
                            title = track.title,
                            artistName = track.artistName,
                            coverUrl = track.coverUrl,
                            audioUrl = trackAudio,
                            durationMs = track.duration
                        )
                    }
                    val resolvedCover = a.coverUrl.ifBlank {
                        tracks.firstOrNull { it.coverUrl.isNotBlank() }?.coverUrl.orEmpty()
                    }
                    val resolvedArtistName = a.artistName.ifBlank {
                        artistNamesById[a.artistId].orEmpty()
                    }
                    CatalogSubmission(
                        id = a.id,
                        type = "album",
                        title = a.title,
                        publisherId = a.publisherId,
                        publisherName = pubNames[a.publisherId].orEmpty(),
                        artistId = a.artistId,
                        artistName = resolvedArtistName,
                        coverUrl = resolvedCover,
                        songIds = a.songIds.ifEmpty { tracks.map { it.id } },
                        albumTracks = tracks,
                        submittedByUid = a.submittedByUid,
                        moderationStatus = a.moderationStatus,
                        reviewedBy = a.reviewedBy,
                        reviewedAt = a.reviewedAt,
                        reviewNote = a.reviewNote,
                        playCount = albumSongs.sumOf { it.playCount },
                        createdAt = a.createdAt
                    )
                }).sortedByDescending { it.createdAt }

                summaries to submissions
            }
        }

    // endregion

    // region Editor & Moderation Operations

    suspend fun loadModerationQueue(): Result<List<CatalogSubmission>> = withContext(Dispatchers.IO) {
        runCatching {
            accessControlManager.requireFresh(AppPermission.REVIEW_SUBMISSIONS)
            val publishersDeferred = async {
                firestore.collection("publishers")
                    .limit(100)
                    .get()
                    .await()
                    .documents
                    .mapNotNull { it.toPublisherSafe() }
                    .associateBy { it.id }
            }
            val genresDeferred = async {
                loadGenreNamesMap()
            }

            val pendingValues = listOf("pending", "pending_review", "rejected")
            val pendingSongDocsRaw = firestore.collection("songs")
                .whereIn("moderation_status", pendingValues)
                .limit(40)
                .get()
                .await()
                .documents
                .mapNotNull { it.toSongSafe() }

            // Tự động đồng bộ duyệt các bài hát còn ở trạng thái pending nếu album cha đã được duyệt
            val pendingAlbumIdsToCheck = pendingSongDocsRaw
                .filter { it.moderationStatus == ModerationStatus.PENDING && it.albumId.isNotBlank() }
                .map { it.albumId.trim() }
                .distinct()
            val approvedParentAlbumIds = if (pendingAlbumIdsToCheck.isNotEmpty()) {
                pendingAlbumIdsToCheck.chunked(10).flatMap { chunk ->
                    runCatching {
                        firestore.collection("albums")
                            .whereIn(com.google.firebase.firestore.FieldPath.documentId(), chunk)
                            .get()
                            .await()
                            .documents
                            .mapNotNull { it.toAlbumSafe() }
                            .filter { it.moderationStatus == ModerationStatus.APPROVED }
                            .map { it.id }
                    }.getOrDefault(emptyList())
                }.toSet()
            } else {
                emptySet()
            }
            val reconciledSongIds = mutableSetOf<String>()
            if (approvedParentAlbumIds.isNotEmpty()) {
                val actorUid = auth.currentUser?.uid.orEmpty()
                val songsToAutoApprove = pendingSongDocsRaw.filter {
                    it.moderationStatus == ModerationStatus.PENDING && it.albumId.trim() in approvedParentAlbumIds
                }
                if (songsToAutoApprove.isNotEmpty()) {
                    val now = Timestamp.now()
                    runCatching {
                        songsToAutoApprove.chunked(400).forEach { chunk ->
                            firestore.runBatch { batch ->
                                chunk.forEach { song ->
                                    batch.update(
                                        firestore.collection("songs").document(song.id),
                                        FirestoreSchemaGuard.assertSnakeCasePayload(
                                            mapOf(
                                                "moderation_status" to ModerationStatus.APPROVED.key,
                                                "reviewed_by" to actorUid.ifBlank { null },
                                                "reviewed_at" to now,
                                                "review_note" to null
                                            ),
                                            "songs/${song.id}"
                                        )
                                    )
                                }
                            }.await()
                        }
                        songsToAutoApprove.forEach { song ->
                            reconciledSongIds.add(song.id)
                            catalogHydrator?.invalidate(songId = song.id)
                        }
                    }
                }
            }
            val filteredPendingSongsRaw = if (reconciledSongIds.isNotEmpty()) {
                pendingSongDocsRaw.filterNot { it.id in reconciledSongIds }
            } else {
                pendingSongDocsRaw
            }
            val pendingSongDocs = firestore.hydrateSongArtists(filteredPendingSongsRaw)

            val pendingAlbumDocs = firestore.collection("albums")
                .whereIn("moderation_status", pendingValues)
                .limit(20)
                .get()
                .await()
                .documents
                .mapNotNull { it.toAlbumSafe() }

            val publishers = publishersDeferred.await()
            val genreNamesById = genresDeferred.await()
            val tracksByAlbumId = resolveTracksByAlbum(pendingAlbumDocs)
            val audioUrlsBySongId = fetchAudioUrlsBySongIds(pendingSongDocs.map { it.id })
            val allArtistIds = (
                pendingSongDocs.flatMap { s -> s.resolvedArtistIds() + s.artistCredits.map { it.artistId } } +
                    pendingAlbumDocs.map { it.artistId }
                ).filter { it.isNotBlank() }.distinct()
            val artistNamesById = resolveArtistNamesByIds(allArtistIds)
            val userUids = (
                pendingSongDocs.flatMap { listOf(it.submittedByUid, it.reviewedBy) } +
                    pendingAlbumDocs.flatMap { listOf(it.submittedByUid, it.reviewedBy) }
                ).filter { it.isNotBlank() }.distinct()
            val userNamesByUid = resolveUserNamesByUids(userUids)

            val pendingSongs = pendingSongDocs.map { s ->
                val tierUrls = audioUrlsBySongId[s.id] ?: s.audioUrls
                val mergedTiers = AudioUrls(
                    normal = tierUrls.normal.ifBlank { s.audioUrls.normal },
                    high = tierUrls.high.ifBlank { s.audioUrls.high },
                    lossless = tierUrls.lossless.ifBlank { s.audioUrls.lossless }
                )
                val resolvedAudio = mergedTiers.high.ifBlank {
                    mergedTiers.normal.ifBlank { mergedTiers.lossless.ifBlank { s.audioUrl } }
                }
                val credits = s.artistCredits.ifEmpty {
                    s.resolvedArtistIds().mapIndexed { idx, id ->
                        SongArtistCredit(
                            artistId = id,
                            role = if (idx == 0) SongArtistRole.MAIN else SongArtistRole.FEATURED
                        )
                    }
                }
                val creditNames = credits.associate { credit ->
                    val fallbackPosName = s.resolvedArtistIds().indexOf(credit.artistId)
                        .takeIf { it >= 0 }
                        ?.let { s.resolvedArtistNames().getOrNull(it) }
                        .orEmpty()
                    credit.artistId to (artistNamesById[credit.artistId]
                        ?: fallbackPosName)
                }
                CatalogSubmission(
                    id = s.id,
                    type = "song",
                    title = s.title,
                    publisherId = s.publisherId,
                    publisherName = publishers[s.publisherId]?.name.orEmpty(),
                    artistId = s.artistId,
                    artistName = s.artistName,
                    coverUrl = s.coverUrl,
                    audioUrl = resolvedAudio,
                    audioUrls = mergedTiers,
                    lyrics = s.lyrics,
                    durationMs = s.duration,
                    genreId = s.genreID,
                    genreName = s.genre.ifBlank { genreNamesById[s.genreID].orEmpty() },
                    submittedByUid = s.submittedByUid,
                    submittedByName = userNamesByUid[s.submittedByUid].orEmpty(),
                    moderationStatus = s.moderationStatus,
                    reviewedBy = s.reviewedBy,
                    reviewedByName = userNamesByUid[s.reviewedBy].orEmpty(),
                    reviewedAt = s.reviewedAt,
                    reviewNote = s.reviewNote,
                    playCount = s.playCount,
                    createdAt = s.createdAt,
                    artistCredits = credits,
                    artistCreditNames = creditNames,
                    shortVideoUrl = s.shortVideoUrl
                )
            }

            val pendingAlbums = pendingAlbumDocs.map { a ->
                val tracks = tracksByAlbumId[a.id].orEmpty().map { track ->
                    val trackAudio = track.audioUrls.high.ifBlank {
                        track.audioUrls.normal.ifBlank { track.audioUrls.lossless.ifBlank { track.audioUrl } }
                    }
                    SubmissionTrackPreview(
                        id = track.id,
                        title = track.title,
                        artistName = track.artistName,
                        coverUrl = track.coverUrl,
                        audioUrl = trackAudio,
                        durationMs = track.duration,
                        lyrics = track.lyrics,
                        shortVideoUrl = track.shortVideoUrl,
                        audioUrls = track.audioUrls
                    )
                }
                val resolvedCover = a.coverUrl.ifBlank {
                    tracks.firstOrNull { it.coverUrl.isNotBlank() }?.coverUrl.orEmpty()
                }
                CatalogSubmission(
                    id = a.id,
                    type = "album",
                    title = a.title,
                    publisherId = a.publisherId,
                    publisherName = publishers[a.publisherId]?.name.orEmpty(),
                    artistId = a.artistId,
                    artistName = a.artistName.ifBlank { artistNamesById[a.artistId].orEmpty() },
                    coverUrl = resolvedCover,
                    songIds = a.songIds.ifEmpty { tracks.map { it.id } },
                    albumTracks = tracks,
                    submittedByUid = a.submittedByUid,
                    submittedByName = userNamesByUid[a.submittedByUid].orEmpty(),
                    moderationStatus = a.moderationStatus,
                    reviewedBy = a.reviewedBy,
                    reviewedByName = userNamesByUid[a.reviewedBy].orEmpty(),
                    reviewedAt = a.reviewedAt,
                    reviewNote = a.reviewNote,
                    createdAt = a.createdAt
                )
            }

            (pendingSongs + pendingAlbums).sortedWith(
                compareBy<CatalogSubmission> {
                    if (it.moderationStatus == ModerationStatus.PENDING) 0 else 1
                }.thenByDescending { it.createdAt }
            )
        }
    }

    suspend fun reviewSubmission(
        type: String,
        targetId: String,
        decision: ModerationStatus,
        reviewNote: String = ""
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val reviewer = accessControlManager.requireFresh(AppPermission.REVIEW_SUBMISSIONS)
                ?: error(appLocaleManager.getString(R.string.gov_err_not_signed_in))
            val collection = if (type == "album") "albums" else "songs"
            val docSnap = firestore.collection(collection).document(targetId).get().await()
            if (!docSnap.exists()) error(appLocaleManager.getString(R.string.gov_err_submission_not_found))

            val submittedByUid = docSnap.getString("submitted_by_uid")
                ?: docSnap.getString("submittedByUid").orEmpty()
            val publisherId = docSnap.getString("publisher_id")
                ?: docSnap.getString("publisherId").orEmpty()

            val artistId = docSnap.getString("artist_id")
                ?: docSnap.getString("artistId").orEmpty()

            when (val check = PermissionChecker.checkCanReviewSubmission(
                reviewer = reviewer,
                submittedByUid = submittedByUid,
                targetPublisherId = publisherId,
                nextStatus = decision,
                reviewNote = reviewNote,
                targetArtistId = artistId
            )) {
                is ntu.ntth.grandsoniq.core.auth.PermissionCheckResult.Denied ->
                    throw PermissionDeniedException(check)
                ntu.ntth.grandsoniq.core.auth.PermissionCheckResult.Allowed -> Unit
            }

            val payload = JSONObject().apply {
                put("targetType", type)
                put("targetId", targetId)
                put("moderationStatus", decision.key)
                put("reviewNote", reviewNote.trim())
            }
            when (val res = callCloudFunctionOrCheckNotDeployed("reviewCatalogSubmission", payload)) {
                is CloudCallOutcome.Success -> {
                    if (type == "album") {
                        docSnap.toAlbumSafe()?.songIds?.forEach { sid ->
                            if (sid.isNotBlank()) catalogHydrator?.invalidate(songId = sid)
                        }
                    } else {
                        catalogHydrator?.invalidate(songId = targetId)
                    }
                    playlistSyncCoordinator.notifyLibraryRefreshNeeded()
                    return@runCatching
                }
                is CloudCallOutcome.ServerRejected -> throw IllegalStateException(res.message)
                CloudCallOutcome.NotDeployed -> Unit
            }

            val reviewUpdates = FirestoreSchemaGuard.assertSnakeCasePayload(
                mapOf(
                    "moderation_status" to decision.key,
                    "reviewed_by" to reviewer.uid,
                    "reviewed_at" to Timestamp.now(),
                    "review_note" to reviewNote.trim().ifBlank { null }
                ),
                "$collection/$targetId"
            )
            val itemTitle = (docSnap.getString("title") ?: "").trim()
            val targetKindLabel = if (type == "album") "album" else "bài hát"
            val decisionLabel = appLocaleManager.getString(decision.displayNameRes)
            firestore.collection(collection).document(targetId).update(reviewUpdates).await()
            var cascadedApprovedSongCount = 0
            if (type == "album" && decision == ModerationStatus.APPROVED) {
                val idsFromAlbum = docSnap.toAlbumSafe()?.songIds
                    ?.map { it.trim() }
                    ?.filter { it.isNotBlank() }
                    ?.distinct()
                    .orEmpty()
                val byAlbumSnake = runCatching {
                    firestore.collection("songs")
                        .whereEqualTo("album_id", targetId)
                        .get()
                        .await()
                        .documents
                }.getOrDefault(emptyList())
                val byAlbumLegacy = runCatching {
                    firestore.collection("songs")
                        .whereEqualTo("albumId", targetId)
                        .get()
                        .await()
                        .documents
                }.getOrDefault(emptyList())
                val albumSongDocsById = linkedMapOf<String, com.google.firebase.firestore.DocumentSnapshot>()
                (byAlbumSnake + byAlbumLegacy).forEach { albumSongDocsById[it.id] = it }
                val missingIds = idsFromAlbum.filterNot { it in albumSongDocsById }
                missingIds.chunked(10).forEach { chunk ->
                    runCatching {
                        firestore.collection("songs")
                            .whereIn(com.google.firebase.firestore.FieldPath.documentId(), chunk)
                            .get()
                            .await()
                            .documents
                    }.getOrDefault(emptyList()).forEach { albumSongDocsById[it.id] = it }
                }
                val songsToApprove = albumSongDocsById.values.filter { sDoc ->
                    val statusKey = (sDoc.getString("moderation_status")
                        ?: sDoc.getString("moderationStatus"))
                        ?.trim()
                        ?.lowercase()
                        .orEmpty()
                    statusKey != ModerationStatus.APPROVED.key && statusKey != ModerationStatus.REMOVED.key
                }
                songsToApprove.chunked(400).forEach { chunk ->
                    firestore.runBatch { batch ->
                        chunk.forEach { sDoc ->
                            batch.update(
                                sDoc.reference,
                                FirestoreSchemaGuard.assertSnakeCasePayload(reviewUpdates, "songs/${sDoc.id}")
                            )
                        }
                    }.await()
                }
                songsToApprove.forEach { sDoc -> catalogHydrator?.invalidate(songId = sDoc.id) }
                cascadedApprovedSongCount = songsToApprove.size
            } else if (type != "album") {
                catalogHydrator?.invalidate(songId = targetId)
            }
            recordAuditLog(
                actor = reviewer,
                action = if (decision == ModerationStatus.REMOVED) "REMOVE_VIOLATING_CONTENT" else "REVIEW_SUBMISSION",
                targetType = type,
                targetId = targetId,
                summary = buildString {
                    append("Kiểm duyệt ")
                    append(targetKindLabel)
                    if (itemTitle.isNotBlank()) append(" '").append(itemTitle).append("'")
                    append(" · ").append(decisionLabel)
                },
                details = buildMap {
                    put("moderation_status", decision.key)
                    put("review_note", reviewNote.trim())
                    if (cascadedApprovedSongCount > 0) {
                        put("cascaded_approved_song_count", cascadedApprovedSongCount)
                    }
                }
            )
            val recipientUids = resolveModerationNotifyUids(
                submittedByUid = submittedByUid,
                publisherId = publisherId,
                actorUid = reviewer.uid
            )
            if (recipientUids.isNotEmpty()) {
                val displayTitle = itemTitle.ifBlank { targetKindLabel }
                val note = reviewNote.trim()
                val (title, body) = when (decision) {
                    ModerationStatus.APPROVED -> appLocaleManager.getString(R.string.notif_submission_approved_title, displayTitle) to
                        appLocaleManager.getString(R.string.notif_submission_approved_body)
                    ModerationStatus.REMOVED -> appLocaleManager.getString(R.string.notif_content_removed_title, displayTitle) to
                        appLocaleManager.getString(R.string.notif_content_removed_body, note.ifBlank { "-" })
                    else -> appLocaleManager.getString(R.string.notif_submission_rejected_title, displayTitle) to
                        appLocaleManager.getString(R.string.notif_submission_rejected_body, note.ifBlank { "-" })
                }
                recipientUids.forEach { targetUid ->
                    AppNotificationTriggers.notifySafely(
                        userNotificationRepository = userNotificationRepository,
                        targetUid = targetUid,
                        request = PushNavigationRequest(
                            notificationId = "review_${type}_${targetId}_${decision.key}",
                            category = if (decision == ModerationStatus.REMOVED) {
                                PushNotificationCategory.SECURITY
                            } else {
                                PushNotificationCategory.ACCOUNT
                            },
                            title = title,
                            body = body,
                            songId = if (decision == ModerationStatus.APPROVED && type != "album") targetId else "",
                            albumId = if (decision == ModerationStatus.APPROVED && type == "album") targetId else "",
                            actorUid = reviewer.uid,
                            targetRoute = AppDestination.Governance.route
                        ),
                        source = ntu.ntth.grandsoniq.core.network.FirestoreSchema.NotificationSources.GOVERNANCE
                    )
                }
            }
            playlistSyncCoordinator.notifyLibraryRefreshNeeded()
            Unit
        }
    }

    suspend fun removeViolatingContent(
        targetType: String,
        targetId: String,
        reason: String
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val actor = accessControlManager.requireFresh(AppPermission.REMOVE_VIOLATING_CONTENT)
                ?: error(appLocaleManager.getString(R.string.gov_err_not_signed_in))
            val cleanId = targetId.trim()
            val cleanReason = reason.trim()
            require(cleanId.isNotBlank() && cleanReason.isNotBlank()) {
                appLocaleManager.getString(R.string.denial_msg_review_reject_note)
            }
            val collection = when (targetType.trim().lowercase()) {
                "song" -> "songs"
                "album" -> "albums"
                "playlist" -> "playlists"
                "comment" -> "comments"
                else -> error(appLocaleManager.getString(R.string.gov_err_submission_not_found))
            }

            val payload = JSONObject().apply {
                put("targetType", targetType.trim().lowercase())
                put("targetId", cleanId)
                put("reason", cleanReason)
            }
            when (val res = callCloudFunctionOrCheckNotDeployed("removeViolatingContent", payload)) {
                is CloudCallOutcome.Success -> {
                    playlistSyncCoordinator.notifyLibraryRefreshNeeded()
                    return@runCatching
                }
                is CloudCallOutcome.ServerRejected -> throw IllegalStateException(res.message)
                CloudCallOutcome.NotDeployed -> Unit
            }

            val targetSnap = runCatching {
                firestore.collection(collection).document(cleanId).get().await()
            }.getOrNull()
            val updates = mutableMapOf<String, Any?>(
                "moderation_status" to ModerationStatus.REMOVED.key,
                "review_note" to cleanReason,
                "reviewed_by" to actor.uid,
                "reviewed_at" to Timestamp.now()
            )
            if (collection == "playlists") {
                updates["is_public"] = false
            }
            firestore.collection(collection).document(cleanId).update(updates).await()
            val rawTitle = listOf("title", "name", "content")
                .firstNotNullOfOrNull { key -> targetSnap?.getString(key)?.trim()?.takeIf { it.isNotEmpty() } }
                .orEmpty()
            val targetKindLabel = when (targetType.trim().lowercase()) {
                "album" -> "album"
                "playlist" -> "playlist"
                "comment" -> "bình luận"
                else -> "bài hát"
            }
            recordAuditLog(
                actor = actor,
                action = "REMOVE_VIOLATING_CONTENT",
                targetType = targetType.trim().lowercase(),
                targetId = cleanId,
                summary = buildString {
                    append("Gỡ ").append(targetKindLabel).append(" vi phạm")
                    if (rawTitle.isNotBlank()) append(": '").append(rawTitle).append("'")
                },
                details = mapOf("reason" to cleanReason)
            )
            val ownerUid = listOf("submitted_by_uid", "submittedByUid", "owner_id", "ownerId", "user_id", "userId")
                .firstNotNullOfOrNull { key -> targetSnap?.getString(key)?.trim()?.takeIf { it.isNotEmpty() } }
                .orEmpty()
            val publisherId = listOf("publisher_id", "publisherId")
                .firstNotNullOfOrNull { key -> targetSnap?.getString(key)?.trim()?.takeIf { it.isNotEmpty() } }
                .orEmpty()
            val recipientUids = resolveModerationNotifyUids(
                submittedByUid = ownerUid,
                publisherId = publisherId,
                actorUid = actor.uid
            )
            if (recipientUids.isNotEmpty()) {
                val itemTitle = rawTitle.ifBlank { targetKindLabel }
                recipientUids.forEach { targetUid ->
                    AppNotificationTriggers.notifySafely(
                        userNotificationRepository = userNotificationRepository,
                        targetUid = targetUid,
                        request = PushNavigationRequest(
                            notificationId = "removed_${collection}_$cleanId",
                            category = PushNotificationCategory.SECURITY,
                            title = appLocaleManager.getString(R.string.notif_content_removed_title, itemTitle),
                            body = appLocaleManager.getString(R.string.notif_content_removed_body, cleanReason),
                            actorUid = actor.uid,
                            targetRoute = AppDestination.Profile.route
                        ),
                        source = ntu.ntth.grandsoniq.core.network.FirestoreSchema.NotificationSources.GOVERNANCE
                    )
                }
            }
            playlistSyncCoordinator.notifyLibraryRefreshNeeded()
            Unit
        }
    }

    private suspend fun resolveModerationNotifyUids(
        submittedByUid: String,
        publisherId: String,
        actorUid: String
    ): List<String> {
        val result = linkedSetOf<String>()
        submittedByUid.trim().takeIf { it.isNotBlank() && it != actorUid }?.let(result::add)
        val cleanPubId = publisherId.trim()
        if (cleanPubId.isNotBlank()) {
            val repUid = runCatching {
                firestore.collection("publishers").document(cleanPubId).get().await()
                    .toPublisherSafe()?.representativeUid.orEmpty().trim()
            }.getOrDefault("")
            if (repUid.isNotBlank() && repUid != actorUid) {
                result.add(repUid)
            }
        }
        return result.toList()
    }

    suspend fun loadArtists(): Result<List<Artist>> = withContext(Dispatchers.IO) {
        runCatching {
            accessControlManager.requireFresh(AppPermission.EDIT_ARTIST_PROFILES)
            firestore.collection("artists")
                .limit(50)
                .get()
                .await()
                .documents
                .mapNotNull { it.toArtistSafe() }
                .sortedBy { it.name.lowercase() }
        }
    }

    suspend fun upsertArtist(
        artistId: String?,
        name: String,
        bio: String,
        avatarUrl: String,
        coverUrl: String,
        isVerified: Boolean
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            require(name.isNotBlank()) { appLocaleManager.getString(R.string.gov_err_empty_artist_name) }
            val actor = accessControlManager.requireFresh(AppPermission.EDIT_ARTIST_PROFILES)
                ?: error(appLocaleManager.getString(R.string.gov_err_not_signed_in))

            val payload = JSONObject().apply {
                put("artistId", artistId.orEmpty().trim())
                put("name", name.trim())
                put("bio", bio.trim())
                put("avatarUrl", avatarUrl.trim())
                put("coverUrl", coverUrl.trim())
                put("isVerified", isVerified)
            }
            when (val res = callCloudFunctionOrCheckNotDeployed("upsertArtistProfile", payload)) {
                is CloudCallOutcome.Success -> {
                    val id = res.data.optString("artistId")
                    if (id.isNotBlank()) return@runCatching id
                }
                is CloudCallOutcome.ServerRejected -> throw IllegalStateException(res.message)
                CloudCallOutcome.NotDeployed -> Unit
            }

            val docRef = if (artistId.isNullOrBlank()) {
                firestore.collection("artists").document()
            } else {
                firestore.collection("artists").document(artistId.trim())
            }
            val now = Timestamp.now()
            docRef.set(
                mapOf(
                    "id" to docRef.id,
                    "name" to name.trim(),
                    "name_lowercase" to name.trim().lowercase(),
                    "bio" to bio.trim(),
                    "avatar_url" to avatarUrl.trim().ifBlank { null },
                    "cover_url" to coverUrl.trim().ifBlank { null },
                    "is_verified" to isVerified,
                    "updated_at" to now
                ),
                SetOptions.merge()
            ).await()
            recordAuditLog(
                actor = actor,
                action = "UPSERT_ARTIST_PROFILE",
                targetType = "artist",
                targetId = docRef.id,
                summary = "Lưu hồ sơ nghệ sĩ '${name.trim()}'"
            )
            docRef.id
        }
    }

    suspend fun deleteArtist(artistId: String): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val cleanId = artistId.trim()
            require(cleanId.isNotBlank()) { appLocaleManager.getString(R.string.gov_err_artist_id_required) }
            val actor = accessControlManager.requireFresh(AppPermission.EDIT_ARTIST_PROFILES)
                ?: error(appLocaleManager.getString(R.string.gov_err_not_signed_in))

            val payload = JSONObject().put("artistId", cleanId)
            when (val res = callCloudFunctionOrCheckNotDeployed("deleteArtistProfile", payload)) {
                is CloudCallOutcome.Success -> return@runCatching
                is CloudCallOutcome.ServerRejected -> throw IllegalStateException(res.message)
                CloudCallOutcome.NotDeployed -> Unit
            }

            val existingName = firestore.collection("artists").document(cleanId).get().await()
                .toArtistSafe()?.name.orEmpty()
            firestore.collection("artists").document(cleanId).delete().await()
            recordAuditLog(
                actor = actor,
                action = "DELETE_ARTIST_PROFILE",
                targetType = "artist",
                targetId = cleanId,
                summary = "Xóa hồ sơ nghệ sĩ '${existingName.ifBlank { cleanId }}'"
            )
            Unit
        }
    }

    suspend fun loadCatalogSongsForEditor(limit: Int = 100): Result<List<Song>> = withContext(Dispatchers.IO) {
        runCatching {
            accessControlManager.requireFresh(AppPermission.REMOVE_VIOLATING_CONTENT)
                ?: error(appLocaleManager.getString(R.string.gov_err_not_signed_in))
            val rawSongs = firestore.collection("songs")
                .limit(limit.toLong())
                .get()
                .await()
                .documents
                .mapNotNull { it.toSongSafe() }
            val audioUrlsById = fetchAudioUrlsBySongIds(rawSongs.map { it.id })
            firestore.hydrateSongArtists(rawSongs)
                .map { song ->
                    val fetchedTiers = audioUrlsById[song.id]
                    if (fetchedTiers != null) {
                        val mergedTiers = AudioUrls(
                            normal = fetchedTiers.normal.ifBlank { song.audioUrls.normal },
                            high = fetchedTiers.high.ifBlank { song.audioUrls.high },
                            lossless = fetchedTiers.lossless.ifBlank { song.audioUrls.lossless }
                        )
                        val resolvedUrl = mergedTiers.high.ifBlank {
                            mergedTiers.normal.ifBlank { mergedTiers.lossless.ifBlank { song.audioUrl } }
                        }
                        song.copy(audioUrls = mergedTiers, audioUrl = resolvedUrl)
                    } else {
                        song
                    }
                }
                .sortedWith(
                    compareBy<Song> { it.moderationStatus == ModerationStatus.REMOVED }
                        .thenByDescending { it.createdAt }
                        .thenBy { it.title.lowercase() }
                )
        }
    }

    suspend fun loadCatalogAlbumsForEditor(limit: Int = 100): Result<List<Album>> = withContext(Dispatchers.IO) {
        runCatching {
            accessControlManager.requireFresh(AppPermission.REMOVE_VIOLATING_CONTENT)
                ?: error(appLocaleManager.getString(R.string.gov_err_not_signed_in))
            val rawAlbums = firestore.collection("albums")
                .limit(limit.toLong())
                .get()
                .await()
                .documents
                .mapNotNull { it.toAlbumSafe() }
            val tracksByAlbumId = resolveTracksByAlbum(rawAlbums)
            rawAlbums.map { album ->
                val albumTracks = tracksByAlbumId[album.id].orEmpty()
                album.copy(
                    coverUrl = album.coverUrl.ifBlank {
                        albumTracks.firstOrNull { it.coverUrl.isNotBlank() }?.coverUrl.orEmpty()
                    },
                    songIds = album.songIds.ifEmpty { albumTracks.map { it.id } },
                    tracks = albumTracks
                )
            }.sortedWith(
                compareBy<Album> { it.moderationStatus == ModerationStatus.REMOVED }
                    .thenByDescending { it.createdAt }
                    .thenBy { it.title.lowercase() }
            )
        }
    }

    /**
     * Thu thập đầy đủ bài hát thuộc mỗi album theo cả `album.song_ids` và truy vấn `songs.album_id`,
     * đồng thời nạp sẵn thông tin nghệ sĩ và liên kết âm thanh để Editor/Publisher xem và phát trực tiếp.
     */
    private suspend fun resolveTracksByAlbum(
        albums: List<Album>,
        seedSongs: List<Song> = emptyList()
    ): Map<String, List<Song>> = withContext(Dispatchers.IO) {
        if (albums.isEmpty()) return@withContext emptyMap()
        val albumIds = albums.mapNotNull { it.id.trim().takeIf(String::isNotBlank) }.distinct()
        val explicitSongIds = albums.flatMap { it.songIds }.map { it.trim() }.filter { it.isNotBlank() }.distinct()
        val seedById = seedSongs.associateBy { it.id }
        val missingExplicitIds = explicitSongIds.filter { it !in seedById }

        val (explicitSongs, byAlbumIdSongs) = coroutineScope {
            val explicitDeferred = async {
                if (missingExplicitIds.isEmpty()) emptyList() else resolveSongsByIds(missingExplicitIds)
            }
            val byAlbumDeferred = albumIds.chunked(10).map { chunk ->
                async {
                    runCatching {
                        firestore.collection("songs")
                            .whereIn("album_id", chunk)
                            .get()
                            .await()
                            .documents
                            .mapNotNull { it.toSongSafe() }
                    }.getOrDefault(emptyList())
                }
            }
            explicitDeferred.await() to byAlbumDeferred.awaitAll().flatten()
        }

        val combinedUnhydrated = (seedSongs + explicitSongs + byAlbumIdSongs).distinctBy { it.id }
        if (combinedUnhydrated.isEmpty()) return@withContext emptyMap()

        val hydratedSongs = firestore.hydrateSongArtists(combinedUnhydrated)
        val audioUrlsById = fetchAudioUrlsBySongIds(hydratedSongs.map { it.id })
        val enrichedSongs = hydratedSongs.map { song ->
            val fetchedTiers = audioUrlsById[song.id]
            if (fetchedTiers != null) {
                val mergedTiers = AudioUrls(
                    normal = fetchedTiers.normal.ifBlank { song.audioUrls.normal },
                    high = fetchedTiers.high.ifBlank { song.audioUrls.high },
                    lossless = fetchedTiers.lossless.ifBlank { song.audioUrls.lossless }
                )
                val resolvedUrl = mergedTiers.high.ifBlank {
                    mergedTiers.normal.ifBlank { mergedTiers.lossless.ifBlank { song.audioUrl } }
                }
                song.copy(audioUrls = mergedTiers, audioUrl = resolvedUrl)
            } else {
                song
            }
        }
        val songMap = enrichedSongs.associateBy { it.id }
        val byAlbumMap = enrichedSongs.filter { it.albumId.isNotBlank() }.groupBy { it.albumId }

        albums.associate { album ->
            val ordered = buildList {
                val seen = mutableSetOf<String>()
                album.songIds.forEach { sid ->
                    songMap[sid]?.let { track ->
                        if (seen.add(track.id)) add(track)
                    }
                }
                byAlbumMap[album.id].orEmpty()
                    .filter { it.id !in seen }
                    .sortedWith(compareBy<Song> { it.createdAt }.thenBy { it.title.lowercase() })
                    .forEach { track ->
                        if (seen.add(track.id)) add(track)
                    }
            }
            album.id to ordered
        }
    }

    /**
     * Editor / Admin cập nhật danh sách nghệ sĩ tham gia (`artist_id`, `artist_ids`, `artist_name` & `song_artists`)
     * cho một bài hát theo vai trò (Chính / Góp giọng / Nhạc sĩ / Nhà sản xuất), hỗ trợ nhiều nghệ sĩ chính.
     */
    suspend fun updateSongParticipatingArtists(
        songId: String,
        artistIds: List<String>,
        artistCredits: List<SongArtistCredit> = emptyList()
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val cleanSongId = songId.trim()
            require(cleanSongId.isNotBlank()) { appLocaleManager.getString(R.string.gov_err_song_id_required) }
            val normalizedCredits = normalizeArtistCreditsForSave(
                primaryArtistId = "",
                explicitArtistIds = artistIds,
                rawCredits = artistCredits
            )
            val cleanArtistIds = normalizedCredits.map { it.artistId }
            require(cleanArtistIds.isNotEmpty()) { appLocaleManager.getString(R.string.gov_err_artist_list_required) }

            val actor = accessControlManager.requireFresh(AppPermission.EDIT_PLATFORM_CATALOG)
                ?: error(appLocaleManager.getString(R.string.gov_err_not_signed_in))

            val payload = JSONObject().apply {
                put("songId", cleanSongId)
                put("artistIds", JSONArray(cleanArtistIds))
                put("artistCredits", artistCreditsToJsonArray(normalizedCredits))
            }
            when (val res = callCloudFunctionOrCheckNotDeployed("updateSongParticipatingArtists", payload)) {
                is CloudCallOutcome.Success -> return@runCatching
                is CloudCallOutcome.ServerRejected -> throw IllegalStateException(res.message)
                CloudCallOutcome.NotDeployed -> Unit
            }

            val songSnap = firestore.collection("songs").document(cleanSongId).get().await()
            val song = songSnap.toSongSafe() ?: error(appLocaleManager.getString(R.string.gov_err_submission_not_found))
            val isAdmin = PermissionChecker.hasAdminRole(actor, AdminRole.ADMIN)
            if (!isAdmin && song.submittedByUid == actor.uid) {
                when (val check = PermissionChecker.checkCanReviewSubmission(
                    reviewer = actor,
                    submittedByUid = song.submittedByUid,
                    targetPublisherId = song.publisherId,
                    nextStatus = ModerationStatus.APPROVED,
                    reviewNote = "",
                    targetArtistId = song.artistId
                )) {
                    is ntu.ntth.grandsoniq.core.auth.PermissionCheckResult.Denied ->
                        throw PermissionDeniedException(check)
                    ntu.ntth.grandsoniq.core.auth.PermissionCheckResult.Allowed -> Unit
                }
            }

            val namesById = resolveArtistNamesByIds(cleanArtistIds)
            val displayCredits = normalizedCredits.filter { it.role.isPerforming }.ifEmpty { normalizedCredits }
            val joinedNames = displayCredits.mapNotNull { namesById[it.artistId]?.takeIf(String::isNotBlank) }.joinToString(", ")
            val mainArtistId = normalizedCredits.firstOrNull { it.role == SongArtistRole.MAIN }?.artistId
                ?: cleanArtistIds.first()
            val oldLinks = firestore.collection("song_artists")
                .whereEqualTo("song_id", cleanSongId)
                .get()
                .await()
                .documents
            val now = Timestamp.now()

            val songUpdates = FirestoreSchemaGuard.assertSnakeCasePayload(
                buildMap {
                    put("artist_id", mainArtistId)
                    put("artist_ids", cleanArtistIds)
                    put("artist_name", joinedNames)
                    if (song.coverUrl.isBlank()) {
                        val fallbackCover = resolveArtistCoverUrl(cleanArtistIds)
                        if (fallbackCover.isNotBlank()) {
                            put("cover_url", fallbackCover)
                        }
                    }
                    put("updated_at", now)
                },
                "songs/$cleanSongId"
            )

            firestore.runBatch { batch ->
                batch.update(firestore.collection("songs").document(cleanSongId), songUpdates)
                oldLinks.forEach { link ->
                    if (link.getString("artist_id") !in cleanArtistIds) {
                        batch.delete(link.reference)
                    }
                }
                normalizedCredits.forEachIndexed { idx, credit ->
                    batch.set(
                        firestore.collection("song_artists").document("${cleanSongId}__${credit.artistId}"),
                        mapOf(
                            "song_id" to cleanSongId,
                            "artist_id" to credit.artistId,
                            "role" to credit.role.key,
                            "position" to idx + 1
                        ),
                        SetOptions.merge()
                    )
                }
            }.await()

            recordAuditLog(
                actor = actor,
                action = "UPDATE_SONG_PARTICIPATING_ARTISTS",
                targetType = "song",
                targetId = cleanSongId,
                summary = "Cập nhật nghệ sĩ tham gia '${song.title}' -> $joinedNames",
                details = mapOf("artist_ids" to cleanArtistIds.joinToString(","))
            )
            catalogHydrator?.invalidate(songId = cleanSongId)
            playlistSyncCoordinator.notifyLibraryRefreshNeeded()
            Unit
        }
    }

    private fun normalizeArtistCreditsForSave(
        primaryArtistId: String,
        explicitArtistIds: List<String>,
        rawCredits: List<SongArtistCredit>
    ): List<SongArtistCredit> {
        val merged = linkedMapOf<String, SongArtistCredit>()
        rawCredits.forEach { credit ->
            val aid = credit.artistId.trim()
            if (aid.isNotBlank() && aid !in merged) {
                merged[aid] = credit.copy(artistId = aid)
            }
        }
        val cleanPrimary = primaryArtistId.trim()
        if (cleanPrimary.isNotBlank() && cleanPrimary !in merged) {
            merged[cleanPrimary] = SongArtistCredit(
                artistId = cleanPrimary,
                role = SongArtistRole.MAIN,
                position = 1
            )
        }
        explicitArtistIds.forEach { rawId ->
            val aid = rawId.trim()
            if (aid.isNotBlank() && aid !in merged) {
                val role = if (merged.isEmpty()) SongArtistRole.MAIN else SongArtistRole.FEATURED
                merged[aid] = SongArtistCredit(
                    artistId = aid,
                    role = role,
                    position = merged.size + 1
                )
            }
        }
        val ordered = merged.values.sortedBy { credit ->
            when (credit.role) {
                SongArtistRole.MAIN -> 0
                SongArtistRole.FEATURED -> 1
                SongArtistRole.COMPOSER -> 2
                SongArtistRole.PRODUCER -> 3
            }
        }.toMutableList()
        if (ordered.isNotEmpty() && ordered.none { it.role == SongArtistRole.MAIN }) {
            ordered[0] = ordered[0].copy(role = SongArtistRole.MAIN)
        }
        return ordered.mapIndexed { idx, credit -> credit.copy(position = idx + 1) }
    }

    private fun artistCreditsToJsonArray(credits: List<SongArtistCredit>): JSONArray = JSONArray().apply {
        credits.forEachIndexed { idx, credit ->
            put(
                JSONObject().apply {
                    put("artistId", credit.artistId)
                    put("role", credit.role.key)
                    put("position", idx + 1)
                }
            )
        }
    }

    private fun resolveAudioTierUploadInput(
        legacyAudioUrl: String,
        tiers: AudioTierUploadInput
    ): AudioTierUploadInput {
        val cleanLegacy = legacyAudioUrl.trim()
        val normal = tiers.normalUrl.trim().ifBlank {
            if (tiers.highUrl.isBlank() && tiers.losslessUrl.isBlank()) cleanLegacy else ""
        }
        val high = tiers.highUrl.trim().ifBlank { cleanLegacy }
        val lossless = tiers.losslessUrl.trim()
        return AudioTierUploadInput(
            normalUrl = normal,
            highUrl = high,
            losslessUrl = lossless
        )
    }

    private suspend fun fetchAudioUrlsBySongIds(songIds: List<String>): Map<String, AudioUrls> =
        withContext(Dispatchers.IO) {
            val cleanIds = songIds.map { it.trim() }.filter { it.isNotBlank() }.distinct()
            if (cleanIds.isEmpty()) return@withContext emptyMap()
            val docs = coroutineScope {
                cleanIds.chunked(10).flatMap { chunk ->
                    listOf(
                        async {
                            runCatching {
                                firestore.collection("song_audio_tiers")
                                    .whereIn("song_id", chunk)
                                    .get()
                                    .await()
                                    .documents
                            }.getOrDefault(emptyList())
                        },
                        async {
                            runCatching {
                                firestore.collection("song_audio_tiers")
                                    .whereIn(FieldPath.documentId(), chunk)
                                    .get()
                                    .await()
                                    .documents
                            }.getOrDefault(emptyList())
                        }
                    )
                }.awaitAll().flatten().distinctBy { it.id }
            }
            CatalogHydrator.extractAudioUrlsBySong(docs.map { it.id to it.data.orEmpty() })
        }

    private suspend fun resolveSongsByIds(songIds: List<String>): List<Song> =
        withContext(Dispatchers.IO) {
            val ids = songIds.map { it.trim() }.filter { it.isNotBlank() }.distinct()
            if (ids.isEmpty()) return@withContext emptyList()
            val byId = coroutineScope {
                ids.chunked(10).map { chunk ->
                    async {
                        runCatching {
                            firestore.collection("songs")
                                .whereIn(FieldPath.documentId(), chunk)
                                .get()
                                .await()
                                .documents
                                .mapNotNull { it.toSongSafe() }
                        }.getOrDefault(emptyList())
                    }
                }.flatMap { it.await() }.associateBy { it.id }
            }
            ids.mapNotNull { byId[it] }
        }

    private suspend fun resolveArtistCoverUrl(artistIds: List<String>): String =
        withContext(Dispatchers.IO) {
            val cleanIds = artistIds.map { it.trim() }.filter { it.isNotBlank() }.distinct()
            if (cleanIds.isEmpty()) return@withContext ""
            val byId = coroutineScope {
                cleanIds.chunked(10).map { chunk ->
                    async {
                        runCatching {
                            firestore.collection("artists")
                                .whereIn(FieldPath.documentId(), chunk)
                                .get()
                                .await()
                                .documents
                                .mapNotNull { it.toArtistSafe() }
                        }.getOrDefault(emptyList())
                    }
                }.flatMap { it.await() }.associateBy { it.id }
            }
            cleanIds.firstNotNullOfOrNull { aid ->
                byId[aid]?.let { art ->
                    art.avatarUrl.ifBlank { art.coverUrl }
                }?.takeIf { it.isNotBlank() }
            }.orEmpty()
        }

    private suspend fun resolveArtistNamesByIds(artistIds: List<String>): Map<String, String> =
        withContext(Dispatchers.IO) {
            val ids = artistIds.map { it.trim() }.filter { it.isNotBlank() }.distinct()
            if (ids.isEmpty()) return@withContext emptyMap()
            coroutineScope {
                ids.chunked(10).map { chunk ->
                    async {
                        runCatching {
                            firestore.collection("artists")
                                .whereIn(FieldPath.documentId(), chunk)
                                .get()
                                .await()
                                .documents
                                .mapNotNull { it.toArtistSafe() }
                        }.getOrDefault(emptyList())
                    }
                }.flatMap { it.await() }.associate { it.id to it.name }
            }
        }

    private suspend fun loadGenreNamesMap(): Map<String, String> = withContext(Dispatchers.IO) {
        val fromFirestore = runCatching {
            catalogDocuments("genres", 80).mapNotNull { doc ->
                val id = (doc.getString("id") ?: doc.id).trim().lowercase()
                val name = doc.getString("name")?.trim().orEmpty().ifBlank { id }
                id.takeIf { it.isNotBlank() }?.let { it to name }
            }.toMap()
        }.getOrDefault(emptyMap())
        if (fromFirestore.isNotEmpty()) {
            fromFirestore
        } else {
            ntu.ntth.grandsoniq.feature.governance.ui.DEFAULT_GENRES.toMap()
        }
    }

    private suspend fun resolveUserNamesByUids(uids: List<String>): Map<String, String> =
        withContext(Dispatchers.IO) {
            val cleanUids = uids.map { it.trim() }.filter { it.isNotBlank() }.distinct()
            if (cleanUids.isEmpty()) return@withContext emptyMap()
            val resolved = mutableMapOf<String, String>()
            coroutineScope {
                cleanUids.chunked(10).map { chunk ->
                    async {
                        runCatching {
                            firestore.collection("users")
                                .whereIn(FieldPath.documentId(), chunk)
                                .get()
                                .await()
                                .documents
                        }.getOrDefault(emptyList())
                    }
                }.awaitAll().flatten().forEach { doc ->
                    val name = doc.getString("display_name")?.trim().orEmpty()
                        .ifBlank { doc.getString("displayName")?.trim().orEmpty() }
                        .ifBlank { doc.getString("email")?.trim().orEmpty() }
                    if (name.isNotBlank()) {
                        resolved[doc.id] = name
                        doc.getString("uid")?.trim()?.takeIf { it.isNotBlank() }?.let { fieldUid ->
                            resolved[fieldUid] = name
                        }
                    }
                }
                val missing = cleanUids.filterNot { resolved.containsKey(it) }
                if (missing.isNotEmpty()) {
                    missing.chunked(10).map { chunk ->
                        async {
                            runCatching {
                                firestore.collection("users")
                                    .whereIn("uid", chunk)
                                    .get()
                                    .await()
                                    .documents
                            }.getOrDefault(emptyList())
                        }
                    }.awaitAll().flatten().forEach { doc ->
                        val name = doc.getString("display_name")?.trim().orEmpty()
                            .ifBlank { doc.getString("displayName")?.trim().orEmpty() }
                            .ifBlank { doc.getString("email")?.trim().orEmpty() }
                        if (name.isNotBlank()) {
                            resolved[doc.id] = name
                            doc.getString("uid")?.trim()?.takeIf { it.isNotBlank() }?.let { fieldUid ->
                                resolved[fieldUid] = name
                            }
                        }
                    }
                }
            }
            resolved
        }

    suspend fun loadEditorModerationDirectory(
        songs: List<Song>,
        albums: List<Album>,
        queue: List<CatalogSubmission>
    ): Result<EditorModerationDirectory> = withContext(Dispatchers.IO) {
        runCatching {
            coroutineScope {
                val publishersDeferred = async {
                    runCatching {
                        firestore.collection("publishers")
                            .limit(100)
                            .get()
                            .await()
                            .documents
                            .mapNotNull { it.toPublisherSafe() }
                            .associate { it.id to it.name }
                    }.getOrDefault(emptyMap())
                }
                val genresDeferred = async { loadGenreNamesMap() }
                val artistIds = (
                    songs.flatMap { s -> s.resolvedArtistIds() + s.artistCredits.map { it.artistId } } +
                        albums.flatMap { a -> listOf(a.artistId) + a.tracks.flatMap { it.resolvedArtistIds() } } +
                        queue.flatMap { q -> listOf(q.artistId) + q.artistCredits.map { it.artistId } }
                    ).filter { it.isNotBlank() }.distinct()
                val userUids = (
                    songs.flatMap { listOf(it.submittedByUid, it.reviewedBy) } +
                        albums.flatMap { listOf(it.submittedByUid, it.reviewedBy) } +
                        queue.flatMap { listOf(it.submittedByUid, it.reviewedBy) }
                    ).filter { it.isNotBlank() }.distinct()

                val artistsDeferred = async { resolveArtistNamesByIds(artistIds) }
                val usersDeferred = async { resolveUserNamesByUids(userUids) }

                EditorModerationDirectory(
                    publisherNamesById = publishersDeferred.await(),
                    artistNamesById = artistsDeferred.await(),
                    userNamesByUid = usersDeferred.await(),
                    genreNamesById = genresDeferred.await()
                )
            }
        }
    }

    suspend fun loadEditorialPlaylists(): Result<List<Playlist>> = withContext(Dispatchers.IO) {
        runCatching {
            accessControlManager.requireFresh(AppPermission.MANAGE_EDITORIAL_PLAYLISTS)
            firestore.collection("playlists")
                .whereEqualTo("category", "editorial")
                .limit(30)
                .get()
                .await()
                .documents
                .mapNotNull { it.toPlaylistSafe() }
                .sortedByDescending { it.updatedAt }
        }
    }

    suspend fun upsertEditorialPlaylist(
        playlistId: String?,
        name: String,
        description: String,
        coverUrl: String,
        isPublic: Boolean,
        songIds: List<String>
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val cleanName = name.trim()
            require(cleanName.isNotBlank()) { appLocaleManager.getString(R.string.gov_err_playlist_name_required) }
            val actor = accessControlManager.requireFresh(AppPermission.MANAGE_EDITORIAL_PLAYLISTS)
                ?: error(appLocaleManager.getString(R.string.gov_err_not_signed_in))

            val cleanSongIds = songIds.map { it.trim() }.filter { it.isNotBlank() }.distinct()
            val resolvedCoverUrl = coverUrl.trim().ifBlank {
                firestore.hydrateSongArtists(resolveSongsByIds(cleanSongIds))
                    .firstOrNull { it.coverUrl.isNotBlank() }
                    ?.coverUrl
                    .orEmpty()
            }
            val cleanId = playlistId?.trim().orEmpty()
            val payload = JSONObject().apply {
                put("playlistId", cleanId)
                put("name", cleanName)
                put("description", description.trim())
                put("coverUrl", resolvedCoverUrl)
                put("isPublic", isPublic)
                put("songIds", JSONArray(cleanSongIds))
            }
            when (val res = callCloudFunctionOrCheckNotDeployed("upsertEditorialPlaylist", payload)) {
                is CloudCallOutcome.Success -> {
                    val id = res.data.optString("playlistId")
                    if (id.isNotBlank()) return@runCatching id
                }
                is CloudCallOutcome.ServerRejected -> throw IllegalStateException(res.message)
                CloudCallOutcome.NotDeployed -> Unit
            }

            val docRef = if (cleanId.isBlank()) {
                firestore.collection("playlists").document()
            } else {
                firestore.collection("playlists").document(cleanId)
            }
            val now = Timestamp.now()
            val appName = appLocaleManager.getString(R.string.app_name).ifBlank { "GrandSoniq" }
            val data = mutableMapOf<String, Any?>(
                "id" to docRef.id,
                "name" to cleanName,
                "description" to description.trim().ifBlank { null },
                "cover_url" to resolvedCoverUrl.ifBlank { null },
                "category" to "editorial",
                "owner_name" to appName,
                "is_public" to isPublic,
                "is_collaborative" to false,
                "last_edited_by" to actor.uid,
                "updated_at" to now
            )
            if (cleanId.isBlank()) {
                data["owner_id"] = actor.uid
                data["created_at"] = now
            }
            val oldLinks = if (cleanId.isNotBlank()) {
                firestore.collection("playlist_songs").whereEqualTo("playlist_id", cleanId).get().await().documents
            } else {
                emptyList()
            }
            firestore.runBatch { batch ->
                batch.set(docRef, data, SetOptions.merge())
                oldLinks.forEach { link ->
                    if (link.getString("song_id") !in cleanSongIds) {
                        batch.delete(link.reference)
                    }
                }
                cleanSongIds.forEachIndexed { idx, sid ->
                    batch.set(
                        firestore.collection("playlist_songs").document("${docRef.id}__${sid}"),
                        mapOf(
                            "playlist_id" to docRef.id,
                            "song_id" to sid,
                            "position" to idx + 1,
                            "added_by" to actor.uid,
                            "added_at" to now
                        ),
                        SetOptions.merge()
                    )
                }
            }.await()
            recordAuditLog(
                actor = actor,
                action = "UPSERT_EDITORIAL_PLAYLIST",
                targetType = "playlist",
                targetId = docRef.id,
                summary = "Lưu playlist biên tập '$cleanName' (${cleanSongIds.size} bài)"
            )
            docRef.id
        }
    }

    suspend fun deleteEditorialPlaylist(playlistId: String): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val cleanId = playlistId.trim()
            val actor = accessControlManager.requireFresh(AppPermission.MANAGE_EDITORIAL_PLAYLISTS)
                ?: error(appLocaleManager.getString(R.string.gov_err_not_signed_in))

            val payload = JSONObject().put("playlistId", cleanId)
            when (val res = callCloudFunctionOrCheckNotDeployed("deleteEditorialPlaylist", payload)) {
                is CloudCallOutcome.Success -> return@runCatching
                is CloudCallOutcome.ServerRejected -> throw IllegalStateException(res.message)
                CloudCallOutcome.NotDeployed -> Unit
            }

            firestore.collection("playlists").document(cleanId).delete().await()
            val links = firestore.collection("playlist_songs").whereEqualTo("playlist_id", cleanId).get().await().documents
            if (links.isNotEmpty()) {
                firestore.runBatch { batch -> links.forEach { batch.delete(it.reference) } }.await()
            }
            recordAuditLog(
                actor = actor,
                action = "DELETE_EDITORIAL_PLAYLIST",
                targetType = "playlist",
                targetId = cleanId,
                summary = "Xóa playlist biên tập $cleanId"
            )
            Unit
        }
    }

    suspend fun loadHomeBanners(): Result<List<HomeBanner>> = withContext(Dispatchers.IO) {
        runCatching {
            accessControlManager.requireFresh(AppPermission.MANAGE_HOME_BANNERS)
            firestore.collection("home_banners")
                .limit(30)
                .get()
                .await()
                .documents
                .mapNotNull { it.toHomeBannerSafe() }
                .sortedByDescending { it.priority }
        }
    }

    /**
     * Kiểm tra thực tế trên Firestore để xác nhận đối tượng liên kết của từng banner có còn tồn tại & khả dụng không.
     */
    suspend fun resolveBannerTargets(banners: List<HomeBanner>): Map<String, BannerTargetStatus> =
        withContext(Dispatchers.IO) {
            coroutineScope {
                val linkedBanners = banners.filter { !it.isNewsBanner && !it.isPremiumBanner && it.targetId.isNotBlank() }
                if (linkedBanners.isEmpty()) return@coroutineScope emptyMap()

                suspend fun fetchDocsByIds(collection: String, ids: List<String>) =
                    ids.distinct().chunked(10).map { chunk ->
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

                val playlistsDeferred = async {
                    fetchDocsByIds(
                        "playlists",
                        linkedBanners.filter { it.normalizedTargetType == HomeBanner.TARGET_PLAYLIST }.map { it.targetId.trim() }
                    )
                }
                val albumsDeferred = async {
                    fetchDocsByIds(
                        "albums",
                        linkedBanners.filter { it.normalizedTargetType == HomeBanner.TARGET_ALBUM }.map { it.targetId.trim() }
                    )
                }
                val artistsDeferred = async {
                    fetchDocsByIds(
                        "artists",
                        linkedBanners.filter { it.normalizedTargetType == HomeBanner.TARGET_ARTIST }.map { it.targetId.trim() }
                    )
                }
                val songsDeferred = async {
                    fetchDocsByIds(
                        "songs",
                        linkedBanners.filter { it.normalizedTargetType == HomeBanner.TARGET_SONG }.map { it.targetId.trim() }
                    )
                }

                val playlistDocs = playlistsDeferred.await()
                val albumDocs = albumsDeferred.await()
                val artistDocs = artistsDeferred.await()
                val songDocs = songsDeferred.await()
                val parsedSongs = firestore.hydrateSongArtists(songDocs.values.mapNotNull { it.toSongSafe() })
                    .associateBy { it.id }

                linkedBanners.associate { banner ->
                    val tid = banner.targetId.trim()
                    val status = when (banner.normalizedTargetType) {
                        HomeBanner.TARGET_PLAYLIST -> {
                            val pl = playlistDocs[tid]?.toPlaylistSafe()
                            val directCover = pl?.coverUrl.orEmpty()
                            val resolvedCover = directCover.ifBlank {
                                resolvePlaylistFirstSongCover(tid, pl?.songIds.orEmpty())
                            }
                            BannerTargetStatus(
                                isAvailable = pl != null && pl.isPublic,
                                displayName = pl?.name.orEmpty(),
                                imageUrl = resolvedCover
                            )
                        }
                        HomeBanner.TARGET_ALBUM -> {
                            val alb = albumDocs[tid]?.toAlbumSafe()
                            BannerTargetStatus(
                                isAvailable = alb != null && alb.isPubliclyApproved,
                                displayName = alb?.title.orEmpty(),
                                imageUrl = alb?.coverUrl.orEmpty()
                            )
                        }
                        HomeBanner.TARGET_ARTIST -> {
                            val art = artistDocs[tid]?.toArtistSafe()
                            BannerTargetStatus(
                                isAvailable = art != null && art.name.isNotBlank(),
                                displayName = art?.name.orEmpty(),
                                imageUrl = art?.let { it.avatarUrl.ifBlank { it.coverUrl } }.orEmpty()
                            )
                        }
                        HomeBanner.TARGET_SONG -> {
                            val song = parsedSongs[tid] ?: songDocs[tid]?.toSongSafe()
                            BannerTargetStatus(
                                isAvailable = song != null && song.isPubliclyApproved,
                                displayName = song?.title.orEmpty(),
                                imageUrl = song?.coverUrl.orEmpty()
                            )
                        }
                        else -> BannerTargetStatus(isAvailable = false)
                    }
                    banner.id to status
                }
            }
        }

    suspend fun upsertHomeBanner(
        bannerId: String?,
        title: String,
        subtitle: String,
        detailContent: String = "",
        imageUrl: String,
        targetType: String,
        targetId: String,
        priority: Int,
        isActive: Boolean,
        attachmentUrl: String = "",
        attachmentName: String = "",
        attachmentMimeType: String = ""
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val cleanTitle = title.trim()
            require(cleanTitle.isNotBlank()) { appLocaleManager.getString(R.string.gov_err_banner_title_required) }
            val normalizedType = HomeBanner.normalizeTargetType(targetType)
            val cleanSubtitle = subtitle.trim()
            val cleanDetailContent = if (normalizedType == HomeBanner.TARGET_NEWS) detailContent.trim() else ""
            val cleanTargetId = if (normalizedType == HomeBanner.TARGET_NEWS) "" else targetId.trim()
            val cleanAttachmentUrl = if (normalizedType == HomeBanner.TARGET_NEWS) attachmentUrl.trim() else ""
            val cleanAttachmentName = if (normalizedType == HomeBanner.TARGET_NEWS) attachmentName.trim() else ""
            val cleanAttachmentMime = if (normalizedType == HomeBanner.TARGET_NEWS) attachmentMimeType.trim() else ""

            val resolvedImageUrl = if (normalizedType == HomeBanner.TARGET_NEWS) {
                require(cleanDetailContent.isNotBlank()) {
                    appLocaleManager.getString(R.string.gov_err_banner_detail_required)
                }
                imageUrl.trim()
            } else {
                require(cleanTargetId.isNotBlank()) {
                    appLocaleManager.getString(R.string.gov_err_banner_target_required)
                }
                verifyAndResolveBannerTargetImage(normalizedType, cleanTargetId).ifBlank { imageUrl.trim() }
            }

            val actor = accessControlManager.requireFresh(AppPermission.MANAGE_HOME_BANNERS)
                ?: error(appLocaleManager.getString(R.string.gov_err_not_signed_in))

            val cleanId = bannerId?.trim().orEmpty()
            val payload = JSONObject().apply {
                put("bannerId", cleanId)
                put("title", cleanTitle)
                put("subtitle", cleanSubtitle)
                put("detailContent", cleanDetailContent)
                put("imageUrl", resolvedImageUrl)
                put("attachmentUrl", cleanAttachmentUrl)
                put("attachmentName", cleanAttachmentName)
                put("attachmentMimeType", cleanAttachmentMime)
                put("targetType", normalizedType)
                put("targetId", cleanTargetId)
                put("priority", priority)
                put("isActive", isActive)
            }
            when (val res = callCloudFunctionOrCheckNotDeployed("upsertHomeBanner", payload)) {
                is CloudCallOutcome.Success -> {
                    val id = res.data.optString("bannerId")
                    if (id.isNotBlank()) return@runCatching id
                }
                is CloudCallOutcome.ServerRejected -> throw IllegalStateException(res.message)
                CloudCallOutcome.NotDeployed -> Unit
            }

            val docRef = if (cleanId.isBlank()) {
                firestore.collection("home_banners").document()
            } else {
                firestore.collection("home_banners").document(cleanId)
            }
            docRef.set(
                mapOf(
                    "id" to docRef.id,
                    "title" to cleanTitle,
                    "subtitle" to cleanSubtitle,
                    "detail_content" to cleanDetailContent,
                    "image_url" to resolvedImageUrl,
                    "attachment_url" to cleanAttachmentUrl,
                    "attachment_name" to cleanAttachmentName,
                    "attachment_mime_type" to cleanAttachmentMime,
                    "target_type" to normalizedType,
                    "target_id" to cleanTargetId,
                    "priority" to priority,
                    "is_active" to isActive,
                    "updated_by" to actor.uid,
                    "updated_at" to Timestamp.now()
                ),
                SetOptions.merge()
            ).await()
            recordAuditLog(
                actor = actor,
                action = "UPSERT_HOME_BANNER",
                targetType = "home_banner",
                targetId = docRef.id,
                summary = "Lưu banner trang chủ '$cleanTitle'"
            )
            docRef.id
        }
    }

    private suspend fun verifyAndResolveBannerTargetImage(targetType: String, targetId: String): String {
        val collection = when (targetType) {
            HomeBanner.TARGET_ALBUM -> "albums"
            HomeBanner.TARGET_ARTIST -> "artists"
            HomeBanner.TARGET_SONG -> "songs"
            else -> "playlists"
        }
        val doc = firestore.collection(collection).document(targetId).get().await()
        if (!doc.exists()) {
            throw IllegalArgumentException(appLocaleManager.getString(R.string.gov_err_banner_target_not_found))
        }
        return when (targetType) {
            HomeBanner.TARGET_ALBUM -> {
                val alb = doc.toAlbumSafe()
                if (alb == null || !alb.isPubliclyApproved) {
                    throw IllegalArgumentException(appLocaleManager.getString(R.string.gov_err_banner_target_unavailable))
                }
                alb.coverUrl
            }
            HomeBanner.TARGET_SONG -> {
                val rawSong = doc.toSongSafe()
                if (rawSong == null || !rawSong.isPubliclyApproved) {
                    throw IllegalArgumentException(appLocaleManager.getString(R.string.gov_err_banner_target_unavailable))
                }
                firestore.hydrateSongArtists(listOf(rawSong)).firstOrNull()?.coverUrl ?: rawSong.coverUrl
            }
            HomeBanner.TARGET_PLAYLIST -> {
                val pl = doc.toPlaylistSafe()
                if (pl == null || !pl.isPublic) {
                    throw IllegalArgumentException(appLocaleManager.getString(R.string.gov_err_banner_target_unavailable))
                }
                pl.coverUrl.ifBlank { resolvePlaylistFirstSongCover(targetId, pl.songIds) }
            }
            HomeBanner.TARGET_ARTIST -> {
                val art = doc.toArtistSafe()
                if (art == null || art.name.isBlank()) {
                    throw IllegalArgumentException(appLocaleManager.getString(R.string.gov_err_banner_target_unavailable))
                }
                art.avatarUrl.ifBlank { art.coverUrl }
            }
            else -> throw IllegalArgumentException(appLocaleManager.getString(R.string.gov_err_banner_target_unavailable))
        }
    }

    private suspend fun resolvePlaylistFirstSongCover(playlistId: String, fallbackSongIds: List<String>): String {
        val songIds = runCatching {
            firestore.collection("playlist_songs")
                .whereEqualTo("playlist_id", playlistId)
                .get()
                .await()
                .documents
                .sortedBy { (it.get("position") as? Number)?.toInt() ?: Int.MAX_VALUE }
                .mapNotNull { it.getString("song_id")?.takeIf(String::isNotBlank) }
        }.getOrDefault(emptyList()).ifEmpty { fallbackSongIds }
        val firstSongId = songIds.firstOrNull { it.isNotBlank() } ?: return ""
        val song = runCatching {
            firestore.collection("songs").document(firstSongId).get().await().toSongSafe()
        }.getOrNull() ?: return ""
        if (song.coverUrl.isNotBlank()) return song.coverUrl
        return firestore.hydrateSongArtists(listOf(song)).firstOrNull()?.coverUrl.orEmpty()
    }

    suspend fun deleteHomeBanner(bannerId: String): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val cleanId = bannerId.trim()
            val actor = accessControlManager.requireFresh(AppPermission.MANAGE_HOME_BANNERS)
                ?: error(appLocaleManager.getString(R.string.gov_err_not_signed_in))

            val payload = JSONObject().put("bannerId", cleanId)
            when (val res = callCloudFunctionOrCheckNotDeployed("deleteHomeBanner", payload)) {
                is CloudCallOutcome.Success -> return@runCatching
                is CloudCallOutcome.ServerRejected -> throw IllegalStateException(res.message)
                CloudCallOutcome.NotDeployed -> Unit
            }

            firestore.collection("home_banners").document(cleanId).delete().await()
            recordAuditLog(
                actor = actor,
                action = "DELETE_HOME_BANNER",
                targetType = "home_banner",
                targetId = cleanId,
                summary = "Xóa banner trang chủ $cleanId"
            )
            Unit
        }
    }

    suspend fun submitFeedbackReport(
        category: String,
        targetType: String,
        targetId: String,
        title: String,
        content: String,
        feedbackType: String = category,
        relatedSongId: String = ""
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val user = accessControlManager.requireFresh(AppPermission.SUBMIT_FEEDBACK_REPORT)
                ?: error(appLocaleManager.getString(R.string.gov_err_login_to_report))
            require(content.isNotBlank()) { appLocaleManager.getString(R.string.gov_err_empty_report) }
            val cleanType = feedbackType.trim().lowercase().ifBlank { category.ifBlank { "feedback" } }
            val cleanRelatedSongId = relatedSongId.trim().ifBlank {
                if (targetType.trim().lowercase() == "song") targetId.trim() else ""
            }
            if (cleanType == "song_issue") {
                require(cleanRelatedSongId.isNotBlank()) {
                    "Vui lòng chọn bài hát liên quan khi gửi báo lỗi bài hát."
                }
            }
            val docRef = firestore.collection("feedback_reports").document()
            val now = Timestamp.now()
            val payload = FirestoreSchemaGuard.assertSnakeCasePayload(
                mapOf(
                    "id" to docRef.id,
                    "user_id" to user.uid,
                    "feedback_type" to cleanType,
                    "category" to category.ifBlank { cleanType },
                    "target_type" to targetType.ifBlank { if (cleanRelatedSongId.isNotBlank()) "song" else "app" },
                    "target_id" to targetId.trim().ifBlank { cleanRelatedSongId },
                    "related_song_id" to cleanRelatedSongId.ifBlank { null },
                    "title" to title.trim(),
                    "content" to content.trim(),
                    "status" to ReportStatus.OPEN.key,
                    "resolution_note" to null,
                    "admin_reply" to null,
                    "handled_by" to null,
                    "created_at" to now,
                    "updated_at" to now
                ),
                "feedback_reports/${docRef.id}"
            )
            docRef.set(payload).await()
            docRef.id
        }
    }

    suspend fun submitArtistPublisherRevisionReport(
        songId: String,
        publisherId: String,
        songTitle: String,
        reason: String
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val user = accessControlManager.requireFresh(AppPermission.SUBMIT_FEEDBACK_REPORT)
                ?: error(appLocaleManager.getString(R.string.gov_err_login_to_report))
            val cleanSongId = songId.trim()
            val cleanPublisherId = publisherId.trim()
            val cleanReason = reason.trim()
            require(cleanSongId.isNotBlank()) { appLocaleManager.getString(R.string.gov_err_submission_not_found) }
            require(cleanPublisherId.isNotBlank()) { appLocaleManager.getString(R.string.gov_err_permission_denied) }
            require(cleanReason.isNotBlank()) { appLocaleManager.getString(R.string.gov_err_empty_report) }
            val docRef = firestore.collection("feedback_reports").document()
            val now = Timestamp.now()
            val payload = FirestoreSchemaGuard.assertSnakeCasePayload(
                mapOf(
                    "id" to docRef.id,
                    "user_id" to user.uid,
                    "feedback_type" to ARTIST_PUBLISHER_REVISION_TYPE,
                    "category" to ARTIST_PUBLISHER_REVISION_TYPE,
                    "target_type" to "song",
                    "target_id" to cleanSongId,
                    "related_song_id" to cleanSongId,
                    "publisher_id" to cleanPublisherId,
                    "title" to songTitle.trim(),
                    "content" to cleanReason,
                    "status" to ReportStatus.OPEN.key,
                    "resolution_note" to null,
                    "admin_reply" to null,
                    "handled_by" to null,
                    "created_at" to now,
                    "updated_at" to now
                ),
                "feedback_reports/${docRef.id}"
            )
            docRef.set(payload).await()
            val pubSnap = runCatching { firestore.collection("publishers").document(cleanPublisherId).get().await() }.getOrNull()
            val repUid = (pubSnap?.getString("representative_uid") ?: pubSnap?.getString("representativeUid")).orEmpty().trim()
            if (repUid.isNotBlank() && repUid != user.uid) {
                AppNotificationTriggers.notifySafely(
                    userNotificationRepository = userNotificationRepository,
                    targetUid = repUid,
                    source = FirestoreSchema.NotificationSources.GOVERNANCE,
                    request = PushNavigationRequest(
                        notificationId = "pub_rev_${docRef.id}",
                        category = PushNotificationCategory.ACCOUNT,
                        title = appLocaleManager.getString(R.string.notif_artist_report_title, songTitle.trim()),
                        body = appLocaleManager.getString(R.string.notif_artist_report_body, cleanReason),
                        songId = cleanSongId,
                        targetRoute = AppDestination.Governance.route
                    )
                )
            }
            docRef.id
        }
    }

    suspend fun loadPublisherArtistReports(publisherIds: List<String>): Result<List<FeedbackReport>> =
        withContext(Dispatchers.IO) {
            runGovernanceCatching {
                val cleanIds = publisherIds.map { it.trim() }.filter { it.isNotBlank() }.distinct().take(10)
                if (cleanIds.isEmpty()) return@runGovernanceCatching emptyList()
                firestore.collection("feedback_reports")
                    .whereIn("publisher_id", cleanIds)
                    .limit(100)
                    .get()
                    .await()
                    .documents
                    .mapNotNull { it.toFeedbackReportSafe() }
                    .filter { it.feedbackType == ARTIST_PUBLISHER_REVISION_TYPE || it.category == ARTIST_PUBLISHER_REVISION_TYPE }
                    .sortedByDescending { it.createdAt }
            }
        }

    suspend fun resolvePublisherArtistReport(
        reportId: String,
        replyNote: String
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runGovernanceCatching {
            val actor = accessControlManager.requireFresh(AppPermission.MANAGE_PUBLISHER_CONTENT)
                ?: error(appLocaleManager.getString(R.string.gov_err_not_signed_in))
            val summary = PermissionChecker.summarize(actor)
            val cleanReportId = reportId.trim()
            require(cleanReportId.isNotBlank()) { appLocaleManager.getString(R.string.gov_err_operation_failed) }
            val reportRef = firestore.collection("feedback_reports").document(cleanReportId)
            val snap = reportRef.get().await()
            val pubId = (snap.getString("publisher_id") ?: snap.getString("publisherId")).orEmpty().trim()
            if (AdminRole.ADMIN !in summary.adminRoles && pubId.isNotBlank() && pubId !in summary.activePublisherIds) {
                error(appLocaleManager.getString(R.string.gov_err_permission_denied))
            }
            val cleanReply = replyNote.trim()
            val updates = FirestoreSchemaGuard.assertSnakeCasePayload(
                mapOf(
                    "status" to ReportStatus.RESOLVED.key,
                    "resolution_note" to cleanReply.ifBlank { null },
                    "admin_reply" to cleanReply.ifBlank { null },
                    "handled_by" to actor.uid,
                    "updated_at" to Timestamp.now()
                ),
                "feedback_reports/$cleanReportId"
            )
            reportRef.update(updates).await()
            val reporterUid = (snap.getString("user_id") ?: snap.getString("reporterUid")).orEmpty().trim()
            val reportTitle = snap.getString("title").orEmpty().trim()
            if (reporterUid.isNotBlank() && reporterUid != actor.uid) {
                AppNotificationTriggers.notifySafely(
                    userNotificationRepository = userNotificationRepository,
                    targetUid = reporterUid,
                    source = FirestoreSchema.NotificationSources.GOVERNANCE,
                    request = PushNavigationRequest(
                        notificationId = "pub_rev_done_$cleanReportId",
                        category = PushNotificationCategory.ACCOUNT,
                        title = appLocaleManager.getString(R.string.notif_publisher_report_resolved_title, reportTitle),
                        body = appLocaleManager.getString(
                            R.string.notif_publisher_report_resolved_body,
                            cleanReply.ifBlank { appLocaleManager.getString(R.string.gov_pub_report_resolved_msg) }
                        ),
                        songId = snap.getString("related_song_id").orEmpty(),
                        targetRoute = AppDestination.Profile.route
                    )
                )
            }
            Unit
        }
    }

    suspend fun loadFeedbackReports(): Result<List<FeedbackReport>> = withContext(Dispatchers.IO) {
        runGovernanceCatching {
            accessControlManager.requireFresh(AppPermission.HANDLE_FEEDBACK_REPORTS)
            firestore.collection("feedback_reports")
                .orderBy("created_at", Query.Direction.DESCENDING)
                .limit(50)
                .get()
                .await()
                .documents
                .mapNotNull { it.toFeedbackReportSafe() }
        }
    }

    suspend fun handleFeedbackReport(
        reportId: String,
        status: ReportStatus,
        resolutionNote: String,
        adminReply: String = resolutionNote
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runGovernanceCatching {
            val actor = accessControlManager.requireFresh(AppPermission.HANDLE_FEEDBACK_REPORTS)
                ?: error(appLocaleManager.getString(R.string.gov_err_not_signed_in))

            val payload = JSONObject().apply {
                put("reportId", reportId)
                put("status", status.key)
                put("resolutionNote", resolutionNote.trim())
                put("adminReply", adminReply.trim())
            }
            when (val res = callCloudFunctionOrCheckNotDeployed("handleFeedbackReport", payload)) {
                is CloudCallOutcome.Success -> return@runGovernanceCatching
                is CloudCallOutcome.ServerRejected -> throw IllegalStateException(res.message)
                CloudCallOutcome.NotDeployed -> Unit
            }

            val reportSnap = runCatching {
                firestore.collection("feedback_reports").document(reportId).get().await()
            }.getOrNull()
            val cleanReply = adminReply.trim().ifBlank { resolutionNote.trim() }
            val reportUpdates = FirestoreSchemaGuard.assertSnakeCasePayload(
                mapOf(
                    "status" to status.key,
                    "resolution_note" to resolutionNote.trim().ifBlank { null },
                    "admin_reply" to cleanReply.ifBlank { null },
                    "handled_by" to actor.uid,
                    "updated_at" to Timestamp.now()
                ),
                "feedback_reports/$reportId"
            )
            firestore.collection("feedback_reports").document(reportId).update(reportUpdates).await()
            val statusLabel = appLocaleManager.getString(status.displayNameRes)
            val reportTitle = reportSnap?.getString("title")?.trim().orEmpty()
            recordAuditLog(
                actor = actor,
                action = "HANDLE_FEEDBACK_REPORT",
                targetType = "feedback_report",
                targetId = reportId,
                summary = buildString {
                    append("Xử lý phản hồi")
                    if (reportTitle.isNotBlank()) append(" '").append(reportTitle).append("'")
                    append(" · ").append(statusLabel)
                },
                details = mapOf("status" to status.key, "resolution_note" to resolutionNote.trim())
            )
            val reporterUid = (reportSnap?.getString("user_id") ?: reportSnap?.getString("userId"))
                .orEmpty()
                .trim()
            if (reporterUid.isNotBlank() && reporterUid != actor.uid && status != ReportStatus.OPEN) {
                val displayReportTitle = reportTitle.ifBlank { appLocaleManager.getString(R.string.gov_log_target_report) }
                val note = resolutionNote.trim()
                val body = if (note.isNotEmpty()) {
                    appLocaleManager.getString(R.string.notif_report_handled_body_note, statusLabel, note)
                } else {
                    appLocaleManager.getString(R.string.notif_report_handled_body, statusLabel)
                }
                AppNotificationTriggers.notifySafely(
                    userNotificationRepository = userNotificationRepository,
                    targetUid = reporterUid,
                    request = PushNavigationRequest(
                        notificationId = "report_${reportId}_${status.key}",
                        category = PushNotificationCategory.ACCOUNT,
                        title = appLocaleManager.getString(R.string.notif_report_handled_title, displayReportTitle),
                        body = body,
                        actorUid = actor.uid,
                        targetRoute = AppDestination.Settings.route
                    ),
                    source = ntu.ntth.grandsoniq.core.network.FirestoreSchema.NotificationSources.GOVERNANCE
                )
            }
            Unit
        }
    }

    // endregion

    // region Admin Operations

    // Publisher pickers and payment rows only display user identity, not role assignments.
    suspend fun loadUserDirectory(): Result<List<User>> = withContext(Dispatchers.IO) {
        runGovernanceCatching {
            accessControlManager.requireFresh(AppPermission.MANAGE_USERS_AND_ROLES)
            firestore.collection("users").limit(60).get().await().documents.mapNotNull { it.toUserSafe() }
        }
    }

    suspend fun loadManagedUsers(): Result<List<User>> = withContext(Dispatchers.IO) {
        runGovernanceCatching {
            accessControlManager.requireFresh(AppPermission.MANAGE_USERS_AND_ROLES)
            coroutineScope {
                val usersDeferred = async { firestore.collection("users").limit(60).get().await() }
                val rolesDeferred = async { firestore.collection("user_roles").limit(120).get().await() }
                val pubsDeferred = async { firestore.collection("publishers").limit(100).get().await() }
                val artistsDeferred = async { firestore.collection("artists").limit(200).get().await() }

                val users = usersDeferred.await().documents.mapNotNull { it.toUserSafe() }
                val rolesByUid = rolesDeferred.await().documents
                    .mapNotNull { it.toUserRoleSafe() }
                    .groupBy { it.userId }
                val pubsByRepUid = pubsDeferred.await().documents
                    .mapNotNull { it.toPublisherSafe() }
                    .groupBy { it.representativeUid }
                val artistsByOwnerUid = artistsDeferred.await().documents
                    .mapNotNull { it.toArtistSafe() }
                    .filter { it.ownerUid.isNotBlank() }
                    .groupBy { it.ownerUid }

                users.map { u ->
                    val hydratedRoles = rolesByUid[u.uid]?.map { it.roleCode }?.distinct() ?: u.adminRoles
                    val hydratedPubs = pubsByRepUid[u.uid].orEmpty()
                    val pubLogo = hydratedPubs.firstOrNull { !ntu.ntth.grandsoniq.core.model.isPlaceholderAvatarUrl(it.logoUrl) }?.logoUrl
                    val artistAvatar = artistsByOwnerUid[u.uid]
                        ?.firstOrNull { !ntu.ntth.grandsoniq.core.model.isPlaceholderAvatarUrl(it.avatarUrl) }
                        ?.avatarUrl
                    val resolvedAvatar = ntu.ntth.grandsoniq.core.model.pickRealAvatarUrl(
                        u.avatarUrl,
                        pubLogo,
                        artistAvatar
                    )
                    u.copy(
                        avatarUrl = resolvedAvatar,
                        adminRoles = hydratedRoles,
                        representedPublishers = hydratedPubs
                    )
                }
            }
        }
    }

    suspend fun setAccountLocked(
        targetUid: String,
        locked: Boolean,
        reason: String
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runGovernanceCatching {
            val actor = accessControlManager.requireFresh(AppPermission.LOCK_UNLOCK_ACCOUNTS)
                ?: error(appLocaleManager.getString(R.string.gov_err_not_signed_in))
            require(targetUid != actor.uid) { appLocaleManager.getString(R.string.gov_err_cannot_lock_self) }
            val cleanReason = reason.trim()
            if (locked) {
                require(cleanReason.isNotBlank()) { appLocaleManager.getString(R.string.gov_lock_reason_label) }
            }
            val nextStatus = if (locked) "locked" else "active"
            val payload = JSONObject().apply {
                put("targetUid", targetUid)
                put("accountStatus", nextStatus)
                put("lockReason", cleanReason)
            }
            when (val res = callCloudFunctionOrCheckNotDeployed("setAccountRoleAndTier", payload)) {
                is CloudCallOutcome.Success -> return@runGovernanceCatching
                is CloudCallOutcome.ServerRejected -> throw IllegalStateException(res.message)
                CloudCallOutcome.NotDeployed -> Unit
            }
            val targetLabel = resolveUserDisplayLabel(targetUid)
            val lockUpdates = FirestoreSchemaGuard.assertSnakeCasePayload(
                mapOf(
                    "account_status" to nextStatus,
                    "lock_reason" to if (locked) reason.trim() else null,
                    "locked_at" to if (locked) Timestamp.now() else null
                ),
                "users/$targetUid"
            )
            firestore.collection("users").document(targetUid).update(lockUpdates).await()
            recordAuditLog(
                actor = actor,
                action = if (locked) "LOCK_ACCOUNT" else "UNLOCK_ACCOUNT",
                targetType = "user",
                targetId = targetUid,
                summary = "${if (locked) "Khóa" else "Mở khóa"} tài khoản $targetLabel",
                details = mapOf("account_status" to nextStatus, "lock_reason" to reason.trim())
            )
            val lockTitle = if (locked) {
                appLocaleManager.getString(R.string.notif_account_locked_title)
            } else {
                appLocaleManager.getString(R.string.notif_account_unlocked_title)
            }
            val lockBody = when {
                locked && cleanReason.isNotEmpty() ->
                    appLocaleManager.getString(R.string.notif_account_locked_body_reason, cleanReason)
                locked ->
                    appLocaleManager.getString(R.string.notif_account_locked_body)
                else ->
                    appLocaleManager.getString(R.string.notif_account_unlocked_body)
            }
            AppNotificationTriggers.notifySafely(
                userNotificationRepository = userNotificationRepository,
                targetUid = targetUid,
                request = PushNavigationRequest(
                    notificationId = "status_${nextStatus}_${System.currentTimeMillis()}",
                    category = PushNotificationCategory.SECURITY,
                    title = lockTitle,
                    body = lockBody,
                    actorUid = actor.uid,
                    targetRoute = AppDestination.Profile.route,
                    isCritical = true
                ),
                source = ntu.ntth.grandsoniq.core.network.FirestoreSchema.NotificationSources.GOVERNANCE
            )
            Unit
        }
    }

    suspend fun setAccountSuspended(
        targetUid: String,
        suspended: Boolean,
        reason: String
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runGovernanceCatching {
            val actor = accessControlManager.requireFresh(AppPermission.LOCK_UNLOCK_ACCOUNTS)
                ?: error(appLocaleManager.getString(R.string.gov_err_not_signed_in))
            require(targetUid.isNotBlank()) { appLocaleManager.getString(R.string.gov_err_missing_uid) }
            require(targetUid != actor.uid) { appLocaleManager.getString(R.string.gov_err_cannot_lock_self) }

            val cleanReason = reason.trim()
            val nextStatus = if (suspended) "suspended" else "active"
            val targetLabel = resolveUserDisplayLabel(targetUid)
            val updates = FirestoreSchemaGuard.assertSnakeCasePayload(
                mapOf(
                    "account_status" to nextStatus,
                    "lock_reason" to if (suspended) cleanReason.ifBlank { null } else null,
                    "locked_at" to if (suspended) Timestamp.now() else null
                ),
                "users/$targetUid"
            )
            firestore.collection("users").document(targetUid).update(updates).await()
            recordAuditLog(
                actor = actor,
                action = if (suspended) "SUSPEND_ACCOUNT" else "ACTIVATE_ACCOUNT",
                targetType = "user",
                targetId = targetUid,
                summary = "${if (suspended) "Tạm đình chỉ" else "Kích hoạt lại"} tài khoản $targetLabel",
                details = buildMap {
                    put("account_status", nextStatus)
                    if (suspended && cleanReason.isNotBlank()) put("reason", cleanReason)
                }
            )
            val notifTitle = if (suspended) {
                appLocaleManager.getString(R.string.gov_notif_account_suspended_title)
            } else {
                appLocaleManager.getString(R.string.gov_notif_account_unsuspended_title)
            }
            val notifBody = when {
                suspended && cleanReason.isNotEmpty() ->
                    appLocaleManager.getString(R.string.gov_notif_account_suspended_body_reason, cleanReason)
                suspended ->
                    appLocaleManager.getString(R.string.gov_notif_account_suspended_body)
                else ->
                    appLocaleManager.getString(R.string.gov_notif_account_unsuspended_body)
            }
            AppNotificationTriggers.notifySafely(
                userNotificationRepository = userNotificationRepository,
                targetUid = targetUid,
                request = PushNavigationRequest(
                    notificationId = "status_${nextStatus}_${System.currentTimeMillis()}",
                    category = PushNotificationCategory.SECURITY,
                    title = notifTitle,
                    body = notifBody,
                    actorUid = actor.uid,
                    targetRoute = AppDestination.Profile.route,
                    isCritical = true
                ),
                source = ntu.ntth.grandsoniq.core.network.FirestoreSchema.NotificationSources.GOVERNANCE
            )
            Unit
        }
    }

    suspend fun createManagedAccount(
        email: String,
        password: String,
        displayName: String,
        roles: Set<AdminRole>,
        publisherName: String = "",
        avatarUrl: String = ""
    ): Result<String> = withContext(Dispatchers.IO) {
        runGovernanceCatching {
            val actor = accessControlManager.requireFresh(AppPermission.MANAGE_USERS_AND_ROLES)
                ?: error(appLocaleManager.getString(R.string.gov_err_not_signed_in))
            when (val assignCheck = PermissionChecker.check(actor, AppPermission.ASSIGN_REVOKE_ROLES)) {
                is ntu.ntth.grandsoniq.core.auth.PermissionCheckResult.Denied ->
                    throw PermissionDeniedException(assignCheck)
                ntu.ntth.grandsoniq.core.auth.PermissionCheckResult.Allowed -> Unit
            }

            val cleanEmail = email.trim().lowercase()
            val cleanPassword = password
            val cleanName = displayName.trim().ifBlank { cleanEmail.substringBefore('@') }
            require(cleanEmail.isNotBlank() && android.util.Patterns.EMAIL_ADDRESS.matcher(cleanEmail).matches()) {
                appLocaleManager.getString(R.string.gov_err_invalid_email)
            }
            require(cleanPassword.length >= 6) {
                appLocaleManager.getString(R.string.gov_err_password_short)
            }

            val roleKeys = roles.map { it.key }.sorted()
            val isPublisher = AdminRole.PUBLISHER in roles
            val isArtist = AdminRole.ARTIST in roles
            val cleanPubName = publisherName.trim().ifBlank { cleanName }
            val effectiveDisplayName = if (isPublisher) cleanPubName else cleanName
            val resolvedAvatarUrl = avatarUrl.trim()
            val payload = JSONObject().apply {
                put("email", cleanEmail)
                put("password", cleanPassword)
                put("displayName", effectiveDisplayName)
                put("roles", JSONArray(roleKeys))
                put("avatarUrl", resolvedAvatarUrl)
                if (isPublisher) {
                    put("publisherName", cleanPubName)
                }
                if (isArtist) {
                    put("artistName", cleanName)
                }
            }
            when (val res = callCloudFunctionOrCheckNotDeployed("adminCreateAccount", payload)) {
                is CloudCallOutcome.Success -> {
                    val uid = res.data.optString("uid")
                    if (uid.isNotBlank()) return@runGovernanceCatching uid
                }
                is CloudCallOutcome.ServerRejected -> throw IllegalStateException(res.message)
                CloudCallOutcome.NotDeployed -> Unit
            }

            val existing = firestore.collection("users")
                .whereEqualTo("email", cleanEmail)
                .limit(1)
                .get()
                .await()
            require(existing.isEmpty) {
                appLocaleManager.getString(R.string.gov_err_account_email_exists)
            }

            val existingUnownedArtistDoc = if (isArtist) {
                runCatching {
                    firestore.collection("artists")
                        .whereEqualTo("name_lowercase", cleanName.lowercase())
                        .limit(5)
                        .get()
                        .await()
                        .documents
                        .firstOrNull { doc ->
                            val owner = doc.getString("owner_uid")?.trim().orEmpty()
                            owner.isBlank()
                        }
                }.getOrNull()
            } else {
                null
            }
            val effectiveUserAvatarUrl = if (isArtist && resolvedAvatarUrl.isBlank()) {
                existingUnownedArtistDoc?.getString("avatar_url")?.trim().orEmpty()
            } else {
                resolvedAvatarUrl
            }

            val primaryApp = auth.app
            val tempAppName = "grandsoniq_provision_${System.currentTimeMillis()}"
            var tempApp: FirebaseApp? = null
            val newUid = try {
                val createdApp = FirebaseApp.initializeApp(
                    primaryApp.applicationContext,
                    primaryApp.options,
                    tempAppName
                )
                tempApp = createdApp
                val tempAuth = FirebaseAuth.getInstance(createdApp)
                val authResult = tempAuth.createUserWithEmailAndPassword(cleanEmail, cleanPassword).await()
                val createdUser = authResult.user
                    ?: error(appLocaleManager.getString(R.string.gov_err_missing_uid))
                runCatching {
                    val profileBuilder = UserProfileChangeRequest.Builder()
                        .setDisplayName(effectiveDisplayName)
                    if (effectiveUserAvatarUrl.isNotBlank()) {
                        profileBuilder.setPhotoUri(Uri.parse(effectiveUserAvatarUrl))
                    }
                    createdUser.updateProfile(profileBuilder.build()).await()
                }
                val createdUid = createdUser.uid
                tempAuth.signOut()
                createdUid
            } finally {
                runCatching { tempApp?.delete() }
            }

            val now = Timestamp.now()
            val linkedArtistId = when {
                !isArtist -> ""
                existingUnownedArtistDoc != null -> existingUnownedArtistDoc.id
                else -> firestore.collection("artists").document().id
            }
            val userPayload = FirestoreSchemaGuard.assertSnakeCasePayload(
                mapOf(
                    "id" to newUid,
                    "uid" to newUid,
                    "email" to cleanEmail,
                    "display_name" to effectiveDisplayName,
                    "avatar_url" to effectiveUserAvatarUrl,
                    "listening_tier" to "free",
                    "account_status" to "active",
                    "email_verified" to true,
                    "email_verified_at" to now,
                    "onboarding_status" to "completed",
                    "admin_roles" to roleKeys,
                    "managed_artist_ids" to if (linkedArtistId.isNotBlank()) listOf(linkedArtistId) else emptyList<String>(),
                    "created_at" to now,
                    "updated_at" to now
                ),
                "users/$newUid"
            )

            var createdPubId = ""
            firestore.runBatch { batch ->
                batch.set(firestore.collection("users").document(newUid), userPayload)
                roles.forEach { role ->
                    batch.set(
                        firestore.collection("user_roles").document("${newUid}__${role.key}"),
                        mapOf(
                            "user_id" to newUid,
                            "role_code" to role.key,
                            "granted_by" to actor.uid,
                            "granted_at" to now
                        ),
                        SetOptions.merge()
                    )
                }
                if (isArtist && linkedArtistId.isNotBlank()) {
                    val artistRef = firestore.collection("artists").document(linkedArtistId)
                    if (existingUnownedArtistDoc != null) {
                        val claimPayload = buildMap<String, Any> {
                            put("owner_uid", newUid)
                            if (resolvedAvatarUrl.isNotBlank()) {
                                put("avatar_url", resolvedAvatarUrl)
                            }
                            put("updated_at", now)
                        }
                        batch.set(
                            artistRef,
                            FirestoreSchemaGuard.assertSnakeCasePayload(claimPayload, "artists/$linkedArtistId"),
                            SetOptions.merge()
                        )
                    } else {
                        batch.set(
                            artistRef,
                            FirestoreSchemaGuard.assertSnakeCasePayload(
                                mapOf(
                                    "id" to linkedArtistId,
                                    "name" to cleanName,
                                    "name_lowercase" to cleanName.lowercase(),
                                    "bio" to "",
                                    "avatar_url" to resolvedAvatarUrl,
                                    "cover_url" to "",
                                    "is_verified" to false,
                                    "owner_uid" to newUid,
                                    "created_at" to now,
                                    "updated_at" to now
                                ),
                                "artists/$linkedArtistId"
                            )
                        )
                    }
                }
                if (isPublisher) {
                    val pubRef = firestore.collection("publishers").document()
                    createdPubId = pubRef.id
                    batch.set(
                        pubRef,
                        FirestoreSchemaGuard.assertSnakeCasePayload(
                            mapOf(
                                "id" to createdPubId,
                                "name" to cleanPubName,
                                "representative_uid" to newUid,
                                "logo_url" to resolvedAvatarUrl,
                                "is_verified" to true,
                                "status" to PublisherStatus.ACTIVE.key,
                                "created_at" to now,
                                "updated_at" to now
                            ),
                            "publishers/$createdPubId"
                        )
                    )
                }
            }.await()

            val roleNamesSummary = humanReadableRoles(roles)
            recordAuditLog(
                actor = actor,
                action = "ADMIN_CREATE_ACCOUNT",
                targetType = "user",
                targetId = newUid,
                summary = "Tạo tài khoản $cleanEmail ($roleNamesSummary)",
                details = buildMap {
                    put("email", cleanEmail)
                    put("roles", roleKeys.joinToString(","))
                    if (createdPubId.isNotBlank()) put("publisher_id", createdPubId)
                    if (linkedArtistId.isNotBlank()) put("artist_id", linkedArtistId)
                }
            )
            newUid
        }
    }

    suspend fun updateUserRoles(
        targetUid: String,
        roles: Set<AdminRole>,
        managedArtistIds: List<String>? = null
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runGovernanceCatching {
            val actor = accessControlManager.requireFresh(AppPermission.ASSIGN_REVOKE_ROLES)
                ?: error(appLocaleManager.getString(R.string.gov_err_not_signed_in))
            require(targetUid.isNotBlank()) { appLocaleManager.getString(R.string.gov_err_missing_uid) }
            val roleKeys = roles.map { it.key }.sorted()
            val cleanArtistIds = managedArtistIds?.map { it.trim() }?.filter { it.isNotBlank() }?.distinct()

            val payload = JSONObject().apply {
                put("targetUid", targetUid)
                put("roles", JSONArray(roleKeys))
                if (cleanArtistIds != null) {
                    put("managedArtistIds", JSONArray(cleanArtistIds))
                }
            }
            when (val res = callCloudFunctionOrCheckNotDeployed("setAccountRoleAndTier", payload)) {
                is CloudCallOutcome.Success -> return@runGovernanceCatching
                is CloudCallOutcome.ServerRejected -> throw IllegalStateException(res.message)
                CloudCallOutcome.NotDeployed -> Unit
            }

            val existing = firestore.collection("user_roles")
                .whereEqualTo("user_id", targetUid)
                .get()
                .await()
            val now = Timestamp.now()

            firestore.runBatch { batch ->
                existing.documents.forEach { doc ->
                    val role = doc.toUserRoleSafe()?.roleCode
                    if (role == null || role !in roles) {
                        batch.delete(doc.reference)
                    }
                }
                roles.forEach { role ->
                    val docRef = firestore.collection("user_roles").document("${targetUid}__${role.key}")
                    batch.set(
                        docRef,
                        mapOf(
                            "user_id" to targetUid,
                            "role_code" to role.key,
                            "granted_by" to actor.uid,
                            "granted_at" to now
                        ),
                        SetOptions.merge()
                    )
                }
                val userUpdates = mutableMapOf<String, Any>("admin_roles" to roleKeys)
                if (cleanArtistIds != null) {
                    userUpdates["managed_artist_ids"] = cleanArtistIds
                }
                FirestoreSchemaGuard.assertSnakeCasePayload(userUpdates, "users/$targetUid")
                batch.update(firestore.collection("users").document(targetUid), userUpdates)
                cleanArtistIds?.forEach { aid ->
                    batch.set(
                        firestore.collection("artists").document(aid),
                        mapOf("owner_uid" to targetUid),
                        SetOptions.merge()
                    )
                }
            }.await()
            val targetLabel = resolveUserDisplayLabel(targetUid)
            recordAuditLog(
                actor = actor,
                action = "ASSIGN_REVOKE_ROLES",
                targetType = "user",
                targetId = targetUid,
                summary = "Cập nhật vai trò (${humanReadableRoles(roles)}) cho $targetLabel",
                details = buildMap {
                    put("roles", roleKeys.joinToString(","))
                    if (cleanArtistIds != null) put("managed_artist_ids", cleanArtistIds.joinToString(","))
                }
            )
            val rolesBody = if (roles.isEmpty()) {
                appLocaleManager.getString(R.string.notif_roles_revoked_body)
            } else {
                val labels = roles.map { role ->
                    when (role) {
                        AdminRole.ARTIST -> appLocaleManager.getString(R.string.role_artist)
                        AdminRole.PUBLISHER -> appLocaleManager.getString(R.string.role_publisher)
                        AdminRole.EDITOR -> appLocaleManager.getString(R.string.role_editor)
                        AdminRole.ADMIN -> appLocaleManager.getString(R.string.role_admin)
                    }
                }.sorted().joinToString(", ")
                appLocaleManager.getString(R.string.notif_roles_updated_body, labels)
            }
            AppNotificationTriggers.notifySafely(
                userNotificationRepository = userNotificationRepository,
                targetUid = targetUid,
                request = PushNavigationRequest(
                    notificationId = "roles_${targetUid}_${roleKeys.joinToString("_").ifBlank { "none" }}_${System.currentTimeMillis()}",
                    category = PushNotificationCategory.ACCOUNT,
                    title = appLocaleManager.getString(R.string.notif_roles_updated_title),
                    body = rolesBody,
                    actorUid = actor.uid,
                    targetRoute = if (roles.isNotEmpty()) AppDestination.Governance.route else AppDestination.Profile.route
                ),
                source = ntu.ntth.grandsoniq.core.network.FirestoreSchema.NotificationSources.GOVERNANCE
            )
            Unit
        }
    }

    suspend fun loadAllPublishers(): Result<List<Publisher>> = withContext(Dispatchers.IO) {
        runGovernanceCatching {
            accessControlManager.requireFresh(AppPermission.MANAGE_PUBLISHERS)
            val rawPublishers = firestore.collection("publishers")
                .limit(100)
                .get()
                .await()
                .documents
                .mapNotNull { it.toPublisherSafe() }
            val repUidsNeedingLogo = rawPublishers
                .filter { ntu.ntth.grandsoniq.core.model.isPlaceholderAvatarUrl(it.logoUrl) && it.representativeUid.isNotBlank() }
                .map { it.representativeUid.trim() }
                .distinct()
            val repAvatarByUid = if (repUidsNeedingLogo.isNotEmpty()) {
                repUidsNeedingLogo.chunked(10).flatMap { chunk ->
                    runCatching {
                        firestore.collection("users")
                            .whereIn(com.google.firebase.firestore.FieldPath.documentId(), chunk)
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
                }.toMap()
            } else {
                emptyMap()
            }
            rawPublishers.map { pub ->
                val resolvedLogo = ntu.ntth.grandsoniq.core.model.pickRealAvatarUrl(
                    pub.logoUrl,
                    repAvatarByUid[pub.representativeUid.trim()]
                )
                if (resolvedLogo != pub.logoUrl) pub.copy(logoUrl = resolvedLogo) else pub
            }.sortedBy { it.name.lowercase() }
        }
    }

    suspend fun upsertPublisher(
        publisherId: String?,
        name: String,
        representativeUid: String,
        logoUrl: String,
        isVerified: Boolean,
        status: PublisherStatus
    ): Result<String> = withContext(Dispatchers.IO) {
        runGovernanceCatching {
            require(name.isNotBlank()) { appLocaleManager.getString(R.string.gov_err_empty_pub_name) }
            require(representativeUid.isNotBlank()) { appLocaleManager.getString(R.string.gov_err_missing_rep_uid) }
            val actor = accessControlManager.requireFresh(AppPermission.MANAGE_PUBLISHERS)
                ?: error(appLocaleManager.getString(R.string.gov_err_not_signed_in))

            val cleanRepUid = representativeUid.trim()
            val cleanLogo = logoUrl.trim()
            val docRef = if (publisherId.isNullOrBlank()) {
                firestore.collection("publishers").document()
            } else {
                firestore.collection("publishers").document(publisherId.trim())
            }
            val now = Timestamp.now()
            firestore.runBatch { batch ->
                batch.set(
                    docRef,
                    mapOf(
                        "id" to docRef.id,
                        "name" to name.trim(),
                        "representative_uid" to cleanRepUid,
                        "logo_url" to cleanLogo.ifBlank { null },
                        "is_verified" to isVerified,
                        "status" to status.key,
                        "created_at" to now
                    ),
                    SetOptions.merge()
                )
                if (cleanLogo.isNotBlank()) {
                    batch.set(
                        firestore.collection("users").document(cleanRepUid),
                        mapOf(
                            "avatar_url" to cleanLogo,
                            "updated_at" to now
                        ),
                        SetOptions.merge()
                    )
                }
                // Đảm bảo User đại diện có bản ghi role `publisher` trong `user_roles`
                batch.set(
                    firestore.collection("user_roles").document("${cleanRepUid}__publisher"),
                    mapOf(
                        "user_id" to cleanRepUid,
                        "role_code" to AdminRole.PUBLISHER.key,
                        "granted_by" to actor.uid,
                        "granted_at" to now
                    ),
                    SetOptions.merge()
                )
            }.await()
            catalogHydrator?.invalidate(publisherId = docRef.id)
            playlistSyncCoordinator.notifyLibraryRefreshNeeded()
            docRef.id
        }
    }

    suspend fun setPublisherStatus(
        publisherId: String,
        status: PublisherStatus,
        isVerified: Boolean
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runGovernanceCatching {
            val actor = accessControlManager.requireFresh(AppPermission.MANAGE_PUBLISHERS)
                ?: error(appLocaleManager.getString(R.string.gov_err_not_signed_in))
            val pubRef = firestore.collection("publishers").document(publisherId)
            val pubName = runCatching { pubRef.get().await().getString("name").orEmpty().trim() }.getOrDefault("")
            pubRef.update(
                mapOf(
                    "status" to status.key,
                    "is_verified" to isVerified,
                    "updated_at" to Timestamp.now()
                )
            ).await()
            val statusLabel = appLocaleManager.getString(status.displayNameRes)
            recordAuditLog(
                actor = actor,
                action = "SET_PUBLISHER_STATUS",
                targetType = "publisher",
                targetId = publisherId,
                summary = buildString {
                    append(if (status == PublisherStatus.ACTIVE) "Kích hoạt lại" else "Tạm đình chỉ")
                    append(" nhà phát hành")
                    if (pubName.isNotBlank()) append(" '").append(pubName).append("'")
                },
                details = mapOf("status" to statusLabel)
            )
            Unit
        }
    }

    suspend fun updateTierPolicies(config: TierQuotaConfig): Result<Unit> = withContext(Dispatchers.IO) {
        runGovernanceCatching {
            accessControlManager.requireFresh(AppPermission.CONFIGURE_TIER_QUOTAS)
            val nextVersion = config.version + 1L
            val appliedConfig = config.copy(
                guestPreviewSeconds = config.freePreviewSeconds,
                version = nextVersion,
                isFromServer = true
            )
            val payload = JSONObject().apply {
                put("guestPreviewSeconds", appliedConfig.guestPreviewSeconds)
                put("freePreviewSeconds", appliedConfig.freePreviewSeconds)
                put("freeDailySkipLimit", appliedConfig.freeDailySkipLimit)
                put("freeDailyAiPlaylistLimit", appliedConfig.freeDailyAiPlaylistLimit)
                put("premiumDailyAiPlaylistLimit", appliedConfig.premiumDailyAiPlaylistLimit)
                put("freeCanUseMusicDna", appliedConfig.freeCanUseMusicDna)
                put("freeCanCreateLiveJam", appliedConfig.freeCanCreateLiveJam)
                put("freeCanJoinLiveJam", appliedConfig.freeCanJoinLiveJam)
                put("freeCanMultiDeviceSync", appliedConfig.freeCanMultiDeviceSync)
                put("version", nextVersion)
            }
            when (val res = callCloudFunctionOrCheckNotDeployed("updateTierQuotaConfig", payload)) {
                is CloudCallOutcome.Success -> {
                    accessControlManager.applyTierConfigUpdate(appliedConfig)
                    accessControlManager.refreshTierPolicies()
                    return@runGovernanceCatching
                }
                is CloudCallOutcome.ServerRejected -> throw IllegalStateException(res.message)
                CloudCallOutcome.NotDeployed -> Unit
            }

            firestore.runBatch { batch ->
                batch.set(
                    firestore.collection("tier_policies").document("free"),
                    mapOf(
                        "tier_code" to "free",
                        "preview_seconds" to appliedConfig.freePreviewSeconds,
                        "daily_skip_limit" to appliedConfig.freeDailySkipLimit,
                        "daily_ai_playlist_limit" to appliedConfig.freeDailyAiPlaylistLimit,
                        "can_stream_normal" to (ntu.ntth.grandsoniq.core.audio.AudioQuality.NORMAL in appliedConfig.freeAllowedQualities),
                        "can_stream_high" to (ntu.ntth.grandsoniq.core.audio.AudioQuality.HIGH in appliedConfig.freeAllowedQualities),
                        "can_stream_lossless" to (ntu.ntth.grandsoniq.core.audio.AudioQuality.LOSSLESS in appliedConfig.freeAllowedQualities),
                        "can_create_live_jam" to appliedConfig.freeCanCreateLiveJam,
                        "can_join_live_jam" to appliedConfig.freeCanJoinLiveJam,
                        "can_use_music_dna" to appliedConfig.freeCanUseMusicDna,
                        "can_multi_device_sync" to appliedConfig.freeCanMultiDeviceSync,
                        "version" to nextVersion
                    ),
                    SetOptions.merge()
                )
                batch.set(
                    firestore.collection("tier_policies").document("premium"),
                    mapOf(
                        "tier_code" to "premium",
                        "preview_seconds" to appliedConfig.premiumPreviewSeconds,
                        "daily_ai_playlist_limit" to appliedConfig.premiumDailyAiPlaylistLimit,
                        "can_stream_normal" to (ntu.ntth.grandsoniq.core.audio.AudioQuality.NORMAL in appliedConfig.premiumAllowedQualities),
                        "can_stream_high" to (ntu.ntth.grandsoniq.core.audio.AudioQuality.HIGH in appliedConfig.premiumAllowedQualities),
                        "can_stream_lossless" to (ntu.ntth.grandsoniq.core.audio.AudioQuality.LOSSLESS in appliedConfig.premiumAllowedQualities),
                        "can_create_live_jam" to appliedConfig.premiumCanCreateLiveJam,
                        "can_join_live_jam" to appliedConfig.premiumCanJoinLiveJam,
                        "can_use_music_dna" to appliedConfig.premiumCanUseMusicDna,
                        "can_multi_device_sync" to appliedConfig.premiumCanMultiDeviceSync,
                        "version" to nextVersion
                    ),
                    SetOptions.merge()
                )
            }.await()
            accessControlManager.applyTierConfigUpdate(appliedConfig)
            val actor = accessControlManager.currentUser.value
            if (actor != null) {
                recordAuditLog(
                    actor = actor,
                    action = "UPDATE_TIER_POLICY",
                    targetType = "tier_policy",
                    targetId = "free_premium",
                    summary = "Cập nhật cấu hình gói dịch vụ (phiên bản $nextVersion)",
                    details = mapOf(
                        "free_daily_skip_limit" to config.freeDailySkipLimit,
                        "free_daily_ai_playlist_limit" to config.freeDailyAiPlaylistLimit,
                        "premium_daily_ai_playlist_limit" to config.premiumDailyAiPlaylistLimit
                    )
                )
            }
            Unit
        }
    }

    suspend fun loadAuditLogsPage(
        pageSize: Int = AUDIT_LOG_PAGE_SIZE,
        cursor: DocumentSnapshot? = null
    ): Result<AuditLogPage> = withContext(Dispatchers.IO) {
        runGovernanceCatching {
            accessControlManager.requireFresh(AppPermission.VIEW_AUDIT_LOGS)
            val boundedSize = pageSize.coerceIn(1, MAX_AUDIT_LOG_PAGE_SIZE)
            var query = firestore.collection("audit_logs")
                .orderBy("created_at", Query.Direction.DESCENDING)
            if (cursor != null) {
                query = query.startAfter(cursor)
            }
            val docs = query.limit((boundedSize + 1).toLong())
                .get()
                .await()
                .documents
            val hasMore = docs.size > boundedSize
            val pageDocs = docs.take(boundedSize)
            AuditLogPage(
                items = pageDocs.mapNotNull { it.toAuditLogSafe() },
                nextCursor = if (hasMore) pageDocs.lastOrNull() else null,
                hasMore = hasMore
            )
        }
    }

    suspend fun loadAuditLogs(limit: Long = AUDIT_LOG_PAGE_SIZE.toLong()): Result<List<AuditLogEntry>> =
        loadAuditLogsPage(pageSize = limit.toInt().coerceIn(1, MAX_AUDIT_LOG_PAGE_SIZE)).map { it.items }

    private suspend fun recordAuditLog(
        actor: User,
        action: String,
        targetType: String,
        targetId: String,
        summary: String,
        details: Map<String, Any?> = emptyMap()
    ) {
        runCatching {
            val docRef = firestore.collection("audit_logs").document()
            val payload = FirestoreSchemaGuard.assertSnakeCasePayload(
                mapOf(
                    "id" to docRef.id,
                    "actor_uid" to actor.uid,
                    "actor_email" to actor.email,
                    "actor_roles" to actor.adminRoles.map { it.key },
                    "action" to action,
                    "target_type" to targetType,
                    "target_id" to targetId,
                    "summary" to summary,
                    "details" to details,
                    "created_at" to Timestamp.now()
                ),
                "audit_logs/${docRef.id}"
            )
            docRef.set(payload).await()
        }
    }

    suspend fun loadSubscriptionsAndOrders(): Result<Pair<List<Subscription>, List<PaymentOrderRecord>>> =
        withContext(Dispatchers.IO) {
            runGovernanceCatching {
                accessControlManager.requireFresh(AppPermission.VIEW_SUBSCRIPTIONS_AND_ORDERS)
                coroutineScope {
                    val subsDeferred = async {
                        firestore.collection("subscriptions").limit(200).get().await()
                            .documents.mapNotNull { it.toSubscriptionSafe() }
                    }
                    val ordersDeferred = async {
                        firestore.collection("payment_orders").limit(200).get().await()
                            .documents.mapNotNull { it.toPaymentOrderSafe() }
                    }
                    subsDeferred.await() to ordersDeferred.await()
                }
            }
        }

    suspend fun cancelSubscription(subscriptionId: String, cancellationReason: String): Result<Unit> =
        withContext(Dispatchers.IO) {
            runGovernanceCatching {
                val actor = accessControlManager.requireRoles(
                    setOf(AdminRole.ADMIN),
                    appLocaleManager.getString(R.string.gov_sub_cancel_title)
                )
                val cleanId = subscriptionId.trim()
                val cleanReason = cancellationReason.trim()
                require(cleanId.isNotBlank()) { appLocaleManager.getString(R.string.gov_err_record_not_found) }
                require(cleanReason.isNotBlank()) { appLocaleManager.getString(R.string.gov_sub_cancel_reason_label) }

                val payload = JSONObject().apply {
                    put("subscriptionId", cleanId)
                    put("cancellationReason", cleanReason)
                }
                when (val res = callCloudFunctionOrCheckNotDeployed("adminCancelSubscription", payload)) {
                    is CloudCallOutcome.Success -> return@runGovernanceCatching
                    is CloudCallOutcome.ServerRejected -> throw IllegalStateException(res.message)
                    CloudCallOutcome.NotDeployed -> Unit
                }

                val subSnap = firestore.collection("subscriptions").document(cleanId).get().await()
                if (!subSnap.exists()) error(appLocaleManager.getString(R.string.gov_err_record_not_found))
                val targetUid = (subSnap.getString("user_id") ?: subSnap.getString("userId")).orEmpty().trim()
                val now = Timestamp.now()
                firestore.collection("subscriptions").document(cleanId).update(
                    FirestoreSchemaGuard.assertSnakeCasePayload(
                        mapOf(
                            "status" to "cancelled",
                            "cancelled_at" to now,
                            "cancellation_reason" to cleanReason,
                            "updated_at" to now
                        ),
                        "subscriptions/$cleanId"
                    )
                ).await()
                if (targetUid.isNotBlank()) {
                    runCatching {
                        firestore.collection("users").document(targetUid).update(
                            FirestoreSchemaGuard.assertSnakeCasePayload(
                                mapOf(
                                    "listening_tier" to "free",
                                    "premium_until" to null
                                ),
                                "users/$targetUid"
                            )
                        ).await()
                    }
                }
                recordAuditLog(
                    actor = actor,
                    action = "CANCEL_SUBSCRIPTION",
                    targetType = "subscription",
                    targetId = cleanId,
                    summary = "Hủy gói thuê bao $cleanId: $cleanReason"
                )
                Unit
            }
        }

    suspend fun loadGenresWithUsageCount(): Result<List<GenreItem>> = withContext(Dispatchers.IO) {
        runGovernanceCatching {
            accessControlManager.requireRoles(
                setOf(AdminRole.ADMIN, AdminRole.EDITOR, AdminRole.PUBLISHER, AdminRole.ARTIST),
                appLocaleManager.getString(R.string.gov_sub_genres)
            )
            coroutineScope {
                val genresDeferred = async { firestore.collection("genres").limit(100).get().await() }
                val songsDeferred = async { firestore.collection("songs").limit(500).get().await() }
                val usageByGenre = mutableMapOf<String, Int>()
                songsDeferred.await().documents.forEach { songDoc ->
                    val gid = (songDoc.getString("genre_id") ?: songDoc.getString("genreId"))
                        ?.trim()?.lowercase().orEmpty()
                    if (gid.isNotBlank()) usageByGenre[gid] = (usageByGenre[gid] ?: 0) + 1
                }
                val genres = genresDeferred.await().documents.mapNotNull { doc ->
                    val id = (doc.getString("id") ?: doc.id).trim().lowercase()
                    val name = doc.getString("name")?.trim().orEmpty().ifBlank { id }
                    id.takeIf { it.isNotBlank() }?.let {
                        GenreItem(id = it, name = name, songCount = usageByGenre[it] ?: 0)
                    }
                }.sortedBy { it.name.lowercase() }
                if (genres.isNotEmpty()) {
                    cachedGenrePairs = genres.map { it.id to it.name }
                    cachedGenresAtMs = System.currentTimeMillis()
                }
                genres
            }
        }
    }

    suspend fun upsertGenre(genreId: String, name: String): Result<String> = withContext(Dispatchers.IO) {
        runGovernanceCatching {
            val actor = accessControlManager.requireRoles(
                setOf(AdminRole.ADMIN),
                appLocaleManager.getString(R.string.gov_sub_genres)
            )
            val cleanName = name.trim()
            val cleanId = genreId.trim().ifBlank { cleanName }
                .lowercase()
                .replace(Regex("[^a-z0-9_]+"), "_")
                .trim('_')
            require(cleanId.isNotBlank() && cleanName.isNotBlank()) {
                appLocaleManager.getString(R.string.gov_err_invalid_genre)
            }
            val payload = JSONObject().apply {
                put("genreId", cleanId)
                put("name", cleanName)
            }
            when (val res = callCloudFunctionOrCheckNotDeployed("adminUpsertGenre", payload)) {
                is CloudCallOutcome.Success -> {
                    invalidateGenreCache()
                    return@runGovernanceCatching cleanId
                }
                is CloudCallOutcome.ServerRejected -> throw IllegalStateException(res.message)
                CloudCallOutcome.NotDeployed -> Unit
            }
            firestore.collection("genres").document(cleanId).set(
                FirestoreSchemaGuard.assertSnakeCasePayload(
                    mapOf(
                        "id" to cleanId,
                        "name" to cleanName,
                        "updated_at" to Timestamp.now()
                    ),
                    "genres/$cleanId"
                ),
                SetOptions.merge()
            ).await()
            invalidateGenreCache()
            recordAuditLog(
                actor = actor,
                action = "UPSERT_GENRE",
                targetType = "genre",
                targetId = cleanId,
                summary = "Lưu thể loại '$cleanName'"
            )
            cleanId
        }
    }

    suspend fun deleteGenre(genreId: String): Result<Unit> = withContext(Dispatchers.IO) {
        runGovernanceCatching {
            val actor = accessControlManager.requireRoles(
                setOf(AdminRole.ADMIN),
                appLocaleManager.getString(R.string.gov_sub_genres)
            )
            val cleanId = genreId.trim().lowercase()
            require(cleanId.isNotBlank()) { appLocaleManager.getString(R.string.gov_err_record_not_found) }
            val refCount = firestore.collection("songs")
                .whereEqualTo("genre_id", cleanId)
                .limit(20)
                .get()
                .await()
                .size()
            if (refCount > 0) {
                error(appLocaleManager.getString(R.string.gov_genre_in_use_delete_disabled, refCount))
            }
            val payload = JSONObject().apply { put("genreId", cleanId) }
            when (val res = callCloudFunctionOrCheckNotDeployed("adminDeleteGenre", payload)) {
                is CloudCallOutcome.Success -> {
                    invalidateGenreCache()
                    return@runGovernanceCatching
                }
                is CloudCallOutcome.ServerRejected -> throw IllegalStateException(res.message)
                CloudCallOutcome.NotDeployed -> Unit
            }
            firestore.collection("genres").document(cleanId).delete().await()
            invalidateGenreCache()
            recordAuditLog(
                actor = actor,
                action = "DELETE_GENRE",
                targetType = "genre",
                targetId = cleanId,
                summary = "Xóa thể loại '$cleanId'"
            )
            Unit
        }
    }

    suspend fun deletePublisher(publisherId: String): Result<Unit> = withContext(Dispatchers.IO) {
        runGovernanceCatching {
            val actor = accessControlManager.requireFresh(AppPermission.MANAGE_PUBLISHERS)
                ?: error(appLocaleManager.getString(R.string.gov_err_not_signed_in))
            val cleanId = publisherId.trim()
            require(cleanId.isNotBlank()) { appLocaleManager.getString(R.string.gov_err_record_not_found) }
            val snap = firestore.collection("publishers").document(cleanId).get().await()
            val pubName = snap.getString("name").orEmpty().trim()
            val repUid = (snap.getString("representative_uid") ?: snap.getString("representativeUid")).orEmpty().trim()
            firestore.collection("publishers").document(cleanId).delete().await()
            if (repUid.isNotBlank()) {
                runCatching {
                    firestore.collection("user_roles").document("${repUid}__publisher").delete().await()
                }
            }
            recordAuditLog(
                actor = actor,
                action = "DELETE_PUBLISHER",
                targetType = "publisher",
                targetId = cleanId,
                summary = "Xóa nhà phát hành ${pubName.ifBlank { cleanId }}"
            )
            Unit
        }
    }

    suspend fun loadTopCharts(limit: Int = 25): Result<List<Song>> = withContext(Dispatchers.IO) {
        runGovernanceCatching {
            accessControlManager.requireRoles(
                setOf(AdminRole.ADMIN, AdminRole.EDITOR, AdminRole.PUBLISHER, AdminRole.ARTIST),
                appLocaleManager.getString(R.string.gov_sub_charts)
            )
            val rawSongs = firestore.collection("songs")
                .whereEqualTo("moderation_status", ModerationStatus.APPROVED.key)
                .limit(200)
                .get()
                .await()
                .documents
                .mapNotNull { it.toSongSafe() }
                .sortedByDescending { it.playCount }
                .take(limit)
            val artistNames = firestore.collection("artists").limit(200).get().await()
                .documents.mapNotNull { it.toArtistSafe() }.associate { it.id to it.name }
            firestore.hydrateSongArtists(rawSongs, artistNames)
        }
    }

    suspend fun notifyArtistChartRankChanges(
        targetUid: String,
        artistId: String,
        changes: List<ArtistChartEntry>
    ) = withContext(Dispatchers.IO) {
        val cleanUid = targetUid.trim()
        val cleanArtistId = artistId.trim()
        if (cleanUid.isBlank() || cleanArtistId.isBlank()) return@withContext
        changes
            .filter { it.previousRank != null && it.rankDelta != 0 }
            .forEach { entry ->
                val prev = entry.previousRank ?: return@forEach
                val isUp = entry.rankDelta > 0
                val title = if (isUp) {
                    appLocaleManager.getString(R.string.notif_chart_rank_up_title, entry.song.title)
                } else {
                    appLocaleManager.getString(R.string.notif_chart_rank_down_title, entry.song.title)
                }
                val body = if (isUp) {
                    appLocaleManager.getString(R.string.notif_chart_rank_up_body, prev, entry.rank, entry.rankDelta)
                } else {
                    appLocaleManager.getString(R.string.notif_chart_rank_down_body, prev, entry.rank, -entry.rankDelta)
                }
                AppNotificationTriggers.notifySafely(
                    userNotificationRepository = userNotificationRepository,
                    targetUid = cleanUid,
                    request = PushNavigationRequest(
                        notificationId = "chart_${cleanArtistId}_${entry.song.id}_${prev}_to_${entry.rank}",
                        category = PushNotificationCategory.ACCOUNT,
                        title = title,
                        body = body,
                        songId = entry.song.id,
                        artistId = cleanArtistId,
                        targetRoute = AppDestination.Governance.route
                    ),
                    source = FirestoreSchema.NotificationSources.GOVERNANCE
                )
            }
    }

    suspend fun loadOpenLiveJamRooms(): Result<List<OpenLiveJamSummary>> = withContext(Dispatchers.IO) {
        runGovernanceCatching {
            accessControlManager.requireFresh(AppPermission.MONITOR_LIVE_JAM)
            val docs = firestore.collection("listening_rooms")
                .whereEqualTo("is_active", true)
                .limit(50)
                .get()
                .await()
                .documents
            val hostIds = docs.mapNotNull { (it.getString("host_id") ?: it.getString("hostId"))?.trim() }
                .filter { it.isNotBlank() }.distinct()
            val hostNames = if (hostIds.isNotEmpty()) {
                hostIds.chunked(10).flatMap { chunk ->
                    runCatching {
                        firestore.collection("users").whereIn(FieldPath.documentId(), chunk).get().await().documents
                    }.getOrDefault(emptyList())
                }.associate { d ->
                    d.id to (d.getString("display_name") ?: d.getString("displayName") ?: d.id)
                }
            } else emptyMap()
            docs.map { doc ->
                val hostId = (doc.getString("host_id") ?: doc.getString("hostId")).orEmpty()
                val members = (doc.get("member_ids") as? List<*>) ?: (doc.get("memberIds") as? List<*>) ?: emptyList<Any>()
                OpenLiveJamSummary(
                    roomId = doc.id,
                    title = doc.getString("name").orEmpty().ifBlank { "Live Jam" },
                    hostId = hostId,
                    hostName = hostNames[hostId].orEmpty().ifBlank { hostId },
                    memberCount = members.size,
                    maxMembers = (doc.getLong("max_members") ?: 6L).toInt(),
                    trackTitle = (doc.getString("track_title") ?: doc.getString("trackTitle")).orEmpty(),
                    isPlaying = doc.getBoolean("is_playing") ?: false,
                    updatedAtMs = doc.getLong("updated_at_ms") ?: doc.getLong("updatedAtMs") ?: 0L
                )
            }.sortedByDescending { it.updatedAtMs }
        }
    }

    suspend fun adminCloseLiveJamRoom(
        roomId: String,
        lockHost: Boolean = false,
        lockReason: String = ""
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runGovernanceCatching {
            val actor = accessControlManager.requireFresh(AppPermission.MONITOR_LIVE_JAM)
                ?: error(appLocaleManager.getString(R.string.gov_err_not_signed_in))
            val cleanRoomId = roomId.trim()
            require(cleanRoomId.isNotBlank()) { appLocaleManager.getString(R.string.gov_err_record_not_found) }
            val cleanLockReason = lockReason.trim()
            if (lockHost) {
                require(cleanLockReason.isNotBlank()) { appLocaleManager.getString(R.string.gov_lock_reason_label) }
            }
            val payload = JSONObject().apply {
                put("roomId", cleanRoomId)
                put("lockHost", lockHost)
                put("lockReason", cleanLockReason)
            }
            when (val res = callCloudFunctionOrCheckNotDeployed("adminCloseLiveJamRoom", payload)) {
                is CloudCallOutcome.Success -> return@runGovernanceCatching
                is CloudCallOutcome.ServerRejected -> throw IllegalStateException(res.message)
                CloudCallOutcome.NotDeployed -> Unit
            }
            val roomRef = firestore.collection("listening_rooms").document(cleanRoomId)
            val snap = roomRef.get().await()
            if (!snap.exists()) error(appLocaleManager.getString(R.string.gov_err_record_not_found))
            val hostId = (snap.getString("host_id") ?: snap.getString("hostId")).orEmpty().trim()
            roomRef.update(
                FirestoreSchemaGuard.assertSnakeCasePayload(
                    mapOf(
                        "is_active" to false,
                        "is_playing" to false,
                        "updated_at_ms" to System.currentTimeMillis()
                    ),
                    "listening_rooms/$cleanRoomId"
                )
            ).await()
            if (lockHost && hostId.isNotBlank() && hostId != actor.uid) {
                setAccountLocked(hostId, true, cleanLockReason)
            }
            recordAuditLog(
                actor = actor,
                action = "ADMIN_CLOSE_LIVE_JAM",
                targetType = "listening_room",
                targetId = cleanRoomId,
                summary = "Đóng phòng Live Jam $cleanRoomId${if (lockHost) " và khóa chủ phòng" else ""}"
            )
            Unit
        }
    }

    suspend fun loadDataExportLogs(): Result<List<DataExportLogEntry>> = withContext(Dispatchers.IO) {
        runGovernanceCatching {
            accessControlManager.requireFresh(AppPermission.VIEW_DATA_EXPORT_LOGS)
            firestore.collection("data_export_logs")
                .orderBy("created_at", Query.Direction.DESCENDING)
                .limit(50)
                .get()
                .await()
                .documents
                .map { doc ->
                    val rawUid = doc.getString("user_id").orEmpty()
                    val anonymized = if (rawUid.length > 6) "${rawUid.take(3)}***${rawUid.takeLast(2)}" else "user***"
                    DataExportLogEntry(
                        id = doc.id,
                        userId = anonymized,
                        format = doc.getString("format").orEmpty().ifBlank { "json" },
                        scope = doc.getString("scope").orEmpty().ifBlank { "personal" },
                        status = doc.getString("status").orEmpty().ifBlank { "completed" },
                        createdAt = doc.get("created_at").toEpochMillis()
                    )
                }
        }
    }

    // endregion

    private sealed interface CloudCallOutcome {
        data class Success(val data: JSONObject) : CloudCallOutcome
        data class ServerRejected(val message: String) : CloudCallOutcome
        data object NotDeployed : CloudCallOutcome
    }

    private suspend fun callCloudFunctionOrCheckNotDeployed(
        functionName: String,
        payload: JSONObject
    ): CloudCallOutcome = withContext(Dispatchers.IO) {
        try {
            val projectId = FirebaseApp.getInstance().options.projectId
                ?.takeIf { it.isNotBlank() }
                ?: return@withContext CloudCallOutcome.NotDeployed
            val token = auth.currentUser?.getIdToken(false)?.await()?.token
                ?: return@withContext CloudCallOutcome.ServerRejected(appLocaleManager.getString(R.string.gov_err_not_logged_in_short))
            val url = URL("https://$FUNCTIONS_REGION-$projectId.cloudfunctions.net/$functionName")
            val conn = (url.openConnection() as HttpURLConnection).apply {
                connectTimeout = 6_000
                readTimeout = 8_000
                requestMethod = "POST"
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
                setRequestProperty("Authorization", "Bearer $token")
            }
            try {
                val wrapped = JSONObject().put("data", payload).toString()
                conn.outputStream.use { it.write(wrapped.toByteArray(Charsets.UTF_8)) }
                val code = conn.responseCode
                if (code == HttpURLConnection.HTTP_NOT_FOUND) {
                    return@withContext CloudCallOutcome.NotDeployed
                }
                if (code !in 200..299) {
                    if (code >= 500) {
                        return@withContext CloudCallOutcome.ServerRejected(
                            appLocaleManager.getString(R.string.gov_err_server_busy)
                        )
                    }
                    val errBody = runCatching {
                        conn.errorStream?.bufferedReader()?.use { it.readText() }.orEmpty()
                    }.getOrDefault("")
                    val message = runCatching {
                        JSONObject(errBody).optJSONObject("error")?.optString("message").orEmpty()
                    }.getOrDefault("")
                    val friendly = sanitizeUserFacingMessage(message)
                        .ifBlank { appLocaleManager.getString(R.string.gov_err_server_http, code) }
                    return@withContext CloudCallOutcome.ServerRejected(friendly)
                }
                val body = conn.inputStream.bufferedReader().use { it.readText() }
                val parsed = JSONObject(body)
                CloudCallOutcome.Success(parsed.optJSONObject("result") ?: parsed)
            } finally {
                conn.disconnect()
            }
        } catch (_: Exception) {
            CloudCallOutcome.NotDeployed
        }
    }

    private suspend fun <T> runGovernanceCatching(block: suspend () -> T): Result<T> {
        return try {
            Result.success(block())
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (throwable: Throwable) {
            Result.failure(mapGovernanceError(throwable))
        }
    }

    private fun mapGovernanceError(throwable: Throwable): Throwable = when (throwable) {
        is PermissionDeniedException -> throwable
        is IllegalArgumentException -> {
            val clean = sanitizeUserFacingMessage(throwable.message.orEmpty())
            IllegalArgumentException(clean.ifBlank { appLocaleManager.getString(R.string.gov_err_operation_failed) })
        }
        is FirebaseAuthException -> {
            val resId = when (throwable.errorCode) {
                "ERROR_EMAIL_ALREADY_IN_USE" -> R.string.gov_err_account_email_exists
                "ERROR_WEAK_PASSWORD" -> R.string.gov_err_password_short
                "ERROR_INVALID_EMAIL" -> R.string.gov_err_invalid_email
                "ERROR_NETWORK_REQUEST_FAILED" -> R.string.gov_err_network_unavailable
                else -> R.string.gov_err_operation_failed
            }
            IllegalStateException(appLocaleManager.getString(resId))
        }
        is FirebaseFirestoreException -> {
            val resId = when (throwable.code) {
                FirebaseFirestoreException.Code.PERMISSION_DENIED -> R.string.gov_err_permission_denied
                FirebaseFirestoreException.Code.UNAUTHENTICATED -> R.string.gov_err_not_signed_in
                FirebaseFirestoreException.Code.UNAVAILABLE,
                FirebaseFirestoreException.Code.DEADLINE_EXCEEDED -> R.string.gov_err_network_unavailable
                FirebaseFirestoreException.Code.NOT_FOUND -> R.string.gov_err_record_not_found
                FirebaseFirestoreException.Code.ALREADY_EXISTS -> R.string.gov_err_already_exists
                else -> R.string.gov_err_operation_failed
            }
            IllegalStateException(appLocaleManager.getString(resId))
        }
        is IOException -> IllegalStateException(appLocaleManager.getString(R.string.gov_err_network_unavailable))
        else -> {
            val clean = sanitizeUserFacingMessage(throwable.message.orEmpty())
            IllegalStateException(clean.ifBlank { appLocaleManager.getString(R.string.gov_err_operation_failed) })
        }
    }

    private fun sanitizeUserFacingMessage(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.isBlank()) return ""
        val looksTechnical = trimmed.contains("PERMISSION_DENIED", ignoreCase = true) ||
            trimmed.contains("FAILED_PRECONDITION", ignoreCase = true) ||
            trimmed.contains("Firestore", ignoreCase = true) ||
            trimmed.contains("Firebase", ignoreCase = true) ||
            trimmed.contains("Cloud Function", ignoreCase = true) ||
            trimmed.contains("Exception", ignoreCase = true) ||
            trimmed.contains("tier_policies") ||
            trimmed.contains("user_roles") ||
            trimmed.contains("account_status") ||
            trimmed.contains("feedback_reports") ||
            trimmed.contains("audit_logs")
        if (looksTechnical) {
            return appLocaleManager.getString(R.string.gov_err_operation_failed)
        }
        return trimmed
    }

    private suspend fun resolveUserDisplayLabel(targetUid: String): String {
        val snap = runCatching {
            firestore.collection("users").document(targetUid).get().await()
        }.getOrNull()
        val email = snap?.getString("email")?.trim().orEmpty()
        val displayName = (snap?.getString("display_name") ?: snap?.getString("displayName"))?.trim().orEmpty()
        return email.ifBlank { displayName }.ifBlank { "người dùng" }
    }

    private fun humanReadableRoles(roles: Set<AdminRole>): String {
        if (roles.isEmpty()) return appLocaleManager.getString(R.string.gov_user_filter_listeners)
        return roles.map { role ->
            when (role) {
                AdminRole.ARTIST -> appLocaleManager.getString(R.string.role_artist)
                AdminRole.PUBLISHER -> appLocaleManager.getString(R.string.role_publisher)
                AdminRole.EDITOR -> appLocaleManager.getString(R.string.role_editor)
                AdminRole.ADMIN -> appLocaleManager.getString(R.string.role_admin)
            }
        }.sorted().joinToString(", ")
    }

    companion object {
        const val AUDIT_LOG_PAGE_SIZE = 10
        const val ARTIST_PUBLISHER_REVISION_TYPE = "artist_publisher_revision"
        private const val MAX_AUDIT_LOG_PAGE_SIZE = 50
        private const val GENRE_CACHE_TTL_MS = 300_000L
        private const val FUNCTIONS_REGION = "us-central1"

        internal fun normalizeSongDuplicateKey(value: String): String =
            value.trim().replace(Regex("\\s+"), " ").lowercase()

        internal fun isDuplicateSongMatch(
            existing: Song,
            title: String,
            targetArtistIds: List<String>,
            targetArtistName: String
        ): Boolean {
            if (existing.moderationStatus == ModerationStatus.REJECTED ||
                existing.moderationStatus == ModerationStatus.REMOVED
            ) {
                return false
            }
            val normalizedTitle = normalizeSongDuplicateKey(title)
            if (normalizedTitle.isBlank() || normalizeSongDuplicateKey(existing.title) != normalizedTitle) {
                return false
            }
            val cleanTargetIds = targetArtistIds.map { it.trim() }.filter { it.isNotBlank() }.distinct()
            val normalizedTargetArtist = normalizeSongDuplicateKey(targetArtistName)
            val existingArtistIds = existing.resolvedArtistIds()
            val sameArtistById = cleanTargetIds.isNotEmpty() &&
                existingArtistIds.isNotEmpty() &&
                existingArtistIds.toSet() == cleanTargetIds.toSet()
            val sameArtistByName = normalizedTargetArtist.isNotBlank() &&
                existing.artistName.isNotBlank() &&
                normalizeSongDuplicateKey(existing.artistName) == normalizedTargetArtist
            return sameArtistById || sameArtistByName
        }
    }
}
