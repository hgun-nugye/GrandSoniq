package ntu.ntth.grandsoniq.core.network

import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentSnapshot
import ntu.ntth.grandsoniq.core.auth.AdminRole
import ntu.ntth.grandsoniq.core.locale.AppLanguage
import ntu.ntth.grandsoniq.core.model.Album
import ntu.ntth.grandsoniq.core.model.Artist
import ntu.ntth.grandsoniq.core.model.AudioUrls
import ntu.ntth.grandsoniq.core.model.Comment
import ntu.ntth.grandsoniq.core.model.FeedbackReport
import ntu.ntth.grandsoniq.core.model.ListeningRoom
import ntu.ntth.grandsoniq.core.model.ModerationStatus
import ntu.ntth.grandsoniq.core.model.PaymentOrderRecord
import ntu.ntth.grandsoniq.core.model.Playlist
import ntu.ntth.grandsoniq.core.model.Publisher
import ntu.ntth.grandsoniq.core.model.PublisherStatus
import ntu.ntth.grandsoniq.core.model.ReportStatus
import ntu.ntth.grandsoniq.core.model.Song
import ntu.ntth.grandsoniq.core.model.Subscription
import ntu.ntth.grandsoniq.core.model.User
import ntu.ntth.grandsoniq.core.model.UserRoleAssignment
import ntu.ntth.grandsoniq.core.model.UserSettings
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * Chuyển đổi an toàn giá trị thời gian từ Firestore (`Timestamp`, `Date`, hoặc `Number` epoch ms)
 * sang epoch milliseconds (`Long`), tránh crash `CustomClassMapper` khi gọi `toObject()`.
 */
internal fun Any?.toEpochMillis(default: Long = 0L): Long =
    toEpochMillisOrNull() ?: default

internal fun Any?.toEpochMillisOrNull(): Long? = when (this) {
    is Timestamp -> seconds * 1000L + nanoseconds / 1_000_000L
    is Date -> time
    is Number -> toLong()
    is String -> parseIsoDateMillisOrNull(this)
    else -> null
}

private fun parseIsoDateMillisOrNull(raw: String): Long? {
    val clean = raw.trim()
    if (clean.isEmpty()) return null
    clean.toLongOrNull()?.let { return it }
    val patterns = arrayOf("yyyy-MM-dd'T'HH:mm:ss'Z'", "yyyy-MM-dd")
    for (pattern in patterns) {
        val parsed = runCatching {
            SimpleDateFormat(pattern, Locale.US).apply {
                timeZone = TimeZone.getTimeZone("UTC")
                isLenient = false
            }.parse(clean)?.time
        }.getOrNull()
        if (parsed != null) return parsed
    }
    return null
}

private fun Map<String, Any?>.str(key: String, default: String = ""): String =
    (this[key] as? String) ?: default

private fun Map<String, Any?>.schemaStr(current: String, legacy: String, default: String = ""): String =
    (schemaValue(current, legacy) as? String) ?: default

private fun Map<String, Any?>.numLong(key: String, default: Long = 0L): Long =
    (this[key] as? Number)?.toLong() ?: default

private fun Map<String, Any?>.schemaNumLong(current: String, legacy: String, default: Long = 0L): Long =
    (schemaValue(current, legacy) as? Number)?.toLong() ?: default

private fun Map<String, Any?>.bool(key: String, default: Boolean = false): Boolean =
    (this[key] as? Boolean) ?: default

private fun Map<String, Any?>.schemaBool(current: String, legacy: String, default: Boolean = false): Boolean =
    (schemaValue(current, legacy) as? Boolean) ?: default

private fun Map<String, Any?>.schemaStrList(current: String, legacy: String): List<String> =
    (schemaValue(current, legacy) as? List<*>)?.mapNotNull { it as? String } ?: emptyList()

private fun Map<String, Any?>.schemaStrMap(current: String, legacy: String): Map<String, String> =
    (schemaValue(current, legacy) as? Map<*, *>)?.entries
        ?.mapNotNull { (k, v) ->
            val keyStr = k as? String ?: return@mapNotNull null
            val valStr = v as? String ?: return@mapNotNull null
            keyStr to valStr
        }
        ?.toMap()
        ?: emptyMap()

private fun Map<String, Any?>.strList(key: String): List<String> =
    (this[key] as? List<*>)?.mapNotNull { it as? String } ?: emptyList()

