package dev.codearts.mobile

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import java.io.File
import java.io.IOException

/** Exports the safe route inventory, never the inspected JavaScript bundles. */
internal object CodeArtsWebUiInventoryExporter {
    const val DISPLAY_NAME = "codearts-web-ui-api-inventory.txt"
    private const val RELATIVE_DIRECTORY = "CodeArtsAndroid/"
    private const val MAX_REPORT_BYTES = 64 * 1024

    fun exportToDownloads(context: Context, report: String): String? {
        val bytes = report.toByteArray(Charsets.UTF_8)
        if (bytes.isEmpty() || bytes.size > MAX_REPORT_BYTES) return null
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            exportWithMediaStore(context, bytes)
        } else {
            exportToAppDownloads(context, bytes)
        }
    }

    private fun exportWithMediaStore(context: Context, bytes: ByteArray): String? {
        val resolver = context.contentResolver
        val relativePath = Environment.DIRECTORY_DOWNLOADS + "/" + RELATIVE_DIRECTORY
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, DISPLAY_NAME)
            put(MediaStore.MediaColumns.MIME_TYPE, "text/plain")
            put(MediaStore.MediaColumns.RELATIVE_PATH, relativePath)
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        var uri = findExistingDownload(context, relativePath)
        if (uri == null) {
            uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: return null
        } else {
            resolver.update(uri, values, null, null)
        }

        return try {
            resolver.openOutputStream(uri, "wt")?.use { output ->
                output.write(bytes)
                output.flush()
            } ?: throw IOException("Unable to open the Web UI inventory download")
            val completed = ContentValues().apply {
                put(MediaStore.MediaColumns.IS_PENDING, 0)
            }
            resolver.update(uri, completed, null, null)
            "Downloads/$RELATIVE_DIRECTORY$DISPLAY_NAME"
        } catch (_: Exception) {
            runCatching { resolver.delete(uri, null, null) }
            null
        }
    }

    private fun findExistingDownload(context: Context, relativePath: String) =
        runCatching {
            context.contentResolver.query(
                MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                arrayOf(MediaStore.MediaColumns._ID),
                "${MediaStore.MediaColumns.DISPLAY_NAME}=? AND ${MediaStore.MediaColumns.RELATIVE_PATH}=?",
                arrayOf(DISPLAY_NAME, relativePath),
                null,
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    ContentUris.withAppendedId(
                        MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                        cursor.getLong(0),
                    )
                } else null
            }
        }.getOrNull()

    private fun exportToAppDownloads(context: Context, bytes: ByteArray): String? =
        runCatching {
            val base = context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)
                ?: throw IOException("App-specific Downloads directory is unavailable")
            val directory = File(base, "CodeArtsAndroid").apply {
                if (!exists() && !mkdirs()) throw IOException("Unable to create inventory export directory")
            }
            File(directory, DISPLAY_NAME).writeBytes(bytes)
            File(directory, DISPLAY_NAME).absolutePath
        }.getOrNull()
}
