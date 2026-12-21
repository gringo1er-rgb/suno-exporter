package fr.delaguila.sunoexporter

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.AudioFormat
import android.media.MediaFormat
import android.net.Uri
import java.io.BufferedOutputStream
import java.io.OutputStream

/**
 * m4a (Opus/AAC in MP4) → MP3: MediaCodec decode to 16-bit PCM, jump3r/LAME
 * encode, ID3v2.3 tags from the TXT sidecar.
 */
object Mp3Converter {

    fun convert(
        ctx: Context,
        source: Uri,
        meta: Sidecar.Meta?,
        coverBytes: ByteArray?,
        coverMime: String,
        out: OutputStream
    ) {
        val extractor = MediaExtractor()
        extractor.setDataSource(ctx, source, null)
        var trackIndex = -1
        var format: MediaFormat? = null
        for (i in 0 until extractor.trackCount) {
            val f = extractor.getTrackFormat(i)
            if (f.getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true) {
                trackIndex = i
                format = f
                break
            }
        }
        if (trackIndex < 0 || format == null) {
            extractor.release()
            throw SunoException("Piste audio introuvable dans ${source.lastPathSegment}")
        }
        extractor.selectTrack(trackIndex)

        val mime = format.getString(MediaFormat.KEY_MIME)!!
        var sampleRate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
        var channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
        var pcmEncoding = pcmEncodingOf(format)

        val codec = MediaCodec.createDecoderByType(mime)
        codec.configure(format, null, null, 0)
        codec.start()

        val bos = BufferedOutputStream(out, 64 * 1024)
        val raw32 = ByteArray(256 * 1024)
        val mp3out = java.io.ByteArrayOutputStream(4 * 1024 * 1024)
        try {
            // ID3 first (LAME auto-tag is disabled).
            val year = (meta?.createdAt ?: "").take(4)
            val id3 = Id3.build(
                title = meta?.title ?: "Suno Track",
                artist = meta?.artist ?: "Suno AI",
                album = meta?.album ?: "Suno AI Music",
                genre = meta?.tags ?: "",
                year = year,
                track = "",
                lyrics = meta?.lyrics ?: "",
                coverBytes = coverBytes,
                coverMime = coverMime,
                cues = meta?.lyricsSync ?: emptyList()
            )

            var encoder = Mp3Encoder(sampleRate, channels)
            val info = MediaCodec.BufferInfo()
            var inputDone = false
            var outputDone = false
            val pcm = ByteArray(256 * 1024)

            while (!outputDone) {
                if (!inputDone) {
                    val inIdx = codec.dequeueInputBuffer(10000)
                    if (inIdx >= 0) {
                        val inBuf = codec.getInputBuffer(inIdx)!!
                        val size = extractor.readSampleData(inBuf, 0)
                        if (size < 0) {
                            codec.queueInputBuffer(inIdx, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            codec.queueInputBuffer(inIdx, 0, size, extractor.sampleTime, 0)
                            extractor.advance()
                        }
                    }
                }
                val outIdx = codec.dequeueOutputBuffer(info, 10000)
                when {
                    outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        val nf = codec.outputFormat
                        val sr = nf.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                        val ch = nf.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                        pcmEncoding = pcmEncodingOf(nf)
                        if (sr != sampleRate || ch != channels) {
                            encoder.flush(mp3out)
                            encoder = Mp3Encoder(sr, ch)
                            sampleRate = sr; channels = ch
                        }
                    }
                    outIdx >= 0 -> {
                        if (info.size > 0) {
                            val outBuf = codec.getOutputBuffer(outIdx)!!
                            var remaining = info.size
                            var offset = info.offset
                            while (remaining > 0) {
                                if (pcmEncoding == AudioFormat.ENCODING_PCM_16BIT) {
                                    val n = minOf(remaining, pcm.size)
                                    outBuf.position(offset)
                                    outBuf.limit(offset + n)
                                    outBuf.get(pcm, 0, n)
                                    encoder.encode(pcm, n, mp3out)
                                    remaining -= n
                                    offset += n
                                } else {
                                    // Certains décodeurs (Opus selon l'appareil) rendent du
                                    // 32 bits (int ou float) : sans conversion, chaque
                                    // échantillon compte double → durée ×2 et moitié de silence.
                                    val n = minOf(remaining, raw32.size)
                                    outBuf.position(offset)
                                    outBuf.limit(offset + n)
                                    outBuf.get(raw32, 0, n)
                                    val w = downmixPcm(raw32, n, pcmEncoding, pcm)
                                    encoder.encode(pcm, w, mp3out)
                                    remaining -= n
                                    offset += n
                                }
                            }
                        }
                        codec.releaseOutputBuffer(outIdx, false)
                        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) outputDone = true
                    }
                }
            }
            encoder.flush(mp3out)
            // jump3r ne patche jamais sa trame Xing : sans elle, les lecteurs
            // estiment la durée VBR au débit de la 1re trame → durée gonflée.
            val mp3 = mp3out.toByteArray()
            XingPatcher.patch(mp3, (id3.size + mp3.size).toLong())
            bos.write(id3)
            bos.write(mp3)
        } finally {
            try { bos.close() } catch (_: Exception) {}
            codec.stop()
            codec.release()
            extractor.release()
        }
    }

    /** Largeur/typage du PCM rendu par le décodeur (16 bits par défaut). */
    private fun pcmEncodingOf(f: MediaFormat): Int = try {
        when (val e = f.getInteger(MediaFormat.KEY_PCM_ENCODING)) {
            AudioFormat.ENCODING_PCM_32BIT, AudioFormat.ENCODING_PCM_FLOAT -> e
            else -> AudioFormat.ENCODING_PCM_16BIT
        }
    } catch (_: Exception) { AudioFormat.ENCODING_PCM_16BIT }

    /** Convertit n octets de PCM 32 bits (int ou float, petit boutien) en 16 bits LE ; renvoie l'octet écrit. */
    internal fun downmixPcm(raw: ByteArray, n: Int, encoding: Int, pcm: ByteArray): Int {
        var w = 0
        var i = 0
        while (i + 3 < n) {
            val v = (raw[i].toInt() and 0xFF) or
                ((raw[i + 1].toInt() and 0xFF) shl 8) or
                ((raw[i + 2].toInt() and 0xFF) shl 16) or
                ((raw[i + 3].toInt() and 0xFF) shl 24)
            val s = if (encoding == AudioFormat.ENCODING_PCM_FLOAT)
                (java.lang.Float.intBitsToFloat(v) * 32767f).toInt().coerceIn(-32768, 32767)
            else v shr 16
            pcm[w] = (s and 0xFF).toByte()
            pcm[w + 1] = ((s shr 8) and 0xFF).toByte()
            w += 2
            i += 4
        }
        return w
    }
}
