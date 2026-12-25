package fr.delaguila.sunoexporter

import android.content.Context
import android.media.MediaPlayer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Aperçu audio des clips (flux Mango déchiffré en cache) et des fichiers locaux
 * (M4A/MP3) via MediaPlayer. Un seul flux à la fois ; re-taper arrête.
 */
object Player {
    sealed class State {
        data object Idle : State()
        data class Loading(
            val clipId: String,
            val title: String = "",
            val artist: String = "",
            val imageUrl: String = ""
        ) : State()

        data class Playing(
            val clipId: String,
            val title: String = "",
            val artist: String = "",
            val imageUrl: String = "",
            val positionMs: Int = 0,
            val durationMs: Int = 0,
            val isPaused: Boolean = false
        ) : State()
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val _state = MutableStateFlow<State>(State.Idle)
    val stateFlow: StateFlow<State> = _state.asStateFlow()

    val state: State get() = _state.value

    private var mp: MediaPlayer? = null
    private var ticker: Job? = null

    private fun publish(s: State) {
        _state.value = s
    }

    private fun startTicker(clipId: String, title: String, artist: String, imageUrl: String) {
        ticker?.cancel()
        ticker = scope.launch {
            while (isActive) {
                val p = mp ?: break
                val playing = runCatching { p.isPlaying }.getOrDefault(false)
                val pos = runCatching { p.currentPosition }.getOrDefault(0).coerceAtLeast(0)
                val dur = runCatching { p.duration }.getOrDefault(0).coerceAtLeast(0)
                val cur = _state.value
                if (cur is State.Playing && cur.clipId == clipId) {
                    _state.value = cur.copy(
                        positionMs = pos,
                        durationMs = dur,
                        isPaused = !playing
                    )
                } else {
                    _state.value = State.Playing(
                        clipId = clipId,
                        title = title,
                        artist = artist,
                        imageUrl = imageUrl,
                        positionMs = pos,
                        durationMs = dur,
                        isPaused = !playing
                    )
                }
                delay(250)
            }
        }
    }

    suspend fun toggle(ctx: Context, api: SunoApi, clip: Clip) {
        val cur = state
        if ((cur is State.Playing && cur.clipId == clip.id) ||
            (cur is State.Loading && cur.clipId == clip.id)
        ) {
            stop()
            return
        }
        stop()
        publish(State.Loading(clip.id, clip.title, clip.artist, clip.imageUrl))
        try {
            val rights = api.mangoRights(clip.id)
            val url = MangoCrypto.mediaUrlFor(rights, clip.id)
            val media = api.getBytes(url)
            val plain = MangoCrypto.decryptMedia(rights, clip.id, media, api.currentToken())
            val file = withContext(Dispatchers.IO) {
                ctx.cacheDir.listFiles()?.filter { it.name.startsWith("preview_") }?.forEach { it.delete() }
                File(ctx.cacheDir, "preview_${clip.id}.m4a").also { it.writeBytes(plain) }
            }
            val p = MediaPlayer()
            try {
                p.setDataSource(file.path)
                p.setOnCompletionListener { stop() }
                p.setOnErrorListener { _, _, _ -> stop(); true }
                withContext(Dispatchers.IO) { p.prepare() }
            } catch (e: Exception) {
                p.release()
                throw e
            }
            mp = p
            val dur = runCatching { p.duration }.getOrDefault(0).coerceAtLeast(0)
            publish(State.Playing(clip.id, clip.title, clip.artist, clip.imageUrl, 0, dur, false))
            p.start()
            startTicker(clip.id, clip.title, clip.artist, clip.imageUrl)
        } catch (e: Exception) {
            stop()
            throw e
        }
    }

    suspend fun toggleLocal(ctx: Context, file: StoredFile) {
        val key = file.uri.toString()
        val cur = state
        if ((cur is State.Playing && cur.clipId == key) ||
            (cur is State.Loading && cur.clipId == key)
        ) {
            stop()
            return
        }
        stop()
        publish(State.Loading(key, file.baseName, file.ext.uppercase()))
        try {
            val p = MediaPlayer()
            try {
                p.setDataSource(ctx, file.uri)
                p.setOnCompletionListener { stop() }
                p.setOnErrorListener { _, _, _ -> stop(); true }
                withContext(Dispatchers.IO) { p.prepare() }
            } catch (e: Exception) {
                p.release()
                throw e
            }
            mp = p
            val dur = runCatching { p.duration }.getOrDefault(0).coerceAtLeast(0)
            publish(State.Playing(key, file.baseName, file.ext.uppercase(), "", 0, dur, false))
            p.start()
            startTicker(key, file.baseName, file.ext.uppercase(), "")
        } catch (e: Exception) {
            stop()
            throw e
        }
    }

    fun togglePauseResume() {
        val p = mp ?: return
        val cur = _state.value as? State.Playing ?: return
        runCatching {
            if (p.isPlaying) {
                p.pause()
                _state.value = cur.copy(isPaused = true)
            } else {
                p.start()
                _state.value = cur.copy(isPaused = false)
            }
        }
    }

    fun seekTo(ms: Int) {
        val p = mp ?: return
        val cur = _state.value as? State.Playing ?: return
        runCatching {
            val clamped = ms.coerceIn(0, cur.durationMs.coerceAtLeast(0))
            p.seekTo(clamped)
            _state.value = cur.copy(positionMs = clamped)
        }
    }

    fun stop() {
        ticker?.cancel()
        ticker = null
        val p = mp
        mp = null
        try { p?.stop() } catch (_: Exception) {}
        try { p?.release() } catch (_: Exception) {}
        publish(State.Idle)
    }
}
