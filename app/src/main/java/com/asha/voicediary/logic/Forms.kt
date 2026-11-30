package com.asha.voicediary.logic

import com.asha.voicediary.data.Patient
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate

/**
 * The official NHM / MoHFW register formats from `assets/asha-forms.json` (source of truth for fields,
 * spoken questions, ask-when conditions, danger-rule messages and schedules).
 *
 * Values are stored as strings: number "55.5", boolean "yes"/"no", choice "code",
 * multi_choice "code1,code2", date "2026-05-01", text as said.
 */
data class Field(
    val id: String, val label: String, val askHi: String, val type: String, val required: Boolean,
    val options: List<String>, val askWhen: String?, val computed: String?, val unit: String?,
) {
    val asked get() = computed == null && type != "patient_ref"
}

data class Form(val id: String, val title: String, val register: String, val fields: List<Field>) {
    fun field(id: String) = fields.firstOrNull { it.id == id }
}

/** severity: refer_urgent (call 108), refer_today, advise, action. */
data class DangerRule(val id: String, val appliesTo: List<String>, val severity: String, val sayHi: String) {
    val refer get() = severity == "refer_urgent" || severity == "refer_today"
}

object Forms {
    lateinit var all: List<Form>; private set
    lateinit var rules: Map<String, DangerRule>; private set
    /** Per form: field ids a danger rule reads (from each rule's `condition`). A blank one could hide a danger sign. */
    private var watched: Map<String, Set<String>> = emptyMap()

    fun init(json: String) {
        val o = JSONObject(json)
        all = o.getJSONArray("forms").objects().map { f ->
            Form(f.getString("id"), f.getString("title"), f.optString("register"), f.getJSONArray("fields").objects().map { x ->
                Field(
                    x.getString("id"), x.getString("label"), x.optString("ask_hi"), x.getString("type"), x.optBoolean("required"),
                    x.optJSONArray("options")?.strings() ?: emptyList(), x.optString("ask_when").ifBlank { null },
                    if (x.has("computed")) x.getString("computed") else null, x.optString("unit").ifBlank { null },
                )
            })
        }
        val ruleJson = o.getJSONArray("danger_rules").objects()
        rules = ruleJson.associate { r ->
            r.getString("id") to DangerRule(r.getString("id"), r.getJSONArray("applies_to").strings(), r.getString("severity"), r.getString("say_hi"))
        }
        watched = all.associate { f ->
            val ids = f.fields.map { it.id }.toSet()
            f.id to ruleJson.filter { f.id in it.getJSONArray("applies_to").strings() }
                .flatMap { Regex("\\w+").findAll(it.optString("condition")).map { m -> m.value }.toList() }.filter { it in ids }.toSet()
        }
    }

    /** Asked back by voice: required fields plus every field a danger rule reads. */
    fun important(form: Form, f: Field) = f.required || f.id in watched[form.id].orEmpty()

    /** Important, askable fields with no value yet (ask-when checked), in register order. */
    fun toAsk(form: Form, all: Map<String, String>): List<Field> =
        form.fields.filter { it.asked && important(form, it) && it.id !in all && askWhenOk(it, all) }

    fun form(id: String) = all.firstOrNull { it.id == id } ?: all.first { it.id == "anc_visit" }

    private fun JSONArray.objects() = List(length()) { getJSONObject(it) }
    private fun JSONArray.strings() = List(length()) { getString(it) }

    // ---------- Short names, icons, which patients a form is about ----------
    fun shortHi(form: String) = when (form) {
        "pregnancy_registration" -> "गर्भ पंजीकरण"
        "anc_visit" -> "गर्भ जाँच"
        "delivery_outcome" -> "प्रसव"
        "pnc_hbnc_visit" -> "प्रसव के बाद"
        "hbyc_visit" -> "बच्चे की जाँच"
        "eligible_couple_followup" -> "परिवार नियोजन"
        else -> "विज़िट"
    }

    fun shortEn(form: String) = when (form) {
        "pregnancy_registration" -> "Registration · PW-1"
        "anc_visit" -> "ANC · PW-2"
        "delivery_outcome" -> "Delivery · PW-3"
        "pnc_hbnc_visit" -> "PNC / HBNC · PW-4"
        "hbyc_visit" -> "HBYC card"
        "eligible_couple_followup" -> "Eligible couple · EC"
        else -> form
    }

    fun icon(form: String) = when (form) {
        "pregnancy_registration" -> "📝"; "anc_visit" -> "🤰"; "delivery_outcome" -> "🏥"
        "pnc_hbnc_visit" -> "🤱"; "hbyc_visit" -> "👶"; "eligible_couple_followup" -> "👪"; else -> "📄"
    }

    /** Patient kinds a form can be about; narrows name matching ("Pooja" on a PNC visit = the mother). */
    fun kindsFor(form: String) = when (form) {
        "anc_visit", "delivery_outcome" -> setOf("PREG")
        "pnc_hbnc_visit" -> setOf("MOTHER")
        "hbyc_visit" -> setOf("CHILD", "NEWBORN")
        "eligible_couple_followup" -> setOf("EC", "MOTHER")
        else -> emptySet()
    }

    /** Patients this form can be about (e.g. PNC → mothers); everyone if none fit. */
    fun eligible(form: Form, patients: List<Patient>): List<Patient> {
        val kinds = kindsFor(form.id)
        return patients.filter { kinds.isEmpty() || it.kind in kinds }.ifEmpty { patients }
    }

