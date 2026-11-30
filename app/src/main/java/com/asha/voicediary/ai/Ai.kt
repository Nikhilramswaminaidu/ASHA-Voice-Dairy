package com.asha.voicediary.ai

import com.asha.voicediary.BuildConfig
import com.asha.voicediary.data.Patient
import com.asha.voicediary.logic.Forms
import com.asha.voicediary.logic.Rules
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate

/** What the AI heard. Decisions (form fit, name match, questions, danger) stay in code. */
data class Extraction(
    val form: String, val values: Map<String, String>, val heardName: String,
    val candidateIds: List<Long>, val unclear: String, val raw: String = "",
    val unknown: Set<String> = emptySet(), // fields she said she does not know: left blank and not asked again
) {
    /** For the offline queue. Only validated values: the model's raw JSON is never stored. */
    fun toJson(): String = JSONObject().put("form", form).put("values", JSONObject(values)).put("heardName", heardName)
        .put("candidateIds", JSONArray(candidateIds)).put("unclear", unclear).put("unknown", JSONArray(unknown)).toString()

    companion object {
        fun fromJson(s: String): Extraction? = if (s.isBlank()) null else JSONObject(s).let { o ->
            val v = o.getJSONObject("values")
            val ids = o.getJSONArray("candidateIds"); val unk = o.getJSONArray("unknown")
            Extraction(o.getString("form"), v.keys().asSequence().associateWith { v.getString(it) }, o.getString("heardName"),
                List(ids.length()) { ids.getLong(it) }, o.getString("unclear"), unknown = List(unk.length()) { unk.getString(it) }.toSet())
        }
    }
}

/** One AI provider that turns Hinglish speech into values for one official register form (asha-forms.json). */
interface VisitExtractor {
    val label: String              // provider + model, for the debug panel
    fun available(): Boolean       // key present
    /** Sends the cached-static [system] prompt and the per-visit [user] message; returns the model's JSON text. */
    suspend fun complete(system: String, user: String, schema: Map<String, Any>): String
}

/**
 * The only door the rest of the app uses. Picks the provider from local.properties (AI_PROVIDER, default gemini),
 * builds the prompt, and re-validates every value against the form in code. Never trusts the model's JSON.
 * Gemini's free tier may use prompts to improve Google's products: fine for the made-up demo village only.
 * For real patient data use a paid tier (or Claude) and a backend that holds the keys.
 */
object Ai {
    private val provider: VisitExtractor
        get() = if (BuildConfig.AI_PROVIDER.equals("claude", true)) ClaudeExtractor else GeminiExtractor

    val label get() = provider.label
    fun available() = provider.available()

    /** How a spoken correction after the read-back is sent: only the fields she names change. */
    fun correction(speech: String) = "Sudhaar (correction) — sirf yeh badlo, baaki values waise hi rakho: $speech"

    /**
     * First extraction ([form] = null), an answer to a question, or a spoken correction.
     * Returns the merged values (existing + new) for the form, validated in code.
     * [today] = the day she spoke, so "kal" in a recording finished later still means the right date.
     */
    suspend fun update(form: String?, current: Map<String, String>, speech: String, patients: List<Patient>, today: LocalDate = LocalDate.now()): Extraction {
        val user = buildString {
            appendLine("Today: $today")
            appendLine("PATIENT LIST (id: name, family, kind):")
            patients.forEach { appendLine("${it.id}: ${it.name}, ${it.family}, ${it.kind}") }
            if (form != null) appendLine("CURRENT FORM: $form\nCURRENT VALUES: ${JSONObject(current)}")
            appendLine("NEW SPEECH FROM ASHA: $speech")
        }
        val raw = provider.complete(Prompt.SYSTEM, user, Prompt.schema)
        return Prompt.parse(raw, form, current)
    }
}

/** The shared prompt, output schema and parser. Same for every provider. */
object Prompt {
    val RULES = """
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
        - "pata nahi" / "maloom nahi" / "yaad nahi" about a field means its value is exactly "unknown", and it is about that
          field only. It is never "no", "none", "absent", "normal" or "not_done". Examples:
          "albumin ka pata nahi" -> urine_albumin "unknown"; "peshab ki jaanch ka pata nahi" -> urine_albumin "unknown";
          "albumin test nahi hua, pata nahi" -> urine_albumin "unknown"; "albumin test nahi hua" -> urine_albumin "not_done";
          "judwa ka pata nahi" -> twins "unknown". Symptoms not mentioned at all -> leave symptoms out, not "none".

        Other output:
        - patient_name_heard: ALWAYS the person's name if she says one anywhere in the speech, as she said it
          ("" only if no name at all). For pregnancy_registration also put that woman's name in woman_name.
          patient_ids: ids from the patient list that could match phonetically (Sunita / Suneeta / Sunitha are
          the same); empty for a new registration.
        - unclear_part: if one part of the speech is garbled and matters, a 2-5 word Roman-Hindi description of it
          (e.g. "BP wala hissa"); else "".
        - If a CURRENT FORM is given, keep that form_id and return only fields the new speech gives or corrects.

        FORMS (field id (type, unit): options — label):
    """.trimIndent()

    /** Static prompt: rules + every form's askable fields (ids, types, options, required; no Hindi questions). */
    val SYSTEM: String by lazy {
        RULES + "\n" + Forms.all.joinToString("\n") { f ->
            "\n## ${f.id} — ${f.title}\n" + f.fields.filter { it.asked }.joinToString("\n") { x ->
                buildString {
                    append("- ${x.id} (${x.type}${x.unit?.let { ", $it" } ?: ""}${if (x.required) ", required" else ""})")
                    if (x.options.isNotEmpty()) append(": ${x.options.joinToString("|")}")
                    append(" — ${x.label}")
                }
            }
        }
    }

    val schema: Map<String, Any> by lazy {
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

    /** Parses the model JSON; keeps the current form if given; drops fields not in the form; cleans each value. */
    fun parse(raw: String, form: String?, current: Map<String, String>): Extraction {
        val o = JSONObject(raw)
        val spec = Forms.form(form ?: o.getString("form_id"))
        val arr = o.getJSONArray("values")
        val entries = List(arr.length()) { arr.getJSONObject(it) }
        val unknown = entries.filter { it.optString("value").trim().equals("unknown", true) }.map { it.optString("field") }.toSet()
        val fresh = entries.mapNotNull { e ->
            val f = spec.field(e.optString("field"))?.takeIf { it.asked && it.id !in unknown } ?: return@mapNotNull null
            Forms.clean(f, e.optString("value"))?.let { f.id to it }
        }.toMap()
        val heardName = o.optString("patient_name_heard")
        // A registration's name was said once already: never ask "naam?" again because the model put it only in heardName.
        val nameFix = spec.field("woman_name")?.takeIf { (current + fresh)["woman_name"].isNullOrBlank() }
            ?.let { f -> Forms.clean(f, Rules.nameOnly(heardName))?.let { mapOf(f.id to it) } }.orEmpty()
        return Extraction(
            form = spec.id,
            values = current - unknown + fresh + nameFix,
            heardName = heardName,
            candidateIds = o.optJSONArray("patient_ids")?.let { a -> List(a.length()) { a.optLong(it) } } ?: emptyList(),
            unclear = o.optString("unclear_part"),
            raw = raw,
            unknown = unknown,
        )
    }
}
