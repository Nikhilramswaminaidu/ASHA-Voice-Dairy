package com.asha.voicediary

import com.asha.voicediary.data.Patient

import com.asha.voicediary.data.Visit
import com.asha.voicediary.logic.Forms
import com.asha.voicediary.logic.Rules
import org.junit.Assert.*
import org.junit.BeforeClass
import org.junit.Test
import java.io.File
import java.time.LocalDate

class RulesTest {
    companion object {
        @JvmStatic @BeforeClass fun load() = Forms.init(File("src/main/assets/asha-forms.json").readText())
    }

    private val t = LocalDate.of(2026, 11, 27).toEpochDay()
    private val sunitaD = Patient(1, "Sunita Devi", "Ramesh ka parivaar", "PREG", lmpDay = t - 212)   // 30 weeks
    private val sunitaK = Patient(2, "Sunita Kumari", "Suresh ka parivaar", "PREG", lmpDay = t - 125) // 17 weeks
    private val pooja = Patient(4, "Pooja Sharma", "Vinod ka parivaar", "MOTHER", birthDay = t - 7)
    private val raju = Patient(8, "Raju", "Meena Kumari ka beta", "CHILD", birthDay = t - 95)
    private val meena = Patient(9, "Meena Kumari", "Raju ki maa", "EC")
    private val all = listOf(sunitaD, sunitaK, pooja, raju, meena)

    @Test fun everyJsonDangerRuleIsImplementedInKotlin() {
        assertEquals(Forms.rules.keys, Rules.implemented)
    }

    @Test fun ancDangerRules() {
        val d = { v: Map<String, String> -> Rules.danger("anc_visit", v).toSet() }
        assertEquals(setOf("anc_high_bp", "anc_preeclampsia"), d(mapOf("bp_systolic" to "150", "bp_diastolic" to "100", "symptoms" to "swelling_hands_face")))
        assertEquals(setOf("anc_high_bp"), d(mapOf("bp_systolic" to "130", "bp_diastolic" to "90"))) // diastolic alone
        assertTrue(d(mapOf("bp_systolic" to "120", "bp_diastolic" to "80", "symptoms" to "none")).isEmpty())
        assertEquals(setOf("anc_severe_anaemia"), d(mapOf("hb_gm" to "6.5")))
        assertEquals(setOf("anc_moderate_anaemia"), d(mapOf("hb_gm" to "9.5")))
        assertEquals(setOf("anc_foetal_movement"), d(mapOf("foetal_movement" to "decreased")))
        assertEquals(setOf("anc_bleeding_convulsions"), d(mapOf("symptoms" to "vaginal_bleeding")))
        assertEquals(setOf("anc_other_high_risk"), d(mapOf("twins" to "yes")))
    }

    @Test fun newbornAndMotherDangerRules() {
        val pnc = { v: Map<String, String>, prev: Double? -> Rules.danger("pnc_hbnc_visit", v, prev).toSet() }
        assertEquals(setOf("pnc_heavy_bleeding"), pnc(mapOf("pads_per_day" to "6"), null))
        assertEquals(setOf("pnc_sepsis"), pnc(mapOf("mother_fever" to "101", "foul_discharge" to "yes"), null))
        assertEquals(setOf("nb_fever", "nb_feeding"), pnc(mapOf("baby_temp_f" to "100.2", "feeding_stopped" to "yes"), null))
        assertEquals(setOf("nb_very_cold"), pnc(mapOf("baby_temp_f" to "94"), null))
        assertEquals(setOf("nb_breathing"), pnc(mapOf("breathing_rate" to "65"), null))
        assertEquals(setOf("nb_jaundice"), pnc(mapOf("jaundice" to "face_or_body", "visit_day" to "21"), null))
        assertTrue(pnc(mapOf("jaundice" to "face_or_body", "visit_day" to "3"), null).isEmpty())
        assertEquals(setOf("nb_no_weight_gain"), pnc(mapOf("baby_weight_kg" to "3.0", "visit_day" to "14"), 3.1))
        assertEquals(setOf("nb_very_low_weight", "birth_not_cried"),
            Rules.danger("delivery_outcome", mapOf("birth_weight_kg" to "1.6", "cried_at_birth" to "no")).toSet())
        assertTrue(pnc(mapOf("mother_danger_signs" to "none", "baby_danger_signs" to "none", "cord" to "normal"), null).isEmpty())
    }

