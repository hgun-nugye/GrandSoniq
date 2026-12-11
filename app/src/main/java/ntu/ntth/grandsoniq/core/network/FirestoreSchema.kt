package ntu.ntth.grandsoniq.core.network

/**
 * Đặc tả tên 31 Root Collections (`snake_case`) và toàn bộ tên cột chuẩn 3NF trên Cloud Firestore
 * (tương ứng `Bang02.docx` + `bang6_7.docx`).
 *
 * Tất cả Repository / Hydrator / Script dùng chung bộ hằng số này để tránh gõ sai chính tả.
 */
object FirestoreSchema {

    const val WHERE_IN_LIMIT: Int = 10

    fun compositeId(vararg parts: String): String =
        parts.map { it.trim() }.filter { it.isNotEmpty() }.joinToString("__")

    object Collections {
        // Nhóm A (01–07): Tài khoản, Phân quyền, Cài đặt, OTP & Publisher
        const val USERS = "users"
        const val USER_ROLES = "user_roles"
        const val USER_SETTINGS = "user_settings"
        const val USER_DEVICES = "user_devices"
        const val EMAIL_VERIFICATIONS = "email_verifications"
        const val EMAIL_VERIFICATION_LIMITS = "email_verification_limits"
        const val PUBLISHERS = "publishers"

        // Nhóm B (08–13): Kho danh mục âm nhạc
        const val GENRES = "genres"
        const val ARTISTS = "artists"
        const val ALBUMS = "albums"
        const val SONGS = "songs"
        const val SONG_ARTISTS = "song_artists"
        const val SONG_AUDIO_TIERS = "song_audio_tiers"

        // Nhóm C (14–22): Playlist & Thư viện cá nhân
        const val PLAYLISTS = "playlists"
        const val PLAYLIST_SONGS = "playlist_songs"
        const val PLAYLIST_MEMBERS = "playlist_members"
        const val USER_FAVORITE_SONGS = "user_favorite_songs"
        const val USER_RECENT_PLAYS = "user_recent_plays"
        const val USER_FOLLOWING_ARTISTS = "user_following_artists"
        const val USER_FOLLOWING_USERS = "user_following_users"
        const val USER_SAVED_ALBUMS = "user_saved_albums"
        const val USER_SAVED_PLAYLISTS = "user_saved_playlists"

        // Nhóm D (23–25): Live Jam / Phòng nghe chung
        const val LISTENING_ROOMS = "listening_rooms"
        const val ROOM_MEMBERS = "room_members"
        const val ROOM_QUEUE = "room_queue"

        // Nhóm E (26–29): Thanh toán, Thuê bao, Chính sách & Hạn mức
        const val PAYMENT_ORDERS = "payment_orders"
        const val SUBSCRIPTIONS = "subscriptions"
        const val TIER_POLICIES = "tier_policies"
        const val USER_DAILY_USAGE = "user_daily_usage"

        // Nhóm F (30–31): Góp ý / Báo lỗi & Nhật ký GDPR
        const val FEEDBACK_REPORTS = "feedback_reports"
        const val DATA_EXPORT_LOGS = "data_export_logs"
    }

    object ModerationStatus {
        const val PENDING = "pending"
        const val APPROVED = "approved"
        const val REJECTED = "rejected"
    }

    object RoleCodes {
        const val ADMIN = "admin"
        const val EDITOR = "editor"
        const val PUBLISHER = "publisher"
    }

    object ArtistRoles {
        const val PRIMARY = "primary"
        const val FEATURED = "featured"
    }

    object AudioTiers {
        const val NORMAL = "normal"
        const val HIGH = "high"
        const val LOSSLESS = "lossless"
    }

    val SYSTEM_CURATED_OWNER_IDS: Set<String> = setOf("system", "demo_admin_01", "grandsoniq")

    object UserFields {
        const val UID = "uid"
        const val DISPLAY_NAME = "display_name"
        const val EMAIL = "email"
        const val EMAIL_VERIFIED = "email_verified"
        const val EMAIL_VERIFIED_AT = "email_verified_at"
        const val AVATAR_URL = "avatar_url"
        const val GENDER = "gender"
        const val BIRTH_DATE = "birth_date"
        const val ONBOARDING_STATUS = "onboarding_status"
        const val LISTENING_TIER = "listening_tier"
        const val PREMIUM_ACTIVATED_AT = "premium_activated_at"
        const val PREMIUM_UNTIL = "premium_until"
        const val ACCOUNT_STATUS = "account_status"
        const val LOCK_REASON = "lock_reason"
        const val LOCKED_AT = "locked_at"
        const val CREATED_AT = "created_at"
    }

