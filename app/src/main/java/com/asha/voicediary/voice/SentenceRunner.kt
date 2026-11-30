package com.asha.voicediary.voice

import com.asha.voicediary.ai.Ai
import com.asha.voicediary.ai.Extraction
import com.asha.voicediary.data.Patient
import com.asha.voicediary.logic.Forms
import com.asha.voicediary.logic.Rules
import java.time.LocalDate

/**
 * Debug only: sends fixed transcripts (EXECUTION-PLAN.md 1.4) through the AI extraction, the form validator
 * and the danger rules. No microphone and no database save, so the AI is tested on its own.
 * Expected values: "*" = any non-blank value; numbers compare as numbers, multi-choice as sets.
 */
object SentenceRunner {
    data class Case(
        val id: String, val title: String, val text: String, val form: String,
        val expect: Map<String, String> = emptyMap(),
        val patient: String? = null,        // demo patient the visit must resolve to
        val ask: String? = null,            // the app's next spoken question
        val rules: Set<String> = emptySet(), // danger rules that must fire
        val quiet: Boolean = false,         // no referral alert may fire
        val correctionOf: String? = null,   // a spoken correction applied to that case's values
    )

    data class Outcome(val case: Case, val problems: List<String>, val ms: Long, val raw: String) {
        val pass get() = problems.isEmpty()
    }

    private val LMP = LocalDate.of(2026, 9, 5)

    /** Kavita is registered by case 1; later cases may mention her. */
    val kavita = Patient(id = 999, name = "Kavita", family = "Naya parivaar", kind = "PREG", lmpDay = LMP.toEpochDay())

    fun cases(today: LocalDate): List<Case> {
        val weeks = ((today.toEpochDay() - LMP.toEpochDay()) / 7).toInt()
        return listOf(
            Case("1", "Pregnancy registration",
                "Aaj maine Kavita ko register kiya, 24 saal ki hai, mobile number 98765 43210, last period 5 September ko aaya tha, wajan 52 kilo, pehli baar pregnant hai.",
                "pregnancy_registration",
                mapOf("woman_name" to "Kavita", "age_years" to "24", "mobile" to "9876543210", "lmp_date" to LMP.toString(),
                    "weight_kg" to "52", "total_pregnancies" to "1", "edd" to "2027-06-12",
                    "weeks_at_registration" to "$weeks", "registered_within_12_weeks" to if (weeks <= 12) "yes" else "no")),
            Case("2", "ANC check-up",
                "Sunita Devi ke ghar gayi thi, wajan 58 kilo, BP 120 by 80, HB 11.5 aaya, iron ki 30 goliyan di, bachcha theek se hil raha hai, koi taklif nahi.",
                "anc_visit",
                mapOf("weight_kg" to "58", "bp_systolic" to "120", "bp_diastolic" to "80", "hb_gm" to "11.5", "ifa_tablets" to "30",
                    "foetal_movement" to "normal", "symptoms" to "none"),
                patient = "Sunita Devi", quiet = true),
            Case("2b", "Correction after read-back", "Nahi, BP 124 by 82 tha.", "anc_visit",
                mapOf("bp_systolic" to "124", "bp_diastolic" to "82"), correctionOf = "2"),
            Case("3", "Delivery",
                "Kamla ki delivery kal PHC mein hui, normal delivery, ek beta hua, turant roya, wajan 2.8 kilo, ek ghante ke andar doodh pilaya.",
                "delivery_outcome",
                mapOf("delivery_date" to today.minusDays(1).toString(), "delivery_place" to "phc", "delivery_type" to "normal",
                    "live_births" to "1", "baby_sex" to "male", "cried_at_birth" to "yes", "birth_weight_kg" to "2.8", "breastfed_within_1h" to "yes"),
                patient = "Kamla Singh"),
            Case("4", "After-delivery visit",
                "Pooja ke ghar gayi, maa din mein 3 pad badalti hai, bukhar nahi hai. Bachche ka wajan 3 kilo, temperature 98.4, din mein 9 baar doodh peeta hai, doodh kam nahi kiya, pasli nahi dhasti.",
                "pnc_hbnc_visit",
                mapOf("pads_per_day" to "3", "baby_weight_kg" to "3", "baby_temp_f" to "98.4", "feeding" to "9",
                    "feeding_stopped" to "no", "chest_indrawing" to "no"),
                patient = "Pooja Sharma", quiet = true),
            Case("5", "Young child visit",
                "Raju ka 6 mahine wala visit kiya, wajan 7 kilo, MCP card mein green mein hai, abhi bhi maa ka doodh peeta hai, din mein 2 baar khana khata hai, saare teeke lag gaye, ORS ka packet diya.",
                "hbyc_visit",
                mapOf("weight_kg" to "7", "growth_zone" to "green", "breastfeeding" to "yes", "complementary_meals" to "2",
                    "immunisation_up_to_date" to "yes", "ors_given" to "yes"),
                patient = "Raju"),
            Case("6", "Family planning",
                "Geeta ke ghar gayi, do bachche hain, ek beta ek beti, chhota 2 saal ka hai, condom use karte hain, is mahine period time pe aaya.",
                "eligible_couple_followup",
                mapOf("living_children" to "*", "youngest_child_age" to "*", "contraceptive_in_use" to "condom", "pregnancy_suspected" to "no"),
                patient = "Geeta Devi"),
            Case("7", "Messy speech, missing field",
                "Haan toh aaj subah na, woh Sunita Devi didi ke yahan gayi thi, unka BP check kiya, ek sau tees by pachasi tha, aur baaki sab theek hai.",
                "anc_visit", mapOf("bp_systolic" to "130", "bp_diastolic" to "85"),
                patient = "Sunita Devi", ask = Forms.form("anc_visit").field("weight_kg")?.askHi),
            Case("8", "Self-correction",
                "Kavita ka wajan 55... nahi nahi, 50 kilo tha, BP 110 over 70, aur haan iron ki goli 30 di.",
                "anc_visit", mapOf("weight_kg" to "50", "bp_systolic" to "110", "bp_diastolic" to "70", "ifa_tablets" to "30"),
                patient = "Kavita"),
            Case("9", "Danger",
                "Sunita Devi ke ghar gayi, BP 160 by 110, bahut tez sar dard hai aur dhundhla dikh raha hai, wajan 60 kilo.",
                "anc_visit",
                mapOf("bp_systolic" to "160", "bp_diastolic" to "110", "symptoms" to "severe_headache,blurred_vision", "weight_kg" to "60"),
                patient = "Sunita Devi", rules = setOf("anc_preeclampsia")),
        )
    }

