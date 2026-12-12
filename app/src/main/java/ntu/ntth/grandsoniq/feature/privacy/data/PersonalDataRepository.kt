package ntu.ntth.grandsoniq.feature.privacy.data

import android.content.ContentValues
import android.content.Context
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.FileProvider
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.EmailAuthProvider
import com.google.firebase.auth.FacebookAuthProvider
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseAuthInvalidCredentialsException
import com.google.firebase.auth.FirebaseAuthRecentLoginRequiredException
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldPath
import com.google.firebase.firestore.FirebaseFirestore
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import ntu.ntth.grandsoniq.R
import ntu.ntth.grandsoniq.core.locale.AppLocaleManager
import ntu.ntth.grandsoniq.core.model.AccountDeletionResult
import ntu.ntth.grandsoniq.core.model.PersonalDataExportResult
import ntu.ntth.grandsoniq.core.model.PersonalDataExportSummary
import ntu.ntth.grandsoniq.core.model.PersonalDataSecurityGuard
import ntu.ntth.grandsoniq.core.model.PlaylistPermissionChecker
import ntu.ntth.grandsoniq.core.model.User
import ntu.ntth.grandsoniq.core.network.toAlbumSafe
import ntu.ntth.grandsoniq.core.network.toArtistSafe
import ntu.ntth.grandsoniq.core.network.toPlaylistSafe
import ntu.ntth.grandsoniq.core.network.toSongSafe
import ntu.ntth.grandsoniq.core.network.toUserSafe
import ntu.ntth.grandsoniq.feature.auth.data.AuthRepository
import ntu.ntth.grandsoniq.feature.settings.data.SettingsRepository
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import javax.inject.Inject
import javax.inject.Singleton

data class IdentityProviderStatus(
    val uid: String = "",
    val email: String = "",
    val requiresPasswordReauth: Boolean = false,
    val providerDescription: String = ""
)

