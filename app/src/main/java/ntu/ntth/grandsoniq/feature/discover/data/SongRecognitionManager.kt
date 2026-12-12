package ntu.ntth.grandsoniq.feature.discover.data

// Quản lý thu âm micro và nhận diện bài hát đang phát.
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import ntu.ntth.grandsoniq.R

internal class VoiceSpeechManager(private val context: Context) {

    private var speechRecognizer: SpeechRecognizer? = null

    fun startListening(
        onRmsChanged: (Float) -> Unit,
        onPartialResult: (String) -> Unit,
        onFinalResult: (String) -> Unit,
        onError: (String) -> Unit
    ) {
        stopListening()

        if (!SpeechRecognizer.isRecognitionAvailable(context)) {
            onError(context.getString(R.string.voice_unsupported))
            return
        }

        val recognizer = SpeechRecognizer.createSpeechRecognizer(context)
        speechRecognizer = recognizer

        recognizer.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) {}
            override fun onBeginningOfSpeech() {}

            override fun onRmsChanged(rmsdB: Float) {
                // rmsdB của Android thường dao động từ -2f đến 10f -> chuẩn hóa về 0f..10f cho UI
                val normalized = (rmsdB + 2f).coerceIn(0f, 10f)
                onRmsChanged(normalized)
            }

            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() {}

            override fun onError(error: Int) {
                val message = when (error) {
                    SpeechRecognizer.ERROR_NO_MATCH -> context.getString(R.string.voice_no_match)
                    SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> context.getString(R.string.voice_timeout)
                    SpeechRecognizer.ERROR_NETWORK,
                    SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> context.getString(R.string.voice_network_err)
                    SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> context.getString(R.string.voice_permission_missing)
                    SpeechRecognizer.ERROR_AUDIO -> context.getString(R.string.voice_audio_err)
                    else -> context.getString(R.string.voice_retry)
                }
                onError(message)
            }

            override fun onResults(results: Bundle?) {
                val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                val text = matches?.firstOrNull()?.trim().orEmpty()
                if (text.isNotEmpty()) {
                    onFinalResult(text)
                } else {
                    onError(context.getString(R.string.voice_unclear))
                }
            }

            override fun onPartialResults(partialResults: Bundle?) {
                val matches = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                val partialText = matches?.firstOrNull()?.trim().orEmpty()
                if (partialText.isNotEmpty()) {
                    onPartialResult(partialText)
                }
            }

            override fun onEvent(eventType: Int, params: Bundle?) {}
        })

        val langTag = context.resources.configuration.locales[0]?.toLanguageTag().orEmpty()
        val speechLang = if (langTag.startsWith("en", ignoreCase = true)) "en-US" else "vi-VN"
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, speechLang)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
        }

        recognizer.startListening(intent)
    }

    // Ép kết thúc thu âm ngay lập tức khi người dùng bấm nút Check màu xanh
    fun stopAndFinish() {
        try {
            speechRecognizer?.stopListening()
        } catch (_: Exception) {
        }
    }

    // Hủy bỏ hoàn toàn và giải phóng bộ nhớ
    fun stopListening() {
        try {
            speechRecognizer?.cancel()
            speechRecognizer?.destroy()
        } catch (_: Exception) {
        } finally {
            speechRecognizer = null
        }
    }
}

