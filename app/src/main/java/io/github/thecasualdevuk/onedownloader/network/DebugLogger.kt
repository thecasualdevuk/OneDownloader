package io.github.thecasualdevuk.onedownloader.network

import android.content.ContentResolver
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Log
import androidx.annotation.RequiresApi
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Optional rolling debug log written to `Download/OneDownloader/debug_YYYYMMDD.log`.
 *
 * One file per day: every fetch appends to the same file, so the user shares a
 * single log instead of collecting one file per execution. Logging is disabled
 * unless "Save Debug Logs" is enabled in Settings.
 *
 * On Android 10+ the entry is handled through MediaStore because direct writes
 * to the public Download folder are blocked by scoped storage. Older devices
 * append to a plain file, and the app-specific folder is the last resort.
 */
class DebugLogger(context: Context, private val enabled: Boolean) {

    companion object {
        private const val TAG = "OneDownloaderLog"
        private const val FLUSH_THRESHOLD = 2_048
        private const val LOG_DIR = "OneDownloader"
    }

    private val timeFormat = SimpleDateFormat("HH:mm:ss.SSS", Locale.US)
    private val buffer = StringBuilder()
    private val lock = Any()

    private var stream: OutputStream? = null
    private var logPath: String? = null

    init {
        if (enabled) {
            open(context.applicationContext)
            log("session", "----- new fetch -----")
            log("session", "Log file: ${logPath ?: "unavailable"}")
        }
    }

    val path: String?
        get() = logPath

    private fun open(context: Context) {
        val fileName = "debug_${SimpleDateFormat("yyyyMMdd", Locale.US).format(Date())}.log"

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val opened = openInMediaStore(context, fileName)
            if (opened != null) {
                stream = opened
                logPath = "Download/$LOG_DIR/$fileName"
                return
            }
        }

        val publicDir = File(
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
            LOG_DIR
        )
        openInDir(publicDir, fileName)?.let {
            stream = it
            logPath = "Download/$LOG_DIR/$fileName"
            return
        }

