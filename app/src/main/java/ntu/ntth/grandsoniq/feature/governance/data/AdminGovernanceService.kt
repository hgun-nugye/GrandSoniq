package ntu.ntth.grandsoniq.feature.governance.data

import com.google.firebase.FirebaseApp
import com.google.firebase.Timestamp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.SetOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import ntu.ntth.grandsoniq.R
import ntu.ntth.grandsoniq.core.auth.AccessControlManager
import ntu.ntth.grandsoniq.core.auth.AdminRole
import ntu.ntth.grandsoniq.core.auth.AppPermission
import ntu.ntth.grandsoniq.core.auth.PermissionDeniedException
import ntu.ntth.grandsoniq.core.auth.PermissionChecker
import ntu.ntth.grandsoniq.core.auth.TierQuotaConfig
import ntu.ntth.grandsoniq.core.locale.AppLocaleManager
import ntu.ntth.grandsoniq.core.model.Artist
import ntu.ntth.grandsoniq.core.model.CatalogSubmission
import ntu.ntth.grandsoniq.core.model.FeedbackReport
import ntu.ntth.grandsoniq.core.model.ModerationStatus
import ntu.ntth.grandsoniq.core.model.PaymentOrderRecord
import ntu.ntth.grandsoniq.core.model.Publisher
import ntu.ntth.grandsoniq.core.model.PublisherAnalyticsSummary
import ntu.ntth.grandsoniq.core.model.PublisherStatus
import ntu.ntth.grandsoniq.core.model.ReportStatus
import ntu.ntth.grandsoniq.core.model.Subscription
import ntu.ntth.grandsoniq.core.model.User
import ntu.ntth.grandsoniq.core.network.toAlbumSafe
import ntu.ntth.grandsoniq.core.network.toArtistSafe
import ntu.ntth.grandsoniq.core.network.toFeedbackReportSafe
import ntu.ntth.grandsoniq.core.network.toPaymentOrderSafe
import ntu.ntth.grandsoniq.core.network.toPublisherSafe
import ntu.ntth.grandsoniq.core.network.toSongSafe
import ntu.ntth.grandsoniq.core.network.toSubscriptionSafe
import ntu.ntth.grandsoniq.core.network.toUserRoleSafe
import ntu.ntth.grandsoniq.core.network.toUserSafe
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
@Singleton
class AdminGovernanceService @Inject constructor(
    private val accessControlManager: AccessControlManager,
    private val appLocaleManager: AppLocaleManager,
    private val auth: FirebaseAuth,
    private val firestore: FirebaseFirestore
) {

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
            require(publisherId.isNotBlank()) { appLocaleManager.getString(R.string.gov_err_missing_pub_id) }
            require(name.isNotBlank()) { appLocaleManager.getString(R.string.gov_err_empty_pub_name) }
            accessControlManager.requireFresh(
                permission = AppPermission.MANAGE_OWN_PUBLISHER_PROFILE,
                targetPublisherId = publisherId
            )

            val payload = JSONObject().apply {
                put("publisherId", publisherId)
                put("name", name.trim())
                if (!logoUrl.isNullOrBlank()) put("logoUrl", logoUrl.trim())
            }
            when (val res = callCloudFunctionOrCheckNotDeployed("updatePublisherProfile", payload)) {
                is CloudCallOutcome.Success -> return@runCatching
                is CloudCallOutcome.ServerRejected -> throw IllegalStateException(res.message)
                CloudCallOutcome.NotDeployed -> Unit
            }

            val updates = mutableMapOf<String, Any?>("name" to name.trim())
            if (logoUrl != null) {
                updates["logo_url"] = logoUrl.trim().ifBlank { null }
            }
            firestore.collection("publishers").document(publisherId).update(updates).await()
            Unit
        }
    }

    suspend fun submitSongForReview(
        publisherId: String,
        artistId: String,
        title: String,
        genreId: String,
        audioUrl: String,
        coverUrl: String,
        isPremium: Boolean = false
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            require(title.isNotBlank()) { appLocaleManager.getString(R.string.gov_err_empty_song_title) }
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

            val uid = freshUser.uid
            val cleanGenreId = genreId.trim().lowercase().ifBlank { "vpop" }
            val cleanArtistId = artistId.trim()

            val payload = JSONObject().apply {
                put("publisherId", publisherId)
                put("artistId", cleanArtistId)
                put("title", title.trim())
                put("genreId", cleanGenreId)
                put("audioUrl", audioUrl.trim())
                put("coverUrl", coverUrl.trim())
                put("isPremium", isPremium)
            }
            when (val res = callCloudFunctionOrCheckNotDeployed("submitPublisherSong", payload)) {
                is CloudCallOutcome.Success -> {
                    val id = res.data.optString("songId")
                    if (id.isNotBlank()) return@runCatching id
                }
                is CloudCallOutcome.ServerRejected -> throw IllegalStateException(res.message)
                CloudCallOutcome.NotDeployed -> Unit
            }

            val docRef = firestore.collection("songs").document()
            val songId = docRef.id
            val now = Timestamp.now()

            firestore.runBatch { batch ->
                batch.set(
                    docRef,
                    hashMapOf(
                        "id" to songId,
                        "title" to title.trim(),
                        "genre_id" to cleanGenreId,
                        "album_id" to null,
                        "track_number" to 0,
                        "publisher_id" to publisherId,
                        "cover_url" to coverUrl.trim().ifBlank { null },
                        "duration_ms" to 210_000L,
                        "play_count" to 0L,
                        "lyrics" to "",
                        "is_premium" to isPremium,
                        "moderation_status" to ModerationStatus.PENDING.key,
                        "submitted_by_uid" to uid,
                        "reviewed_by" to null,
                        "reviewed_at" to null,
                        "review_note" to null,
                        "created_at" to now
                    )
                )
                if (cleanArtistId.isNotBlank()) {
                    batch.set(
                        firestore.collection("song_artists").document("${songId}__${cleanArtistId}"),
                        mapOf(
                            "song_id" to songId,
                            "artist_id" to cleanArtistId,
                            "role" to "main",
                            "position" to 1
                        )
                    )
                }
                val cleanAudio = audioUrl.trim()
                if (cleanAudio.isNotBlank()) {
                    batch.set(
                        firestore.collection("song_audio_tiers").document(songId),
                        mapOf(
                            "song_id" to songId,
                            "normal_url" to cleanAudio,
                            "high_url" to cleanAudio,
                            "lossless_url" to null,
                            "updated_at" to now
                        )
                    )
                }
            }.await()
            songId
        }
    }

    suspend fun submitAlbumForReview(
        publisherId: String,
        artistId: String,
        title: String,
        coverUrl: String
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

            val cleanArtistId = artistId.trim()
            val payload = JSONObject().apply {
                put("publisherId", publisherId)
                put("artistId", cleanArtistId)
                put("title", title.trim())
                put("coverUrl", coverUrl.trim())
            }
            when (val res = callCloudFunctionOrCheckNotDeployed("submitPublisherAlbum", payload)) {
                is CloudCallOutcome.Success -> {
                    val id = res.data.optString("albumId")
                    if (id.isNotBlank()) return@runCatching id
                }
                is CloudCallOutcome.ServerRejected -> throw IllegalStateException(res.message)
                CloudCallOutcome.NotDeployed -> Unit
            }

            val docRef = firestore.collection("albums").document()
            val now = Timestamp.now()
            docRef.set(
                hashMapOf(
                    "id" to docRef.id,
                    "title" to title.trim(),
                    "artist_id" to cleanArtistId.ifBlank { null },
                    "publisher_id" to publisherId,
                    "cover_url" to coverUrl.trim().ifBlank { null },
                    "release_date" to now,
                    "moderation_status" to ModerationStatus.PENDING.key,
                    "submitted_by_uid" to freshUser.uid,
                    "reviewed_by" to null,
                    "reviewed_at" to null,
                    "review_note" to null,
                    "created_at" to now
                )
            ).await()
            docRef.id
        }
    }

    suspend fun loadMyPublisherOverview(): Result<Pair<List<PublisherAnalyticsSummary>, List<CatalogSubmission>>> =
        withContext(Dispatchers.IO) {
            runCatching {
                val user = accessControlManager.requireFresh(AppPermission.VIEW_OWN_PUBLISHER_ANALYTICS)
                    ?: error(appLocaleManager.getString(R.string.gov_err_not_signed_in))
                val publishers = if (user.representedPublishers.isNotEmpty()) {
                    user.representedPublishers
                } else {
                    loadMyPublishers().getOrThrow()
                }
                if (publishers.isEmpty()) {
                    return@runCatching emptyList<PublisherAnalyticsSummary>() to emptyList()
                }

                val pubIds = publishers.map { it.id }.take(10)
                val songDocs = firestore.collection("songs")
                    .whereIn("publisher_id", pubIds)
                    .get()
                    .await()
                    .documents
                    .mapNotNull { it.toSongSafe() }
                val albumDocs = firestore.collection("albums")
                    .whereIn("publisher_id", pubIds)
                    .get()
                    .await()
                    .documents
                    .mapNotNull { it.toAlbumSafe() }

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
                    CatalogSubmission(
                        id = s.id,
                        type = "song",
                        title = s.title,
                        publisherId = s.publisherId,
                        publisherName = pubNames[s.publisherId].orEmpty(),
                        artistId = s.artistId,
                        artistName = s.artistName,
                        submittedByUid = s.submittedByUid,
                        moderationStatus = s.moderationStatus,
                        reviewedBy = s.reviewedBy,
                        reviewedAt = s.reviewedAt,
                        reviewNote = s.reviewNote,
                        playCount = s.playCount,
                        createdAt = s.createdAt
                    )
                } + albumDocs.map { a ->
                    CatalogSubmission(
                        id = a.id,
                        type = "album",
                        title = a.title,
                        publisherId = a.publisherId,
                        publisherName = pubNames[a.publisherId].orEmpty(),
                        artistId = a.artistId,
                        artistName = a.artistName,
                        submittedByUid = a.submittedByUid,
                        moderationStatus = a.moderationStatus,
                        reviewedBy = a.reviewedBy,
                        reviewedAt = a.reviewedAt,
                        reviewNote = a.reviewNote,
                        playCount = 0L,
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
            val publishers = firestore.collection("publishers")
                .limit(100)
                .get()
                .await()
                .documents
                .mapNotNull { it.toPublisherSafe() }
                .associateBy { it.id }

            val pendingValues = listOf("pending", "pending_review", "rejected")
            val pendingSongs = firestore.collection("songs")
                .whereIn("moderation_status", pendingValues)
                .limit(40)
                .get()
                .await()
                .documents
                .mapNotNull { it.toSongSafe() }
                .map { s ->
                    CatalogSubmission(
                        id = s.id,
                        type = "song",
                        title = s.title,
                        publisherId = s.publisherId,
                        publisherName = publishers[s.publisherId]?.name ?: s.publisherId,
                        artistId = s.artistId,
                        artistName = s.artistName,
                        submittedByUid = s.submittedByUid,
                        moderationStatus = s.moderationStatus,
                        reviewedBy = s.reviewedBy,
                        reviewedAt = s.reviewedAt,
                        reviewNote = s.reviewNote,
                        playCount = s.playCount,
                        createdAt = s.createdAt
                    )
                }

            val pendingAlbums = firestore.collection("albums")
                .whereIn("moderation_status", pendingValues)
                .limit(20)
                .get()
                .await()
                .documents
                .mapNotNull { it.toAlbumSafe() }
                .map { a ->
                    CatalogSubmission(
                        id = a.id,
                        type = "album",
                        title = a.title,
                        publisherId = a.publisherId,
                        publisherName = publishers[a.publisherId]?.name ?: a.publisherId,
                        artistId = a.artistId,
                        artistName = a.artistName,
                        submittedByUid = a.submittedByUid,
                        moderationStatus = a.moderationStatus,
                        reviewedBy = a.reviewedBy,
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

            when (val check = PermissionChecker.checkCanReviewSubmission(
                reviewer = reviewer,
                submittedByUid = submittedByUid,
                targetPublisherId = publisherId,
                nextStatus = decision,
                reviewNote = reviewNote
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
                is CloudCallOutcome.Success -> return@runCatching
                is CloudCallOutcome.ServerRejected -> throw IllegalStateException(res.message)
                CloudCallOutcome.NotDeployed -> Unit
            }

            firestore.collection(collection).document(targetId).update(
                mapOf(
                    "moderation_status" to decision.key,
                    "reviewed_by" to reviewer.uid,
                    "reviewed_at" to Timestamp.now(),
                    "review_note" to reviewNote.trim().ifBlank { null }
                )
            ).await()
            Unit
        }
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
            accessControlManager.requireFresh(AppPermission.EDIT_ARTIST_PROFILES)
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
                    "bio" to bio.trim(),
                    "avatar_url" to avatarUrl.trim().ifBlank { null },
                    "cover_url" to coverUrl.trim().ifBlank { null },
                    "is_verified" to isVerified,
                    "updated_at" to now
                ),
                SetOptions.merge()
            ).await()
            docRef.id
        }
    }

    suspend fun submitFeedbackReport(
        category: String,
        targetType: String,
        targetId: String,
        title: String,
        content: String
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val user = accessControlManager.requireFresh(AppPermission.SUBMIT_FEEDBACK_REPORT)
                ?: error(appLocaleManager.getString(R.string.gov_err_login_to_report))
            require(content.isNotBlank()) { appLocaleManager.getString(R.string.gov_err_empty_report) }
            val docRef = firestore.collection("feedback_reports").document()
            val now = Timestamp.now()
            docRef.set(
                mapOf(
                    "id" to docRef.id,
                    "user_id" to user.uid,
                    "category" to category.ifBlank { "feedback" },
                    "target_type" to targetType.ifBlank { "app" },
                    "target_id" to targetId.trim(),
                    "title" to title.trim(),
                    "content" to content.trim(),
                    "status" to ReportStatus.OPEN.key,
                    "resolution_note" to null,
                    "handled_by" to null,
                    "created_at" to now,
                    "updated_at" to now
                )
            ).await()
            docRef.id
        }
    }

    suspend fun loadFeedbackReports(): Result<List<FeedbackReport>> = withContext(Dispatchers.IO) {
        runCatching {
            accessControlManager.requireFresh(AppPermission.HANDLE_FEEDBACK_REPORTS)
            firestore.collection("feedback_reports")
                .orderBy("created_at", Query.Direction.DESCENDING)
                .limit(30)
                .get()
                .await()
                .documents
                .mapNotNull { it.toFeedbackReportSafe() }
        }
    }

    suspend fun handleFeedbackReport(
        reportId: String,
        status: ReportStatus,
        resolutionNote: String
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val actor = accessControlManager.requireFresh(AppPermission.HANDLE_FEEDBACK_REPORTS)
                ?: error(appLocaleManager.getString(R.string.gov_err_not_signed_in))

            val payload = JSONObject().apply {
                put("reportId", reportId)
                put("status", status.key)
                put("resolutionNote", resolutionNote.trim())
            }
            when (val res = callCloudFunctionOrCheckNotDeployed("handleFeedbackReport", payload)) {
                is CloudCallOutcome.Success -> return@runCatching
                is CloudCallOutcome.ServerRejected -> throw IllegalStateException(res.message)
                CloudCallOutcome.NotDeployed -> Unit
            }

            firestore.collection("feedback_reports").document(reportId).update(
                mapOf(
                    "status" to status.key,
                    "resolution_note" to resolutionNote.trim().ifBlank { null },
                    "handled_by" to actor.uid,
                    "updated_at" to Timestamp.now()
                )
            ).await()
            Unit
        }
    }

    // endregion

    // region Admin Operations

    suspend fun loadManagedUsers(): Result<List<User>> = withContext(Dispatchers.IO) {
        runCatching {
            accessControlManager.requireFresh(AppPermission.MANAGE_USERS_AND_ROLES)
            coroutineScope {
                val usersDeferred = async { firestore.collection("users").limit(60).get().await() }
                val rolesDeferred = async { firestore.collection("user_roles").limit(120).get().await() }
                val pubsDeferred = async { firestore.collection("publishers").limit(100).get().await() }

                val users = usersDeferred.await().documents.mapNotNull { it.toUserSafe() }
                val rolesByUid = rolesDeferred.await().documents
                    .mapNotNull { it.toUserRoleSafe() }
                    .groupBy { it.userId }
                val pubsByRepUid = pubsDeferred.await().documents
                    .mapNotNull { it.toPublisherSafe() }
                    .groupBy { it.representativeUid }

                users.map { u ->
                    val hydratedRoles = rolesByUid[u.uid]?.map { it.roleCode }?.distinct() ?: u.adminRoles
                    val hydratedPubs = pubsByRepUid[u.uid].orEmpty()
                    u.copy(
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
        runCatching {
            val actor = accessControlManager.requireFresh(AppPermission.LOCK_UNLOCK_ACCOUNTS)
                ?: error(appLocaleManager.getString(R.string.gov_err_not_signed_in))
            require(targetUid != actor.uid) { appLocaleManager.getString(R.string.gov_err_cannot_lock_self) }
            val nextStatus = if (locked) "locked" else "active"
            val payload = JSONObject().apply {
                put("targetUid", targetUid)
                put("accountStatus", nextStatus)
                put("lockReason", reason.trim())
            }
            when (val res = callCloudFunctionOrCheckNotDeployed("setAccountRoleAndTier", payload)) {
                is CloudCallOutcome.Success -> return@runCatching
                is CloudCallOutcome.ServerRejected -> throw IllegalStateException(res.message)
                CloudCallOutcome.NotDeployed -> Unit
            }
            firestore.collection("users").document(targetUid).update(
                mapOf(
                    "account_status" to nextStatus,
                    "lock_reason" to if (locked) reason.trim() else null,
                    "locked_at" to if (locked) Timestamp.now() else null
                )
            ).await()
            Unit
        }
    }

    suspend fun updateUserRoles(
        targetUid: String,
        roles: Set<AdminRole>
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val actor = accessControlManager.requireFresh(AppPermission.ASSIGN_REVOKE_ROLES)
                ?: error(appLocaleManager.getString(R.string.gov_err_not_signed_in))
            require(targetUid.isNotBlank()) { appLocaleManager.getString(R.string.gov_err_missing_uid) }
            val roleKeys = roles.map { it.key }.sorted()

            val payload = JSONObject().apply {
                put("targetUid", targetUid)
                put("roles", JSONArray(roleKeys))
            }
            when (val res = callCloudFunctionOrCheckNotDeployed("setAccountRoleAndTier", payload)) {
                is CloudCallOutcome.Success -> return@runCatching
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
            }.await()
            Unit
        }
    }

    suspend fun loadAllPublishers(): Result<List<Publisher>> = withContext(Dispatchers.IO) {
        runCatching {
            accessControlManager.requireFresh(AppPermission.MANAGE_PUBLISHERS)
            firestore.collection("publishers")
                .limit(100)
                .get()
                .await()
                .documents
                .mapNotNull { it.toPublisherSafe() }
                .sortedBy { it.name.lowercase() }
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
        runCatching {
            require(name.isNotBlank()) { appLocaleManager.getString(R.string.gov_err_empty_pub_name) }
            require(representativeUid.isNotBlank()) { appLocaleManager.getString(R.string.gov_err_missing_rep_uid) }
            val actor = accessControlManager.requireFresh(AppPermission.MANAGE_PUBLISHERS)
                ?: error(appLocaleManager.getString(R.string.gov_err_not_signed_in))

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
                        "representative_uid" to representativeUid.trim(),
                        "logo_url" to logoUrl.trim().ifBlank { null },
                        "is_verified" to isVerified,
                        "status" to status.key,
                        "created_at" to now
                    ),
                    SetOptions.merge()
                )
                // Đảm bảo User đại diện có bản ghi role `publisher` trong `user_roles`
                batch.set(
                    firestore.collection("user_roles").document("${representativeUid.trim()}__publisher"),
                    mapOf(
                        "user_id" to representativeUid.trim(),
                        "role_code" to AdminRole.PUBLISHER.key,
                        "granted_by" to actor.uid,
                        "granted_at" to now
                    ),
                    SetOptions.merge()
                )
            }.await()
            docRef.id
        }
    }

    suspend fun setPublisherStatus(
        publisherId: String,
        status: PublisherStatus,
        isVerified: Boolean
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            accessControlManager.requireFresh(AppPermission.MANAGE_PUBLISHERS)
            firestore.collection("publishers").document(publisherId).update(
                mapOf(
                    "status" to status.key,
                    "is_verified" to isVerified
                )
            ).await()
            Unit
        }
    }

    suspend fun updateTierPolicies(config: TierQuotaConfig): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            accessControlManager.requireFresh(AppPermission.CONFIGURE_TIER_QUOTAS)
            val nextVersion = config.version + 1L
            val payload = JSONObject().apply {
                put("freePreviewSeconds", config.freePreviewSeconds)
                put("freeDailySkipLimit", config.freeDailySkipLimit)
                put("freeDailyAiPlaylistLimit", config.freeDailyAiPlaylistLimit)
                put("premiumDailyAiPlaylistLimit", config.premiumDailyAiPlaylistLimit)
                put("freeCanUseMusicDna", config.freeCanUseMusicDna)
                put("freeCanCreateLiveJam", config.freeCanCreateLiveJam)
                put("freeCanJoinLiveJam", config.freeCanJoinLiveJam)
                put("freeCanMultiDeviceSync", config.freeCanMultiDeviceSync)
                put("version", nextVersion)
            }
            when (val res = callCloudFunctionOrCheckNotDeployed("updateTierQuotaConfig", payload)) {
                is CloudCallOutcome.Success -> return@runCatching
                is CloudCallOutcome.ServerRejected -> throw IllegalStateException(res.message)
                CloudCallOutcome.NotDeployed -> Unit
            }

            firestore.runBatch { batch ->
                batch.set(
                    firestore.collection("tier_policies").document("free"),
                    mapOf(
                        "tier_code" to "free",
                        "preview_seconds" to config.freePreviewSeconds,
                        "daily_skip_limit" to config.freeDailySkipLimit,
                        "daily_ai_playlist_limit" to config.freeDailyAiPlaylistLimit,
                        "can_stream_normal" to (ntu.ntth.grandsoniq.core.audio.AudioQuality.NORMAL in config.freeAllowedQualities),
                        "can_stream_high" to (ntu.ntth.grandsoniq.core.audio.AudioQuality.HIGH in config.freeAllowedQualities),
                        "can_stream_lossless" to (ntu.ntth.grandsoniq.core.audio.AudioQuality.LOSSLESS in config.freeAllowedQualities),
                        "can_create_live_jam" to config.freeCanCreateLiveJam,
                        "can_join_live_jam" to config.freeCanJoinLiveJam,
                        "can_use_music_dna" to config.freeCanUseMusicDna,
                        "can_multi_device_sync" to config.freeCanMultiDeviceSync,
                        "version" to nextVersion
                    ),
                    SetOptions.merge()
                )
                batch.set(
                    firestore.collection("tier_policies").document("premium"),
                    mapOf(
                        "tier_code" to "premium",
                        "preview_seconds" to config.premiumPreviewSeconds,
                        "daily_ai_playlist_limit" to config.premiumDailyAiPlaylistLimit,
                        "can_stream_normal" to (ntu.ntth.grandsoniq.core.audio.AudioQuality.NORMAL in config.premiumAllowedQualities),
                        "can_stream_high" to (ntu.ntth.grandsoniq.core.audio.AudioQuality.HIGH in config.premiumAllowedQualities),
                        "can_stream_lossless" to (ntu.ntth.grandsoniq.core.audio.AudioQuality.LOSSLESS in config.premiumAllowedQualities),
                        "can_create_live_jam" to config.premiumCanCreateLiveJam,
                        "can_join_live_jam" to config.premiumCanJoinLiveJam,
                        "can_use_music_dna" to config.premiumCanUseMusicDna,
                        "can_multi_device_sync" to config.premiumCanMultiDeviceSync,
                        "version" to nextVersion
                    ),
                    SetOptions.merge()
                )
            }.await()
            Unit
        }
    }

    suspend fun loadSubscriptionsAndOrders(): Result<Pair<List<Subscription>, List<PaymentOrderRecord>>> =
        withContext(Dispatchers.IO) {
            runCatching {
                accessControlManager.requireFresh(AppPermission.VIEW_SUBSCRIPTIONS_AND_ORDERS)
                coroutineScope {
                    val subsDeferred = async {
                        firestore.collection("subscriptions").limit(30).get().await()
                            .documents.mapNotNull { it.toSubscriptionSafe() }
                    }
                    val ordersDeferred = async {
                        firestore.collection("payment_orders").limit(30).get().await()
                            .documents.mapNotNull { it.toPaymentOrderSafe() }
                    }
                    subsDeferred.await() to ordersDeferred.await()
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
                    val errBody = runCatching {
                        conn.errorStream?.bufferedReader()?.use { it.readText() }.orEmpty()
                    }.getOrDefault("")
                    val message = runCatching {
                        JSONObject(errBody).optJSONObject("error")?.optString("message").orEmpty()
                    }.getOrDefault("").ifBlank { appLocaleManager.getString(R.string.gov_err_server_http, code) }
                    return@withContext CloudCallOutcome.ServerRejected(message)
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

    companion object {
        private const val FUNCTIONS_REGION = "us-central1"
    }
}
