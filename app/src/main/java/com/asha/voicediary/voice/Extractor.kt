package com.asha.voicediary.voice

import com.anthropic.client.AnthropicClient
import com.anthropic.client.okhttp.AnthropicOkHttpClient
import com.anthropic.core.JsonValue
import com.anthropic.models.messages.JsonOutputFormat
import com.anthropic.models.messages.MessageCreateParams
import com.anthropic.models.messages.OutputConfig
import com.anthropic.models.messages.StopReason
import com.asha.voicediary.BuildConfig
import com.asha.voicediary.data.Patient
import com.asha.voicediary.data.Visit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate

/** What the LLM heard besides the record itself. Decisions (name match, questions, danger) stay in code. */
data class Meta(val heardName: String, val candidateIds: List<Long>, val status: Map<String, String>, val unclear: String)

/** Turns Hinglish speech into a strict JSON visit record with Claude Haiku. Facts only, never advice. */
object Extractor {
    private const val MODEL = "claude-haiku-5-5"

    private val client: AnthropicClient by lazy {
        AnthropicOkHttpClient.builder().apiKey(BuildConfig.ANTHROPIC_API_KEY).build()
    }

    private val SYSTEM = """
        You fill a visit record for an ASHA (village health worker) in India from what she said.
        Input is spoken Hindi mixed with English and regional words, transcribed by a machine, and may contain
        transcription errors. Infer the intended words.

        Glossary: sujan = swelling, khoon ki kami = anaemia, teeka = vaccine, pet dard = stomach pain,
        bukhar = fever, doodh nahi pee raha = not feeding, sir dard = headache, dhundhla dikhna = blurred vision,
        khoon aana / bleeding = bleeding, thanda = cold to touch, tez saans = fast breathing, peela = yellow skin,
        ulti = vomiting, khansi = cough, wazan = weight, goli = tablet, mahine = months.

        Numbers may be spoken any way: "dedh sau by sau" = 150/100, "150 over 100" = 150/100,
        "ek sau pachaas" = 150, "sava sau" = 125, "dhai" = 2.5, "saat mahine" = 7 months.

        Rules:
        - patient_name_heard: the name as she said it. patient_ids: ids from the patient list that could match
          (phonetically: Sunita / Suneeta / Sunitha are the same). Empty if no name.
        - visit_type: pregnancy_check, after_delivery, newborn, vaccination or other.
        - symptoms: use these codes when they apply: swelling, headache, blurred_vision, bleeding, not_feeding,
          fever, cold_to_touch, fast_breathing, yellow_skin, stomach_pain, anaemia, vomiting, cough.
          Anything else as a short Roman-Hindi phrase.
        - meds_given / meds_missing / vaccines: short Roman-Hindi names as she would say them ("iron ki goli", "Penta-2").
        - next_visit_in_days: days from today if she mentions the next visit, else null.
        - field_status: for each field, "filled" if clearly said, "uncertain" if guessed or garbled, "missing" if not said.
        - unclear_part: if one part of the speech is garbled and matters, a 2-5 word Roman-Hindi description of that part
          (e.g. "BP wala hissa"); else "".
        - If a CURRENT RECORD is given, return the full record, changing only fields the new speech gives or corrects.
        - Never add a diagnosis or advice. Record only what she said. Do not invent values: use null.
    """.trimIndent()

    private fun nullable(type: String) = mapOf("anyOf" to listOf(mapOf("type" to type), mapOf("type" to "null")))
    private val strList = mapOf("type" to "array", "items" to mapOf("type" to "string"))
    private val statusFields = listOf("patient", "preg_month", "bp", "weight", "hb", "symptoms", "meds", "vaccines", "next_visit")

