package ntu.ntth.grandsoniq.feature.discover.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.SweepGradient
import android.graphics.Typeface
import android.net.Uri
import android.text.TextPaint
import android.text.TextUtils
import androidx.core.content.FileProvider
import coil.imageLoader
import coil.request.ImageRequest
import coil.request.SuccessResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import ntu.ntth.grandsoniq.R
import ntu.ntth.grandsoniq.feature.discover.data.WeeklyMusicDna
import java.io.File
import java.io.FileOutputStream
import java.text.NumberFormat
import java.util.Locale

internal object MusicDnaShareCardRenderer {

    private const val CARD_WIDTH = 1080
    private const val CARD_HEIGHT = 1920
    private const val SHARE_DIR = "share_dna"
    private const val SHARE_FILE = "grandsoniq_music_dna.png"

    suspend fun renderToShareUri(
        context: Context,
        dna: WeeklyMusicDna
    ): Result<Uri> = withContext(Dispatchers.IO) {
        runCatching {
            val heroUrl = dna.topArtist?.avatarUrl?.takeIf { it.isNotBlank() }
                ?: dna.topSong?.song?.coverUrl?.takeIf { it.isNotBlank() }
                ?: ""

            val heroBitmap = loadSoftwareBitmap(context, heroUrl)
            val fallbackLogo = BitmapFactory.decodeResource(context.resources, R.drawable.logo)

            val output = Bitmap.createBitmap(CARD_WIDTH, CARD_HEIGHT, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(output)
            drawWrappedCard(
                context = context,
                canvas = canvas,
                dna = dna,
                heroBitmap = heroBitmap ?: fallbackLogo
            )

            val shareDir = File(context.cacheDir, SHARE_DIR).apply { mkdirs() }
            val outFile = File(shareDir, SHARE_FILE)
            FileOutputStream(outFile).use { stream ->
                output.compress(Bitmap.CompressFormat.PNG, 95, stream)
            }
            output.recycle()

            FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                outFile
            )
        }
    }

    private suspend fun loadSoftwareBitmap(context: Context, url: String): Bitmap? {
        if (url.isBlank()) return null
        return runCatching {
            val request = ImageRequest.Builder(context)
                .data(url)
                .size(640, 640)
                .allowHardware(false)
                .build()
            val result = context.imageLoader.execute(request) as? SuccessResult ?: return null
            val drawable = result.drawable
            val w = drawable.intrinsicWidth.takeIf { it > 0 } ?: 512
            val h = drawable.intrinsicHeight.takeIf { it > 0 } ?: 512
            val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            val c = Canvas(bmp)
            drawable.setBounds(0, 0, w, h)
            drawable.draw(c)
            bmp
        }.getOrNull()
    }

    private fun drawWrappedCard(
        context: Context,
        canvas: Canvas,
        dna: WeeklyMusicDna,
        heroBitmap: Bitmap?
    ) {
        val w = CARD_WIDTH.toFloat()
        val h = CARD_HEIGHT.toFloat()
        val matteDark = Color.parseColor("#1B1B1B")

        // 1. Nền tối matte chủ đạo
        canvas.drawColor(matteDark)

        // 2. Dải màu cầu vồng / holographic phía trên lấy cảm hứng Spotify Wrapped
        val headerHeight = 820f
        val baseSweep = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = SweepGradient(
                w * 0.5f,
                headerHeight * 0.42f,
                intArrayOf(
                    Color.parseColor("#FF3CAC"),
                    Color.parseColor("#FF9A3C"),
                    Color.parseColor("#D5F47A"),
                    Color.parseColor("#00F5A0"),
                    Color.parseColor("#00D9F5"),
                    Color.parseColor("#784BA0"),
                    Color.parseColor("#FF3CAC")
                ),
                null
            )
        }
        canvas.drawRect(0f, 0f, w, headerHeight, baseSweep)

