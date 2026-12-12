package ntu.ntth.grandsoniq.feature.library.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import ntu.ntth.grandsoniq.R
import ntu.ntth.grandsoniq.ui.theme.GrandSoniqAccent
import ntu.ntth.grandsoniq.ui.theme.GrandSoniqBackground
import ntu.ntth.grandsoniq.ui.theme.GrandSoniqBackgroundGlow
import ntu.ntth.grandsoniq.ui.theme.GrandSoniqDivider
import ntu.ntth.grandsoniq.ui.theme.GrandSoniqOnAccent
import ntu.ntth.grandsoniq.ui.theme.GrandSoniqTextMuted
import ntu.ntth.grandsoniq.ui.theme.GrandSoniqTextPrimary
import ntu.ntth.grandsoniq.ui.theme.GrandSoniqTheme

@Composable
fun CreatePlaylistDialog(
    initialName: String = "",
    isSubmitting: Boolean = false,
    onDismiss: () -> Unit,
    onConfirm: (name: String) -> Unit
) {
    var name by remember(initialName) { mutableStateOf(initialName) }
    var localSubmitted by remember(initialName) { mutableStateOf(false) }
    val focusRequester = remember { FocusRequester() }
    val keyboardController = LocalSoftwareKeyboardController.current

    LaunchedEffect(isSubmitting) {
        if (!isSubmitting) {
            localSubmitted = false
        }
    }
    LaunchedEffect(Unit) {
        focusRequester.requestFocus()
        keyboardController?.show()
    }

    val isLocked = isSubmitting || localSubmitted
    val canCreate = name.isNotBlank() && !isLocked

    fun submitIfValid() {
        val clean = name.trim()
        if (!isLocked && clean.isNotEmpty()) {
            localSubmitted = true
            onConfirm(clean)
        }
    }

    Dialog(
        onDismissRequest = { if (!isLocked) onDismiss() },
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
            dismissOnBackPress = !isLocked,
            dismissOnClickOutside = false
        )
    ) {
        CreatePlaylistOverlayContent(
            name = name,
            onNameChange = { name = it },
            canCreate = canCreate,
            isLocked = isLocked,
            focusRequester = focusRequester,
            onDismiss = onDismiss,
            onSubmit = ::submitIfValid
        )
    }
}

@Composable
private fun CreatePlaylistOverlayContent(
    name: String,
    onNameChange: (String) -> Unit,
    canCreate: Boolean,
    isLocked: Boolean,
    focusRequester: FocusRequester,
    onDismiss: () -> Unit,
    onSubmit: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colors = listOf(GrandSoniqBackgroundGlow, GrandSoniqBackground, GrandSoniqBackground)
                )
            )
            .systemBarsPadding()
            .imePadding()
            .padding(horizontal = 32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = stringResource(R.string.create_playlist_title),
            color = GrandSoniqTextPrimary,
            fontSize = 21.sp,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center
        )

        Spacer(Modifier.height(28.dp))

        Box(
            modifier = Modifier.fillMaxWidth(),
            contentAlignment = Alignment.Center
        ) {
            BasicTextField(
                value = name,
                onValueChange = onNameChange,
                enabled = !isLocked,
                singleLine = true,
                cursorBrush = SolidColor(GrandSoniqAccent),
                textStyle = TextStyle(
                    color = GrandSoniqTextPrimary,
                    fontSize = 24.sp,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center
                ),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { onSubmit() }),
                decorationBox = { innerTextField ->
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(bottom = 10.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            if (name.isEmpty()) {
                                Text(
                                    text = stringResource(R.string.create_playlist_placeholder),
                                    color = GrandSoniqTextMuted.copy(alpha = 0.55f),
                                    fontSize = 24.sp,
                                    fontWeight = FontWeight.Bold,
                                    textAlign = TextAlign.Center
                                )
                            }
                            innerTextField()
                        }
                        HorizontalDivider(
                            thickness = 1.5.dp,
                            color = if (name.isNotBlank()) GrandSoniqAccent else GrandSoniqDivider
                        )
                    }
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .focusRequester(focusRequester)
            )
        }

        Spacer(Modifier.height(32.dp))

        Row(
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            OutlinedButton(
                onClick = onDismiss,
                enabled = !isLocked,
                shape = RoundedCornerShape(50),
                border = BorderStroke(1.dp, GrandSoniqDivider),
                contentPadding = PaddingValues(horizontal = 28.dp, vertical = 12.dp)
            ) {
                Text(
                    text = stringResource(R.string.common_cancel),
                    color = GrandSoniqTextPrimary,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }

            Button(
                onClick = onSubmit,
                enabled = canCreate,
                shape = RoundedCornerShape(50),
                colors = ButtonDefaults.buttonColors(
                    containerColor = GrandSoniqAccent,
                    contentColor = GrandSoniqOnAccent,
                    disabledContainerColor = GrandSoniqAccent.copy(alpha = 0.32f),
                    disabledContentColor = GrandSoniqOnAccent.copy(alpha = 0.55f)
                ),
                contentPadding = PaddingValues(horizontal = 30.dp, vertical = 12.dp)
            ) {
                if (isLocked) {
                    CircularProgressIndicator(
                        color = GrandSoniqOnAccent,
                        strokeWidth = 2.dp,
                        modifier = Modifier.size(18.dp)
                    )
                } else {
                    Text(
                        text = stringResource(R.string.create_playlist_cta),
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }
    }
}

@Preview(showBackground = true, backgroundColor = 0xFF111514, heightDp = 760)
@Composable
private fun CreatePlaylistDialogPreview() {
    val focusRequester = remember { FocusRequester() }
    GrandSoniqTheme(darkTheme = true, dynamicColor = false) {
        CreatePlaylistOverlayContent(
            name = "Đường về nhà",
            onNameChange = {},
            canCreate = true,
            isLocked = false,
            focusRequester = focusRequester,
            onDismiss = {},
            onSubmit = {}
        )
    }
}
