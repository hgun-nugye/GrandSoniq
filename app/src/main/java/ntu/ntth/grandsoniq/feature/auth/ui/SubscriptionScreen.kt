package ntu.ntth.grandsoniq.feature.auth.ui

import android.graphics.BlurMaskFilter
import android.graphics.Canvas as AndroidCanvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import java.text.NumberFormat
import java.util.Locale
import ntu.ntth.grandsoniq.R
import ntu.ntth.grandsoniq.feature.auth.data.PaymentOrigin
import ntu.ntth.grandsoniq.feature.auth.viewmodel.PaymentStep
import ntu.ntth.grandsoniq.feature.auth.viewmodel.SubscriptionPaymentState
import ntu.ntth.grandsoniq.feature.auth.viewmodel.SubscriptionViewModel
import ntu.ntth.grandsoniq.ui.theme.GrandSoniqAccent
import ntu.ntth.grandsoniq.ui.theme.GrandSoniqBackground
import ntu.ntth.grandsoniq.ui.theme.GrandSoniqOnAccent
import ntu.ntth.grandsoniq.ui.theme.GrandSoniqPanel
import ntu.ntth.grandsoniq.ui.theme.GrandSoniqTextMuted
import ntu.ntth.grandsoniq.ui.theme.GrandSoniqTextPrimary

private val PremiumToolbarHeight = 56.dp
private val PremiumWaveHeight = 116.dp
private val PremiumWaveLine = Color(0xFFE8F47F)
private val PremiumWaveGlow = Color(0xFFB4D86B)
private val PremiumWaveSpill = Color(0xFF79AC45)

@Composable
internal fun SubscriptionScreen(
    accountId: String?,
    onBack: () -> Unit,
    onSignIn: () -> Unit,
    paymentReturnRequest: Long? = null,
    onPaymentReturnHandled: (Long) -> Unit = {},
    onOpenOrderOrigin: (PaymentOrigin) -> Unit,
    viewModel: SubscriptionViewModel = hiltViewModel()
) {
    val paymentFlow = rememberPremiumPaymentFlow(
        accountId, PaymentOrigin.UPGRADE, paymentReturnRequest, onPaymentReturnHandled, onOpenOrderOrigin, viewModel
    )
    SubscriptionContent(
        isPremium = paymentFlow.isPremium,
        onCreatePayment = paymentFlow.onCreatePayment,
        onBack = onBack,
        signedIn = accountId != null,
        onSignIn = onSignIn,
        state = paymentFlow.payment,
        onCheckPayment = paymentFlow.onCheckPayment
    )
}

