package com.asha.voicediary.ai

import com.asha.voicediary.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.Base64

/**
 * Default provider: Google Gemini (free tier) via the REST generateContent endpoint. JSON-only output under the
 * shared response schema. 20 s timeout; one retry on a network error or 503; on 429 waits the suggested time
 * (or 10 s) and retries once. After that the caller queues the transcript.
 */
object GeminiExtractor : VisitExtractor {
    private val model get() = BuildConfig.GEMINI_MODEL.ifBlank { "gemini-3.5-flash-lite" }
    override val label get() = "gemini · $model"

    override fun available() = BuildConfig.GEMINI_API_KEY.isNotBlank()

    private class Retryable(val waitMs: Long, msg: String) : IOException(msg)

    override suspend fun complete(system: String, user: String, schema: Map<String, Any>): String = withContext(Dispatchers.IO) {
        val body = JSONObject()
            .put("systemInstruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", system))))
            .put("contents", JSONArray().put(JSONObject().put("role", "user").put("parts", JSONArray().put(JSONObject().put("text", user)))))
            .put("generationConfig", JSONObject()
                .put("temperature", 0) // ignored by Gemini 3.6+; honoured by Flash-Lite
                .put("responseMimeType", "application/json")
                .put("responseJsonSchema", JSONObject(schema)))
            .toString()
        postRetrying(body)
    }

    private suspend fun postRetrying(body: String) = try { post(body) } catch (e: IOException) {
        delay(if (e is Retryable) e.waitMs else 500)
        post(body)
    }

    /** Recording -> verbatim transcript, "" if nobody speaks. Throws IOException when it is worth trying again later. */
    suspend fun transcribe(audio: File, mime: String): String = withContext(Dispatchers.IO) {
        val parts = JSONArray()
            .put(JSONObject().put("text", "Transcribe this recording word for word in Hindi/Hinglish exactly as spoken. " +
                "Output only the transcript. If there is no speech, output NO_SPEECH."))
            .put(JSONObject().put("inlineData", JSONObject().put("mimeType", mime).put("data", Base64.getEncoder().encodeToString(audio.readBytes()))))
        val body = JSONObject().put("contents", JSONArray().put(JSONObject().put("role", "user").put("parts", parts)))
            .put("generationConfig", JSONObject().put("temperature", 0)).toString()
        postRetrying(body).trim().let { if ("NO_SPEECH" in it) "" else it }
    }

    private fun post(body: String): String {
        val conn = (URL("https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent").openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"; doOutput = true; connectTimeout = 20_000; readTimeout = 60_000
            setRequestProperty("x-goog-api-key", BuildConfig.GEMINI_API_KEY)
            setRequestProperty("Content-Type", "application/json")
        }
        conn.outputStream.use { it.write(body.toByteArray()) }
        val code = conn.responseCode
        if (code !in 200..299) {
            val err = conn.errorStream?.bufferedReader()?.readText().orEmpty()
            val msg = runCatching { JSONObject(err).getJSONObject("error").optString("message") }.getOrDefault(err).take(200)
            when (code) {
                429 -> throw Retryable(retryDelayMs(conn, err), "Gemini 429 (free-tier limit): $msg")
                500, 503 -> throw Retryable(1_000, "Gemini $code: $msg")
                else -> error("Gemini $code: $msg")
            }
        }
        val o = JSONObject(conn.inputStream.bufferedReader().readText())
        val parts = o.getJSONArray("candidates").getJSONObject(0).getJSONObject("content").getJSONArray("parts")
        // Thinking models may return thought parts first; the answer is the last non-thought text part.
        return (parts.length() - 1 downTo 0).map { parts.getJSONObject(it) }
            .first { !it.optBoolean("thought") && it.has("text") }.getString("text")
    }

    /** Retry-After header, else google.rpc.RetryInfo.retryDelay ("12s"), else 10 s. Capped at 30 s. */
    private fun retryDelayMs(conn: HttpURLConnection, err: String): Long {
        conn.getHeaderField("Retry-After")?.toLongOrNull()?.let { return (it * 1000).coerceAtMost(30_000) }
        val s = Regex("\"retryDelay\"\\s*:\\s*\"([0-9.]+)s\"").find(err)?.groupValues?.get(1)?.toDoubleOrNull()
        return ((s ?: 10.0) * 1000).toLong().coerceAtMost(30_000)
    }
}
