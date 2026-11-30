package com.asha.voicediary.logic

/**
 * Keyword check on a rough offline transcript, so a danger sign is not left waiting for internet. It only says
 * "possible": the 29 rules in [Rules.danger] still run on the confirmed visit and stay the source of truth.
 * ponytail: keywords with simple "nahi" handling; a missed or extra word costs a false alert or a wait until sync.
 */
object OfflineDangerCheck {
    /** Hindi reasons for the alert; empty = nothing found. Works on Roman and Devanagari text. */
    fun check(text: String): List<String> = buildList {
        Rules.bpFromText(text)?.let { (s, d) -> if (s >= 140 || d >= 90) add("बीपी ज़्यादा है: $s/$d") }
        val w = text.split(Regex("[^\\p{L}\\p{M}\\p{N}]+")).map(::key).filter { it.isNotEmpty() }
        if (w.indices.any { w[it] in bleed && !bloodTest(w, it) && !denied(w, it) }) add("खून आ रहा है")
        if (w.indices.any { w[it] in fits && !denied(w, it) }) add("दौरे पड़ रहे हैं")
        if (w.indices.any { w[it].startsWith("behos") && !denied(w, it) }) add("बेहोशी")
        if (near(w, fever, strong)) add("तेज़ बुखार")
        if (near(w, breath, fast)) add("साँस तेज़ चल रही है")
        if (stillBaby(w)) add("बच्चा हिल नहीं रहा")
    }

    private fun key(word: String) = Rules.phoneticKey(word).replace('z', 'j')
    private fun keys(vararg words: String) = words.map(::key).toSet()

    private val no = keys("nahi", "nahin", "नहीं", "नही", "no")
    private val bleed = keys("khoon", "khun", "खून", "bleeding", "ब्लीडिंग")
    private val fits = keys("daure", "daura", "dauri", "दौरे", "दौरा", "fits", "फिट्स", "jhatke", "झटके", "mirgi", "मिर्गी")
    private val fever = keys("bukhar", "बुखार", "fever", "फीवर")
    private val breath = keys("saans", "sans", "साँस", "सांस")
    private val fast = keys("tez", "tej", "तेज़", "तेज")
    private val strong = fast + keys("bahut", "बहुत", "zyada", "jyada", "ज़्यादा", "ज्यादा")
    private val moves = keys("hil", "हिल", "hilta", "हिलता", "hilna", "हिलना", "halchal", "हलचल", "हिलती", "hilti")
    private val stopped = keys("band", "बंद", "बन्द")
    private val of = keys("ki", "ka", "ke", "की")
    private val notBleeding = keys("kami", "कमी", "jaanch", "जाँच", "जांच", "test", "टेस्ट", "goli", "गोली", "report", "रिपोर्ट", "group", "ग्रुप")

    /** "khoon ki kami", "khoon ki jaanch": anaemia or a blood test, not bleeding. */
    private fun bloodTest(w: List<String>, i: Int) = w.getOrNull(i + 1) in of && w.getOrNull(i + 2) in notBleeding

    /** "khoon nahi aaya", "daure nahi": said to be absent within the next two words. */
    private fun denied(w: List<String>, i: Int) = (i + 1..i + 2).any { w.getOrNull(it) in no }

    /** [word] with one of [how] within two words either side ("tez bukhar", "bukhar bahut tez"), not denied. */
    private fun near(w: List<String>, word: Set<String>, how: Set<String>) = w.indices.any { i ->
        w[i] in word && !denied(w, i) && (i - 2..i + 2).any { j ->
            j != i && w.getOrNull(j) in how && !(w.getOrNull(j + 1) in no)
        }
    }

    private fun stillBaby(w: List<String>) = w.indices.any { i ->
        w[i] in moves && ((i - 1..i + 2).any { it != i && w.getOrNull(it) in no } || (i + 1..i + 2).any { w.getOrNull(it) in stopped })
    }
}
