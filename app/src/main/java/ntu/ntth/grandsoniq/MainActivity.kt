package ntu.ntth.grandsoniq

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.SystemClock
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import android.app.SearchManager
import android.provider.MediaStore
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.launch
import ntu.ntth.grandsoniq.core.common.GrandSoniqShareLinks
import ntu.ntth.grandsoniq.core.common.ParsedShareLink
import ntu.ntth.grandsoniq.core.locale.AppLocaleManager
import ntu.ntth.grandsoniq.feature.auth.data.BillingRepository
import ntu.ntth.grandsoniq.core.notifications.FcmTokenManager
import ntu.ntth.grandsoniq.core.notifications.GrandSoniqNotificationManager
import ntu.ntth.grandsoniq.core.notifications.PushNavigationRequest
import ntu.ntth.grandsoniq.core.notifications.PushNotificationParser
import ntu.ntth.grandsoniq.core.ui.GrandSoniqSplashOverlay
import ntu.ntth.grandsoniq.feature.auth.data.PaymentRepository
import ntu.ntth.grandsoniq.feature.auth.data.isVnPayAppReturn
import ntu.ntth.grandsoniq.feature.auth.ui.AccountGate
import ntu.ntth.grandsoniq.feature.discover.viewmodel.DiscoverViewModel
import ntu.ntth.grandsoniq.feature.discover.viewmodel.HomeViewModel
import ntu.ntth.grandsoniq.feature.player.service.PlaybackController
import ntu.ntth.grandsoniq.feature.player.service.PlaybackService
import ntu.ntth.grandsoniq.integration.auto.AutoMediaLibraryManager
import ntu.ntth.grandsoniq.integration.widget.WidgetDeepLinks
import ntu.ntth.grandsoniq.navigation.GrandSoniqNavHost
import ntu.ntth.grandsoniq.ui.theme.GrandSoniqTheme
import javax.inject.Inject

internal data class WidgetNavigationRequest(
    val seq: Long,
    val destination: String,
    val noticeMessage: String? = null
)

