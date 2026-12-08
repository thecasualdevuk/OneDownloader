package io.github.thecasualdevuk.onedownloader.download

import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer

/**
 * Combines a video-only file and an audio-only file into one playable file.
 *
 * Cobalt instances that force local processing answer YouTube/Reddit merges with
 * two tunnels (video first, audio second). The streams are already encoded, so
 * this is a container remux: [MediaExtractor] reads both tracks and
 * [MediaMuxer] writes them into a new MP4 (or WebM) without re-encoding.
 *
 * Only codec pairs the platform muxer supports are accepted. Anything else is
 * reported as a clear failure instead of producing a broken file.
 */
object MediaMuxerMerger {

    /** 8 MB covers the largest video samples these services return (up to 4K). */
    private const val BUFFER_SIZE = 8 * 1024 * 1024

    /** Raised when the two streams cannot be placed in one container. */
    class MuxException(message: String) : IOException(message)

    /**
     * Muxes [videoFile] and [audioFile] into [outputFile].
     *
     * [onProgress] receives 0f..1f while video samples are copied; the audio
     * track is small, so the caller can treat 1f as "almost done".
     */
    fun merge(
        videoFile: File,
        audioFile: File,
        outputFile: File,
        onProgress: (Float) -> Unit = {}
    ) {
        val videoExtractor = MediaExtractor()
        val audioExtractor = MediaExtractor()
        var muxer: MediaMuxer? = null
        try {
            videoExtractor.setDataSource(videoFile.absolutePath)
            audioExtractor.setDataSource(audioFile.absolutePath)

            val videoTrack = findTrack(videoExtractor, "video/")
                ?: throw MuxException("The downloaded video track couldn't be read.")
            val audioTrack = findTrack(audioExtractor, "audio/")
                ?: throw MuxException("The downloaded audio track couldn't be read.")

            videoExtractor.selectTrack(videoTrack)
            audioExtractor.selectTrack(audioTrack)

            val videoFormat = videoExtractor.getTrackFormat(videoTrack)
            val audioFormat = audioExtractor.getTrackFormat(audioTrack)
            val outputFormat = outputFormatFor(videoFormat, audioFormat)

            muxer = MediaMuxer(outputFile.absolutePath, outputFormat)
            val outVideoTrack = muxer.addTrack(videoFormat)
            val outAudioTrack = muxer.addTrack(audioFormat)
            muxer.start()

            val durationUs = videoFormat.longOrNull(MediaFormat.KEY_DURATION)
            copyTrack(videoExtractor, muxer, outVideoTrack) { presentationTimeUs ->
                if (durationUs != null && durationUs > 0) {
                    onProgress((presentationTimeUs.toFloat() / durationUs).coerceIn(0f, 1f))
                }
            }
            copyTrack(audioExtractor, muxer, outAudioTrack)
            onProgress(1f)

            muxer.stop()
        } finally {
            runCatching { videoExtractor.release() }
            runCatching { audioExtractor.release() }
            runCatching { muxer?.release() }
        }
    }

    private fun findTrack(extractor: MediaExtractor, mimePrefix: String): Int? {
        for (index in 0 until extractor.trackCount) {
            val mime = extractor.getTrackFormat(index).stringOrNull(MediaFormat.KEY_MIME)
            if (mime?.startsWith(mimePrefix) == true) return index
        }
        return null
    }

    /**
     * Picks a container both tracks fit in. MP4 covers cobalt's default YouTube
     * (h264 + AAC) and Reddit (h264 + AAC); WebM covers VP8/VP9 + Opus/Vorbis
     * when an instance returns the WebM variants.
     */
    private fun outputFormatFor(video: MediaFormat, audio: MediaFormat): Int {
        val videoMime = video.stringOrNull(MediaFormat.KEY_MIME).orEmpty()
        val audioMime = audio.stringOrNull(MediaFormat.KEY_MIME).orEmpty()

        val mp4Video = videoMime.startsWith("video/avc") || videoMime.startsWith("video/hevc")
        val mp4Audio = audioMime.startsWith("audio/mp4a")
        if (mp4Video && mp4Audio) return MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4

        val webmVideo = videoMime.startsWith("video/x-vnd.on2.vp8") ||
            videoMime.startsWith("video/x-vnd.on2.vp9") ||
            videoMime.startsWith("video/av01")
        val webmAudio = audioMime.startsWith("audio/opus") ||
            audioMime.startsWith("audio/vorbis")
        if (webmVideo && webmAudio) return MediaMuxer.OutputFormat.MUXER_OUTPUT_WEBM

        throw MuxException(
            "The download service returned a video and audio format this device " +
                "can't combine ($videoMime + $audioMime)."
        )
    }

    private fun copyTrack(
        extractor: MediaExtractor,
        muxer: MediaMuxer,
        trackIndex: Int,
        onSample: ((Long) -> Unit)? = null
    ) {
        val buffer = ByteBuffer.allocateDirect(BUFFER_SIZE)
        val info = MediaCodec.BufferInfo()

        while (true) {
            val size = extractor.readSampleData(buffer, 0)
            if (size < 0) break
            if (size == 0) {
                extractor.advance()
                continue
            }

            info.offset = 0
            info.size = size
            info.presentationTimeUs = extractor.sampleTime
            info.flags = if (extractor.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC != 0) {
                MediaCodec.BUFFER_FLAG_KEY_FRAME
            } else {
                0
            }
            muxer.writeSampleData(trackIndex, buffer, info)
            onSample?.invoke(extractor.sampleTime)
            extractor.advance()
        }
    }

    private fun MediaFormat.stringOrNull(key: String): String? =
        runCatching { getString(key) }.getOrNull()

    private fun MediaFormat.longOrNull(key: String): Long? =
        if (containsKey(key)) runCatching { getLong(key) }.getOrNull() else null
}
