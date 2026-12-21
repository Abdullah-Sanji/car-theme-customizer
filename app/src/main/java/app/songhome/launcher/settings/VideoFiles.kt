package app.songhome.launcher.settings

import app.songhome.launcher.R
import androidx.annotation.StringRes
import android.content.Context
import android.media.MediaCodecList
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.util.Log
import java.io.File
import java.io.FileInputStream
import java.util.concurrent.Executor
import java.util.concurrent.Executors

/** What [VideoProbe] found out about a video file. Width/height are as displayed (rotation applied). */
data class VideoInfo(
    val width: Int,
    val height: Int,
    val durationMs: Long,
    val frameRate: Float?,
    val mime: String?,
    val sizeBytes: Long,
)

/** Reads a video's facts; null if it cannot be read or has no video track. Disk work: off the main thread. */
fun interface VideoProbe {
    fun probe(file: File): VideoInfo?
}

/** Whether a device decoder can play [mime] at [w]×[h] and, when known, [fps] frames per second. */
fun interface DecoderSupport {
    fun supports(mime: String, w: Int, h: Int, fps: Double?): Boolean
}

/** Platform probe: MediaMetadataRetriever for size/rotation/duration, MediaExtractor for the track MIME and frame rate. */
object SystemVideoProbe : VideoProbe {
    override fun probe(file: File): VideoInfo? {
        var retriever: MediaMetadataRetriever? = null
        var extractor: MediaExtractor? = null
        return try {
            val path = file.path
            retriever = MediaMetadataRetriever()
            retriever.setDataSource(path)
            if (retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_VIDEO) != "yes") return null
            var w = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: return null
            var h = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: return null
            val rotation = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
            if (rotation == 90 || rotation == 270) { val t = w; w = h; h = t }
            val duration = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: return null
            extractor = MediaExtractor()
            extractor.setDataSource(path)
            var mime: String? = null
            var fps: Float? = null
            for (i in 0 until extractor.trackCount) {
                val format = extractor.getTrackFormat(i)
                val m = format.getString(MediaFormat.KEY_MIME) ?: continue
                if (!m.startsWith("video/")) continue
                mime = m
                fps = frameRate(format)
                break
            }
            if (mime == null) return null
            VideoInfo(w, h, duration, fps, mime, file.length())
        } catch (t: Throwable) {
            Log.w(WallpaperFiles.TAG, "cannot probe ${file.name}", t)
            null
        } finally {
            try { retriever?.release() } catch (t: Throwable) { }
            try { extractor?.release() } catch (t: Throwable) { }
        }
    }

    /** KEY_FRAME_RATE may be stored as an int or a float; missing or odd → null (unknown). */
    private fun frameRate(format: MediaFormat): Float? {
        if (!format.containsKey(MediaFormat.KEY_FRAME_RATE)) return null
        return try {
            format.getInteger(MediaFormat.KEY_FRAME_RATE).toFloat()
        } catch (e: ClassCastException) {
            try { format.getFloat(MediaFormat.KEY_FRAME_RATE) } catch (t: Throwable) { null }
        }.takeIf { it != null && it > 0f }
    }
}

/**
 * Any non-encoder regular codec for the MIME that supports the size (and, when known, the size at that
 * frame rate) in either orientation.
 */
object SystemDecoderSupport : DecoderSupport {
    override fun supports(mime: String, w: Int, h: Int, fps: Double?): Boolean = try {
        MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos.any { info ->
            !info.isEncoder && info.supportedTypes.any { it.equals(mime, ignoreCase = true) } && try {
                val caps = info.getCapabilitiesForType(mime).videoCapabilities
                caps != null && if (fps == null) {
                    caps.isSizeSupported(w, h) || caps.isSizeSupported(h, w)
                } else {
                    caps.areSizeAndRateSupported(w, h, fps) || caps.areSizeAndRateSupported(h, w, fps)
                }
            } catch (t: Throwable) {
                false
            }
        }
    } catch (t: Throwable) {
        Log.w(WallpaperFiles.TAG, "cannot query decoders", t)
        false
    }
}

