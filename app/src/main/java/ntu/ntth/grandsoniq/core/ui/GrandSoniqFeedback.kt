package ntu.ntth.grandsoniq.core.ui

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.HelpOutline
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarData
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.SnackbarVisuals
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import ntu.ntth.grandsoniq.ui.theme.GrandSoniqAccent
import ntu.ntth.grandsoniq.ui.theme.GrandSoniqDivider
import ntu.ntth.grandsoniq.ui.theme.GrandSoniqError
import ntu.ntth.grandsoniq.ui.theme.GrandSoniqOnAccent
import ntu.ntth.grandsoniq.ui.theme.GrandSoniqPanel
import ntu.ntth.grandsoniq.ui.theme.GrandSoniqTextMuted
import ntu.ntth.grandsoniq.ui.theme.GrandSoniqTextPrimary

enum class FeedbackType {
    SUCCESS,
    ERROR,
    WARNING,
    INFO,
    CONFIRMATION
}

@Stable
data class FeedbackStyle(
    val icon: ImageVector,
    val accentColor: Color,
    val containerColor: Color,
    val borderColor: Color,
    val textColor: Color,
    val mutedTextColor: Color
)

@Composable
fun rememberFeedbackStyle(type: FeedbackType): FeedbackStyle {
    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val accent = when (type) {
        FeedbackType.SUCCESS -> if (isDark) GrandSoniqAccent else Color(0xFF2E7D32)
        FeedbackType.ERROR -> if (isDark) GrandSoniqError else Color(0xFFD32F2F)
        FeedbackType.WARNING -> if (isDark) Color(0xFFFFC857) else Color(0xFFED6C02)
        FeedbackType.INFO -> if (isDark) Color(0xFF64D2FF) else Color(0xFF0277BD)
        FeedbackType.CONFIRMATION -> if (isDark) GrandSoniqAccent else MaterialTheme.colorScheme.primary
    }
    val icon = when (type) {
        FeedbackType.SUCCESS -> Icons.Rounded.CheckCircle
        FeedbackType.ERROR -> Icons.Rounded.ErrorOutline
        FeedbackType.WARNING -> Icons.Rounded.WarningAmber
        FeedbackType.INFO -> Icons.Rounded.Info
        FeedbackType.CONFIRMATION -> Icons.Rounded.HelpOutline
    }
    val container = if (isDark) GrandSoniqPanel else MaterialTheme.colorScheme.surface
    val border = if (type == FeedbackType.ERROR || type == FeedbackType.WARNING) {
        accent.copy(alpha = 0.45f)
    } else if (isDark) {
        GrandSoniqDivider
    } else {
        MaterialTheme.colorScheme.outlineVariant
    }
    val text = if (isDark) GrandSoniqTextPrimary else MaterialTheme.colorScheme.onSurface
    val muted = if (isDark) GrandSoniqTextMuted else MaterialTheme.colorScheme.onSurfaceVariant
    return FeedbackStyle(
        icon = icon,
        accentColor = accent,
        containerColor = container,
        borderColor = border,
        textColor = text,
        mutedTextColor = muted
    )
}

/**
 * Visuals mang ngữ nghĩa [FeedbackType] cho [GrandSoniqSnackbarHost].
 */
class GrandSoniqSnackbarVisuals(
    override val message: String,
    val type: FeedbackType = FeedbackType.INFO,
    override val actionLabel: String? = null,
    override val duration: SnackbarDuration = SnackbarDuration.Short,
    override val withDismissAction: Boolean = false
) : SnackbarVisuals

/**
 * Chống hiển thị Snackbar trùng lặp liên tiếp hoặc chồng chéo.
 */
object GrandSoniqSnackbarGuard {
    private const val DEDUP_WINDOW_MS = 1_200L
    @Volatile
    private var lastMessage: String = ""
    @Volatile
    private var lastType: FeedbackType = FeedbackType.INFO
    @Volatile
    private var lastShownAtMs: Long = 0L

    internal fun shouldSuppressDuplicate(
        message: String,
        type: FeedbackType,
        nowMs: Long = System.currentTimeMillis()
    ): Boolean {
        val clean = message.trim()
        if (clean.isEmpty()) return true
        val isDup = clean == lastMessage && type == lastType && (nowMs - lastShownAtMs) in 0 until DEDUP_WINDOW_MS
        if (!isDup) {
            lastMessage = clean
            lastType = type
            lastShownAtMs = nowMs
        }
        return isDup
    }