    object UserRoleFields {
        const val USER_ID = "user_id"
        const val ROLE_CODE = "role_code"
        const val GRANTED_BY = "granted_by"
        const val GRANTED_AT = "granted_at"
    }

    object UserSettingsFields {
        const val USER_ID = "user_id"
        const val AUDIO_QUALITY = "audio_quality"
        const val WIFI_ONLY_DOWNLOAD = "wifi_only_download"
        const val DATA_SAVER = "data_saver"
        const val NOTIF_ACCOUNT_SECURITY = "notif_account_security"
        const val NOTIF_NEW_RELEASES = "notif_new_releases"
        const val NOTIF_PREMIUM_UPDATES = "notif_premium_updates"
        const val NOTIF_SYSTEM_ANNOUNCEMENTS = "notif_system_announcements"
        const val UPDATED_AT = "updated_at"
    }

    object UserDeviceFields {
        const val DEVICE_ID = "device_id"
        const val USER_ID = "user_id"
        const val FCM_TOKEN = "fcm_token"
        const val PLATFORM = "platform"
        const val UPDATED_AT = "updated_at"
    }

    object PublisherFields {
        const val ID = "id"
        const val NAME = "name"
        const val REPRESENTATIVE_UID = "representative_uid"
        const val LOGO_URL = "logo_url"
        const val IS_VERIFIED = "is_verified"
        const val STATUS = "status"
        const val CREATED_AT = "created_at"
    }

    object GenreFields {
        const val ID = "id"
        const val NAME = "name"
    }

    object ArtistFields {
        const val ID = "id"
        const val NAME = "name"
        const val BIO = "bio"
        const val AVATAR_URL = "avatar_url"
        const val COVER_URL = "cover_url"
        const val IS_VERIFIED = "is_verified"
        const val UPDATED_AT = "updated_at"
    }

    object AlbumFields {
        const val ID = "id"
        const val TITLE = "title"
        const val ARTIST_ID = "artist_id"
        const val PUBLISHER_ID = "publisher_id"
        const val COVER_URL = "cover_url"
        const val RELEASE_DATE = "release_date"
        const val MODERATION_STATUS = "moderation_status"
        const val SUBMITTED_BY_UID = "submitted_by_uid"
        const val REVIEWED_BY = "reviewed_by"
        const val REVIEWED_AT = "reviewed_at"
        const val REVIEW_NOTE = "review_note"
        const val CREATED_AT = "created_at"
    }

    object SongFields {
        const val ID = "id"
        const val TITLE = "title"
        const val GENRE_ID = "genre_id"
        const val ALBUM_ID = "album_id"
        const val TRACK_NUMBER = "track_number"
        const val PUBLISHER_ID = "publisher_id"
        const val COVER_URL = "cover_url"
        const val DURATION_MS = "duration_ms"
        const val PLAY_COUNT = "play_count"
        const val LYRICS = "lyrics"
        const val IS_PREMIUM = "is_premium"
        const val MODERATION_STATUS = "moderation_status"
        const val SUBMITTED_BY_UID = "submitted_by_uid"
        const val REVIEWED_BY = "reviewed_by"
        const val REVIEWED_AT = "reviewed_at"
        const val REVIEW_NOTE = "review_note"
        const val CREATED_AT = "created_at"
    }

    object SongArtistFields {
        const val SONG_ID = "song_id"
        const val ARTIST_ID = "artist_id"
        const val ARTIST_ROLE = "artist_role"
    }

    object SongAudioTierFields {
        const val SONG_ID = "song_id"
        const val QUALITY_TIER = "quality_tier"
        const val AUDIO_URL = "audio_url"
        const val BITRATE_KBPS = "bitrate_kbps"
        const val REQUIRES_PREMIUM = "requires_premium"
    }

    object PlaylistFields {
        const val ID = "id"
        const val NAME = "name"
        const val DESCRIPTION = "description"
        const val OWNER_ID = "owner_id"
        const val COVER_URL = "cover_url"
        const val IS_PUBLIC = "is_public"
        const val IS_COLLABORATIVE = "is_collaborative"
        const val LAST_EDITED_BY = "last_edited_by"
        const val CREATED_AT = "created_at"
        const val UPDATED_AT = "updated_at"
    }

    object PlaylistSongFields {
        const val PLAYLIST_ID = "playlist_id"
        const val SONG_ID = "song_id"
        const val POSITION = "position"
        const val ADDED_BY = "added_by"
        const val ADDED_AT = "added_at"
    }

