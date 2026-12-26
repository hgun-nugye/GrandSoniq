package ntu.ntth.grandsoniq.feature.governance.ui

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import kotlinx.coroutines.ensureActive
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.google.firebase.firestore.DocumentSnapshot
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import ntu.ntth.grandsoniq.R
import ntu.ntth.grandsoniq.core.auth.AdminRole
import ntu.ntth.grandsoniq.core.auth.AppPermission
import ntu.ntth.grandsoniq.core.auth.PermissionChecker
import ntu.ntth.grandsoniq.core.auth.TierQuotaConfig
import ntu.ntth.grandsoniq.core.model.Album
import ntu.ntth.grandsoniq.core.model.Artist
import ntu.ntth.grandsoniq.core.model.ArtistAnalyticsSummary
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
import ntu.ntth.grandsoniq.core.model.Subscription
import ntu.ntth.grandsoniq.core.model.User
import ntu.ntth.grandsoniq.core.network.AvatarScope
import ntu.ntth.grandsoniq.core.network.UploadedAudioMedia
import ntu.ntth.grandsoniq.core.ui.FeedbackType
import ntu.ntth.grandsoniq.core.ui.GrandSoniqArtwork
import ntu.ntth.grandsoniq.core.ui.GrandSoniqSnackbarHost
import ntu.ntth.grandsoniq.core.ui.icons.GrandSoniqIcons
import ntu.ntth.grandsoniq.core.ui.showFeedback
import ntu.ntth.grandsoniq.feature.governance.data.AdminGovernanceService
import ntu.ntth.grandsoniq.feature.governance.data.ArtistChartEntry
import ntu.ntth.grandsoniq.feature.governance.data.computeArtistChartEntries
import org.json.JSONObject
import ntu.ntth.grandsoniq.feature.governance.data.BannerTargetStatus
import ntu.ntth.grandsoniq.feature.governance.data.EditorModerationDirectory
import ntu.ntth.grandsoniq.feature.governance.data.GovernanceCatalogOptions
import ntu.ntth.grandsoniq.ui.theme.GrandSoniqAccent
import ntu.ntth.grandsoniq.ui.theme.GrandSoniqBackground
import ntu.ntth.grandsoniq.ui.theme.GrandSoniqDivider
import ntu.ntth.grandsoniq.ui.theme.GrandSoniqElevated
import ntu.ntth.grandsoniq.ui.theme.GrandSoniqOnAccent
import ntu.ntth.grandsoniq.ui.theme.GrandSoniqPanel
import ntu.ntth.grandsoniq.ui.theme.GrandSoniqTextMuted
import ntu.ntth.grandsoniq.ui.theme.GrandSoniqTextPrimary
import ntu.ntth.grandsoniq.ui.theme.GrandSoniqTheme

private enum class GovernanceTab(@param:StringRes val labelRes: Int) {
    ARTIST(R.string.gov_tab_artist),
    PUBLISHER(R.string.gov_tab_publisher),
    EDITOR(R.string.gov_tab_editor),
    ADMIN(R.string.gov_tab_admin)
}

@Stable
private class GovernanceScreenState(initialTab: GovernanceTab) {
    var selectedTab by mutableStateOf(initialTab)
    var adminSection by mutableStateOf(AdminSubSection.USERS)
    var editorSection by mutableStateOf(EditorSubSection.MODERATION)
    var publisherSection by mutableStateOf(PublisherSubSection.OVERVIEW)
    var isBusy by mutableStateOf(false)
    var statusMessage by mutableStateOf<Pair<Boolean, String>?>(null)

    var catalogOptions by mutableStateOf(GovernanceCatalogOptions())
    var artistSummaries by mutableStateOf<List<ArtistAnalyticsSummary>>(emptyList())
    var artistSubmissions by mutableStateOf<List<CatalogSubmission>>(emptyList())
    var artistChartEntriesByArtist by mutableStateOf<Map<String, List<ArtistChartEntry>>>(emptyMap())
    var publisherSummaries by mutableStateOf<List<PublisherAnalyticsSummary>>(emptyList())
    var publisherSubmissions by mutableStateOf<List<CatalogSubmission>>(emptyList())
    var publisherArtistReports by mutableStateOf<List<FeedbackReport>>(emptyList())
    var moderationQueue by mutableStateOf<List<CatalogSubmission>>(emptyList())
    var editorModerationDirectory by mutableStateOf(EditorModerationDirectory())
    var managedArtists by mutableStateOf<List<Artist>>(emptyList())
    var editorCatalogSongs by mutableStateOf<List<Song>>(emptyList())
    var editorCatalogAlbums by mutableStateOf<List<Album>>(emptyList())
    var editorialPlaylists by mutableStateOf<List<Playlist>>(emptyList())
    var homeBanners by mutableStateOf<List<HomeBanner>>(emptyList())
    var bannerTargetStatuses by mutableStateOf<Map<String, BannerTargetStatus>>(emptyMap())
    var feedbackReports by mutableStateOf<List<FeedbackReport>>(emptyList())
    var managedUsers by mutableStateOf<List<User>>(emptyList())
    var allPublishers by mutableStateOf<List<Publisher>>(emptyList())
    var genresWithUsage by mutableStateOf<List<GenreItem>>(emptyList())
    var chartSongs by mutableStateOf<List<Song>>(emptyList())
    var openLiveJamRooms by mutableStateOf<List<OpenLiveJamSummary>>(emptyList())
    var dataExportLogs by mutableStateOf<List<DataExportLogEntry>>(emptyList())
    var subscriptions by mutableStateOf<List<Subscription>>(emptyList())
    var paymentOrders by mutableStateOf<List<PaymentOrderRecord>>(emptyList())
    var auditLogs by mutableStateOf<List<AuditLogEntry>>(emptyList())
    var auditLogPageIndex by mutableIntStateOf(0)
    var auditLogPages by mutableStateOf<Map<Int, List<AuditLogEntry>>>(emptyMap())
    var auditLogCursors by mutableStateOf<Map<Int, DocumentSnapshot>>(emptyMap())
    var auditLogHasMore by mutableStateOf(false)
    var isAuditLogPageLoading by mutableStateOf(false)
    var refreshNonce by mutableIntStateOf(0)
    val catalogCache = mutableMapOf<Pair<GovernanceTab, EditorSubSection?>, Pair<Long, GovernanceCatalogOptions>>()
}

/**
 * Màn hình Quản trị & Sáng tạo theo template chuẩn của GrandSoniq cho Artist, Editor, Admin và Publisher.
 * Toàn bộ tạo mới dùng auto-ID từ Firestore; người dùng chỉ chọn theo tên và tải tệp trực tiếp.
 */
