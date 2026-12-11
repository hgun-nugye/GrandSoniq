package ntu.ntth.grandsoniq.core.network

import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentSnapshot
import ntu.ntth.grandsoniq.core.auth.AdminRole
import ntu.ntth.grandsoniq.core.model.Album
import ntu.ntth.grandsoniq.core.model.Artist
import ntu.ntth.grandsoniq.core.model.AudioUrls
import ntu.ntth.grandsoniq.core.model.ListeningRoom
import ntu.ntth.grandsoniq.core.model.Playlist
import ntu.ntth.grandsoniq.core.model.Publisher
import ntu.ntth.grandsoniq.core.model.Song
import ntu.ntth.grandsoniq.core.model.Subscription
import ntu.ntth.grandsoniq.core.model.User
import ntu.ntth.grandsoniq.core.model.UserSettings
import ntu.ntth.grandsoniq.core.network.FirestoreSchema.AlbumFields
import ntu.ntth.grandsoniq.core.network.FirestoreSchema.ArtistFields
import ntu.ntth.grandsoniq.core.network.FirestoreSchema.ListeningRoomFields
import ntu.ntth.grandsoniq.core.network.FirestoreSchema.ModerationStatus
import ntu.ntth.grandsoniq.core.network.FirestoreSchema.PlaylistFields
import ntu.ntth.grandsoniq.core.network.FirestoreSchema.PublisherFields
import ntu.ntth.grandsoniq.core.network.FirestoreSchema.SongFields
import ntu.ntth.grandsoniq.core.network.FirestoreSchema.SubscriptionFields
import ntu.ntth.grandsoniq.core.network.FirestoreSchema.UserFields
import ntu.ntth.grandsoniq.core.network.FirestoreSchema.UserSettingsFields
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

private val ISO_DATE_PATTERN = Regex("""^\d{4}-\d{2}-\d{2}$""")

private fun parseIsoDateUtcMillis(raw: String): Long? {
    val clean = raw.trim()
    if (!ISO_DATE_PATTERN.matches(clean)) return null
    val fmt = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply {
        isLenient = false
        timeZone = TimeZone.getTimeZone("UTC")
    }
    return runCatching { fmt.parse(clean)?.time }.getOrNull()
}

/**
 * Chuyển đổi an toàn giá trị thời gian từ Firestore (`Timestamp`, `Date`, `Number` epoch ms, hoặc chuỗi `yyyy-MM-dd`)
 * sang epoch milliseconds (`Long`), tránh crash `CustomClassMapper` khi gọi `toObject()`.
 */
internal fun Any?.toEpochMillis(default: Long = 0L): Long =
    toEpochMillisOrNull() ?: default

internal fun Any?.toEpochMillisOrNull(): Long? = when (this) {
    is Timestamp -> seconds * 1000L + nanoseconds / 1_000_000L
    is Date -> time
    is Number -> toLong()
    is String -> parseIsoDateUtcMillis(this)
    else -> null
}

private fun Map<String, Any?>.str(vararg keys: String, default: String = ""): String {
    for (key in keys) {
        val v = this[key] as? String
        if (v != null) return v
    }
    return default
}

private fun Map<String, Any?>.firstNonBlankStr(vararg keys: String, default: String = ""): String {
    for (key in keys) {
        val v = this[key] as? String
        if (!v.isNullOrBlank()) return v
    }
    return default
}

private fun Map<String, Any?>.numLong(vararg keys: String, default: Long = 0L): Long {
    for (key in keys) {
        val v = (this[key] as? Number)?.toLong()
        if (v != null) return v
    }
    return default
}

private fun Map<String, Any?>.numIntOrNull(vararg keys: String): Int? {
    for (key in keys) {
        val v = (this[key] as? Number)?.toInt()
        if (v != null) return v
    }
    return null
}

private fun Map<String, Any?>.bool(vararg keys: String, default: Boolean = false): Boolean {
    for (key in keys) {
        val v = this[key] as? Boolean
        if (v != null) return v
    }
    return default
}

private fun Map<String, Any?>.epochMillis(vararg keys: String, default: Long = 0L): Long =
    epochMillisOrNull(*keys) ?: default

