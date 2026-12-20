package ru.health360.app

import android.net.Uri

/** Separate, narrowly scoped temporary report URI authority. */
class ReportFileProvider : androidx.core.content.FileProvider() {
    override fun getType(uri: Uri): String? {
        // Resolve through FileProvider first, including its path boundary checks.
        val resolved = super.getType(uri)
        return if (uri.lastPathSegment?.endsWith(".csv", ignoreCase = true) == true) "text/csv" else resolved
    }
}