private fun Map<String, Any?>.strMap(key: String): Map<String, String> =
    (this[key] as? Map<*, *>)?.entries
        ?.mapNotNull { (k, v) ->
            val keyStr = k as? String ?: return@mapNotNull null
            val valStr = v as? String ?: return@mapNotNull null
            keyStr to valStr
        }
        ?.toMap()
        ?: emptyMap()

@Suppress("UNCHECKED_CAST")
private fun Map<String, Any?>.subMap(key: String): Map<String, Any?> =
    (this[key] as? Map<String, Any?>) ?: emptyMap()

private inline fun <T> DocumentSnapshot.mapSafely(
    mapper: (docId: String, data: Map<String, Any?>) -> T
): T? {
    if (!exists()) return null
    val rawData = data ?: return null
    return mapper(id, rawData)
}

fun DocumentSnapshot.toUserSafe(): User? = mapSafely(::mapToUser)
fun DocumentSnapshot.toUserSettingsSafe(): UserSettings? = mapSafely { _, data -> mapToUserSettings(data) }
fun DocumentSnapshot.toSongSafe(): Song? = mapSafely(::mapToSong)
fun DocumentSnapshot.toPlaylistSafe(): Playlist? = mapSafely(::mapToPlaylist)
fun DocumentSnapshot.toArtistSafe(): Artist? = mapSafely(::mapToArtist)
fun DocumentSnapshot.toAlbumSafe(): Album? = mapSafely(::mapToAlbum)
fun DocumentSnapshot.toPublisherSafe(): Publisher? = mapSafely(::mapToPublisher)
fun DocumentSnapshot.toUserRoleSafe(): UserRoleAssignment? = mapSafely(::mapToUserRoleAssignment)
fun DocumentSnapshot.toFeedbackReportSafe(): FeedbackReport? = mapSafely(::mapToFeedbackReport)
fun DocumentSnapshot.toCommentSafe(): Comment? = mapSafely(::mapToComment)
fun DocumentSnapshot.toListeningRoomSafe(): ListeningRoom? = mapSafely(::mapToListeningRoom)
fun DocumentSnapshot.toSubscriptionSafe(): Subscription? = mapSafely(::mapToSubscription)
fun DocumentSnapshot.toPaymentOrderSafe(): PaymentOrderRecord? = mapSafely(::mapToPaymentOrder)

internal fun mapToUser(docId: String, data: Map<String, Any?>): User {
    val rawSettings = data.subMap("settings")
    val normalizedTier = data["listening_tier"] as? String
    val isPremiumFlag = normalizedTier?.equals("premium", ignoreCase = true) ?: data.bool("isPremium")
    val rawTier = normalizedTier ?: data.str("listeningTier")
        .ifBlank { data.str("plan") }
        .ifBlank { if (isPremiumFlag) "premium" else "free" }
    val explicitRoles = data.strList("adminRoles") + data.strList("roles")
    val singularRole = data.str("adminRole").ifBlank { data.str("role") }
    val mergedRoles = (explicitRoles + listOfNotNull(
        singularRole.takeIf { it.isNotBlank() && !it.equals("none", ignoreCase = true) && !it.equals("user", ignoreCase = true) }
    ))
        .map { it.trim().lowercase() }
        .filter { it.isNotBlank() }
        .distinct()
    val rawStatus = data.str("account_status", data.str("accountStatus"))
        .ifBlank { if (data.bool("isLocked") || data.bool("disabled")) "locked" else "active" }

    return User(
        uid = data.str("uid", docId),
        displayName = data.str("display_name", data.str("displayName")),
        email = data.str("email"),
        emailVerified = data.schemaBool("email_verified", "emailVerified"),
        emailVerifiedAt = data.schemaValue("email_verified_at", "emailVerifiedAt").toEpochMillisOrNull(),
        avatarUrl = (data.schemaValue("avatar_url", "avatarUrl") as? String).orEmpty(),
        gender = data.str("gender", "unspecified"),
        birthDate = data.schemaValue("birth_date", "birthDate").toEpochMillisOrNull(),
        onboardingStatus = data.schemaStr("onboarding_status", "onboardingStatus", "pending"),
        listeningTier = rawTier.lowercase(),
        isPremium = isPremiumFlag || rawTier.equals("premium", ignoreCase = true),
        premiumActivatedAt = data.schemaValue("premium_activated_at", "premiumActivatedAt").toEpochMillisOrNull(),
        premiumUntil = data.schemaValue("premium_until", "premiumUntil").toEpochMillisOrNull(),
        accountStatus = rawStatus.lowercase(),
        lockReason = (data.schemaValue("lock_reason", "lockReason") as? String).orEmpty(),
        lockedAt = data.schemaValue("locked_at", "lockedAt").toEpochMillisOrNull(),
        createdAt = data.schemaValue("created_at", "createdAt").toEpochMillis(),
        adminRoles = mergedRoles.mapNotNull(AdminRole::fromKey).distinct(),
        favoriteSongIds = data.strList("favoriteSongIds"),
        recentSongIds = data.strList("recentSongIds"),
        favoriteArtistIds = data.strList("favoriteArtistIds"),
        followingArtistIds = data.strList("followingArtistIds"),
        followingUserIds = data.strList("followingUserIds"),
        savedAlbumIds = data.strList("savedAlbumIds"),
        settings = mapToUserSettings(rawSettings)
    )
}