    object PlaylistMemberFields {
        const val PLAYLIST_ID = "playlist_id"
        const val USER_ID = "user_id"
        const val MEMBER_ROLE = "member_role"
        const val JOINED_AT = "joined_at"
    }

    object LibraryRelationFields {
        const val USER_ID = "user_id"
        const val SONG_ID = "song_id"
        const val ARTIST_ID = "artist_id"
        const val ALBUM_ID = "album_id"
        const val PLAYLIST_ID = "playlist_id"
        const val FOLLOWER_UID = "follower_uid"
        const val TARGET_UID = "target_uid"
        const val IS_PINNED = "is_pinned"
        const val PLAYED_AT = "played_at"
        const val PLAY_COUNT_BY_USER = "play_count_by_user"
        const val CREATED_AT = "created_at"
    }

    object ListeningRoomFields {
        const val ID = "id"
        const val HOST_ID = "host_id"
        const val ROOM_NAME = "room_name"
        const val IS_ACTIVE = "is_active"
        const val CURRENT_SONG_ID = "current_song_id"
        const val IS_PLAYING = "is_playing"
        const val POSITION_MS = "position_ms"
        const val CREATED_AT = "created_at"
        const val UPDATED_AT = "updated_at"
    }

    object RoomMemberFields {
        const val ROOM_ID = "room_id"
        const val USER_ID = "user_id"
        const val JOINED_AT = "joined_at"
    }

    object RoomQueueFields {
        const val ROOM_ID = "room_id"
        const val POSITION = "position"
        const val SONG_ID = "song_id"
        const val ADDED_BY = "added_by"
        const val ADDED_AT = "added_at"
    }

    object PaymentOrderFields {
        const val ORDER_ID = "order_id"
        const val USER_ID = "user_id"
        const val AMOUNT = "amount"
        const val STATUS = "status"
        const val VNP_TRANSACTION_NO = "vnp_transaction_no"
        const val VNP_RESPONSE_CODE = "vnp_response_code"
        const val VNP_PAY_DATE = "vnp_pay_date"
        const val CREATED_AT = "created_at"
        const val UPDATED_AT = "updated_at"
    }

    object SubscriptionFields {
        const val ID = "id"
        const val USER_ID = "user_id"
        const val ORDER_ID = "order_id"
        const val AMOUNT = "amount"
        const val STATUS = "status"
        const val START_DATE = "start_date"
        const val END_DATE = "end_date"
        const val CANCELLED_AT = "cancelled_at"
        const val CANCELLATION_REASON = "cancellation_reason"
    }

    object TierPolicyFields {
        const val TIER_CODE = "tier_code"
        const val PREVIEW_SECONDS = "preview_seconds"
        const val DAILY_AI_PLAYLIST_LIMIT = "daily_ai_playlist_limit"
        const val CAN_STREAM_NORMAL = "can_stream_normal"
        const val CAN_STREAM_HIGH = "can_stream_high"
        const val CAN_STREAM_LOSSLESS = "can_stream_lossless"
        const val CAN_CREATE_LIVE_JAM = "can_create_live_jam"
        const val CAN_JOIN_LIVE_JAM = "can_join_live_jam"
        const val CAN_USE_MUSIC_DNA = "can_use_music_dna"
        const val CAN_MULTI_DEVICE_SYNC = "can_multi_device_sync"
    }

    object UserDailyUsageFields {
        const val USER_ID = "user_id"
        const val DATE_KEY = "date_key"
        const val AI_PLAYLISTS_USED = "ai_playlists_used"
        const val UPDATED_AT = "updated_at"
    }

    object FeedbackReportFields {
        const val ID = "id"
        const val USER_ID = "user_id"
        const val FEEDBACK_TYPE = "feedback_type"
        const val RELATED_SONG_ID = "related_song_id"
        const val TITLE = "title"
        const val CONTENT = "content"
        const val DEVICE_INFO = "device_info"
        const val STATUS = "status"
        const val HANDLED_BY = "handled_by"
        const val ADMIN_REPLY = "admin_reply"
        const val CREATED_AT = "created_at"
        const val UPDATED_AT = "updated_at"
    }

    object DataExportLogFields {
        const val ID = "id"
        const val UID_HASH = "uid_hash"
        const val PLAYLIST_COUNT = "playlist_count"
        const val FAVORITE_SONGS_COUNT = "favorite_songs_count"
        const val FOLLOWING_COUNT = "following_count"
        const val EXPORTED_AT = "exported_at"
    }
}
