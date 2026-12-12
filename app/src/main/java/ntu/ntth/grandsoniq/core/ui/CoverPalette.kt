package ntu.ntth.grandsoniq.core.ui

import android.app.WallpaperColors
import android.os.Build
import android.util.LruCache
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.core.graphics.drawable.toBitmap
import coil.imageLoader
import coil.request.ImageRequest
import coil.request.SuccessResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import ntu.ntth.grandsoniq.core.model.Song

private val coverColors = LruCache<String, Color>(48)

@Composable
internal fun rememberCoverColor(song: Song?, fallback: Color): Color {
    val context = LocalContext.current
    val inspection = LocalInspectionMode.current
    val url = song?.coverUrl.orEmpty()
    val key = "${song?.id}:$url"
    val color by produceState(coverColors.get(key) ?: fallback, key, fallback, inspection) {
        val cached = coverColors.get(key)
        value = cached ?: if (url.isBlank() || inspection || (Build.VERSION.SDK_INT < Build.VERSION_CODES.O_MR1)) {
            fallback
        } else {
            val request = ImageRequest.Builder(context).data(url).size(48).allowHardware(false).build()
            val result = context.imageLoader.execute(request) as? SuccessResult
            if (result == null) fallback else withContext(Dispatchers.Default) {
                val extracted = runCatching {
                    Color(WallpaperColors.fromBitmap(result.drawable.toBitmap(48, 48)).primaryColor.toArgb())
                }.getOrNull()
                if (extracted != null) coverColors.put(key, extracted)
                extracted ?: fallback
            }
        }
    }
    return color
}