private fun Map<String, Any?>.epochMillisOrNull(vararg keys: String): Long? {
    for (key in keys) {
        val parsed = this[key].toEpochMillisOrNull()
        if (parsed != null) return parsed
    }
    return null
}

private fun Map<String, Any?>.strList(vararg keys: String): List<String> {
    for (key in keys) {
        val raw = this[key] as? List<*> ?: continue
        return raw.mapNotNull { it as? String }
    }
    return emptyList()
}

private fun Map<String, Any?>.strMap(vararg keys: String): Map<String, String> {
    for (key in keys) {
        val raw = this[key] as? Map<*, *> ?: continue
        return raw.entries
            .mapNotNull { (k, v) ->
                val keyStr = k as? String ?: return@mapNotNull null
                val valStr = v as? String ?: return@mapNotNull null
                keyStr to valStr
            }
            .toMap()
    }
    return emptyMap()
}

@Suppress("UNCHECKED_CAST")
private fun Map<String, Any?>.subMap(vararg keys: String): Map<String, Any?> {
    for (key in keys) {
        val raw = this[key] as? Map<String, Any?>
        if (raw != null) return raw
    }
    return emptyMap()
}

private inline fun <T> DocumentSnapshot.mapSafely(
    mapper: (docId: String, data: Map<String, Any?>) -> T
): T? {
    if (!exists()) return null
    val rawData = data ?: return null
    return mapper(id, rawData)
}

fun DocumentSnapshot.toUserSafe(): User? = mapSafely(::mapToUser)
fun DocumentSnapshot.toUserSettingsSafe(): UserSettings? = mapSafely(::mapToUserSettings)
fun DocumentSnapshot.toPublisherSafe(): Publisher? = mapSafely(::mapToPublisher)
fun DocumentSnapshot.toSongSafe(): Song? = mapSafely(::mapToSong)
fun DocumentSnapshot.toPlaylistSafe(): Playlist? = mapSafely(::mapToPlaylist)
fun DocumentSnapshot.toArtistSafe(): Artist? = mapSafely(::mapToArtist)
fun DocumentSnapshot.toAlbumSafe(): Album? = mapSafely(::mapToAlbum)
fun DocumentSnapshot.toListeningRoomSafe(): ListeningRoom? = mapSafely(::mapToListeningRoom)
fun DocumentSnapshot.toSubscriptionSafe(): Subscription? = mapSafely(::mapToSubscription)

internal fun mapToUser(docId: String, data: Map<String, Any?>): User {
    val rawSettings = data.subMap("settings")
    val isPremiumFlag = data.bool("isPremium", "is_premium")
    val rawTier = data.firstNonBlankStr(UserFields.LISTENING_TIER, "listeningTier", "plan")
        .ifBlank { if (isPremiumFlag) "premium" else "free" }
    val explicitRoles = data.strList("adminRoles", "admin_roles")
    val singularRole = data.firstNonBlankStr("adminRole", "role", "role_code")
    val mergedRoles = (explicitRoles + listOfNotNull(
        singularRole.takeIf { it.isNotBlank() && !it.equals("none", ignoreCase = true) && !it.equals("user", ignoreCase = true) }
    ))
        .map { it.trim().lowercase() }
        .filter { it.isNotBlank() }
        .distinct()
    val rawStatus = data.firstNonBlankStr(UserFields.ACCOUNT_STATUS, "accountStatus")
        .ifBlank { if (data.bool("isLocked", "is_locked", "disabled")) "locked" else "active" }

    return User(
        uid = data.str(UserFields.UID, default = docId),
        displayName = data.firstNonBlankStr(UserFields.DISPLAY_NAME, "displayName"),
        email = data.str(UserFields.EMAIL),
        avatarUrl = data.firstNonBlankStr(UserFields.AVATAR_URL, "avatarUrl"),
        favoriteSongIds = data.strList("favoriteSongIds"),
        recentSongIds = data.strList("recentSongIds"),
        favoriteArtistIds = data.strList("favoriteArtistIds"),
        followingArtistIds = data.strList("followingArtistIds"),
        followingUserIds = data.strList("followingUserIds"),
        savedAlbumIds = data.strList("savedAlbumIds"),
        isPremium = isPremiumFlag || rawTier.equals("premium", ignoreCase = true),
        premiumUntil = data.epochMillisOrNull(UserFields.PREMIUM_UNTIL, "premiumUntil"),
        listeningTier = rawTier.lowercase(),
        adminRoles = mergedRoles.mapNotNull(AdminRole::fromKey),
        managedArtistIds = data.strList("managedArtistIds"),
        accountStatus = rawStatus.lowercase(),
        lockReason = data.firstNonBlankStr(UserFields.LOCK_REASON, "lockReason"),
        lockedAt = data.epochMillisOrNull(UserFields.LOCKED_AT, "lockedAt"),
        settings = if (rawSettings.isNotEmpty()) mapToUserSettings(docId, rawSettings) else UserSettings(),
        createdAt = data.epochMillis(UserFields.CREATED_AT, "createdAt"),
        emailVerified = data.bool(UserFields.EMAIL_VERIFIED, "emailVerified"),
        emailVerifiedAt = data.epochMillisOrNull(UserFields.EMAIL_VERIFIED_AT, "emailVerifiedAt"),
        gender = data.firstNonBlankStr(UserFields.GENDER, default = "unspecified"),
        birthDate = (data[UserFields.BIRTH_DATE] as? String)?.takeIf { it.isNotBlank() },
        onboardingStatus = data.firstNonBlankStr(UserFields.ONBOARDING_STATUS, "onboardingStatus", default = "pending"),
        premiumActivatedAt = data.epochMillisOrNull(UserFields.PREMIUM_ACTIVATED_AT, "premiumActivatedAt")
    )
}

