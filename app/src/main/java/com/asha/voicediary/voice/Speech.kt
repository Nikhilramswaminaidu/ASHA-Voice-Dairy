package com.asha.voicediary.voice

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import com.asha.voicediary.BuildConfig
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.RandomAccessFile
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import kotlin.coroutines.resume
import kotlin.math.abs

data class Heard(val text: String, val audioPath: String? = null)

/** Everything the phone says and hears. */
class Speech(private val ctx: Context) {
    val partial = MutableStateFlow("")   // live transcript / status shown under the mic
    val level = MutableStateFlow(0f)     // 0..1 mic loudness, for the pulsing ring
    var language = "hi-IN"
    @Volatile private var stopRequested = false
    private var recognizer: SpeechRecognizer? = null

    // ---------- Text to speech (on-device, free) ----------
    private val ttsReady = CompletableDeferred<Boolean>()
    private val tts = TextToSpeech(ctx) { ttsReady.complete(it == TextToSpeech.SUCCESS) }
    private val waiting = mutableMapOf<String, CancellableContinuation<Unit>>()

    init {
        tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(id: String) {}
            override fun onDone(id: String) { synchronized(waiting) { waiting.remove(id) }?.resume(Unit) }
            @Deprecated("old api") override fun onError(id: String) { synchronized(waiting) { waiting.remove(id) }?.resume(Unit) }
        })
    }

    suspend fun say(text: String) {
        if (!ttsReady.await()) return
        tts.language = Locale.forLanguageTag(language).takeIf { tts.isLanguageAvailable(it) >= 0 } ?: Locale("hi", "IN")
        tts.setSpeechRate(0.9f)
        val id = System.nanoTime().toString()
        withTimeoutOrNull(30_000) {
            suspendCancellableCoroutine { c ->
                synchronized(waiting) { waiting[id] = c }
                tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, id)
                c.invokeOnCancellation { tts.stop() }
            }
        }
    }

    fun stop() {
        stopRequested = true
        recognizer?.stopListening()
    }

    fun shutdown() { tts.shutdown(); recognizer?.destroy() }

    fun online(): Boolean {
        val cm = ctx.getSystemService(ConnectivityManager::class.java)
        val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
    }

    /**
     * Listen once. Online with a Sarvam key: record a WAV (kept on the phone) and transcribe with Sarvam.
     * If Sarvam fails the audio is still returned, so the visit can be queued. Offline: Android SpeechRecognizer.
     */
    suspend fun listen(keyterms: List<String> = emptyList()): Heard {
        stopRequested = false
        partial.value = ""
        if (BuildConfig.SARVAM_API_KEY.isNotBlank() && online()) {
            val wav = recordWav() ?: return Heard("")
            partial.value = "Sun rahi hoon..."
            val text = runCatching { sarvam(wav, language, keyterms) }.getOrDefault("")
            partial.value = text
            return Heard(text, wav.absolutePath)
        }
        return Heard(recognize())
    }

    // ponytail: amplitude threshold is a calibration knob; raise it if a noisy village street never "goes silent".
    private val silenceAmp = 1200
    private val silenceMs = 2000
    private val maxMs = 29_000 // Sarvam's quick REST endpoint is for clips under 30 s

    @SuppressLint("MissingPermission")
    private suspend fun recordWav(): File? = withContext(Dispatchers.IO) {
        val rate = 16_000
        val minBuf = AudioRecord.getMinBufferSize(rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        val rec = AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, rate, AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT, maxOf(minBuf, rate))
        if (rec.state != AudioRecord.STATE_INITIALIZED) { rec.release(); return@withContext null }
        val dir = File(ctx.filesDir, "audio").apply { mkdirs() }
        val file = File(dir, "visit_${System.currentTimeMillis()}.wav")
        val buf = ShortArray(rate / 10) // 100 ms chunks
        var total = 0; var quiet = 0; var spoke = false
        RandomAccessFile(file, "rw").use { out ->
            out.write(ByteArray(44)) // header filled in below
            rec.startRecording()
            try {
                while (isActive && !stopRequested && total < maxMs) {
                    val n = rec.read(buf, 0, buf.size)
                    if (n <= 0) continue
                    val bytes = ByteArray(n * 2)
                    var peak = 0
                    for (i in 0 until n) {
                        val s = buf[i].toInt(); peak = maxOf(peak, abs(s))
                        bytes[2 * i] = s.toByte(); bytes[2 * i + 1] = (s shr 8).toByte()
                    }
                    out.write(bytes)
                    total += 100
                    level.value = (peak / 8000f).coerceIn(0f, 1f)
                    if (peak > silenceAmp) { spoke = true; quiet = 0; partial.value = "🎙️ Bol rahi hain..." } else quiet += 100
                    if (spoke && quiet >= silenceMs) break
                    if (!spoke && total >= 8000) break // nothing said in 8 s
                }
            } finally { rec.stop(); rec.release(); level.value = 0f }
            val dataLen = (out.length() - 44).toInt()
            out.seek(0); out.write(wavHeader(dataLen, rate))
        }
        if (!spoke) { file.delete(); null } else file
    }

    private fun wavHeader(dataLen: Int, rate: Int): ByteArray {
        val b = java.nio.ByteBuffer.allocate(44).order(java.nio.ByteOrder.LITTLE_ENDIAN)
        b.put("RIFF".toByteArray()).putInt(36 + dataLen).put("WAVE".toByteArray())
        b.put("fmt ".toByteArray()).putInt(16).putShort(1).putShort(1).putInt(rate).putInt(rate * 2).putShort(2).putShort(16)
        b.put("data".toByteArray()).putInt(dataLen)
        return b.array()
    }

    private suspend fun recognize(): String = withContext(Dispatchers.Main) {
        if (!SpeechRecognizer.isRecognitionAvailable(ctx)) return@withContext ""
        val sr = SpeechRecognizer.createSpeechRecognizer(ctx).also { recognizer = it }
        try {
            suspendCancellableCoroutine { c ->
                sr.setRecognitionListener(object : RecognitionListener {
                    override fun onPartialResults(b: Bundle) {
                        b.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.let { partial.value = it }
                    }
                    override fun onResults(b: Bundle) {
                        val t = b.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull() ?: ""
                        partial.value = t; if (c.isActive) c.resume(t)
                    }
                    override fun onError(error: Int) { if (c.isActive) c.resume(partial.value) }
                    override fun onRmsChanged(rms: Float) { level.value = (rms / 10f).coerceIn(0f, 1f) }
                    override fun onReadyForSpeech(p: Bundle?) { partial.value = "🎙️ Boliye..." }
                    override fun onBeginningOfSpeech() {}
                    override fun onBufferReceived(b: ByteArray?) {}
                    override fun onEndOfSpeech() {}
                    override fun onEvent(t: Int, p: Bundle?) {}
                })
                sr.startListening(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE, language)
                    putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                    putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
                    putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 2000L)
                })
                c.invokeOnCancellation { sr.cancel() }
            }
        } finally { sr.destroy(); recognizer = null; level.value = 0f }
    }

    companion object {
        /** Sarvam speech-to-text (saaras:v4). translit mode gives Roman-script Hinglish. Blocking: call off the main thread. */
        fun sarvam(wav: File, language: String, keyterms: List<String>): String {
            val boundary = "----asha${System.nanoTime()}"
            val conn = (URL("https://api.sarvam.ai/speech-to-text").openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"; doOutput = true; connectTimeout = 15_000; readTimeout = 60_000
                setRequestProperty("api-subscription-key", BuildConfig.SARVAM_API_KEY)
                setRequestProperty("Content-Type", "multipart/form-data; boundary=$boundary")
            }
            conn.outputStream.use { o ->
                fun field(name: String, value: String) =
                    o.write("--$boundary\r\nContent-Disposition: form-data; name=\"$name\"\r\n\r\n$value\r\n".toByteArray())
                field("model", "saaras:v4")
                field("mode", "translit")
                field("language_code", language)
                if (keyterms.isNotEmpty()) field("keyterms", JSONArray(keyterms.take(50)).toString())
                o.write("--$boundary\r\nContent-Disposition: form-data; name=\"file\"; filename=\"${wav.name}\"\r\nContent-Type: audio/wav\r\n\r\n".toByteArray())
                wav.inputStream().use { it.copyTo(o) }
                o.write("\r\n--$boundary--\r\n".toByteArray())
            }
            if (conn.responseCode !in 200..299) error("Sarvam ${conn.responseCode}: ${conn.errorStream?.bufferedReader()?.readText()}")
            return JSONObject(conn.inputStream.bufferedReader().readText()).optString("transcript")
        }
    }
}
