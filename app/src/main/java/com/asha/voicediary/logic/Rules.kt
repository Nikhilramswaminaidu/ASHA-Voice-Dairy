package com.asha.voicediary.logic

import com.asha.voicediary.data.Patient

import com.asha.voicediary.data.Visit
import java.time.LocalDate

/**
 * Fixed rules in plain Kotlin. The LLM only extracts facts; every decision below is code.
 * Never diagnose: danger signs only ever lead to "refer to ANM / call 108".
 */
object Rules {

    // ---------- Danger signs: asha-forms.json `danger_rules`, each condition hand-written ----------
    /**
     * Returns ids of the rules that fire. [v] = recorded values + computed fields.
     * [prevBabyWeight] = baby_weight_kg from the previous PNC visit; [ageMonths] = child's age.
     * Messages and severity come from Forms.rules by id.
     */
    fun danger(form: String, v: Map<String, String>, prevBabyWeight: Double? = null, ageMonths: Int? = null): List<String> = buildList {
        fun rule(id: String, fires: Boolean) { if (fires) add(id) }
        val sys = v.num("bp_systolic") ?: 0.0
        val dia = v.num("bp_diastolic") ?: 0.0
        val highBp = sys >= 140 || dia >= 90
        val day = v.num("visit_day")
        when (form) {
            "anc_visit" -> {
                val hb = v.num("hb_gm")
                rule("anc_high_bp", highBp)
                rule("anc_preeclampsia", highBp && (v["urine_albumin"] == "2_plus_or_more" ||
                    v.hasAny("symptoms", "severe_headache", "blurred_vision", "swelling_hands_face")))
                rule("anc_severe_anaemia", hb != null && hb < 7)
                rule("anc_moderate_anaemia", hb != null && hb >= 7 && hb < 11)
                rule("anc_bleeding_convulsions", v.hasAny("symptoms", "vaginal_bleeding", "convulsions"))
                rule("anc_foetal_movement", v["foetal_movement"] in setOf("decreased", "absent"))
                rule("anc_other_high_risk", v.hasAny("symptoms", "foul_discharge", "severe_abdominal_pain") || v.yes("twins"))
            }
            "delivery_outcome" -> {
                val bw = v.num("birth_weight_kg")
                rule("nb_very_low_weight", bw != null && bw < 1.8)
                rule("nb_low_weight", bw != null && bw >= 1.8 && bw < 2.5)
                rule("birth_not_cried", v.no("cried_at_birth"))
            }
            "pnc_hbnc_visit" -> {
                val fever = v.num("mother_fever")
                val w = v.num("baby_weight_kg")
                val temp = v.num("baby_temp_f")
                rule("pnc_heavy_bleeding", (v.num("pads_per_day") ?: 0.0) > 5)
                rule("pnc_sepsis", fever != null && (fever > 102 || (fever > 100 && v.yes("foul_discharge"))))
                rule("pnc_mother_danger", v.anyExceptNone("mother_danger_signs"))
                rule("nb_very_low_weight", w != null && day != null && day <= 2 && w < 1.8)
                rule("nb_low_weight", w != null && w >= 1.8 && w < 2.5)
                rule("nb_no_weight_gain", w != null && prevBabyWeight != null && day != null && day > 7 && w <= prevBabyWeight)
                rule("nb_fever", temp != null && temp > 99)
                rule("nb_very_cold", temp != null && temp < 95)
                rule("nb_cold", temp != null && temp >= 95 && temp < 97) // very cold already covers below 95
                rule("nb_breathing", (v.num("breathing_rate") ?: 0.0) > 60 || v.yes("chest_indrawing"))
                val j = v["jaundice"]
                rule("nb_jaundice", j == "palms_and_soles" || (j != null && j != "none" && day != null && (day <= 1 || day > 14)))
                rule("nb_feeding", v.yes("feeding_stopped") || v["cry"] in setOf("weak", "absent"))
                rule("nb_local_infection", (v["cord"] != null && v["cord"] != "normal") || v["skin_pustules"] == "more_than_10_or_large_boil")
                rule("nb_danger_signs", v.anyExceptNone("baby_danger_signs"))
                rule("nb_not_enough_milk", v.num("urine_times")?.let { it < 6 } == true)
            }
            "hbyc_visit" -> {
                val bpm = v.num("breaths_per_min")
                rule("child_danger_signs", v.anyExceptNone("child_danger_signs"))
                rule("child_fast_breathing", bpm != null && ageMonths != null && ((ageMonths < 12 && bpm >= 50) || (ageMonths >= 12 && bpm >= 40)))
                rule("child_severe_underweight", v["growth_zone"] == "red" || v["muac_zone"] == "red")
                rule("child_underweight", v["growth_zone"] == "yellow")
                rule("child_diarrhoea", v.hasAny("recent_illness", "diarrhoea"))
            }
            "eligible_couple_followup" -> rule("ec_pregnant", v["pregnancy_test"] == "positive")
        }
    }