internal data class ShareDeepLinkRequest(
    val seq: Long,
    val target: ParsedShareLink
)

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    @Inject
    lateinit var playbackController: PlaybackController

    @Inject
    lateinit var autoMediaLibraryManager: AutoMediaLibraryManager

    @Inject
    lateinit var payments: PaymentRepository

    @Inject
    lateinit var billingRepository: BillingRepository

    @Inject
    lateinit var fcmTokenManager: FcmTokenManager

    @Inject
    lateinit var notificationManager: GrandSoniqNotificationManager

    @Inject
    lateinit var appLocaleManager: AppLocaleManager

    private var paymentReturnRequest by mutableStateOf<Long?>(null)
    private var openPlayerTrigger by mutableIntStateOf(0)
    private var widgetNavigationRequest by mutableStateOf<WidgetNavigationRequest?>(null)
    private var widgetRequestSeq = 0L
    private var shareDeepLinkRequest by mutableStateOf<ShareDeepLinkRequest?>(null)
    private var shareDeepLinkSeq = 0L
    private var pushNavigationRequest by mutableStateOf<PushNavigationRequest?>(null)
    private var pushRequestSeq = 0L

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(AppLocaleManager.wrapBaseContext(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        paymentReturnRequest = savedInstanceState?.getLong("paymentReturnRequest")?.takeIf { it != 0L }
        handleIntent(intent)
        val restorePendingPayment = savedInstanceState != null && lastNonConfigurationInstance == null &&
            paymentReturnRequest == null && widgetNavigationRequest == null &&
            shareDeepLinkRequest == null && pushNavigationRequest == null && openPlayerTrigger == 0
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        )
        val home by lazy { ViewModelProvider(this)[HomeViewModel::class.java] }
        val discover by lazy { ViewModelProvider(this)[DiscoverViewModel::class.java] }
        setContent {
            val currentLanguage by appLocaleManager.currentLanguage.collectAsStateWithLifecycle()
            val localizedContext = remember(currentLanguage, this@MainActivity) {
                appLocaleManager.localizedContext(this@MainActivity)
            }
            var showSplash by rememberSaveable {
                mutableStateOf(
                    savedInstanceState == null &&
                        openPlayerTrigger == 0 &&
                        widgetNavigationRequest == null &&
                        shareDeepLinkRequest == null &&
                        pushNavigationRequest == null
                )
            }
            CompositionLocalProvider(
                LocalContext provides localizedContext,
                LocalConfiguration provides localizedContext.resources.configuration,
                LocalResources provides localizedContext.resources
            ) {
                GrandSoniqTheme(darkTheme = true, dynamicColor = false) {
                    Box(modifier = Modifier.fillMaxSize()) {
                        AccountGate { uid ->
                            key(uid) {
                                GrandSoniqNavHost(
                                    home = home,
                                    discover = { discover },
                                    playbackController = playbackController,
                                    accountUid = uid,
                                    openPlayerTrigger = openPlayerTrigger,
                                    widgetNavigationRequest = widgetNavigationRequest,
                                    shareDeepLinkRequest = shareDeepLinkRequest,
                                    pushNavigationRequest = pushNavigationRequest,
                                    fcmTokenManager = fcmTokenManager,
                                    notificationManager = notificationManager,
                                    paymentReturnRequest = paymentReturnRequest,
                                    restorePendingPayment = restorePendingPayment,
                                    onPaymentReturnHandled = { request ->
                                        if (paymentReturnRequest == request) paymentReturnRequest = null
                                    },
                                    pendingPaymentOrigin = { payments.pendingOrder(it)?.origin }
                                )
                            }
                        }
                        GrandSoniqSplashOverlay(
                            visible = showSplash,
                            onFinished = { showSplash = false }
                        )
                    }
                }
            }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        paymentReturnRequest?.let { outState.putLong("paymentReturnRequest", it) }
        super.onSaveInstanceState(outState)
    }

    override fun onStart() {
        super.onStart()
        billingRepository.onAppForegrounded()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(intent: Intent?) {
        if (intent?.action == MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH) {
            val query = intent.getStringExtra(SearchManager.QUERY).orEmpty()
            val artist = intent.getStringExtra(MediaStore.EXTRA_MEDIA_ARTIST).orEmpty()
            val album = intent.getStringExtra(MediaStore.EXTRA_MEDIA_ALBUM).orEmpty()
            intent.action = null
            lifecycleScope.launch {
                val res = autoMediaLibraryManager.playFromVoiceSearch(
                    query = query,
                    artistQuery = artist,
                    albumQuery = album
                )
                if (res.isSuccess) {
                    openPlayerTrigger += 1
                }
            }
         }
        val data = intent?.data
        if (intent?.action == Intent.ACTION_VIEW && data?.toString()?.let(::isVnPayAppReturn) == true) {
            intent.data = null
            paymentReturnRequest = SystemClock.elapsedRealtimeNanos()
            return
        }
        val dataString = intent?.dataString
        val parsedLink = GrandSoniqShareLinks.parseDeepLink(dataString)
        if (parsedLink != null) {
            intent?.data = null
            shareDeepLinkSeq += 1L
            shareDeepLinkRequest = ShareDeepLinkRequest(
                seq = shareDeepLinkSeq,
                target = parsedLink
            )
            return
        }
        val parsedPush = PushNotificationParser.fromIntent(intent, seq = pushRequestSeq + 1L)
        if (parsedPush != null) {
            intent?.removeExtra(PushNotificationParser.EXTRA_NOTIF_TYPE)
            intent?.removeExtra(PushNotificationParser.EXTRA_SONG_ID)
            intent?.removeExtra(PushNotificationParser.EXTRA_ALBUM_ID)
            intent?.removeExtra(PushNotificationParser.EXTRA_ARTIST_ID)
            intent?.removeExtra(PushNotificationParser.EXTRA_PLAYLIST_ID)
            intent?.removeExtra(PushNotificationParser.EXTRA_TARGET_ROUTE)
            pushRequestSeq += 1L
            pushNavigationRequest = parsedPush
            return
        }
        val widgetDest = intent?.getStringExtra(PlaybackService.EXTRA_WIDGET_DESTINATION)
        val widgetNotice = intent?.getStringExtra(PlaybackService.EXTRA_WIDGET_NOTICE)
        if (!widgetDest.isNullOrBlank()) {
            intent.removeExtra(PlaybackService.EXTRA_WIDGET_DESTINATION)
            intent.removeExtra(PlaybackService.EXTRA_WIDGET_NOTICE)
            intent.removeExtra(PlaybackService.EXTRA_OPEN_PLAYER)
            widgetRequestSeq += 1L
            widgetNavigationRequest = WidgetNavigationRequest(
                seq = widgetRequestSeq,
                destination = widgetDest,
                noticeMessage = widgetNotice
            )
            return
        }
        if (intent?.getBooleanExtra(PlaybackService.EXTRA_OPEN_PLAYER, false) == true) {
            intent.removeExtra(PlaybackService.EXTRA_OPEN_PLAYER)
            if (widgetNavigationRequest == null) {
                widgetRequestSeq += 1L
                widgetNavigationRequest = WidgetNavigationRequest(
                    seq = widgetRequestSeq,
                    destination = WidgetDeepLinks.DEST_PLAYER
                )
            } else {
                openPlayerTrigger += 1
            }
        }
    }
}
