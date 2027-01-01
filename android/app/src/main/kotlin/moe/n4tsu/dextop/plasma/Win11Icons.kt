package moe.n4tsu.dextop.plasma

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Shader
import android.util.LruCache
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.caverock.androidsvg.SVG
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.roundToInt

/**
 * Loader & cache for open-source Windows 11 style SVG icons bundled under
 * `assets/win11/icons/<name>.svg`, plus a smooth procedural Bloom wallpaper renderer.
 */
internal object Win11Icons {
    private val svgCache = ConcurrentHashMap<String, SVG?>()
    private val bitmapCache = object : LruCache<String, Bitmap>(64) {}

    private fun loadSvg(context: Context, name: String): SVG? {
        svgCache[name]?.let { return it }
        if (svgCache.containsKey(name)) return null
        val parsed = runCatching {
            SVG.getFromAsset(context.assets, "win11/icons/$name.svg")
        }.getOrNull()
        svgCache[name] = parsed
        return parsed
    }

    fun renderBitmap(context: Context, name: String, sizePx: Int): Bitmap? {
        val px = sizePx.coerceIn(16, 256)
        val key = "$name@$px"
        synchronized(bitmapCache) { bitmapCache.get(key) }?.let { return it }
        val svg = loadSvg(context, name) ?: return null
        val bmp = runCatching {
            val out = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(out)
            svg.setDocumentWidth(px.toFloat())
            svg.setDocumentHeight(px.toFloat())
            svg.renderToCanvas(canvas)
            out
        }.getOrNull() ?: return null
        synchronized(bitmapCache) { bitmapCache.put(key, bmp) }
        return bmp
    }

    @Composable
    fun Icon(
        name: String,
        size: Dp = 24.dp,
        modifier: Modifier = Modifier,
        tintFallback: Color = Color(0xFF60CDFF),
    ) {
        val context = LocalContext.current
        val px = with(LocalDensity.current) { size.toPx().roundToInt().coerceAtLeast(16) }
        val bitmap = remember(name, px) { renderBitmap(context, name, px) }
        if (bitmap != null) {
            Image(
                bitmap = bitmap.asImageBitmap(),
                contentDescription = name,
                modifier = modifier.size(size),
            )
        } else if (name == "start") {
            Canvas(modifier.size(size)) {
                val gap = this.size.width * 0.06f
                val cell = (this.size.width - gap) / 2f
                val r = CornerRadius(cell * 0.16f, cell * 0.16f)
                drawRoundRect(Color(0xFF60CDFF), Offset(0f, 0f), Size(cell, cell), r)
                drawRoundRect(Color(0xFF39B2FA), Offset(cell + gap, 0f), Size(cell, cell), r)
                drawRoundRect(Color(0xFF1F93F4), Offset(0f, cell + gap), Size(cell, cell), r)
                drawRoundRect(Color(0xFF0078D4), Offset(cell + gap, cell + gap), Size(cell, cell), r)
            }
        } else {
            val fallbackSym = when (name) {
                "this_pc" -> "desktop_windows"
                "explorer", "folder", "documents", "downloads", "music", "pictures", "videos" -> "folder"
                "drive_c" -> "storage"
                "settings" -> "settings"
                "task_manager" -> "monitoring"
                "widgets" -> "widgets"
                "search" -> "search"
                "power" -> "power_settings_new"
                else -> "apps"
            }
            Sym(fallbackSym, tintFallback, size, filled = true, modifier = modifier)
        }
    }

    /**
     * Smooth procedural Windows 11 Bloom wallpaper (dark & light) with layered translucent
     * ribbon petals so there is zero banding and no external binary download required.
     */
    fun loadWallpaperBitmap(context: Context, dark: Boolean, width: Int, height: Int): Bitmap? {
        val w = width.coerceAtLeast(1)
        val h = height.coerceAtLeast(1)
        return runCatching {
            val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap)
            val wf = w.toFloat()
            val hf = h.toFloat()
            val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG)

            // Base backdrop
            paint.shader = LinearGradient(
                0f, 0f, wf, hf,
                if (dark) intArrayOf(0xFF070F24.toInt(), 0xFF091B42.toInt(), 0xFF040A1A.toInt())
                else intArrayOf(0xFFCDE2FA.toInt(), 0xFFE6EFFA.toInt(), 0xFFB8D4F8.toInt()),
                floatArrayOf(0f, 0.5f, 1f),
                Shader.TileMode.CLAMP,
            )
            canvas.drawRect(0f, 0f, wf, hf, paint)

