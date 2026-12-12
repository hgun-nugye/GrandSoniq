package ntu.ntth.grandsoniq.feature.auth.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.CalendarToday
import androidx.compose.material.icons.automirrored.outlined.ReceiptLong
import androidx.compose.material.icons.outlined.WorkspacePremium
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.text.NumberFormat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import ntu.ntth.grandsoniq.R
import ntu.ntth.grandsoniq.core.auth.AccountAccessSummary
import ntu.ntth.grandsoniq.core.ui.SkeletonBox
import ntu.ntth.grandsoniq.core.ui.rememberShimmerProgress
import ntu.ntth.grandsoniq.feature.auth.data.PaidPayment
import ntu.ntth.grandsoniq.feature.auth.data.PaymentError
import ntu.ntth.grandsoniq.feature.auth.data.PaymentOrigin
import ntu.ntth.grandsoniq.feature.auth.viewmodel.PaymentHistoryState
import ntu.ntth.grandsoniq.feature.auth.viewmodel.PaymentStep
import ntu.ntth.grandsoniq.feature.auth.viewmodel.SubscriptionPaymentState
import ntu.ntth.grandsoniq.feature.auth.viewmodel.SubscriptionViewModel
import ntu.ntth.grandsoniq.ui.theme.GrandSoniqAccent
import ntu.ntth.grandsoniq.ui.theme.GrandSoniqBackground
import ntu.ntth.grandsoniq.ui.theme.GrandSoniqError
import ntu.ntth.grandsoniq.ui.theme.GrandSoniqOnAccent
import ntu.ntth.grandsoniq.ui.theme.GrandSoniqPanel
import ntu.ntth.grandsoniq.ui.theme.GrandSoniqTextMuted
import ntu.ntth.grandsoniq.ui.theme.GrandSoniqTextPrimary

private val ScreenGutter = 20.dp
private val HeroShape = RoundedCornerShape(32.dp)
private val SurfaceShape = RoundedCornerShape(22.dp)
private val TransactionIconShape = RoundedCornerShape(14.dp)
private val HeroOlive = Color(0xFF1F2C1D)
private val HeroForest = Color(0xFF141B17)
private val HeroDeepGreen = Color(0xFF0E1311)
private val ExpiredHeroStart = Color(0xFF262B2A)
private val ExpiredHeroEnd = Color(0xFF171B1A)
private val TransactionGreen = Color(0xFF2FBF71)
private val HeroSecondaryText = lerp(GrandSoniqTextMuted, GrandSoniqTextPrimary, .5f)
private val ExpiringAccent = Color(0xFFFFB02E)
private const val EXPIRING_SOON_DAYS = 3L

@Composable
internal fun PremiumManagementScreen(
    accountId: String?,
    onBack: () -> Unit,
    onSignIn: () -> Unit,
    isOnline: Boolean,
    paymentReturnRequest: Long? = null,
    onPaymentReturnHandled: (Long) -> Unit = {},
    onOpenOrderOrigin: (PaymentOrigin) -> Unit,
    viewModel: SubscriptionViewModel = hiltViewModel()
) {
    val flow = rememberPremiumPaymentFlow(
        accountId, PaymentOrigin.MANAGEMENT, paymentReturnRequest, onPaymentReturnHandled, onOpenOrderOrigin, viewModel
    )
    val summary by viewModel.accessSummary.collectAsStateWithLifecycle()
    val history by viewModel.paymentHistory.collectAsStateWithLifecycle()
    var historyRetry by remember(accountId) { mutableIntStateOf(0) }

    LaunchedEffect(accountId, historyRetry) {
        accountId?.let { viewModel.loadPaymentHistory(it) }
    }
    LaunchedEffect(accountId, flow.payment.activatedByPayment) {
        if (flow.payment.activatedByPayment) accountId?.let { viewModel.loadPaymentHistory(it) }
    }

    PremiumManagementContent(
        summary = summary,
        history = history.takeIf { it.uid == accountId } ?: PaymentHistoryState(),
        payment = flow.payment,
        signedIn = accountId != null,
        isOnline = isOnline,
        onBack = onBack,
        onSignIn = onSignIn,
        onCreatePayment = flow.onCreatePayment,
        onCheckPayment = flow.onCheckPayment,
        onRetryHistory = { historyRetry++ }
    )
}

