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
}
