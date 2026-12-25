package fr.delaguila.sunoexporter

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.IBinder
import androidx.core.app.NotificationCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

data class JobState(
    val running: Boolean = false,
    val kind: String = "",
    val current: Int = 0,
    val total: Int = 0,
    val message: String = "",
    val errors: List<String> = emptyList(),
    val finishedAt: Long = 0L
)

class ExportService : Service() {

    companion object {
        const val ACTION_EXPORT = "fr.delaguila.sunoexporter.EXPORT"
        const val ACTION_CONVERT = "fr.delaguila.sunoexporter.CONVERT"
        const val ACTION_CANCEL = "fr.delaguila.sunoexporter.CANCEL"
        const val EXTRA_CLIPS = "clips"
        const val EXTRA_URIS = "uris"
        private const val CHANNEL_ID = "suno_export"
        private const val ALERT_CHANNEL_ID = "suno_alert"
        private const val NOTIF_ID = 42
        private const val ALERT_ID = 43

        val state = MutableStateFlow(JobState())
        private var runningJob: Job? = null

        fun clearStatus() {
            if (!state.value.running) {
                state.value = JobState()
            }
        }

        fun cancel(ctx: Context) {
            runningJob?.cancel()
            runningJob = null
            if (state.value.running) {
                state.value = JobState(
                    running = false,
                    message = "Opération annulée",
                    errors = state.value.errors,
                    finishedAt = System.currentTimeMillis()
                )
            }
            runCatching {
                ctx.stopService(Intent(ctx, ExportService::class.java))
            }
        }

        fun exportClips(ctx: Context, clips: List<Clip>) {
            val arr = JSONArray()
            clips.forEach { arr.put(it.raw) }
            start(ctx, Intent(ctx, ExportService::class.java).apply {
                action = ACTION_EXPORT
                putExtra(EXTRA_CLIPS, arr.toString())
            })
        }

        fun convertFiles(ctx: Context, uris: List<String>) {
            start(ctx, Intent(ctx, ExportService::class.java).apply {
                action = ACTION_CONVERT
                putExtra(EXTRA_URIS, uris.toTypedArray())
            })
        }

        private fun start(ctx: Context, intent: Intent) {
            try {
                androidx.core.content.ContextCompat.startForegroundService(ctx, intent)
            } catch (_: Exception) {}
        }
    }

