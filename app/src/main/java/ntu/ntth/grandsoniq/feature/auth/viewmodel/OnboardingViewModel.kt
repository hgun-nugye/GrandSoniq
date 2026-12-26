package ntu.ntth.grandsoniq.feature.auth.viewmodel

import android.content.Context
import android.os.SystemClock
import android.util.Log
import androidx.core.content.edit
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.google.firebase.FirebaseNetworkException
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseAuthInvalidUserException
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import com.google.firebase.firestore.MetadataChanges
import com.google.firebase.firestore.SetOptions
import com.google.firebase.firestore.Source
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeoutOrNull
import ntu.ntth.grandsoniq.R
import ntu.ntth.grandsoniq.core.locale.AppLocaleManager
import ntu.ntth.grandsoniq.core.network.toArtistSafe
import ntu.ntth.grandsoniq.core.network.NetworkMonitor
import ntu.ntth.grandsoniq.feature.auth.data.AuthRepository
import ntu.ntth.grandsoniq.feature.auth.data.EmailVerificationApi
import ntu.ntth.grandsoniq.feature.auth.data.EmailVerificationFailure
import ntu.ntth.grandsoniq.feature.auth.ui.accountStep
import ntu.ntth.grandsoniq.feature.auth.ui.onboardingProvider
import ntu.ntth.grandsoniq.feature.auth.ui.requiresEmailCode
import java.io.IOException
import javax.inject.Inject