@Composable
fun GovernanceScreen(
    user: User?,
    tierConfig: TierQuotaConfig,
    governanceService: AdminGovernanceService,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    onGoHome: () -> Unit = onBack,
    onOpenArtistProfile: (String) -> Unit = {},
    onPlaySong: (Song, List<Song>) -> Unit = { _, _ -> },
    onStopSongPlayback: (String) -> Unit = {},
    isDedicatedWorkspace: Boolean = false,
    onOpenAccountDrawer: () -> Unit = {},
    onOpenNotifications: () -> Unit = {},
    onOpenSettings: () -> Unit = {},
    onOpenProfile: () -> Unit = {},
    onSignOut: () -> Unit = {},
    unreadNotificationCount: Int = 0
) {
    val resources by rememberUpdatedState(LocalResources.current)
    val context = LocalContext.current
    val summary = remember(user) { PermissionChecker.summarize(user) }
    val availableTabs = remember(summary, isDedicatedWorkspace) {
        if (AdminRole.ADMIN in summary.adminRoles) {
            // Admin chỉ quản lý tài khoản User / Publisher / Editor & chính sách hệ thống,
            // không hiển thị tab công việc tác nghiệp của Artist / Publisher / Editor.
            listOf(GovernanceTab.ADMIN)
        } else {
            buildList {
                val isArtistOnlyTab = AdminRole.ARTIST in summary.adminRoles &&
                    AdminRole.PUBLISHER !in summary.adminRoles &&
                    AdminRole.EDITOR !in summary.adminRoles
                if ((!isDedicatedWorkspace || isArtistOnlyTab) &&
                    PermissionChecker.check(user, AppPermission.VIEW_OWN_ARTIST_ANALYTICS).isAllowed
                ) {
                    add(GovernanceTab.ARTIST)
                }
                if (AdminRole.PUBLISHER in summary.adminRoles) {
                    add(GovernanceTab.PUBLISHER)
                }
                if (PermissionChecker.check(user, AppPermission.REVIEW_SUBMISSIONS).isAllowed) {
                    add(GovernanceTab.EDITOR)
                }
                if (isDedicatedWorkspace && isEmpty() && !isArtistOnlyTab) {
                    add(GovernanceTab.PUBLISHER)
                }
            }.ifEmpty { listOf(GovernanceTab.ARTIST) }
        }
    }

    val initialTab = remember(summary, availableTabs) {
        when {
            GovernanceTab.ADMIN in availableTabs && AdminRole.ADMIN in summary.adminRoles -> GovernanceTab.ADMIN
            GovernanceTab.EDITOR in availableTabs && AdminRole.EDITOR in summary.adminRoles -> GovernanceTab.EDITOR
            GovernanceTab.PUBLISHER in availableTabs && AdminRole.PUBLISHER in summary.adminRoles -> GovernanceTab.PUBLISHER
            GovernanceTab.ARTIST in availableTabs && AdminRole.ARTIST in summary.adminRoles -> GovernanceTab.ARTIST
            else -> availableTabs.first()
        }
    }
    val state = remember(user?.uid, initialTab) { GovernanceScreenState(initialTab) }
    LaunchedEffect(initialTab) {
        state.selectedTab = initialTab
    }
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    LaunchedEffect(state.statusMessage) {
        val current = state.statusMessage ?: return@LaunchedEffect
        snackbarHostState.showFeedback(
            message = current.second,
            type = if (current.first) FeedbackType.SUCCESS else FeedbackType.ERROR
        )
        state.statusMessage = null
    }

    suspend fun loadAuditLogPage(pageIndex: Int, forceReload: Boolean = false) {
        if (pageIndex < 0) return
        val cachedPage = if (forceReload) null else state.auditLogPages[pageIndex]
        if (cachedPage != null) {
            state.auditLogPageIndex = pageIndex
            state.auditLogs = cachedPage
            state.auditLogHasMore = state.auditLogCursors.containsKey(pageIndex)
            return
        }
        val cursor = if (pageIndex == 0) null else state.auditLogCursors[pageIndex - 1]
        if (pageIndex > 0 && cursor == null) return
        state.isAuditLogPageLoading = true
        governanceService.loadAuditLogsPage(
            pageSize = AdminGovernanceService.AUDIT_LOG_PAGE_SIZE,
            cursor = cursor
        ).onSuccess { page ->
            state.auditLogPages = if (forceReload) {
                mapOf(pageIndex to page.items)
            } else {
                state.auditLogPages + (pageIndex to page.items)
            }
            state.auditLogCursors = when {
                forceReload -> page.nextCursor?.let { mapOf(pageIndex to it) }.orEmpty()
                page.nextCursor != null -> state.auditLogCursors + (pageIndex to page.nextCursor)
                else -> state.auditLogCursors - pageIndex
            }
            state.auditLogPageIndex = pageIndex
            state.auditLogs = page.items
            state.auditLogHasMore = page.hasMore
        }.onFailure {
            state.statusMessage = false to (it.localizedMessage ?: resources.getString(R.string.gov_err_operation_failed))
        }
        state.isAuditLogPageLoading = false
    }

    suspend fun loadOptions() {
        val key = state.selectedTab to state.editorSection.takeIf {
            state.selectedTab == GovernanceTab.EDITOR && (it == EditorSubSection.CURATION || it == EditorSubSection.ARTISTS)
        }
        val now = android.os.SystemClock.elapsedRealtime()
        val cached = state.catalogCache[key]
        if (cached != null && now - cached.first < 300_000L) {
            state.catalogOptions = cached.second
            return
        }
        val result = governanceService.loadGovernanceCatalogOptions(
            includeGenres = state.selectedTab != GovernanceTab.EDITOR,
            includeAlbums = state.selectedTab == GovernanceTab.ARTIST || key.second == EditorSubSection.CURATION,
            includePlaylists = state.selectedTab == GovernanceTab.ARTIST ||
                state.selectedTab == GovernanceTab.PUBLISHER ||
                key.second == EditorSubSection.CURATION,
            includeAudio = state.selectedTab != GovernanceTab.ADMIN
        )
        kotlinx.coroutines.currentCoroutineContext().ensureActive()
        result.onSuccess {
            state.catalogOptions = it
            state.catalogCache[key] = now to it
        }
    }

    LaunchedEffect(
        state.selectedTab,
        user?.uid,
        user?.representedPublishers,
        state.refreshNonce,
        state.adminSection,
        state.editorSection,
        state.publisherSection
    ) {
        state.isBusy = true
        when (state.selectedTab) {
            GovernanceTab.ARTIST -> {
                if (PermissionChecker.check(user, AppPermission.VIEW_OWN_ARTIST_ANALYTICS).isAllowed) {
                    loadOptions()
                    var loadedSummaries: List<ArtistAnalyticsSummary> = emptyList()
                    governanceService.loadMyArtistOverview()
                        .onSuccess { (sums, subs) ->
                            loadedSummaries = sums
                            state.artistSummaries = sums
                            state.artistSubmissions = subs
                        }
                        .onFailure {
                            state.statusMessage = false to (it.localizedMessage ?: resources.getString(R.string.gov_load_artist_failed))
                        }
                    if (loadedSummaries.isNotEmpty()) {
                        governanceService.loadTopCharts(limit = 50)
                            .onSuccess { topSongs ->
                                state.chartSongs = topSongs
                                val prefs = context.getSharedPreferences(ARTIST_CHART_PREFS_NAME, Context.MODE_PRIVATE)
                                val editor = prefs.edit()
                                val targetUid = user?.uid.orEmpty()
                                val entriesByArtist = mutableMapOf<String, List<ArtistChartEntry>>()
                                loadedSummaries.forEach { summary ->
                                    val artistId = summary.artistId.trim()
                                    if (artistId.isEmpty()) return@forEach
                                    val prefKey = "$ARTIST_CHART_KEY_PREFIX$artistId"
                                    val previousRanks = readChartSnapshot(prefs.getString(prefKey, null))
                                    val entries = computeArtistChartEntries(
                                        topSongs = topSongs,
                                        artistIds = setOf(artistId),
                                        previousRanks = previousRanks
                                    )
                                    entriesByArtist[artistId] = entries
                                    val movedEntries = entries.filter { it.previousRank != null && it.rankDelta != 0 }
                                    if (movedEntries.isNotEmpty() && targetUid.isNotBlank()) {
                                        governanceService.notifyArtistChartRankChanges(
                                            targetUid = targetUid,
                                            artistId = artistId,
                                            changes = movedEntries
                                        )
                                    }
                                    val currentRanks = entries.associate { it.song.id to it.rank }
                                    editor.putString(prefKey, writeChartSnapshot(currentRanks))
                                }
                                editor.apply()
                                state.artistChartEntriesByArtist = entriesByArtist
                            }
                    } else {
                        state.artistChartEntriesByArtist = emptyMap()
                    }
                } else {
                    state.artistSummaries = emptyList()
                    state.artistSubmissions = emptyList()
                    state.artistChartEntriesByArtist = emptyMap()
                }
            }

            GovernanceTab.PUBLISHER -> {
                if (PermissionChecker.check(user, AppPermission.VIEW_OWN_PUBLISHER_ANALYTICS).isAllowed) {
                    loadOptions()
                    governanceService.loadMyPublisherOverview()
                        .onSuccess { (sums, subs) ->
                            state.publisherSummaries = sums
                            state.publisherSubmissions = subs
                            governanceService.loadPublisherArtistReports(sums.map { it.publisherId })
                                .onSuccess { reports -> state.publisherArtistReports = reports }
                        }
                        .onFailure {
                            state.statusMessage = false to (it.localizedMessage ?: resources.getString(R.string.gov_load_publisher_failed))
                        }
                } else {
                    state.publisherSummaries = emptyList()
                    state.publisherSubmissions = emptyList()
                    state.publisherArtistReports = emptyList()
                }
            }

            GovernanceTab.EDITOR -> {
                if (PermissionChecker.check(user, AppPermission.REVIEW_SUBMISSIONS).isAllowed) {
                    when (state.editorSection) {
                        EditorSubSection.MODERATION -> coroutineScope {
                            val queueTask = async { governanceService.loadModerationQueue() }
                            val songsTask = async { governanceService.loadCatalogSongsForEditor() }
                            val albumsTask = async { governanceService.loadCatalogAlbumsForEditor() }
                            val playlistsTask = async { governanceService.loadEditorialPlaylists() }
                            val reportsTask = async { governanceService.loadFeedbackReports() }
                            queueTask.await().onSuccess { state.moderationQueue = it }
                            songsTask.await().onSuccess { state.editorCatalogSongs = it }
                            albumsTask.await().onSuccess { state.editorCatalogAlbums = it }
                            playlistsTask.await().onSuccess { state.editorialPlaylists = it }
                            reportsTask.await().onSuccess { state.feedbackReports = it }
                            governanceService.loadEditorModerationDirectory(
                                songs = state.editorCatalogSongs,
                                albums = state.editorCatalogAlbums,
                                queue = state.moderationQueue
                            ).onSuccess { state.editorModerationDirectory = it }
                        }
                        EditorSubSection.ARTISTS -> {
                            loadOptions()
                            governanceService.loadArtists().onSuccess { state.managedArtists = it }
                            if (state.editorCatalogSongs.isEmpty()) {
                                governanceService.loadCatalogSongsForEditor().onSuccess { state.editorCatalogSongs = it }
                            }
                        }
                        EditorSubSection.CURATION -> {
                            loadOptions()
                            governanceService.loadEditorialPlaylists().onSuccess { state.editorialPlaylists = it }
                            governanceService.loadHomeBanners().onSuccess { loadedBanners ->
                                state.homeBanners = loadedBanners
                                state.bannerTargetStatuses = governanceService.resolveBannerTargets(loadedBanners)
                            }
                        }
                        EditorSubSection.OPERATIONS -> {
                            governanceService.loadFeedbackReports().onSuccess { state.feedbackReports = it }
                            governanceService.loadGenresWithUsageCount().onSuccess { state.genresWithUsage = it }
                            governanceService.loadTopCharts().onSuccess { state.chartSongs = it }
                        }
                    }
                } else {
                    state.moderationQueue = emptyList()
                    state.editorCatalogSongs = emptyList()
                    state.editorCatalogAlbums = emptyList()
                }
            }

            GovernanceTab.ADMIN -> {
                if (PermissionChecker.check(user, AppPermission.MANAGE_USERS_AND_ROLES).isAllowed) {
                    when (state.adminSection) {
                        AdminSubSection.USERS -> {
                            governanceService.loadManagedUsers().onSuccess { state.managedUsers = it }
                            governanceService.loadAllPublishers().onSuccess { state.allPublishers = it }
                        }
                        AdminSubSection.GENRES -> {
                            governanceService.loadGenresWithUsageCount().onSuccess { state.genresWithUsage = it }
                        }
                        AdminSubSection.ORDERS_FEEDBACK -> {
                            governanceService.loadUserDirectory().onSuccess { state.managedUsers = it }
                            governanceService.loadFeedbackReports().onSuccess { state.feedbackReports = it }
                            governanceService.loadSubscriptionsAndOrders().onSuccess { (subs, orders) ->
                                state.subscriptions = subs
                                state.paymentOrders = orders
                            }
                        }
                        AdminSubSection.MONITORING -> {
                            governanceService.loadTopCharts().onSuccess { state.chartSongs = it }
                            governanceService.loadOpenLiveJamRooms().onSuccess { state.openLiveJamRooms = it }
                            governanceService.loadDataExportLogs().onSuccess { state.dataExportLogs = it }
                        }
                        AdminSubSection.AUDIT_LOGS -> loadAuditLogPage(pageIndex = 0, forceReload = true)
                        AdminSubSection.TIER_POLICIES -> Unit
                    }
                } else {
                    state.managedUsers = emptyList()
                }
            }
        }
        state.isBusy = false
    }

    fun markReportResolved(reportId: String, note: String) {
        state.feedbackReports = state.feedbackReports.map { report ->
            if (report.id != reportId) report else report.copy(
                status = ReportStatus.RESOLVED,
                resolutionNote = note.trim(),
                handledBy = user?.uid.orEmpty(),
                updatedAt = System.currentTimeMillis()
            )
        }
    }

    fun refreshCatalog() {
        state.catalogCache.clear()
        state.auditLogPages = emptyMap()
        state.auditLogCursors = emptyMap()
        state.refreshNonce++
    }

    GovernanceScreenScaffold(
        modifier = modifier,
        user = user,
        availableTabs = availableTabs,
        selectedTab = state.selectedTab,
        roles = summary.adminRoles.toList(),
        isBusy = state.isBusy,
        snackbarHostState = snackbarHostState,
        isDedicatedWorkspace = isDedicatedWorkspace,
        adminSection = state.adminSection,
        editorSection = state.editorSection,
        publisherSection = state.publisherSection,
        onSelectAdminSection = { state.adminSection = it },
        onSelectEditorSection = { state.editorSection = it },
        onSelectPublisherSection = { state.publisherSection = it },
        unreadNotificationCount = unreadNotificationCount,
        onOpenAccountDrawer = onOpenAccountDrawer,
        onOpenNotifications = onOpenNotifications,
        onOpenSettings = onOpenSettings,
        onOpenProfile = onOpenProfile,
        onSignOut = onSignOut,
        onBack = onBack,
        onGoHome = onGoHome,
        onRefresh = {
            state.statusMessage = null
            refreshCatalog()
        },
        onSelectTab = { tab ->
            state.statusMessage = null
            state.selectedTab = tab
        }
    ) {
        when (state.selectedTab) {
            GovernanceTab.ARTIST -> ArtistGovernanceSection(
                user = user,
                summaries = state.artistSummaries,
                submissions = state.artistSubmissions,
                catalogOptions = state.catalogOptions,
                onUploadImage = { uri, folder ->
                    governanceService.uploadImageMedia(uri, folder)
                        .onFailure { state.statusMessage = false to (it.localizedMessage ?: resources.getString(R.string.gov_update_failed)) }
                },
                onUploadAvatar = { uri, avatarScope, ownerId ->
                    governanceService.uploadAvatarMedia(uri, avatarScope, ownerId)
                        .onFailure { state.statusMessage = false to (it.localizedMessage ?: resources.getString(R.string.gov_update_failed)) }
                },
                onUploadAudio = { uri ->
                    governanceService.uploadAudioMedia(uri)
                        .onFailure { state.statusMessage = false to (it.localizedMessage ?: resources.getString(R.string.gov_submit_song_failed)) }
                },
                onUploadShortVideo = { uri ->
                    governanceService.uploadShortVideoMedia(uri)
                        .onFailure { state.statusMessage = false to (it.localizedMessage ?: resources.getString(R.string.gov_canvas_upload_failed)) }
                },
                onReadLyrics = { uri ->
                    governanceService.readLyricsMedia(uri)
                        .onFailure { state.statusMessage = false to (it.localizedMessage ?: resources.getString(R.string.gov_err_lyrics_unreadable)) }
                },
                onUpdateProfile = { artistId, name, bio, avatarUrl, coverUrl ->
                    scope.launch {
                        state.isBusy = true
                        governanceService.updateOwnArtistProfile(
                            artistId = artistId,
                            bio = bio,
                            avatarUrl = avatarUrl,
                            coverUrl = coverUrl,
                            name = name
                        )
                            .onSuccess {
                                state.statusMessage = true to resources.getString(R.string.gov_artist_profile_updated)
                                refreshCatalog()
                            }
                            .onFailure { state.statusMessage = false to (it.localizedMessage ?: resources.getString(R.string.gov_update_failed)) }
                        state.isBusy = false
                    }
                },
                onSubmitSong = { artistId, title, genreId, audioTiers, coverUrl, lyrics, albumId, durationMs, featuredArtistIds, shortVideoUrl, artistCredits ->
                    scope.launch {
                        state.isBusy = true
                        governanceService.submitArtistSong(
                            artistId = artistId,
                            title = title,
                            genreId = genreId,
                            audioUrl = audioTiers.primaryFallbackUrl(),
                            coverUrl = coverUrl,
                            lyrics = lyrics,
                            albumId = albumId,
                            durationMs = durationMs,
                            participatingArtistIds = featuredArtistIds,
                            audioTiers = audioTiers,
                            shortVideoUrl = shortVideoUrl,
                            artistCredits = artistCredits
                        )
                            .onSuccess {
                                state.statusMessage = true to resources.getString(R.string.gov_song_submitted, title)
                                refreshCatalog()
                            }
                            .onFailure { state.statusMessage = false to (it.localizedMessage ?: resources.getString(R.string.gov_submit_song_failed)) }
                        state.isBusy = false
                    }
                },
                onUpdateSong = { songId, title, genreId, audioTiers, coverUrl, lyrics, durationMs, featuredArtistIds, shortVideoUrl, artistCredits ->
                    scope.launch {
                        state.isBusy = true
                        governanceService.updateArtistSong(
                            songId = songId,
                            title = title,
                            genreId = genreId,
                            audioUrl = audioTiers.primaryFallbackUrl(),
                            coverUrl = coverUrl,
                            lyrics = lyrics,
                            durationMs = durationMs,
                            participatingArtistIds = featuredArtistIds,
                            audioTiers = audioTiers,
                            shortVideoUrl = shortVideoUrl,
                            artistCredits = artistCredits
                        )
                            .onSuccess {
                                state.statusMessage = true to resources.getString(R.string.gov_artist_song_updated, title)
                                refreshCatalog()
                            }
                            .onFailure { state.statusMessage = false to (it.localizedMessage ?: resources.getString(R.string.gov_update_failed)) }
                        state.isBusy = false
                    }
                },
                onSubmitAlbum = { artistId, title, coverUrl, songIds ->
                    scope.launch {
                        state.isBusy = true
                        governanceService.submitArtistAlbum(artistId, title, coverUrl, songIds)
                            .onSuccess {
                                state.statusMessage = true to resources.getString(R.string.gov_album_submitted, title)
                                refreshCatalog()
                            }
                            .onFailure { state.statusMessage = false to (it.localizedMessage ?: resources.getString(R.string.gov_submit_album_failed)) }
                        state.isBusy = false
                    }
                },
                onUpdateAlbum = { albumId, title, coverUrl, songIds ->
                    scope.launch {
                        state.isBusy = true
                        governanceService.updateArtistAlbum(
                            albumId = albumId,
                            title = title,
                            coverUrl = coverUrl,
                            songIds = songIds
                        )
                            .onSuccess {
                                state.statusMessage = true to resources.getString(R.string.gov_artist_album_updated, title)
                                refreshCatalog()
                            }
                            .onFailure { state.statusMessage = false to (it.localizedMessage ?: resources.getString(R.string.gov_update_failed)) }
                        state.isBusy = false
                    }
                },
                onSubmitAlbumSong = { artistId, title, genreId, audioTiers, coverUrl, lyrics, durationMs, featuredArtistIds, shortVideoUrl, artistCredits ->
                    state.isBusy = true
                    governanceService.submitArtistSong(
                        artistId = artistId,
                        title = title,
                        genreId = genreId,
                        audioUrl = audioTiers.primaryFallbackUrl(),
                        coverUrl = coverUrl,
                        lyrics = lyrics,
                        durationMs = durationMs,
                        participatingArtistIds = featuredArtistIds,
                        audioTiers = audioTiers,
                        shortVideoUrl = shortVideoUrl,
                        artistCredits = artistCredits
                    )
                        .onSuccess {
                            state.statusMessage = true to resources.getString(R.string.gov_song_submitted, title)
                            refreshCatalog()
                        }
                        .onFailure { state.statusMessage = false to (it.localizedMessage ?: resources.getString(R.string.gov_submit_song_failed)) }
                        .also { state.isBusy = false }
                },
                onDeleteSong = { songId, songTitle ->
                    scope.launch {
                        state.isBusy = true
                        governanceService.deleteArtistSong(songId)
                            .onSuccess {
                                state.statusMessage = true to resources.getString(R.string.gov_pub_song_deleted_msg, songTitle)
                                refreshCatalog()
                            }
                            .onFailure {
                                state.statusMessage = false to (it.localizedMessage ?: resources.getString(R.string.gov_pub_song_delete_failed))
                            }
                        state.isBusy = false
                    }
                },
                onEnsureCollaboratorArtist = { customName ->
                    governanceService.ensureArtistCollaboratorProfile(customName)
                        .onSuccess { created ->
                            state.statusMessage = true to resources.getString(R.string.gov_pub_artist_created_msg, created.name)
                            refreshCatalog()
                        }
                        .onFailure {
                            state.statusMessage = false to (it.localizedMessage ?: resources.getString(R.string.gov_update_failed))
                        }
                },
                chartEntriesByArtist = state.artistChartEntriesByArtist,
                onPlaySong = onPlaySong
            )

            GovernanceTab.PUBLISHER -> PublisherGovernanceSection(
                user = user,
                summaries = state.publisherSummaries,
                submissions = state.publisherSubmissions,
                catalogOptions = state.catalogOptions,
                onUploadImage = { uri, folder ->
                    governanceService.uploadImageMedia(uri, folder)
                        .onFailure { state.statusMessage = false to (it.localizedMessage ?: resources.getString(R.string.gov_update_failed)) }
                },
                onUploadAvatar = { uri, avatarScope, ownerId ->
                    governanceService.uploadAvatarMedia(uri, avatarScope, ownerId)
                        .onFailure { state.statusMessage = false to (it.localizedMessage ?: resources.getString(R.string.gov_update_failed)) }
                },
                onUploadAudio = { uri ->
                    governanceService.uploadAudioMedia(uri)
                        .onFailure { state.statusMessage = false to (it.localizedMessage ?: resources.getString(R.string.gov_submit_song_failed)) }
                },
                onUploadShortVideo = { uri ->
                    governanceService.uploadShortVideoMedia(uri)
                        .onFailure { state.statusMessage = false to (it.localizedMessage ?: resources.getString(R.string.gov_canvas_upload_failed)) }
                },
                onReadLyrics = { uri ->
                    governanceService.readLyricsMedia(uri)
                        .onFailure { state.statusMessage = false to (it.localizedMessage ?: resources.getString(R.string.gov_err_lyrics_unreadable)) }
                },
                onSubmitSong = { pubId, artistId, title, genreId, audioTiers, coverUrl, lyrics, durationMs, participatingArtistIds, shortVideoUrl, artistCredits ->
                    state.isBusy = true
                    governanceService.submitSongForReview(
                        publisherId = pubId,
                        artistId = artistId,
                        title = title,
                        genreId = genreId,
                        audioUrl = audioTiers.primaryFallbackUrl(),
                        coverUrl = coverUrl,
                        durationMs = durationMs,
                        participatingArtistIds = participatingArtistIds,
                        lyrics = lyrics,
                        audioTiers = audioTiers,
                        shortVideoUrl = shortVideoUrl,
                        artistCredits = artistCredits
                    )
                        .onSuccess {
                            state.statusMessage = true to resources.getString(R.string.gov_song_submitted, title)
                            refreshCatalog()
                        }
                        .onFailure { state.statusMessage = false to (it.localizedMessage ?: resources.getString(R.string.gov_submit_song_failed)) }
                        .also { state.isBusy = false }
                },
                onUpdateSong = { songId, title, genreId, audioTiers, coverUrl, lyrics, durationMs, participatingArtistIds, shortVideoUrl, artistCredits ->
                    state.isBusy = true
                    governanceService.updatePublisherSong(
                        songId = songId,
                        title = title,
                        genreId = genreId,
                        audioUrl = audioTiers.primaryFallbackUrl(),
                        coverUrl = coverUrl,
                        lyrics = lyrics,
                        durationMs = durationMs,
                        participatingArtistIds = participatingArtistIds,
                        audioTiers = audioTiers,
                        shortVideoUrl = shortVideoUrl,
                        artistCredits = artistCredits
                    )
                        .onSuccess {
                            state.statusMessage = true to resources.getString(R.string.gov_pub_song_updated_msg, title)
                            refreshCatalog()
                        }
                        .onFailure { state.statusMessage = false to (it.localizedMessage ?: resources.getString(R.string.gov_update_failed)) }
                        .also { state.isBusy = false }
                },
                artistReports = state.publisherArtistReports,
                onResolveArtistReport = { reportId, replyNote ->
                    state.isBusy = true
                    governanceService.resolvePublisherArtistReport(reportId, replyNote)
                        .onSuccess {
                            state.statusMessage = true to resources.getString(R.string.gov_pub_report_resolved_msg)
                            refreshCatalog()
                        }
                        .onFailure { state.statusMessage = false to (it.localizedMessage ?: resources.getString(R.string.gov_update_failed)) }
                        .also { state.isBusy = false }
                },
                onSelectSubSection = { next -> state.publisherSection = next },
                onSubmitAlbum = { pubId, artistId, title, coverUrl, songIds ->
                    state.isBusy = true
                    governanceService.submitAlbumForReview(pubId, artistId, title, coverUrl, songIds)
                        .onSuccess {
                            state.statusMessage = true to resources.getString(R.string.gov_album_submitted, title)
                            refreshCatalog()
                        }
                        .onFailure { state.statusMessage = false to (it.localizedMessage ?: resources.getString(R.string.gov_submit_album_failed)) }
                        .also { state.isBusy = false }
                },
                onUpdateAlbum = { albumId, pubId, artistId, title, coverUrl, songIds ->
                    state.isBusy = true
                    governanceService.updatePublisherAlbum(albumId, pubId, artistId, title, coverUrl, songIds)
                        .onSuccess {
                            state.statusMessage = true to resources.getString(R.string.gov_pub_album_updated_msg, title)
                            refreshCatalog()
                        }
                        .onFailure { state.statusMessage = false to (it.localizedMessage ?: resources.getString(R.string.gov_update_failed)) }
                        .also { state.isBusy = false }
                },
                onUpdatePublisherName = { pubId, newName ->
                    scope.launch {
                        state.isBusy = true
                        governanceService.updatePublisherProfile(pubId, newName)
                            .onSuccess {
                                state.statusMessage = true to resources.getString(R.string.gov_pub_updated)
                                refreshCatalog()
                            }
                            .onFailure { state.statusMessage = false to (it.localizedMessage ?: resources.getString(R.string.gov_update_failed)) }
                        state.isBusy = false
                    }
                },
                onEnsurePublisherArtist = { pubId, customName, fallbackCover ->
                    governanceService.ensurePublisherArtistProfile(
                        publisherId = pubId,
                        customArtistName = customName,
                        fallbackCoverUrl = fallbackCover
                    ).onSuccess { created ->
                        state.statusMessage = true to resources.getString(R.string.gov_pub_artist_created_msg, created.name)
                        refreshCatalog()
                    }.onFailure {
                        state.statusMessage = false to (it.localizedMessage ?: resources.getString(R.string.gov_update_failed))
                    }
                },
                onOpenArtistProfile = onOpenArtistProfile,
                onPlaySong = onPlaySong,
                onUpdatePublisherLogo = { pubId, curName, logoUrl ->
                    scope.launch {
                        state.isBusy = true
                        governanceService.updatePublisherProfile(pubId, curName, logoUrl = logoUrl)
                            .onSuccess {
                                state.statusMessage = true to resources.getString(R.string.gov_pub_updated)
                                refreshCatalog()
                            }
                            .onFailure { state.statusMessage = false to (it.localizedMessage ?: resources.getString(R.string.gov_update_failed)) }
                        state.isBusy = false
                    }
                },
                onDeleteSong = { songId, songTitle ->
                    state.isBusy = true
                    governanceService.deletePublisherSong(songId)
                        .onSuccess {
                            state.statusMessage = true to resources.getString(R.string.gov_pub_song_deleted_msg, songTitle)
                            refreshCatalog()
                        }
                        .onFailure {
                            state.statusMessage = false to (it.localizedMessage ?: resources.getString(R.string.gov_pub_song_delete_failed))
                        }
                        .also { state.isBusy = false }
                },
                selectedSubSection = if (isDedicatedWorkspace) state.publisherSection else null
            )

            GovernanceTab.EDITOR -> EditorGovernanceSection(
                initialSubSection = state.editorSection,
                onSectionChanged = { state.editorSection = it },
                user = user,
                tierConfig = tierConfig,
                queue = state.moderationQueue,
                artists = state.managedArtists,
                editorialPlaylists = state.editorialPlaylists,
                homeBanners = state.homeBanners,
                bannerTargetStatuses = state.bannerTargetStatuses,
                reports = state.feedbackReports,
                catalogOptions = state.catalogOptions,
                catalogSongs = state.editorCatalogSongs.ifEmpty { state.catalogOptions.songs },
                catalogAlbums = state.editorCatalogAlbums.ifEmpty { state.catalogOptions.albums },
                moderationDirectory = state.editorModerationDirectory,
                onUploadImage = { uri, folder ->
                    governanceService.uploadImageMedia(uri, folder)
                        .onFailure { state.statusMessage = false to (it.localizedMessage ?: resources.getString(R.string.gov_save_failed)) }
                },
                onUploadAvatar = { uri, avatarScope, ownerId ->
                    governanceService.uploadAvatarMedia(uri, avatarScope, ownerId)
                        .onFailure { state.statusMessage = false to (it.localizedMessage ?: resources.getString(R.string.gov_save_failed)) }
                },
                onUploadBannerAttachment = { uri ->
                    governanceService.uploadBannerAttachment(uri)
                        .onFailure { state.statusMessage = false to (it.localizedMessage ?: resources.getString(R.string.gov_save_failed)) }
                },
                onReview = { sub, status, note ->
                    onStopSongPlayback(sub.id)
                    scope.launch {
                        state.isBusy = true
                        governanceService.reviewSubmission(sub.type, sub.id, status, note)
                            .onSuccess {
                                state.statusMessage = true to resources.getString(
                                    R.string.gov_review_updated,
                                    sub.title,
                                    resources.getString(status.displayNameRes)
                                )
                                refreshCatalog()
                            }
                            .onFailure { state.statusMessage = false to (it.localizedMessage ?: resources.getString(R.string.gov_review_failed)) }
                        state.isBusy = false
                    }
                },
                onRemoveSong = { songId, songTitle, reason ->
                    onStopSongPlayback(songId)
                    scope.launch {
                        state.isBusy = true
                        governanceService.removeViolatingContent("song", songId, reason)
                            .onSuccess {
                                state.statusMessage = true to resources.getString(R.string.gov_song_removed_msg, songTitle)
                                refreshCatalog()
                            }
                            .onFailure { state.statusMessage = false to (it.localizedMessage ?: resources.getString(R.string.gov_review_failed)) }
                        state.isBusy = false
                    }
                },
                onRemoveAlbum = { albumId, albumTitle, reason ->
                    onStopSongPlayback(albumId)
                    scope.launch {
                        state.isBusy = true
                        governanceService.removeViolatingContent("album", albumId, reason)
                            .onSuccess {
                                state.statusMessage = true to resources.getString(R.string.gov_album_removed_msg, albumTitle)
                                refreshCatalog()
                            }
                            .onFailure { state.statusMessage = false to (it.localizedMessage ?: resources.getString(R.string.gov_review_failed)) }
                        state.isBusy = false
                    }
                },
                onSaveArtist = { id, name, bio, avatarUrl, coverUrl, verified ->
                    scope.launch {
                        state.isBusy = true
                        governanceService.upsertArtist(id, name, bio, avatarUrl, coverUrl, verified)
                            .onSuccess {
                                state.statusMessage = true to resources.getString(R.string.gov_artist_saved, name)
                                refreshCatalog()
                            }
                            .onFailure { state.statusMessage = false to (it.localizedMessage ?: resources.getString(R.string.gov_save_failed)) }
                        state.isBusy = false
                    }
                },
                onDeleteArtist = { id, name ->
                    scope.launch {
                        state.isBusy = true
                        governanceService.deleteArtist(id)
                            .onSuccess {
                                state.statusMessage = true to resources.getString(R.string.gov_artist_deleted, name)
                                refreshCatalog()
                            }
                            .onFailure { state.statusMessage = false to (it.localizedMessage ?: resources.getString(R.string.gov_update_failed)) }
                        state.isBusy = false
                    }
                },
                onUpdateSongArtists = { songId, songTitle, artistIds, artistCredits ->
                    scope.launch {
                        state.isBusy = true
                        governanceService.updateSongParticipatingArtists(songId, artistIds, artistCredits)
                            .onSuccess {
                                state.statusMessage = true to resources.getString(R.string.gov_song_artists_saved, songTitle)
                                refreshCatalog()
                            }
                            .onFailure { state.statusMessage = false to (it.localizedMessage ?: resources.getString(R.string.gov_update_failed)) }
                        state.isBusy = false
                    }
                },
                onSaveEditorialPlaylist = { id, name, desc, coverUrl, songIds ->
                    scope.launch {
                        state.isBusy = true
                        governanceService.upsertEditorialPlaylist(id, name, desc, coverUrl, true, songIds)
                            .onSuccess {
                                state.statusMessage = true to resources.getString(R.string.gov_editorial_saved, name)
                                refreshCatalog()
                            }
                            .onFailure { state.statusMessage = false to (it.localizedMessage ?: resources.getString(R.string.gov_save_failed)) }
                        state.isBusy = false
                    }
                },
                onDeleteEditorialPlaylist = { id ->
                    scope.launch {
                        state.isBusy = true
                        governanceService.deleteEditorialPlaylist(id)
                            .onSuccess {
                                state.statusMessage = true to resources.getString(R.string.gov_editorial_deleted)
                                refreshCatalog()
                            }
                            .onFailure { state.statusMessage = false to (it.localizedMessage ?: resources.getString(R.string.gov_update_failed)) }
                        state.isBusy = false
                    }
                },
                onSaveBanner = { id, title, subtitle, detailContent, imageUrl, targetType, targetId, isActive, attachmentUrl, attachmentName, attachmentMimeType ->
                    scope.launch {
                        state.isBusy = true
                        governanceService.upsertHomeBanner(
                            bannerId = id,
                            title = title,
                            subtitle = subtitle,
                            detailContent = detailContent,
                            imageUrl = imageUrl,
                            targetType = targetType,
                            targetId = targetId,
                            priority = 10,
                            isActive = isActive,
                            attachmentUrl = attachmentUrl,
                            attachmentName = attachmentName,
                            attachmentMimeType = attachmentMimeType
                        )
                            .onSuccess {
                                state.statusMessage = true to resources.getString(R.string.gov_banner_saved, title)
                                state.refreshNonce++
                            }
                            .onFailure { state.statusMessage = false to (it.localizedMessage ?: resources.getString(R.string.gov_save_failed)) }
                        state.isBusy = false
                    }
                },
                onDeleteBanner = { id ->
                    scope.launch {
                        state.isBusy = true
                        governanceService.deleteHomeBanner(id)
                            .onSuccess {
                                state.statusMessage = true to resources.getString(R.string.gov_banner_deleted)
                                state.refreshNonce++
                            }
                            .onFailure { state.statusMessage = false to (it.localizedMessage ?: resources.getString(R.string.gov_update_failed)) }
                        state.isBusy = false
                    }
                },
                onUpdateTierPolicies = { updated ->
                    scope.launch {
                        state.isBusy = true
                        governanceService.updateTierPolicies(updated)
                            .onSuccess {
                                state.statusMessage = true to resources.getString(R.string.gov_tiers_updated)
                                refreshCatalog()
                            }
                            .onFailure { state.statusMessage = false to (it.localizedMessage ?: resources.getString(R.string.gov_tiers_failed)) }
                        state.isBusy = false
                    }
                },
                onResolveReport = { rep, note ->
                    scope.launch {
                        state.isBusy = true
                        governanceService.handleFeedbackReport(rep.id, ReportStatus.RESOLVED, note)
                            .onSuccess {
                                state.statusMessage = true to resources.getString(
                                    R.string.gov_report_resolved,
                                    rep.title.ifBlank { rep.targetType }
                                )
                                markReportResolved(rep.id, note)
                            }
                            .onFailure { state.statusMessage = false to (it.localizedMessage ?: resources.getString(R.string.gov_report_failed)) }
                        state.isBusy = false
                    }
                },
                genres = state.genresWithUsage,
                chartSongs = state.chartSongs,
                selectedSubSection = if (isDedicatedWorkspace) state.editorSection else null,
                onSelectSubSection = { state.editorSection = it },
                showSectionTabs = !isDedicatedWorkspace,
                onPlaySong = if (!isDedicatedWorkspace) onPlaySong else null
            )

            GovernanceTab.ADMIN -> AdminGovernanceSection(
                initialSection = state.adminSection,
                onSectionChanged = { state.adminSection = it },
                user = user,
                tierConfig = tierConfig,
                managedUsers = state.managedUsers,
                publishers = state.allPublishers,
                reports = state.feedbackReports,
                subscriptions = state.subscriptions,
                paymentOrders = state.paymentOrders,
                auditLogs = state.auditLogs,
                onUploadImage = { uri, folder ->
                    governanceService.uploadImageMedia(uri, folder)
                        .onFailure { state.statusMessage = false to (it.localizedMessage ?: resources.getString(R.string.gov_save_failed)) }
                },
                onUploadAvatar = { uri, avatarScope, ownerId ->
                    governanceService.uploadAvatarMedia(uri, avatarScope, ownerId)
                        .onFailure { state.statusMessage = false to (it.localizedMessage ?: resources.getString(R.string.gov_save_failed)) }
                },
                onToggleLock = { target, reason ->
                    scope.launch {
                        state.isBusy = true
                        val lockNext = target.accountStatus.trim().lowercase() != "locked"
                        governanceService.setAccountLocked(
                            target.uid,
                            locked = lockNext,
                            reason = if (lockNext) {
                                reason.ifBlank { resources.getString(R.string.gov_lock_reason_default) }
                            } else {
                                ""
                            }
                        ).onSuccess {
                            val accountLabel = target.email.ifBlank { target.displayName.ifBlank { target.uid } }
                            state.statusMessage = true to if (lockNext) {
                                resources.getString(R.string.gov_account_locked_msg, accountLabel)
                            } else {
                                resources.getString(R.string.gov_account_unlocked_msg, accountLabel)
                            }
                            refreshCatalog()
                        }.onFailure {
                            state.statusMessage = false to (it.localizedMessage ?: resources.getString(R.string.gov_status_update_failed))
                        }
                        state.isBusy = false
                    }
                },
                onToggleSuspend = { target, reason ->
                    scope.launch {
                        state.isBusy = true
                        val suspendNext = target.accountStatus.trim().lowercase() != "suspended"
                        governanceService.setAccountSuspended(
                            target.uid,
                            suspended = suspendNext,
                            reason = if (suspendNext) {
                                reason.ifBlank { resources.getString(R.string.gov_suspend_reason_default) }
                            } else {
                                ""
                            }
                        ).onSuccess {
                            val accountLabel = target.email.ifBlank { target.displayName.ifBlank { target.uid } }
                            state.statusMessage = true to if (suspendNext) {
                                resources.getString(R.string.gov_account_suspended_msg, accountLabel)
                            } else {
                                resources.getString(R.string.gov_account_unsuspended_msg, accountLabel)
                            }
                            refreshCatalog()
                        }.onFailure {
                            state.statusMessage = false to (it.localizedMessage ?: resources.getString(R.string.gov_status_update_failed))
                        }
                        state.isBusy = false
                    }
                },
                onToggleRole = { target, role ->
                    scope.launch {
                        state.isBusy = true
                        val currentRoles = target.adminRoles.toMutableSet()
                        if (role in currentRoles) currentRoles.remove(role) else currentRoles.add(role)
                        governanceService.updateUserRoles(target.uid, currentRoles)
                            .onSuccess {
                                state.statusMessage = true to resources.getString(
                                    R.string.gov_roles_updated,
                                    target.email.ifBlank { target.displayName }
                                )
                                refreshCatalog()
                            }
                            .onFailure { state.statusMessage = false to (it.localizedMessage ?: resources.getString(R.string.gov_roles_failed)) }
                        state.isBusy = false
                    }
                },
                onCreateAccount = { email, password, displayName, targetRoles, pubName, avatarUrl ->
                    scope.launch {
                        state.isBusy = true
                        governanceService.createManagedAccount(
                            email = email,
                            password = password,
                            displayName = displayName,
                            roles = targetRoles,
                            publisherName = pubName,
                            avatarUrl = avatarUrl
                        )
                            .onSuccess {
                                state.statusMessage = true to resources.getString(R.string.gov_account_created_msg, email)
                                refreshCatalog()
                            }
                            .onFailure {
                                state.statusMessage = false to (it.localizedMessage ?: resources.getString(R.string.gov_save_failed))
                            }
                        state.isBusy = false
                    }
                },
                onTogglePublisherStatus = { pub ->
                    scope.launch {
                        state.isBusy = true
                        val nextStatus = if (pub.isActive) PublisherStatus.SUSPENDED else PublisherStatus.ACTIVE
                        governanceService.setPublisherStatus(pub.id, nextStatus, pub.isVerified)
                            .onSuccess {
                                state.statusMessage = true to resources.getString(
                                    R.string.gov_pub_status_updated,
                                    pub.name,
                                    resources.getString(nextStatus.displayNameRes)
                                )
                                refreshCatalog()
                            }
                            .onFailure { state.statusMessage = false to (it.localizedMessage ?: resources.getString(R.string.gov_pub_status_failed)) }
                        state.isBusy = false
                    }
                },
                onCreatePublisher = { name, repUid, logoUrl ->
                    scope.launch {
                        state.isBusy = true
                        governanceService.upsertPublisher(null, name, repUid, logoUrl, isVerified = false, status = PublisherStatus.ACTIVE)
                            .onSuccess {
                                state.statusMessage = true to resources.getString(R.string.gov_pub_created, name)
                                refreshCatalog()
                            }
                            .onFailure { state.statusMessage = false to (it.localizedMessage ?: resources.getString(R.string.gov_pub_create_failed)) }
                        state.isBusy = false
                    }
                },
                onUpdateTierPolicies = { updated ->
                    scope.launch {
                        state.isBusy = true
                        governanceService.updateTierPolicies(updated)
                            .onSuccess {
                                state.statusMessage = true to resources.getString(R.string.gov_tiers_updated)
                                refreshCatalog()
                            }
                            .onFailure { state.statusMessage = false to (it.localizedMessage ?: resources.getString(R.string.gov_tiers_failed)) }
                        state.isBusy = false
                    }
                },
                onResolveReport = { rep ->
                    scope.launch {
                        state.isBusy = true
                        governanceService.handleFeedbackReport(
                            rep.id,
                            ReportStatus.RESOLVED,
                            resources.getString(R.string.gov_resolve_default_note)
                        )
                            .onSuccess {
                                state.statusMessage = true to resources.getString(
                                    R.string.gov_report_resolved,
                                    rep.title.ifBlank { resources.getString(R.string.gov_log_target_report) }
                                )
                                markReportResolved(rep.id, resources.getString(R.string.gov_resolve_default_note))
                            }
                            .onFailure { state.statusMessage = false to (it.localizedMessage ?: resources.getString(R.string.gov_report_failed)) }
                        state.isBusy = false
                    }
                },
                genres = state.genresWithUsage,
                chartSongs = state.chartSongs,
                openLiveJamRooms = state.openLiveJamRooms,
                dataExportLogs = state.dataExportLogs,
                onUpsertGenre = { gid, gname ->
                    scope.launch {
                        state.isBusy = true
                        governanceService.upsertGenre(gid, gname)
                            .onSuccess { refreshCatalog() }
                            .onFailure { state.statusMessage = false to (it.localizedMessage ?: resources.getString(R.string.gov_save_failed)) }
                        state.isBusy = false
                    }
                },
                onDeleteGenre = { gid ->
                    scope.launch {
                        state.isBusy = true
                        governanceService.deleteGenre(gid)
                            .onSuccess { refreshCatalog() }
                            .onFailure { state.statusMessage = false to (it.localizedMessage ?: resources.getString(R.string.gov_update_failed)) }
                        state.isBusy = false
                    }
                },
                onTogglePublisherVerified = { pub, verified ->
                    scope.launch {
                        state.isBusy = true
                        governanceService.setPublisherStatus(pub.id, pub.status, isVerified = verified)
                            .onSuccess { refreshCatalog() }
                            .onFailure { state.statusMessage = false to (it.localizedMessage ?: resources.getString(R.string.gov_update_failed)) }
                        state.isBusy = false
                    }
                },
                onDeletePublisher = { pub ->
                    scope.launch {
                        state.isBusy = true
                        governanceService.deletePublisher(pub.id)
                            .onSuccess { refreshCatalog() }
                            .onFailure { state.statusMessage = false to (it.localizedMessage ?: resources.getString(R.string.gov_update_failed)) }
                        state.isBusy = false
                    }
                },
                onCancelSubscription = { subId, reason ->
                    scope.launch {
                        state.isBusy = true
                        governanceService.cancelSubscription(subId, reason)
                            .onSuccess { refreshCatalog() }
                            .onFailure { state.statusMessage = false to (it.localizedMessage ?: resources.getString(R.string.gov_update_failed)) }
                        state.isBusy = false
                    }
                },
                onCloseLiveJamRoom = { roomId, lockHost, lockReason ->
                    scope.launch {
                        state.isBusy = true
                        governanceService.adminCloseLiveJamRoom(roomId, lockHost, lockReason)
                            .onSuccess { refreshCatalog() }
                            .onFailure { state.statusMessage = false to (it.localizedMessage ?: resources.getString(R.string.gov_update_failed)) }
                        state.isBusy = false
                    }
                },
                auditCurrentPage = state.auditLogPageIndex,
                auditHasNextPage = state.auditLogHasMore || state.auditLogPages.containsKey(state.auditLogPageIndex + 1),
                isAuditLoading = state.isAuditLogPageLoading,
                onAuditPageChange = { nextPage ->
                    scope.launch { loadAuditLogPage(nextPage) }
                },
                selectedSection = if (isDedicatedWorkspace) state.adminSection else null,
                onSelectSection = { state.adminSection = it },
                showSectionTabs = !isDedicatedWorkspace
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun GovernanceScreenScaffold(
    user: User?,
    availableTabs: List<GovernanceTab>,
    selectedTab: GovernanceTab,
    roles: List<AdminRole>,
    isBusy: Boolean,
    snackbarHostState: SnackbarHostState,
    isDedicatedWorkspace: Boolean = false,
    adminSection: AdminSubSection = AdminSubSection.USERS,
    editorSection: EditorSubSection = EditorSubSection.MODERATION,
    publisherSection: PublisherSubSection = PublisherSubSection.OVERVIEW,
    onSelectAdminSection: (AdminSubSection) -> Unit = {},
    onSelectEditorSection: (EditorSubSection) -> Unit = {},
    onSelectPublisherSection: (PublisherSubSection) -> Unit = {},
    unreadNotificationCount: Int = 0,
    onOpenAccountDrawer: () -> Unit = {},
    onOpenNotifications: () -> Unit = {},
    onOpenSettings: () -> Unit = {},
    onOpenProfile: () -> Unit = {},
    onSignOut: () -> Unit = {},
    onBack: () -> Unit,
    onGoHome: () -> Unit = onBack,
    onRefresh: () -> Unit,
    onSelectTab: (GovernanceTab) -> Unit,
    modifier: Modifier = Modifier,
    bodyContent: @Composable () -> Unit
) {
    val roleDrawerState = rememberDrawerState(initialValue = DrawerValue.Closed)
    val drawerScope = rememberCoroutineScope()
    val bodyListState = rememberLazyListState()
    LaunchedEffect(selectedTab, adminSection, editorSection, publisherSection) {
        bodyListState.scrollToItem(0)
    }
    val workspaceTitle = when (selectedTab) {
        GovernanceTab.ADMIN -> stringResource(R.string.gov_workspace_admin_title)
        GovernanceTab.EDITOR -> stringResource(R.string.gov_workspace_editor_title)
        GovernanceTab.PUBLISHER -> stringResource(R.string.gov_workspace_publisher_title)
        GovernanceTab.ARTIST -> stringResource(R.string.gov_title)
    }

    val screenContent: @Composable () -> Unit = {
        Box(
            modifier = modifier
                .fillMaxSize()
                .background(GrandSoniqBackground)
                .statusBarsPadding()
                .navigationBarsPadding()
                .imePadding()
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (isDedicatedWorkspace) {
                        IconButton(onClick = { drawerScope.launch { roleDrawerState.open() } }) {
                            Column(
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                                horizontalAlignment = Alignment.Start
                            ) {
                                repeat(3) { idx ->
                                    Box(
                                        modifier = Modifier
                                            .width(if (idx == 1) 14.dp else 18.dp)
                                            .height(2.dp)
                                            .background(GrandSoniqTextPrimary, RoundedCornerShape(1.dp))
                                    )
                                }
                            }
                        }
                    } else {
                        IconButton(onClick = onBack) {
                            Icon(
                                imageVector = GrandSoniqIcons.Back,
                                contentDescription = stringResource(R.string.common_back),
                                tint = GrandSoniqTextPrimary
                            )
                        }
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = workspaceTitle,
                            color = GrandSoniqTextPrimary,
                            fontSize = 19.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (isDedicatedWorkspace && user != null) {
                            Text(
                                text = user.displayName.ifBlank { user.email },
                                color = GrandSoniqTextMuted,
                                fontSize = 11.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    if (isDedicatedWorkspace) {
                        Box {
                            IconButton(onClick = onOpenNotifications) {
                                Icon(
                                    imageVector = if (unreadNotificationCount > 0) GrandSoniqIcons.NotificationsActive else GrandSoniqIcons.Notifications,
                                    contentDescription = stringResource(R.string.drawer_notifications),
                                    tint = GrandSoniqTextPrimary
                                )
                            }
                            if (unreadNotificationCount > 0) {
                                Box(
                                    modifier = Modifier
                                        .align(Alignment.TopEnd)
                                        .padding(top = 8.dp, end = 8.dp)
                                        .size(8.dp)
                                        .background(GrandSoniqAccent, CircleShape)
                                )
                            }
                        }
                    }
                    IconButton(onClick = onRefresh) {
                        Icon(
                            imageVector = GrandSoniqIcons.Refresh,
                            contentDescription = stringResource(R.string.gov_refresh),
                            tint = GrandSoniqAccent
                        )
                    }
                    if (isDedicatedWorkspace) {
                        IconButton(onClick = onOpenProfile) {
                            Icon(
                                imageVector = GrandSoniqIcons.Person,
                                contentDescription = stringResource(R.string.drawer_account_title),
                                tint = GrandSoniqTextPrimary
                            )
                        }
                    }
                }

                if (isBusy) {
                    LinearProgressIndicator(
                        color = GrandSoniqAccent,
                        trackColor = GrandSoniqElevated,
                        modifier = Modifier.fillMaxWidth()
                    )
                } else {
                    HorizontalDivider(color = GrandSoniqDivider)
                }

                if (isDedicatedWorkspace) {
                    FlowRow(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        when (selectedTab) {
                            GovernanceTab.ADMIN -> AdminSubSection.entries.forEach { item ->
                                GovernanceChip(
                                    label = stringResource(item.labelRes),
                                    selected = adminSection == item,
                                    onClick = { onSelectAdminSection(item) }
                                )
                            }
                            GovernanceTab.EDITOR -> EditorSubSection.entries.forEach { item ->
                                GovernanceChip(
                                    label = stringResource(item.labelRes),
                                    selected = editorSection == item,
                                    onClick = { onSelectEditorSection(item) }
                                )
                            }
                            GovernanceTab.PUBLISHER -> PublisherSubSection.entries.forEach { item ->
                                GovernanceChip(
                                    label = stringResource(item.labelRes),
                                    selected = publisherSection == item,
                                    onClick = { onSelectPublisherSection(item) }
                                )
                            }
                            GovernanceTab.ARTIST -> Unit
                        }
                    }
                } else if (availableTabs.size > 1) {
                    FlowRow(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        availableTabs.forEach { tab ->
                            GovernanceChip(
                                label = stringResource(tab.labelRes),
                                selected = selectedTab == tab,
                                onClick = { onSelectTab(tab) }
                            )
                        }
                    }
                } else {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        roles.forEach { role ->
                            StatusBadge(label = stringResource(role.displayNameRes), isPositive = true)
                        }
                    }
                }

                LazyColumn(
                    state = bodyListState,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    item { bodyContent() }
                    item { Spacer(Modifier.height(48.dp)) }
                }
            }
            GrandSoniqSnackbarHost(
                hostState = snackbarHostState,
                showIcon = true,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(horizontal = 16.dp, vertical = 12.dp)
            )
        }
    }

    if (!isDedicatedWorkspace) {
        screenContent()
        return
    }

    BackHandler(enabled = roleDrawerState.isOpen) {
        drawerScope.launch { roleDrawerState.close() }
    }

    ModalNavigationDrawer(
        drawerState = roleDrawerState,
        gesturesEnabled = roleDrawerState.isOpen,
        drawerContent = {
            RoleWorkspaceSidebarSheet(
                user = user,
                workspaceTitle = workspaceTitle,
                availableTabs = availableTabs,
                selectedTab = selectedTab,
                adminSection = adminSection,
                editorSection = editorSection,
                publisherSection = publisherSection,
                unreadNotificationCount = unreadNotificationCount,
                onClose = {
                    drawerScope.launch { roleDrawerState.close() }
                },
                onGoHome = {
                    drawerScope.launch { roleDrawerState.close() }
                    onGoHome()
                },
                onSelectTab = { tab ->
                    onSelectTab(tab)
                },
                onSelectAdminSection = {
                    onSelectAdminSection(it)
                    drawerScope.launch { roleDrawerState.close() }
                },
                onSelectEditorSection = {
                    onSelectEditorSection(it)
                    drawerScope.launch { roleDrawerState.close() }
                },
                onSelectPublisherSection = {
                    onSelectPublisherSection(it)
                    drawerScope.launch { roleDrawerState.close() }
                },
                onOpenNotifications = {
                    drawerScope.launch { roleDrawerState.close() }
                    onOpenNotifications()
                },
                onOpenSettings = {
                    drawerScope.launch { roleDrawerState.close() }
                    onOpenSettings()
                },
                onSignOut = {
                    drawerScope.launch { roleDrawerState.close() }
                    onSignOut()
                }
            )
        },
        content = screenContent
    )
}

@Composable
private fun RoleWorkspaceSidebarSheet(
    user: User?,
    workspaceTitle: String,
    availableTabs: List<GovernanceTab>,
    selectedTab: GovernanceTab,
    adminSection: AdminSubSection,
    editorSection: EditorSubSection,
    publisherSection: PublisherSubSection,
    unreadNotificationCount: Int,
    onClose: () -> Unit,
    onGoHome: () -> Unit,
    onSelectTab: (GovernanceTab) -> Unit,
    onSelectAdminSection: (AdminSubSection) -> Unit,
    onSelectEditorSection: (EditorSubSection) -> Unit,
    onSelectPublisherSection: (PublisherSubSection) -> Unit,
    onOpenNotifications: () -> Unit,
    onOpenSettings: () -> Unit,
    onSignOut: () -> Unit
) {
    ModalDrawerSheet(
        drawerContainerColor = GrandSoniqPanel,
        drawerContentColor = GrandSoniqTextPrimary,
        modifier = Modifier.width(292.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(4.dp)
            ) {
                when (selectedTab) {
                    GovernanceTab.ARTIST -> ntu.ntth.grandsoniq.core.ui.ArtistInitialAvatar(
                        name = user?.displayName?.ifBlank { workspaceTitle }.orEmpty(),
                        avatarUrl = user?.effectiveAvatarUrl.orEmpty(),
                        size = 44.dp
                    )
                    GovernanceTab.PUBLISHER -> ntu.ntth.grandsoniq.core.ui.PublisherAvatar(
                        name = user?.displayName?.ifBlank { workspaceTitle }.orEmpty(),
                        logoUrl = user?.effectiveAvatarUrl.orEmpty(),
                        size = 44.dp
                    )
                    else -> GrandSoniqArtwork(
                        url = user?.effectiveAvatarUrl.orEmpty(),
                        modifier = Modifier.size(44.dp),
                        shape = CircleShape,
                        fallbackIcon = GrandSoniqIcons.ManageAccounts
                    )
                }
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = workspaceTitle,
                        color = GrandSoniqTextPrimary,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = user?.displayName?.ifBlank { user.email }.orEmpty(),
                        color = GrandSoniqTextMuted,
                        fontSize = 11.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                IconButton(onClick = onClose, modifier = Modifier.size(32.dp)) {
                    Icon(
                        imageVector = GrandSoniqIcons.Close,
                        contentDescription = stringResource(R.string.common_close),
                        tint = GrandSoniqTextMuted,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }

            if (availableTabs.size > 1) {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(availableTabs) { tab ->
                        GovernanceChip(
                            label = stringResource(tab.labelRes),
                            selected = selectedTab == tab,
                            onClick = { onSelectTab(tab) }
                        )
                    }
                }
            }

            HorizontalDivider(color = GrandSoniqDivider)

            LazyColumn(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                when (selectedTab) {
                    GovernanceTab.ADMIN -> items(AdminSubSection.entries) { item ->
                        GovernanceSidebarSectionRow(
                            label = stringResource(item.labelRes),
                            selected = adminSection == item,
                            onClick = { onSelectAdminSection(item) }
                        )
                    }
                    GovernanceTab.EDITOR -> items(EditorSubSection.entries) { item ->
                        GovernanceSidebarSectionRow(
                            label = stringResource(item.labelRes),
                            selected = editorSection == item,
                            onClick = { onSelectEditorSection(item) }
                        )
                    }
                    GovernanceTab.PUBLISHER -> items(PublisherSubSection.entries) { item ->
                        GovernanceSidebarSectionRow(
                            label = stringResource(item.labelRes),
                            selected = publisherSection == item,
                            onClick = { onSelectPublisherSection(item) }
                        )
                    }
                    GovernanceTab.ARTIST -> item(key = "sidebar_artist_studio") {
                        GovernanceSidebarSectionRow(
                            label = stringResource(R.string.gov_tab_artist),
                            selected = true,
                            onClick = onClose
                        )
                    }
                }
            }

            HorizontalDivider(color = GrandSoniqDivider)
            if (selectedTab != GovernanceTab.ADMIN) {
                GovernanceSidebarSectionRow(
                    label = stringResource(R.string.gov_sidebar_home),
                    selected = false,
                    icon = GrandSoniqIcons.Home,
                    onClick = onGoHome
                )
            }
            GovernanceSidebarSectionRow(
                label = stringResource(R.string.drawer_notifications),
                selected = false,
                icon = GrandSoniqIcons.Notifications,
                badgeCount = unreadNotificationCount,
                onClick = onOpenNotifications
            )
            GovernanceSidebarSectionRow(
                label = stringResource(R.string.settings_title),
                selected = false,
                icon = GrandSoniqIcons.Settings,
                onClick = onOpenSettings
            )
            Spacer(Modifier.height(2.dp))
            GovernanceSidebarLogoutButton(onClick = onSignOut)
        }
    }
}

@Preview(showBackground = true, backgroundColor = 0xFF111514, widthDp = 412, heightDp = 892, name = "Governance Screen Shell")
@Composable
private fun GovernanceScreenScaffoldPreview() {
    val previewUser = User(
        uid = "artist_001",
        email = "artist@grandsoniq.com",
        adminRoles = listOf(AdminRole.ARTIST, AdminRole.EDITOR),
        managedArtistIds = listOf("a1"),
        accountStatus = "active"
    )
    GrandSoniqTheme(darkTheme = true, dynamicColor = false) {
        GovernanceScreenScaffold(
            user = previewUser,
            availableTabs = listOf(GovernanceTab.ARTIST, GovernanceTab.EDITOR),
            selectedTab = GovernanceTab.ARTIST,
            roles = previewUser.adminRoles,
            isBusy = false,
            snackbarHostState = remember { SnackbarHostState() },
            onBack = {},
            onRefresh = {},
            onSelectTab = {}
        ) {
            ArtistGovernanceSection(
                user = previewUser,
                summaries = listOf(
                    ArtistAnalyticsSummary(
                        artistId = "a1",
                        artistName = "Sơn Tùng M-TP",
                        bio = "Ca sĩ / Nhạc sĩ V-Pop",
                        isVerified = true,
                        totalSongs = 12,
                        approvedSongs = 10,
                        pendingSongs = 2,
                        totalAlbums = 3,
                        totalSongPlays = 1_250_000L
                    )
                ),
                submissions = listOf(
                    CatalogSubmission(
                        id = "s1",
                        type = "song",
                        title = "Chúng Ta Của Tương Lai",
                        artistName = "Sơn Tùng M-TP",
                        moderationStatus = ModerationStatus.PENDING
                    )
                ),
                catalogOptions = previewCatalogSample,
                onUploadImage = { _, _ -> Result.success("") },
                onUploadAudio = { Result.success(UploadedAudioMedia("", 210_000L, "demo.mp3")) },
                onUpdateProfile = { _, _, _, _, _ -> },
                onSubmitSong = { _, _, _, _, _, _, _, _, _, _, _ -> },
                onUpdateSong = { _, _, _, _, _, _, _, _, _, _ -> },
                onSubmitAlbum = { _, _, _, _ -> }
            )
        }
    }
}

/**
 * Wrapper dialog tương thích ngược khi cần mở dưới dạng modal.
 */
@Composable
fun GovernanceConsoleDialog(
    user: User?,
    tierConfig: TierQuotaConfig,
    governanceService: AdminGovernanceService,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = GrandSoniqPanel,
        titleContentColor = GrandSoniqTextPrimary,
        textContentColor = GrandSoniqTextPrimary,
        text = {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 560.dp)
            ) {
                GovernanceScreen(
                    user = user,
                    tierConfig = tierConfig,
                    governanceService = governanceService,
                    onBack = onDismiss
                )
            }
        },
        confirmButton = {}
    )
}

private const val ARTIST_CHART_PREFS_NAME = "artist_chart_snapshots"
private const val ARTIST_CHART_KEY_PREFIX = "artist_"

private fun readChartSnapshot(rawJson: String?): Map<String, Int> {
    if (rawJson.isNullOrBlank()) return emptyMap()
    return runCatching {
        val obj = JSONObject(rawJson)
        val result = mutableMapOf<String, Int>()
        val keys = obj.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            val rank = obj.optInt(key, 0)
            if (rank > 0) result[key] = rank
        }
        result
    }.getOrDefault(emptyMap())
}

private fun writeChartSnapshot(ranks: Map<String, Int>): String {
    val obj = JSONObject()
    ranks.forEach { (songId, rank) ->
        if (songId.isNotBlank() && rank > 0) {
            obj.put(songId, rank)
        }
    }
    return obj.toString()
}