    /** Every rule id implemented above; a test checks this matches asha-forms.json exactly. */
    val implemented = setOf(
        "anc_high_bp", "anc_preeclampsia", "anc_severe_anaemia", "anc_moderate_anaemia", "anc_bleeding_convulsions",
        "anc_foetal_movement", "anc_other_high_risk", "pnc_heavy_bleeding", "pnc_sepsis", "pnc_mother_danger",
        "nb_very_low_weight", "nb_low_weight", "nb_no_weight_gain", "nb_fever", "nb_cold", "nb_very_cold", "nb_breathing",
        "nb_jaundice", "nb_feeding", "nb_local_infection", "nb_danger_signs", "nb_not_enough_milk", "birth_not_cried",
        "child_danger_signs", "child_fast_breathing", "child_severe_underweight", "child_underweight", "child_diarrhoea", "ec_pregnant",
    )

    const val ALERT_LINE = "Yeh khatre ka sanket hai. Aaj hi ANM didi ko batayein ya 108 bulayein."

    /** Offline safety net: catch "150 by 100", "150/100", "150 over 100" in a raw transcript. */
    fun bpFromText(text: String): Pair<Int, Int>? {
        val m = Regex("""(\d{2,3})\s*(?:by|over|/|बाय|बाई|ओवर)\s*(\d{2,3})""", RegexOption.IGNORE_CASE).find(text) ?: return null
        return m.groupValues[1].toInt() to m.groupValues[2].toInt()
    }

    // ---------- Phonetic name matching ----------
    private val stop = setOf("ka", "ki", "ke", "ji", "ghar", "gayi", "thi", "beta", "beti", "baccha", "bachcha", "parivaar", "ya", "the", "mein", "maa")
    private val stopKeys by lazy {
        (stop + setOf("gaee", "gayee", "maan", "yahaan", "bachche", "aaj", "main", "maine", "mila", "mili", "milne", "se", "hai",
            "tha", "naam", "shrimati", "mrs", "didi", "bhabhi", "aunty", "unka", "unki", "uska", "uski")).map(::phoneticKey).toSet()
    }

    /** The name part of what she said: "काजल के घर गई थी" → "काजल". Fillers, honorifics and numbers dropped. */
    fun nameOnly(heard: String): String = heard.split(Regex("\\s+"))
        .map { it.trim(',', '.', '?', '!', '।') }
        .filter { w -> w.any { it.isLetter() } && w.lowercase() !in stop && phoneticKey(w).let { it.length > 1 && it !in stopKeys } }
        .take(2).joinToString(" ") { it.replaceFirstChar(Char::uppercase) }

    // Google returns Hindi in Devanagari ("सुनीता देवी"); names are stored in Roman. Rough phonetic transliteration
    // is enough because matching is fuzzy. ponytail: no schwa deletion; add it if long names stop matching.
    private val cons = mapOf(
        'क' to "k", 'ख' to "kh", 'ग' to "g", 'घ' to "gh", 'ङ' to "n", 'च' to "ch", 'छ' to "chh", 'ज' to "j", 'झ' to "jh",
        'ञ' to "n", 'ट' to "t", 'ठ' to "th", 'ड' to "d", 'ढ' to "dh", 'ण' to "n", 'त' to "t", 'थ' to "th", 'द' to "d",
        'ध' to "dh", 'न' to "n", 'प' to "p", 'फ' to "ph", 'ब' to "b", 'भ' to "bh", 'म' to "m", 'य' to "y", 'र' to "r",
        'ल' to "l", 'व' to "v", 'श' to "sh", 'ष' to "sh", 'स' to "s", 'ह' to "h", 'ळ' to "l",
    )
    private val vowels = mapOf(
        'अ' to "a", 'आ' to "aa", 'इ' to "i", 'ई' to "ee", 'उ' to "u", 'ऊ' to "oo", 'ऋ' to "ri", 'ए' to "e", 'ऐ' to "ai",
        'ओ' to "o", 'औ' to "au", 'ऑ' to "o",
    )
    private val signs = mapOf(
        'ा' to "aa", 'ि' to "i", 'ी' to "ee", 'ु' to "u", 'ू' to "oo", 'ृ' to "ri", 'े' to "e", 'ै' to "ai", 'ो' to "o",
        'ौ' to "au", 'ॉ' to "o", 'ं' to "n", 'ँ' to "n", 'ः' to "h",
    )

