package com.example.ui.components

import android.graphics.Bitmap
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toArgb
import com.example.core.settings.ThemeMode
import com.example.core.settings.VisualSkin
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.LinkedHashMap
import kotlin.math.sqrt

/**
 * Immutable cache key for pre-blurred ambient backdrop bitmaps.
 */
data class SoftwareBlurKey(
    val themeMode: ThemeMode,
    val isDark: Boolean,
    val isAmoled: Boolean,
    val visualSkin: VisualSkin,
    val bgTopArgb: Int,
    val bgBottomArgb: Int,
    val primaryArgb: Int,
    val secondaryArgb: Int,
    val tealArgb: Int
)

/**
 * Pure-Kotlin software blur engine for ambient background layers.
 *
 * Generates a tiny (96x96) downscaled gradient bitmap seeded from theme colors and runs a
 * multi-pass separable box blur off the main thread on [Dispatchers.Default].
 * The resulting [ImageBitmap] is cached in a bounded LRU map so scrolling runs with zero
 * per-frame allocation and zero OOM risk.
 *
 * IMPORTANT: Never apply blur to text or icon layers; use strictly behind crisp cards.
 */
object SoftwareBlur {
    private const val BITMAP_SIZE = 96
    private const val MAX_CACHE_ENTRIES = 8
    private const val BLUR_RADIUS = 8
    private const val BLUR_PASSES = 3

