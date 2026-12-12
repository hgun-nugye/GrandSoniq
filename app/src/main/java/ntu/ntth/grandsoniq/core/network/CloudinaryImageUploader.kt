package ntu.ntth.grandsoniq.core.network

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import com.google.gson.JsonParser
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import ntu.ntth.grandsoniq.BuildConfig
import ntu.ntth.grandsoniq.R
import ntu.ntth.grandsoniq.core.locale.AppLocaleManager
import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Dịch vụ upload ảnh dùng chung lên Cloudinary qua HTTPS Multipart API (unsigned upload preset),
 * nén & thu nhỏ ảnh an toàn trên thiết bị trước khi gửi.
 */
@Singleton
class CloudinaryImageUploader @Inject constructor(
    @ApplicationContext private val context: Context,
    private val networkMonitor: NetworkMonitor,
    private val appLocaleManager: AppLocaleManager
) {
    private val client = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .writeTimeout(45, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .callTimeout(60, TimeUnit.SECONDS)
        .retryOnConnectionFailure(false)
        .build()

    suspend fun uploadPlaylistCover(imageUri: Uri, playlistId: String): Result<String> =
        uploadImage(
            imageUri = imageUri,
            folder = PLAYLIST_COVERS_FOLDER,
            fileName = "playlist_${playlistId.ifBlank { "cover" }}_${System.currentTimeMillis()}.jpg"
        )

    suspend fun uploadImage(
        imageUri: Uri,
        folder: String,
        fileName: String = "image_${System.currentTimeMillis()}.jpg"
    ): Result<String> = withContext(Dispatchers.IO) {
        try {
            if (!networkMonitor.currentStatus().isOnline) {
                return@withContext Result.failure(
                    IllegalStateException(appLocaleManager.getString(R.string.cloudinary_err_offline))
                )
            }

            val cloudName = BuildConfig.CLOUDINARY_CLOUD_NAME.trim()
            val uploadPreset = BuildConfig.CLOUDINARY_UPLOAD_PRESET.trim()
            if (cloudName.isBlank() || uploadPreset.isBlank()) {
                return@withContext Result.failure(
                    IllegalStateException(appLocaleManager.getString(R.string.cloudinary_err_not_configured))
                )
            }

            val jpegBytes = prepareCompressedJpeg(imageUri)
                ?: return@withContext Result.failure(
                    IllegalArgumentException(appLocaleManager.getString(R.string.cloudinary_err_unreadable))
                )

            if (jpegBytes.size > MAX_UPLOAD_BYTES) {
                return@withContext Result.failure(
                    IllegalArgumentException(appLocaleManager.getString(R.string.cloudinary_err_too_large))
                )
            }

            val endpoint = "https://api.cloudinary.com/v1_1/$cloudName/image/upload"
            val requestBody = MultipartBody.Builder()
                .setType(MultipartBody.FORM)
                .addFormDataPart("upload_preset", uploadPreset)
                .addFormDataPart("folder", folder)
                .addFormDataPart(
                    "file",
                    fileName,
                    jpegBytes.toRequestBody("image/jpeg".toMediaType())
                )
                .build()

            val request = Request.Builder()
                .url(endpoint)
                .post(requestBody)
                .build()

            val (statusCode, responseBody) = executeRequest(request)
            parseCloudinaryUploadResponse(
                statusCode = statusCode,
                body = responseBody,
                uploadPreset = uploadPreset,
                invalidResponseMessage = appLocaleManager.getString(R.string.cloudinary_err_invalid_response),
                presetMissingMessage = appLocaleManager.getString(R.string.cloudinary_err_preset, uploadPreset),
                failedReasonProvider = { reason -> appLocaleManager.getString(R.string.cloudinary_err_failed_reason, reason) },
                failedCodeMessage = appLocaleManager.getString(R.string.cloudinary_err_failed_code, statusCode)
            )
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Throwable) {
            val onlineNow = networkMonitor.currentStatus().isOnline
            val message = if (error is IOException || NetworkErrorMapper.isNetworkUnavailable(error)) {
                NetworkErrorMapper.toFriendlyMessage(error, onlineNow, appLocaleManager)
            } else {
                error.localizedMessage ?: appLocaleManager.getString(R.string.cloudinary_err_generic)
            }
            Result.failure(IllegalStateException(message, error))
        }
    }

    private fun prepareCompressedJpeg(uri: Uri): ByteArray? {
        val bitmap = decodeScaledBitmap(uri) ?: return null
        return try {
            val output = ByteArrayOutputStream()
            var quality = INITIAL_JPEG_QUALITY
            do {
                output.reset()
                bitmap.compress(Bitmap.CompressFormat.JPEG, quality, output)
                quality -= 10
            } while (output.size() > TARGET_MAX_BYTES && quality >= MIN_JPEG_QUALITY)
            output.toByteArray()
        } finally {
            bitmap.recycle()
        }
    }

    private fun decodeScaledBitmap(uri: Uri): Bitmap? {
        val resolver = context.contentResolver
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val decoded = runCatching {
                val source = ImageDecoder.createSource(resolver, uri)
                ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
                    decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                    val (targetW, targetH) = calculateTargetDimensions(
                        width = info.size.width,
                        height = info.size.height,
                        maxDimensionPx = MAX_COVER_DIMENSION_PX
                    )
                    if (targetW > 0 && targetH > 0) {
                        decoder.setTargetSize(targetW, targetH)
                    }
                }
            }.getOrNull()
            if (decoded != null) {
                val scaled = scaleDownIfNeeded(decoded, MAX_COVER_DIMENSION_PX)
                if (scaled !== decoded) {
                    decoded.recycle()
                }
                return scaled
            }
        }

        val rawBytes = resolver.openInputStream(uri)?.use { it.readBytes() } ?: return null
        if (rawBytes.isEmpty()) return null

        val boundsOptions = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size, boundsOptions)

        val srcWidth = boundsOptions.outWidth
        val srcHeight = boundsOptions.outHeight
        if (srcWidth <= 0 || srcHeight <= 0) return null

        val decodeOptions = BitmapFactory.Options().apply {
            inSampleSize = calculateInSampleSize(srcWidth, srcHeight, MAX_COVER_DIMENSION_PX)
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val decoded = BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size, decodeOptions)
            ?: return null

        val scaled = scaleDownIfNeeded(decoded, MAX_COVER_DIMENSION_PX)
        if (scaled !== decoded) {
            decoded.recycle()
        }
        return scaled
    }

    private fun scaleDownIfNeeded(bitmap: Bitmap, maxDimensionPx: Int): Bitmap {
        val maxSide = max(bitmap.width, bitmap.height)
        if (maxSide <= maxDimensionPx) return bitmap
        val ratio = maxDimensionPx.toFloat() / maxSide.toFloat()
        val targetWidth = (bitmap.width * ratio).roundToInt().coerceAtLeast(1)
        val targetHeight = (bitmap.height * ratio).roundToInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(bitmap, targetWidth, targetHeight, true)
    }

    private suspend fun executeRequest(request: Request): Pair<Int, String> =
        suspendCancellableCoroutine { continuation ->
            val call = client.newCall(request)
            continuation.invokeOnCancellation { call.cancel() }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    if (continuation.isActive) {
                        continuation.resumeWithException(e)
                    }
                }

                override fun onResponse(call: Call, response: Response) {
                    try {
                        val result = response.use { res ->
                            res.code to res.body?.string().orEmpty()
                        }
                        if (continuation.isActive) {
                            continuation.resume(result)
                        }
                    } catch (ioError: IOException) {
                        if (continuation.isActive) {
                            continuation.resumeWithException(ioError)
                        }
                    }
                }
            })
        }

    companion object {
        private const val PLAYLIST_COVERS_FOLDER = "grandsoniq/playlists"
        private const val MAX_COVER_DIMENSION_PX = 1280
        private const val TARGET_MAX_BYTES = 1_500_000
        private const val MAX_UPLOAD_BYTES = 5 * 1024 * 1024
        private const val INITIAL_JPEG_QUALITY = 88
        private const val MIN_JPEG_QUALITY = 58

        internal fun calculateTargetDimensions(
            width: Int,
            height: Int,
            maxDimensionPx: Int
        ): Pair<Int, Int> {
            if (width <= 0 || height <= 0) return 0 to 0
            val maxSide = max(width, height)
            if (maxSide <= maxDimensionPx) return width to height
            val ratio = maxDimensionPx.toFloat() / maxSide.toFloat()
            val targetWidth = (width * ratio).roundToInt().coerceAtLeast(1)
            val targetHeight = (height * ratio).roundToInt().coerceAtLeast(1)
            return targetWidth to targetHeight
        }

        internal fun calculateInSampleSize(width: Int, height: Int, maxDimensionPx: Int): Int {
            var inSampleSize = 1
            if (width > maxDimensionPx || height > maxDimensionPx) {
                val halfWidth = width / 2
                val halfHeight = height / 2
                while ((halfWidth / inSampleSize) >= maxDimensionPx &&
                    (halfHeight / inSampleSize) >= maxDimensionPx
                ) {
                    inSampleSize *= 2
                }
            }
            return inSampleSize.coerceAtLeast(1)
        }

        internal fun parseCloudinaryUploadResponse(
            statusCode: Int,
            body: String,
            uploadPreset: String = "",
            invalidResponseMessage: String = "Phản hồi từ Cloudinary không chứa URL ảnh hợp lệ.",
            presetMissingMessage: String = "Upload preset \"$uploadPreset\" chưa tồn tại hoặc chưa bật chế độ unsigned trên Cloudinary.",
            failedReasonProvider: (String) -> String = { reason -> "Tải ảnh lên thất bại: $reason" },
            failedCodeMessage: String = "Tải ảnh lên thất bại (mã lỗi $statusCode)."
        ): Result<String> {
            val json = runCatching {
                JsonParser.parseString(body).takeIf { it.isJsonObject }?.asJsonObject
            }.getOrNull()

            if (statusCode in 200..299) {
                val secureUrl = json?.get("secure_url")
                    ?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isString }
                    ?.asString
                    ?.trim()
                    .orEmpty()
                val rawUrl = json?.get("url")
                    ?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isString }
                    ?.asString
                    ?.trim()
                    ?.let { if (it.startsWith("http://")) "https://${it.removePrefix("http://")}" else it }
                    .orEmpty()
                val resolvedUrl = secureUrl.ifBlank { rawUrl }
                return if (resolvedUrl.startsWith("https://")) {
                    Result.success(resolvedUrl)
                } else {
                    Result.failure(IllegalStateException(invalidResponseMessage))
                }
            }

            val remoteMessage = json?.getAsJsonObject("error")
                ?.get("message")
                ?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isString }
                ?.asString
                ?.trim()
                .orEmpty()

            val friendlyMessage = when {
                remoteMessage.contains("upload preset", ignoreCase = true) -> presetMissingMessage
                remoteMessage.isNotBlank() -> failedReasonProvider(remoteMessage)
                else -> failedCodeMessage
            }
            return Result.failure(IllegalStateException(friendlyMessage))
        }
    }
}