    /** Runs the cases in order (2b needs 2; 8 sees Kavita from 1). [extract] is Ai.update, swappable in tests. */
    suspend fun runAll(
        patients: List<Patient>,
        today: LocalDate = LocalDate.now(),
        extract: suspend (String?, Map<String, String>, String, List<Patient>) -> Extraction = Ai::update,
        gapMs: Long = 0,
        onEach: (Outcome) -> Unit = {},
    ): List<Outcome> {
        val done = mutableMapOf<String, Extraction>()
        val out = mutableListOf<Outcome>()
        for ((i, c) in cases(today).withIndex()) {
            if (i > 0 && gapMs > 0) kotlinx.coroutines.delay(gapMs) // stay inside the free tier's per-minute limit
            val pool = if ("1" in done) patients + kavita else patients
            val prev = c.correctionOf?.let { done[it] }
            val t0 = System.currentTimeMillis()
            val o = runCatching {
                val x = if (prev != null) extract(prev.form, prev.values, Ai.correction(c.text), pool)
                        else extract(null, emptyMap(), c.text, pool)
                done[c.id] = x
                Outcome(c, check(c, x, prev, pool, today), System.currentTimeMillis() - t0, x.raw)
            }.getOrElse { Outcome(c, listOf("error: ${it.message}"), System.currentTimeMillis() - t0, "") }
            out += o; onEach(o)
        }
        return out
    }

    private fun check(c: Case, x: Extraction, prev: Extraction?, pool: List<Patient>, today: LocalDate): List<String> {
        val bad = mutableListOf<String>()
        if (x.form != c.form) return listOf("form ${x.form}, expected ${c.form}")
        val form = Forms.form(x.form)

        // Patient: the same phonetic match the visit loop uses, falling back to Claude's candidate ids.
        var patient: Patient? = null
        if (c.patient != null) {
            val kinds = Forms.kindsFor(form.id)
            val eligible = Rules.firstNameFits(x.heardName, pool.filter { kinds.isEmpty() || it.kind in kinds }.ifEmpty { pool })
            val options = Rules.matchPatients(x.heardName, eligible).ifEmpty { eligible.filter { it.id in x.candidateIds } }
            patient = options.singleOrNull()
            if (patient?.name != c.patient) bad += "patient ${options.joinToString("/") { it.name }.ifBlank { "none" }} (heard \"${x.heardName}\"), expected ${c.patient}"
        }

        val all = x.values + Forms.computed(form.id, x.values, patient, today.toEpochDay())
        for ((k, want) in c.expect) {
            val got = all[k]
            val ok = when {
                got.isNullOrBlank() -> false
                want == "*" -> true
                form.field(k)?.type == "multi_choice" -> got.split(",").toSet() == want.split(",").toSet()
                want.toDoubleOrNull() != null -> got.toDoubleOrNull() == want.toDouble()
                else -> got.equals(want, ignoreCase = true)
            }
            if (!ok) bad += "$k=${got ?: "missing"}, expected $want"
        }
        if (prev != null) { // a correction may change only the fields it names
            val changed = (prev.values.keys + x.values.keys).filter { prev.values[it] != x.values[it] && it !in c.expect }
            if (changed.isNotEmpty()) bad += "also changed: ${changed.joinToString()}"
        }
        if (c.ask != null) {
            val next = Forms.toAsk(form, all).firstOrNull()?.askHi // same order the voice loop asks in
            if (next != c.ask) bad += "next question \"$next\", expected \"${c.ask}\""
        }
        val ageMonths = patient?.birthDay?.let { ((today.toEpochDay() - it) / 30.4).toInt() }
        val fired = Rules.danger(form.id, all, null, ageMonths).toSet()
        if (!fired.containsAll(c.rules)) bad += "rules $fired, expected ${c.rules}"
        if (c.quiet && fired.any { Forms.rules[it]?.refer == true }) bad += "unexpected alert $fired"
        return bad
    }
}
