package ru.health360.app.reminders

import android.content.Context
import android.graphics.Bitmap
import androidx.core.graphics.drawable.toBitmap

/** Preserve the original launcher artwork in the notification card, where supported.
 * Android still controls the monochrome status-bar icon and card layout.
 */
internal object NotificationArtwork {
    fun originalIcon(context: Context): Bitmap? = runCatching {
        val size = (48 * context.resources.displayMetrics.density).toInt().coerceIn(48, 256)
        context.applicationInfo.loadIcon(context.packageManager).toBitmap(size, size, Bitmap.Config.ARGB_8888)
    }.getOrNull()
}