@Singleton
class PersonalDataRepository @Inject constructor(
    private val auth: FirebaseAuth,
    private val firestore: FirebaseFirestore,
    private val settingsRepository: SettingsRepository,
    private val authRepository: AuthRepository,
    private val appLocaleManager: AppLocaleManager,
    @param:ApplicationContext private val appContext: Context
) {

    fun currentIdentityStatus(): IdentityProviderStatus {
        val firebaseUser = auth.currentUser ?: return IdentityProviderStatus()
        val providerIds = firebaseUser.providerData.map { it.providerId }
        val hasPasswordProvider = EmailAuthProvider.PROVIDER_ID in providerIds &&
            !firebaseUser.email.isNullOrBlank()
        val hasFacebookProvider = FacebookAuthProvider.PROVIDER_ID in providerIds
        val desc = when {
            hasPasswordProvider -> appLocaleManager.getString(R.string.privacy_provider_email, firebaseUser.email.orEmpty())
            hasFacebookProvider -> appLocaleManager.getString(
                R.string.privacy_provider_facebook,
                firebaseUser.email?.ifBlank { firebaseUser.uid } ?: firebaseUser.uid
            )
            else -> appLocaleManager.getString(R.string.privacy_provider_firebase, firebaseUser.uid.take(8))
        }
        return IdentityProviderStatus(
            uid = firebaseUser.uid,
            email = firebaseUser.email.orEmpty(),
            requiresPasswordReauth = hasPasswordProvider,
            providerDescription = desc
        )
    }

    /**
     * Xuất toàn bộ dữ liệu cá nhân của CHÍNH chủ tài khoản đang đăng nhập:
     * - Hồ sơ, Playlist (sở hữu & cộng tác), Danh sách yêu thích, Danh sách theo dõi, Cài đặt & Gói nghe.
     * - Tạo tệp JSON tải xuống được (lưu vào thư mục Downloads/GrandSoniq trên Android 10+ và FileProvider).
     */
    suspend fun exportMyPersonalData(): Result<PersonalDataExportResult> = withContext(Dispatchers.IO) {
        runCatching {
            val firebaseUser = auth.currentUser
                ?: throw SecurityException(appLocaleManager.getString(R.string.privacy_err_need_login_export))
            val uid = PersonalDataSecurityGuard.requireSelfOwner(firebaseUser.uid, firebaseUser.uid)

            val freshToken = firebaseUser.getIdToken(true).await()?.token
                ?: throw SecurityException(appLocaleManager.getString(R.string.privacy_err_invalid_session))

            val deviceSettingsJson = loadLocalDeviceSettingsJson()

            var source = "cloud_function"
            val rootJson: JSONObject = when (
                val outcome = callCloudFunction("exportPersonalData", JSONObject(), freshToken)
            ) {
                is CloudOutcome.Success -> {
                    val rawJson = outcome.data.optString("exportJsonString")
                    if (rawJson.isNotBlank()) {
                        JSONObject(rawJson)
                    } else {
                        source = "firestore_client_fallback"
                        buildSelfExportJsonFromFirestore(uid)
                    }
                }
                is CloudOutcome.ServerRejected -> throw IllegalStateException(outcome.message)
                CloudOutcome.NotDeployed -> {
                    source = "firestore_client_fallback"
                    buildSelfExportJsonFromFirestore(uid)
                }
            }

            // Gộp cài đặt cục bộ trên thiết bị vào mục `settings`
            val settingsObj = rootJson.optJSONObject("settings") ?: JSONObject()
            settingsObj.put("deviceSettings", deviceSettingsJson)
            rootJson.put("settings", settingsObj)

            val formattedJson = rootJson.toString(2)
            val summary = extractSummary(uid, rootJson)

            val now = System.currentTimeMillis()
            val fileStamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).apply {
                timeZone = TimeZone.getTimeZone("UTC")
            }.format(Date(now))
            val fileName = "grandsoniq_personal_data_${uid.take(8)}_$fileStamp.json"

            val written = writeExportFile(fileName = fileName, jsonContent = formattedJson)

            PersonalDataExportResult(
                fileName = fileName,
                fileSizeBytes = written.sizeBytes,
                shareUriString = written.shareUriString,
                displayLocation = written.displayLocation,
                exportedAtMillis = now,
                summary = summary,
                source = source
            )
        }
    }

    /**
     * Xóa tài khoản hoàn toàn thông qua Cloud Function phía máy chủ (`requestAccountDeletion`):
     * 1. Xác nhận chính chủ tài khoản & xác nhận lại danh tính (`reauthenticate` + fresh ID token).
     * 2. Gửi yêu cầu lên Cloud Function để dọn Firestore, Firebase Storage, hủy gói đăng ký,
     *    lưu giữ/ẩn danh dữ liệu theo nghĩa vụ pháp lý và xóa Firebase Auth user.
     * 3. Dọn dữ liệu cục bộ trên thiết bị và đăng xuất.
     */
    suspend fun verifyIdentityAndDeleteAccount(
        password: String,
        confirmationPhrase: String
    ): Result<AccountDeletionResult> = withContext(Dispatchers.IO) {
        runCatching {
            val firebaseUser = auth.currentUser
                ?: throw SecurityException(appLocaleManager.getString(R.string.privacy_err_need_login_delete))
            PersonalDataSecurityGuard.requireSelfOwner(firebaseUser.uid, firebaseUser.uid)

            if (!PersonalDataSecurityGuard.isValidDeletionPhrase(confirmationPhrase)) {
                throw IllegalArgumentException(
                    appLocaleManager.getString(
                        R.string.privacy_err_confirm_phrase,
                        PersonalDataSecurityGuard.DELETE_CONFIRMATION_PHRASE
                    )
                )
            }

            val identity = currentIdentityStatus()
            if (identity.requiresPasswordReauth) {
                if (password.isBlank()) {
                    throw IllegalArgumentException(appLocaleManager.getString(R.string.privacy_err_enter_password))
                }
                val credential = EmailAuthProvider.getCredential(identity.email, password)
                try {
                    firebaseUser.reauthenticate(credential).await()
                } catch (e: FirebaseAuthInvalidCredentialsException) {
                    throw SecurityException(appLocaleManager.getString(R.string.privacy_err_wrong_password), e)
                } catch (e: FirebaseAuthRecentLoginRequiredException) {
                    throw SecurityException(appLocaleManager.getString(R.string.privacy_err_relogin_required), e)
                }
            } else {
                firebaseUser.reload().await()
            }

            // Làm mới ID Token sau bước re-authentication để `auth_time` phía server đạt điều kiện
            val freshToken = firebaseUser.getIdToken(true).await()?.token
                ?: throw SecurityException(appLocaleManager.getString(R.string.privacy_err_refresh_token))

            val payload = JSONObject().apply {
                put("confirmationPhrase", PersonalDataSecurityGuard.DELETE_CONFIRMATION_PHRASE)
                put("identityVerified", true)
            }

            val serverResult = when (
                val outcome = callCloudFunction("requestAccountDeletion", payload, freshToken)
            ) {
                is CloudOutcome.Success -> outcome.data
                is CloudOutcome.ServerRejected -> throw IllegalStateException(outcome.message)
                CloudOutcome.NotDeployed -> throw IllegalStateException(
                    appLocaleManager.getString(R.string.privacy_err_delete_requires_cf)
                )
            }

            // Dọn dữ liệu cục bộ trên thiết bị & đăng xuất sau khi server đã xóa thành công
            runCatching { settingsRepository.clearPlaybackCache() }
            runCatching { authRepository.signOut() }

            AccountDeletionResult(
                firestoreCleaned = serverResult.optBoolean("firestoreCleaned", true),
                storageCleaned = serverResult.optBoolean("storageCleaned", true),
                authDeleted = serverResult.optBoolean("authDeleted", true),
                deletedPlaylistsCount = serverResult.optInt("deletedPlaylistsCount", 0),
                leftCollaborativePlaylistsCount = serverResult.optInt("leftCollaborativePlaylistsCount", 0),
                deletedCommentsCount = serverResult.optInt("deletedCommentsCount", 0),
                storageFilesDeleted = serverResult.optInt("storageFilesDeleted", 0),
                storageStatusNote = serverResult.optString("storageStatusNote"),
                cancelledSubscriptionsCount = serverResult.optInt("cancelledSubscriptionsCount", 0),
                retainedSubscriptionRecordsCount = serverResult.optInt("retainedSubscriptionRecordsCount", 0),
                legalRetentionRecordId = serverResult.optString("legalRetentionRecordId"),
                retentionYears = serverResult.optInt("retentionYears", 5),
                message = serverResult.optString("message")
                    .ifBlank { appLocaleManager.getString(R.string.privacy_delete_default_success) }
            )
        }
    }

    private suspend fun loadLocalDeviceSettingsJson(): JSONObject {
        val language = settingsRepository.language.value
        val quality = settingsRepository.audioQuality.first()
        val wifiOnly = settingsRepository.wifiOnlyDownload.first()
        val dataSaver = settingsRepository.dataSaver.first()
        val darkMode = settingsRepository.darkModeEnabled.first()
        val privateListening = settingsRepository.privateListeningEnabled.first()
        val hideFriends = settingsRepository.hideFriendsWidgetOnLockScreen.first()
        val playerPrefs = settingsRepository.observePlayerPreferences().first()

        return JSONObject().apply {
            put("languageCode", language.code)
            put("audioQuality", quality.key)
            put("wifiOnlyDownload", wifiOnly)
            put("dataSaver", dataSaver)
            put("darkModeEnabled", darkMode)
            put("privateListeningEnabled", privateListening)
            put("hideFriendsWidgetOnLockScreen", hideFriends)
            put("eqPreset", playerPrefs.eqPreset)
            put("crossfadeSeconds", playerPrefs.crossfadeSeconds)
            put("repeatMode", playerPrefs.repeatMode)
            put("isShuffle", playerPrefs.isShuffle)
        }
    }

    private suspend fun buildSelfExportJsonFromFirestore(uid: String): JSONObject = coroutineScope {
        val userDocDeferred = async { firestore.collection("users").document(uid).get().await() }
        val ownedPlaylistsDeferred = async {
            firestore.collection("playlists").whereEqualTo("ownerId", uid).get().await()
        }
        val collabPlaylistsDeferred = async {
            firestore.collection("playlists").whereArrayContains("collaboratorIds", uid).get().await()
        }
        val subsDeferred = async {
            runCatching {
                firestore.collection("subscriptions").whereEqualTo("userId", uid).get().await().documents
            }.getOrDefault(emptyList())
        }

        val user = userDocDeferred.await().toUserSafe() ?: User(
            uid = uid,
            displayName = auth.currentUser?.displayName.orEmpty(),
            email = auth.currentUser?.email.orEmpty(),
            avatarUrl = auth.currentUser?.photoUrl?.toString().orEmpty()
        )

        val favSongsDeferred = async { fetchByIds("songs", user.favoriteSongIds) { it.toSongSafe() } }
        val recentSongsDeferred = async { fetchByIds("songs", user.recentSongIds) { it.toSongSafe() } }
        val savedAlbumsDeferred = async { fetchByIds("albums", user.savedAlbumIds) { it.toAlbumSafe() } }
        val artistsDeferred = async { fetchByIds("artists", user.followingArtistIds) { it.toArtistSafe() } }
        val usersDeferred = async { fetchByIds("users", user.followingUserIds) { it.toUserSafe() } }

        val playlistArray = JSONArray()
        val seenIds = mutableSetOf<String>()
        (ownedPlaylistsDeferred.await().documents + collabPlaylistsDeferred.await().documents)
            .mapNotNull { it.toPlaylistSafe() }
            .forEach { pl ->
                if (!seenIds.add(pl.id)) return@forEach
                playlistArray.put(JSONObject().apply {
                    put("id", pl.id)
                    put("name", pl.name)
                    put("description", pl.description)
                    put("myRole", PlaylistPermissionChecker.resolveRole(pl, uid).firestoreValue)
                    put("isPublic", pl.isPublic)
                    put("isCollaborative", pl.isCollaborative)
                    put("songIds", JSONArray(pl.songIds))
                    put("memberRoles", JSONObject(pl.memberRoles))
                    put("createdAt", pl.createdAt)
                })
            }

        val favSongs = favSongsDeferred.await()
        val favSongObjs = JSONArray().apply {
            favSongs.forEach { song ->
                put(JSONObject().apply {
                    put("id", song.id)
                    put("title", song.title)
                    put("artistName", song.artistName)
                    put("albumId", song.albumId)
                })
            }
        }
        val savedAlbumObjs = JSONArray().apply {
            savedAlbumsDeferred.await().forEach { album ->
                put(JSONObject().apply {
                    put("id", album.id)
                    put("title", album.title)
                    put("artistName", album.artistName)
                })
            }
        }
        val recentSongObjs = JSONArray().apply {
            recentSongsDeferred.await().forEach { song ->
                put(JSONObject().apply {
                    put("id", song.id)
                    put("title", song.title)
                    put("artistName", song.artistName)
                })
            }
        }
        val followingArtistObjs = JSONArray().apply {
            artistsDeferred.await().forEach { artist ->
                put(JSONObject().apply {
                    put("id", artist.id)
                    put("name", artist.name)
                    put("isVerified", artist.isVerified)
                })
            }
        }
        val followingUserObjs = JSONArray().apply {
            usersDeferred.await().forEach { followedUser ->
                put(JSONObject().apply {
                    put("uid", followedUser.uid)
                    put("displayName", followedUser.displayName)
                })
            }
        }
        val subsObjs = JSONArray().apply {
            subsDeferred.await().forEach { doc ->
                put(JSONObject(doc.data.orEmpty()))
            }
        }

        val isoNow = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }.format(Date())

        JSONObject().apply {
            put("schemaVersion", "1.0")
            put("exportedAtIso", isoNow)
            put("accountOwnerUid", uid)
            put("profile", JSONObject().apply {
                put("uid", user.uid)
                put("displayName", user.displayName)
                put("email", user.email)
                put("avatarUrl", user.avatarUrl)
                put("listeningTier", user.listeningTier.ifBlank { if (user.isPremium) "premium" else "free" })
                put("isPremium", user.isPremium)
                put("premiumUntil", user.premiumUntil ?: JSONObject.NULL)
                put("roles", JSONArray(user.adminRoles.map { it.key }))
                put("representedPublisherIds", JSONArray(user.representedPublisherIds))
                put("accountStatus", user.accountStatus)
                put("createdAt", user.createdAt)
            })
            put("playlists", playlistArray)
            put("favorites", JSONObject().apply {
                put("songIds", JSONArray(user.favoriteSongIds))
                put("songs", favSongObjs)
                put("savedAlbumIds", JSONArray(user.savedAlbumIds))
                put("savedAlbums", savedAlbumObjs)
            })
            put("recentHistory", JSONObject().apply {
                put("recentSongIds", JSONArray(user.recentSongIds))
                put("recentSongs", recentSongObjs)
            })
            put("following", JSONObject().apply {
                put("artists", followingArtistObjs)
                put("users", followingUserObjs)
            })
            put("settings", JSONObject().apply {
                put("cloudSettings", JSONObject().apply {
                    put("languageCode", user.settings.languageCode)
                    put("audioQuality", user.settings.audioQuality)
                    put("wifiOnlyDownload", user.settings.wifiOnlyDownload)
                    put("dataSaver", user.settings.dataSaver)
                })
            })
            put("subscriptions", subsObjs)
        }
    }

    private fun extractSummary(uid: String, rootJson: JSONObject): PersonalDataExportSummary {
        val profile = rootJson.optJSONObject("profile")
        val playlists = rootJson.optJSONArray("playlists")
        val favorites = rootJson.optJSONObject("favorites")
        val following = rootJson.optJSONObject("following")
        val favSongIds = favorites?.optJSONArray("songIds")
        val savedAlbumIds = favorites?.optJSONArray("savedAlbumIds")
        val followingArtists = following?.optJSONArray("artists")
        val followingUsers = following?.optJSONArray("users")

        return PersonalDataExportSummary(
            ownerUid = uid,
            displayName = profile?.optString("displayName").orEmpty(),
            email = profile?.optString("email").orEmpty(),
            playlistCount = playlists?.length() ?: 0,
            favoriteSongCount = favSongIds?.length() ?: 0,
            savedAlbumCount = savedAlbumIds?.length() ?: 0,
            followingArtistCount = followingArtists?.length() ?: 0,
            followingUserCount = followingUsers?.length() ?: 0,
            hasSettings = rootJson.has("settings")
        )
    }

    private data class WrittenExportFile(
        val shareUriString: String,
        val displayLocation: String,
        val sizeBytes: Long
    )

    private fun writeExportFile(fileName: String, jsonContent: String): WrittenExportFile {
        val bytes = jsonContent.toByteArray(Charsets.UTF_8)

        // Luôn ghi bản sao nội bộ để có FileProvider URI ổn định cho Chia sẻ / Mở
        val exportDir = File(appContext.filesDir, "exports").apply {
            if (!exists()) mkdirs()
        }
        val internalFile = File(exportDir, fileName)
        internalFile.writeBytes(bytes)

        val shareUri = FileProvider.getUriForFile(
            appContext,
            "${appContext.packageName}.fileprovider",
            internalFile
        )

        var displayLocation = internalFile.absolutePath
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            runCatching {
                val values = ContentValues().apply {
                    put(MediaStore.Downloads.DISPLAY_NAME, fileName)
                    put(MediaStore.Downloads.MIME_TYPE, "application/json")
                    put(MediaStore.Downloads.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/GrandSoniq")
                    put(MediaStore.Downloads.IS_PENDING, 1)
                }
                val resolver = appContext.contentResolver
                val downloadUri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                if (downloadUri != null) {
                    resolver.openOutputStream(downloadUri)?.use { out ->
                        out.write(bytes)
                    }
                    values.clear()
                    values.put(MediaStore.Downloads.IS_PENDING, 0)
                    resolver.update(downloadUri, values, null, null)
                    displayLocation = "Downloads/GrandSoniq/$fileName"
                }
            }
        }

        return WrittenExportFile(
            shareUriString = shareUri.toString(),
            displayLocation = displayLocation,
            sizeBytes = bytes.size.toLong()
        )
    }

    private suspend fun <T> fetchByIds(
        collection: String,
        ids: List<String>,
        mapper: (DocumentSnapshot) -> T?
    ): List<T> = coroutineScope {
        val cleanIds = ids.filter { it.isNotBlank() }.distinct()
        if (cleanIds.isEmpty()) return@coroutineScope emptyList()
        cleanIds.chunked(10).map { chunk ->
            async {
                runCatching {
                    firestore.collection(collection)
                        .whereIn(FieldPath.documentId(), chunk)
                        .get()
                        .await()
                        .documents
                        .mapNotNull(mapper)
                }.getOrDefault(emptyList())
            }
        }.awaitAll().flatten()
    }

    private sealed interface CloudOutcome {
        data class Success(val data: JSONObject) : CloudOutcome
        data class ServerRejected(val message: String) : CloudOutcome
        data object NotDeployed : CloudOutcome
    }

    private fun callCloudFunction(
        functionName: String,
        payload: JSONObject,
        idToken: String
    ): CloudOutcome {
        return try {
            val projectId = FirebaseApp.getInstance().options.projectId
                ?.takeIf { it.isNotBlank() }
                ?: return CloudOutcome.NotDeployed
            val url = URL("https://$FUNCTIONS_REGION-$projectId.cloudfunctions.net/$functionName")
            val conn = (url.openConnection() as HttpURLConnection).apply {
                connectTimeout = 8_000
                readTimeout = 20_000
                requestMethod = "POST"
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
                setRequestProperty("Authorization", "Bearer $idToken")
            }
            try {
                val wrapped = JSONObject().put("data", payload).toString()
                conn.outputStream.use { it.write(wrapped.toByteArray(Charsets.UTF_8)) }
                val code = conn.responseCode
                if (code == HttpURLConnection.HTTP_NOT_FOUND) {
                    return CloudOutcome.NotDeployed
                }
                if (code !in 200..299) {
                    val errBody = runCatching {
                        conn.errorStream?.bufferedReader()?.use { it.readText() }.orEmpty()
                    }.getOrDefault("")
                    val message = runCatching {
                        JSONObject(errBody).optJSONObject("error")?.optString("message").orEmpty()
                    }.getOrDefault("").ifBlank { appLocaleManager.getString(R.string.privacy_err_server_rejected, code) }
                    return CloudOutcome.ServerRejected(message)
                }
                val body = conn.inputStream.bufferedReader().use { it.readText() }
                val parsed = JSONObject(body)
                CloudOutcome.Success(parsed.optJSONObject("result") ?: parsed)
            } finally {
                conn.disconnect()
            }
        } catch (_: Exception) {
            CloudOutcome.NotDeployed
        }
    }

    companion object {
        private const val FUNCTIONS_REGION = "us-central1"
    }
}
