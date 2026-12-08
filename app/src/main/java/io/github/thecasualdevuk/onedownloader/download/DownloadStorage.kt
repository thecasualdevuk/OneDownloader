package io.github.thecasualdevuk.onedownloader.download

import android.net.Uri
import java.io.File
import java.io.OutputStream

/** Destination of a single downloaded file. */
sealed interface DownloadTarget {
    data class Document(val uri: Uri) : DownloadTarget
    data class MediaStore(val uri: Uri) : DownloadTarget
    data class LegacyFile(val file: File) : DownloadTarget
}

/** Backend-agnostic file writing used by the download service. */
interface DownloadStorage {

    fun exists(name: String): Boolean

    fun create(name: String, mimeType: String): DownloadTarget

    fun openOutput(target: DownloadTarget): OutputStream

    /** Called after the stream is fully written (publishes MediaStore entries). */
    fun complete(target: DownloadTarget) = Unit

    /** Called when a write failed or was cancelled. */
    fun abort(target: DownloadTarget) = Unit

    companion object {
        fun mimeTypeFor(extension: String): String = when (extension.lowercase()) {
            "jpg", "jpeg" -> "image/jpeg"
            "png" -> "image/png"
            "webp" -> "image/webp"
            "heic" -> "image/heic"
            "gif" -> "image/gif"
            "avif" -> "image/avif"
            "mp4" -> "video/mp4"
            "mov" -> "video/quicktime"
            "m4v" -> "video/x-m4v"
            "webm" -> "video/webm"
            "mkv" -> "video/x-matroska"
            else -> "application/octet-stream"
        }
    }
}
