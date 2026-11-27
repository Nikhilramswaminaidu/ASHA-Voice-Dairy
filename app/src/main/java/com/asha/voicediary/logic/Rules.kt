package com.asha.voicediary.logic

import com.asha.voicediary.data.Patient
import com.asha.voicediary.data.Rate
import com.asha.voicediary.data.Visit
import java.time.LocalDate

/**
 * Fixed rules in plain Kotlin. The LLM only extracts facts; every decision below is code.
 * Never diagnose: danger signs only ever lead to "refer to ANM / call 108".
 */
object Rules {

    // ---------- Danger signs ----------
    const val ALERT_LINE = "Yeh khatre ka sanket hai. Aaj hi ANM didi ko batayein ya 108 bulayein."

    private val newbornSigns = mapOf(
        "not_feeding" to "Baccha doodh nahi pee raha",
        "fever" to "Bacche ko bukhar",
        "cold_to_touch" to "Baccha chhoone mein thanda",
        "fast_breathing" to "Baccha tez saans le raha",
        "yellow_skin" to "Bacche ki tvacha peeli",
    )

    fun dangerSigns(v: Visit, kind: String?): List<String> {
        val s = v.symptoms.toSet()
        val out = mutableListOf<String>()
        val pregnant = v.type == "pregnancy_check" || v.pregMonth != null || kind == "PREG"
        val highBp = (v.bpSys ?: 0) >= 140 || (v.bpDia ?: 0) >= 90
        if (pregnant && highBp) out += "Garbhavastha mein BP ${v.bpSys ?: "?"}/${v.bpDia ?: "?"} (140/90 ya zyada)"
        if (highBp && s.any { it in setOf("swelling", "headache", "blurred_vision") })
            out += "High BP ke saath sujan / sir dard / dhundhla dikhna"
        if (pregnant && "bleeding" in s) out += "Garbhavastha mein khoon aana"
        if (v.type == "newborn" || kind == "NEWBORN") newbornSigns.forEach { (code, msg) -> if (code in s) out += msg }
        v.hb?.let { if (it < 7.0) out += "Hb $it — bahut kam (7 se neeche)" }
        return out
    }

    /** Offline safety net: catch "150 by 100", "150/100", "150 over 100" in a raw transcript. */
    fun bpFromText(text: String): Pair<Int, Int>? {
        val m = Regex("""(\d{2,3})\s*(?:by|over|/|बाय)\s*(\d{2,3})""", RegexOption.IGNORE_CASE).find(text) ?: return null
        return m.groupValues[1].toInt() to m.groupValues[2].toInt()
    }

    // ---------- Phonetic name matching ----------
    private val stop = setOf("ka", "ki", "ke", "ji", "ghar", "gayi", "thi", "beta", "beti", "baccha", "bachcha", "parivaar", "ya", "the", "mein")

    fun phoneticKey(word: String): String = word.lowercase()
        .replace(Regex("[^a-z]"), "")
        .replace("th", "t").replace("dh", "d").replace("ph", "f").replace("sh", "s")
        .replace("bh", "b").replace("kh", "k").replace("gh", "g").replace("chh", "ch")
        .replace("w", "v").replace("ee", "i").replace("oo", "u").replace("y", "i")
        .replace(Regex("(.)\\1+"), "$1")
        .replace(Regex("[aeiou]+$"), "")

    private fun lev(a: String, b: String): Int {
        val d = IntArray(b.length + 1) { it }
        for (i in 1..a.length) {
            var prev = d[0]; d[0] = i
            for (j in 1..b.length) {
                val tmp = d[j]
                d[j] = minOf(d[j] + 1, d[j - 1] + 1, prev + if (a[i - 1] == b[j - 1]) 0 else 1)
                prev = tmp
            }
        }
        return d[b.length]
    }

    private fun same(a: String, b: String) = a == b || (a.length > 3 && b.length > 3 && lev(a, b) <= 1)

