package fr.delaguila.sunoexporter

import org.junit.Test
import org.junit.Assert.*
import java.nio.ByteBuffer

class LyricsTest {
    @Test fun txtUsesMillisecondsWithoutTruncatingUnicodeOrUntimedLines() {
        val raw = "title: Élan\nlyrics_sync:\n[00:02.30][00:01.267]もう一度\n[00:01.5]Ça démarre\nlyrics:\n[Intro]\nもう一度\nÇa démarre\nSans repère"
        val actual = LyricsDocument.parse(raw)
        assertEquals("Élan", actual.fields["title"])
        assertEquals(listOf(1267, 1500, 2300), actual.cues.map { it.ms })
        assertEquals("[Intro]\nもう一度\nÇa démarre\nSans repère", actual.lyrics)
        assertEquals(actual, LyricsDocument.parse(actual.asTxt()))
    }
    @Test fun lrcOffsetAppliesOnceAndInvalidSecondsAreIgnored() {
        val cues = parseLrc("[00:70.030]non\n[00:00.28]oui\n[offset:-300]\n[00:01.300]encore")
        assertEquals(listOf(Cue(0,"oui"), Cue(1000,"encore")), cues)
    }
    @Test fun writesBothLyricsFramesWithUnicodeAndTimestampType() {
        val doc = LyricsDocument.parse("lyrics_sync:\n[00:01.367]もう一度\nlyrics:\nUn couplet\nもう一度")
        val tag = LyricsTags.build(doc)
        val frames = mutableMapOf<String,ByteArray>()
        var start = 10
        while (start < tag.size) {
            val size = ByteBuffer.wrap(tag,start+4,4).int
            frames[String(tag,start,4)] = tag.copyOfRange(start+10,start+10+size)
            start += 10+size
        }
        val plain = frames.getValue("USLT")
        assertEquals("Un couplet\nもう一度", String(plain.copyOfRange(8,plain.size), Charsets.UTF_16))
        val sync = frames.getValue("SYLT")
        assertEquals(2, sync[4].toInt())
        assertEquals(1, sync[5].toInt())
        assertEquals("もう一度", String(sync.copyOfRange(10,sync.size-6), Charsets.UTF_16))
        assertEquals(1367, ByteBuffer.wrap(sync,sync.size-4,4).int)
    }
    @Test fun neverInventsTimestampsForTextOnly() {
        val doc = LyricsDocument.parse("created_at: 2026-12-18T17:24:32Z\nlyrics:\nQuelque part")
        assertTrue(doc.cues.isEmpty())
        assertFalse(String(LyricsTags.build(doc), Charsets.ISO_8859_1).contains("SYLT"))
    }
}
