package ntu.ntth.grandsoniq.feature.auth.data

import android.content.Context
import android.os.Bundle
import android.util.Log
import androidx.core.net.toUri
import com.facebook.AccessToken
import com.facebook.FacebookSdk
import com.facebook.GraphRequest
import com.facebook.Profile
import com.facebook.login.LoginManager
import com.google.firebase.FirebaseException
import com.google.firebase.FirebaseNetworkException
import com.google.firebase.auth.FacebookAuthProvider
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseAuthException
import com.google.firebase.auth.FirebaseAuthInvalidCredentialsException
import com.google.firebase.auth.FirebaseAuthInvalidUserException
import com.google.firebase.auth.FirebaseAuthUserCollisionException
import com.google.firebase.auth.FirebaseAuthWeakPasswordException
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.GoogleAuthProvider
import com.google.firebase.auth.UserProfileChangeRequest
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.shareIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import ntu.ntth.grandsoniq.R
import ntu.ntth.grandsoniq.core.auth.AdminRole
import ntu.ntth.grandsoniq.core.locale.AppLocaleManager
import ntu.ntth.grandsoniq.core.model.Publisher
import ntu.ntth.grandsoniq.core.model.User
import ntu.ntth.grandsoniq.core.network.toPublisherSafe
import ntu.ntth.grandsoniq.core.network.toUserRoleSafe
import ntu.ntth.grandsoniq.core.network.toUserSafe
import ntu.ntth.grandsoniq.core.notifications.FcmTokenManager
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

internal fun Throwable.isEmailProviderConflict(): Boolean =
    (this is FirebaseAuthException && errorCode == "ERROR_ACCOUNT_EXISTS_WITH_DIFFERENT_CREDENTIAL") ||
        (this is FirebaseException && message.orEmpty().contains("GRANDSONIQ_EMAIL_PROVIDER_CONFLICT"))

data class UserSnapshotSyncState(
    val uid: String,
    val user: User?,
    val isFromCache: Boolean,
    val hasPendingWrites: Boolean,
    val hasError: Boolean = false,
    val snapshotAtMs: Long = System.currentTimeMillis()
)

interface AuthRepository {
    val currentUserUid: String?
    fun observeCurrentUser(): Flow<User?>
    fun observeUserSnapshotSync(): Flow<UserSnapshotSyncState?> = emptyFlow()
    suspend fun signInWithEmail(email: String, password: String): Result<User>
    suspend fun registerWithEmail(displayName: String, email: String, password: String): Result<User>
    suspend fun signInWithFacebookToken(accessToken: String): Result<User>
    suspend fun signInWithGoogle(idToken: String): Result<User>
    suspend fun sendPasswordResetEmail(email: String): Result<Unit>
    suspend fun updateProfile(uid: String, displayName: String?, avatarUrl: String?)
    suspend fun updatePersonalInfo(
        uid: String,
        displayName: String?,
        avatarUrl: String?,
        gender: String?,
        birthDate: String?
    )
    fun hasPasswordProvider(): Boolean
    suspend fun changePassword(currentPassword: String, newPassword: String): Result<Unit>
    fun signOut()
}