    /** Patients whose name/family words best match what she said. More than one = ask her which. */
    fun matchPatients(heard: String, patients: List<Patient>): List<Patient> {
        val words = heard.split(Regex("\\s+")).filter { it.lowercase() !in stop }.map(::phoneticKey).filter { it.length > 1 }
        if (words.isEmpty()) return emptyList()
        val scored = patients.map { p ->
            val pw = "${p.name} ${p.family}".split(Regex("\\s+")).filter { it.lowercase() !in stop }.map(::phoneticKey)
            p to words.count { w -> pw.any { same(w, it) } }
        }.filter { it.second > 0 }
        val best = scored.maxOfOrNull { it.second } ?: return emptyList()
        return scored.filter { it.second == best }.map { it.first }
    }

    // ---------- Yes / no / commands ----------
    private fun norm(t: String) = " " + t.lowercase().replace(Regex("[^\\p{L}\\p{N} ]"), " ") + " "
    private val noWords = listOf(" nahi ", " nahin ", " nai ", " na ", " galat ", " no ", " नहीं ", " नही ", " गलत ")
    private val yesWords = listOf(" haan ", " han ", " ha ", " haa ", " sahi ", " theek ", " thik ", " ok ", " okay ", " yes ", " bilkul ", " हाँ ", " हां ", " सही ", " ठीक ")

    fun isNo(t: String) = noWords.any { it in norm(t) }
    fun isYes(t: String) = !isNo(t) && yesWords.any { it in norm(t) }

    enum class Command { PLAN, MONEY }

    fun command(t: String): Command? {
        val n = norm(t)
        if (listOf("kiske ghar", "kis ke ghar", "kiske yahan", "aaj kahan", "aaj ke visit", "किसके घर", "किस के घर").any { it in n }) return Command.PLAN
        if (listOf("paisa", "paise", "kitna banega", "incentive", "kamai", "पैसा", "पैसे").any { it in n }) return Command.MONEY
        return null
    }

    // ---------- Follow-up questions and read-back ----------
    /** Fields the visit type needs. The caller asks for those still missing (at most 3). */
    fun requiredFields(v: Visit): List<String> = when (v.type) {
        "pregnancy_check" -> listOf("preg_month", "bp", "weight")
        "after_delivery" -> listOf("bp")
        "newborn" -> listOf("weight", "symptoms")
        "vaccination" -> listOf("vaccines")
        else -> emptyList()
    }

    fun hasValue(v: Visit, field: String) = when (field) {
        "preg_month" -> v.pregMonth != null
        "bp" -> v.bpSys != null && v.bpDia != null
        "weight" -> v.weightKg != null
        "hb" -> v.hb != null
        "vaccines" -> v.vaccines.isNotEmpty()
        else -> true // symptoms may legitimately be empty; ask only when the LLM marks it missing
    }

    fun question(field: String, name: String): String = when (field) {
        "preg_month" -> "$name kitne mahine ki pregnant hain?"
        "bp" -> "$name ka BP kitna tha?"
        "weight" -> "$name ka wazan kitna tha?"
        "symptoms" -> "Bacche mein koi takleef hai? Bukhar, doodh na peena, tez saans?"
        "vaccines" -> "Kaun sa teeka lagaya?"
        "hb" -> "$name ka Hb kitna tha?"
        else -> "$name ke baare mein aur bataiye?"
    }

    private val symptomWords = mapOf(
        "swelling" to "sujan hai", "headache" to "sir dard hai", "blurred_vision" to "dhundhla dikhta hai",
        "bleeding" to "khoon aa raha hai", "not_feeding" to "doodh nahi pee raha", "fever" to "bukhar hai",
        "cold_to_touch" to "sharir thanda hai", "fast_breathing" to "tez saans", "yellow_skin" to "peelapan hai",
        "stomach_pain" to "pet dard hai", "anaemia" to "khoon ki kami", "vomiting" to "ulti", "cough" to "khansi",
    )

    fun symptomText(code: String) = symptomWords[code] ?: code

    fun typeLabel(type: String) = when (type) {
        "pregnancy_check" -> "Garbh jaanch"
        "after_delivery" -> "Prasav ke baad jaanch"
        "newborn" -> "Navjaat visit"
        "vaccination" -> "Teekakaran"
        else -> "Anya visit"
    }

