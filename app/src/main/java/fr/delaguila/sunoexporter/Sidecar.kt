package fr.delaguila.sunoexporter

import java.io.File

/**
 * TXT sidecar format written next to each exported m4a, and parsed back when
 * converting to MP3. Format: "key: value" lines, then "lyrics:" followed by
 * the free-form lyrics block until EOF.
 */
object Sidecar {
    val KEYS = listOf(
        "title", "artist", "album", "tags", "model", "duration",
        "created_at", "clip_id", "workspace_id", "image_url", "prompt"
    )

    fun build(clip: Clip): String = buildString {
        appendLine("title: ${clip.title}")
        appendLine("artist: ${clip.artist}")
        appendLine("album: Suno AI Music")
        appendLine("tags: ${clip.tags}")
        appendLine("model: ${clip.model}")
        appendLine("duration: ${clip.duration}")
        appendLine("created_at: ${clip.createdAt}")
        appendLine("clip_id: ${clip.id}")
        appendLine("workspace_id: ${clip.workspaceId}")
        appendLine("image_url: ${clip.imageUrl}")
        appendLine("prompt: ${clip.prompt.replace("\n", "\\n")}")
        appendLine("lyrics:")
        appendLine(clip.lyrics)
    }

    data class Meta(
        val title: String, val artist: String, val album: String,
        val tags: String, val model: String, val duration: Double,
        val createdAt: String, val clipId: String, val workspaceId: String,
        val imageUrl: String, val prompt: String, val lyrics: String
    )

    fun parse(file: File): Meta? = parse(file.readText())

    fun parse(text: String): Meta {
        val map = HashMap<String, String>()
        val lyricsSb = StringBuilder()
        var inLyrics = false
        for (line in text.lineSequence()) {
            if (inLyrics) { lyricsSb.appendLine(line); continue }
            val idx = line.indexOf(':')
            val key = if (idx > 0) line.substring(0, idx).trim().lowercase() else ""
            if (key == "lyrics") { inLyrics = true; continue }
            if (key in KEYS) map[key] = line.substring(idx + 1).trim()
        }
        return Meta(
            title = map["title"] ?: fileBaseSafe(text),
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
            lyrics = lyricsSb.toString().trim()
        )
    }

    private fun fileBaseSafe(text: String) = "Suno Track"
}