        val privateDir = File(context.getExternalFilesDir(null) ?: context.filesDir, "logs")
        openInDir(privateDir, fileName)?.let {
            stream = it
            logPath = File(privateDir, fileName).absolutePath
        }
    }

    /** Appends to today's log, creating it in the Downloads collection when needed. */
    @RequiresApi(Build.VERSION_CODES.Q)
    private fun openInMediaStore(context: Context, fileName: String): OutputStream? {
        return try {
            val collection = MediaStore.Downloads.EXTERNAL_CONTENT_URI
            val resolver = context.contentResolver
            val relativePath = "${Environment.DIRECTORY_DOWNLOADS}/$LOG_DIR"

            // Match today's clean name plus any deduplicated copies MediaStore may
            // have created earlier (debug_YYYYMMDD-1.log, ...). Without storage
            // permissions MediaStore only lists files this app itself owns, so a
            // log left behind by a previous install is invisible here; appending to
            // the newest owned copy then beats stacking a new file on every fetch.
            // "_" inside the stem is a LIKE wildcard but only ever matches our own
            // digit-only names, so escaping is unnecessary.
            val stem = fileName.substringBeforeLast('.')
            val existing = resolver.query(
                collection,
                arrayOf(
                    MediaStore.Downloads._ID,
                    MediaStore.Downloads.DISPLAY_NAME,
                    MediaStore.Downloads.RELATIVE_PATH
                ),
                "${MediaStore.Downloads.DISPLAY_NAME} LIKE ?",
                arrayOf("$stem%"),
                null
            )?.use { cursor ->
                var exact: Uri? = null
                var newest: Uri? = null
                var newestId = Long.MIN_VALUE
                while (cursor.moveToNext()) {
                    val id = cursor.getLong(0)
                    val name = cursor.getString(1).orEmpty()
                    val path = cursor.getString(2)?.trimEnd('/').orEmpty()
                    if (!path.equals(relativePath, ignoreCase = true)) continue
                    val uri = ContentUris.withAppendedId(collection, id)
                    if (name.equals(fileName, ignoreCase = true)) {
                        if (exact == null) exact = uri
                    } else if (id > newestId) {
                        newestId = id
                        newest = uri
                    }
                }
                exact ?: newest
            }

            if (existing != null) {
                Log.i(TAG, "Found existing log row: $existing")
                openAppendStream(resolver, existing)?.let {
                    Log.i(TAG, "Appending to the existing log file")
                    return it
                }
                Log.i(TAG, "Existing log could not be opened; creating a new file")
            } else {
                Log.i(TAG, "No owned log row for today; creating $fileName")
            }

            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, fileName)
                put(MediaStore.Downloads.MIME_TYPE, "text/plain")
                put(MediaStore.Downloads.RELATIVE_PATH, relativePath)
                put(MediaStore.Downloads.IS_PENDING, 0)
            }
            val created = resolver.insert(collection, values) ?: return null
            resolver.openOutputStream(created, "wa")
        } catch (e: Exception) {
            Log.e(TAG, "MediaStore log unavailable: ${e.message}")
            null
        }
    }

    /**
     * Opens an existing log row for appending. MediaStore append mode ("wa") is
     * tried first; devices that reject it fall back to restoring the current
     * content through a truncate-and-rewrite, which every provider supports.
     * Returns null when the row cannot be opened at all.
     */
    private fun openAppendStream(resolver: ContentResolver, existing: Uri): OutputStream? {
        runCatching { resolver.openOutputStream(existing, "wa") }.getOrNull()?.let { return it }

        // Deterministic fallback: keep the old bytes, truncate, restore them, and
        // keep the stream so subsequent flushes continue at the end.
        var stream: OutputStream? = null
        return try {
            val previous = resolver.openInputStream(existing)?.use { it.readBytes() }
                ?: return null
            stream = resolver.openOutputStream(existing, "wt") ?: return null
            stream.write(previous)
            stream.flush()
            stream
        } catch (e: Exception) {
            runCatching { stream?.close() }
            Log.e(TAG, "MediaStore append unavailable: ${e.javaClass.simpleName}: ${e.message}")
            null
        }
    }

    private fun openInDir(dir: File, fileName: String): OutputStream? {
        return try {
            if (!dir.exists() && !dir.mkdirs()) return null
            FileOutputStream(File(dir, fileName), true)
        } catch (e: Exception) {
            Log.e(TAG, "File log unavailable in ${dir.path}: ${e.message}")
            null
        }
    }

    fun log(tag: String, message: String) {
        if (!enabled) return
        append("[$tag] $message")
        Log.d(TAG, "[$tag] $message")
    }

    fun logError(tag: String, message: String, throwable: Throwable? = null) {
        if (!enabled) return
        val detail = throwable?.let { " (${it.javaClass.simpleName}: ${it.message})" } ?: ""
        append("[$tag] ERROR: $message$detail")
        Log.e(TAG, "[$tag] $message", throwable)
    }

    private fun append(line: String) {
        synchronized(lock) {
            buffer.append('[')
                .append(timeFormat.format(Date()))
                .append("] ")
                .append(line)
                .append('\n')
            if (buffer.length >= FLUSH_THRESHOLD) flushLocked()
        }
    }

    private fun flushLocked() {
        val out = stream ?: return
        if (buffer.isEmpty()) return
        try {
            out.write(buffer.toString().toByteArray(Charsets.UTF_8))
            out.flush()
            buffer.setLength(0)
        } catch (e: Exception) {
            Log.e(TAG, "Failed writing debug log: ${e.message}")
        }
    }

    fun close() {
        if (!enabled) return
        synchronized(lock) {
            flushLocked()
            try {
                stream?.close()
            } catch (e: Exception) {
                Log.e(TAG, "Failed closing debug log: ${e.message}")
            }
            stream = null
        }
    }
}
