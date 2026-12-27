package al.car.music

import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.media.MediaMuxer
import android.os.Build
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer

/** Takes the sound out of a video as it is: no re-encoding, so it is fast and loses no quality. */
object VideoAudio {
    fun extract(source: File, target: File) {
        val extractor = MediaExtractor()
        try {
            extractor.setDataSource(source.path)
            val track =
                (0 until extractor.trackCount).firstOrNull { mime(extractor, it).startsWith("audio/") }
                    ?: throw IOException("Video without sound")
            extractor.selectTrack(track)
            val format = extractor.getTrackFormat(track)
            val capacity =
                if (format.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE))
                    format.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE)
                else 0
            val buffer = ByteBuffer.allocateDirect(capacity.coerceIn(1 shl 20, 8 shl 20))
            when (mime(extractor, track)) {
                MediaFormat.MIMETYPE_AUDIO_MPEG -> writeFrames(extractor, buffer, target)
                MediaFormat.MIMETYPE_AUDIO_AAC,
                MediaFormat.MIMETYPE_AUDIO_AMR_NB,
                MediaFormat.MIMETYPE_AUDIO_AMR_WB ->
                    mux(extractor, format, buffer, target, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
                MediaFormat.MIMETYPE_AUDIO_OPUS,
                MediaFormat.MIMETYPE_AUDIO_VORBIS ->
                    mux(extractor, format, buffer, target, MediaMuxer.OutputFormat.MUXER_OUTPUT_WEBM)
                else -> throw IOException("Unsupported sound in video")
            }
        } finally {
            extractor.release()
        }
    }

    private fun mime(extractor: MediaExtractor, track: Int) =
        extractor.getTrackFormat(track).getString(MediaFormat.KEY_MIME).orEmpty()

    /** An MP3 file is simply its frames one after another. */
    private fun writeFrames(extractor: MediaExtractor, buffer: ByteBuffer, target: File) {
        target.outputStream().use { output ->
            while (extractor.readSampleData(buffer, 0) >= 0) {
                output.channel.write(buffer)
                buffer.clear()
                extractor.advance()
            }
            output.fd.sync()
        }
    }

    private fun mux(
        extractor: MediaExtractor,
        format: MediaFormat,
        buffer: ByteBuffer,
        target: File,
        container: Int,
    ) {
        val muxer = MediaMuxer(target.path, container)
        try {
            val track = muxer.addTrack(format)
            muxer.start()
            val info = MediaCodec.BufferInfo()
            var first = -1L
            while (true) {
                val size = extractor.readSampleData(buffer, 0)
                if (size < 0) break
                if (first < 0) first = extractor.sampleTime
                info.set(
                    0,
                    size,
                    (extractor.sampleTime - first).coerceAtLeast(0),
                    MediaCodec.BUFFER_FLAG_KEY_FRAME,
                )
                muxer.writeSampleData(track, buffer, info)
                extractor.advance()
            }
            if (first < 0) throw IOException("Video without sound")
            muxer.stop()
        } finally {
            runCatching { muxer.release() }
        }
    }

    /** A picture from the video serves as the cover. */
    fun cover(metadata: MediaMetadataRetriever, durationMs: Long): ByteArray? {
        if (Build.VERSION.SDK_INT < 27) return null
        return try {
            metadata
                .getScaledFrameAtTime(
                    durationMs * 1000 / 4,
                    MediaMetadataRetriever.OPTION_CLOSEST_SYNC,
                    512,
                    512,
                )
                ?.let { frame ->
                    ByteArrayOutputStream()
                        .also { frame.compress(android.graphics.Bitmap.CompressFormat.JPEG, 85, it) }
                        .toByteArray()
                }
        } catch (_: Exception) {
            null
        } catch (_: OutOfMemoryError) {
            null
        }
    }
}