@Composable
internal fun SubscriptionContent(
    isPremium: Boolean,
    onCreatePayment: () -> Unit,
    onBack: () -> Unit,
    signedIn: Boolean,
    onSignIn: () -> Unit,
    state: SubscriptionPaymentState = SubscriptionPaymentState(),
    onCheckPayment: () -> Unit = {}
) {
    val planScroll = rememberScrollState()
    val showActivationSuccess = isPremium && state.activatedByPayment
    val waveBackground = if (showActivationSuccess) Modifier else Modifier.premiumWaveBackground(planScroll)

    Column(Modifier.fillMaxSize().background(GrandSoniqBackground).then(waveBackground)) {
        if (!showActivationSuccess) {
            Box(Modifier.height(PremiumToolbarHeight).padding(start = 8.dp), contentAlignment = Alignment.BottomStart) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.premium_back), tint = GrandSoniqTextPrimary)
                }
            }
        }
        if (showActivationSuccess) {
            Column(
                Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(20.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Spacer(Modifier.height(72.dp))
                PremiumSuccessMark()
                Text(
                    stringResource(R.string.premium_activated),
                    style = MaterialTheme.typography.displaySmall,
                    color = GrandSoniqTextPrimary,
                    textAlign = TextAlign.Center,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    stringResource(R.string.premium_active_details), modifier = Modifier.padding(top = 16.dp),
                    style = MaterialTheme.typography.titleMedium,
                    color = GrandSoniqTextMuted,
                    textAlign = TextAlign.Center,
                    fontWeight = FontWeight.SemiBold
                )
            }
            Column(Modifier.padding(horizontal = 20.dp, vertical = 16.dp)) {
                PremiumButton(stringResource(R.string.premium_listen), onClick = onBack)
            }
        } else {
            Column(Modifier.weight(1f).verticalScroll(planScroll)) {
                Spacer(Modifier.height(PremiumWaveHeight))
                Column(Modifier.padding(horizontal = 20.dp)) {
                    Text(
                        stringResource(R.string.app_name),
                        style = MaterialTheme.typography.displayMedium,
                        color = GrandSoniqTextPrimary,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        stringResource(R.string.premium_brand),
                        style = MaterialTheme.typography.displayMedium,
                        color = GrandSoniqAccent,
                        fontWeight = FontWeight.Bold
                    )
                    val shape = RoundedCornerShape(14.dp)
                    Column(
                        Modifier.padding(top = 24.dp, bottom = 12.dp).fillMaxWidth()
                            .background(GrandSoniqPanel, shape).border(1.dp, GrandSoniqAccent, shape).padding(16.dp)
                    ) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(
                                selected = true, onClick = null,
                                colors = RadioButtonDefaults.colors(selectedColor = GrandSoniqAccent)
                            )
                            Text(
                                stringResource(R.string.premium_month), Modifier.weight(1f),
                                style = MaterialTheme.typography.titleLarge,
                                color = GrandSoniqTextPrimary, fontWeight = FontWeight.Bold
                            )
                            Text(
                                premiumPriceLabel(state.order?.amount),
                                style = MaterialTheme.typography.titleLarge,
                                color = GrandSoniqTextPrimary, fontWeight = FontWeight.Bold
                            )
                        }
                        HorizontalDivider(Modifier.padding(vertical = 14.dp), color = GrandSoniqTextMuted.copy(alpha = .3f))
                        Text(
                            stringResource(R.string.premium_plan_benefits),
                            style = MaterialTheme.typography.titleMedium,
                            color = GrandSoniqTextPrimary, fontWeight = FontWeight.Bold
                        )
                        Column(
                            Modifier.padding(top = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            PremiumBenefit(stringResource(R.string.premium_no_ads_benefit))
                            PremiumBenefit(stringResource(R.string.premium_offline_benefit))
                        }
                    }
                    Text(
                        stringResource(R.string.premium_no_charge),
                        Modifier.padding(bottom = 8.dp),
                        color = GrandSoniqTextMuted
                    )
                }
            }
            Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp)) {
                val notice = when (state.step) {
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
                if (notice != null) {
                    Text(
                        stringResource(notice),
                        Modifier.padding(bottom = 12.dp).semantics { liveRegion = LiveRegionMode.Polite },
                        color = GrandSoniqTextMuted
                    )
                }
                val button = when {
                    !signedIn -> R.string.premium_sign_in
                    state.step == PaymentStep.SIGN_IN -> R.string.premium_payment_reauthenticate
                    state.step == PaymentStep.CREATING -> R.string.premium_payment_creating
                    state.step == PaymentStep.CHECKING -> R.string.premium_payment_checking
                    state.order != null -> R.string.premium_payment_check_again
                    state.step != PaymentStep.READY -> R.string.premium_payment_retry
                    else -> R.string.premium_continue_payment
                }
                val loading = state.step == PaymentStep.CREATING || state.step == PaymentStep.CHECKING
                PremiumButton(
                    stringResource(button),
                    enabled = !loading,
                    loading = loading,
                    onClick = when {
                        !signedIn || state.step == PaymentStep.SIGN_IN -> onSignIn
                        state.order != null -> onCheckPayment
                        else -> onCreatePayment
                    }
                )
                if (signedIn && state.canRetryOrder && !loading && state.step != PaymentStep.SIGN_IN) {
                    OutlinedButton(
                        onClick = onCreatePayment,
                        modifier = Modifier.fillMaxWidth().padding(top = 8.dp).heightIn(min = 48.dp),
                        shape = RoundedCornerShape(16.dp)
                    ) {
                        Text(stringResource(R.string.premium_payment_retry), color = GrandSoniqTextPrimary)
                    }
                }
                TextButton(onClick = onBack, modifier = Modifier.align(Alignment.CenterHorizontally)) {
                    Text(
                        stringResource(R.string.premium_stay_free),
                        style = MaterialTheme.typography.titleMedium,
                        color = GrandSoniqTextMuted,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }
    }
}

@Composable
private fun premiumPriceLabel(amount: Long?): String {
    if (amount == null || amount <= 0) return stringResource(R.string.premium_price)
    val locale = LocalConfiguration.current.locales[0] ?: Locale.getDefault()
    val price = remember(amount, locale) { NumberFormat.getIntegerInstance(locale).format(amount) }
    return stringResource(R.string.premium_price_vnd, price)
}

@Composable
private fun PremiumButton(
    label: String,
    enabled: Boolean = true,
    loading: Boolean = false,
    onClick: () -> Unit
) {
    Button(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
        shape = RoundedCornerShape(16.dp),
        colors = ButtonDefaults.buttonColors(containerColor = GrandSoniqAccent, contentColor = GrandSoniqOnAccent)
    ) {
        if (loading) {
            CircularProgressIndicator(
                modifier = Modifier.size(18.dp),
                color = GrandSoniqAccent,
                strokeWidth = 2.dp
            )
            Spacer(Modifier.size(8.dp))
        }
        Text(label, fontSize = 18.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
    }
}

@Composable
private fun Modifier.premiumWaveBackground(scroll: ScrollState): Modifier {
    val breath by rememberInfiniteTransition(label = "Premium wave glow").animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(3_400, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "Glow spread"
    )

    return drawWithCache {
        val waveHeight = PremiumWaveHeight.toPx()
        val waveTop = PremiumToolbarHeight.roundToPx()
        val wave = Path().apply {
            moveTo(0f, waveHeight * .6f)
            cubicTo(size.width * .09f, waveHeight * .8f, size.width * .17f, 0f, size.width * .28f, waveHeight * .38f)
            cubicTo(size.width * .39f, waveHeight * .86f, size.width * .49f, waveHeight * .48f, size.width * .58f, waveHeight * .62f)
            cubicTo(size.width * .68f, waveHeight * .86f, size.width * .72f, 0f, size.width * .81f, waveHeight * .37f)
            cubicTo(size.width * .90f, waveHeight * .76f, size.width * .95f, waveHeight * .62f, size.width, waveHeight * .54f)
        }
        val padding = 36.dp.roundToPx()
        val positions = floatArrayOf(0f, .10f, .20f, .31f, .41f, .52f, .64f, .76f, .86f, .94f, 1f)
        val path = wave.asAndroidPath()

        // Cache the blur layers. Animation only blends them, so it avoids reblurring each frame.
        fun makeHalo(
            strokeWidth: Float,
            blurRadius: Float,
            strengths: FloatArray,
            verticalPadding: Int = padding,
            color: Color = PremiumWaveGlow
        ): ImageBitmap {
            val width = size.width.toInt().coerceAtLeast(1)
            val height = waveHeight.toInt().coerceAtLeast(1)
            val halo = ImageBitmap(width, height + 2 * verticalPadding)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                this.strokeWidth = strokeWidth
                maskFilter = BlurMaskFilter(blurRadius, BlurMaskFilter.Blur.NORMAL)
                shader = LinearGradient(
                    0f, 0f, width.toFloat(), 0f,
                    IntArray(strengths.size) { color.copy(alpha = strengths[it]).toArgb() },
                    positions, Shader.TileMode.CLAMP
                )
            }
            AndroidCanvas(halo.asAndroidBitmap()).apply {
                translate(0f, verticalPadding.toFloat())
                drawPath(path, paint)
            }
            return halo
        }

        val spillPadding = 140.dp.roundToPx()
        val backgroundSpill = makeHalo(
            95.dp.toPx(), 75.dp.toPx(),
            floatArrayOf(.13f, .17f, .31f, .25f, .20f, .16f, .23f, .33f, .27f, .18f, .12f),
            verticalPadding = spillPadding,
            color = PremiumWaveSpill
        )
        val nearGlow = makeHalo(
            7.dp.toPx(), 6.dp.toPx(),
            floatArrayOf(.12f, .12f, .22f, .12f, .17f, .09f, .16f, .24f, .12f, .18f, .08f)
        )
        val firstBloom = makeHalo(
            27.dp.toPx(), 17.dp.toPx(),
            floatArrayOf(.03f, .09f, .45f, .19f, .10f, .07f, .10f, .44f, .21f, .08f, .04f)
        )
        val secondBloom = makeHalo(
            30.dp.toPx(), 24.dp.toPx(),
            floatArrayOf(.05f, .14f, .22f, .15f, .39f, .26f, .13f, .21f, .32f, .34f, .14f)
        )

        onDrawBehind {
            val top = waveTop - scroll.value
            val origin = IntOffset(0, top - padding)
            val phase = breath
            drawImage(backgroundSpill, dstOffset = IntOffset(0, top - spillPadding), alpha = .85f + .15f * phase)
            drawImage(firstBloom, dstOffset = origin, alpha = 1f - .65f * phase)
            drawImage(secondBloom, dstOffset = origin, alpha = .35f + .65f * phase)
            drawImage(nearGlow, dstOffset = origin)
            translate(top = top.toFloat()) {
                drawPath(wave, PremiumWaveLine, style = Stroke(1.dp.toPx()))
            }
        }
    }
}

@Composable
private fun PremiumBenefit(label: String) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(Icons.Filled.Check, contentDescription = null, modifier = Modifier.size(20.dp), tint = GrandSoniqAccent)
        Text(label, color = GrandSoniqTextPrimary, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun PremiumSuccessMark() {
    Box(contentAlignment = Alignment.Center, modifier = Modifier.size(184.dp)) {
        Canvas(Modifier.fillMaxSize()) {
            drawCircle(Brush.radialGradient(listOf(GrandSoniqAccent.copy(alpha = .22f), Color.Transparent)))
        }
        Canvas(Modifier.size(112.dp)) {
            val stroke = 5.dp.toPx()
            drawCircle(
                color = GrandSoniqAccent,
                radius = size.minDimension / 2 - stroke / 2,
                style = Stroke(stroke)
            )
            val check = Path().apply {
                moveTo(size.width * .29f, size.height * .51f)
                lineTo(size.width * .44f, size.height * .66f)
                lineTo(size.width * .71f, size.height * .38f)
            }
            drawPath(
                check, GrandSoniqAccent,
                style = Stroke(6.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
            )
        }
    }
}