internal fun mapToUserSettings(data: Map<String, Any?>): UserSettings = UserSettings(
    languageCode = AppLanguage.fromCode(
        data.schemaStr("language_code", "languageCode", AppLanguage.DEFAULT_CODE)
    ).code,
    audioQuality = data.schemaStr("audio_quality", "audioQuality", "high"),
    wifiOnlyDownload = data.schemaBool("wifi_only_download", "wifiOnlyDownload", true),
    dataSaver = data.schemaBool("data_saver", "dataSaver", false),
    notifAccountSecurity = data.schemaBool("notif_account_security", "notifAccountSecurity", true),
    notifNewReleases = data.schemaBool("notif_new_releases", "notifNewReleases", true),
    notifPremiumUpdates = data.schemaBool("notif_premium_updates", "notifPremiumUpdates", true),
    notifSystemAnnouncements = data.schemaBool("notif_system_announcements", "notifSystemAnnouncements", true)
)

private fun Map<String, Any?>.schemaValue(current: String, legacy: String): Any? =
    if (containsKey(current)) this[current] else this[legacy]

internal fun mapToSong(docId: String, data: Map<String, Any?>): Song {
    val rawUrls = data.subMap("audio_urls").ifEmpty { data.subMap("audioUrls") }
    val rawArtistId = data.schemaStr("artist_id", "artistId")
    val rawArtistName = data.schemaStr("artist_name", "artistName")
    val explicitArtistIds = data.schemaStrList("artist_ids", "artistIds").filter { it.isNotBlank() }.distinct()
    val explicitArtistNames = data.schemaStrList("artist_names", "artistNames").filter { it.isNotBlank() }.distinct()
    val parsedArtistIds = explicitArtistIds
        .ifEmpty { listOfNotNull(rawArtistId.takeIf { it.isNotBlank() }) }
    val parsedArtistNames = explicitArtistNames
        .ifEmpty {
            rawArtistName.split(",")
                .map { it.trim() }
                .filter { it.isNotEmpty() }
        }
    val title = data.str("title")
    val rawModeration = data.schemaStr("moderation_status", "moderationStatus", "approved")
    return Song(
        id = data.str("id", docId),
        title = title,
        titleLowercase = data.schemaStr("title_lowercase", "titleLowercase").ifBlank { title.lowercase() },
        artistId = rawArtistId.ifBlank { parsedArtistIds.firstOrNull().orEmpty() },
        artistIds = parsedArtistIds,
        artistName = if (explicitArtistNames.isNotEmpty()) {
            explicitArtistNames.joinToString(", ")
        } else {
            rawArtistName.ifBlank { parsedArtistNames.joinToString(", ") }
        },
        artistNames = parsedArtistNames,
        albumId = data.schemaStr("album_id", "albumId"),
        trackNumber = data.schemaNumLong("track_number", "trackNumber", 0L).toInt(),
        publisherId = data.schemaStr("publisher_id", "publisherId"),
        playlistIds = data.schemaStrList("playlist_ids", "playlistIds").filter { it.isNotBlank() }.distinct(),
        genre = data.str("genre"),
        genreID = data.str("genre_id").ifBlank { data.str("genreId") }.ifBlank { data.str("genreID") },
        mood = data.str("mood"),
        audioUrl = data.schemaStr("audio_url", "audioUrl"),
        audioUrls = AudioUrls(
            normal = rawUrls.str("normal"),
            high = rawUrls.str("high"),
            lossless = rawUrls.str("lossless")
        ),
        coverUrl = data.schemaStr("cover_url", "coverUrl"),
        mvUrl = data.schemaStr("mv_url", "mvUrl"),
        shortVideoUrl = data.schemaStr("short_video_url", "shortVideoUrl"),
        duration = data.schemaNumLong("duration_ms", "duration"),
        playCount = data.schemaNumLong("play_count", "playCount"),
        lyrics = data.str("lyrics"),
        replayGainDb = (data.schemaValue("replay_gain_db", "replayGainDb") as? Number)?.toFloat(),
        isPremium = data.schemaBool("is_premium", "isPremium"),
        moderationStatus = ModerationStatus.fromKey(rawModeration),
        submittedByUid = data.schemaStr("submitted_by_uid", "submittedByUid"),
        reviewedBy = data.schemaStr("reviewed_by", "reviewedBy"),
        reviewedAt = data.schemaValue("reviewed_at", "reviewedAt").toEpochMillisOrNull(),
        reviewNote = data.schemaStr("review_note", "reviewNote"),
        createdAt = data.schemaValue("created_at", "createdAt").toEpochMillis()
    )
}

