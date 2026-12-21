package fr.delaguila.sunoexporter

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.provider.MediaStore.Downloads
import kotlinx.coroutines.ensureActive
import kotlin.coroutines.coroutineContext

object SaveLocal {
    const val folder = "Download/SunoParoles/"
    suspend fun export(ctx:Context, audio:Uri, doc:LyricsDocument, name:String):String {
        val base = name.replace(Regex("[\\p{Cntrl}/\\\\:*?\"<>|]"),"_").trim().trim('.').take(100).ifBlank { "Morceau" }
        val r = ctx.contentResolver
        val pending = ArrayList<Uri>()
        fun write(ext:String, mime:String, actualBase:String, save:(java.io.OutputStream)->Unit):Uri {
            val values = ContentValues().apply {
                put(Downloads.DISPLAY_NAME,"$actualBase.$ext"); put(Downloads.MIME_TYPE,mime)
                put(Downloads.RELATIVE_PATH,folder); put(Downloads.IS_PENDING,1)
            }
            val u = checkNotNull(r.insert(Downloads.EXTERNAL_CONTENT_URI,values)) { "Impossible de créer le fichier .$ext" }
            pending.add(u)
            checkNotNull(r.openOutputStream(u)).use(save)
            return u
        }
        try {
            val mp3 = write("mp3","audio/mpeg",base) { Mp3Converter.convert(ctx,audio,doc,it) }
            val display = r.query(mp3,arrayOf(Downloads.DISPLAY_NAME),null,null,null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            } ?: "$base.mp3"
            val actual = display.substringBeforeLast('.')
            coroutineContext.ensureActive()
            write("txt","text/plain",actual) { it.write(doc.asTxt().toByteArray()) }
            if (doc.cues.isNotEmpty()) write("lrc","application/octet-stream",actual) { it.write(doc.lrc().toByteArray()) }
            coroutineContext.ensureActive()
            pending.forEach { u -> check(r.update(u, ContentValues().apply { put(Downloads.IS_PENDING,0) },null,null)==1) }
            return display
        } catch (e:Exception) {
            pending.forEach { runCatching { r.delete(it,null,null) } }
            throw e
        }
    }
}
