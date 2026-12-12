package ntu.ntth.grandsoniq.feature.auth.viewmodel

import android.content.Context
import com.google.firebase.FirebaseNetworkException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import ntu.ntth.grandsoniq.R
import ntu.ntth.grandsoniq.core.auth.AccessControlManager
import ntu.ntth.grandsoniq.core.auth.DailyQuotaUsage
import ntu.ntth.grandsoniq.core.auth.TierQuotaConfig
import ntu.ntth.grandsoniq.core.locale.AppLanguage
import ntu.ntth.grandsoniq.core.locale.AppLocaleManager
import ntu.ntth.grandsoniq.core.model.User
import ntu.ntth.grandsoniq.core.network.NetworkMonitor
import ntu.ntth.grandsoniq.core.network.NetworkStatus
import ntu.ntth.grandsoniq.feature.auth.data.AuthRepository
import ntu.ntth.grandsoniq.feature.governance.data.AdminGovernanceService
import ntu.ntth.grandsoniq.feature.settings.data.SettingsRepository
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`

@OptIn(ExperimentalCoroutinesApi::class)
class AuthViewModelGoogleTest {
    @Before
    fun setUp() {
        Dispatchers.setMain(StandardTestDispatcher())
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun offlineBlocksGoogleAndNetworkRecoveryAllowsRetry() = runTest {
        val fixture = Fixture(isOnline = false)
        val event = backgroundScope.async(UnconfinedTestDispatcher(testScheduler)) {
            fixture.viewModel.events.first()
        }

        assertFalse(fixture.viewModel.onGoogleLoginStarted())
        assertFalse(fixture.viewModel.uiState.value.isLoading)
        advanceUntilIdle()
        assertEquals(AuthUiEvent.ShowMessage(OFFLINE_MESSAGE), event.await())
        assertEquals(0, fixture.googleCalls)

        fixture.isOnline = true
        assertTrue(fixture.viewModel.onGoogleLoginStarted())
    }

    @Test
    fun firebaseNetworkErrorEmitsMessageAndClearsLoading() = runTest {
        val fixture = Fixture(error = mock(FirebaseNetworkException::class.java))
        val event = backgroundScope.async(UnconfinedTestDispatcher(testScheduler)) {
            fixture.viewModel.events.first()
        }

        assertTrue(fixture.viewModel.onGoogleLoginStarted())
        assertTrue(fixture.viewModel.uiState.value.isLoading)
        fixture.viewModel.onGoogleTokenReceived("token")

        advanceUntilIdle()
        assertEquals(AuthUiEvent.ShowMessage(NETWORK_ERROR), event.await())
        assertFalse(fixture.viewModel.uiState.value.isLoading)
        assertNull(fixture.viewModel.uiState.value.errorMessage)
        assertEquals(1, fixture.googleCalls)
        assertTrue(fixture.viewModel.onGoogleLoginStarted())
    }

    @Test
    fun otherFirebaseErrorKeepsExistingGoogleMessage() = runTest {
        val fixture = Fixture(error = IllegalStateException("Unexpected error"))
        val event = backgroundScope.async(UnconfinedTestDispatcher(testScheduler)) {
            fixture.viewModel.events.first()
        }

        assertTrue(fixture.viewModel.onGoogleLoginStarted())
        fixture.viewModel.onGoogleTokenReceived("token")
        advanceUntilIdle()

        assertFalse(fixture.viewModel.uiState.value.isLoading)
        assertEquals(
            "Không đăng nhập được bằng Google. Hãy thử lại.",
            fixture.viewModel.uiState.value.errorMessage
        )
        assertFalse(event.isCompleted)
        assertEquals(1, fixture.googleCalls)
    }

    private class Fixture(
        var isOnline: Boolean = true,
        error: Throwable = IllegalStateException("Unexpected sign in")
    ) {
        var googleCalls = 0
            private set

        private val repository = object : AuthRepository by mock(AuthRepository::class.java) {
            override fun observeCurrentUser() = flowOf<User?>(null)

            override suspend fun signInWithGoogle(idToken: String): Result<User> {
                googleCalls++
                return Result.failure(error)
            }
        }

        private val access = mock(AccessControlManager::class.java).apply {
            `when`(tierConfig).thenReturn(MutableStateFlow(mock(TierQuotaConfig::class.java)))
            `when`(dailyUsage).thenReturn(MutableStateFlow(mock(DailyQuotaUsage::class.java)))
            `when`(denialEvents).thenReturn(MutableSharedFlow())
        }
        private val network = mock(NetworkMonitor::class.java).apply {
            `when`(currentStatus()).thenAnswer { NetworkStatus(isOnline = isOnline) }
        }
        private val context = mock(Context::class.java).apply {
            `when`(getString(R.string.auth_login_network_required)).thenReturn(OFFLINE_MESSAGE)
            `when`(getString(R.string.auth_google_network_error)).thenReturn(NETWORK_ERROR)
        }
        private val settingsRepository = mock(SettingsRepository::class.java).apply {
            `when`(language).thenReturn(MutableStateFlow(AppLanguage.VI))
        }
        private val appLocaleManager = mock(AppLocaleManager::class.java).apply {
            `when`(getString(R.string.auth_login_network_required)).thenReturn(OFFLINE_MESSAGE)
            `when`(getString(R.string.auth_google_network_error)).thenReturn(NETWORK_ERROR)
            `when`(getString(R.string.auth_google_sign_in_failed))
                .thenReturn("Không đăng nhập được bằng Google. Hãy thử lại.")
        }
        val viewModel = AuthViewModel(
            repository,
            access,
            mock(AdminGovernanceService::class.java),
            network,
            settingsRepository,
            appLocaleManager,
            context
        )
    }

    private companion object {
        const val OFFLINE_MESSAGE = "Cần kết nối mạng để đăng nhập."
        const val NETWORK_ERROR = "Không thể kết nối. Hãy kiểm tra mạng và thử lại."
    }
}