    @Test fun childAndCoupleRules() {
        assertEquals(setOf("child_fast_breathing"), Rules.danger("hbyc_visit", mapOf("breaths_per_min" to "52"), ageMonths = 6).toSet())
        assertTrue(Rules.danger("hbyc_visit", mapOf("breaths_per_min" to "45"), ageMonths = 14).contains("child_fast_breathing"))
        assertEquals(setOf("child_severe_underweight"), Rules.danger("hbyc_visit", mapOf("muac_zone" to "red")).toSet())
        assertEquals(listOf("ec_pregnant"), Rules.danger("eligible_couple_followup", mapOf("pregnancy_test" to "positive")))
    }

    @Test fun cleansLlmValuesAgainstTheForm() {
        val anc = Forms.form("anc_visit")
        assertEquals("55", Forms.clean(anc.field("weight_kg")!!, "55.0"))
        assertNull(Forms.clean(anc.field("weight_kg")!!, "pachpan"))
        assertEquals("decreased", Forms.clean(anc.field("foetal_movement")!!, "Decreased"))
        assertNull(Forms.clean(anc.field("foetal_movement")!!, "kam"))
        assertEquals("severe_headache", Forms.clean(anc.field("symptoms")!!, "none, severe_headache, made_up"))
        assertEquals("yes", Forms.clean(anc.field("twins")!!, "haan"))
        assertEquals("9876543210", Forms.clean(Forms.form("pregnancy_registration").field("mobile")!!, "+91 98765 43210"))
    }

    @Test fun computedFieldsAndConditionalQuestions() {
        val anc = Forms.form("anc_visit")
        val c = Forms.computed("anc_visit", emptyMap(), sunitaD, t)
        assertEquals("30", c["weeks_pregnant"]); assertEquals("3", c["anc_number"])
        val missing = Forms.missing(anc, c).map { it.id }
        assertEquals(listOf("weight_kg", "bp_systolic", "bp_diastolic", "symptoms"), missing)
        // Voice asks back required + danger-rule fields (Hb, urine albumin, foetal movement at 20+ weeks, twins).
        assertEquals(listOf("weight_kg", "bp_systolic", "bp_diastolic", "hb_gm", "urine_albumin", "foetal_movement", "symptoms", "twins"),
            Forms.toAsk(anc, c).map { it.id })
        assertTrue("pregnancy_test" in Forms.toAsk(Forms.form("eligible_couple_followup"), mapOf("pregnancy_suspected" to "yes")).map { it.id })
        assertTrue(Forms.askWhenOk(anc.field("contraception_preference")!!, c))   // anc_number == 3
        assertFalse(Forms.askWhenOk(anc.field("folic_acid_tablets")!!, c))        // only up to 12 weeks
        assertFalse(Forms.askWhenOk(anc.field("referral_facility")!!, c))         // referred unknown
        val reg = Forms.computed("pregnancy_registration", mapOf("lmp_date" to LocalDate.ofEpochDay(t - 70).toString()), null, t)
        assertEquals("yes", reg["registered_within_12_weeks"]); assertEquals(LocalDate.ofEpochDay(t + 210).toString(), reg["edd"])
    }

    @Test fun readBack() {
        val s = Forms.summary(Forms.form("anc_visit"), mapOf("weight_kg" to "55", "bp_systolic" to "150", "bp_diastolic" to "100", "symptoms" to "swelling_hands_face"), "Sunita Devi")
        assertEquals("Sunita Devi, Weight: 55 kg, BP 150 by 100, Warning symptoms: swelling hands face", s)
    }

    @Test fun bpFromText() {
        assertEquals(150 to 100, Rules.bpFromText("BP 150 by 100 hai"))
        assertEquals(140 to 90, Rules.bpFromText("bp 140/90"))
        assertNull(Rules.bpFromText("wazan 50 kilo"))
    }

