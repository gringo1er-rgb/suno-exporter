package fr.delaguila.sunoexporter

import android.app.AlertDialog
import android.media.MediaPlayer
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import android.text.Html
import android.text.InputType
import android.view.Gravity
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

class LyricsActivity : ComponentActivity() {
    private var audio: Uri? = null
    private var name = ""
    private var doc = LyricsDocument()
    private var busy = false
    private lateinit var lyrics: EditText
    private lateinit var song: EditText
    private lateinit var info: TextView
    private lateinit var progress: TextView
    private val controls = mutableListOf<Button>()
    private var stopPlayback: (() -> Unit)? = null
    private val client = OkHttpClient.Builder().followRedirects(false).callTimeout(18,TimeUnit.SECONDS).build()
    private val picker = registerForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { result ->
        if (result.isNotEmpty()) task("Lecture des fichiers…", { loadSelection(result) })
    }

    override fun onCreate(savedInstanceState:Bundle?) {
        super.onCreate(savedInstanceState)
        val sc = ScrollView(this).apply { isFillViewport = true }
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(20),dp(14),dp(20),dp(28)) }
        sc.addView(root); setContentView(sc)
        fun text(value:String, size:Float) = TextView(this).apply { text = value; textSize = size; setPadding(0,dp(6),0,dp(5)); root.addView(this) }
        fun button(label:String, action:()->Unit) = Button(this).apply { text = label; isAllCaps = false; setOnClickListener { action() }; controls.add(this); root.addView(this) }
        text("Suno Paroles",26f)
        text("Choisis un audio local (M4A, WAV ou MP3) et, si disponibles, son TXT et son LRC.",15f)
        button("Choisir les fichiers") { picker.launch(arrayOf("*/*")) }
        info = text("",14f)
        song = EditText(this).apply {
            hint = "Lien public du morceau ou ID Suno"; inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
            setSingleLine(true); root.addView(this)
        }
        button("Récupérer les paroles publiques") { fetch() }
        lyrics = EditText(this).apply {
            hint = "Paroles : importe, colle ou modifie le texte ici"; gravity = Gravity.TOP
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE; minLines=4; maxLines=8
            root.addView(this)
        }
        button("Caler les lignes à l’écoute") { syncByTap() }
        button("Exporter MP3 + TXT + LRC") { convert() }
        progress = text("Destination : Téléchargements/SunoParoles",14f)
        updateInfo()
    }

    private fun dp(value:Int) = (value*resources.displayMetrics.density).toInt()
    private fun updateInfo() { info.text = "${name.ifBlank { "Aucun fichier audio" }} · ${doc.cues.size} repère(s)" }
    private fun currentLyrics() = lyrics.text.toString().trim()
    private fun task(label:String, action:suspend ()->Unit) {
        if (busy) return
        busy=true; controls.forEach { it.isEnabled=false }; song.isEnabled=false; lyrics.isEnabled=false; progress.text=label
        lifecycleScope.launch {
            try { action() }
            catch (e:CancellationException) { throw e }
            catch (e:Exception) { progress.text="Échec : ${e.message ?: "opération impossible"}" }
            finally { busy=false; controls.forEach { it.isEnabled=true }; song.isEnabled=true; lyrics.isEnabled=true }
        }
    }
    private fun displayName(u:Uri) = contentResolver.query(u,arrayOf(OpenableColumns.DISPLAY_NAME),null,null,null)?.use { c ->
        if (c.moveToFirst()) c.getString(0) else null
    } ?: error("Nom de fichier introuvable")
    private fun readTextFile(u:Uri):String = checkNotNull(contentResolver.openInputStream(u)).use {
        val out=java.io.ByteArrayOutputStream(); val buf=ByteArray(8192)
        while (true) { val n=it.read(buf); if (n<0) break; check(out.size()+n <= 512*1024) { "Fichier TXT/LRC trop volumineux" }; out.write(buf,0,n) }
        out.toString("UTF-8").removePrefix("\uFEFF")
    }
    private suspend fun loadSelection(items:List<Uri>) {
        val prior = doc.copy(lyrics=currentLyrics())
        val selection = withContext(Dispatchers.IO) {
            val by=items.map { displayName(it) to it }.groupBy { it.first.substringAfterLast('.').lowercase() }
            val audios=listOf("m4a","mp4","wav","mp3").flatMap { by[it].orEmpty() }
            require(audios.size <= 1 && by["txt"].orEmpty().size <= 1 && by["lrc"].orEmpty().size <= 1) { "Sélectionne un seul morceau et un seul fichier de chaque type" }
            val a=audios.singleOrNull()
            val txt=by["txt"]?.singleOrNull()?.second
            val lrc=by["lrc"]?.singleOrNull()?.second
            require(a!=null || txt!=null || lrc!=null) { "Choisis un audio, un TXT ou un LRC" }
            val prev=if (a!=null) LyricsDocument() else prior
            var data=if (txt!=null) {
                val raw=readTextFile(txt)
                LyricsDocument.parse(raw).let { if (it.fields.isEmpty() && it.lyrics.isBlank() && it.cues.isEmpty() && raw.isNotBlank()) it.copy(lyrics=raw.trim()) else it }
            } else prev
            if (lrc!=null) {
                val cues=parseLrc(readTextFile(lrc)); require(cues.isNotEmpty()) { "Aucun repère valide dans le LRC" }
                data=data.copy(cues=cues,fields=data.fields+ ("lyrics_sync_source" to "LRC importé"))
            }
            Triple(a,data,txt!=null)
        }
        selection.first?.let { (n,u) -> audio=u; name=n; song.setText("") }
        doc=selection.second
        lyrics.setText(doc.lyrics.ifBlank { doc.cues.joinToString("\n") { it.text } })
        doc.fields["clip_id"]?.takeIf { PublicLyrics.songId(it)!=null }?.let { song.setText(it) }
        updateInfo(); progress.text="Fichiers chargés."
    }
    private fun fetch() {
        val id=PublicLyrics.songId(song.text.toString())
        if (id==null) { progress.text="Indique un lien public https://suno.com/song/… ou l’ID du morceau."; return }
        task("Recherche des paroles publiques…") {
            val value=withContext(Dispatchers.IO) {
                val request=Request.Builder().url("https://suno.com/song/$id").header("Accept-Language","en-US,en;q=0.9").build()
                client.newCall(request).execute().use { r ->
                    check(r.isSuccessful) { "Page publique indisponible (HTTP ${r.code})" }
                    val body=checkNotNull(r.body).source()
                    check(!body.request(2L*1024*1024+1)) { "Page trop volumineuse" }
                    PublicLyrics.extract(body.readUtf8()) { snippet -> Html.fromHtml(snippet.replace("\n","<br>"),Html.FROM_HTML_MODE_LEGACY).toString() }
                        ?: error("Texte complet introuvable. Tu peux le copier depuis la page Suno et le coller ici.")
                }
            }
            doc=doc.copy(lyrics=value,fields=doc.fields+("clip_id" to id))
            lyrics.setText(value); progress.text="Paroles récupérées. Aucun repère n’a été ajouté par Suno."
        }
    }
    private fun convert() {
        val u=audio ?: run { progress.text="Choisis un fichier audio."; return }
        val stem=name.substringBeforeLast('.')
        val fields=if (doc.fields["title"].isNullOrBlank()) doc.fields+("title" to stem) else doc.fields
        val result=doc.copy(fields=fields,lyrics=currentLyrics())
        task("Conversion en cours… garde l’application ouverte.") {
            val filename=withContext(Dispatchers.IO) { SaveLocal.export(applicationContext,u,result,stem) }
            progress.text="$filename → Téléchargements/SunoParoles · " + if(result.cues.isEmpty()) "sans repères" else "${result.cues.size} repère(s) + fichier LRC"
        }
    }
    private fun syncByTap() {
        val u=audio ?: run { progress.text="Choisis un fichier audio."; return }
        val rows=currentLyrics().lines().map(String::trim).filter { it.isNotBlank() && !it.matches(Regex("\\[.*]")) }
        if (rows.isEmpty()) { progress.text="Charge ou colle d’abord les paroles."; return }
        val cues=mutableListOf<Cue>()
        var index=0
        val actions=mutableListOf<Button>()
        val container=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL; setPadding(dp(16),dp(6),dp(16),0) }
        val line=TextView(this).apply { textSize=18f; container.addView(this) }
        fun render() { line.text=rows.getOrNull(index)?.let { "${index+1}/${rows.size} · $it" } ?: "Fin des paroles" }
        render()
        val seek=SeekBar(this).apply { isEnabled=false; container.addView(this) }
        val player=MediaPlayer()
        var ready=false
        fun b(label:String,f:()->Unit) { actions.add(Button(this).apply { text=label; isAllCaps=false; isEnabled=false; setOnClickListener { f() }; container.addView(this) }) }
        b("Lecture / Pause") { if(player.isPlaying) player.pause() else player.start() }
        b("Marquer le début de la ligne") {
            val ms=player.currentPosition.coerceAtLeast(0)
            if(index<rows.size && (cues.lastOrNull()?.ms ?: -1)<ms) { cues.add(Cue(ms,rows[index++])); render() }
        }
        b("Ignorer cette ligne") { if(index<rows.size){ index++; render() } }
        b("Revenir d’une ligne") { if(index>0){ index--; if(cues.lastOrNull()?.text==rows[index]) cues.removeAt(cues.lastIndex); render() } }
        val d=AlertDialog.Builder(this).setTitle("Synchronisation manuelle").setView(container)
            .setNegativeButton("Annuler",null).setPositiveButton("Garder les repères") { _,_->
                if(cues.isNotEmpty()) { doc=doc.copy(cues=cues.toList(),fields=doc.fields+("lyrics_sync_source" to "Calage manuel")); updateInfo() }
            }.create()
        d.setOnDismissListener { stopPlayback=null; player.release() }
        stopPlayback={ d.dismiss() }
        d.show()
        try {
            player.setDataSource(this,u)
            player.setOnPreparedListener { mp -> ready=true; seek.max=mp.duration.coerceAtLeast(1); seek.isEnabled=true; actions.forEach { it.isEnabled=true } }
            player.setOnErrorListener { _,_,_ -> d.dismiss(); progress.text="Lecture de l’audio impossible."; true }
            seek.setOnSeekBarChangeListener(object:SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(view:SeekBar,p:Int,fromUser:Boolean) {}
                override fun onStartTrackingTouch(view:SeekBar) {}
                override fun onStopTrackingTouch(view:SeekBar) { if(ready) player.seekTo(view.progress) }
            })
            player.prepareAsync()
        } catch (_:Exception) { d.dismiss(); progress.text="Lecture de l’audio impossible." }
    }
    override fun onStop() { stopPlayback?.invoke(); super.onStop() }
}