internal fun mapToUserSettings(docId: String, data: Map<String, Any?>): UserSettings {
    @Suppress("UNUSED_VARIABLE")
    val uid = docId
    return UserSettings(
        audioQuality = data.firstNonBlankStr(UserSettingsFields.AUDIO_QUALITY, "audioQuality", default = "high"),
        wifiOnlyDownload = data.bool(UserSettingsFields.WIFI_ONLY_DOWNLOAD, "wifiOnlyDownload", default = true),
        dataSaver = data.bool(UserSettingsFields.DATA_SAVER, "dataSaver", default = false),
        notifAccountSecurity = data.bool(UserSettingsFields.NOTIF_ACCOUNT_SECURITY, "notifAccountSecurity", default = true),
        notifNewReleases = data.bool(UserSettingsFields.NOTIF_NEW_RELEASES, "notifNewReleases", default = true),
        notifPremiumUpdates = data.bool(UserSettingsFields.NOTIF_PREMIUM_UPDATES, "notifPremiumUpdates", default = true),
        notifSystemAnnouncements = data.bool(UserSettingsFields.NOTIF_SYSTEM_ANNOUNCEMENTS, "notifSystemAnnouncements", default = true),
        updatedAt = data.epochMillis(UserSettingsFields.UPDATED_AT, "updatedAt")
    )
}

internal fun mapToPublisher(docId: String, data: Map<String, Any?>): Publisher = Publisher(
    id = data.firstNonBlankStr(PublisherFields.ID, default = docId),
    name = data.str(PublisherFields.NAME),
    representativeUid = data.firstNonBlankStr(PublisherFields.REPRESENTATIVE_UID, "representativeUid"),
    logoUrl = data.firstNonBlankStr(PublisherFields.LOGO_URL, "logoUrl"),
    isVerified = data.bool(PublisherFields.IS_VERIFIED, "isVerified", default = false),
    status = data.firstNonBlankStr(PublisherFields.STATUS, default = "active"),
    createdAt = data.epochMillis(PublisherFields.CREATED_AT, "createdAt")
)

