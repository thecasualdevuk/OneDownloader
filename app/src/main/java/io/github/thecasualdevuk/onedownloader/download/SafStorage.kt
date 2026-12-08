package io.github.thecasualdevuk.onedownloader.download

import android.content.Context
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import java.io.IOException
import java.io.OutputStream

/**
 * Writes files into a user-picked Storage Access Framework tree.
 * The tree URI is persisted by the UI with takePersistableUriPermission.
 * Creates platform-specific subfolders (Instagram/, twitter-X/) within the chosen tree.
 */
class SafStorage(context: Context, treeUri: String) : DownloadStorage {

    private val resolver = context.contentResolver
    private val root: DocumentFile = DocumentFile.fromTreeUri(context, Uri.parse(treeUri))
        ?: throw IOException("Download folder is not accessible. Pick it again in Settings.")

    init {
        if (!root.exists() || !root.canWrite()) {
            throw IOException("Download folder is not accessible. Pick it again in Settings.")
        }
    }

    override fun exists(name: String): Boolean {
        // name format: platform/filename (e.g., "Instagram/foo.jpg" or "twitter-X/bar.mp4")
        val (platform, fileName) = parsePath(name)
        val platformDir = getOrCreatePlatformDir(platform)
        return platformDir.findFile(fileName) != null
    }

    override fun create(name: String, mimeType: String): DownloadTarget {
        val (platform, fileName) = parsePath(name)
        val platformDir = getOrCreatePlatformDir(platform)
        val uri = platformDir.createFile(mimeType, fileName)?.uri
            ?: throw IOException("Could not create \"$fileName\" in $platform folder.")
        return DownloadTarget.Document(uri)
    }

    override fun openOutput(target: DownloadTarget): OutputStream {
        val document = target as? DownloadTarget.Document
            ?: throw IOException("Invalid download target.")
        return resolver.openOutputStream(document.uri, "w")
            ?: throw IOException("Could not open the destination file for writing.")
    }

    override fun abort(target: DownloadTarget) {
        val document = target as? DownloadTarget.Document ?: return
        runCatching { resolver.delete(document.uri, null, null) }
    }

    private fun getOrCreatePlatformDir(platform: String): DocumentFile {
        val sanitized = platform.replace(Regex("[^A-Za-z0-9._-]+"), "_")
        val existing = root.findFile(sanitized)
        return if (existing != null && existing.isDirectory) {
            existing
        } else {
            root.createDirectory(sanitized) ?: throw IOException("Could not create $sanitized subfolder.")
        }
    }

    private fun parsePath(name: String): Pair<String, String> {
        val idx = name.indexOf('/')
        if (idx > 0) {
            return name.substring(0, idx) to name.substring(idx + 1)
        }
        // Fallback: if no platform prefix, use Instagram as default
        return "Instagram" to name
    }
}