            // Ambient bloom glow behind the center flower
            val cx = wf * 0.5f
            val cy = hf * 0.52f
            paint.shader = RadialGradient(
                cx, cy, minOf(wf, hf) * 0.62f,
                if (dark) intArrayOf(0x881A5CE0.toInt(), 0x440D328A.toInt(), 0x00040A1A)
                else intArrayOf(0xAAFFFFFF.toInt(), 0x666DBBFF.toInt(), 0x00CDE2FA),
                floatArrayOf(0f, 0.45f, 1f),
                Shader.TileMode.CLAMP,
            )
            canvas.drawRect(0f, 0f, wf, hf, paint)

            // Draw layered bloom petals (subtle soft blur on petal edges)
            val petalBlur = BlurMaskFilter((minOf(wf, hf) * 0.012f).coerceAtLeast(2f), BlurMaskFilter.Blur.NORMAL)
            fun petal(angleDeg: Float, rx: Float, ry: Float, c0: Int, c1: Int) {
                canvas.save()
                canvas.translate(cx, cy + hf * 0.04f)
                canvas.rotate(angleDeg)
                val path = Path().apply {
                    moveTo(0f, ry * 0.55f)
                    cubicTo(-rx * 0.95f, ry * 0.12f, -rx * 0.72f, -ry * 0.95f, 0f, -ry)
                    cubicTo(rx * 0.72f, -ry * 0.95f, rx * 0.95f, ry * 0.12f, 0f, ry * 0.55f)
                    close()
                }
                paint.maskFilter = petalBlur
                paint.shader = LinearGradient(-rx * 0.4f, ry * 0.4f, rx * 0.4f, -ry, c0, c1, Shader.TileMode.CLAMP)
                canvas.drawPath(path, paint)
                paint.maskFilter = null
                paint.style = Paint.Style.STROKE
                paint.strokeWidth = (minOf(wf, hf) * 0.0028f).coerceAtLeast(1.2f)
                paint.shader = null
                paint.color = if (dark) 0x337CE0FF else 0x55FFFFFF
                canvas.drawPath(path, paint)
                paint.style = Paint.Style.FILL
                canvas.restore()
            }

            val unit = minOf(wf, hf)
            if (dark) {
                petal(-42f, unit * 0.28f, unit * 0.40f, 0xCC0A2C78.toInt(), 0xE62E88FF.toInt())
                petal(42f, unit * 0.28f, unit * 0.40f, 0xCC082463.toInt(), 0xE61F6FEA.toInt())
                petal(-20f, unit * 0.23f, unit * 0.43f, 0xD90E3BA6.toInt(), 0xEB58C2FF.toInt())
                petal(20f, unit * 0.23f, unit * 0.43f, 0xD91042B5.toInt(), 0xEB3FA9FF.toInt())
                petal(0f, unit * 0.18f, unit * 0.36f, 0xCC1248C2.toInt(), 0xF078DCFF.toInt())
            } else {
                petal(-42f, unit * 0.28f, unit * 0.40f, 0xCC2176E8.toInt(), 0xEE75C8FF.toInt())
                petal(42f, unit * 0.28f, unit * 0.40f, 0xCC1862CC.toInt(), 0xEE5FB6FF.toInt())
                petal(-20f, unit * 0.23f, unit * 0.43f, 0xDD0B5ED7.toInt(), 0xF299DCFF.toInt())
                petal(20f, unit * 0.23f, unit * 0.43f, 0xDD1A6FE8.toInt(), 0xF284D1FF.toInt())
                petal(0f, unit * 0.18f, unit * 0.36f, 0xDD2E83F5.toInt(), 0xF5BCEBFF.toInt())
            }

            // Soft vignette near bottom edge for taskbar contrast
            paint.shader = LinearGradient(
                0f, hf * 0.72f, 0f, hf,
                intArrayOf(0x00000000, if (dark) 0x55000000 else 0x22000000),
                null,
                Shader.TileMode.CLAMP,
            )
            canvas.drawRect(0f, hf * 0.72f, wf, hf, paint)
            bitmap
        }.getOrNull()
    }
}
