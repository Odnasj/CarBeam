package dev.caraalink.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import androidx.core.content.ContextCompat
import java.util.concurrent.ConcurrentHashMap

/**
 * Resolves real installed app launcher icons via [android.content.pm.PackageManager]
 * (scoped strictly to packages declared in AndroidManifest `<queries>` and user shortcuts),
 * falling back cleanly to multicolor brand vector drawables when an app is not installed.
 */
object AppIconResolver {
    private val iconCache = ConcurrentHashMap<String, Bitmap>()

    fun resolveAppIconBitmap(context: Context, packageName: String?): Bitmap? {
        if (packageName.isNullOrBlank()) return null
        iconCache[packageName]?.let { return it }
        val drawable = runCatching { context.packageManager.getApplicationIcon(packageName) }.getOrNull()
            ?: return null
        val bmp = drawableToBitmap(drawable, sizePx = 128) ?: return null
        iconCache[packageName] = bmp
        return bmp
    }

    fun resolveDrawable(context: Context, packageName: String?, fallbackDrawableRes: Int): Drawable? {
        if (!packageName.isNullOrBlank()) {
            val installed = runCatching { context.packageManager.getApplicationIcon(packageName) }.getOrNull()
            if (installed != null) return installed
        }
        return ContextCompat.getDrawable(context, fallbackDrawableRes)
    }

    fun clearCache() {
        iconCache.clear()
    }

    private fun drawableToBitmap(drawable: Drawable, sizePx: Int): Bitmap? {
        if (drawable is BitmapDrawable && drawable.bitmap != null && !drawable.bitmap.isRecycled) {
            return drawable.bitmap
        }
        val w = drawable.intrinsicWidth.takeIf { it > 0 } ?: sizePx
        val h = drawable.intrinsicHeight.takeIf { it > 0 } ?: sizePx
        val targetW = w.coerceIn(64, sizePx)
        val targetH = h.coerceIn(64, sizePx)
        val bitmap = Bitmap.createBitmap(targetW, targetH, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        drawable.setBounds(0, 0, canvas.width, canvas.height)
        drawable.draw(canvas)
        return bitmap
    }
}
