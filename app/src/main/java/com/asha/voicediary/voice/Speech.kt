package com.asha.voicediary.voice

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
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

/**
 * What one listen produced. [engine]: "google-ondevice", "google", "sarvam" or "none".
 * [sttMs]: time from the end of speech to the transcript. [problem]: "offline_no_hindi" when there is no internet
 * and no on-device Hindi, so nothing could be recognised.
 */
data class Heard(val text: String, val audioPath: String? = null, val engine: String = "", val sttMs: Long = 0, val problem: String? = null)

/** Is there working internet? Debug builds can pretend there isn't (stage demo without airplane mode). */
object Net {
    private fun prefs(ctx: Context) = ctx.getSharedPreferences("asha", Context.MODE_PRIVATE)
    fun simulatedOffline(ctx: Context) = BuildConfig.DEBUG && prefs(ctx).getBoolean("simulate_offline", false)
    fun simulateOffline(ctx: Context, on: Boolean) = prefs(ctx).edit().putBoolean("simulate_offline", on).apply()

    fun online(ctx: Context): Boolean {
        if (simulatedOffline(ctx)) return false
        val cm = ctx.getSystemService(ConnectivityManager::class.java)
        val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
    }
}

/** Everything the phone says and hears. */
class Speech(private val ctx: Context) {
    val partial = MutableStateFlow("")   // live transcript / status shown under the mic
    val level = MutableStateFlow(0f)     // 0..1 mic loudness, for the pulsing ring
    private val language = LANGUAGE
    @Volatile private var stopRequested = false
    private var recognizer: SpeechRecognizer? = null
    /** elapsedRealtime when the last listen stopped (tap, silence or limit). For the debug timings. */
    var endedAt = 0L; private set

    // ---------- Text to speech (on-device, free) ----------
    private val ttsReady = CompletableDeferred<Boolean>()
    private val tts = TextToSpeech(ctx) { ttsReady.complete(it == TextToSpeech.SUCCESS) }
    private val waiting = mutableMapOf<String, CancellableContinuation<Unit>>()

