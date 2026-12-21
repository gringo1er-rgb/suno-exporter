package fr.delaguila.sunoexporter

import de.sciss.jump3r.mp3.BRHist
import de.sciss.jump3r.mp3.BitStream
import de.sciss.jump3r.mp3.GainAnalysis
import de.sciss.jump3r.mp3.GetAudio
import de.sciss.jump3r.mp3.ID3Tag
import de.sciss.jump3r.mp3.Lame
import de.sciss.jump3r.mp3.LameGlobalFlags
import de.sciss.jump3r.mp3.MPEGMode
import de.sciss.jump3r.mp3.Parse
import de.sciss.jump3r.mp3.Presets
import de.sciss.jump3r.mp3.Quantize
import de.sciss.jump3r.mp3.QuantizePVT
import de.sciss.jump3r.mp3.Reservoir
import de.sciss.jump3r.mp3.Takehiro
import de.sciss.jump3r.mp3.VBRTag
import de.sciss.jump3r.mp3.VbrMode
import de.sciss.jump3r.mpg.Common
import de.sciss.jump3r.mpg.Interface
import de.sciss.jump3r.mpg.MPGLib
import java.io.OutputStream

/**
 * Pure-Java LAME (jump3r) MP3 encoder wired without javax.sound (absent on
 * Android) — module graph mirrors LameEncoder.nInitParams from jump3r 1.0.4.
 */
class Mp3Encoder(
    sampleRate: Int,
    channels: Int,
    /** 0 (best) .. 9; VBR quality. 2 ≈ ~190 kbps. */
    vbrQuality: Int = 2
) {
    private val lame = Lame()
    private val gaud = GetAudio()
    private val ga = GainAnalysis()
    private val bs = BitStream()
    private val p = Presets()
    private val qupvt = QuantizePVT()
    private val qu = Quantize()
    private val vbr = VBRTag()
    private val ver = de.sciss.jump3r.mp3.Version()
    private val id3 = ID3Tag()
    private val rv = Reservoir()
    private val tak = Takehiro()
    private val parse = Parse()
    private val hist = BRHist()
    private val mpg = MPGLib()
    private val intf = Interface()
    private val common = Common()
    private val gfp: LameGlobalFlags

    private var left = IntArray(0)
    private var right = IntArray(0)
    private var mp3buf = ByteArray(0)

    init {
        lame.setModules(ga, bs, p, qupvt, qu, vbr, ver, id3, mpg)
        bs.setModules(ga, mpg, ver, vbr)
        id3.setModules(bs, ver)
        p.setModules(lame)
        qu.setModules(bs, rv, qupvt, tak)
        qupvt.setModules(tak, rv, lame.enc.psy)
        rv.setModules(bs)
        tak.setModules(qupvt)
        vbr.setModules(lame, bs, ver)
        gaud.setModules(parse, mpg)
        parse.setModules(ver, id3, p)
        mpg.setModules(intf, common)
        intf.setModules(vbr, common)

        gfp = lame.lame_init()
        gfp.num_channels = channels
        gfp.in_samplerate = sampleRate
        gfp.mode = if (channels == 1) MPEGMode.MONO else MPEGMode.JOINT_STEREO
        gfp.VBR = VbrMode.vbr_mtrh
        gfp.VBR_q = vbrQuality.coerceIn(0, 9)
        gfp.quality = vbrQuality.coerceIn(0, 9)
        id3.id3tag_init(gfp)
        gfp.write_id3tag_automatic = false
        val rc = lame.lame_init_params(gfp)
        if (rc < 0) throw IllegalStateException("lame_init_params a échoué ($rc)")
    }

    /**
     * Encode interleaved 16-bit little-endian PCM (stereo frames of 4 bytes).
     */
    fun encode(pcm: ByteArray, count: Int, out: OutputStream) {
        val frames = count / (2 * gfp.num_channels)
        if (frames <= 0) return
        if (left.size < frames) {
            left = IntArray(frames)
            right = IntArray(frames)
        }
        if (gfp.num_channels == 1) {
            for (i in 0 until frames) {
                val s = ((pcm[i * 2 + 1].toInt() and 0xFF) shl 8 or (pcm[i * 2].toInt() and 0xFF)).toShort()
                left[i] = s.toInt() shl 16
            }
        } else {
            for (i in 0 until frames) {
                val o = i * 4
                val l = ((pcm[o + 1].toInt() and 0xFF) shl 8 or (pcm[o].toInt() and 0xFF)).toShort()
                val r = ((pcm[o + 3].toInt() and 0xFF) shl 8 or (pcm[o + 2].toInt() and 0xFF)).toShort()
                left[i] = l.toInt() shl 16
                right[i] = r.toInt() shl 16
            }
        }
        if (mp3buf.isEmpty()) mp3buf = ByteArray(frames * 2 + 7200)
        val n = lame.lame_encode_buffer_int(gfp, left, right, frames, mp3buf, 0, mp3buf.size)
        if (n > 0) out.write(mp3buf, 0, n)
    }

    fun flush(out: OutputStream) {
        if (mp3buf.isEmpty()) mp3buf = ByteArray(7200)
        val n = lame.lame_encode_flush(gfp, mp3buf, 0, mp3buf.size)
        if (n > 0) out.write(mp3buf, 0, n)
        lame.lame_close(gfp)
    }
}
