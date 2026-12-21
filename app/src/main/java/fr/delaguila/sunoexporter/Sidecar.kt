package fr.delaguila.sunoexporter

import java.io.File

/**
 * TXT sidecar format written next to each exported m4a, and parsed back when
 * converting to MP3. Format: "key: value" lines, an optional "lyrics_sync:"
 * block (LRC lines — must precede "lyrics:"), then a "lyrics:" block read
 * until EOF.
 */
object Sidecar {
    val KEYS = listOf(
        "title", "artist", "album", "tags", "model", "duration",
        "created_at", "clip_id", "workspace_id", "image_url", "prompt",
        "lyrics_sync_source"
    )

    fun build(clip: Clip, cues: List<LyricsSync.Cue> = emptyList(), syncSource: String = ""): String =
        build(
            Meta(clip.title, clip.artist, "Suno AI Music", clip.tags, clip.model, clip.duration,
                clip.createdAt, clip.id, clip.workspaceId, clip.imageUrl, clip.prompt, clip.lyrics),
            cues, syncSource
        )

    fun build(meta: Meta, cues: List<LyricsSync.Cue> = emptyList(), syncSource: String = ""): String = buildString {
        appendLine("title: ${meta.title}")
        appendLine("artist: ${meta.artist}")
        appendLine("album: ${meta.album}")
        appendLine("tags: ${meta.tags}")
        appendLine("model: ${meta.model}")
        appendLine("duration: ${meta.duration}")
        appendLine("created_at: ${meta.createdAt}")
        appendLine("clip_id: ${meta.clipId}")
        appendLine("workspace_id: ${meta.workspaceId}")
        appendLine("image_url: ${meta.imageUrl}")
        appendLine("prompt: ${meta.prompt.replace("\n", "\\n")}")
        if (cues.isNotEmpty()) {
            appendLine("lyrics_sync_source: $syncSource")
            appendLine("lyrics_sync:")
            appendLine(LyricsSync.toLrc(cues))
        }
        appendLine("lyrics:")
        appendLine(meta.lyrics)
    }

    data class Meta(
        val title: String, val artist: String, val album: String,
        val tags: String, val model: String, val duration: Double,
        val createdAt: String, val clipId: String, val workspaceId: String,
        val imageUrl: String, val prompt: String, val lyrics: String,
        val lyricsSync: List<LyricsSync.Cue> = emptyList(),
        val syncSource: String = ""
    )

    fun parse(file: File): Meta? = parse(file.readText())

    fun parse(text: String): Meta {
        val map = HashMap<String, String>()
        val syncSb = StringBuilder()
        val lyricsSb = StringBuilder()
        var inLyrics = false
        var inSync = false
        for (line in text.lineSequence()) {
            if (inLyrics) { lyricsSb.appendLine(line); continue }
            val idx = line.indexOf(':')
            val key = if (idx > 0) line.substring(0, idx).trim().lowercase() else ""
            when {
                key == "lyrics" -> { inLyrics = true; lyricsSb.appendLine(line.substring(idx + 1)) }
                key == "lyrics_sync" -> { inSync = true; syncSb.appendLine(line.substring(idx + 1)) }
                key in KEYS -> map[key] = line.substring(idx + 1).trim()
                inSync -> syncSb.appendLine(line)
            }
        }
        return Meta(
            title = map["title"] ?: "Suno Track",
            artist = map["artist"] ?: "Suno AI",
            album = map["album"] ?: "Suno AI Music",
            tags = map["tags"] ?: "",
            model = map["model"] ?: "",
            duration = map["duration"]?.toDoubleOrNull() ?: 0.0,
            createdAt = map["created_at"] ?: "",
            clipId = map["clip_id"] ?: "",
            workspaceId = map["workspace_id"] ?: "",
            imageUrl = map["image_url"] ?: "",
            prompt = (map["prompt"] ?: "").replace("\\n", "\n"),
            lyrics = lyricsSb.toString().trim(),
            lyricsSync = LyricsSync.parseLrc(syncSb.toString()),
            syncSource = map["lyrics_sync_source"] ?: ""
        )
    }
}
