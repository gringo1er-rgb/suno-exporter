package fr.delaguila.sunoexporter

import android.content.Context
import android.media.MediaPlayer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Aperçu audio des clips sans exporter : télécharge le flux Mango, le
 * déchiffre dans le cache privé de l'app puis le lit avec MediaPlayer.
 * Un seul clip à la fois ; re-taper sur « lecture » arrête.
 */
object Player {
    sealed class State {
        object Idle : State()
        data class Loading(val clipId: String) : State()
        data class Playing(val clipId: String) : State()
    }

    @Volatile var state: State = State.Idle
        private set
    private var mp: MediaPlayer? = null
    private var listener: ((State) -> Unit)? = null

    fun setListener(l: ((State) -> Unit)?) { listener = l }

    private fun publish(s: State) {
        state = s
        listener?.invoke(s)
    }

    suspend fun toggle(ctx: Context, api: SunoApi, clip: Clip) {
        val cur = state
        if ((cur is State.Playing && cur.clipId == clip.id) ||
            (cur is State.Loading && cur.clipId == clip.id)) {
            stop()
            return
        }
        stop()
        publish(State.Loading(clip.id))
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
            publish(State.Playing(clip.id))
            p.start()
        } catch (e: Exception) {
            stop()
            throw e
        }
    }

    fun stop() {
        val p = mp
        mp = null
        try { p?.stop() } catch (_: Exception) {}
        p?.release()
        publish(State.Idle)
    }
}
