package fr.delaguila.sunoexporter

import org.json.JSONArray
import org.junit.Assert.*
import org.junit.Test

class PublicLyricsTest {
    @Test fun resolvesFullPublicTextOnlyWhenItMatchesVisiblePrefix() {
        val prefix = "[Intro]\nÉcoute !"
        val lyrics = "$prefix\nEncore une fois."
        val parts = "f:Ta,Not lyrics\n1a:T${lyrics.toByteArray().size.toString(16)},$lyrics\n"
        val html = "<h3 class='x'>Lyrics</h3></div><p>$prefix<template></template></p>" +
            "<script>self.__next_f.push(${JSONArray(listOf(1,parts))})</script>"
        assertEquals(lyrics, PublicLyrics.extract(html) { it })
        assertNull(PublicLyrics.extract(html.replace("<p>$prefix", "<p>Wrong")) { it })
    }

    @Test fun unescapesFlightBracketsAndEntitiesOnSingleLineLyrics() {
        // Cas réel : paroles stockées sur une ligne, crochets échappés \\[...\\],
        // entités HTML dans le <p> visible (&#x27;).
        val blob = """\[Intro – Dusty vinyl\] On n\'est d\'accord sur rien… \[Verse 1\] Elle vote."""
        val visible = """\[Intro – Dusty vinyl\] On n&#x27;est d&#x27;accord sur rien… \[Verse 1\] Elle vote."""
        val parts = "9d:T${blob.toByteArray().size.toString(16)},$blob\n"
        val html = "<h3>Lyrics</h3></div><p>$visible<button>More</button></p>" +
            "<script>self.__next_f.push(${JSONArray(listOf(1, parts))})</script>"
        val out = PublicLyrics.extract(html) { it.replace("&#x27;", "'") }
        assertEquals("[Intro – Dusty vinyl] On n'est d'accord sur rien… [Verse 1] Elle vote.", out)
    }
}