sealed class VideoCheck {
    object Ok : VideoCheck()
    data class Rejected(@StringRes val reason: Int) : VideoCheck()
}

/** The limits a video wallpaper must meet on the head unit. The first failing rule gives the reason. */
object VideoRules {
    val UNREADABLE = R.string.video_unreadable
    val TOO_LARGE = R.string.video_too_large
    val TOO_FAST = R.string.video_too_fast
    val FILE_TOO_BIG = R.string.video_file_too_big
    val TOO_SHORT = R.string.video_too_short
    val UNSUPPORTED = R.string.video_unsupported

    const val MAX_BYTES = 200L * 1024 * 1024
    const val MIN_DURATION_MS = 1000L
    const val MAX_LONG_SIDE = 1920
    const val MAX_SHORT_SIDE = 1080

    /** Tolerates 29.97/30.0 metadata while rejecting anything really faster than 30 fps. */
    const val MAX_FPS = 30.5f

    fun check(info: VideoInfo?, decoders: DecoderSupport): VideoCheck {
        if (info == null || info.width <= 0 || info.height <= 0) return VideoCheck.Rejected(UNREADABLE)
        if (info.sizeBytes > MAX_BYTES) return VideoCheck.Rejected(FILE_TOO_BIG)
        if (info.durationMs < MIN_DURATION_MS) return VideoCheck.Rejected(TOO_SHORT)
        if (maxOf(info.width, info.height) > MAX_LONG_SIDE || minOf(info.width, info.height) > MAX_SHORT_SIDE) {
            return VideoCheck.Rejected(TOO_LARGE)
        }
        val fps = info.frameRate
        if (fps != null && fps > MAX_FPS) return VideoCheck.Rejected(TOO_FAST)
        val mime = info.mime
        if (mime == null || !decoders.supports(mime, info.width, info.height, fps?.toDouble())) {
            return VideoCheck.Rejected(UNSUPPORTED)
        }
        return VideoCheck.Ok
    }
}

/** A video that does not meet [VideoRules]; [reason] is the string resource of the user-visible reason. */
class VideoRejectedException(@StringRes val reason: Int) : Exception("video rejected: $reason")

/** Validates and installs MP4 wallpapers. All of it is disk work: never on the main thread. */
object VideoFiles {
    const val STORED_NAME = "wallpaper.mp4"
    const val EXTENSION = "mp4"

    /** Seams the picker uses; tests must restore them with [resetForTest]. */
    @Volatile
    var defaultProbe: VideoProbe = SystemVideoProbe

    @Volatile
    var defaultDecoders: DecoderSupport = SystemDecoderSupport