    private val schema: Map<String, Any> = mapOf(
        "type" to "object",
        "additionalProperties" to false,
        "properties" to mapOf(
            "patient_name_heard" to mapOf("type" to "string"),
            "patient_ids" to mapOf("type" to "array", "items" to mapOf("type" to "integer")),
            "visit_type" to mapOf("type" to "string", "enum" to listOf("pregnancy_check", "after_delivery", "newborn", "vaccination", "other")),
            "preg_month" to nullable("integer"),
            "bp_sys" to nullable("integer"),
            "bp_dia" to nullable("integer"),
            "weight_kg" to nullable("number"),
            "hb" to nullable("number"),
            "symptoms" to strList,
            "meds_given" to strList,
            "meds_missing" to strList,
            "vaccines" to strList,
            "next_visit_in_days" to nullable("integer"),
            "field_status" to mapOf(
                "type" to "object", "additionalProperties" to false,
                "properties" to statusFields.associateWith { mapOf("type" to "string", "enum" to listOf("filled", "missing", "uncertain")) },
                "required" to statusFields,
            ),
            "unclear_part" to mapOf("type" to "string"),
        ),
        "required" to listOf(
            "patient_name_heard", "patient_ids", "visit_type", "preg_month", "bp_sys", "bp_dia", "weight_kg", "hb",
            "symptoms", "meds_given", "meds_missing", "vaccines", "next_visit_in_days", "field_status", "unclear_part",
        ),
    )

    fun available() = BuildConfig.ANTHROPIC_API_KEY.isNotBlank()

    /**
     * One call for everything: first extraction (current = null), filling a missing field from an answer,
     * or applying a spoken correction. Returns the updated visit (still unsaved) plus what was heard.
     */
    suspend fun update(current: Visit?, speech: String, patients: List<Patient>, currentMeta: Meta? = null): Pair<Visit, Meta> =
        withContext(Dispatchers.IO) {
            val today = LocalDate.now()
            val user = buildString {
                appendLine("Today: $today")
                appendLine("PATIENT LIST (id: name, family, kind):")
                patients.forEach { appendLine("${it.id}: ${it.name}, ${it.family}, ${it.kind}") }
                if (current != null) appendLine("CURRENT RECORD: ${toJson(current, currentMeta)}")
                appendLine("NEW SPEECH FROM ASHA: $speech")
            }
            val params = MessageCreateParams.builder()
                .model(MODEL)
                .maxTokens(4000L)
                .system(SYSTEM)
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
            val text = msg.content().mapNotNull { it.text().orElse(null)?.text() }.joinToString("")
            fromJson(JSONObject(text), current ?: Visit(), today)
        }

    private fun toJson(v: Visit, m: Meta?) = JSONObject().apply {
        put("patient_name_heard", m?.heardName ?: "")
        put("patient_ids", JSONArray(m?.candidateIds ?: listOfNotNull(v.patientId)))
        put("visit_type", v.type)
        put("preg_month", v.pregMonth ?: JSONObject.NULL)
        put("bp_sys", v.bpSys ?: JSONObject.NULL)
        put("bp_dia", v.bpDia ?: JSONObject.NULL)
        put("weight_kg", v.weightKg ?: JSONObject.NULL)
        put("hb", v.hb ?: JSONObject.NULL)
        put("symptoms", JSONArray(v.symptoms))
        put("meds_given", JSONArray(v.medsGiven))
        put("meds_missing", JSONArray(v.medsMissing))
        put("vaccines", JSONArray(v.vaccines))
    }

    private fun JSONObject.intOrNull(k: String) = if (isNull(k)) null else getDouble(k).toInt()
    private fun JSONObject.dblOrNull(k: String) = if (isNull(k)) null else getDouble(k)
    private fun JSONObject.strings(k: String) = optJSONArray(k)?.let { a -> List(a.length()) { a.getString(it) } } ?: emptyList()

    private fun fromJson(o: JSONObject, base: Visit, today: LocalDate): Pair<Visit, Meta> {
        val st = o.optJSONObject("field_status")
        val meta = Meta(
            heardName = o.optString("patient_name_heard"),
            candidateIds = o.optJSONArray("patient_ids")?.let { a -> List(a.length()) { a.getLong(it) } } ?: emptyList(),
            status = statusFields.associateWith { st?.optString(it, "missing") ?: "missing" },
            unclear = o.optString("unclear_part"),
        )
        val v = base.copy(
            type = o.optString("visit_type", "other"),
            pregMonth = o.intOrNull("preg_month"),
            bpSys = o.intOrNull("bp_sys"),
            bpDia = o.intOrNull("bp_dia"),
            weightKg = o.dblOrNull("weight_kg"),
            hb = o.dblOrNull("hb"),
            symptoms = o.strings("symptoms"),
            medsGiven = o.strings("meds_given"),
            medsMissing = o.strings("meds_missing"),
            vaccines = o.strings("vaccines"),
            nextVisitDay = o.intOrNull("next_visit_in_days")?.let { today.toEpochDay() + it } ?: base.nextVisitDay,
        )
        return v to meta
    }
}