internal fun mapToSong(docId: String, data: Map<String, Any?>): Song {
    val rawUrls = data.subMap("audio_urls", "audioUrls")
    val rawArtistId = data.firstNonBlankStr("artist_id", "artistId")
    val rawArtistName = data.firstNonBlankStr("artist_name", "artistName")
    val explicitArtistIds = data.strList("artist_ids", "artistIds").filter { it.isNotBlank() }.distinct()
    val explicitArtistNames = data.strList("artist_names", "artistNames").filter { it.isNotBlank() }.distinct()
    val parsedArtistIds = explicitArtistIds
        .ifEmpty { listOfNotNull(rawArtistId.takeIf { it.isNotBlank() }) }
    val parsedArtistNames = explicitArtistNames
        .ifEmpty {
            rawArtistName.split(",")
                .map { it.trim() }
                .filter { it.isNotEmpty() }
        }
    return Song(
        id = data.firstNonBlankStr(SongFields.ID, default = docId),
        title = data.str(SongFields.TITLE),
        titleLowercase = data.str("title_lowercase", "titleLowercase"),
        artistId = rawArtistId.ifBlank { parsedArtistIds.firstOrNull().orEmpty() },
        artistIds = parsedArtistIds,
        artistName = if (explicitArtistNames.isNotEmpty()) {
            explicitArtistNames.joinToString(", ")
        } else {
            rawArtistName.ifBlank { parsedArtistNames.joinToString(", ") }
        },
        artistNames = parsedArtistNames,
        albumId = data.firstNonBlankStr(SongFields.ALBUM_ID, "albumId"),
        playlistIds = data.strList("playlist_ids", "playlistIds").filter { it.isNotBlank() }.distinct(),
        genre = data.str("genre"),
        genreID = data.firstNonBlankStr(SongFields.GENRE_ID, "genreId", "genreID"),
        mood = data.str("mood"),
        audioUrl = data.firstNonBlankStr("audio_url", "audioUrl"),
        audioUrls = AudioUrls(
            normal = rawUrls.str("normal"),
            high = rawUrls.str("high"),
            lossless = rawUrls.str("lossless")
        ),
        coverUrl = data.firstNonBlankStr(SongFields.COVER_URL, "coverUrl"),
        mvUrl = data.firstNonBlankStr("mv_url", "mvUrl"),
        shortVideoUrl = data.firstNonBlankStr("short_video_url", "shortVideoUrl"),
        duration = data.numLong(SongFields.DURATION_MS, "duration"),
        playCount = data.numLong(SongFields.PLAY_COUNT, "playCount"),
        lyrics = data.str(SongFields.LYRICS),
        replayGainDb = ((data["replay_gain_db"] ?: data["replayGainDb"]) as? Number)?.toFloat(),
        isPremium = data.bool(SongFields.IS_PREMIUM, "isPremium"),
        createdAt = data.epochMillis(SongFields.CREATED_AT, "createdAt"),
        trackNumber = data.numIntOrNull(SongFields.TRACK_NUMBER, "trackNumber"),
        publisherId = data.firstNonBlankStr(SongFields.PUBLISHER_ID, "publisherId"),
        moderationStatus = data.firstNonBlankStr(
            SongFields.MODERATION_STATUS,
            "moderationStatus",
            default = ModerationStatus.APPROVED
        )
    )
}

internal fun mapToPlaylist(docId: String, data: Map<String, Any?>): Playlist {
    val ownerId = data.firstNonBlankStr(PlaylistFields.OWNER_ID, "ownerId")
    val explicitCategory = data.firstNonBlankStr("category")
    val resolvedCategory = when {
        explicitCategory.isNotBlank() -> explicitCategory
        ownerId in FirestoreSchema.SYSTEM_CURATED_OWNER_IDS -> "curated"
        else -> "user"
    }
    return Playlist(
        id = data.firstNonBlankStr(PlaylistFields.ID, default = docId),
        name = data.str(PlaylistFields.NAME),
        description = data.str(PlaylistFields.DESCRIPTION),
        ownerId = ownerId,
        ownerName = data.firstNonBlankStr("owner_name", "ownerName"),
        coverUrl = data.firstNonBlankStr(PlaylistFields.COVER_URL, "coverUrl"),
        category = resolvedCategory,
        songIds = data.strList("song_ids", "songIds"),
        isPublic = data.bool(PlaylistFields.IS_PUBLIC, "isPublic", default = true),
        isCollaborative = data.bool(PlaylistFields.IS_COLLABORATIVE, "isCollaborative", default = false),
        collaboratorIds = data.strList("collaborator_ids", "collaboratorIds"),
        memberRoles = data.strMap("member_roles", "memberRoles"),
        version = data.numLong("version", default = 0L),
        updatedAt = data.epochMillis(PlaylistFields.UPDATED_AT, "updatedAt"),
        lastEditedBy = data.firstNonBlankStr(PlaylistFields.LAST_EDITED_BY, "lastEditedBy"),
        createdAt = data.epochMillis(PlaylistFields.CREATED_AT, "createdAt")
    )
}