internal fun mapToPlaylist(docId: String, data: Map<String, Any?>): Playlist = Playlist(
    id = data.str("id", docId),
    name = data.str("name"),
    description = data.str("description"),
    ownerId = data.schemaStr("owner_id", "ownerId"),
    ownerName = data.schemaStr("owner_name", "ownerName"),
    coverUrl = data.schemaStr("cover_url", "coverUrl"),
    category = data.str("category", "user"),
    songIds = data.schemaStrList("song_ids", "songIds"),
    isPublic = data.schemaBool("is_public", "isPublic", true),
    isCollaborative = data.schemaBool("is_collaborative", "isCollaborative", false),
    collaboratorIds = data.schemaStrList("collaborator_ids", "collaboratorIds"),
    memberRoles = data.schemaStrMap("member_roles", "memberRoles"),
    version = data.numLong("version", 0L),
    updatedAt = data.schemaValue("updated_at", "updatedAt").toEpochMillis(),
    lastEditedBy = data.schemaStr("last_edited_by", "lastEditedBy"),
    createdAt = data.schemaValue("created_at", "createdAt").toEpochMillis()
)

internal fun mapToArtist(docId: String, data: Map<String, Any?>): Artist {
    val name = data.str("name")
    return Artist(
        id = data.str("id", docId),
        name = name,
        nameLowercase = data.schemaStr("name_lowercase", "nameLowercase").ifBlank { name.lowercase() },
        avatarUrl = data.schemaStr("avatar_url", "avatarUrl"),
        coverUrl = data.schemaStr("cover_url", "coverUrl"),
        bio = data.str("bio"),
        followerCount = data.schemaNumLong("follower_count", "followerCount"),
        isVerified = data.schemaBool("is_verified", "isVerified")
    )
}

internal fun mapToAlbum(docId: String, data: Map<String, Any?>): Album {
    val title = data.str("title")
    val rawModeration = data.schemaStr("moderation_status", "moderationStatus", "approved")
    return Album(
        id = data.str("id", docId),
        title = title,
        titleLowercase = data.schemaStr("title_lowercase", "titleLowercase").ifBlank { title.lowercase() },
        artistId = data.schemaStr("artist_id", "artistId"),
        artistName = data.schemaStr("artist_name", "artistName"),
        publisherId = data.schemaStr("publisher_id", "publisherId"),
        coverUrl = data.schemaStr("cover_url", "coverUrl"),
        songIds = data.schemaStrList("song_ids", "songIds"),
        releaseDate = data.schemaValue("release_date", "releaseDate").toEpochMillis(),
        moderationStatus = ModerationStatus.fromKey(rawModeration),
        submittedByUid = data.schemaStr("submitted_by_uid", "submittedByUid"),
        reviewedBy = data.schemaStr("reviewed_by", "reviewedBy"),
        reviewedAt = data.schemaValue("reviewed_at", "reviewedAt").toEpochMillisOrNull(),
        reviewNote = data.schemaStr("review_note", "reviewNote"),
        createdAt = data.schemaValue("created_at", "createdAt").toEpochMillis()
    )
}

internal fun mapToPublisher(docId: String, data: Map<String, Any?>): Publisher = Publisher(
    id = data.str("id", docId),
    name = data.str("name"),
    representativeUid = data.schemaStr("representative_uid", "representativeUid"),
    logoUrl = (data.schemaValue("logo_url", "logoUrl") as? String).orEmpty(),
    isVerified = data.schemaBool("is_verified", "isVerified"),
    status = PublisherStatus.fromKey(data.str("status", "active")),
    createdAt = data.schemaValue("created_at", "createdAt").toEpochMillis()
)