        // Các lớp quầng sáng & vòng sóng sặc sỡ tạo chiều sâu psychedelic
        val glowBlobs = listOf(
            Triple(w * 0.12f, headerHeight * 0.18f, Color.parseColor("#FF2E93")),
            Triple(w * 0.88f, headerHeight * 0.24f, Color.parseColor("#00F5A0")),
            Triple(w * 0.22f, headerHeight * 0.68f, Color.parseColor("#D5F47A")),
            Triple(w * 0.82f, headerHeight * 0.64f, Color.parseColor("#4D79FF"))
        )
        glowBlobs.forEach { (cx, cy, color) ->
            val clearHue = Color.argb(0, Color.red(color), Color.green(color), Color.blue(color))
            val blobPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = RadialGradient(
                    cx,
                    cy,
                    w * 0.48f,
                    intArrayOf(
                        Color.argb(190, Color.red(color), Color.green(color), Color.blue(color)),
                        clearHue
                    ),
                    floatArrayOf(0f, 1f),
                    Shader.TileMode.CLAMP
                )
            }
            canvas.drawCircle(cx, cy, w * 0.48f, blobPaint)
        }

        val wavePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 34f
        }
        val waveColors = intArrayOf(
            Color.argb(110, 213, 244, 122),
            Color.argb(105, 0, 245, 160),
            Color.argb(95, 255, 60, 172),
            Color.argb(95, 43, 134, 197)
        )
        waveColors.forEachIndexed { index, col ->
            wavePaint.color = col
            canvas.drawCircle(w * 0.5f, headerHeight * 0.46f, 290f + index * 92f, wavePaint)
        }

        // Chuyển mượt phần đáy header vào nền #1B1B1B (dùng alpha 0 của đúng màu matteDark để tránh vệt đen)
        val clearMatte = Color.argb(0, Color.red(matteDark), Color.green(matteDark), Color.blue(matteDark))
        val fadePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                0f,
                headerHeight * 0.45f,
                0f,
                headerHeight,
                intArrayOf(
                    clearMatte,
                    Color.argb(190, Color.red(matteDark), Color.green(matteDark), Color.blue(matteDark)),
                    matteDark
                ),
                floatArrayOf(0f, 0.72f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawRect(0f, headerHeight * 0.45f, w, headerHeight, fadePaint)

        // 3. Ảnh vuông trung tâm (#1 Artist hoặc #1 Song)
        val artSize = 576f
        val artLeft = (w - artSize) / 2f
        val artTop = 128f
        val artRect = RectF(artLeft, artTop, artLeft + artSize, artTop + artSize)

        val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(165, 0, 0, 0)
            setShadowLayer(42f, 0f, 18f, Color.argb(190, 0, 0, 0))
        }
        canvas.drawRoundRect(artRect, 24f, 24f, shadowPaint)

        val clipPath = Path().apply { addRoundRect(artRect, 24f, 24f, Path.Direction.CW) }
        canvas.save()
        canvas.clipPath(clipPath)
        if (heroBitmap != null) {
            val srcRect = centerCropRect(heroBitmap.width, heroBitmap.height)
            canvas.drawBitmap(heroBitmap, srcRect, artRect, Paint(Paint.FILTER_BITMAP_FLAG))
        } else {
            canvas.drawColor(Color.parseColor("#111514"))
        }
        canvas.restore()

        // 4. Bảng thống kê 2 cột kiểu Spotify Wrapped
        val labelColor = Color.parseColor("#E1D9D5")
        val accentPeach = Color.parseColor("#F49C84")
        val accentLime = Color.parseColor("#D5F47A")

        val labelPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = labelColor
            textSize = 31f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        val itemPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = accentPeach
            textSize = 40f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        val metricValuePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = accentPeach
            textSize = 66f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }

        val leftX = 76f
        val rightX = 562f
        val colWidth = 442f
        val listHeaderY = 890f

        canvas.drawText(context.getString(R.string.dna_card_top_artists), leftX, listHeaderY, labelPaint)
        canvas.drawText(context.getString(R.string.dna_card_top_songs), rightX, listHeaderY, labelPaint)

        val artists = dna.topArtists.take(5)
        val songs = dna.topSongs.take(5)
        for (i in 0 until 5) {
            val rowY = listHeaderY + 72f + i * 66f
            artists.getOrNull(i)?.let { artist ->
                val text = TextUtils.ellipsize("${i + 1}  ${artist.artistName}", itemPaint, colWidth, TextUtils.TruncateAt.END).toString()
                canvas.drawText(text, leftX, rowY, itemPaint)
            }
            songs.getOrNull(i)?.let { songEntry ->
                val text = TextUtils.ellipsize("${i + 1}  ${songEntry.song.title}", itemPaint, colWidth, TextUtils.TruncateAt.END).toString()
                canvas.drawText(text, rightX, rowY, itemPaint)
            }
        }

        // 5. Hàng chỉ số dưới: Số phút đã nghe & Thể loại nghe nhiều nhất
        val metricsLabelY = 1410f
        canvas.drawText(context.getString(R.string.dna_card_minutes), leftX, metricsLabelY, labelPaint)
        canvas.drawText(context.getString(R.string.dna_card_top_genre), rightX, metricsLabelY, labelPaint)

        val currentLocale = context.resources.configuration.locales[0] ?: Locale.getDefault()
        val numberFormatter = NumberFormat.getNumberInstance(currentLocale)
        val minutesDisplay = when {
            dna.totalMinutes > 0L -> numberFormatter.format(dna.totalMinutes)
            dna.totalSeconds > 0L -> "< 1"
            else -> numberFormatter.format(dna.totalPlays)
        }
        val multiGenreLabel = context.getString(R.string.dna_multi_genre)
        val topGenreDisplay = TextUtils.ellipsize(
            dna.topGenre?.genre?.ifBlank { multiGenreLabel } ?: multiGenreLabel,
            metricValuePaint,
            colWidth,
            TextUtils.TruncateAt.END
        ).toString()

        val metricValY = metricsLabelY + 92f
        canvas.drawText(minutesDisplay, leftX, metricValY, metricValuePaint)
        canvas.drawText(topGenreDisplay, rightX, metricValY, metricValuePaint)

        // 6. Footer thương hiệu GrandSoniq
        val footerCenterY = h - 135f
        val badgeRadius = 44f
        val badgePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = accentLime }
        canvas.drawCircle(leftX + badgeRadius, footerCenterY, badgeRadius, badgePaint)

        // Vẽ 3 vạch sóng âm đặc trưng bên trong badge
        val barPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = matteDark
            strokeWidth = 9f
            strokeCap = Paint.Cap.ROUND
        }
        val cx = leftX + badgeRadius
        canvas.drawLine(cx - 18f, footerCenterY - 12f, cx - 18f, footerCenterY + 12f, barPaint)
        canvas.drawLine(cx, footerCenterY - 22f, cx, footerCenterY + 22f, barPaint)
        canvas.drawLine(cx + 18f, footerCenterY - 14f, cx + 18f, footerCenterY + 14f, barPaint)

        val brandPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = accentPeach
            textSize = 34f
            letterSpacing = 0.08f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            textAlign = Paint.Align.RIGHT
        }
        val brandLine = if (dna.weekRangeLabel.isNotBlank()) {
            "GRANDSONIQ · MUSIC DNA (${dna.weekRangeLabel})"
        } else {
            "GRANDSONIQ · MUSIC DNA"
        }
        canvas.drawText(brandLine, w - 76f, footerCenterY + 12f, brandPaint)
    }

    private fun centerCropRect(srcW: Int, srcH: Int): Rect {
        val side = minOf(srcW, srcH)
        val x = (srcW - side) / 2
        val y = (srcH - side) / 2
        return Rect(x, y, x + side, y + side)
    }
}