    private val thread: Executor = Executors.newSingleThreadExecutor { r ->
        Thread({
            android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND)
            r.run()
        }, "songhome-video").apply { isDaemon = true }
    }

    /**
     * Where the video player's calls run: one dedicated thread, so MediaPlayer's blocking calls never touch the main
     * thread. Wallpaper installs do NOT run here (see [WallpaperFiles.executor]): a long copy would delay the player.
     * Test seam; restored by [resetForTest].
     */
    @Volatile
    var executor: Executor = thread

    /** Like [app.songhome.launcher.Background.run], on [executor]: if [task] throws, [onError] runs on the main thread. */
    fun run(onError: ((Throwable) -> Unit)? = null, task: () -> Unit) {
        executor.execute {
            try {
                task()
            } catch (t: Throwable) {
                Log.w(WallpaperFiles.TAG, "video task failed", t)
                if (onError != null) app.songhome.launcher.Background.post { onError(t) }
            }
        }
    }

    fun isVideo(f: File): Boolean = f.extension.equals(EXTENSION, ignoreCase = true)

    /**
     * Checks [source], copies it into app storage as [STORED_NAME] (unique temp, outside the install lock), re-checks
     * the copy, then renames it into place and deletes the stored photo wallpaper (under the lock, see
     * [WallpaperFiles.installFile]). With a [choice] it also records the wallpaper in prefs, and only if the choice is
     * still current, else the result is a failure with [WallpaperCancelledException]. On failure the current wallpaper
     * is untouched; a [VideoRejectedException] carries the reason. Run it on [WallpaperFiles.executor]. [dir] (a theme's
     * staging folder) installs there instead, with every check the same.
     */
    fun install(
        ctx: Context,
        source: File,
        probe: VideoProbe = defaultProbe,
        decoders: DecoderSupport = defaultDecoders,
        choice: Int? = null,
        dir: File? = null,
    ): Result<File> = try {
        // Checked before copying, so a 4K or 1 GB file is rejected without copying it.
        validate(source, probe, decoders)
        Result.success(
            WallpaperFiles.installFile(
                ctx, source, STORED_NAME, WallpaperFiles.STORED_NAME, choice,
                record = { p, f -> p.setWallpaper(f.absolutePath, true) },
                dir = dir ?: ctx.filesDir,
            ) { tmp ->
                validate(tmp, probe, decoders)
            }
        )
    } catch (e: Exception) {
        Log.w(WallpaperFiles.TAG, "video install failed: ${source.name}", e)
        Result.failure(e)
    }

    private fun validate(file: File, probe: VideoProbe, decoders: DecoderSupport) {
        val check = when {
            !looksLikeMp4(file) -> VideoCheck.Rejected(VideoRules.UNREADABLE)
            // A cut-short download keeps its ftyp but loses the end: walk the top-level boxes before any probing.
            !boxesIntact(file) -> VideoCheck.Rejected(VideoRules.UNREADABLE)
            // Before any probing: a huge file is not handed to the native parsers at all.
            file.length() > VideoRules.MAX_BYTES -> VideoCheck.Rejected(VideoRules.FILE_TOO_BIG)
            else -> VideoRules.check(probe.probe(file), decoders)
        }
        if (check is VideoCheck.Rejected) throw VideoRejectedException(check.reason)
    }

    /** ISO-BMFF: an `ftyp` box type at bytes 4..7. Keeps junk away from the native parsers. */
    private fun looksLikeMp4(file: File): Boolean = try {
        FileInputStream(file).use { f ->
            val h = ByteArray(8)
            var n = 0
            while (n < h.size) {
                val r = f.read(h, n, h.size - n)
                if (r < 0) break
                n += r
            }
            n == 8 && String(h, 4, 4, Charsets.ISO_8859_1) == "ftyp"
        }
    } catch (t: Throwable) {
        false
    }

    /**
     * Walks the top-level ISO-BMFF boxes with seeks only (box bodies are never read). True when every box fits in the
     * file and both `moov` and `mdat` were seen; a box of size 0 runs to the end of the file and ends the walk. A trailing run of fewer than 8 zero bytes is accepted.
     */
    internal fun boxesIntact(file: File): Boolean = try {
        java.io.RandomAccessFile(file, "r").use { f ->
            val len = f.length()
            var offset = 0L
            var moov = false
            var mdat = false
            val h = ByteArray(8)
            while (offset < len) {
                if (len - offset < 8) {
                    // A zero terminator / padding after the last box is harmless; any other short tail is truncation.
                    f.seek(offset)
                    val tail = ByteArray((len - offset).toInt())
                    f.readFully(tail)
                    if (tail.any { it.toInt() != 0 }) return false
                    break
                }
                f.seek(offset)
                f.readFully(h)
                val size32 = ((h[0].toLong() and 0xFF) shl 24) or ((h[1].toLong() and 0xFF) shl 16) or
                    ((h[2].toLong() and 0xFF) shl 8) or (h[3].toLong() and 0xFF)
                val type = String(h, 4, 4, Charsets.ISO_8859_1)
                var headerLen = 8L
                var size = size32
                if (size32 == 1L) {
                    if (len - offset < 16) return false
                    size = f.readLong()
                    headerLen = 16L
                }
                if (type == "moov") moov = true
                if (type == "mdat") mdat = true
                if (size32 == 0L) break // runs to the end of the file
                if (size < headerLen || size > len - offset) return false
                offset += size
            }
            moov && mdat
        }
    } catch (t: Throwable) {
        false
    }

    internal fun resetForTest() {
        defaultProbe = SystemVideoProbe
        defaultDecoders = SystemDecoderSupport
        executor = thread
    }
}