    init {
        tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(id: String) {}
            override fun onDone(id: String) { synchronized(waiting) { waiting.remove(id) }?.resume(Unit) }
            override fun onStop(id: String, interrupted: Boolean) { onDone(id) } // flushed by a newer message: don't wait for it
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

    fun shutdown() { stopRequested = true; tts.shutdown(); recognizer?.destroy() }

    fun online(): Boolean = Net.online(ctx)

    /**
     * Listen until she taps stop or goes quiet. Main engine: Google's recognizer (on-device when available).
     * Sarvam only when its key is set and the phone is online; its WAV is kept so a failed upload can be queued.
     */
    suspend fun listen(keyterms: List<String> = emptyList()): Heard {
        stopRequested = false
        partial.value = ""
        if (BuildConfig.SARVAM_API_KEY.isNotBlank() && online()) {
            val wav = recordWav()
            endedAt = SystemClock.elapsedRealtime()
            if (wav == null) return Heard("", engine = "sarvam")
            partial.value = "Sun rahi hoon..."
            val text = runCatching { sarvam(wav, language, keyterms) }.getOrDefault("")
            partial.value = text
            return Heard(text, wav.absolutePath, "sarvam", SystemClock.elapsedRealtime() - endedAt)
        }
        return recognize()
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

    // ---------- Offline: record now, finish later ----------
    data class Recording(val file: File, val seconds: Int)

    // ponytail: calibration knobs. Quiet only ends a recording after clear speech, so a soft voice is never cut off.
    private val recordQuietMs = 8_000L
    private val recordMaxMs = 180_000L

    /** Records to app-private storage (AAC/m4a, mono, 16 kHz) until a tap, a long silence, or 3 minutes. Null = nothing recorded. */
    @SuppressLint("MissingPermission")
    suspend fun recordOffline(): Recording? = withContext(Dispatchers.IO) {
        stopRequested = false
        partial.value = ""
        val file = File(File(ctx.filesDir, PENDING_DIR).apply { mkdirs() }, "visit_${System.currentTimeMillis()}.m4a")
        @Suppress("DEPRECATION")
        val rec = if (Build.VERSION.SDK_INT >= 31) MediaRecorder(ctx) else MediaRecorder()
        val t0 = SystemClock.elapsedRealtime()
        val ok = try {
            rec.setAudioSource(MediaRecorder.AudioSource.VOICE_RECOGNITION)
            rec.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            rec.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            rec.setAudioChannels(1); rec.setAudioSamplingRate(16_000); rec.setAudioEncodingBitRate(32_000)
            rec.setOutputFile(file.absolutePath)
            rec.prepare(); rec.start()
            var lastLoud = 0L
            while (isActive && !stopRequested) { // no suspending delay: a cancelled job still stops the recorder cleanly
                Thread.sleep(100)
                val now = SystemClock.elapsedRealtime()
                val amp = rec.maxAmplitude
                level.value = (amp / 8000f).coerceIn(0f, 1f)
                if (amp > silenceAmp) lastLoud = now
                val sec = (now - t0) / 1000
                partial.value = "⏺ रिकॉर्ड हो रहा है… %d:%02d".format(sec / 60, sec % 60)
                if (now - t0 > recordMaxMs || (lastLoud > 0 && now - lastLoud > recordQuietMs)) break
            }
            rec.stop(); true
        } catch (e: Exception) { false } // mic busy, or stopped before any audio arrived
        finally { rec.release(); level.value = 0f }
        endedAt = SystemClock.elapsedRealtime()
        val seconds = ((endedAt - t0) / 1000).toInt()
        if (ok && seconds >= 1) Recording(file, seconds) else { file.delete(); null }
    }

    /**
     * Rough offline transcript of a recording, for the danger check. Reads the saved file, not the mic: Android lets
     * only one app hear the mic, so a recognizer running beside the recorder could silence her recording.
     * Null = this phone has no offline Hindi (or is older than Android 13). [onText] gets the text as it grows.
     */
    suspend fun transcribeOffline(rec: Recording, onText: (String) -> Unit): String? {
        if (Build.VERSION.SDK_INT < 33) return null
        val pcm = File(ctx.cacheDir, "offline_${System.nanoTime()}.pcm")
        try {
            withContext(Dispatchers.IO) { runCatching { decodeToPcm(rec.file, pcm) } }.getOrElse { return null }
            return withContext(Dispatchers.Main) {
                val engines = buildList {
                    if (SpeechRecognizer.isOnDeviceRecognitionAvailable(ctx)) add(true)
                    // The normal recognizer may go online; under "Simulate offline" that would fake the result.
                    if (SpeechRecognizer.isRecognitionAvailable(ctx) && !Net.simulatedOffline(ctx)) add(false)
                }
                engines.firstNotNullOfOrNull { fileSession(it, pcm, rec.seconds, onText) }
            }
        } finally { pcm.delete() }
    }

    @androidx.annotation.RequiresApi(33)
    private suspend fun fileSession(onDevice: Boolean, pcm: File, seconds: Int, onText: (String) -> Unit): String? {
        val sr = if (onDevice) SpeechRecognizer.createOnDeviceSpeechRecognizer(ctx) else SpeechRecognizer.createSpeechRecognizer(ctx)
        val fd = android.os.ParcelFileDescriptor.open(pcm, android.os.ParcelFileDescriptor.MODE_READ_ONLY)
        val done = CompletableDeferred<String?>()
        var text = ""; var last = ""
        fun first(b: Bundle) = b.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
        fun all() = TranscriptJoiner.join(text, last)
        fun piece(b: Bundle) { text = TranscriptJoiner.join(text, first(b).ifBlank { last }); last = ""; onText(text) }
        sr.setRecognitionListener(object : RecognitionListener {
            override fun onPartialResults(b: Bundle) { last = first(b); onText(all()) }
            override fun onSegmentResults(b: Bundle) = piece(b)
            override fun onEndOfSegmentedSession() { done.complete(text) }
            override fun onResults(b: Bundle) { piece(b); done.complete(text) }
            override fun onError(error: Int) {
                done.complete(if (all().isNotBlank() || error == SpeechRecognizer.ERROR_NO_MATCH || error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT) all() else null)
            }
            override fun onReadyForSpeech(p: Bundle?) {}
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(rms: Float) {}
            override fun onBufferReceived(b: ByteArray?) {}
            override fun onEndOfSpeech() {}
            override fun onEvent(t: Int, p: Bundle?) {}
        })
        return try {
            sr.startListening(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, language)
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
                putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE, fd)
                putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_CHANNEL_COUNT, 1)
                putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_ENCODING, AudioFormat.ENCODING_PCM_16BIT)
                putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_SAMPLING_RATE, 16_000)
                putExtra(RecognizerIntent.EXTRA_SEGMENTED_SESSION, RecognizerIntent.EXTRA_AUDIO_SOURCE)
            })
            withTimeoutOrNull(10_000L + seconds * 1_000L) { done.await() } ?: all().ifBlank { null }
        } finally { sr.destroy(); fd.close() }
    }

    /** m4a -> raw 16-bit PCM at the recording's own 16 kHz mono. Blocking. */
    private fun decodeToPcm(src: File, dst: File) {
        val ex = android.media.MediaExtractor().apply { setDataSource(src.absolutePath); selectTrack(0) }
        val fmt = ex.getTrackFormat(0)
        val codec = android.media.MediaCodec.createDecoderByType(fmt.getString(android.media.MediaFormat.KEY_MIME)!!)
        try {
            codec.configure(fmt, null, null, 0); codec.start()
            val info = android.media.MediaCodec.BufferInfo()
            var inputDone = false
            dst.outputStream().channel.use { out ->
                while (true) {
                    if (!inputDone) codec.dequeueInputBuffer(10_000).takeIf { it >= 0 }?.let { i ->
                        val n = ex.readSampleData(codec.getInputBuffer(i)!!, 0)
                        inputDone = n < 0
                        codec.queueInputBuffer(i, 0, maxOf(n, 0), maxOf(ex.sampleTime, 0), if (inputDone) android.media.MediaCodec.BUFFER_FLAG_END_OF_STREAM else 0)
                        ex.advance()
                    }
                    val o = codec.dequeueOutputBuffer(info, 10_000)
                    if (o >= 0) {
                        codec.getOutputBuffer(o)!!.let { b -> b.position(info.offset); b.limit(info.offset + info.size); out.write(b) }
                        codec.releaseOutputBuffer(o, false)
                        if (info.flags and android.media.MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
                    }
                }
            }
        } finally { codec.release(); ex.release() }
    }

    private sealed interface Session {
        data class Text(val text: String) : Session
        data class Failed(val code: Int, val partial: String) : Session
    }

    // ponytail: stop rules are calibration knobs (plan 1.1): ~5 s with no new words, 2 min in total.
    private val idleMs = 5_000L
    private val totalMs = 120_000L
    private var lastWordAt = 0L
    private var noOfflineHindi = false // learnt once per app run: skip the offline attempts after they fail
    private var startedAt = 0L

    private fun timeUp(): Boolean {
        val now = SystemClock.elapsedRealtime()
        return stopRequested || now - lastWordAt > idleMs || now - startedAt > totalMs
    }

    private fun newRecognizer(onDevice: Boolean): SpeechRecognizer =
        (if (onDevice && Build.VERSION.SDK_INT >= 31) SpeechRecognizer.createOnDeviceSpeechRecognizer(ctx)
        else SpeechRecognizer.createSpeechRecognizer(ctx)).also { recognizer = it }

    /**
     * Continuous listening on Google's recognizer. It ends a session at every pause, so we keep restarting
     * and join the pieces until she taps stop, goes quiet for [idleMs], or [totalMs] passes. Main thread only.
     */
    private suspend fun recognize(): Heard = withContext(Dispatchers.Main) {
        if (!SpeechRecognizer.isRecognitionAvailable(ctx)) return@withContext Heard("", engine = "none")
        var onDevice = !noOfflineHindi && Build.VERSION.SDK_INT >= 31 && SpeechRecognizer.isOnDeviceRecognitionAvailable(ctx)
        var sr = newRecognizer(onDevice)
        startedAt = SystemClock.elapsedRealtime(); lastWordAt = startedAt
        var preferOffline = !noOfflineHindi
        var text = ""
        var problem: String? = null
        var retries = 0
        try {
            while (!timeUp()) {
                when (val r = session(sr, onDevice, preferOffline, text)) {
                    is Session.Text -> { text = TranscriptJoiner.join(text, r.text); retries = 0 }
                    is Session.Failed -> {
                        android.util.Log.d("AshaStt", "error ${r.code} onDevice=$onDevice preferOffline=$preferOffline online=${online()}")
                        text = TranscriptJoiner.join(text, r.partial)
                        when (r.code) {
                            SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> {} // a pause: listen again
                            SpeechRecognizer.ERROR_RECOGNIZER_BUSY, SpeechRecognizer.ERROR_CLIENT, SpeechRecognizer.ERROR_SERVER_DISCONNECTED -> {
                                if (stopRequested || ++retries > 5) break
                                sr.destroy(); delay(300); sr = newRecognizer(onDevice)
                            }
                            else -> {
                                if (onDevice) { // e.g. Hindi not downloaded for on-device: switch to the normal recognizer
                                    onDevice = false; sr.destroy(); delay(300); sr = newRecognizer(false); continue
                                }
                                if (preferOffline && online()) { // no offline Hindi pack: use Google's online recognition
                                    preferOffline = false; noOfflineHindi = true; sr.destroy(); delay(300); sr = newRecognizer(false); continue
                                }
                                if (text.isBlank() && !online()) problem = "offline_no_hindi"
                                break
                            }
                        }
                    }
                }
            }
        } finally { sr.destroy(); recognizer = null; level.value = 0f }
        endedAt = SystemClock.elapsedRealtime()
        partial.value = text
        Heard(text, engine = if (onDevice) "google-ondevice" else "google", problem = problem)
    }

    /** One recognizer session: until Google's own end of speech, or our stop rules (watchdog). */
    private suspend fun session(sr: SpeechRecognizer, onDevice: Boolean, preferOffline: Boolean, soFar: String): Session = coroutineScope {
        val done = CompletableDeferred<Session>()
        var last = ""
        sr.setRecognitionListener(object : RecognitionListener {
            override fun onPartialResults(b: Bundle) {
                val t = b.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
                if (t.isNotBlank() && t != last) { last = t; lastWordAt = SystemClock.elapsedRealtime() }
                partial.value = "Sun rahi hoon... " + TranscriptJoiner.join(soFar, t)
            }
            override fun onResults(b: Bundle) {
                val t = b.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty().ifBlank { last }
                if (t.isNotBlank()) lastWordAt = SystemClock.elapsedRealtime()
                done.complete(Session.Text(t))
            }
            override fun onError(error: Int) { done.complete(Session.Failed(error, last)) }
            override fun onRmsChanged(rms: Float) { level.value = (rms / 10f).coerceIn(0f, 1f) }
            override fun onReadyForSpeech(p: Bundle?) { if (soFar.isBlank()) partial.value = "Sun rahi hoon..." }
            override fun onBeginningOfSpeech() {}
            override fun onBufferReceived(b: ByteArray?) {}
            override fun onEndOfSpeech() {}
            override fun onEvent(t: Int, p: Bundle?) {}
        })
        sr.startListening(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, language)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            if (!onDevice && preferOffline) putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
        })
        val watchdog = launch {
            while (!timeUp()) delay(250)
            sr.stopListening()                                                  // Google then sends its final result,
            delay(3_000)
            done.complete(Session.Failed(SpeechRecognizer.ERROR_CLIENT, last)) // or we stop waiting for it
        }
        try { done.await() } finally { watchdog.cancel() }
    }

    companion object {
        /** MVP: Hindi only (speech in, speech out, Sarvam). */
        const val LANGUAGE = "hi-IN"
        const val PENDING_DIR = "pending_audio" // under filesDir: app-private
        fun mime(f: File) = if (f.extension == "wav") "audio/wav" else "audio/mp4"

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
                o.write("--$boundary\r\nContent-Disposition: form-data; name=\"file\"; filename=\"${wav.name}\"\r\nContent-Type: ${mime(wav)}\r\n\r\n".toByteArray())
                wav.inputStream().use { it.copyTo(o) }
                o.write("\r\n--$boundary--\r\n".toByteArray())
            }
            if (conn.responseCode !in 200..299) error("Sarvam ${conn.responseCode}: ${conn.errorStream?.bufferedReader()?.readText()}")
            return JSONObject(conn.inputStream.bufferedReader().readText()).optString("transcript")
        }
    }
}