@HiltViewModel
internal class OnboardingViewModel @Inject constructor(
    private val auth: FirebaseAuth,
    private val firestore: FirebaseFirestore,
    private val authRepository: AuthRepository,
    private val emailApi: EmailVerificationApi,
    private val networkMonitor: NetworkMonitor,
    private val appLocaleManager: AppLocaleManager,
    @ApplicationContext context: Context
) : ViewModel() {
    private val onboardingProgress = context.getSharedPreferences("onboarding_progress", Context.MODE_PRIVATE)

    private var observedUid: String? = null
    private var observedProvider: String? = null
    private val _access = MutableStateFlow(initialAccountAccess())
    val access = _access.asStateFlow()
    private val _state = MutableStateFlow(OnboardingUiState())
    val state = _state.asStateFlow()

    private var providerCheck: Job? = null
    private var profileEvaluationJob: Job? = null
    private var profileListener: ListenerRegistration? = null
    private var checkTimeout: Job? = null
    private var action: Job? = null
    private var countdown: Job? = null
    private var artistLoad: Job? = null
    private var automaticSendAttempted = false
    private val authListener = FirebaseAuth.IdTokenListener { resolveAccount() }

    private fun initialAccountAccess(): AccountAccess {
        val user = auth.currentUser ?: return AccountAccess.Checking
        if (!onboardingProgress.getBoolean("home_ready_${user.uid}", false)) {
            return AccountAccess.Checking
        }
        val savedProvider = onboardingProgress.getString("home_provider_${user.uid}", null)?.takeIf { it.isNotBlank() }
        val providers = user.providerData.map { it.providerId }.filter { it != "firebase" }.toSet()
        val provider = onboardingProvider(providers, savedProvider) ?: savedProvider ?: return AccountAccess.Checking
        observedUid = user.uid
        observedProvider = provider
        return AccountAccess.SignedIn(
            uid = user.uid,
            email = user.email.orEmpty(),
            displayName = user.displayName.orEmpty(),
            step = AccountStep.Home,
            hasEmailStep = requiresEmailCode(provider)
        )
    }

    init {
        auth.addIdTokenListener(authListener)
        viewModelScope.launch {
            var wasOnline = networkMonitor.currentStatus().isOnline
            networkMonitor.status.map { it.isOnline }.collect { isOnline ->
                val currentUser = auth.currentUser
                val alreadyInHome = currentUser != null &&
                    (_access.value as? AccountAccess.SignedIn)?.let {
                        it.uid == currentUser.uid && it.step == AccountStep.Home
                    } == true
                if (!isOnline && wasOnline && _access.value == AccountAccess.Checking) {
                    currentUser?.let { user ->
                        val provider = observedProvider
                        if (provider != null) startProfileWait(user, provider, OFFLINE_ACCOUNT_WAIT_MILLIS)
                    }
                } else if (shouldRetryAccountAfterNetworkRestore(wasOnline, isOnline) && currentUser != null && !alreadyInHome) {
                    resolveAccount(retry = true)
                }
                wasOnline = isOnline
            }
        }
    }

    fun retryAccess() = resolveAccount(retry = true)

    private fun resolveAccount(retry: Boolean = false) {
        providerCheck?.cancel()
        val user = auth.currentUser
        if (user == null) {
            observeAccount(null, null, retry)
            return
        }

        val alreadyInHomeForSameUser = (_access.value as? AccountAccess.SignedIn)
            ?.let { it.uid == user.uid && it.step == AccountStep.Home } == true
        if (alreadyInHomeForSameUser && !retry) {
            return
        }

        val providers = user.providerData.map { it.providerId }.filter { it != "firebase" }.toSet()
        if (providers.size <= 1) {
            observeAccount(user, onboardingProvider(providers), retry)
            return
        }

        if ((observedUid != user.uid || retry) && !alreadyInHomeForSameUser) {
            _access.value = AccountAccess.Checking
        }
        providerCheck = viewModelScope.launch {
            val provider = try {
                withTimeoutOrNull(10_000) { user.getIdToken(false).await().signInProvider }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                null
            }
            if (auth.currentUser?.uid != user.uid) return@launch
            observeAccount(user, onboardingProvider(providers, provider), retry)
        }
    }

    private fun observeAccount(user: FirebaseUser?, provider: String?, retry: Boolean) {
        val previousUid = observedUid
        val accountChanged = observedUid != user?.uid || observedProvider != provider
        val alreadyInHomeForSameUser = user != null && (_access.value as? AccountAccess.SignedIn)
            ?.let { it.uid == user.uid && it.step == AccountStep.Home } == true
        if (!accountChanged && alreadyInHomeForSameUser) return
        if (!accountChanged && !retry && _access.value != AccountAccess.Checking &&
            _access.value != AccountAccess.Unavailable
        ) return

        profileListener?.remove()
        profileListener = null
        checkTimeout?.cancel()
        profileEvaluationJob?.cancel()

        if (accountChanged) {
            action?.cancel()
            countdown?.cancel()
            artistLoad?.cancel()
            _state.value = OnboardingUiState()
            automaticSendAttempted = false
        }
        observedUid = user?.uid
        observedProvider = provider

        if (user == null) {
            if (!previousUid.isNullOrBlank()) {
                onboardingProgress.edit {
                    remove("home_ready_$previousUid")
                    remove("home_provider_$previousUid")
                }
            }
            _access.value = AccountAccess.SignedOut
            return
        }

        if (provider == null) {
            Log.w("EmailVerification", "step=resolve-provider code=PROVIDER_UNAVAILABLE")
            _access.value = if (!networkMonitor.currentStatus().isOnline) {
                AccountAccess.OfflineLimited(user.uid)
            } else {
                AccountAccess.Unavailable
            }
            return
        }

        val uid = user.uid
        _access.value = AccountAccess.Checking
        startProfileWait(user, provider, if (networkMonitor.currentStatus().isOnline) {
            ONLINE_ACCOUNT_WAIT_MILLIS
        } else {
            OFFLINE_ACCOUNT_WAIT_MILLIS
        })

        profileListener = userDocument(uid).addSnapshotListener(MetadataChanges.INCLUDE) { snapshot, error ->
            if (auth.currentUser?.uid != uid) return@addSnapshotListener
            if (error != null || snapshot == null) {
                val code = error?.code?.name ?: "PROFILE_UNAVAILABLE"
                Log.w("EmailVerification", "step=profile-read code=$code")
                checkTimeout?.cancel()
                if (error != null && isRecoverableProfileReadError(error)) {
                    loadCachedProfile(user, provider)
                } else {
                    _access.value = AccountAccess.Unavailable
                }
            } else if (!snapshot.metadata.isFromCache && !snapshot.metadata.hasPendingWrites()) {
                checkTimeout?.cancel()
                if (isAuthoritativeMissingProfile(snapshot.metadata.isFromCache, snapshot.exists())) {
                    Log.i("EmailVerification", "step=profile-read source=server outcome=missing")
                }
                evaluateProfileSnapshot(user, provider, snapshot)
            }
        }
    }

    private fun startProfileWait(user: FirebaseUser, provider: String, waitMillis: Long) {
        checkTimeout?.cancel()
        checkTimeout = viewModelScope.launch {
            delay(waitMillis)
            if (auth.currentUser?.uid == user.uid && _access.value == AccountAccess.Checking) {
                Log.w("EmailVerification", "step=profile-read code=PROFILE_TIMEOUT")
                loadCachedProfile(user, provider)
            }
        }
    }

    private fun loadCachedProfile(user: FirebaseUser, provider: String) {
        checkTimeout?.cancel()
        profileEvaluationJob?.cancel()
        profileEvaluationJob = viewModelScope.launch {
            if (auth.currentUser?.uid != user.uid) return@launch
            val profile = try {
                userDocument(user.uid).get(Source.CACHE).await()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                null
            }
            if (auth.currentUser?.uid != user.uid) return@launch
            val inlineProvisioned = profile?.hasProvisionedProfileMetadata() == true
            val needsExternalRoleLookup = !inlineProvisioned && (
                profile == null ||
                    cachedAccountDecision(
                        exists = profile.exists(),
                        provider = provider,
                        emailVerified = profile.emailIsVerified(),
                        profileDetailsCompleted = profile.personalDetailsAreComplete(),
                        profileSetupCompleted = profile.onboardingIsComplete(),
                        hasPendingWrites = profile.metadata.hasPendingWrites()
                    ) != CachedAccountDecision.ENTER_APP
                )
            val externalProvisioned = if (needsExternalRoleLookup) {
                hasProvisionedExternalRole(user, Source.CACHE)
            } else {
                false
            }
            if (auth.currentUser?.uid != user.uid) return@launch
            val skipVerification = inlineProvisioned || externalProvisioned
            if (profile == null) {
                if (skipVerification) {
                    _access.value = AccountAccess.SignedIn(
                        uid = user.uid,
                        email = user.email.orEmpty(),
                        displayName = user.displayName.orEmpty(),
                        step = AccountStep.Home,
                        hasEmailStep = requiresEmailCode(provider)
                    )
                } else {
                    _access.value = AccountAccess.OfflineLimited(user.uid)
                }
                return@launch
            }
            when (cachedAccountDecision(
                exists = profile.exists(),
                provider = provider,
                emailVerified = profile.emailIsVerified(),
                profileDetailsCompleted = profile.personalDetailsAreComplete(),
                profileSetupCompleted = profile.onboardingIsComplete(),
                hasPendingWrites = profile.metadata.hasPendingWrites(),
                skipVerification = skipVerification
            )) {
                CachedAccountDecision.IGNORE -> _access.value = AccountAccess.OfflineLimited(user.uid)
                CachedAccountDecision.NEEDS_NETWORK -> _access.value = AccountAccess.NeedsNetworkForSetup(user.uid)
                CachedAccountDecision.ENTER_APP -> applyProfile(
                    user.uid,
                    user.email.orEmpty(),
                    user.displayName.orEmpty(),
                    profile,
                    skipVerification = skipVerification
                )
            }
        }
    }

    private fun evaluateProfileSnapshot(user: FirebaseUser, provider: String, profile: DocumentSnapshot) {
        profileEvaluationJob?.cancel()
        val inlineProvisioned = profile.hasProvisionedProfileMetadata()
        if (readStep(profile, provider, skipVerification = inlineProvisioned) == AccountStep.Home) {
            applyProfile(
                uid = user.uid,
                email = user.email.orEmpty(),
                name = user.displayName.orEmpty(),
                profile = profile,
                skipVerification = inlineProvisioned
            )
            return
        }
        val uid = user.uid
        profileEvaluationJob = viewModelScope.launch {
            val externalProvisioned = hasProvisionedExternalRole(user, Source.DEFAULT)
            if (auth.currentUser?.uid != uid) return@launch
            applyProfile(
                uid = uid,
                email = user.email.orEmpty(),
                name = user.displayName.orEmpty(),
                profile = profile,
                skipVerification = externalProvisioned
            )
        }
    }

    private suspend fun hasProvisionedExternalRole(user: FirebaseUser, source: Source): Boolean {
        val claims = try {
            withTimeoutOrNull(2_000L) { user.getIdToken(false).await().claims }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            null
        }
        if (hasProvisionedRoleData(claims)) return true

        val uid = user.uid
        val timeoutMs = if (source == Source.CACHE) 2_000L else 5_000L
        return try {
            withTimeoutOrNull(timeoutMs) {
                coroutineScope {
                    val userRoleDeferred = async {
                        runCatching {
                            firestore.collection("user_roles")
                                .whereEqualTo("user_id", uid)
                                .get(source)
                                .await()
                                .documents
                                .any { doc -> hasProvisionedUserRoleDoc(doc.id, doc.data) }
                        }.getOrDefault(false)
                    }
                    val publisherDeferred = async {
                        runCatching {
                            val bySnake = firestore.collection("publishers")
                                .whereEqualTo("representative_uid", uid)
                                .limit(1)
                                .get(source)
                                .await()
                            if (!bySnake.isEmpty) return@runCatching true
                            val byCamel = firestore.collection("publishers")
                                .whereEqualTo("representativeUid", uid)
                                .limit(1)
                                .get(source)
                                .await()
                            !byCamel.isEmpty
                        }.getOrDefault(false)
                    }
                    userRoleDeferred.await() || publisherDeferred.await()
                }
            } ?: false
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            false
        }
    }

    private fun isRecoverableProfileReadError(error: Throwable): Boolean {
        var current: Throwable? = error
        repeat(6) {
            when (current) {
                is FirebaseFirestoreException -> if (isNetworkProfileReadCode(current.code.name)) return true
                is FirebaseNetworkException, is IOException -> return true
            }
            current = current?.cause
        }
        return false
    }

    private fun applyProfile(
        uid: String,
        email: String,
        name: String,
        profile: DocumentSnapshot,
        skipVerification: Boolean = profile.hasProvisionedProfileMetadata()
    ) {
        val provider = observedProvider ?: return
        val step = readStep(profile, provider, skipVerification)
        val previous = _access.value as? AccountAccess.SignedIn
        if (previous != null && previous.step != step) {
            _state.update { it.copy(error = null, notice = null) }
        }
        val displayName = profile.getString("display_name") ?: profile.getString("displayName") ?: name
        _access.value = AccountAccess.SignedIn(uid, email, displayName, step, requiresEmailCode(provider))
        if (step == AccountStep.Home) {
            onboardingProgress.edit {
                putBoolean("home_ready_$uid", true)
                putString("home_provider_$uid", provider)
            }
            // Onboarding đã hoàn tất -> gỡ listener thừa vì AuthRepository và BillingRepository đã đồng bộ phiên.
            profileListener?.remove()
            profileListener = null
        } else {
            onboardingProgress.edit {
                remove("home_ready_$uid")
                remove("home_provider_$uid")
            }
        }
    }

    fun sendCode(uid: String, automatic: Boolean = false) {
        if (!isAtStep(uid, AccountStep.EmailCode) || _state.value.resendSeconds > 0 || _state.value.request != null) return
        if (automatic && automaticSendAttempted) return
        if (automatic) automaticSendAttempted = true

        runAction(uid, OnboardingRequest.Sending) {
            val result = emailApi.sendCode(uid)
            startCountdown(uid, result.optInt("resendAfterSeconds", 60).coerceIn(1, 3_600))
            _state.update { it.copy(notice = appLocaleManager.getString(R.string.onboarding_code_sent)) }
        }
    }

    fun verifyCode(uid: String, code: String) {
        if (!isAtStep(uid, AccountStep.EmailCode) || !code.matches(Regex("[0-9]{6}"))) return
        runAction(uid, OnboardingRequest.Verifying) {
            emailApi.verifyCode(uid, code)
            _state.update { it.copy(notice = appLocaleManager.getString(R.string.onboarding_code_verifying_status)) }
            refreshProfile(uid, AccountStep.EmailCode)
        }
    }

    fun savePersonalDetails(uid: String, name: String?, birthDate: String?, gender: String?) {
        if (!isAtStep(uid, AccountStep.PersonalDetails)) return
        val fields = mutableMapOf<String, Any>()
        name?.trim()?.takeIf { it.isNotEmpty() }?.let { fields["display_name"] = it }
        birthDate?.let { fields["birth_date"] = it }
        gender?.let { fields["gender"] = it }
        runAction(uid, OnboardingRequest.Saving) {
            saveProgress(uid, AccountStep.PersonalDetails, fields)
        }
    }

    fun loadArtists(uid: String) {
        if (!isAtStep(uid, AccountStep.FavoriteArtists) || artistLoad?.isActive == true || _state.value.artists.isNotEmpty()) return
        artistLoad = viewModelScope.launch {
            _state.update { it.copy(loadingArtists = true, artistLoadFailed = false) }
            try {
                val artists = firestore.collection("artists").limit(48).get().await()
                    .documents.mapNotNull { it.toArtistSafe() }
                    .filter { it.id.isNotBlank() && it.name.isNotBlank() }
                    .sortedBy { it.name }
                if (auth.currentUser?.uid == uid) {
                    _state.update { it.copy(artists = artists, loadingArtists = false) }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                if (auth.currentUser?.uid == uid) {
                    _state.update { it.copy(loadingArtists = false, artistLoadFailed = true) }
                }
            }
        }
    }

    fun completeSetup(uid: String, artistIds: Set<String>) {
        if (!isAtStep(uid, AccountStep.FavoriteArtists)) return
        val availableIds = _state.value.artists.map { it.id }.toSet()
        val selected = artistIds.intersect(availableIds)
        runAction(uid, OnboardingRequest.Saving) {
            saveProgress(uid, AccountStep.FavoriteArtists, mapOf("onboarding_status" to "completed"), selected)
        }
    }

    fun signOut() {
        val uid = auth.currentUser?.uid
        if (!uid.isNullOrBlank()) {
            onboardingProgress.edit {
                remove("home_ready_$uid")
                remove("home_provider_$uid")
            }
        }
        authRepository.signOut()
    }

    private fun runAction(uid: String, request: OnboardingRequest, operation: suspend () -> Unit) {
        if (_state.value.request != null) return
        _state.update { it.copy(request = request, error = null, notice = null) }
        action = viewModelScope.launch {
            try {
                operation()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                if (auth.currentUser?.uid == uid) {
                    if (error is EmailVerificationFailure) {
                        error.retryAfterSeconds?.let { startCountdown(uid, it.coerceIn(1, 3_600)) }
                        if (error.code == "ALREADY_VERIFIED") {
                            refreshProfile(uid, AccountStep.EmailCode)
                        } else {
                            _state.update { it.copy(error = emailError(error)) }
                        }
                    } else {
                        val message = when (error) {
                            is FirebaseAuthInvalidUserException -> appLocaleManager.getString(R.string.onboarding_err_session_expired)
                            is IOException, is FirebaseNetworkException -> appLocaleManager.getString(R.string.onboarding_err_network)
                            else -> appLocaleManager.getString(R.string.onboarding_err_generic)
                        }
                        _state.update { it.copy(error = message) }
                    }
                }
            } finally {
                if (auth.currentUser?.uid == uid) _state.update { it.copy(request = null) }
            }
        }
    }

    private suspend fun saveProgress(
        uid: String,
        fromStep: AccountStep,
        fields: Map<String, Any>,
        artistIds: Set<String> = emptySet()
    ) {
        val document = userDocument(uid)
        val provider = observedProvider ?: return
        val saved = firestore.runTransaction { transaction ->
            check(auth.currentUser?.uid == uid)
            val profile = transaction.get(document)
            if (!profile.exists() || readStep(profile, provider) != fromStep) return@runTransaction false

            val newFollows = artistIds.map { artistId ->
                val ref = firestore.collection("user_following_artists").document("${uid}__${artistId}")
                artistId to transaction.get(ref)
            }.filterNot { (_, snapshot) -> snapshot.exists() }
            newFollows.forEach { (artistId, snapshot) ->
                transaction.set(snapshot.reference, mapOf(
                    "user_id" to uid,
                    "artist_id" to artistId,
                    "created_at" to FieldValue.serverTimestamp()
                ))
            }
            if (fields.isNotEmpty()) transaction.set(document, fields, SetOptions.merge())
            true
        }.await()
        if (saved && fromStep == AccountStep.PersonalDetails) {
            // The cloud schema only tracks overall onboarding completion.
            onboardingProgress.edit { putBoolean(uid, true) }
        }
        if (saved && fromStep == AccountStep.FavoriteArtists) {
            onboardingProgress.edit { remove(uid) }
        }
        refreshProfile(uid, fromStep)
    }

    private suspend fun refreshProfile(uid: String, expectedProgressFrom: AccountStep) {
        if (!isAtStep(uid, expectedProgressFrom)) return
        if (_access.awaitLeavingStep(uid, expectedProgressFrom, 3_000L)) return

        val profile = try {
            withTimeoutOrNull(5_000L) { userDocument(uid).get(Source.SERVER).await() }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            null
        }

        val user = auth.currentUser?.takeIf { it.uid == uid } ?: return
        val provider = observedProvider ?: return
        if (!isAtStep(uid, expectedProgressFrom)) return
        if (profile != null && !profile.metadata.hasPendingWrites() &&
            readStep(profile, provider, profile.hasProvisionedProfileMetadata()) != expectedProgressFrom
        ) {
            applyProfile(uid, user.email.orEmpty(), user.displayName.orEmpty(), profile)
        } else {
            _state.update { it.copy(error = appLocaleManager.getString(R.string.onboarding_err_sync)) }
        }
    }

    private fun startCountdown(uid: String, seconds: Int) {
        countdown?.cancel()
        val endsAt = SystemClock.elapsedRealtime() + seconds * 1_000L
        countdown = viewModelScope.launch {
            while (auth.currentUser?.uid == uid) {
                val left = ((endsAt - SystemClock.elapsedRealtime() + 999) / 1_000).coerceAtLeast(0).toInt()
                _state.update { it.copy(resendSeconds = left) }
                if (left == 0) break
                delay(250)
            }
        }
    }

    private fun isAtStep(uid: String, step: AccountStep): Boolean {
        val current = _access.value as? AccountAccess.SignedIn
        return auth.currentUser?.uid == uid && current?.uid == uid && current.step == step
    }

    private fun userDocument(uid: String) = firestore.collection("users").document(uid)

    private fun readStep(
        profile: DocumentSnapshot,
        provider: String,
        skipVerification: Boolean = profile.hasProvisionedProfileMetadata()
    ): AccountStep = accountStep(
        provider = provider,
        emailVerified = profile.emailIsVerified(),
        profileDetailsCompleted = profile.personalDetailsAreComplete(),
        profileSetupCompleted = profile.onboardingIsComplete(),
        skipVerification = skipVerification
    )

    private fun DocumentSnapshot.hasProvisionedProfileMetadata(): Boolean =
        hasProvisionedRoleData(data)

    private fun DocumentSnapshot.emailIsVerified(): Boolean =
        (get("email_verified") as? Boolean) ?: (get("emailVerified") == true)

    private fun DocumentSnapshot.onboardingIsComplete(): Boolean =
        getString("onboarding_status") == "completed" ||
            getBoolean("profile_setup_completed") == true ||
            get("profileSetupCompleted") == true

    private fun DocumentSnapshot.personalDetailsAreComplete(): Boolean =
        onboardingIsComplete() ||
            getBoolean("profile_details_completed") == true ||
            get("profileDetailsCompleted") == true ||
            onboardingProgress.getBoolean(id, false)

    private fun emailError(error: EmailVerificationFailure): String = when (error.code) {
        "INVALID_FORMAT" -> appLocaleManager.getString(R.string.onboarding_err_code_format)
        "INVALID_CODE" -> when (val left = error.attemptsLeft) {
            null -> appLocaleManager.getString(R.string.onboarding_err_code_invalid)
            0 -> appLocaleManager.getString(R.string.onboarding_err_code_invalid_exhausted)
            else -> appLocaleManager.getString(R.string.onboarding_err_code_invalid_attempts, left)
        }
        "CODE_NOT_FOUND", "CODE_EXPIRED" -> appLocaleManager.getString(R.string.onboarding_err_code_expired)
        "TOO_MANY_ATTEMPTS" -> appLocaleManager.getString(R.string.onboarding_err_too_many_attempts)
        "RATE_LIMITED" -> appLocaleManager.getString(R.string.onboarding_err_rate_limited)
        "UNAUTHENTICATED" -> appLocaleManager.getString(R.string.onboarding_err_unauthenticated)
        "EMAIL_SEND_FAILED" -> appLocaleManager.getString(R.string.onboarding_err_email_send_failed)
        else -> appLocaleManager.getString(R.string.onboarding_err_server)
    }

    override fun onCleared() {
        profileEvaluationJob?.cancel()
        profileListener?.remove()
        auth.removeIdTokenListener(authListener)
        super.onCleared()
    }
}
