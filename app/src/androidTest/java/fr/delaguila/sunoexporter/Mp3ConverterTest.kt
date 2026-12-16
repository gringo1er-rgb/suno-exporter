package fr.delaguila.sunoexporter

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * Régression : certaines conversions doublaient la durée du MP3 (décodeur
 * rendant du PCM 32 bits lu comme du 16 bits). La durée réelle est mesurée
 * en décodant le MP3 et en comptant les échantillons — pas via l'estimation
 * (peu fiable sans trame Xing) de MediaExtractor.
 */
@RunWith(AndroidJUnit4::class)
class Mp3ConverterTest {

    private fun convertAndProbe(asset: String) {
        val ctx: Context = ApplicationProvider.getApplicationContext()
        val src = File(ctx.filesDir, asset)
        // L'asset vit dans l'APK de test : contexte d'instrumentation, pas cible.
        androidx.test.platform.app.InstrumentationRegistry.getInstrumentation()
            .context.assets.open(asset).use { i -> src.outputStream().use { o -> i.copyTo(o) } }
        val out = File(ctx.filesDir, asset + ".out.mp3")
        out.outputStream().use { os ->
            Mp3Converter.convert(ctx, Uri.fromFile(src), null, null, "image/jpeg", os)
        }
        val ext = ctx.getExternalFilesDir(null)
        out.copyTo(File(ext, out.name), overwrite = true)
        // Avec la trame Xing, l'estimation de MediaExtractor doit être juste.
        val ex = MediaExtractor()
        ex.setDataSource(out.path, null)
        var track = -1
        for (i in 0 until ex.trackCount) {
            if (ex.getTrackFormat(i).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true) { track = i; break }
        }
        ex.selectTrack(track)
        val estUs = ex.getTrackFormat(track).getLong(MediaFormat.KEY_DURATION)
        ex.release()
        val est = estUs / 1_000_000.0
        assertTrue("$asset → durée extracteur = ${est}s (Xing absent ?)", est in 2.4..3.8)
        val seconds = mp3DurationSeconds(out)
        assertTrue("$asset → durée décodée = ${seconds}s (attendu ~3s), taille=${out.length()}o",
            seconds in 2.4..3.8)
    }

    private fun mp3DurationSeconds(file: File): Double {
        val ex = MediaExtractor()
        ex.setDataSource(file.path, null)
        var track = -1
        var rate = 44100
        for (i in 0 until ex.trackCount) {
            val f = ex.getTrackFormat(i)
            if (f.getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true) {
                track = i
                rate = f.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                break
            }
        }
        assertTrue("piste audio absente", track >= 0)
        ex.selectTrack(track)
        val dec = MediaCodec.createDecoderByType("audio/mpeg")
        dec.configure(ex.getTrackFormat(track), null, null, 0)
        dec.start()
        val info = MediaCodec.BufferInfo()
        var frames = 0L
        var eosOut = false
        while (!eosOut) {
            val inIdx = dec.dequeueInputBuffer(10000)
            if (inIdx >= 0) {
                val buf = dec.getInputBuffer(inIdx)!!
                val size = ex.readSampleData(buf, 0)
                if (size < 0) dec.queueInputBuffer(inIdx, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                else { dec.queueInputBuffer(inIdx, 0, size, ex.sampleTime, 0); ex.advance() }
            }
            val outIdx = dec.dequeueOutputBuffer(info, 10000)
            if (outIdx >= 0) {
                val ch = dec.outputFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                frames += info.size.toLong() / (2 * ch)
                dec.releaseOutputBuffer(outIdx, false)
                if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) eosOut = true
            }
        }
        dec.stop(); dec.release(); ex.release()
        return frames.toDouble() / rate
    }

    @Test fun aacM4a() = convertAndProbe("test.aac.m4a")
    @Test fun opusOgg() = convertAndProbe("test.opus.ogg")
}
