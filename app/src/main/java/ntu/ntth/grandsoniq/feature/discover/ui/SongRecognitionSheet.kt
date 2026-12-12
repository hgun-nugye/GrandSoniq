package ntu.ntth.grandsoniq.feature.discover.ui

// View (Composable) sheet lắng nghe và hiển thị kết quả nhận diện bài hát đang phát.
import android.Manifest
import android.content.pm.PackageManager
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import ntu.ntth.grandsoniq.R
import ntu.ntth.grandsoniq.feature.discover.data.VoiceSpeechManager

private val SheetBg = Color(0xFF191E1B)
private val SheetTile = Color(0xFF242B26)
private val SheetBorder = Color(0xFF343D36)
private val SheetText = Color(0xFFF3F5EF)
private val SheetMuted = Color(0xFFB2BBB4)
private val SheetAccent = Color(0xFFD5F47A)

internal class VoiceSearchController(
    val start: () -> Unit,
    val content: @Composable () -> Unit
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun rememberVoiceSearchController(
    onTextLiveUpdate: (String) -> Unit = {},
    onFinalResult: (String) -> Unit
): VoiceSearchController {
    val context = LocalContext.current
    val speechManager = remember { VoiceSpeechManager(context) }
    val currentOnLiveUpdate by rememberUpdatedState(onTextLiveUpdate)
    val currentOnFinalResult by rememberUpdatedState(onFinalResult)

    val listeningDefault = stringResource(R.string.voice_listening)
    var isSheetVisible by remember { mutableStateOf(false) }
    var isRecording by remember { mutableStateOf(false) }
    var statusText by remember { mutableStateOf(listeningDefault) }
    var rmsLevel by remember { mutableFloatStateOf(0f) }

    DisposableEffect(Unit) {
        onDispose { speechManager.stopListening() }
    }

    fun closeSheet() {
        speechManager.stopListening()
        isRecording = false
        rmsLevel = 0f
        isSheetVisible = false
    }

    fun beginListening() {
        statusText = context.getString(R.string.voice_prompt)
        rmsLevel = 0f
        isRecording = true
        isSheetVisible = true

        speechManager.startListening(
            onRmsChanged = { level ->
                rmsLevel = level
            },
            onPartialResult = { partialText ->
                // Hiển thị chữ chạy trực tiếp ngay khi người dùng đang nói
                statusText = partialText
                currentOnLiveUpdate(partialText)
            },
            onFinalResult = { finalText ->
                isRecording = false
                rmsLevel = 0f
                isSheetVisible = false
                currentOnFinalResult(finalText)
            },
            onError = { errorMsg ->
                isRecording = false
                rmsLevel = 0f
                statusText = errorMsg
            }
        )
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) beginListening()
        else Toast.makeText(
            context,
            context.getString(R.string.voice_mic_toast),
            Toast.LENGTH_SHORT
        ).show()
    }

    val startAction = {
        val granted = ContextCompat.checkSelfPermission(
            context, Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
        if (granted) beginListening()
        else permissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
    }

    val sheetContent: @Composable () -> Unit = {
        if (isSheetVisible) {
            ModalBottomSheet(
                onDismissRequest = { closeSheet() },
                containerColor = SheetBg,
                contentColor = SheetText
            ) {
                val dynamicScale = if (isRecording) (1f + rmsLevel / 18f).coerceAtMost(1.55f) else 1f

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 24.dp, vertical = 16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End
                    ) {
                        IconButton(onClick = { closeSheet() }) {
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = stringResource(R.string.common_close),
                                tint = SheetMuted
                            )
                        }
                    }

                    Text(
                        text = statusText,
                        color = SheetText,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Medium,
                        textAlign = TextAlign.Center
                    )

                    Spacer(Modifier.height(24.dp))

                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier.size(110.dp)
                    ) {
                        if (isRecording) {
                            Box(
                                modifier = Modifier
                                    .size(84.dp)
                                    .scale(dynamicScale)
                                    .clip(CircleShape)
                                    .background(SheetAccent.copy(alpha = 0.25f))
                            )
                        }
                        IconButton(
                            onClick = {
                                if (isRecording) {
                                    // Bấm nút xanh để chốt câu nói ngay lập tức
                                    speechManager.stopAndFinish()
                                } else {
                                    // Bấm nút micro để thử nghe lại nếu bị lỗi
                                    beginListening()
                                }
                            },
                            modifier = Modifier
                                .size(72.dp)
                                .clip(CircleShape)
                                .background(if (isRecording) SheetAccent else SheetTile)
                                .border(
                                    width = 1.dp,
                                    color = if (isRecording) SheetAccent else SheetBorder,
                                    shape = CircleShape
                                )
                        ) {
                            Icon(
                                imageVector = if (isRecording) Icons.Default.Check else Icons.Default.Mic,
                                contentDescription = stringResource(R.string.voice_record_desc),
                                tint = if (isRecording) Color(0xFF101311) else SheetAccent,
                                modifier = Modifier.size(32.dp)
                            )
                        }
                    }

                    Spacer(Modifier.height(28.dp))
                }
            }
        }
    }

    return remember {
        VoiceSearchController(start = startAction, content = sheetContent)
    }
}