@Composable
internal fun PremiumManagementContent(
    summary: AccountAccessSummary,
    history: PaymentHistoryState,
    payment: SubscriptionPaymentState,
    signedIn: Boolean,
    isOnline: Boolean,
    onBack: () -> Unit,
    onSignIn: () -> Unit,
    onCreatePayment: () -> Unit,
    onCheckPayment: () -> Unit,
    onRetryHistory: () -> Unit
) {
    val now = System.currentTimeMillis()
    val locale = LocalConfiguration.current.locales[0] ?: Locale.getDefault()
    val term = premiumTermStatus(summary.effectiveTier, summary.premiumUntil, now)
    val expiryDate = remember(summary.premiumUntil, locale) { premiumDate(summary.premiumUntil, locale) }
    val newExpiryDate = premiumDate(renewedPremiumUntil(summary.premiumUntil, now), locale)

    Box(Modifier.fillMaxSize()) {
        Scaffold(
            containerColor = Color.Transparent,
            topBar = { PremiumManagementTopBar(onBack) },
            bottomBar = {
                PremiumManagementActions(
                    active = term.isActive,
                    payment = payment,
                    signedIn = signedIn,
                    isOnline = isOnline,
                    onSignIn = onSignIn,
                    onCreatePayment = onCreatePayment,
                    onCheckPayment = onCheckPayment
                )
            }
        ) { padding ->
            LazyColumn(
                modifier = Modifier.fillMaxSize().padding(padding),
                contentPadding = PaddingValues(start = ScreenGutter, end = ScreenGutter, top = 8.dp, bottom = 20.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                item {
                    Column {
                        PremiumStatusHero(term, expiryDate)
                        Text(
                            text = if (term.isActive) {
                                stringResource(R.string.premium_management_note, expiryDate)
                            } else {
                                stringResource(R.string.premium_management_expired_note)
                            },
                            modifier = Modifier.padding(start = 4.dp, end = 4.dp, top = 14.dp),
                            color = GrandSoniqTextMuted,
                            fontSize = 13.sp,
                            lineHeight = 19.sp
                        )
                        RenewalDateCard(term.isActive, newExpiryDate, Modifier.padding(top = 16.dp))
                        Text(
                            text = stringResource(R.string.premium_management_history),
                            modifier = Modifier.padding(top = 24.dp, bottom = 2.dp).semantics { heading() },
                            color = GrandSoniqTextPrimary,
                            style = MaterialTheme.typography.titleLarge.copy(fontSize = 20.sp),
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
                when {
                    !signedIn -> item {
                        HistoryNotice(
                            stringResource(R.string.premium_payment_sign_in_again),
                            stringResource(R.string.premium_payment_reauthenticate),
                            onSignIn
                        )
                    }
                    history.isLoading || !history.loaded -> item { PaymentHistorySkeleton() }
                    history.error != null -> item {
                        val needsSignIn = history.error == PaymentError.SESSION
                        HistoryNotice(
                            stringResource(
                                if (needsSignIn) R.string.premium_payment_sign_in_again
                                else R.string.premium_management_history_error
                            ),
                            stringResource(
                                if (needsSignIn) R.string.premium_payment_reauthenticate
                                else R.string.premium_management_history_retry
                            ),
                            if (needsSignIn) onSignIn else onRetryHistory
                        )
                    }
                    history.orders.isEmpty() -> item {
                        HistoryNotice(stringResource(R.string.premium_management_history_empty))
                    }
                    else -> items(history.orders, key = PaidPayment::orderId) { PaymentHistoryRow(it) }
                }
            }
        }
    }
}

@Composable
private fun PremiumManagementTopBar(onBack: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = ScreenGutter, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        IconButton(onClick = onBack, modifier = Modifier.size(48.dp)) {
            Box(
                Modifier.size(44.dp).background(GrandSoniqTextPrimary.copy(alpha = .10f), CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    Icons.AutoMirrored.Filled.ArrowBack,
                    stringResource(R.string.premium_back),
                    modifier = Modifier.size(24.dp),
                    tint = GrandSoniqTextPrimary
                )
            }
        }
        Text(
            stringResource(R.string.premium_management_title),
            modifier = Modifier.semantics { heading() },
            style = MaterialTheme.typography.headlineSmall,
            color = GrandSoniqTextPrimary,
            fontWeight = FontWeight.Bold
        )
    }
}

@Composable
private fun PremiumStatusHero(term: PremiumTermStatus, expiryDate: String) {
    val days = term.daysRemaining
    val expiring = term.isActive && days != null && days <= EXPIRING_SOON_DAYS
    val accent = if (expiring) ExpiringAccent else GrandSoniqAccent
    val expiredText = stringResource(R.string.premium_management_expired)
    val label = when {
        !term.isActive -> expiredText
        expiring -> stringResource(R.string.premium_management_expiring)
        else -> stringResource(R.string.premium_management_active)
    }
    val pillBackground = if (term.isActive) {
        accent
    } else {
        GrandSoniqError.copy(alpha = .18f).compositeOver(GrandSoniqBackground)
    }
    val shadowColor = GrandSoniqAccent.copy(alpha = .10f)
    val borderColor = if (term.isActive) accent.copy(alpha = .22f) else GrandSoniqTextPrimary.copy(alpha = .10f)
    val logo = painterResource(R.drawable.logo_splash_icon)

    Column(
        modifier = Modifier.fillMaxWidth()
            .shadow(if (term.isActive) 16.dp else 0.dp, HeroShape, ambientColor = shadowColor, spotColor = shadowColor)
            .clip(HeroShape)
            .premiumHeroBackground(term.isActive, accent, logo)
            .border(1.dp, borderColor, HeroShape)
            .heightIn(min = 250.dp)
            .padding(22.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp, Alignment.CenterVertically)
    ) {
        PremiumHeroHeading(label, pillBackground, if (term.isActive) GrandSoniqOnAccent else GrandSoniqError)
        when {
            !term.isActive -> Text(
                expiredText,
                color = GrandSoniqTextPrimary,
                style = MaterialTheme.typography.displaySmall,
                fontWeight = FontWeight.Bold
            )
            days == null -> Text(
                stringResource(R.string.premium_management_days_unknown),
                color = GrandSoniqTextPrimary,
                style = MaterialTheme.typography.titleMedium
            )
            else -> Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    stringResource(R.string.premium_management_day_number, days),
                    modifier = Modifier.alignByBaseline(),
                    color = accent,
                    fontSize = 76.sp,
                    lineHeight = 65.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    softWrap = false
                )
                Text(
                    stringResource(
                        if (days == 0L) R.string.premium_management_expires_today
                        else R.string.premium_management_days_caption
                    ),
                    modifier = Modifier.alignByBaseline().weight(1f, fill = false).padding(bottom = 4.dp),
                    color = GrandSoniqTextPrimary,
                    fontSize = 18.sp,
                    lineHeight = 22.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(8.dp), horizontalAlignment = Alignment.End) {
            PremiumTermProgress(if (term.isActive) days else 0L, accent)
            Text(
                stringResource(R.string.premium_management_expiry, expiryDate),
                color = HeroSecondaryText,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold
            )
        }
    }
}

@Composable
private fun PremiumHeroHeading(status: String, background: Color, foreground: Color) {
    val title = stringResource(R.string.premium_brand)
    val titleStyle = MaterialTheme.typography.titleLarge.copy(fontSize = 20.sp, fontWeight = FontWeight.Bold)
    val labelStyle = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold)
    val measurer = rememberTextMeasurer()

    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val titleWidth = measurer.measure(title, style = titleStyle, softWrap = false, maxLines = 1).size.width
        val labelWidth = measurer.measure(status, style = labelStyle, softWrap = false, maxLines = 1).size.width
        val stack = with(LocalDensity.current) {
            titleWidth + labelWidth + (24 + 8 + 12 + 24).dp.toPx() > maxWidth.toPx()
        }
        val titleRow: @Composable (Modifier) -> Unit = { modifier ->
            Row(
                modifier,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Outlined.WorkspacePremium, null, Modifier.size(24.dp), tint = GrandSoniqAccent)
                Text(
                    title,
                    style = titleStyle,
                    color = GrandSoniqTextPrimary,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        if (stack) {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                PremiumPill(status, background, foreground, Modifier.align(Alignment.End))
                titleRow(Modifier)
            }
        } else {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                titleRow(Modifier.weight(1f, fill = false).padding(end = 12.dp))
                PremiumPill(status, background, foreground, Modifier.wrapContentWidth(Alignment.End))
            }
        }
    }
}

@Composable
private fun PremiumTermProgress(days: Long?, accent: Color) {
    val fraction = ((days ?: 0L).toFloat() / PREMIUM_DURATION_DAYS).coerceIn(0f, 1f)
    val description = days?.let { stringResource(R.string.premium_management_progress, it, PREMIUM_DURATION_DAYS) }
    Box(
        Modifier.fillMaxWidth().height(8.dp).clip(CircleShape)
            .background(GrandSoniqTextPrimary.copy(alpha = .16f))
            .semantics { if (description != null) contentDescription = description }
    ) {
        if (fraction > 0f) {
            Box(Modifier.fillMaxWidth(fraction).height(8.dp).background(accent, CircleShape))
        }
    }
}

@Composable
private fun RenewalDateCard(active: Boolean, date: String, modifier: Modifier = Modifier) {
    Row(
        modifier.premiumSurface().padding(horizontal = 16.dp, vertical = 14.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier.size(40.dp).background(GrandSoniqAccent.copy(alpha = .16f), CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Icon(Icons.Outlined.CalendarToday, null, Modifier.size(22.dp), tint = GrandSoniqAccent)
        }
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                stringResource(if (active) R.string.premium_management_new_expiry else R.string.premium_management_restart_expiry),
                color = GrandSoniqTextMuted,
                fontSize = 13.sp
            )
            Text(date, color = GrandSoniqTextPrimary, fontSize = 16.sp, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun PaymentHistoryRow(order: PaidPayment) {
    val locale = LocalConfiguration.current.locales[0] ?: Locale.getDefault()
    val date = remember(order.paidAt, locale) { premiumDate(order.paidAt, locale) }
    val amount = remember(order.amount, locale) { NumberFormat.getIntegerInstance(locale).format(order.amount) }
    val transaction = remember(order.vnpTransactionNo) {
        order.vnpTransactionNo?.let { number ->
            number.takeIf { it.length <= 12 } ?: "${number.take(6)}…${number.takeLast(4)}"
        } ?: "—"
    }
    val receiptBrush = remember { Brush.linearGradient(listOf(GrandSoniqAccent, TransactionGreen)) }

    Row(
        Modifier.premiumSurface().padding(horizontal = 16.dp, vertical = 14.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier.size(44.dp).background(receiptBrush, TransactionIconShape),
            contentAlignment = Alignment.Center
        ) {
            Icon(Icons.AutoMirrored.Outlined.ReceiptLong, null, Modifier.size(22.dp), tint = GrandSoniqOnAccent)
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(
                    date,
                    modifier = Modifier.weight(1f).alignByBaseline().padding(end = 8.dp),
                    color = GrandSoniqTextPrimary,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    stringResource(R.string.premium_management_amount, amount),
                    modifier = Modifier.alignByBaseline(),
                    color = GrandSoniqAccent,
                    style = MaterialTheme.typography.bodyLarge.copy(fontFeatureSettings = "tnum"),
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    softWrap = false
                )
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(
                    stringResource(R.string.premium_management_transaction, transaction),
                    modifier = Modifier.weight(1f).alignByBaseline().padding(end = 8.dp),
                    color = GrandSoniqTextMuted,
                    fontSize = 13.sp,
                    letterSpacing = 0.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Row(
                    Modifier.alignByBaseline(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(Modifier.size(7.dp).background(GrandSoniqAccent, CircleShape))
                    Text(
                        stringResource(R.string.premium_management_paid),
                        color = GrandSoniqAccent,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        softWrap = false
                    )
                }
            }
        }
    }
}

@Composable
private fun HistoryNotice(message: String, action: String? = null, onAction: () -> Unit = {}) {
    Column(
        Modifier.premiumSurface().padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Text(message, color = GrandSoniqTextMuted, style = MaterialTheme.typography.bodyMedium)
        if (action != null) {
            TextButton(onClick = onAction, colors = ButtonDefaults.textButtonColors(contentColor = GrandSoniqAccent)) {
                Text(action)
            }
        }
    }
}

@Composable
private fun PaymentHistorySkeleton() {
    val shimmer = rememberShimmerProgress()
    val label = stringResource(R.string.premium_management_history_loading)
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        repeat(2) { index ->
            Row(
                Modifier.premiumSurface()
                    .semantics { if (index == 0) contentDescription = label }
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                SkeletonBox(Modifier.size(44.dp), TransactionIconShape, shimmer)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        SkeletonBox(Modifier.fillMaxWidth(.42f).height(13.dp), shimmerProgress = shimmer)
                        SkeletonBox(Modifier.size(width = 52.dp, height = 13.dp), shimmerProgress = shimmer)
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        SkeletonBox(Modifier.fillMaxWidth(.51f).height(10.dp), shimmerProgress = shimmer)
                        SkeletonBox(Modifier.size(width = 58.dp, height = 10.dp), shimmerProgress = shimmer)
                    }
                }
            }
        }
    }
}

@Composable
private fun PremiumPill(
    label: String,
    background: Color,
    foreground: Color,
    modifier: Modifier = Modifier
) {
    Box(
        modifier.heightIn(min = 28.dp)
            .background(background, CircleShape)
            .padding(horizontal = 12.dp, vertical = 2.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            label,
            style = MaterialTheme.typography.labelMedium,
            color = foreground,
            fontWeight = FontWeight.Bold,
            fontSize = 12.sp,
            lineHeight = 16.sp,
            maxLines = 1,
            softWrap = false
        )
    }
}

@Composable
private fun PremiumManagementActions(
    active: Boolean,
    payment: SubscriptionPaymentState,
    signedIn: Boolean,
    isOnline: Boolean,
    onSignIn: () -> Unit,
    onCreatePayment: () -> Unit,
    onCheckPayment: () -> Unit
) {
    val paymentLoading = payment.step == PaymentStep.CREATING || payment.step == PaymentStep.CHECKING
    val requiresSignIn = !signedIn || payment.step == PaymentStep.SIGN_IN
    val enabled = !paymentLoading && (isOnline || requiresSignIn)
    val locale = LocalConfiguration.current.locales[0] ?: Locale.getDefault()
    val activationExpiry = remember(payment.activatedUntilMs, locale) {
        payment.activatedUntilMs?.let { premiumDate(it, locale) }
    }
    val message = when {
        !payment.activatedByPayment -> paymentMessage(payment.step)?.let { stringResource(it) }
        activationExpiry != null -> stringResource(R.string.premium_management_renewed_until, activationExpiry)
        else -> stringResource(R.string.premium_management_renewed)
    }

    Column(
        Modifier.fillMaxWidth().background(GrandSoniqBackground)
            .padding(start = ScreenGutter, top = 10.dp, end = ScreenGutter, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        if (message != null) {
            Text(message, color = GrandSoniqTextMuted, style = MaterialTheme.typography.bodyMedium)
        }
        if (!isOnline && !requiresSignIn) {
            Text(
                stringResource(R.string.premium_management_payment_offline),
                color = GrandSoniqTextMuted,
                style = MaterialTheme.typography.bodyMedium
            )
        }
        Button(
            onClick = when {
                requiresSignIn -> onSignIn
                payment.order != null -> onCheckPayment
                else -> onCreatePayment
            },
            enabled = enabled,
            modifier = Modifier.fillMaxWidth().heightIn(min = 60.dp).shadow(
                elevation = if (enabled) 12.dp else 0.dp,
                shape = CircleShape,
                ambientColor = GrandSoniqAccent.copy(alpha = .22f),
                spotColor = GrandSoniqAccent.copy(alpha = .22f)
            ),
            shape = CircleShape,
            colors = ButtonDefaults.buttonColors(
                containerColor = GrandSoniqAccent,
                contentColor = GrandSoniqOnAccent,
                disabledContainerColor = GrandSoniqAccent.copy(alpha = .40f),
                disabledContentColor = GrandSoniqOnAccent
            )
        ) {
            if (paymentLoading) {
                CircularProgressIndicator(
                    Modifier.padding(end = 9.dp).size(19.dp),
                    strokeWidth = 2.dp,
                    color = GrandSoniqOnAccent
                )
            }
            Text(
                stringResource(paymentButtonLabel(active, payment.step, payment.order != null, signedIn)),
                fontWeight = FontWeight.Bold,
                fontSize = 17.sp
            )
        }
        if (payment.canRetryOrder && !paymentLoading && payment.step != PaymentStep.SIGN_IN) {
            OutlinedButton(
                onClick = onCreatePayment,
                enabled = isOnline,
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                shape = CircleShape,
                colors = ButtonDefaults.outlinedButtonColors(
                    contentColor = GrandSoniqTextPrimary,
                    disabledContentColor = GrandSoniqTextMuted
                )
            ) {
                Text(stringResource(R.string.premium_payment_retry))
            }
        }
    }
}

private fun Modifier.premiumSurface(): Modifier = fillMaxWidth()
    .background(GrandSoniqPanel, SurfaceShape)
    .border(1.dp, GrandSoniqTextPrimary.copy(alpha = .07f), SurfaceShape)

@Composable
internal fun Modifier.premiumManagementBackdrop(): Modifier {
    val windowWidth = LocalWindowInfo.current.containerSize.width
    val density = LocalDensity.current
    val glow = remember(windowWidth, density) {
        with(density) {
            Brush.radialGradient(
                colors = listOf(GrandSoniqAccent.copy(alpha = .13f), Color.Transparent),
                center = Offset(windowWidth * .46f, 90.dp.toPx()),
                radius = 250.dp.toPx()
            )
        }
    }
    return background(GrandSoniqBackground).drawBehind { drawRect(glow) }
}

private fun Modifier.premiumHeroBackground(active: Boolean, accent: Color, logo: Painter): Modifier = drawWithCache {
    val end = Offset(size.width, size.height)
    val base = if (active) {
        Brush.linearGradient(0f to HeroOlive, .60f to HeroForest, 1f to HeroDeepGreen, end = end)
    } else {
        Brush.linearGradient(listOf(ExpiredHeroStart, ExpiredHeroEnd), end = end)
    }
    val glow = if (active) {
        Brush.radialGradient(
            0f to GrandSoniqAccent.copy(alpha = .30f),
            .7f to Color.Transparent,
            center = Offset(size.width * .92f, 0f),
            radius = 110.dp.toPx()
        )
    } else null
    // The mark fills about 60% of the splash vector's viewport.
    val logoSide = 250.dp.toPx()
    val logoSize = Size(logoSide, logoSide)
    val logoLeft = size.width - 84.dp.toPx() - logoSide / 2
    val logoTop = 84.dp.toPx() - logoSide / 2
    val logoTint = ColorFilter.tint(if (active) accent else GrandSoniqTextPrimary)

    onDrawBehind {
        drawRect(base)
        if (glow != null) drawRect(glow)
        translate(logoLeft, logoTop) {
            with(logo) { draw(logoSize, alpha = if (active) .16f else .08f, colorFilter = logoTint) }
        }
    }
}

@Composable
private fun paymentButtonLabel(active: Boolean, step: PaymentStep, hasOrder: Boolean, signedIn: Boolean): Int = when {
    !signedIn -> R.string.premium_sign_in
    step == PaymentStep.SIGN_IN -> R.string.premium_payment_reauthenticate
    step == PaymentStep.CREATING -> R.string.premium_payment_creating
    step == PaymentStep.CHECKING -> R.string.premium_payment_checking
    hasOrder -> R.string.premium_payment_check_again
    step != PaymentStep.READY -> R.string.premium_payment_retry
    active -> R.string.premium_management_renew
    else -> R.string.premium_management_upgrade_again
}

private fun paymentMessage(step: PaymentStep): Int? = when (step) {
    PaymentStep.PENDING -> R.string.premium_payment_pending
    PaymentStep.UNFINISHED -> R.string.premium_payment_unfinished
    PaymentStep.SYNCING -> R.string.premium_payment_syncing
    PaymentStep.FAILED -> R.string.premium_payment_failed
    PaymentStep.NETWORK -> R.string.premium_payment_network_error
    PaymentStep.SIGN_IN -> R.string.premium_payment_sign_in_again
    PaymentStep.SYSTEM -> R.string.premium_payment_system_error
    PaymentStep.CANCELED -> R.string.premium_payment_canceled
    else -> null
}

private fun premiumDate(timestampMs: Long?, locale: Locale): String = timestampMs?.let {
    SimpleDateFormat("dd/MM/yyyy", locale).format(Date(it))
} ?: "—"