    // ---------- Validation of what the LLM returned (trust boundary) ----------
    private val yesWords = setOf("yes", "true", "haan", "han", "ha", "हाँ", "हां", "y", "1")
    private val noWords = setOf("no", "false", "nahi", "nahin", "na", "नहीं", "n", "0")

    /** Returns the cleaned value, or null when it doesn't fit the field's type/options. */
    fun clean(f: Field, raw: String): String? {
        val s = raw.trim()
        if (s.isEmpty()) return null
        return when (f.type) {
            "number" -> s.replace(",", ".").toDoubleOrNull()?.let(::fmt)
            "boolean" -> s.lowercase().let { if (it in yesWords) "yes" else if (it in noWords) "no" else null }
            "choice" -> s.lowercase().takeIf { it in f.options }
            "multi_choice" -> s.lowercase().split(",").map { it.trim() }.filter { it in f.options }.distinct()
                .let { c -> if (c.size > 1) c - "none" else c }.takeIf { it.isNotEmpty() }?.joinToString(",")
            "date" -> runCatching { LocalDate.parse(s).toString() }.getOrNull()
            "phone" -> s.filter { it.isDigit() }.takeLast(10).takeIf { it.length == 10 }
            else -> Pending.redactHiv(s)
        }
    }

    fun fmt(d: Double) = if (d % 1.0 == 0.0) d.toLong().toString() else d.toString()

    // ---------- Computed fields (never asked) ----------
    private val hbycMonths = listOf(3, 6, 9, 12, 15)

    fun computed(form: String, v: Map<String, String>, p: Patient?, day: Long): Map<String, String> = buildMap {
        put("visit_date", LocalDate.ofEpochDay(day).toString())
        when (form) {
            "pregnancy_registration" -> v["lmp_date"]?.let { LocalDate.parse(it) }?.let { lmp ->
                val weeks = (day - lmp.toEpochDay()) / 7
                put("edd", lmp.plusDays(280).toString())
                put("weeks_at_registration", weeks.toString())
                put("registered_within_12_weeks", if (weeks <= 12) "yes" else "no")
            }
            "anc_visit" -> p?.lmpDay?.let { lmp ->
                val w = ((day - lmp) / 7).toInt()
                put("weeks_pregnant", w.toString())
                put("anc_number", when { w <= 12 -> 1; w <= 26 -> 2; w <= 34 -> 3; else -> 4 }.toString())
            }
            "pnc_hbnc_visit" -> p?.birthDay?.let { put("visit_day", (day - it).toString()) }
            "hbyc_visit" -> p?.birthDay?.let { b ->
                val m = ((day - b) / 30.4).toInt()
                put("visit_month", hbycMonths.minBy { kotlin.math.abs(it - m) }.toString())
            }
        }
    }

    // ---------- "ask when" conditions: tiny evaluator for `field op value` ----------
    private val cond = Regex("""^(\w+)\s*(<=|>=|==|>|<|in|includes)\s*(.+)$""")

    fun askWhenOk(f: Field, v: Map<String, String>): Boolean {
        val c = f.askWhen ?: return true
        val m = cond.find(c.trim()) ?: return true
        val (left, op, rightRaw) = m.destructured
        val have = v[left] ?: return false // unknown -> don't ask the dependent question
        val right = rightRaw.trim().trim('\'')
        return when (op) {
            "in" -> right.trim('[', ']').split(",").map { it.trim() }.contains(have)
            "includes" -> have.split(",").contains(right)
            "==" -> have == right
            else -> {
                val a = have.toDoubleOrNull() ?: return false
                val b = right.toDoubleOrNull() ?: return false
                when (op) { "<=" -> a <= b; ">=" -> a >= b; ">" -> a > b; else -> a < b }
            }
        }
    }

    /** Required, askable fields with no value yet (conditions checked against values + computed). */
    fun missing(form: Form, all: Map<String, String>): List<Field> =
        form.fields.filter { it.asked && it.required && it.id !in all && askWhenOk(it, all) }

    // ---------- Read-back and display ----------
    fun pretty(f: Field, value: String): String = when (f.type) {
        "boolean" -> if (value == "yes") "haan" else "nahi"
        "choice", "multi_choice" -> value.split(",").joinToString(", ") { it.replace('_', ' ') }
        "number" -> value + (f.unit?.let { " $it" } ?: "")
        else -> value
    }

    /** Spoken read-back of the filled fields in register order; BP said as "150 by 100". */
    fun summary(form: Form, v: Map<String, String>, name: String): String = buildList {
        add(name)
        form.fields.filter { it.asked && it.id in v }.forEach { f ->
            when (f.id) {
                "bp_systolic" -> add("BP ${v["bp_systolic"]} by ${v["bp_diastolic"] ?: "?"}")
                "bp_diastolic" -> if ("bp_systolic" !in v) add("BP neeche ${v[f.id]}")
                "woman_name" -> {}
                else -> add("${f.label}: ${pretty(f, v.getValue(f.id))}")
            }
        }
    }.joinToString(", ")
}

// ---------- Typed reads used by the danger rules ----------
fun Map<String, String>.num(k: String) = this[k]?.toDoubleOrNull()
fun Map<String, String>.yes(k: String) = this[k] == "yes"
fun Map<String, String>.no(k: String) = this[k] == "no"
fun Map<String, String>.codes(k: String) = this[k]?.split(",")?.filter { it.isNotBlank() } ?: emptyList()
fun Map<String, String>.hasAny(k: String, vararg c: String) = codes(k).any { it in c }
fun Map<String, String>.anyExceptNone(k: String) = codes(k).any { it != "none" }
