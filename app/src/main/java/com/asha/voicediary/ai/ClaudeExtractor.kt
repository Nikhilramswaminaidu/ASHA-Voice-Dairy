package com.asha.voicediary.ai

import com.anthropic.client.AnthropicClient
import com.anthropic.client.okhttp.AnthropicOkHttpClient
import com.anthropic.core.JsonValue
import com.anthropic.models.messages.CacheControlEphemeral
import com.anthropic.models.messages.JsonOutputFormat
import com.anthropic.models.messages.MessageCreateParams
import com.anthropic.models.messages.OutputConfig
import com.anthropic.models.messages.StopReason
import com.anthropic.models.messages.TextBlockParam
import com.asha.voicediary.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.Duration

/** Optional provider: Claude Haiku 5.5 with structured JSON output and a cached system prompt. */
object ClaudeExtractor : VisitExtractor {
    private const val MODEL = "claude-haiku-5-5"
    override val label = "claude · $MODEL"

    private val client: AnthropicClient by lazy {
        AnthropicOkHttpClient.builder().apiKey(BuildConfig.ANTHROPIC_API_KEY)
            .timeout(Duration.ofSeconds(20)).maxRetries(1) // one retry on network errors; then the visit is queued
            .build()
    }

    override fun available() = BuildConfig.ANTHROPIC_API_KEY.isNotBlank()

    override suspend fun complete(system: String, user: String, schema: Map<String, Any>): String = withContext(Dispatchers.IO) {
        val params = MessageCreateParams.builder()
            .model(MODEL)
            .maxTokens(4000L)
            .systemOfTextBlockParams(listOf(
                TextBlockParam.builder().text(system).cacheControl(CacheControlEphemeral.builder().build()).build()
            ))
            .outputConfig(
                OutputConfig.builder()
                    .effort(OutputConfig.Effort.LOW)
                    .format(
                        JsonOutputFormat.builder().schema(
                            JsonOutputFormat.Schema.builder()
                                .putAllAdditionalProperties(schema.mapValues { JsonValue.from(it.value) })
                                .build()
                        ).build()
                    )
                    .build()
            )
            .addUserMessage(user)
            .build()
        val msg = client.messages().create(params)
        if (msg.stopReason().orElse(null) == StopReason.REFUSAL) error("refused")
        msg.content().mapNotNull { it.text().orElse(null)?.text() }.joinToString("")
    }
}