internal fun mapToUserRoleAssignment(docId: String, data: Map<String, Any?>): UserRoleAssignment? {
    val rawCode = data.schemaStr("role_code", "roleCode").ifBlank { data.str("role") }
    val role = AdminRole.fromKey(rawCode) ?: return null
    val uidFromId = docId.substringBefore("__", "")
    return UserRoleAssignment(
        id = docId,
        userId = data.schemaStr("user_id", "userId").ifBlank { uidFromId },
        roleCode = role,
        grantedBy = data.schemaStr("granted_by", "grantedBy"),
        grantedAt = data.schemaValue("granted_at", "grantedAt").toEpochMillis()
    )
}

internal fun mapToFeedbackReport(docId: String, data: Map<String, Any?>): FeedbackReport = FeedbackReport(
    id = data.str("id", docId),
    userId = data.schemaStr("user_id", "reporterUid"),
    category = data.str("category", "feedback"),
    targetType = data.schemaStr("target_type", "targetType", "app"),
    targetId = data.schemaStr("target_id", "targetId"),
    title = data.schemaStr("title", "reason"),
    content = data.schemaStr("content", "detail").ifBlank { data.str("message") },
    status = ReportStatus.fromKey(data.str("status", "open")),
    resolutionNote = data.schemaStr("resolution_note", "resolutionNote"),
    handledBy = data.schemaStr("handled_by", "handledBy"),
    createdAt = data.schemaValue("created_at", "createdAt").toEpochMillis(),
    updatedAt = data.schemaValue("updated_at", "updatedAt").toEpochMillis()
)

internal fun mapToComment(docId: String, data: Map<String, Any?>): Comment = Comment(
    id = data.str("id", docId),
    targetId = data.schemaStr("target_id", "targetId"),
    targetType = data.schemaStr("target_type", "targetType", "song"),
    userId = data.schemaStr("user_id", "userId"),
    userName = data.schemaStr("user_name", "userName"),
    userAvatar = data.schemaStr("user_avatar", "userAvatar"),
    content = data.str("content"),
    songPositionMs = (data.schemaValue("song_position_ms", "songPositionMs") as? Number)?.toLong(),
    createdAt = data.schemaValue("created_at", "createdAt").toEpochMillis()
)

internal fun mapToListeningRoom(docId: String, data: Map<String, Any?>): ListeningRoom = ListeningRoom(
    id = data.str("id", docId),
    hostId = data.schemaStr("host_id", "hostId"),
    roomName = data.schemaStr("room_name", "roomName"),
    isActive = data.schemaBool("is_active", "isActive", true),
    memberIds = data.schemaStrList("member_ids", "memberIds"),
    currentSongId = data.schemaStr("current_song_id", "currentSongId"),
    isPlaying = data.schemaBool("is_playing", "isPlaying"),
    positionMs = data.schemaNumLong("position_ms", "positionMs"),
    queueSongIds = data.schemaStrList("queue_song_ids", "queueSongIds"),
    updatedAt = data.schemaValue("updated_at", "updatedAt").toEpochMillis()
)

internal fun mapToSubscription(docId: String, data: Map<String, Any?>): Subscription = Subscription(
    id = data.str("id", docId),
    userId = data.str("user_id", data.str("userId")),
    planType = data.schemaStr("plan_type", "planType", "monthly"),
    amount = data.numLong("amount"),
    currency = data.str("currency", "VND"),
    provider = data.str("provider", "google_play"),
    status = data.str("status", "active"),
    startDate = data.schemaValue("start_date", "startDate").toEpochMillis(),
    endDate = data.schemaValue("end_date", "endDate").toEpochMillis(),
    orderId = data.str("order_id", data.str("orderId")),
    cancelledAt = data.schemaValue("cancelled_at", "cancelledAt").toEpochMillisOrNull(),
    cancellationReason = data.schemaValue("cancellation_reason", "cancellationReason") as? String
)

internal fun mapToPaymentOrder(docId: String, data: Map<String, Any?>): PaymentOrderRecord = PaymentOrderRecord(
    id = data.str("id", docId),
    userId = data.schemaStr("user_id", "userId"),
    planType = data.schemaStr("plan_type", "planType", "monthly"),
    amount = data.numLong("amount"),
    status = data.str("status", "pending"),
    provider = data.str("provider", "vnpay"),
    createdAt = data.schemaValue("created_at", "createdAt").toEpochMillis(),
    paidAt = data.schemaValue("paid_at", "paidAt").toEpochMillisOrNull()
)