    internal fun inferTypeFromMessage(message: String): FeedbackType {
        val lower = message.lowercase()
        return when {
            lower.contains("lỗi") ||
                lower.contains("không thể") ||
                lower.contains("thất bại") ||
                lower.contains("hết hạn") ||
                lower.contains("bị khóa") ||
                lower.contains("mất kết nối") ||
                lower.contains("chưa kết nối") ||
                lower.contains("không hợp lệ") ||
                lower.contains("sai ") ||
                lower.contains("error") ||
                lower.contains("failed") ||
                lower.contains("unable to") ||
                lower.contains("could not") ||
                lower.contains("expired") ||
                lower.contains("locked") ||
                lower.contains("invalid") ||
                lower.contains("incorrect") -> FeedbackType.ERROR

            lower.contains("cảnh báo") ||
                lower.contains("chưa được tải") ||
                lower.contains("đã có trong") ||
                lower.contains("ngoại tuyến") ||
                lower.contains("giới hạn") ||
                lower.contains("vui lòng") ||
                lower.contains("không đủ") ||
                lower.contains("warning") ||
                lower.contains("offline") ||
                lower.contains("not downloaded") ||
                lower.contains("already in") ||
                lower.contains("limit") ||
                lower.contains("please ") ||
                lower.contains("insufficient") -> FeedbackType.WARNING

            lower.contains("đã thêm") ||
                lower.contains("đã lưu") ||
                lower.contains("đã cập nhật") ||
                lower.contains("đã xóa") ||
                lower.contains("đã xoá") ||
                lower.contains("đã bật") ||
                lower.contains("đã tắt") ||
                lower.contains("đã theo dõi") ||
                lower.contains("đã bỏ theo dõi") ||
                lower.contains("thành công") ||
                lower.contains("đang phát") ||
                lower.contains("added") ||
                lower.contains("saved") ||
                lower.contains("updated") ||
                lower.contains("deleted") ||
                lower.contains("removed") ||
                lower.contains("enabled") ||
                lower.contains("disabled") ||
                lower.contains("followed") ||
                lower.contains("unfollowed") ||
                lower.contains("success") ||
                lower.contains("playing") -> FeedbackType.SUCCESS

            else -> FeedbackType.INFO
        }
    }
}

suspend fun SnackbarHostState.showFeedback(
    message: String,
    type: FeedbackType = GrandSoniqSnackbarGuard.inferTypeFromMessage(message),
    actionLabel: String? = null,
    duration: SnackbarDuration = if (actionLabel != null) SnackbarDuration.Short else SnackbarDuration.Short
): SnackbarResult {
    val clean = message.trim()
    if (GrandSoniqSnackbarGuard.shouldSuppressDuplicate(clean, type)) {
        return SnackbarResult.Dismissed
    }
    currentSnackbarData?.dismiss()
    return showSnackbar(
        GrandSoniqSnackbarVisuals(
            message = clean,
            type = type,
            actionLabel = actionLabel,
            duration = duration
        )
    )
}

@Composable
fun GrandSoniqSnackbarHost(
    hostState: SnackbarHostState,
    modifier: Modifier = Modifier,
    showIcon: Boolean = true
) {
    SnackbarHost(
        hostState = hostState,
        modifier = modifier
    ) { data ->
        GrandSoniqSnackbarCard(data = data, showIcon = showIcon)
    }
}

