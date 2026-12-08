package io.github.thecasualdevuk.onedownloader.download

import android.content.ContentValues
import android.content.Context
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.annotation.RequiresApi
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.OutputStream

/**
 * Default storage: `OneDownloader` (root of Downloads on API 29+, or public Downloads on older).
 *
 * API 29+: MediaStore Downloads with a relative path, no storage permission needed.
 * API 24-28: the public Downloads directory, using WRITE_EXTERNAL_STORAGE.
 * Creates platform-specific subfolders (Instagram/, twitter-X/) within the root.
 */
class MediaStoreStorage(context: Context) : DownloadStorage {

    private val resolver = context.contentResolver

    private val legacyDir: File
        get() = File(
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
            LEGACY_SUB_FOLDER
        )

    override fun exists(name: String): Boolean {
        val (platform, fileName) = parsePath(name)
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            queryExists(platform, fileName)
        } else {
            File(legacyDir, name).exists()
        }
    }

    override fun create(name: String, mimeType: String): DownloadTarget {
        val (platform, fileName) = parsePath(name)
        val relativePath = "${RELATIVE_PATH}$platform/"

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, fileName)
                put(MediaStore.Downloads.MIME_TYPE, mimeType)
                put(MediaStore.Downloads.RELATIVE_PATH, relativePath)
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
            val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: throw IOException("Could not create \"$fileName\" in $platform folder.")
            return DownloadTarget.MediaStore(uri)
        }

        val dir = File(legacyDir, platform)
        if (!dir.exists() && !dir.mkdirs()) {
            throw IOException("Could not create the $platform download folder.")
        }
        return DownloadTarget.LegacyFile(File(dir, fileName))
    }

    override fun openOutput(target: DownloadTarget): OutputStream = when (target) {
        is DownloadTarget.MediaStore -> resolver.openOutputStream(target.uri, "w")
            ?: throw IOException("Could not open the destination file for writing.")
        is DownloadTarget.LegacyFile -> FileOutputStream(target.file)
        else -> throw IOException("Invalid download target.")
    }

    override fun complete(target: DownloadTarget) {
        if (target is DownloadTarget.MediaStore && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.Downloads.IS_PENDING, 0)
            }
            resolver.update(target.uri, values, null, null)
        }
    }

    override fun abort(target: DownloadTarget) {
        when (target) {
            is DownloadTarget.MediaStore -> runCatching { resolver.delete(target.uri, null, null) }
            is DownloadTarget.LegacyFile -> target.file.delete()
            else -> Unit
        }
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    private fun queryExists(platform: String, fileName: String): Boolean {
        val relativePath = "${RELATIVE_PATH}$platform/"
        val selection =
            "${MediaStore.Downloads.DISPLAY_NAME}=? AND ${MediaStore.Downloads.RELATIVE_PATH}=?"
        return resolver.query(
            MediaStore.Downloads.EXTERNAL_CONTENT_URI,
            arrayOf(MediaStore.Downloads._ID),
            selection,
            arrayOf(fileName, relativePath),
            null
        )?.use { cursor -> cursor.moveToFirst() } ?: false
    }

    private fun parsePath(name: String): Pair<String, String> {
        val idx = name.indexOf('/')
        if (idx > 0) {
            return name.substring(0, idx) to name.substring(idx + 1)
        }
        // Fallback: if no platform prefix, use Instagram as default
        return "Instagram" to name
    }

    companion object {
        const val DEFAULT_FOLDER = "OneDownloader"
        private const val LEGACY_SUB_FOLDER = "OneDownloader"
        private val RELATIVE_PATH = "${Environment.DIRECTORY_DOWNLOADS}/$LEGACY_SUB_FOLDER/"
    }
}