    private val scope = CoroutineScope(Dispatchers.Default + Job())

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        createChannel()
        val action = intent?.action
        if (action == ACTION_CANCEL) {
            runningJob?.cancel()
            runningJob = null
            state.value = JobState(
                running = false,
                message = "Opération annulée",
                errors = state.value.errors,
                finishedAt = System.currentTimeMillis()
            )
            stopSelf()
            return START_NOT_STICKY
        }
        if (runningJob?.isActive == true) {
            stopSelf(startId)
            return START_NOT_STICKY
        }
        startForeground(NOTIF_ID, buildNotification("Démarrage…"))
        when (action) {
            ACTION_EXPORT -> {
                val json = intent.getStringExtra(EXTRA_CLIPS) ?: "[]"
                runningJob = scope.launch { runExport(json) }
            }
            ACTION_CONVERT -> {
                val uris = intent.getStringArrayExtra(EXTRA_URIS)?.toList() ?: emptyList()
                runningJob = scope.launch { runConvert(uris) }
            }
            else -> stopSelf()
        }
        return START_NOT_STICKY
    }

    private fun update(kind: String, current: Int, total: Int, message: String, errors: List<String>) {
        state.value = JobState(true, kind, current, total, message, errors)
        val text = "$message (${current + 1}/$total)"
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.notify(NOTIF_ID, buildNotification(text))
    }

    private fun buildNotification(text: String): Notification {
        val pi = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle(getString(R.string.app_name))
            .setContentText(text)
            .setSmallIcon(R.drawable.ic_stat_note)
            .setOngoing(true)
            .setContentIntent(pi)
            .build()
    }

    private fun createChannel() {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "Exports Suno", NotificationManager.IMPORTANCE_LOW)
        )
        nm.createNotificationChannel(
            NotificationChannel(ALERT_CHANNEL_ID, "Fin de traitement", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "Alerte quand un export ou une conversion est terminé"
            }
        )
    }

    private suspend fun runExport(clipsJson: String) {
        val api = SunoApi(applicationContext)
        val arr = JSONArray(clipsJson)
        val errors = ArrayList<String>()
        for (i in 0 until arr.length()) {
            val raw = arr.optJSONObject(i) ?: continue
            val clip = rawToClip(raw) ?: continue
            update("export", i, arr.length(), "Export de « ${clip.title} »", errors)
            try {
                exportOne(api, clip)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                errors.add("${clip.title}: ${e.message}")
            }
        }
        finishJob("Export terminé", errors)
    }

    /** Paroles d'un clip : aligned_lyrics (repères ms) sinon page publique.
     *  Renvoie null si aucune source ne répond — l'export/conversion continue sans.
     *  Les causes d'échec sont remontées pour le diagnostic (notification + logcat). */
    var lastLyricsError: String? = null
        private set

    private suspend fun fetchLyrics(api: SunoApi, clipId: String): Triple<String, List<LyricsSync.Cue>, String>? {
        val alignedErr = runCatching { LyricsSync.parseAligned(api.alignedLyrics(clipId)) }
            .fold(
                onSuccess = { cues ->
                    if (cues.isNotEmpty()) {
                        val text = cues.sortedBy { c -> c.ms }.joinToString("\n") { c -> c.text }
                        lastLyricsError = null
                        return Triple(text, cues, "Suno (aligned_lyrics/v3)")
                    }
                    "réponse vide"
                },
                onFailure = { it.message ?: it.javaClass.simpleName }
            )
        val public = runCatching { api.publicLyrics(clipId) }
        val publicText = public.getOrNull()
        if (public.isSuccess && !publicText.isNullOrBlank()) {
            lastLyricsError = null
            return Triple(publicText, emptyList(), "Page publique Suno")
        }
        val publicErr = public.exceptionOrNull()?.let { it.message ?: it.javaClass.simpleName }
            ?: "aucun texte extrait"
        lastLyricsError = "aligned_lyrics: $alignedErr ; page publique: $publicErr"
        android.util.Log.i("SunoExporter", "fetchLyrics($clipId) échoué: $lastLyricsError")
        return null
    }

    private suspend fun exportOne(api: SunoApi, clip: Clip) {
        // Le feed ne fournit plus la durée ni parfois les paroles : on
        // rafraîchit la fiche du clip si des champs du sidecar manquent.
        var meta = if (clip.duration <= 0.0 || clip.lyrics.isBlank() || clip.imageUrl.isBlank())
            api.clip(clip.id) ?: clip else clip
        var cues = emptyList<LyricsSync.Cue>()
        var syncSource = ""
        if (meta.lyrics.isBlank()) {
            // Un échec ici ne doit jamais faire échouer l'export audio.
            fetchLyrics(api, clip.id)?.let { (text, parsed, source) ->
                meta = meta.copy(lyrics = text)
                cues = parsed; syncSource = source
            }
        }

        val rights = api.mangoRights(clip.id)
        val mediaUrl = MangoCrypto.mediaUrlFor(rights, clip.id)
        val media = api.getBytes(mediaUrl)
        val plain = MangoCrypto.decryptMedia(rights, clip.id, media, api.currentToken())

        val pattern = Prefs.filenamePattern(applicationContext)
        val rawName = when (pattern) {
            "title" -> meta.title
            "artist_title" -> "${meta.artist} - ${meta.title}"
            else -> "${meta.title} - ${meta.artist}"
        }
        val base = Store.sanitize(rawName)
        val m4aUri = Store.insert(applicationContext, "$base.m4a", "audio/mp4")
            ?: throw SunoException("Impossible de créer le fichier m4a")
        contentResolver.openOutputStream(m4aUri)?.use { it.write(plain) }
        Store.finish(applicationContext, m4aUri)

        val txtUri = Store.insert(applicationContext, "$base.txt", "text/plain")
        txtUri?.let {
            contentResolver.openOutputStream(it)?.use { os -> os.write(Sidecar.build(meta, cues, syncSource).toByteArray()) }
            Store.finish(applicationContext, it)
        }
        if (cues.isNotEmpty()) {
            val lrcUri = Store.insert(applicationContext, "$base.lrc", "text/plain")
            lrcUri?.let {
                contentResolver.openOutputStream(it)?.use { os ->
                    os.write(LyricsSync.toLrc(cues).toByteArray())
                }
                Store.finish(applicationContext, it)
            }
        }
    }

    private suspend fun runConvert(uriStrings: List<String>) {
        val api = SunoApi(applicationContext)
        val errors = ArrayList<String>()
        val files = Store.list(applicationContext).associateBy { it.uri.toString() }
        for ((i, us) in uriStrings.withIndex()) {
            val file = files[us] ?: continue
            update("convert", i, uriStrings.size, "Conversion de « ${file.name} »", errors)
            try {
                val sidecar = Store.sidecarFor(applicationContext, file)
                val sidecarText = sidecar?.let { Store.readText(applicationContext, it) }
                var meta = sidecarText?.let { Sidecar.parse(it) }
                if (meta?.lyricsSync?.isEmpty() == true) {
                    // Repères dans un .lrc compagnon si le sidecar n'en a pas.
                    val current = meta
                    Store.lrcFor(applicationContext, file)?.let { l ->
                        val cues = LyricsSync.parseLrc(Store.readText(applicationContext, l) ?: "")
                        if (cues.isNotEmpty() && current != null) meta = current.copy(lyricsSync = cues, syncSource = "LRC")
                    }
                }
                // v1.13 : sidecar sans paroles (export d'une version antérieure
                // ou échec réseau à l'export) → nouvelle tentative ici, et TXT
                // réécrit sur place pour ne pas retenter à chaque conversion.
                val cur = meta
                if (cur != null && cur.lyrics.isBlank() && cur.clipId.isNotBlank()) {
                    val got = fetchLyrics(api, cur.clipId)
                    if (got != null) {
                        val (text, parsed, source) = got
                        val updated = cur.copy(lyrics = text, lyricsSync = parsed, syncSource = source)
                        meta = updated
                        sidecar?.let { sc ->
                            runCatching {
                                contentResolver.openOutputStream(sc.uri)?.use { os ->
                                    os.write(Sidecar.build(updated, parsed, source).toByteArray())
                                }
                            }
                        }
                        if (parsed.isNotEmpty()) {
                            val lrcUri = Store.insert(applicationContext, file.baseName + ".lrc", "text/plain")
                            if (lrcUri != null) {
                                contentResolver.openOutputStream(lrcUri)?.use { it.write(LyricsSync.toLrc(parsed).toByteArray()) }
                                Store.finish(applicationContext, lrcUri)
                            }
                        }
                    } else {
                        // Trace la cause dans le TXT (reformatée à chaque tentative)
                        // pour le diagnostic sans polluer l'interface.
                        val reason = lastLyricsError ?: "sources indisponibles"
                        sidecar?.let { sc ->
                            runCatching {
                                val base = (sidecarText ?: "").lineSequence()
                                    .filterNot { it.startsWith("lyrics_error:") }.joinToString("\n")
                                contentResolver.openOutputStream(sc.uri)?.use { os ->
                                    os.write((base.trimEnd() + "\nlyrics_error: $reason\n").toByteArray())
                                }
                            }
                        }
                    }
                }
                var cover: ByteArray? = null
                var mime = "image/jpeg"
                var coverError: String? = null
                var imgUrl = meta?.imageUrl ?: ""
                if (!imgUrl.startsWith("http") && meta?.clipId?.isNotBlank() == true) {
                    // Sidecar d'une version antérieure sans image_url : on
                    // récupère l'URL depuis la fiche du clip.
                    val cid = meta?.clipId.orEmpty()
                    imgUrl = runCatching { api.clip(cid)?.imageUrl ?: "" }.getOrDefault("")
                }
                if (imgUrl.startsWith("http")) {
                    try {
                        cover = api.getBytes(imgUrl)
                        mime = sniffImageMime(cover)
                    } catch (e: Exception) {
                        cover = null
                        coverError = e.message ?: e.javaClass.simpleName
                    }
                }
                val outName = file.baseName + ".mp3"
                val outUri = Store.insert(applicationContext, outName, "audio/mpeg")
                    ?: throw SunoException("Impossible de créer le MP3")
                contentResolver.openOutputStream(outUri)?.use { os ->
                    Mp3Converter.convert(applicationContext, file.uri, meta, cover, mime, os)
                }
                Store.finish(applicationContext, outUri)
                if (coverError != null) {
                    errors.add("${file.name}: pochette non récupérée ($coverError)")
                } else if (Prefs.deleteSourcesAfterConvert(applicationContext)) {
                    // MP3 créé sans erreur : on retire la source m4a et ses sidecars.
                    Store.delete(applicationContext, file.uri)
                    sidecar?.let { Store.delete(applicationContext, it.uri) }
                    Store.lrcFor(applicationContext, file)?.let { Store.delete(applicationContext, it.uri) }
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                errors.add("${file.name}: ${e.message}")
            }
        }
        finishJob("Conversion terminée", errors)
    }

    private fun rawToClip(raw: JSONObject): Clip? {
        // Reuse SunoApi.normalize logic via a minimal path: store raw and re-fetch is wasteful;
        // instead parse the fields we serialized.
        val id = raw.optString("id").ifBlank { return null }
        val tagsArr = raw.optJSONArray("tags")
        val tags = when {
            tagsArr != null -> (0 until tagsArr.length()).mapNotNull { tagsArr.optString(it, null) }.joinToString(", ")
            else -> raw.optString("tags", "")
        }
        val lyricsObj = raw.optJSONObject("lyrics")
        val lyrics = extractLyrics(raw).ifBlank { lyricsObj?.optString("lyrics", "") ?: "" }
        return Clip(
            id = id,
            title = raw.optString("title").ifBlank { "Suno Track" },
            artist = raw.optString("display_name").ifBlank { raw.optString("author").ifBlank { "Suno AI" } },
            tags = tags,
            model = raw.optString("major_model_version", ""),
            duration = extractDuration(raw),
            createdAt = raw.optString("created_at", ""),
            prompt = raw.optString("prompt").ifBlank { raw.optString("gpt_description_prompt", "") },
            lyrics = lyrics,
            imageUrl = raw.optString("image_large_url").ifBlank { raw.optString("image_url", "") },
            audioUrl = raw.optString("audio_url", ""),
            workspaceId = raw.optJSONObject("project")?.optString("id").orEmpty(),
            raw = raw
        )
    }

    private fun sniffImageMime(b: ByteArray): String = when {
        b.size >= 8 && b[0] == 0x89.toByte() && b[1] == 'P'.code.toByte() &&
            b[2] == 'N'.code.toByte() && b[3] == 'G'.code.toByte() -> "image/png"
        b.size >= 12 && String(b, 0, 4, Charsets.ISO_8859_1) == "RIFF" &&
            String(b, 8, 4, Charsets.ISO_8859_1) == "WEBP" -> "image/webp"
        b.size >= 3 && b[0] == 0xFF.toByte() && b[1] == 0xD8.toByte() -> "image/jpeg"
        else -> "image/jpeg"
    }

    private fun finishJob(message: String, errors: List<String>) {
        state.value = JobState(false, "", 0, 0, message, errors, System.currentTimeMillis())
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val pi = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE
        )
        val text = if (errors.isEmpty()) message else "$message — ${errors.size} erreur(s)"
        // Alerte tête haute sur le canal « Fin de traitement » : sonore et visible
        // même si la notification de progression (canal discret) est passée sous silence.
        nm.notify(ALERT_ID, NotificationCompat.Builder(this, ALERT_CHANNEL_ID)
            .setContentTitle(getString(R.string.app_name))
            .setContentText(text)
            .setStyle(NotificationCompat.InboxStyle().also { s ->
                s.setBigContentTitle(text)
                errors.takeLast(6).forEach { s.addLine(it) }
            })
            .setSmallIcon(R.drawable.ic_stat_note)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setAutoCancel(true)
            .setContentIntent(pi)
            .build())
        stopSelf()
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }
}
