package ntu.ntth.grandsoniq.core.network

import android.content.Context
import com.google.firebase.firestore.FirebaseFirestoreException
import ntu.ntth.grandsoniq.R
import ntu.ntth.grandsoniq.core.locale.AppLocaleManager
import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException

/**
 * Chuyển đổi lỗi kỹ thuật từ Firestore / mạng thành thông điệp tiếng Việt thân thiện,
 * tránh lộ thuật ngữ SDK (`Firestore`, `UNAVAILABLE`...) lên giao diện người dùng.
 */
object NetworkErrorMapper {

    const val OFFLINE_ERROR_MESSAGE =
        "Không có kết nối Internet. Vui lòng kiểm tra Wi-Fi hoặc dữ liệu di động."
    const val GENERIC_LOAD_ERROR_MESSAGE =
        "Không thể tải dữ liệu lúc này. Vui lòng thử lại."

    fun isNetworkUnavailable(throwable: Throwable?): Boolean {
        var current = throwable
        var depth = 0
        while (current != null && depth < 6) {
            when (current) {
                is FirebaseFirestoreException -> {
                    if (current.code == FirebaseFirestoreException.Code.UNAVAILABLE ||
                        current.code == FirebaseFirestoreException.Code.DEADLINE_EXCEEDED ||
                        current.code == FirebaseFirestoreException.Code.ABORTED
                    ) {
                        return true
                    }
                }
                is UnknownHostException,
                is SocketTimeoutException,
                is ConnectException,
                is IOException -> return true
            }
            current = current.cause
            depth++
        }
        return false
    }

    fun toFriendlyMessage(
        throwable: Throwable?,
        isOnline: Boolean = true,
        fallback: String = GENERIC_LOAD_ERROR_MESSAGE
    ): String {
        if (!isOnline || isNetworkUnavailable(throwable)) {
            return OFFLINE_ERROR_MESSAGE
        }
        val raw = throwable?.message?.trim().orEmpty()
        if (raw.isEmpty() || containsTechnicalTerms(raw)) {
            return fallback
        }
        return raw
    }

    fun toFriendlyMessage(
        throwable: Throwable?,
        isOnline: Boolean,
        localeManager: AppLocaleManager,
        fallback: String = localeManager.getString(R.string.error_generic_load)
    ): String {
        if (!isOnline || isNetworkUnavailable(throwable)) {
            return localeManager.getString(R.string.error_network_offline)
        }
        val raw = throwable?.message?.trim().orEmpty()
        if (raw.isEmpty() || containsTechnicalTerms(raw)) {
            return fallback
        }
        return raw
    }

    fun toFriendlyMessage(
        throwable: Throwable?,
        isOnline: Boolean,
        context: Context,
        fallback: String = context.getString(R.string.error_generic_load)
    ): String {
        if (!isOnline || isNetworkUnavailable(throwable)) {
            return context.getString(R.string.error_network_offline)
        }
        val raw = throwable?.message?.trim().orEmpty()
        if (raw.isEmpty() || containsTechnicalTerms(raw)) {
            return fallback
        }
        return raw
    }

    private fun containsTechnicalTerms(message: String): Boolean {
        val upper = message.uppercase()
        return upper.contains("FIRESTORE") ||
            upper.contains("UNAVAILABLE") ||
            upper.contains("DEADLINE_EXCEEDED") ||
            upper.contains("PERMISSION_DENIED") ||
            upper.contains("UNAUTHENTICATED") ||
            upper.contains("GRPC") ||
            upper.contains("UNKNOWNHOST")
    }
}