@Composable
private fun GrandSoniqSnackbarCard(
    data: SnackbarData,
    showIcon: Boolean = true
) {
    val visuals = data.visuals
    val type = (visuals as? GrandSoniqSnackbarVisuals)?.type
        ?: GrandSoniqSnackbarGuard.inferTypeFromMessage(visuals.message)
    val style = rememberFeedbackStyle(type)

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = style.containerColor,
        border = BorderStroke(1.dp, style.borderColor),
        shadowElevation = 6.dp,
        modifier = Modifier
            .fillMaxWidth()
            .widthIn(max = 520.dp)
            .padding(horizontal = 14.dp, vertical = 6.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (showIcon) {
                Box(
                    modifier = Modifier
                        .size(30.dp)
                        .clip(CircleShape)
                        .background(style.accentColor.copy(alpha = 0.16f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = style.icon,
                        contentDescription = null,
                        tint = style.accentColor,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }

            Text(
                text = visuals.message,
                color = style.textColor,
                fontSize = 13.sp,
                lineHeight = 18.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )

            visuals.actionLabel?.let { label ->
                TextButton(
                    onClick = { data.performAction() },
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                ) {
                    Text(
                        text = label,
                        color = style.accentColor,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }
    }
}

/**
 * Popup hộp thoại dùng chung cho Success / Error / Warning / Info / Confirmation,
 * đồng nhất theme GrandSoniq và có animation xuất hiện mượt mà.
 */
@Composable
fun GrandSoniqFeedbackDialog(
    type: FeedbackType,
    title: String,
    message: String,
    confirmText: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    dismissText: String? = null,
    isDestructive: Boolean = false,
    isProcessing: Boolean = false,
    dismissOnClickOutside: Boolean = true,
    showIcon: Boolean = true
) {
    val style = rememberFeedbackStyle(type)
    var visible by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { visible = true }

    val scale by animateFloatAsState(
        targetValue = if (visible) 1f else 0.92f,
        animationSpec = spring(dampingRatio = 0.82f, stiffness = Spring.StiffnessMediumLow),
        label = "feedback_dialog_scale"
    )
    val alpha by animateFloatAsState(
        targetValue = if (visible) 1f else 0f,
        animationSpec = spring(stiffness = Spring.StiffnessMedium),
        label = "feedback_dialog_alpha"
    )

    val ctaContainer = when {
        isDestructive -> GrandSoniqError
        type == FeedbackType.ERROR -> GrandSoniqError
        else -> style.accentColor
    }
    val ctaContent = if (isDestructive || type == FeedbackType.ERROR) {
        Color.White
    } else {
        GrandSoniqOnAccent
    }

    Dialog(
        onDismissRequest = { if (!isProcessing) onDismiss() },
        properties = DialogProperties(
            dismissOnBackPress = !isProcessing,
            dismissOnClickOutside = dismissOnClickOutside && !isProcessing
        )
    ) {
        Surface(
            shape = RoundedCornerShape(20.dp),
            color = style.containerColor,
            border = BorderStroke(1.dp, style.borderColor),
            tonalElevation = 8.dp,
            modifier = Modifier
                .fillMaxWidth()
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                    this.alpha = alpha
                }
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    if (showIcon) {
                        Box(
                            modifier = Modifier
                                .size(40.dp)
                                .clip(CircleShape)
                                .background(style.accentColor.copy(alpha = 0.16f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = style.icon,
                                contentDescription = null,
                                tint = style.accentColor,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    }
                    Text(
                        text = title,
                        color = style.textColor,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.weight(1f)
                    )
                }

                Text(
                    text = message,
                    color = style.mutedTextColor,
                    fontSize = 14.sp,
                    lineHeight = 20.sp
                )

                Spacer(Modifier.height(4.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (!dismissText.isNullOrBlank()) {
                        TextButton(
                            onClick = onDismiss,
                            enabled = !isProcessing
                        ) {
                            Text(
                                text = dismissText,
                                color = style.mutedTextColor,
                                fontWeight = FontWeight.Medium
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                    }
                    Button(
                        onClick = onConfirm,
                        enabled = !isProcessing,
                        shape = RoundedCornerShape(50),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = ctaContainer,
                            contentColor = ctaContent
                        ),
                        contentPadding = PaddingValues(horizontal = 18.dp, vertical = 10.dp)
                    ) {
                        if (isProcessing) {
                            CircularProgressIndicator(
                                color = ctaContent,
                                strokeWidth = 2.dp,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(Modifier.width(8.dp))
                        }
                        Text(
                            text = confirmText,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun GrandSoniqConfirmDialog(
    title: String,
    message: String,
    confirmText: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    dismissText: String = androidx.compose.ui.res.stringResource(ntu.ntth.grandsoniq.R.string.common_cancel),
    isDestructive: Boolean = false,
    isProcessing: Boolean = false,
    showIcon: Boolean = true
) {
    GrandSoniqFeedbackDialog(
        type = if (isDestructive) FeedbackType.WARNING else FeedbackType.CONFIRMATION,
        title = title,
        message = message,
        confirmText = confirmText,
        dismissText = dismissText,
        isDestructive = isDestructive,
        isProcessing = isProcessing,
        onConfirm = onConfirm,
        onDismiss = onDismiss,
        showIcon = showIcon
    )
}
