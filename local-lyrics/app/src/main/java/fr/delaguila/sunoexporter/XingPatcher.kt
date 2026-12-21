package fr.delaguila.sunoexporter

/**
 * jump3r (portage Java de LAME) ne peut pas revenir dans le flux : il réserve
 * la trame Xing en tête mais ne la remplit jamais. Sans cet en-tête, les
 * lecteurs estiment la durée du VBR avec le débit de la première trame —
 * un morceau qui commence doucement voit sa durée affichée gonflée de
 * minutes de « silence ». Cette passe reconte les trames et écrit la
 * trame Xing (frames + bytes + TOC) dans l'espace réservé.
 */
object XingPatcher {

    private val BITRATE_MPEG1_L3 = intArrayOf(0, 32, 40, 48, 56, 64, 80, 96, 112, 128, 160, 192, 224, 256, 320, 0)
    private val BITRATE_MPEG2_L3 = intArrayOf(0, 8, 16, 24, 32, 40, 48, 56, 64, 80, 96, 112, 128, 144, 160, 0)
    private val RATE_MPEG1 = intArrayOf(44100, 48000, 32000, 0)

    private class Header(val mpeg1: Boolean, val mono: Boolean, val bitrate: Int, val sampleRate: Int, val size: Int)

    private fun parse(d: ByteArray, p: Int): Header? {
        if (p + 4 > d.size) return null
        val b0 = d[p].toInt() and 0xFF
        val b1 = d[p + 1].toInt() and 0xFF
        if (b0 != 0xFF || b1 and 0xE0 != 0xE0) return null
        val version = (b1 shr 3) and 0x03   // 3=MPEG1, 2=MPEG2, 0=MPEG2.5
        val layer = (b1 shr 1) and 0x03     // 1 = Layer III
        if (version == 1 || layer != 1) return null
        val b2 = d[p + 2].toInt() and 0xFF
        val brIdx = (b2 shr 4) and 0x0F
        val srIdx = (b2 shr 2) and 0x03
        if (brIdx == 0 || brIdx == 15 || srIdx == 3) return null
        val padding = (b2 shr 1) and 0x01
        val mpeg1 = version == 3
        val bitrate = (if (mpeg1) BITRATE_MPEG1_L3 else BITRATE_MPEG2_L3)[brIdx] * 1000
        val baseRate = RATE_MPEG1[srIdx]
        val sampleRate = if (mpeg1) baseRate else if (version == 2) baseRate / 2 else baseRate / 4
        val b3 = d[p + 3].toInt() and 0xFF
        val mono = (b3 shr 6) and 0x03 == 3
        val size = if (mpeg1) 144 * bitrate / sampleRate + padding else 72 * bitrate / sampleRate + padding
        if (size < 24) return null
        return Header(mpeg1, mono, bitrate, sampleRate, size)
    }

    /** Patche in-place la trame placeholder en tête ; renvoie false si impossible. */
    fun patch(mp3: ByteArray, totalFileSize: Long): Boolean {
        if (mp3.size < 96) return false
        val h = parse(mp3, 0) ?: return false
        val xingOff = if (h.mpeg1) (if (h.mono) 21 else 36) else (if (h.mono) 13 else 21)
        val tag = String(mp3, xingOff, 4, Charsets.ISO_8859_1)
        if (tag == "Xing" || tag == "Info") return true // déjà fait
        // Le placeholder doit être une trame vide (tout zéro après l'en-tête).
        if (h.size < xingOff + 4 + 16 + 100) return false
        for (i in 4 until h.size) if (mp3[i] != 0.toByte()) return false

        // Recompte des trames audio (la placeholder compte : ses échantillons
        // silencieux font partie de la durée décodée).
        val positions = ArrayList<Int>(mp3.size / 400 + 8)
        var pos = 0
        while (pos + 4 <= mp3.size) {
            val f = parse(mp3, pos)
            if (f != null && pos + f.size <= mp3.size) {
                positions.add(pos)
                pos += f.size
            } else pos++
        }
        val frames = positions.size
        if (frames < 2) return false

        mp3[xingOff] = 'X'.code.toByte(); mp3[xingOff + 1] = 'i'.code.toByte()
        mp3[xingOff + 2] = 'n'.code.toByte(); mp3[xingOff + 3] = 'g'.code.toByte()
        fun be(o: Int, v: Long) {
            mp3[xingOff + o] = ((v shr 24) and 0xFF).toByte()
            mp3[xingOff + o + 1] = ((v shr 16) and 0xFF).toByte()
            mp3[xingOff + o + 2] = ((v shr 8) and 0xFF).toByte()
            mp3[xingOff + o + 3] = (v and 0xFF).toByte()
        }
        be(4, 0x07)              // frames + bytes + TOC
        be(8, frames.toLong())
        be(12, totalFileSize)
        // TOC : pour chaque pourcentage d'octets, le pourcentage de trames (×256).
        var fi = 0
        for (p in 0 until 100) {
            val target = mp3.size.toLong() * p / 100
            while (fi + 1 < positions.size && positions[fi + 1] <= target) fi++
            mp3[xingOff + 16 + p] = (256L * fi / frames).toByte()
        }
        return true
    }
}
