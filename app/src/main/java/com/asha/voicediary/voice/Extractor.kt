package com.asha.voicediary.voice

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
import com.asha.voicediary.data.Patient
import com.asha.voicediary.logic.Forms
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.time.Duration
import java.time.LocalDate

/** What the LLM heard. Decisions (form fit, name match, questions, danger) stay in code. */
data class Extraction(val form: String, val values: Map<String, String>, val heardName: String, val candidateIds: List<Long>, val unclear: String, val raw: String = "")

/**
 * Turns Hinglish speech into values for one official register form (asha-forms.json) with Claude Haiku.
 * Facts only, never advice. Every value is re-validated against the field's type and options in code.
 */
object Extractor {
    private const val MODEL = "claude-haiku-5-5"

    private val client: AnthropicClient by lazy {
        AnthropicOkHttpClient.builder().apiKey(BuildConfig.ANTHROPIC_API_KEY)
            .timeout(Duration.ofSeconds(20)).maxRetries(1) // one retry on network errors; then the visit is queued
            .build()
    }

    private val RULES = """
        You fill an official Indian health register form for an ASHA (village health worker) from what she said.
        Input is spoken Hindi mixed with English and regional words, transcribed by a machine, and may contain
        transcription errors. Infer the intended words.

        Glossary: sujan = swelling, khoon ki kami = anaemia, teeka = vaccine, pet dard = abdominal pain,
        bukhar = fever, doodh nahi pee raha = not feeding, sir dard = headache, dhundhla dikhna = blurred vision,
        khoon aana = bleeding, dauri / daura = convulsions, thanda = cold, tez saans = fast breathing,
        peela / peeliya = jaundice, ulti = vomiting, dast = diarrhoea, khansi = cough, wazan = weight, goli = tablet,
        mahine = months, hafte = weeks, naal = umbilical cord, aanwal = placenta, beta = male, beti = female,
        operation se = caesarean, ghar par = home, sarkari aspatal = district hospital / chc / phc as said.

        Numbers may be spoken any way: "dedh sau by sau" = 150/100, "150 over 100" = 150/100,
        "ek sau pachaas" = 150, "sava sau" = 125, "dhai" = 2.5, "saade teen" = 3.5, "pachpan kilo" = 55.

        Choosing form_id (a visit fills exactly one form):
        - pregnancy_registration: a newly found pregnancy being registered (new woman, LMP, "naya registration").
        - anc_visit: check-up of a pregnant woman (BP, weight, Hb, iron tablets during pregnancy).
        - delivery_outcome: she reports a delivery that happened (date, place, normal/operation, baby born).
        - pnc_hbnc_visit: home visit after delivery to the mother and newborn (pads, baby temperature, feeding, cord).
        - hbyc_visit: home visit to a young child of 3-15 months (growth, feeding, vaccines, ORS, MUAC).
        - eligible_couple_followup: monthly family-planning visit to a married woman (method in use, missed period).

        Values (one entry per field she clearly said or that follows directly from what she said):
        - field: a field id of the chosen form only. value: as a string.
        - number: digits only, in the unit shown ("55", "2.5", "98.6"). Fahrenheit for temperature.
        - boolean: "yes" or "no". Use "no" only when she said so ("sujan nahi hai" -> no swelling).
        - choice: exactly one option code. multi_choice: option codes joined by commas, or "none" if she said
          there is no such problem ("koi takleef nahi" -> symptoms "none").
        - date: YYYY-MM-DD; resolve "kal" / "parso" / "das din pehle" from Today. phone: the digits said.
        - Never fill computed fields; they are not listed. Never record HIV status, even if said.
        - Do not invent values. If she didn't say it, leave the field out.

        Other output:
        - patient_name_heard: the name as she said it ("" if none). patient_ids: ids from the patient list that
          could match phonetically (Sunita / Suneeta / Sunitha are the same). Empty for a new registration.
        - unclear_part: if one part of the speech is garbled and matters, a 2-5 word Roman-Hindi description of it
          (e.g. "BP wala hissa"); else "".
        - If a CURRENT FORM is given, keep that form_id and return only fields the new speech gives or corrects.

        FORMS (field id (type, unit): options — label):
    """.trimIndent()