@Singleton
class AuthRepositoryImpl @Inject constructor(
    private val auth: FirebaseAuth,
    private val firestore: FirebaseFirestore,
    @ApplicationContext private val appContext: Context,
    private val fcmTokenManager: FcmTokenManager,
    private val appLocaleManager: AppLocaleManager
) : AuthRepository {

    private val repairingUids = ConcurrentHashMap.newKeySet<String>()
    private val repoScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _userSnapshotSync = MutableStateFlow<UserSnapshotSyncState?>(null)

    private data class FacebookProfileInfo(
        val fbUserId: String = "",
        val name: String = "",
        val email: String = "",
        val avatarUrl: String = ""
    )

    private val sharedCurrentUserFlow: Flow<User?> = buildCurrentUserFlow()
        .distinctUntilChanged()
        .shareIn(
            scope = repoScope,
            started = SharingStarted.WhileSubscribed(stopTimeoutMillis = 5_000L),
            replay = 1
        )

    override val currentUserUid: String?
        get() = auth.currentUser?.uid

    override fun observeCurrentUser(): Flow<User?> = sharedCurrentUserFlow

    override fun observeUserSnapshotSync(): Flow<UserSnapshotSyncState?> = _userSnapshotSync.asStateFlow()

    private fun buildCurrentUserFlow(): Flow<User?> = callbackFlow {
        ensureFacebookSdkInitialized()
        var userDocListener: ListenerRegistration? = null
        var publishersListener: ListenerRegistration? = null
        var artistsListener: ListenerRegistration? = null
        var managedArtistDocListener: ListenerRegistration? = null
        var watchedManagedArtistId: String? = null
        var metadataLoadJob: kotlinx.coroutines.Job? = null
        var latestUserDoc: User? = null
        var latestRoles: List<AdminRole> = emptyList()
        var latestArtistIds: List<String> = emptyList()
        var latestArtistName: String? = null
        var latestArtistAvatar: String? = null
        var latestPublishers: List<Publisher> = emptyList()
        var currentUid: String? = null

        fun detachFirestoreListeners() {
            userDocListener?.remove()
            userDocListener = null
            publishersListener?.remove()
            publishersListener = null
            artistsListener?.remove()
            artistsListener = null
            managedArtistDocListener?.remove()
            managedArtistDocListener = null
            watchedManagedArtistId = null
            metadataLoadJob?.cancel()
            metadataLoadJob = null
        }

        fun emitMergedUser(firebaseUser: FirebaseUser, fallbackUser: User) {
            val base = latestUserDoc ?: fallbackUser
            val mergedAvatar = choosePreferredAvatar(
                primary = base.avatarUrl,
                fallback = fallbackUser.avatarUrl
            )
            val effectiveRoles = if (latestRoles.isNotEmpty()) latestRoles else base.adminRoles
            val effectiveArtists = (base.managedArtistIds + latestArtistIds)
                .map { it.trim() }
                .filter { it.isNotBlank() }
                .distinct()
            val isPureArtist = AdminRole.ARTIST in effectiveRoles &&
                AdminRole.ADMIN !in effectiveRoles &&
                AdminRole.EDITOR !in effectiveRoles &&
                AdminRole.PUBLISHER !in effectiveRoles
            val isPurePublisher = AdminRole.PUBLISHER in effectiveRoles &&
                AdminRole.ADMIN !in effectiveRoles &&
                AdminRole.EDITOR !in effectiveRoles
            val primaryPub = ntu.ntth.grandsoniq.core.model.resolvePrimaryPublisher(latestPublishers, base.displayName)
            val realPublisherLogo = primaryPub?.logoUrl
                ?.takeUnless { ntu.ntth.grandsoniq.core.model.isPlaceholderAvatarUrl(it) }
                ?: latestPublishers
                    .firstOrNull { !ntu.ntth.grandsoniq.core.model.isPlaceholderAvatarUrl(it.logoUrl) }
                    ?.logoUrl
            val realArtistAvatar = latestArtistAvatar
                ?.takeUnless { ntu.ntth.grandsoniq.core.model.isPlaceholderAvatarUrl(it) }
            val syncedDisplayName = when {
                isPureArtist -> latestArtistName?.takeIf { it.isNotBlank() } ?: base.displayName
                isPurePublisher -> primaryPub?.name?.takeIf { it.isNotBlank() } ?: base.displayName
                else -> base.displayName
            }
            val syncedAvatar = when {
                AdminRole.ARTIST in effectiveRoles && !realArtistAvatar.isNullOrBlank() ->
                    if (isPureArtist || ntu.ntth.grandsoniq.core.model.isPlaceholderAvatarUrl(mergedAvatar)) {
                        realArtistAvatar
                    } else {
                        mergedAvatar
                    }
                AdminRole.PUBLISHER in effectiveRoles && !realPublisherLogo.isNullOrBlank() ->
                    if (isPurePublisher || ntu.ntth.grandsoniq.core.model.isPlaceholderAvatarUrl(mergedAvatar)) {
                        realPublisherLogo
                    } else {
                        mergedAvatar
                    }
                !realPublisherLogo.isNullOrBlank() && ntu.ntth.grandsoniq.core.model.isPlaceholderAvatarUrl(mergedAvatar) ->
                    realPublisherLogo
                !realArtistAvatar.isNullOrBlank() && ntu.ntth.grandsoniq.core.model.isPlaceholderAvatarUrl(mergedAvatar) ->
                    realArtistAvatar
                else -> mergedAvatar
            }
            trySend(
                base.copy(
                    displayName = syncedDisplayName,
                    avatarUrl = syncedAvatar,
                    adminRoles = effectiveRoles,
                    managedArtistIds = effectiveArtists,
                    representedPublishers = latestPublishers
                )
            )
        }

        val authListener = FirebaseAuth.AuthStateListener { firebaseAuth ->
            detachFirestoreListeners()

            val firebaseUser = firebaseAuth.currentUser
            if (firebaseUser == null) {
                currentUid = null
                latestUserDoc = null
                latestRoles = emptyList()
                latestArtistIds = emptyList()
                latestArtistName = null
                latestArtistAvatar = null
                latestPublishers = emptyList()
                _userSnapshotSync.value = null
                trySend(null)
            } else {
                val uid = firebaseUser.uid
                if (uid != currentUid) {
                    currentUid = uid
                    latestUserDoc = null
                    latestRoles = emptyList()
                    latestArtistIds = emptyList()
                    latestArtistName = null
                    latestArtistAvatar = null
                    latestPublishers = emptyList()
                }
                val initialUser = firebaseUser.toFallbackUser()
                emitMergedUser(firebaseUser, initialUser)

                userDocListener = firestore.collection(COLLECTION_USERS)
                    .document(uid)
                    .addSnapshotListener { snapshot, error ->
                        if (error != null) {
                            _userSnapshotSync.value = UserSnapshotSyncState(
                                uid = uid,
                                user = null,
                                isFromCache = true,
                                hasPendingWrites = false,
                                hasError = true
                            )
                            return@addSnapshotListener
                        }
                        val synced = snapshot?.toUserSafe()
                        _userSnapshotSync.value = UserSnapshotSyncState(
                            uid = uid,
                            user = synced,
                            isFromCache = snapshot?.metadata?.isFromCache ?: true,
                            hasPendingWrites = snapshot?.metadata?.hasPendingWrites() ?: false,
                            hasError = false
                        )
                        if (synced != null) {
                            latestUserDoc = synced
                            val primaryManagedId = synced.managedArtistIds
                                .map { it.trim() }
                                .firstOrNull { it.isNotBlank() }
                            if (primaryManagedId != null && primaryManagedId != watchedManagedArtistId) {
                                managedArtistDocListener?.remove()
                                watchedManagedArtistId = primaryManagedId
                                managedArtistDocListener = firestore.collection("artists")
                                    .document(primaryManagedId)
                                    .addSnapshotListener { artSnap, artErr ->
                                        if (artErr != null || currentUid != uid || artSnap == null || !artSnap.exists()) {
                                            return@addSnapshotListener
                                        }
                                        val nextName = artSnap.getString("name")?.trim()?.takeIf { it.isNotBlank() }
                                        val nextAvatar = (artSnap.getString("avatar_url") ?: artSnap.getString("avatarUrl"))
                                            ?.trim()
                                            ?.takeIf { it.isNotBlank() }
                                        if (nextName != latestArtistName || nextAvatar != latestArtistAvatar) {
                                            latestArtistName = nextName
                                            latestArtistAvatar = nextAvatar
                                            emitMergedUser(firebaseUser, initialUser)
                                        }
                                    }
                            }
                            emitMergedUser(firebaseUser, initialUser)
                            val mergedAvatar = choosePreferredAvatar(
                                primary = synced.avatarUrl,
                                fallback = initialUser.avatarUrl
                            )
                            if (needsFacebookAvatarRepair(firebaseUser, mergedAvatar) &&
                                repairingUids.add(uid)
                            ) {
                                launch {
                                    try {
                                        val repaired = repairFacebookAvatarIfPossible(firebaseUser)
                                        if (!repaired.isNullOrBlank()) {
                                            latestUserDoc = (latestUserDoc ?: synced).copy(avatarUrl = repaired)
                                            emitMergedUser(firebaseUser, initialUser)
                                        }
                                    } finally {
                                        repairingUids.remove(uid)
                                    }
                                }
                            }
                        } else if (needsFacebookAvatarRepair(firebaseUser, initialUser.avatarUrl) &&
                            repairingUids.add(uid)
                        ) {
                            launch {
                                try {
                                    val repaired = repairFacebookAvatarIfPossible(firebaseUser)
                                    if (!repaired.isNullOrBlank()) {
                                        trySend(
                                            initialUser.copy(
                                                avatarUrl = repaired,
                                                adminRoles = latestRoles,
                                                representedPublishers = latestPublishers
                                            )
                                        )
                                    }
                                } finally {
                                    repairingUids.remove(uid)
                                }
                            }
                        }
                    }

                publishersListener = firestore.collection(COLLECTION_PUBLISHERS)
                    .whereEqualTo("representative_uid", uid)
                    .addSnapshotListener { snapshot, error ->
                        if (error != null || currentUid != uid) return@addSnapshotListener
                        val syncedPubs = snapshot?.documents
                            ?.mapNotNull { it.toPublisherSafe() }
                            .orEmpty()
                        if (syncedPubs != latestPublishers) {
                            latestPublishers = syncedPubs
                            emitMergedUser(firebaseUser, initialUser)
                        }
                    }

                artistsListener = firestore.collection("artists")
                    .whereEqualTo("owner_uid", uid)
                    .addSnapshotListener { snapshot, error ->
                        if (error != null || currentUid != uid) return@addSnapshotListener
                        val docs = snapshot?.documents.orEmpty()
                        val ids = docs.mapNotNull { it.id.takeIf(String::isNotBlank) }
                        val primaryManagedId = latestUserDoc?.managedArtistIds
                            ?.map { it.trim() }
                            ?.firstOrNull { it.isNotBlank() }
                        val primaryDoc = docs.firstOrNull { it.id == primaryManagedId }
                            ?: docs.firstOrNull { doc ->
                                val av = (doc.getString("avatar_url") ?: doc.getString("avatarUrl"))?.trim()
                                !ntu.ntth.grandsoniq.core.model.isPlaceholderAvatarUrl(av)
                            }
                            ?: docs.firstOrNull()
                        val nextName = primaryDoc?.getString("name")?.trim()?.takeIf { it.isNotBlank() }
                        val nextAvatar = docs
                            .mapNotNull { doc ->
                                (doc.getString("avatar_url") ?: doc.getString("avatarUrl"))?.trim()
                            }
                            .firstOrNull { !ntu.ntth.grandsoniq.core.model.isPlaceholderAvatarUrl(it) }
                        if (ids != latestArtistIds || nextName != latestArtistName || nextAvatar != latestArtistAvatar) {
                            latestArtistIds = (latestArtistIds + ids).distinct()
                            if (nextName != null) latestArtistName = nextName
                            if (nextAvatar != null) latestArtistAvatar = nextAvatar
                            emitMergedUser(firebaseUser, initialUser)
                        }
                    }

                // Tải một lần theo phiên đăng nhập cho user_roles & owned artists.
                metadataLoadJob = launch {
                    val rolesDeferred = async {
                        runCatching {
                            firestore.collection(COLLECTION_USER_ROLES)
                                .whereEqualTo("user_id", uid)
                                .get()
                                .await()
                                .documents
                                .mapNotNull { it.toUserRoleSafe()?.roleCode }
                                .distinct()
                        }.getOrDefault(emptyList())
                    }
                    val ownedArtistsDeferred = async {
                        runCatching {
                            firestore.collection("artists")
                                .whereEqualTo("owner_uid", uid)
                                .get()
                                .await()
                                .documents
                                .mapNotNull { it.id.takeIf(String::isNotBlank) }
                        }.getOrDefault(emptyList())
                    }
                    val fetchedRoles = rolesDeferred.await()
                    val fetchedArtistIds = ownedArtistsDeferred.await()
                    if (currentUid == uid &&
                        (fetchedRoles != latestRoles || fetchedArtistIds != latestArtistIds)
                    ) {
                        latestRoles = fetchedRoles
                        latestArtistIds = fetchedArtistIds
                        emitMergedUser(firebaseUser, initialUser)
                    }
                }
            }
        }
        auth.addAuthStateListener(authListener)
        awaitClose {
            detachFirestoreListeners()
            auth.removeAuthStateListener(authListener)
        }
    }.flowOn(Dispatchers.IO)

    override suspend fun signInWithEmail(email: String, password: String): Result<User> =
        withContext(Dispatchers.IO) {
            runCatching {
                val result = auth.signInWithEmailAndPassword(email.trim(), password).await()
                val firebaseUser = result.user ?: error(appLocaleManager.getString(R.string.auth_err_firebase_fetch))
                syncUserDocument(firebaseUser)
            }.recoverCatching { throw mapAuthException(it) }
        }

    override suspend fun registerWithEmail(
        displayName: String,
        email: String,
        password: String
    ): Result<User> = withContext(Dispatchers.IO) {
        runCatching {
            val cleanName = displayName.trim()
            val result = auth.createUserWithEmailAndPassword(email.trim(), password).await()
            val firebaseUser = result.user ?: error(appLocaleManager.getString(R.string.auth_err_firebase_create))
            if (cleanName.isNotBlank()) {
                val profileUpdates = UserProfileChangeRequest.Builder()
                    .setDisplayName(cleanName)
                    .build()
                runCatching { firebaseUser.updateProfile(profileUpdates).await() }
            }
            syncUserDocument(firebaseUser, explicitDisplayName = cleanName)
        }.recoverCatching { throw mapAuthException(it) }
    }

    override suspend fun signInWithFacebookToken(accessToken: String): Result<User> =
        withContext(Dispatchers.IO) {
            runCatching {
                ensureFacebookSdkInitialized()
                coroutineScope {
                    val fbProfileDeferred = async {
                        withTimeoutOrNull(8_000L) {
                            fetchFacebookProfile(accessToken)
                        } ?: FacebookProfileInfo()
                    }
                    val authDeferred = async {
                        val credential = FacebookAuthProvider.getCredential(accessToken)
                        auth.signInWithCredential(credential).await()
                    }

                    val result = authDeferred.await()
                    val firebaseUser = result.user
                        ?: error(appLocaleManager.getString(R.string.auth_err_firebase_fetch))
                    val fbProfile = fbProfileDeferred.await()
                    val additionalProfile = extractAdditionalFacebookProfile(result.additionalUserInfo?.profile)

                    val resolvedName = fbProfile.name.ifBlank { additionalProfile.name }
                    val resolvedEmail = fbProfile.email.ifBlank { additionalProfile.email }
                    val fallbackFbId = fbProfile.fbUserId
                        .ifBlank { additionalProfile.fbUserId }
                        .ifBlank {
                            firebaseUser.providerData
                                .firstOrNull { it.providerId == FacebookAuthProvider.PROVIDER_ID }
                                ?.uid
                                .orEmpty()
                        }
                    val encodedToken = URLEncoder.encode(accessToken, "UTF-8")
                    val tokenPictureUrl = if (fallbackFbId.isNotBlank()) {
                        "https://graph.facebook.com/$fallbackFbId/picture?width=400&height=400&access_token=$encodedToken"
                    } else {
                        "https://graph.facebook.com/me/picture?width=400&height=400&access_token=$encodedToken"
                    }
                    val sdkCachedAvatar = runCatching {
                        Profile.getCurrentProfile()?.getProfilePictureUri(400, 400)?.toString()
                    }.getOrNull().orEmpty()

                    val resolvedAvatar = choosePreferredAvatar(
                        primary = choosePreferredAvatar(fbProfile.avatarUrl, additionalProfile.avatarUrl),
                        fallback = tokenPictureUrl.ifBlank { sdkCachedAvatar }
                    )

                    if (resolvedAvatar.isNotBlank() || resolvedName.isNotBlank()) {
                        val updates = UserProfileChangeRequest.Builder().apply {
                            if (firebaseUser.displayName.isNullOrBlank() && resolvedName.isNotBlank()) {
                                setDisplayName(resolvedName)
                            }
                            if (resolvedAvatar.isNotBlank()) {
                                setPhotoUri(resolvedAvatar.toUri())
                            }
                        }.build()
                        runCatching { firebaseUser.updateProfile(updates).await() }
                    }

                    syncUserDocument(
                        firebaseUser = firebaseUser,
                        explicitDisplayName = resolvedName,
                        explicitEmail = resolvedEmail,
                        explicitAvatarUrl = resolvedAvatar,
                        fallbackName = appLocaleManager.getString(R.string.auth_facebook_user_fallback)
                    )
                }
            }.recoverCatching { throw mapAuthException(it) }
        }

    override suspend fun signInWithGoogle(idToken: String): Result<User> =
        withContext(Dispatchers.IO) {
            runCatching {
                val credential = GoogleAuthProvider.getCredential(idToken, null)
                val result = auth.signInWithCredential(credential).await()
                val user = result.user ?: error(appLocaleManager.getString(R.string.auth_err_firebase_fetch))
                syncUserDocument(user)
            }
        }

    override suspend fun sendPasswordResetEmail(email: String): Result<Unit> =
        withContext(Dispatchers.IO) {
            runCatching {
                auth.setLanguageCode(appLocaleManager.currentLanguageValue().code)
                auth.sendPasswordResetEmail(email.trim()).await()
                Unit
            }.recoverCatching { throw mapAuthException(it) }
        }

    override suspend fun updateProfile(uid: String, displayName: String?, avatarUrl: String?) {
        updatePersonalInfo(
            uid = uid,
            displayName = displayName,
            avatarUrl = avatarUrl,
            gender = null,
            birthDate = null
        )
    }

    override suspend fun updatePersonalInfo(
        uid: String,
        displayName: String?,
        avatarUrl: String?,
        gender: String?,
        birthDate: String?
    ) {
        check(currentUserUid == uid) { appLocaleManager.getString(R.string.auth_err_not_signed_in) }
        val fields = buildMap<String, Any> {
            displayName?.let { put("display_name", it) }
            avatarUrl?.let { put("avatar_url", it) }
            gender?.let { put("gender", it) }
            birthDate?.let { put("birth_date", it) }
        }
        if (fields.isNotEmpty()) {
            firestore.collection(COLLECTION_USERS).document(uid).update(fields).await()
        }
        if (displayName != null || avatarUrl != null) {
            runCatching {
                val reqBuilder = UserProfileChangeRequest.Builder()
                displayName?.let { reqBuilder.setDisplayName(it) }
                avatarUrl?.takeIf { it.isNotBlank() }?.let { reqBuilder.setPhotoUri(it.toUri()) }
                auth.currentUser?.updateProfile(reqBuilder.build())?.await()
            }
            // Đồng bộ tên / ảnh đại diện sang hồ sơ Nghệ sĩ (`artists`) & Nhà phát hành (`publishers`)
            runCatching {
                val now = com.google.firebase.Timestamp.now()
                val ownedByUid = firestore.collection("artists")
                    .whereEqualTo("owner_uid", uid)
                    .get()
                    .await()
                    .documents
                val userSnap = firestore.collection(COLLECTION_USERS).document(uid).get().await()
                val managedIds = (userSnap.get("managed_artist_ids") as? List<*>)
                    ?.mapNotNull { (it as? String)?.trim()?.takeIf(String::isNotEmpty) }
                    ?.distinct()
                    .orEmpty()
                val existingOwnedIds = ownedByUid.map { it.id }.toSet()
                val extraArtistDocs = managedIds
                    .filter { it !in existingOwnedIds }
                    .chunked(10)
                    .flatMap { chunk ->
                        firestore.collection("artists")
                            .whereIn(com.google.firebase.firestore.FieldPath.documentId(), chunk)
                            .get()
                            .await()
                            .documents
                    }
                val ownedArtists = (ownedByUid + extraArtistDocs).distinctBy { it.id }
                if (ownedArtists.isNotEmpty()) {
                    val artistUpdates = buildMap<String, Any> {
                        displayName?.let {
                            put("name", it)
                            put("name_lowercase", it.trim().lowercase())
                        }
                        avatarUrl?.let { put("avatar_url", it) }
                        put("updated_at", now)
                    }
                    val ownedArtistIds = ownedArtists.map { it.id }
                    firestore.runBatch { batch ->
                        ownedArtists.forEach { artDoc ->
                            batch.update(artDoc.reference, artistUpdates)
                        }
                    }.await()
                    if (displayName != null) {
                        ownedArtistIds.chunked(10).forEach { idChunk ->
                            val songDocs = firestore.collection("songs")
                                .whereIn("artist_id", idChunk)
                                .get()
                                .await()
                                .documents
                            val albumDocs = firestore.collection("albums")
                                .whereIn("artist_id", idChunk)
                                .get()
                                .await()
                                .documents
                            (songDocs + albumDocs).chunked(400).forEach { batchDocs ->
                                firestore.runBatch { batch ->
                                    batchDocs.forEach { doc ->
                                        batch.update(doc.reference, mapOf("artist_name" to displayName, "updated_at" to now))
                                    }
                                }.await()
                            }
                        }
                    }
                }
                val ownedPublishersBySnake = firestore.collection("publishers")
                    .whereEqualTo("representative_uid", uid)
                    .get()
                    .await()
                    .documents
                val ownedPublishersByLegacy = runCatching {
                    firestore.collection("publishers")
                        .whereEqualTo("representativeUid", uid)
                        .get()
                        .await()
                        .documents
                }.getOrDefault(emptyList())
                val ownedPublishers = (ownedPublishersBySnake + ownedPublishersByLegacy)
                    .distinctBy { it.id }
                if (ownedPublishers.isNotEmpty()) {
                    val primaryPub = ntu.ntth.grandsoniq.core.model.resolvePrimaryPublisher(
                        ownedPublishers.mapNotNull { it.toPublisherSafe() },
                        displayName ?: userSnap.getString("display_name").orEmpty()
                    )
                    val targetPubDocs = if (ownedPublishers.size == 1 || primaryPub == null) {
                        ownedPublishers
                    } else {
                        ownedPublishers.filter { it.id == primaryPub.id }.ifEmpty { listOf(ownedPublishers.first()) }
                    }
                    val pubUpdates = buildMap<String, Any> {
                        displayName?.let { put("name", it) }
                        avatarUrl?.let { put("logo_url", it) }
                    }
                    if (pubUpdates.isNotEmpty()) {
                        firestore.runBatch { batch ->
                            targetPubDocs.forEach { pubDoc ->
                                batch.update(pubDoc.reference, pubUpdates)
                            }
                        }.await()
                    }
                    val pubArtistUpdates = buildMap<String, Any> {
                        displayName?.let {
                            put("name", it)
                            put("name_lowercase", it.trim().lowercase())
                        }
                        avatarUrl?.let { put("avatar_url", it) }
                        put("updated_at", now)
                    }
                    targetPubDocs.map { it.id }.chunked(10).forEach { pubChunk ->
                        val pubArtistDocs = runCatching {
                            firestore.collection("artists")
                                .whereIn("publisher_id", pubChunk)
                                .get()
                                .await()
                                .documents
                        }.getOrDefault(emptyList())
                        if (pubArtistDocs.isNotEmpty()) {
                            firestore.runBatch { batch ->
                                pubArtistDocs.forEach { artDoc ->
                                    batch.update(artDoc.reference, pubArtistUpdates)
                                }
                            }.await()
                        }
                    }
                }
            }
        }
    }

    override fun hasPasswordProvider(): Boolean =
        auth.currentUser?.providerData?.any {
            it.providerId == com.google.firebase.auth.EmailAuthProvider.PROVIDER_ID
        } == true

    override suspend fun changePassword(currentPassword: String, newPassword: String): Result<Unit> =
        withContext(Dispatchers.IO) {
            runCatching {
                val user = auth.currentUser
                    ?: throw IllegalStateException(appLocaleManager.getString(R.string.auth_err_not_signed_in))
                val email = user.email?.takeIf { it.isNotBlank() }
                    ?: throw IllegalStateException(appLocaleManager.getString(R.string.auth_err_not_signed_in))
                val credential = com.google.firebase.auth.EmailAuthProvider.getCredential(email, currentPassword)
                user.reauthenticate(credential).await()
                user.updatePassword(newPassword).await()
                Unit
            }.recoverCatching { throw mapAuthException(it) }
        }

    override fun signOut() {
        val currentUid = auth.currentUser?.uid.orEmpty()
        if (currentUid.isNotBlank()) {
            fcmTokenManager.queueTokenRemovalOnSignOut(currentUid)
        }
        auth.signOut()
        runCatching {
            if (ensureFacebookSdkInitialized() || FacebookSdk.isInitialized()) {
                LoginManager.getInstance().logOut()
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun ensureFacebookSdkInitialized(): Boolean {
        if (FacebookSdk.isInitialized()) return true
        val appId = runCatching { appContext.getString(R.string.facebook_app_id).trim() }.getOrDefault("")
        val clientToken = runCatching { appContext.getString(R.string.facebook_client_token).trim() }.getOrDefault("")
        if (
            appId.isBlank() ||
            appId == PLACEHOLDER_APP_ID ||
            clientToken.isBlank() ||
            clientToken == PLACEHOLDER_CLIENT_TOKEN
        ) {
            return false
        }
        return runCatching {
            FacebookSdk.setApplicationId(appId)
            FacebookSdk.setClientToken(clientToken)
            FacebookSdk.sdkInitialize(appContext)
            true
        }.getOrDefault(false)
    }

    private fun isBrokenOrExpiredFacebookAvatarUrl(url: String): Boolean {
        val clean = url.trim()
        if (clean.isBlank()) return true
        if (clean.contains("graph.facebook.com", ignoreCase = true) &&
            !clean.contains("access_token=", ignoreCase = true)
        ) {
            return true
        }
        if (clean.contains("fbsbx.com", ignoreCase = true) ||
            clean.contains("fbcdn.net", ignoreCase = true)
        ) {
            val extEpoch = Regex("[?&]ext=(\\d+)").find(clean)?.groupValues?.getOrNull(1)?.toLongOrNull()
            if (extEpoch != null && extEpoch <= System.currentTimeMillis() / 1000L + 60L) {
                return true
            }
        }
        return false
    }

    private fun choosePreferredAvatar(primary: String, fallback: String): String {
        val cleanPrimary = primary.trim()
        val cleanFallback = fallback.trim()
        val primaryIsReal = cleanPrimary.isNotBlank() &&
            !ntu.ntth.grandsoniq.core.model.isPlaceholderAvatarUrl(cleanPrimary) &&
            !isBrokenOrExpiredFacebookAvatarUrl(cleanPrimary)
        val fallbackIsReal = cleanFallback.isNotBlank() &&
            !ntu.ntth.grandsoniq.core.model.isPlaceholderAvatarUrl(cleanFallback) &&
            !isBrokenOrExpiredFacebookAvatarUrl(cleanFallback)
        return when {
            primaryIsReal -> cleanPrimary
            fallbackIsReal -> cleanFallback
            cleanPrimary.isNotBlank() && !isBrokenOrExpiredFacebookAvatarUrl(cleanPrimary) -> cleanPrimary
            cleanFallback.isNotBlank() && !isBrokenOrExpiredFacebookAvatarUrl(cleanFallback) -> cleanFallback
            cleanPrimary.isNotBlank() -> cleanPrimary
            else -> cleanFallback
        }
    }

    private fun needsFacebookAvatarRepair(firebaseUser: FirebaseUser, avatarUrl: String): Boolean {
        val isFacebookUser = firebaseUser.providerData.any {
            it.providerId == FacebookAuthProvider.PROVIDER_ID
        }
        if (!isFacebookUser) return false
        return isBrokenOrExpiredFacebookAvatarUrl(avatarUrl) ||
            avatarUrl.contains("graph.facebook.com", ignoreCase = true)
    }

    private suspend fun repairFacebookAvatarIfPossible(firebaseUser: FirebaseUser): String? {
        ensureFacebookSdkInitialized()
        val token = runCatching { AccessToken.getCurrentAccessToken() }.getOrNull()
            ?.takeIf { !it.isExpired }
            ?.token
            ?: return null
        val profile = fetchFacebookProfile(token)
        val avatar = profile.avatarUrl.ifBlank {
            val fbId = profile.fbUserId.ifBlank {
                firebaseUser.providerData
                    .firstOrNull { it.providerId == FacebookAuthProvider.PROVIDER_ID }
                    ?.uid
                    .orEmpty()
            }
            val encodedToken = URLEncoder.encode(token, "UTF-8")
            if (fbId.isNotBlank()) {
                "https://graph.facebook.com/$fbId/picture?width=400&height=400&access_token=$encodedToken"
            } else {
                "https://graph.facebook.com/me/picture?width=400&height=400&access_token=$encodedToken"
            }
        }
        if (avatar.isBlank()) return null

        runCatching {
            val updates = UserProfileChangeRequest.Builder()
                .setPhotoUri(avatar.toUri())
                .build()
            firebaseUser.updateProfile(updates).await()
        }
        runCatching {
            firestore.collection(COLLECTION_USERS)
                .document(firebaseUser.uid)
                .update("avatar_url", avatar)
                .await()
        }
        return avatar
    }

    private fun fetchFacebookProfile(accessTokenString: String): FacebookProfileInfo {
        ensureFacebookSdkInitialized()
        val sdkToken = runCatching { AccessToken.getCurrentAccessToken() }.getOrNull()
            ?.takeIf { it.token == accessTokenString }

        var sdkInfo: FacebookProfileInfo? = null
        if (sdkToken != null) {
            sdkInfo = runCatching {
                val request = GraphRequest.newMeRequest(sdkToken) { _, _ -> }.apply {
                    parameters = Bundle().apply {
                        putString("fields", "id,name,email,picture.width(400).height(400)")
                    }
                }
                val response = request.executeAndWait()
                if (response.error != null) {
                    Log.w(TAG, "Facebook GraphRequest error: ${response.error?.errorMessage}")
                }
                parseGraphProfileJson(response.jsonObject, accessTokenString)
            }.getOrNull()
            if (sdkInfo != null &&
                sdkInfo.avatarUrl.isNotBlank() &&
                !sdkInfo.avatarUrl.contains("graph.facebook.com", ignoreCase = true)
            ) {
                return sdkInfo
            }
        }

        val httpsInfo = fetchFacebookProfileOverHttps(accessTokenString)
        return FacebookProfileInfo(
            fbUserId = httpsInfo.fbUserId.ifBlank { sdkInfo?.fbUserId.orEmpty() },
            name = httpsInfo.name.ifBlank { sdkInfo?.name.orEmpty() },
            email = httpsInfo.email.ifBlank { sdkInfo?.email.orEmpty() },
            avatarUrl = choosePreferredAvatar(httpsInfo.avatarUrl, sdkInfo?.avatarUrl.orEmpty())
        )
    }

    private fun fetchFacebookProfileOverHttps(accessTokenString: String): FacebookProfileInfo {
        val encodedToken = URLEncoder.encode(accessTokenString, "UTF-8")
        val meInfo = runCatching {
            val endpoint =
                "https://graph.facebook.com/me?fields=id,name,email,picture.width(400).height(400)&access_token=$encodedToken"
            val conn = (URL(endpoint).openConnection() as HttpURLConnection).apply {
                connectTimeout = 5_000
                readTimeout = 5_000
                requestMethod = "GET"
            }
            try {
                if (conn.responseCode in 200..299) {
                    val body = conn.inputStream.bufferedReader().use { it.readText() }
                    parseGraphProfileJson(JSONObject(body), accessTokenString)
                } else {
                    Log.w(TAG, "Graph HTTPS status=${conn.responseCode}")
                    FacebookProfileInfo()
                }
            } finally {
                conn.disconnect()
            }
        }.onFailure { err ->
            Log.w(TAG, "Graph HTTPS failed: ${err.localizedMessage}")
        }.getOrDefault(FacebookProfileInfo())

        if (meInfo.avatarUrl.isNotBlank() &&
            !meInfo.avatarUrl.contains("graph.facebook.com", ignoreCase = true)
        ) {
            return meInfo
        }

        val directPictureCdn = fetchFacebookPictureCdnOverHttps(encodedToken)
        return if (directPictureCdn.isNotBlank()) {
            meInfo.copy(avatarUrl = directPictureCdn)
        } else {
            meInfo
        }
    }

    private fun fetchFacebookPictureCdnOverHttps(encodedToken: String): String {
        return runCatching {
            val endpoint =
                "https://graph.facebook.com/me/picture?width=400&height=400&redirect=false&access_token=$encodedToken"
            val conn = (URL(endpoint).openConnection() as HttpURLConnection).apply {
                connectTimeout = 5_000
                readTimeout = 5_000
                requestMethod = "GET"
            }
            try {
                if (conn.responseCode in 200..299) {
                    val body = conn.inputStream.bufferedReader().use { it.readText() }
                    JSONObject(body).optJSONObject("data")
                        ?.optString("url")
                        ?.takeIf { it.isNotBlank() && !it.equals("null", ignoreCase = true) }
                        .orEmpty()
                } else {
                    Log.w(TAG, "Graph me/picture HTTPS status=${conn.responseCode}")
                    ""
                }
            } finally {
                conn.disconnect()
            }
        }.onFailure { err ->
            Log.w(TAG, "Graph me/picture HTTPS failed: ${err.localizedMessage}")
        }.getOrDefault("")
    }

    private fun parseGraphProfileJson(
        json: JSONObject?,
        accessTokenString: String
    ): FacebookProfileInfo {
        json ?: return FacebookProfileInfo()
        val fbId = json.optString("id").takeIf { !it.equals("null", ignoreCase = true) }.orEmpty()
        val name = json.optString("name").takeIf { !it.equals("null", ignoreCase = true) }.orEmpty()
        val email = json.optString("email").takeIf { !it.equals("null", ignoreCase = true) }.orEmpty()
        val cdnAvatar = json.optJSONObject("picture")
            ?.optJSONObject("data")
            ?.optString("url")
            ?.takeIf { it.isNotBlank() && !it.equals("null", ignoreCase = true) }
            .orEmpty()
        val resolvedAvatar = cdnAvatar.ifBlank {
            if (fbId.isNotBlank()) {
                val encodedToken = URLEncoder.encode(accessTokenString, "UTF-8")
                "https://graph.facebook.com/$fbId/picture?width=400&height=400&access_token=$encodedToken"
            } else {
                ""
            }
        }
        return FacebookProfileInfo(
            fbUserId = fbId,
            name = name,
            email = email,
            avatarUrl = resolvedAvatar
        )
    }

    private fun extractAdditionalFacebookProfile(profile: Map<String, Any>?): FacebookProfileInfo {
        profile ?: return FacebookProfileInfo()
        val fbId = (profile["id"] as? String).orEmpty()
        val name = (profile["name"] as? String).orEmpty()
        val email = (profile["email"] as? String).orEmpty()
        val avatarUrl = when (val pic = profile["picture"]) {
            is String -> pic
            is Map<*, *> -> {
                val data = pic["data"] as? Map<*, *>
                (data?.get("url") as? String) ?: (pic["url"] as? String).orEmpty()
            }

            else -> ""
        }.trim()
        return FacebookProfileInfo(
            fbUserId = fbId,
            name = name,
            email = email,
            avatarUrl = avatarUrl
        )
    }

    private suspend fun syncUserDocument(
        firebaseUser: FirebaseUser,
        explicitDisplayName: String = "",
        explicitEmail: String = "",
        explicitAvatarUrl: String = "",
        fallbackName: String = appLocaleManager.getString(R.string.auth_default_user_name)
    ): User {
        val userRef = firestore.collection(COLLECTION_USERS).document(firebaseUser.uid)
        val existingSnap = withTimeoutOrNull(6_000L) {
            runCatching { userRef.get().await() }.getOrNull()
        }
        val existingUser = existingSnap?.toUserSafe()

        val resolvedName = existingUser?.displayName.orEmpty().ifBlank {
            explicitDisplayName.ifBlank {
                firebaseUser.displayName.orEmpty().ifBlank {
                    firebaseUser.email.orEmpty().substringBefore("@").ifBlank { fallbackName }
                }
            }
        }
        val resolvedEmail = firebaseUser.email.orEmpty().ifBlank {
            explicitEmail.ifBlank { existingUser?.email.orEmpty() }
        }
        val resolvedAvatar = choosePreferredAvatar(
            primary = existingUser?.avatarUrl.orEmpty(),
            fallback = choosePreferredAvatar(explicitAvatarUrl, firebaseUser.photoUrl?.toString().orEmpty())
        )

        if (existingUser?.accountStatus in setOf("locked", "suspended")) {
            return existingUser!!.copy(
                uid = firebaseUser.uid,
                displayName = resolvedName,
                email = resolvedEmail,
                avatarUrl = resolvedAvatar
            )
        }

        val profileFields = mapOf(
            "display_name" to resolvedName,
            "email" to resolvedEmail,
            "avatar_url" to resolvedAvatar.takeIf { it.isNotBlank() }
        )
        try {
            withTimeoutOrNull(6_000L) {
                firestore.runTransaction { transaction ->
                    val current = transaction.get(userRef)
                    if (!current.exists()) {
                        transaction.set(userRef, profileFields + mapOf(
                            "uid" to firebaseUser.uid,
                            "email_verified" to false,
                            "email_verified_at" to null,
                            "gender" to "unspecified",
                            "birth_date" to null,
                            "onboarding_status" to "pending",
                            "listening_tier" to "free",
                            "premium_activated_at" to null,
                            "premium_until" to null,
                            "account_status" to "active",
                            "lock_reason" to null,
                            "locked_at" to null,
                            "created_at" to FieldValue.serverTimestamp()
                        ))
                    } else if (current.toUserSafe()?.accountStatus !in setOf("locked", "suspended")) {
                        transaction.update(userRef, profileFields)
                    }
                    Unit
                }.await()
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            Log.w(TAG, "Không đồng bộ được hồ sơ tài khoản", error)
        }

        return existingUser?.copy(
            uid = firebaseUser.uid,
            displayName = resolvedName,
            email = resolvedEmail,
            avatarUrl = resolvedAvatar
        ) ?: User(
            uid = firebaseUser.uid,
            displayName = resolvedName,
            email = resolvedEmail,
            avatarUrl = resolvedAvatar
        )
    }

    private fun FirebaseUser.toFallbackUser(): User {
        ensureFacebookSdkInitialized()
        val firebasePhoto = photoUrl?.toString().orEmpty()
        val currentToken = runCatching { AccessToken.getCurrentAccessToken() }.getOrNull()
            ?.takeIf { !it.isExpired }
        val fbId = providerData
            .firstOrNull { it.providerId == FacebookAuthProvider.PROVIDER_ID }
            ?.uid
            .orEmpty()
        val tokenUrl = if (currentToken != null && fbId.isNotBlank()) {
            val encoded = URLEncoder.encode(currentToken.token, "UTF-8")
            "https://graph.facebook.com/$fbId/picture?width=400&height=400&access_token=$encoded"
        } else {
            ""
        }
        val sdkPic = runCatching {
            Profile.getCurrentProfile()?.getProfilePictureUri(400, 400)?.toString()
        }.getOrNull().orEmpty()
        return User(
            uid = uid,
            displayName = displayName.orEmpty().ifBlank {
                email.orEmpty().substringBefore("@").ifBlank { appLocaleManager.getString(R.string.auth_default_user_name) }
            },
            email = email.orEmpty(),
            avatarUrl = choosePreferredAvatar(
                primary = firebasePhoto,
                fallback = tokenUrl.ifBlank { sdkPic }
            )
        )
    }

    private fun mapAuthException(error: Throwable): IllegalStateException {
        if (error.isEmailProviderConflict()) {
            return IllegalStateException(appLocaleManager.getString(R.string.auth_err_different_credential), error)
        }
        val message = when (error) {
            is FirebaseAuthUserCollisionException ->
                appLocaleManager.getString(R.string.auth_err_user_collision)

            is FirebaseAuthWeakPasswordException ->
                appLocaleManager.getString(R.string.auth_err_weak_password)

            is FirebaseAuthInvalidCredentialsException ->
                appLocaleManager.getString(R.string.auth_err_invalid_credentials)

            is FirebaseAuthInvalidUserException ->
                appLocaleManager.getString(R.string.auth_err_invalid_user)

            is FirebaseNetworkException ->
                appLocaleManager.getString(R.string.auth_err_network)

            is FirebaseAuthException -> when (error.errorCode) {
                "ERROR_OPERATION_NOT_ALLOWED" ->
                    appLocaleManager.getString(R.string.auth_err_operation_not_allowed)

                else -> error.localizedMessage ?: appLocaleManager.getString(R.string.auth_err_code, error.errorCode)
            }

            else -> error.localizedMessage ?: appLocaleManager.getString(R.string.auth_err_generic)
        }
        return IllegalStateException(message, error)
    }

    companion object {
        private const val TAG = "AuthRepository"
        private const val COLLECTION_USERS = "users"
        private const val COLLECTION_USER_ROLES = "user_roles"
        private const val COLLECTION_PUBLISHERS = "publishers"
        private const val PLACEHOLDER_APP_ID = "YOUR_FACEBOOK_APP_ID"
        private const val PLACEHOLDER_CLIENT_TOKEN = "YOUR_FACEBOOK_CLIENT_TOKEN"
    }
}