    private val cacheLock = Any()
    private val bitmapCache = object : LinkedHashMap<SoftwareBlurKey, ImageBitmap>(MAX_CACHE_ENTRIES, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<SoftwareBlurKey, ImageBitmap>?): Boolean {
            return size > MAX_CACHE_ENTRIES
        }
    }

    fun getCached(key: SoftwareBlurKey): ImageBitmap? = synchronized(cacheLock) {
        bitmapCache[key]
    }

    suspend fun getOrRender(key: SoftwareBlurKey): ImageBitmap = withContext(Dispatchers.Default) {
        getCached(key)?.let { return@withContext it }
        val rendered = renderBlurredBackdrop(key)
        synchronized(cacheLock) {
            bitmapCache[key] = rendered
        }
        rendered
    }

    private fun renderBlurredBackdrop(key: SoftwareBlurKey): ImageBitmap {
        val w = BITMAP_SIZE
        val h = BITMAP_SIZE
        val pixels = IntArray(w * h)

        val topR = (key.bgTopArgb ushr 16) and 0xFF
        val topG = (key.bgTopArgb ushr 8) and 0xFF
        val topB = key.bgTopArgb and 0xFF

        val botR = (key.bgBottomArgb ushr 16) and 0xFF
        val botG = (key.bgBottomArgb ushr 8) and 0xFF
        val botB = key.bgBottomArgb and 0xFF

        val priR = (key.primaryArgb ushr 16) and 0xFF
        val priG = (key.primaryArgb ushr 8) and 0xFF
        val priB = key.primaryArgb and 0xFF

        val secR = (key.secondaryArgb ushr 16) and 0xFF
        val secG = (key.secondaryArgb ushr 8) and 0xFF
        val secB = key.secondaryArgb and 0xFF

        val tealR = (key.tealArgb ushr 16) and 0xFF
        val tealG = (key.tealArgb ushr 8) and 0xFF
        val tealB = key.tealArgb and 0xFF

        val orbStrength = when {
            key.isAmoled -> 0.24f
            key.isDark -> 0.30f
            else -> 0.22f
        }

        for (y in 0 until h) {
            val fy = y.toFloat() / (h - 1).coerceAtLeast(1)
            val baseR = topR + (botR - topR) * fy
            val baseG = topG + (botG - topG) * fy
            val baseB = topB + (botB - topB) * fy

            for (x in 0 until w) {
                val fx = x.toFloat() / (w - 1).coerceAtLeast(1)

                var r = baseR
                var g = baseG
                var b = baseB

                // Top-left primary ambient orb
                val w1 = radialFalloff(fx, fy, 0.16f, 0.14f, 0.48f) * orbStrength
                r = lerp(r, priR.toFloat(), w1)
                g = lerp(g, priG.toFloat(), w1)
                b = lerp(b, priB.toFloat(), w1)

                // Mid-right teal ambient orb
                val w2 = radialFalloff(fx, fy, 0.86f, 0.42f, 0.42f) * (orbStrength * 0.78f)
                r = lerp(r, tealR.toFloat(), w2)
                g = lerp(g, tealG.toFloat(), w2)
                b = lerp(b, tealB.toFloat(), w2)

                // Bottom-left indigo/secondary ambient orb
                val w3 = radialFalloff(fx, fy, 0.24f, 0.86f, 0.46f) * (orbStrength * 0.88f)
                r = lerp(r, secR.toFloat(), w3)
                g = lerp(g, secG.toFloat(), w3)
                b = lerp(b, secB.toFloat(), w3)

                val ir = r.toInt().coerceIn(0, 255)
                val ig = g.toInt().coerceIn(0, 255)
                val ib = b.toInt().coerceIn(0, 255)
                pixels[y * w + x] = (0xFF shl 24) or (ir shl 16) or (ig shl 8) or ib
            }
        }

        val scratch = IntArray(w * h)
        repeat(BLUR_PASSES) {
            boxBlurHorizontal(pixels, scratch, w, h, BLUR_RADIUS)
            boxBlurVertical(scratch, pixels, w, h, BLUR_RADIUS)
        }

        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        bmp.setPixels(pixels, 0, w, 0, 0, w, h)
        return bmp.asImageBitmap()
    }

    private fun radialFalloff(x: Float, y: Float, cx: Float, cy: Float, radius: Float): Float {
        val dx = x - cx
        val dy = y - cy
        val d = sqrt(dx * dx + dy * dy)
        val t = (1f - d / radius).coerceIn(0f, 1f)
        return t * t
    }

    private fun lerp(a: Float, b: Float, t: Float): Float = a + (b - a) * t

    private fun boxBlurHorizontal(src: IntArray, dst: IntArray, w: Int, h: Int, radius: Int) {
        val div = radius * 2 + 1
        for (y in 0 until h) {
            val rowOff = y * w
            var rSum = 0
            var gSum = 0
            var bSum = 0
            for (i in -radius..radius) {
                val p = src[rowOff + i.coerceIn(0, w - 1)]
                rSum += (p ushr 16) and 0xFF
                gSum += (p ushr 8) and 0xFF
                bSum += p and 0xFF
            }
            for (x in 0 until w) {
                dst[rowOff + x] = (0xFF shl 24) or
                    ((rSum / div) shl 16) or
                    ((gSum / div) shl 8) or
                    (bSum / div)
                val addIdx = (x + radius + 1).coerceIn(0, w - 1)
                val remIdx = (x - radius).coerceIn(0, w - 1)
                val pAdd = src[rowOff + addIdx]
                val pRem = src[rowOff + remIdx]
                rSum += ((pAdd ushr 16) and 0xFF) - ((pRem ushr 16) and 0xFF)
                gSum += ((pAdd ushr 8) and 0xFF) - ((pRem ushr 8) and 0xFF)
                bSum += (pAdd and 0xFF) - (pRem and 0xFF)
            }
        }
    }

    private fun boxBlurVertical(src: IntArray, dst: IntArray, w: Int, h: Int, radius: Int) {
        val div = radius * 2 + 1
        for (x in 0 until w) {
            var rSum = 0
            var gSum = 0
            var bSum = 0
            for (i in -radius..radius) {
                val p = src[i.coerceIn(0, h - 1) * w + x]
                rSum += (p ushr 16) and 0xFF
                gSum += (p ushr 8) and 0xFF
                bSum += p and 0xFF
            }
            for (y in 0 until h) {
                dst[y * w + x] = (0xFF shl 24) or
                    ((rSum / div) shl 16) or
                    ((gSum / div) shl 8) or
                    (bSum / div)
                val addIdx = (y + radius + 1).coerceIn(0, h - 1)
                val remIdx = (y - radius).coerceIn(0, h - 1)
                val pAdd = src[addIdx * w + x]
                val pRem = src[remIdx * w + x]
                rSum += ((pAdd ushr 16) and 0xFF) - ((pRem ushr 16) and 0xFF)
                gSum += ((pAdd ushr 8) and 0xFF) - ((pRem ushr 8) and 0xFF)
                bSum += (pAdd and 0xFF) - (pRem and 0xFF)
            }
        }
    }
}

@Composable
fun rememberAmbientBlurredBackdrop(
    themeMode: ThemeMode,
    isDark: Boolean,
    visualSkin: VisualSkin,
    bgTop: Color,
    bgBottom: Color,
    primary: Color,
    secondary: Color,
    teal: Color
): ImageBitmap? {
    val key = remember(themeMode, isDark, visualSkin, bgTop, bgBottom, primary, secondary, teal) {
        SoftwareBlurKey(
            themeMode = themeMode,
            isDark = isDark,
            isAmoled = themeMode == ThemeMode.AMOLED_BLACK,
            visualSkin = visualSkin,
            bgTopArgb = bgTop.toArgb(),
            bgBottomArgb = bgBottom.toArgb(),
            primaryArgb = primary.toArgb(),
            secondaryArgb = secondary.toArgb(),
            tealArgb = teal.toArgb()
        )
    }
    var bitmap by remember(key) { mutableStateOf(SoftwareBlur.getCached(key)) }
    LaunchedEffect(key) {
        if (bitmap == null) {
            bitmap = SoftwareBlur.getOrRender(key)
        }
    }
    return bitmap
}
