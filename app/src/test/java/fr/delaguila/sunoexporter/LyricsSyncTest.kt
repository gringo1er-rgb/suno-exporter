package fr.delaguila.sunoexporter

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class LyricsSyncTest {
    @Test fun alignedLyricsAcceptsKnownAliasesAndUnits() {
        val a = LyricsSync.parseAligned(JSONObject("""{"lines":[{"start_s":12.5,"text":"Première ligne"},{"startMs":15000,"line":"Deuxième"}]}"""))
        assertEquals(listOf(12500 to "Première ligne", 15000 to "Deuxième"), a.map { it.ms to it.text })
        val b = LyricsSync.parseAligned(JSONObject("""{"data":{"aligned_lyrics":[{"time":3,"lyric":"Trois"}]}}"""))
        assertEquals(listOf(3000 to "Trois"), b.map { it.ms to it.text })
        val c = LyricsSync.parseAligned(JSONObject("""{"lines":[{"text":"[00:04.25]Embarqué"}]}"""))
        assertEquals(listOf(4250 to "Embarqué"), c.map { it.ms to it.text })
        assertTrue(LyricsSync.parseAligned(JSONObject("""{"lines":[{"text":"sans temps"}]}""")).isEmpty())
    }
    @Test fun sidecarRoundTripsSyncBlockBeforeLyrics() {
        val cues = listOf(LyricsSync.Cue(1267, "もう一度"), LyricsSync.Cue(2300, "Ça va"))
        val clip = Clip("id", "Titre", "Art", "tag", "v6.1", 10.0, "2026-01-01T00:00:00Z", "p", "Paroles\nlignes", "img", "audio", "ws", JSONObject())
        val txt = Sidecar.build(clip, cues, "Suno (aligned_lyrics/v3)")
        val meta = Sidecar.parse(txt)
        assertEquals(cues, meta.lyricsSync)
        assertEquals("Suno (aligned_lyrics/v3)", meta.syncSource)
        assertEquals("Paroles\nlignes", meta.lyrics)
    }
    @Test fun oldSidecarsWithoutSyncStillParse() {
        val meta = Sidecar.parse("title: Vieux\ntags: \nlyrics:\nAnciennes paroles\n")
        assertEquals("Anciennes paroles", meta.lyrics)
        assertTrue(meta.lyricsSync.isEmpty())
    }
    @Test fun id3WritesUtf16UsltAndSylt() {
        val cues = listOf(LyricsSync.Cue(1367, "もう一度"))
        val tag = Id3.build("Élan", "Art", "Album", "g", "2026", "", "Paroles\nÉlément", null, "", cues)
        val frames = mutableMapOf<String, ByteArray>()
        var start = 10
        while (start + 10 <= tag.size) {
            val id = String(tag, start, 4, Charsets.ISO_8859_1)
            val size = ((tag[start+4].toInt() and 255) shl 24) or ((tag[start+5].toInt() and 255) shl 16) or
                ((tag[start+6].toInt() and 255) shl 8) or (tag[start+7].toInt() and 255)
            frames[id] = tag.copyOfRange(start + 10, start + 10 + size)
            start += 10 + size
        }
        val uslt = frames.getValue("USLT")
        assertEquals("Paroles\nÉlément", String(uslt.copyOfRange(8, uslt.size), Charsets.UTF_16))
        val sylt = frames.getValue("SYLT")
        assertEquals(2, sylt[4].toInt())
        assertEquals(1, sylt[5].toInt())
        assertEquals("もう一度", String(sylt.copyOfRange(10, sylt.size - 6), Charsets.UTF_16))
        val ms = ((sylt[sylt.size-4].toInt() and 255) shl 24) or ((sylt[sylt.size-3].toInt() and 255) shl 16) or
            ((sylt[sylt.size-2].toInt() and 255) shl 8) or (sylt[sylt.size-1].toInt() and 255)
        assertEquals(1367, ms)
    }
    @Test fun noCuesMeansNoSyltFrame() {
        val tag = Id3.build("T", "A", "", "", "", "", "Texte", null, "", emptyList())
        assertFalse(String(tag, Charsets.ISO_8859_1).contains("SYLT"))
    }
}