    @Test fun phoneticNames() {
        assertEquals(listOf(sunitaD, sunitaK), Rules.matchPatients("Suneeta ke ghar gayi thi", all)) // ambiguous -> ask
        assertEquals(listOf(sunitaD), Rules.matchPatients("Sunitha Devi", all))
        assertEquals(listOf(raju), Rules.matchPatients("Raju", all))
        assertTrue(Rules.matchPatients("ghar gayi thi", all).isEmpty())
        assertEquals(listOf(sunitaD), Rules.matchPatients("सुनीता देवी के घर गई थी", all))
        assertEquals(listOf(sunitaD, sunitaK), Rules.matchPatients("सुनीता", all))
        assertEquals(listOf(raju), Rules.matchPatients("राजू", all))
        assertEquals(listOf(pooja), Rules.matchPatients("पूजा के घर गई", all))
        // Names not in the village: keep only the name, so it can be offered as a new patient.
        assertTrue(Rules.matchPatients("काजल", all).isEmpty())
        assertEquals("काजल", Rules.nameOnly("आज मैं काजल से मिली"))
        assertEquals("Kajal", Rules.nameOnly("kajal ke ghar gayi thi"))
        assertEquals("रॉबर्ट", Rules.nameOnly("श्रीमती रॉबर्ट जी"))
        assertEquals("", Rules.nameOnly("ghar gayi thi"))
    }

    @Test fun surnameAloneIsNotAMatch() {
        fun named(heard: String) = Rules.matchPatients(heard, Rules.firstNameFits(heard, all))
        assertTrue(named("Priya Kumari").isEmpty())
        assertTrue(named("प्रिया कुमारी").isEmpty())
        assertEquals(listOf(sunitaD), named("सुनीता देवी"))
        assertEquals(listOf(raju), named("Raju"))
        assertEquals(all, Rules.firstNameFits("", all)) // no name heard: nothing ruled out
        assertEquals(listOf(sunitaK), Rules.matchPatients("Kumari", listOf(sunitaD, sunitaK))) // "Devi ya Kumari?" -> surname answer works
    }

    @Test fun skipWords() {
        assertEquals(Rules.Skip.ONE, Rules.skip("छोड़ो"))       // छोड़ो, precomposed ड़
        assertEquals(Rules.Skip.ONE, Rules.skip("छोड़ दो")) // छोड़ दो, ड + nukta
        assertEquals(Rules.Skip.ONE, Rules.skip("silent"))
        assertEquals(Rules.Skip.ONE, Rules.skip("साइलेंट"))
        assertEquals(Rules.Skip.ONE, Rules.skip("pata nahi"))
        assertEquals(Rules.Skip.ONE, Rules.skip("पता नहीं"))
        for (a in listOf("पता नहीं है", "पता नही है", "मुझे नहीं पता", "टेस्ट नहीं हुआ तो पता नहीं", "मालूम नही", "याद नहीं", "yaad nahi", "I don't know", "आई डोंट नो", "kuch pata hi nahi"))
            assertEquals(a, Rules.Skip.ONE, Rules.skip(a))
        for (a in listOf("नहीं", "कुछ नहीं", "जाँच नहीं हुई")) assertNull(a, Rules.skip(a))
        assertEquals(Rules.Skip.ALL, Rules.skip("sab chhodo"))
        assertEquals(Rules.Skip.ALL, Rules.skip("बस"))
        assertEquals(Rules.Skip.ALL, Rules.skip("सब छोड़ दो, save karo"))
        assertNull(Rules.skip("nahi")) // a real "no" answer, not a skip
        assertNull(Rules.skip("120 by 80"))
        assertNull(Rules.skip("नहीं, सूजन नहीं है"))
    }

    @Test fun yesNoAndCommands() {
        assertTrue(Rules.isYes("Haan, sahi hai"))
        assertFalse(Rules.isYes("nahi, BP 140 tha"))
        // Google returns Devanagari: vowel signs must survive cleaning.
        assertTrue(Rules.isYes("हाँ, सब जानकारी सही है"))
        assertTrue(Rules.isYes("जी हां बिल्कुल ठीक है"))
        assertFalse(Rules.isYes("नहीं, बीपी 140 था"))
        assertTrue(Rules.isNo("नहीं, बीपी 140 था"))
        assertEquals(Rules.Command.PLAN, Rules.command("आज किसके घर जाना है?"))
        assertEquals(Rules.Command.MONEY, Rules.command("इस महीने कितना पैसा बनेगा?"))
        assertEquals(150 to 100, Rules.bpFromText("बीपी 150 बाई 100"))
        assertEquals(Rules.Command.PLAN, Rules.command("Aaj kiske ghar jaana hai?"))
        assertEquals(Rules.Command.MONEY, Rules.command("Is mahine kitna paisa banega?"))
    }