    fun summary(v: Visit, name: String): String = buildList {
        add(name)
        v.pregMonth?.let { add("$it mahine") }
        if (v.bpSys != null && v.bpDia != null) add("BP ${v.bpSys} by ${v.bpDia}")
        v.weightKg?.let { add("wazan ${fmt(it)} kilo") }
        v.hb?.let { add("Hb ${fmt(it)}") }
        v.symptoms.forEach { add(symptomText(it)) }
        if (v.medsGiven.isNotEmpty()) add("${v.medsGiven.joinToString(", ")} di")
        v.medsMissing.forEach { add("$it chahiye") }
        if (v.vaccines.isNotEmpty()) add("teeka: ${v.vaccines.joinToString(", ")}")
    }.joinToString(", ")

    private fun fmt(d: Double) = if (d % 1.0 == 0.0) d.toInt().toString() else d.toString()

    // ---------- Daily plan (due list) ----------
    data class Due(val patient: Patient, val reason: String)

    private val hbncDays = listOf(3, 7, 14, 21, 28, 42)
    private val vaccineDays = listOf(0, 42, 70, 98, 270, 487) // birth, 6/10/14 weeks, 9 and 16 months

    fun dueList(patients: List<Patient>, visits: List<Visit>, today: Long = LocalDate.now().toEpochDay()): List<Due> {
        val saved = visits.filter { it.status == "SAVED" }
        return patients.mapNotNull { p ->
            val mine = saved.filter { it.patientId == p.id }
            val reason: String? = when (p.kind) {
                "PREG" -> {
                    val last = mine.filter { it.type == "pregnancy_check" }.maxOfOrNull { it.day }
                    val month = p.lmpDay?.let { ((today - it) / 30).toInt() }
                    if (last == null || today - last >= 30) "Garbh jaanch baaki" + (month?.let { " ($it mahine)" } ?: "") else null
                }
                "NEWBORN" -> p.birthDay?.let { b ->
                    val age = today - b
                    hbncDays.firstOrNull { d -> d <= age && age - d <= 6 && mine.none { it.type == "newborn" && it.day >= b + d } }
                        ?.let { "Navjaat visit — din $it" }
                }
                "CHILD" -> p.birthDay?.let { b ->
                    val passed = vaccineDays.count { it <= today - b }
                    val done = 1 + mine.count { it.type == "vaccination" } // birth dose assumed given at hospital
                    if (done < passed) "Teeka baaki (overdue)" else null
                }
                else -> null
            } ?: mine.maxByOrNull { it.day }?.nextVisitDay?.takeIf { it <= today }?.let { "Agla visit aaj tay tha" }
            reason?.let { Due(p, it) }
        }
    }

    fun planSpeech(due: List<Due>): String =
        if (due.isEmpty()) "Aaj koi visit baaki nahi hai."
        else "Aaj ${due.size} visit baaki hain. " + due.mapIndexed { i, d -> "${i + 1}. ${d.patient.fullName}, ${d.reason}." }.joinToString(" ")

    // ---------- Incentive claim ----------
    data class ClaimLine(val rate: Rate, val count: Int) { val amount get() = rate.rupees * count }

    fun claim(visits: List<Visit>, rates: List<Rate>, month: LocalDate = LocalDate.now()): List<ClaimLine> {
        val inMonth = visits.filter {
            it.status == "SAVED" && LocalDate.ofEpochDay(it.day).let { d -> d.year == month.year && d.month == month.month }
        }
        return rates.map { r -> ClaimLine(r, inMonth.count { it.type == r.type }) }
    }

    fun moneySpeech(lines: List<ClaimLine>): String {
        val total = lines.sumOf { it.amount }
        val parts = lines.filter { it.count > 0 }.joinToString(" ") { "${it.rate.label}: ${it.count} visit, ${it.amount} rupaye." }
        return "Is mahine ab tak $total rupaye banenge. $parts"
    }
}