    /** Static prompt: rules + every form's askable fields. Cached; volatile data goes in the user turn. */
    private val SYSTEM: String by lazy {
        RULES + "\n" + Forms.all.joinToString("\n") { f ->
            "\n## ${f.id} — ${f.title}\n" + f.fields.filter { it.asked }.joinToString("\n") { x ->
                buildString {
                    append("- ${x.id} (${x.type}${x.unit?.let { ", $it" } ?: ""})")
                    if (x.options.isNotEmpty()) append(": ${x.options.joinToString("|")}")
                    append(" — ${x.label}")
                }
            }
        }
    }

    private val schema: Map<String, Any> by lazy {
        val fieldIds = Forms.all.flatMap { f -> f.fields.filter { it.asked }.map { it.id } }.distinct()
        mapOf(
            "type" to "object",
            "additionalProperties" to false,
            "properties" to mapOf(
                "form_id" to mapOf("type" to "string", "enum" to Forms.all.map { it.id }),
                "patient_name_heard" to mapOf("type" to "string"),
                "patient_ids" to mapOf("type" to "array", "items" to mapOf("type" to "integer")),
                "values" to mapOf(
                    "type" to "array",
                    "items" to mapOf(
                        "type" to "object", "additionalProperties" to false,
                        "properties" to mapOf("field" to mapOf("type" to "string", "enum" to fieldIds), "value" to mapOf("type" to "string")),
                        "required" to listOf("field", "value"),
                    ),
                ),
                "unclear_part" to mapOf("type" to "string"),
            ),
            "required" to listOf("form_id", "patient_name_heard", "patient_ids", "values", "unclear_part"),
        )
    }

    fun available() = BuildConfig.ANTHROPIC_API_KEY.isNotBlank()

    /** How a spoken correction after the read-back is sent: only the fields she names change. */
    fun correction(speech: String) = "Sudhaar (correction) — sirf yeh badlo, baaki values waise hi rakho: $speech"

    /**
     * First extraction ([form] = null), an answer to a question, or a spoken correction.
     * Returns the merged values (existing + new) for the form, validated in code.
     */
    suspend fun update(form: String?, current: Map<String, String>, speech: String, patients: List<Patient>): Extraction =
        withContext(Dispatchers.IO) {
            val today = LocalDate.now()
            val user = buildString {
                appendLine("Today: $today")
                appendLine("PATIENT LIST (id: name, family, kind):")
                patients.forEach { appendLine("${it.id}: ${it.name}, ${it.family}, ${it.kind}") }
                if (form != null) appendLine("CURRENT FORM: $form\nCURRENT VALUES: ${JSONObject(current)}")
                appendLine("NEW SPEECH FROM ASHA: $speech")
            }
            val params = MessageCreateParams.builder()
                .model(MODEL)
                .maxTokens(4000L)
                .systemOfTextBlockParams(listOf(
                    TextBlockParam.builder().text(SYSTEM).cacheControl(CacheControlEphemeral.builder().build()).build()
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
            val raw = msg.content().mapNotNull { it.text().orElse(null)?.text() }.joinToString("")
            val o = JSONObject(raw)
            val formId = form ?: o.getString("form_id")
            val spec = Forms.form(formId)
            val arr = o.getJSONArray("values")
            val fresh = List(arr.length()) { arr.getJSONObject(it) }.mapNotNull { e ->
                val f = spec.field(e.getString("field"))?.takeIf { it.asked } ?: return@mapNotNull null
                Forms.clean(f, e.getString("value"))?.let { f.id to it }
            }.toMap()
            Extraction(
                form = spec.id,
                values = current + fresh,
                heardName = o.optString("patient_name_heard"),
                candidateIds = o.optJSONArray("patient_ids")?.let { a -> List(a.length()) { a.getLong(it) } } ?: emptyList(),
                unclear = o.optString("unclear_part"),
                raw = raw,
            )
        }
}