    @Test fun dueListFollowsOfficialSchedules() {
        val visits = listOf(Visit(patientId = 2, day = t - 5, status = "SAVED", form = "anc_visit")) // Sunita K, ANC 2 done
        val due = Rules.dueList(all, visits, t).associate { it.patient.id to it.reason }
        assertEquals(setOf(1L, 4L, 8L, 9L), due.keys)
        assertTrue(due.getValue(1).startsWith("Garbh jaanch 3"))   // 30 weeks: 3rd ANC window
        assertTrue(due.getValue(4).contains("din 7"))              // facility birth: day 7
        assertTrue(due.getValue(8).contains("3 mahine"))           // HBYC 3 months
    }

    @Test fun dueListPutsRiskFirstThenOverdueAndShowsMoney() {
        val visits = listOf(
            Visit(patientId = 1, day = t - 30, status = "SAVED", form = "anc_visit", danger = listOf("anc_high_bp")), // before ANC 3 window
            Visit(patientId = 2, day = t - 5, status = "SAVED", form = "anc_visit"),                                  // Sunita K: done
        ) + List(5) { Visit(patientId = 4, day = t - 1 - it, status = "SAVED", form = "pnc_hbnc_visit") }        // next PNC is the 6th
        val due = Rules.dueList(all, visits, t)
        // Sunita D (danger) first; then by days waiting: Raju 4 (HBYC 3 m), then Pooja 0 and Meena (monthly, never waiting).
        assertEquals(listOf(1L, 8L, 4L, 9L), due.map { it.patient.id })
        assertEquals(listOf(100, 50, 250, 0), due.map { it.rupees }) // HRP ANC, HBYC, HBNC completion, EC (routine)
        assertTrue(due.first().risk)
        assertTrue(Rules.planSpeech(due).contains("jokhim wali"))
    }

    @Test fun claimFollowsNhmRules() {
        val d = LocalDate.ofEpochDay(t).withDayOfMonth(15).toEpochDay()
        fun v(p: Long, form: String, ago: Long = 0, place: String? = null, danger: List<String> = emptyList()) =
            Visit(patientId = p, day = d - ago, status = "SAVED", form = form,
                values = place?.let { mapOf("delivery_place" to it) } ?: emptyMap(), danger = danger)
        val homeMother = Patient(6, "Anita", "x", "MOTHER", homeBirth = true)
        val visits = (listOf(
            v(1, "delivery_outcome", place = "phc"),                         // JSY 600
            v(2, "delivery_outcome", place = "home"),                         // home birth: no JSY
            v(3, "anc_visit"),                                                // normal ANC: covered by routine
        ) + List(4) { v(5, "anc_visit", it.toLong(), danger = listOf("x")) }  // HRP: max 3 × 100
          + List(6) { v(4, "pnc_hbnc_visit", it.toLong()) }                   // 6th visit: HBNC 250
          + List(6) { v(6, "pnc_hbnc_visit", it.toLong()) }                   // home birth needs 7: 0
          + List(6) { v(8, "hbyc_visit", it.toLong()) }                       // max 5 × 50
          + Visit(patientId = 9, day = d, status = "PENDING", form = "hbyc_visit") // unconfirmed: not paid
          + v(10, "hbyc_visit", 60))                                          // other month
        val lines = Rules.claim(visits, listOf(homeMother), LocalDate.ofEpochDay(d))
        val by = lines.associateBy { it.rate.type }
        assertEquals(2000, by.getValue("routine").amount)
        assertEquals(600, by.getValue("jsy").amount)
        assertEquals(300, by.getValue("hrp_anc").amount)
        assertEquals(250, by.getValue("hbnc").amount)
        assertEquals(250, by.getValue("hbyc").amount)
        assertTrue(Rules.claimText(lines, emptyList()).contains("Total: Rs 3400"))
        // Today (day d): JSY delivery + the 6th HBNC visit; the 4th HRP and 6th HBYC visits are past the cap.
        assertEquals(850, Rules.earnedOn(lines, d))
        // Home-birth mother has 6 of 7 HBNC visits: Rs 250 still to come.
        assertEquals(listOf(Rules.Upcoming("Anita", "HBNC", 6, 7, 250)), Rules.upcoming(visits, listOf(homeMother)))
        // A pregnant woman with one normal ANC visit: JSY Rs 600 to come at a facility delivery.
        assertEquals(listOf(Rules.Upcoming("Kamla", "JSY", 1, 4, 600)), Rules.upcoming(listOf(v(3, "anc_visit")), listOf(Patient(id = 3, name = "Kamla", family = "", kind = "PREG"))))
    }
}
