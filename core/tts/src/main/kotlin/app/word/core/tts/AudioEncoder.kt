package app.word.core.tts

import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.media.MediaMuxer
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.roundToInt

/**
 * Encodes synthesized float PCM to compact AAC-in-M4A (with WAV fallback) and concatenates
 * MP3 segments while stripping intermediate ID3v2 headers.
 */
object AudioEncoder {
    private const val BIT_RATE = 64_000
    private const val TIMEOUT_US = 10_000L

    /**
     * Encodes mono float PCM [-1f..1f] to an `.m4a` (AAC-LC) file using Android's MediaCodec/MediaMuxer.
     * Returns the actual output file (may fall back to `.wav` if hardware/software AAC encoder is unavailable).
     */
    fun encodePcmToM4aOrWav(samples: FloatArray, sampleRate: Int, targetM4a: File): File {
        targetM4a.parentFile?.mkdirs()
        return runCatching {
            encodePcmToM4a(samples, sampleRate, targetM4a)
            targetM4a
        }.getOrElse {
            targetM4a.delete()
            val wav = File(targetM4a.parentFile, targetM4a.nameWithoutExtension + ".wav")
            writeWav(samples, sampleRate, wav)
            wav
        }
    }

    fun encodePcmToM4a(samples: FloatArray, sampleRate: Int, outFile: File) {
        val pcmBytes = floatToPcm16Le(samples)
        val format = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, sampleRate, 1).apply {
            setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
            setInteger(MediaFormat.KEY_BIT_RATE, BIT_RATE)
            setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 16 * 1024)
        }
        val codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
        val muxer = MediaMuxer(outFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        var muxerStarted = false
        var trackIndex = -1
        try {
            codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            codec.start()

            val bufferInfo = MediaCodec.BufferInfo()
            var offset = 0
            var inputDone = false
            var outputDone = false
            var totalSamplesFed = 0L

            while (!outputDone) {
                if (!inputDone) {
                    val inIdx = codec.dequeueInputBuffer(TIMEOUT_US)
                    if (inIdx >= 0) {
                        val inBuf = codec.getInputBuffer(inIdx)!!
                        inBuf.clear()
                        val remaining = pcmBytes.size - offset
                        if (remaining <= 0) {
                            val ptsUs = totalSamplesFed * 1_000_000L / sampleRate
                            codec.queueInputBuffer(inIdx, 0, 0, ptsUs, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            val toWrite = minOf(remaining, inBuf.capacity()) and 1.inv() // even byte count for 16-bit PCM
                            inBuf.put(pcmBytes, offset, toWrite)
                            val ptsUs = totalSamplesFed * 1_000_000L / sampleRate
                            codec.queueInputBuffer(inIdx, 0, toWrite, ptsUs, 0)
                            offset += toWrite
                            totalSamplesFed += (toWrite / 2)
                        }
                    }
                }

                val outIdx = codec.dequeueOutputBuffer(bufferInfo, TIMEOUT_US)
                when {
                    outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        if (!muxerStarted) {
                            trackIndex = muxer.addTrack(codec.outputFormat)
                            muxer.start()
                            muxerStarted = true
                        }
                    }
                    outIdx >= 0 -> {
                        val outBuf = codec.getOutputBuffer(outIdx)!!
                        if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0) {
                            bufferInfo.size = 0
                        }
                        if (bufferInfo.size > 0 && muxerStarted) {
                            outBuf.position(bufferInfo.offset)
                            outBuf.limit(bufferInfo.offset + bufferInfo.size)
                            muxer.writeSampleData(trackIndex, outBuf, bufferInfo)
                        }
                        codec.releaseOutputBuffer(outIdx, false)
                        if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                            outputDone = true
                        }
                    }
                }
            }
        } finally {
            runCatching { codec.stop() }
            runCatching { codec.release() }
            if (muxerStarted) runCatching { muxer.stop() }
            runCatching { muxer.release() }
        }
    }

    /** Writes mono 16-bit PCM WAV file. */
    fun writeWav(samples: FloatArray, sampleRate: Int, outFile: File) {
        outFile.parentFile?.mkdirs()
        val pcm = floatToPcm16Le(samples)
        val byteRate = sampleRate * 2
        val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray(Charsets.US_ASCII))
            putInt(36 + pcm.size)
            put("WAVE".toByteArray(Charsets.US_ASCII))
            put("fmt ".toByteArray(Charsets.US_ASCII))
            putInt(16) // PCM chunk size
            putShort(1) // PCM format
            putShort(1) // Mono
            putInt(sampleRate)
            putInt(byteRate)
            putShort(2) // block align
            putShort(16) // bits per sample
            put("data".toByteArray(Charsets.US_ASCII))
            putInt(pcm.size)
        }
        FileOutputStream(outFile).use { fos ->
            fos.write(header.array())
            fos.write(pcm)
        }
    }

    fun floatToPcm16Le(samples: FloatArray): ByteArray {
        val out = ByteArray(samples.size * 2)
        for (i in samples.indices) {
            val clamped = samples[i].coerceIn(-1f, 1f)
            val s = (clamped * 32767f).roundToInt().coerceIn(-32768, 32767)
            out[i * 2] = (s and 0xFF).toByte()
            out[i * 2 + 1] = ((s ushr 8) and 0xFF).toByte()
        }
        return out
    }

    /**
     * Decodes a mono 16-bit PCM WAV byte array (or headerless 16-bit LE PCM) into normalized float samples
     * plus its sample rate. Used for Gemini TTS (`audio/wav` or `audio/L16;rate=24000`) responses.
     */
    fun decodeWavOrPcm16Le(bytes: ByteArray, defaultSampleRate: Int = 24_000): PcmAudio {
        if (bytes.size < 2) return PcmAudio(FloatArray(0), defaultSampleRate)
        var sampleRate = defaultSampleRate
        var dataOffset = 0
        var dataLength = bytes.size

        if (bytes.size >= 44 &&
            bytes[0] == 'R'.code.toByte() && bytes[1] == 'I'.code.toByte() &&
            bytes[2] == 'F'.code.toByte() && bytes[3] == 'F'.code.toByte() &&
            bytes[8] == 'W'.code.toByte() && bytes[9] == 'A'.code.toByte() &&
            bytes[10] == 'V'.code.toByte() && bytes[11] == 'E'.code.toByte()
        ) {
            val bb = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
            var pos = 12
            while (pos + 8 <= bytes.size) {
                val id = String(bytes, pos, 4, Charsets.US_ASCII)
                val chunkSize = bb.getInt(pos + 4).coerceAtLeast(0)
                val bodyStart = pos + 8
                if (id == "fmt " && bodyStart + 12 <= bytes.size) {
                    val sr = bb.getInt(bodyStart + 4)
                    if (sr in 8_000..96_000) sampleRate = sr
                } else if (id == "data") {
                    dataOffset = bodyStart
                    dataLength = minOf(chunkSize, bytes.size - bodyStart)
                    break
                }
                pos = bodyStart + chunkSize + (chunkSize and 1)
            }
        }

        val sampleCount = (dataLength / 2).coerceAtLeast(0)
        val floats = FloatArray(sampleCount)
        for (i in 0 until sampleCount) {
            val lo = bytes[dataOffset + i * 2].toInt() and 0xFF
            val hi = bytes[dataOffset + i * 2 + 1].toInt()
            val s = (hi shl 8) or lo
            floats[i] = (s / 32768f).coerceIn(-1f, 1f)
        }
        return PcmAudio(floats, sampleRate)
    }

    /**
     * Concatenates multiple MP3 files into one continuous MP3 file, stripping ID3v2 headers
     * from parts after the first so ExoPlayer seeks smoothly across the full chapter.
     */
    fun concatMp3Files(parts: List<File>, outFile: File) {
        outFile.parentFile?.mkdirs()
        BufferedOutputStream(FileOutputStream(outFile), 64 * 1024).use { out ->
            parts.forEachIndexed { idx, file ->
                val bytes = file.readBytes()
                val startOffset = if (idx == 0) 0 else id3v2HeaderLength(bytes)
                val endOffset = stripId3v1TailLength(bytes)
                if (endOffset > startOffset) {
                    out.write(bytes, startOffset, endOffset - startOffset)
                }
            }
        }
    }

    /** Returns byte length of leading ID3v2 tag if present, else 0. */
    internal fun id3v2HeaderLength(bytes: ByteArray): Int {
        if (bytes.size < 10) return 0
        if (bytes[0] != 'I'.code.toByte() || bytes[1] != 'D'.code.toByte() || bytes[2] != '3'.code.toByte()) return 0
        val size = ((bytes[6].toInt() and 0x7F) shl 21) or
            ((bytes[7].toInt() and 0x7F) shl 14) or
            ((bytes[8].toInt() and 0x7F) shl 7) or
            (bytes[9].toInt() and 0x7F)
        return minOf(bytes.size, 10 + size)
    }

    private fun stripId3v1TailLength(bytes: ByteArray): Int {
        if (bytes.size >= 128) {
            val i = bytes.size - 128
            if (bytes[i] == 'T'.code.toByte() && bytes[i + 1] == 'A'.code.toByte() && bytes[i + 2] == 'G'.code.toByte()) {
                return i
            }
        }
        return bytes.size
    }

    /** Measures duration of an audio file in milliseconds using MediaMetadataRetriever, falling back to file-size estimate. */
    fun measureDurationMs(file: File): Long {
        if (!file.isFile || file.length() == 0L) return 0L
        return runCatching {
            val mmr = MediaMetadataRetriever()
            try {
                FileInputStream(file).use { fis ->
                    mmr.setDataSource(fis.fd)
                }
                mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            } finally {
                runCatching { mmr.release() }
            }
        }.getOrDefault(0L).let { measured ->
            if (measured > 0L) measured else (file.length() * 8L / 64L).coerceAtLeast(250L)
        }
    }
}