internal fun mapToArtist(docId: String, data: Map<String, Any?>): Artist = Artist(
    id = data.firstNonBlankStr(ArtistFields.ID, default = docId),
    name = data.str(ArtistFields.NAME),
    nameLowercase = data.firstNonBlankStr("name_lowercase", "nameLowercase"),
    avatarUrl = data.firstNonBlankStr(ArtistFields.AVATAR_URL, "avatarUrl"),
    coverUrl = data.firstNonBlankStr(ArtistFields.COVER_URL, "coverUrl"),
    bio = data.str(ArtistFields.BIO),
    followerCount = data.numLong("follower_count", "followerCount"),
    isVerified = data.bool(ArtistFields.IS_VERIFIED, "isVerified"),
    updatedAt = data.epochMillis(ArtistFields.UPDATED_AT, "updatedAt")
)

internal fun mapToAlbum(docId: String, data: Map<String, Any?>): Album = Album(
    id = data.firstNonBlankStr(AlbumFields.ID, default = docId),
    title = data.str(AlbumFields.TITLE),
    titleLowercase = data.firstNonBlankStr("title_lowercase", "titleLowercase"),
    artistId = data.firstNonBlankStr(AlbumFields.ARTIST_ID, "artistId"),
    artistName = data.firstNonBlankStr("artist_name", "artistName"),
    coverUrl = data.firstNonBlankStr(AlbumFields.COVER_URL, "coverUrl"),
    songIds = data.strList("song_ids", "songIds"),
    releaseDate = data.epochMillis(AlbumFields.RELEASE_DATE, "releaseDate"),
    publisherId = data.firstNonBlankStr(AlbumFields.PUBLISHER_ID, "publisherId"),
    moderationStatus = data.firstNonBlankStr(
        AlbumFields.MODERATION_STATUS,
        "moderationStatus",
        default = ModerationStatus.APPROVED
    ),
    createdAt = data.epochMillis(AlbumFields.CREATED_AT, "createdAt")
)

internal fun mapToListeningRoom(docId: String, data: Map<String, Any?>): ListeningRoom = ListeningRoom(
    id = data.firstNonBlankStr(ListeningRoomFields.ID, default = docId),
    hostId = data.firstNonBlankStr(ListeningRoomFields.HOST_ID, "hostId"),
    roomName = data.firstNonBlankStr(ListeningRoomFields.ROOM_NAME, "roomName"),
    isActive = data.bool(ListeningRoomFields.IS_ACTIVE, "isActive", default = true),
    memberIds = data.strList("member_ids", "memberIds"),
    currentSongId = data.firstNonBlankStr(ListeningRoomFields.CURRENT_SONG_ID, "currentSongId"),
    isPlaying = data.bool(ListeningRoomFields.IS_PLAYING, "isPlaying"),
    positionMs = data.numLong(ListeningRoomFields.POSITION_MS, "positionMs"),
    queueSongIds = data.strList("queue_song_ids", "queueSongIds"),
    updatedAt = data.epochMillis(ListeningRoomFields.UPDATED_AT, "updatedAt")
)

internal fun mapToSubscription(docId: String, data: Map<String, Any?>): Subscription = Subscription(
    id = data.firstNonBlankStr(SubscriptionFields.ID, default = docId),
    userId = data.firstNonBlankStr(SubscriptionFields.USER_ID, "userId"),
    planType = data.firstNonBlankStr("plan_type", "planType", default = "monthly"),
    amount = data.numLong(SubscriptionFields.AMOUNT),
    currency = data.firstNonBlankStr("currency", default = "VND"),
    provider = data.firstNonBlankStr("provider", default = "vnpay"),
    status = data.firstNonBlankStr(SubscriptionFields.STATUS, default = "active"),
    startDate = data.epochMillis(SubscriptionFields.START_DATE, "startDate"),
    endDate = data.epochMillis(SubscriptionFields.END_DATE, "endDate")
)