    /** Devanagari to rough Roman ("सुनीता" -> "suneetaa"); other text is returned unchanged. */
    fun romanize(text: String): String = buildString {
        val t = text.replace("\u093C", "") // nukta: क़ -> क is close enough
        for ((i, c) in t.withIndex()) {
            val next = t.getOrNull(i + 1)
            when {
                c in cons -> { append(cons.getValue(c)); if (next == null || (next !in signs && next != '्')) append('a') }
                c in vowels -> append(vowels.getValue(c))
                c in signs -> append(signs.getValue(c))
                c == '्' -> {}
                c in '०'..'९' -> append('0' + (c - '०'))
                else -> append(c)
            }
        }
    }

    fun phoneticKey(word: String): String = romanize(word).lowercase()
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
        val words = romanize(heard).split(Regex("\\s+")).filter { it.lowercase() !in stop }.map(::phoneticKey)
            .filter { it.length > 1 && it !in stopKeys }
        if (words.isEmpty()) return emptyList()
        fun keys(s: String) = s.split(Regex("\\s+")).filter { it.lowercase() !in stop }.map(::phoneticKey)
        // Own name counts double: "Raju" means Raju, not his mother whose family label is "Raju ki maa".
        val scored = patients.map { p ->
            val own = keys(p.name); val fam = keys(p.family)
            p to words.sumOf { w -> if (own.any { same(w, it) }) 2L else if (fam.any { same(w, it) }) 1L else 0L }
        }.filter { it.second > 0 }
        val best = scored.maxOfOrNull { it.second } ?: return emptyList()
        return scored.filter { it.second == best }.map { it.first }
    }

    /** Patients the first word of the heard name fits: "Priya Kumari" is not "Sunita Kumari" just by surname. */
    fun firstNameFits(heard: String, patients: List<Patient>): List<Patient> {
        val first = nameOnly(heard).substringBefore(' ')
        return if (first.isBlank()) patients else patients.filter { matchPatients(first, listOf(it)).isNotEmpty() }
    }

    /**
     * Who a visit can be about. Tries the AI's heard name, then her whole first sentence (so a name she already said is
     * never asked again), each against patients who fit the form and then the whole village; then the AI's guesses.
     */
    fun candidates(heard: String, candidateIds: List<Long>, form: Form, transcript: String, patients: List<Patient>): List<Patient> {
        val village = firstNameFits(heard, patients)
        val pool = firstNameFits(heard, Forms.eligible(form, patients))
        return listOf(heard, transcript).filter { it.isNotBlank() }.firstNotNullOfOrNull { t ->
            matchPatients(t, pool).ifEmpty { matchPatients(t, village) }.ifEmpty { null }
        } ?: village.filter { it.id in candidateIds }
    }

    // ---------- Yes / no / commands ----------
    // Hindi vowel signs are Unicode marks (\p{M}), not letters: keep them, or "हाँ" becomes "ह" and "सही" becomes "सह".
    private fun norm(t: String) = " " + t.lowercase().replace(Regex("[^\\p{L}\\p{M}\\p{N} ]"), " ").replace(Regex("\\s+"), " ").trim() + " "
    private val noWords = listOf(" nahi ", " nahin ", " nai ", " na ", " galat ", " no ", " नहीं ", " नही ", " गलत ")
    private val yesWords = listOf(" haan ", " han ", " ha ", " haa ", " sahi ", " theek ", " thik ", " ok ", " okay ", " yes ", " bilkul ", " हाँ ", " हां ", " हा ", " सही ", " ठीक ", " बिल्कुल ", " बिलकुल ", " जी ", " ओके ", " correct ", " करेक्ट ")

    fun isNo(t: String) = noWords.any { it in norm(t) }
    fun isYes(t: String) = !isNo(t) && yesWords.any { it in norm(t) }

    // ---------- Skipping a question ----------
    enum class Skip { ONE, ALL }
    private val skipAll = listOf("sab chhod", "sab chod", "baaki chhod", "baki chhod", " bas ", "save kar", "सब छोड", "बाकी छोड", "बाक़ी छोड", " बस ", "सेव कर")
    private val skipOne = listOf("silent", "साइलेंट", "skip","chhod", "chod", "pata nahi", "nahi pata", "nahin pata", "maloom nahi", "malum nahi", "pata hi nahi", "nahi maloom", "nahi malum", "yaad nahi", "nahi yaad", "don t know", "dont know", "no idea", "not sure", "next", "aage", "baad me",
        "छोड", "स्किप", "पता नही", "पता ही नही", "नही पता", "नहीं पता", "मालूम नही", "नही मालूम", "नहीं मालूम", "याद नही", "नही याद", "नहीं याद", "डोंट नो", "डोन्ट नो", "नो आइडिया", "आगे", "बाद में", "नेक्स्ट")

    /** "छोड़ो" / "pata nahi" → skip this question; "sab chhodo" / "bas" → skip the rest. Checked before the AI sees it. */
    fun skip(t: String): Skip? {
        // NFD splits precomposed nukta letters (ड़ = ड + ़); dropping the nukta lets "छोड़ो" match "छोड".
        val n = norm(java.text.Normalizer.normalize(t, java.text.Normalizer.Form.NFD).replace("़", ""))
        return when { skipAll.any { it in n } -> Skip.ALL; skipOne.any { it in n } -> Skip.ONE; else -> null }
    }

    enum class Command { PLAN, MONEY }

    fun command(t: String): Command? {
        val n = norm(t)
        if (listOf("kiske ghar", "kis ke ghar", "kiske yahan", "aaj kahan", "aaj ke visit", "किसके घर", "किस के घर").any { it in n }) return Command.PLAN
        if (listOf("paisa", "paise", "kitna banega", "incentive", "kamai", "पैसा", "पैसे").any { it in n }) return Command.MONEY
        return null
    }

    // ---------- Daily plan: asha-forms.json `schedules` ----------
    /**
     * One visit due now. [waitingDays] = days since its window opened (high = overdue). [risk] = her last saved visit
     * fired a danger rule. [rupees] = what doing this visit earns under [rates] (0 if it is covered by the routine amount).
     */
    data class Due(val patient: Patient, val reason: String, val waitingDays: Int = 0, val risk: Boolean = false, val rupees: Int = 0)

    private val ancStartWeek = listOf(0, 14, 28, 36)       // windows: ≤12, 14-26, 28-34, 36-term
    private val ancEndWeek = listOf(12, 26, 34, 42)
    private val pncHome = listOf(1, 3, 7, 14, 21, 28, 42)
    private val pncFacility = listOf(3, 7, 14, 21, 28, 42)
    private val hbycMonths = listOf(3, 6, 9, 12, 15)

    /** Visits due now, most urgent first: danger-sign patients, then the longest waiting. */
    fun dueList(patients: List<Patient>, visits: List<Visit>, today: Long = LocalDate.now().toEpochDay()): List<Due> {
        val saved = visits.filter { it.status == "SAVED" }.sortedBy { it.day }
        fun doneSince(p: Patient, form: String, from: Long) = saved.any { it.patientId == p.id && it.form == form && it.day >= from }
        fun count(p: Patient, form: String, ok: (Visit) -> Boolean = { true }) = saved.count { it.patientId == p.id && it.form == form && ok(it) }
        fun rate(type: String) = rates.first { it.type == type }.rupees
        return patients.mapNotNull { p ->
            val risk = saved.lastOrNull { it.patientId == p.id }?.danger?.isNotEmpty() == true
            // reason, day the window opened, rupees this visit earns (same rules as [claim])
            val due: Triple<String, Long, Int>? = when (p.kind) {
                "PREG" -> p.lmpDay?.let { lmp ->
                    val w = ((today - lmp) / 7).toInt()
                    val n = ancStartWeek.indices.firstOrNull { w in ancStartWeek[it]..ancEndWeek[it] }
                    n?.let { lmp + ancStartWeek[it] * 7L }?.takeIf { !doneSince(p, "anc_visit", it) }?.let { from ->
                        val pay = if (risk && count(p, "anc_visit") { it.danger.isNotEmpty() } < 3) rate("hrp_anc") else 0
                        Triple("Garbh jaanch ${n + 1} baaki ($w hafte)", from, pay)
                    }
                }
                "MOTHER" -> p.birthDay?.let { b ->
                    val age = (today - b).toInt()
                    val days = if (p.homeBirth) pncHome else pncFacility
                    val i = days.indexOfLast { it <= age }
                    val until = days.getOrNull(i + 1) ?: 49
                    if (i >= 0 && age < until && !doneSince(p, "pnc_hbnc_visit", b + days[i])) {
                        val pay = if (count(p, "pnc_hbnc_visit") == days.size - 1) rate("hbnc") else 0 // the visit that completes HBNC
                        Triple("Prasav ke baad visit — din ${days[i]} (maa + baccha)", b + days[i], pay)
                    } else null
                }
                "CHILD", "NEWBORN" -> p.birthDay?.let { b ->
                    val age = today - b
                    val i = hbycMonths.indexOfLast { (it * 30.4).toLong() <= age }
                    val from = if (i >= 0) b + (hbycMonths[i] * 30.4).toLong() else null
                    val until = hbycMonths.getOrNull(i + 1)?.let { b + (it * 30.4).toLong() } ?: (b + 548)
                    if (from != null && today < until && !doneSince(p, "hbyc_visit", from))
                        Triple("HBYC visit — ${hbycMonths[i]} mahine", from, if (count(p, "hbyc_visit") < 5) rate("hbyc") else 0)
                    else null
                }
                "EC" -> {
                    val m = LocalDate.ofEpochDay(today).withDayOfMonth(1).toEpochDay()
                    // Any day this month is on time: never "waiting", so it sorts after health check-ups.
                    if (!doneSince(p, "eligible_couple_followup", m)) Triple("Parivaar niyojan — is mahine ka visit", today, 0) else null
                }
                else -> null
            }
            due?.let { (reason, from, pay) -> Due(p, reason, (today - from).toInt().coerceAtLeast(0), risk, pay) }
        }.sortedWith(compareByDescending<Due> { it.risk }.thenByDescending { it.waitingDays })
    }

    fun planSpeech(due: List<Due>): String =
        if (due.isEmpty()) "Aaj koi visit baaki nahi hai."
        else "${due.size} visit baaki hain. " + due.mapIndexed { i, d ->
            "${i + 1}. ${d.patient.fullName}${if (d.risk) ", jokhim wali" else ""}, ${d.reason}${if (d.rupees > 0) ", ${d.rupees} rupaye milenge" else ""}."
        }.joinToString(" ")

    // ---------- Incentive claim ----------
    // ASHAs get no wage or flat per-visit fee: NHM pays per completed activity (NHM "ASHA Incentives" Annexure I,
    // 2025-26). Each line follows one official rule and is computed from saved visits only, so a confirmed visit
    // shows up in the claim at once. Rates are fixed in code: the ASHA cannot change what she is paid, only the register
    // (her confirmed visits) decides it. ponytail: national rates only; add a per-state table when a state tops up.
    data class Rate(val type: String, val label: String, val rupees: Int)
    val rates = listOf(
        Rate("routine", "Niyamit kaam (VHND, baithak, register, suchiyan)", 2000), // items 1-4: 200+150+150+5×300
        Rate("jsy", "JSY: garbh jaanch + sansthagat prasav (gaon)", 600),         // Rs 300 ANC + Rs 300 delivery, rural
        Rate("hrp_anc", "Jokhim garbh follow-up (HRP, max 3)", 100),              // E-PMSMA: Rs 100/visit, up to 3
        Rate("hbnc", "HBNC: 6 visit poore (ghar prasav: 7)", 250),                // per newborn, after the last visit
        Rate("hbyc", "HBYC: bacche ki ghar visit (max 5)", 50),                   // Rs 50/visit, Rs 250 per child
    )

    /** One claim line; [evidence] = the visits that earn it (sent to the ANM as proof). */
    data class ClaimLine(val rate: Rate, val count: Int, val evidence: List<Visit> = emptyList()) { val amount get() = rate.rupees * count }

    fun claim(visits: List<Visit>, patients: List<Patient>, month: LocalDate = LocalDate.now()): List<ClaimLine> {
        fun inMonth(v: Visit) = LocalDate.ofEpochDay(v.day).let { it.year == month.year && it.month == month.month }
        val saved = visits.filter { it.status == "SAVED" }.sortedWith(compareBy({ it.day }, { it.createdAt }))
        val byPatient = saved.groupBy { it.patientId }
        /** A patient's 1st..[max]th visits of [form] (that pass [ok]) that fall in this month. */
        fun capped(form: String, max: Int, ok: (Visit) -> Boolean = { true }) =
            byPatient.values.flatMap { vs -> vs.filter { it.form == form && ok(it) }.take(max) }.filter(::inMonth)
        val home = patients.filter { it.homeBirth }.map { it.id }.toSet()
        val earned = mapOf(
            "jsy" to saved.filter { it.form == "delivery_outcome" && it.values["delivery_place"].let { p -> p != null && p != "home" } && inMonth(it) },
            "hrp_anc" to capped("anc_visit", 3) { it.danger.isNotEmpty() },
            // The visit that completes the HBNC schedule (6th, or 7th after a home birth) earns the newborn's Rs 250.
            "hbnc" to byPatient.mapNotNull { (id, vs) -> vs.filter { it.form == "pnc_hbnc_visit" }.getOrNull(if (id in home) 6 else 5) }
                .filter(::inMonth),
            "hbyc" to capped("hbyc_visit", 5),
        )
        return rates.map { r -> if (r.type == "routine") ClaimLine(r, 1) else earned[r.type].orEmpty().let { ClaimLine(r, it.size, it) } }
    }

    /** Rupees earned by visits on [day] (the fixed monthly routine amount is not a day's work). */
    fun earnedOn(lines: List<ClaimLine>, day: Long = LocalDate.now().toEpochDay()) =
        lines.sumOf { l -> l.rate.rupees * l.evidence.count { it.day == day } }

    /** Money still to come from work already started: "Pooja Sharma — HBNC 2/6 visit → ₹250". */
    data class Upcoming(val name: String, val what: String, val done: Int, val need: Int, val rupees: Int)

    fun upcoming(visits: List<Visit>, patients: List<Patient>): List<Upcoming> {
        val saved = visits.filter { it.status == "SAVED" }
        fun n(p: Patient, form: String) = saved.count { it.patientId == p.id && it.form == form }
        val hbnc = rates.first { it.type == "hbnc" }.rupees
        val hbyc = rates.first { it.type == "hbyc" }.rupees
        return patients.mapNotNull { p ->
            when (p.kind) {
                "PREG" -> Upcoming(p.fullName, "JSY", saved.count { it.patientId == p.id && it.form == "anc_visit" && it.day >= (p.lmpDay ?: 0) }.coerceAtMost(4), 4, rates.first { it.type == "jsy" }.rupees) // paid at a facility delivery
                "MOTHER" -> (if (p.homeBirth) 7 else 6).let { need -> n(p, "pnc_hbnc_visit").takeIf { it < need }?.let { Upcoming(p.fullName, "HBNC", it, need, hbnc) } }
                "CHILD" -> n(p, "hbyc_visit").takeIf { it < 5 }?.let { Upcoming(p.fullName, "HBYC", it, 5, hbyc * (5 - it)) }
                else -> null
            }
        }
    }

    fun moneySpeech(lines: List<ClaimLine>): String {
        val total = lines.sumOf { it.amount }
        val parts = lines.filter { it.count > 0 }.joinToString(" ") { "${it.rate.label}: ${it.amount} rupaye." }
        return "Is mahine ab tak $total rupaye banenge. $parts"
    }

    /** The monthly claim as plain text for the ANM / ASHA facilitator: totals plus each earning visit as proof. */
    fun claimText(lines: List<ClaimLine>, patients: List<Patient>, month: LocalDate = LocalDate.now()): String = buildString {
        val names = patients.associate { it.id to it.fullName }
        appendLine("ASHA protsahan rashi daava / Incentive claim - ${month.month} ${month.year}")
        appendLine("Gaon: Demo village (demo data)")
        lines.filter { it.amount > 0 }.forEach { l ->
            appendLine()
            appendLine("${l.rate.label}: ${l.count} x Rs ${l.rate.rupees} = Rs ${l.amount}")
            l.evidence.forEach { v -> appendLine("  - ${LocalDate.ofEpochDay(v.day)}  ${names[v.patientId] ?: "?"}") }
        }
        appendLine()
        appendLine("Kul / Total: Rs ${lines.sumOf { it.amount }}")
        append("ANM / ASHA facilitator kripya satyapit karein (verify) aur PFMS bhugtan ke liye block ko bhejein.")
    }
}
