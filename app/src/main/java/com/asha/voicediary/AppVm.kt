package com.asha.voicediary

import android.app.Application
import android.content.Context
import android.os.VibrationEffect
import android.os.Vibrator
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.asha.voicediary.data.AppDb
import com.asha.voicediary.data.DemoData
import com.asha.voicediary.data.Patient
import com.asha.voicediary.data.Visit
import com.asha.voicediary.logic.DangerRule
import com.asha.voicediary.logic.Form
import com.asha.voicediary.logic.Forms
import com.asha.voicediary.logic.Rules
import com.asha.voicediary.logic.num
import com.asha.voicediary.ai.Ai
import com.asha.voicediary.ai.Extraction
import com.asha.voicediary.voice.Heard
import com.asha.voicediary.voice.SentenceRunner
import com.asha.voicediary.voice.Speech
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import java.time.LocalDate

sealed interface Screen {
    data object Home : Screen
    data object Patients : Screen
    data class History(val patientId: Long? = null, val form: String? = null) : Screen
    data class VisitDetail(val visitId: Long) : Screen
    /** Fill a form by hand: edit an existing visit, or a new one when [visitId] is null. */
    /** [listen] = open with the mic already on (the 🎤 next to "Edit this form"). */
    data class EditForm(val visitId: Long? = null, val listen: Boolean = false) : Screen
    data object Plan : Screen
    data object Money : Screen
    data object Alerts : Screen
    data class Danger(val name: String, val reasons: List<String>, val urgent: Boolean) : Screen
}

enum class Stage { Idle, Listening, Thinking, Speaking, Saved }

/** Debug panel (debug builds only): what was heard, what Claude returned, and where the time went. */
data class DebugInfo(
    val transcript: String = "", val json: String = "", val engine: String = "", val ai: String = "",
    val sttSec: Double? = null, val claudeSec: Double? = null, val toReadbackSec: Double? = null,
)

class AppVm(app: Application) : AndroidViewModel(app) {
    private val dao = AppDb.get(app).dao()
    val speech = Speech(app)
    private val prefs = app.getSharedPreferences("asha", Context.MODE_PRIVATE)

    val patients = dao.patients().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val visits = dao.visits().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val screen = MutableStateFlow<Screen>(Screen.Home)
    val stage = MutableStateFlow(Stage.Idle)
    val caption = MutableStateFlow("") // what the phone last said
    /** Month ("2026-11") whose claim she last sent to the ANM. Verifying is the ANM's job, not hers. */
    val sentMonth = MutableStateFlow(prefs.getString("sent", "")!!)

    private var job: Job? = null
    private var keyWarned = false

    val debug = MutableStateFlow(DebugInfo())
    val testResults = MutableStateFlow<List<SentenceRunner.Outcome>>(emptyList())
    val testsRunning = MutableStateFlow(false)

    /** Debug: run the plan's test sentences through Claude + validator + danger rules (no mic, no save). */
    fun runTestSentences() {
        if (testsRunning.value) return
        if (!Ai.available()) {
            val c = SentenceRunner.cases(LocalDate.now()).first()
            testResults.value = listOf(SentenceRunner.Outcome(c, listOf("AI key is empty in local.properties (${com.asha.voicediary.ai.Ai.label})"), 0, ""))
            return
        }
        testsRunning.value = true; testResults.value = emptyList()
        viewModelScope.launch {
            try {
                SentenceRunner.runAll(DemoData.patients(LocalDate.now().toEpochDay()), gapMs = 5_000) { o -> testResults.value = testResults.value + o }
            } finally { testsRunning.value = false }
        }
    }

    // ---------- Mic ----------
    fun micTap() {
        if (job?.isActive == true) {
            if (stage.value == Stage.Listening) speech.stop() // second tap stops recording
            return
        }
        job = viewModelScope.launch {
            try { runVisit(null) } finally { stage.value = Stage.Idle }
        }
    }

    /** Re-run the loop for a queued voice note (recorded offline). */
    fun confirmPending(v: Visit) {
        if (job?.isActive == true) return
        job = viewModelScope.launch {
            try { runVisit(v) } finally { stage.value = Stage.Idle }
        }
    }

    private suspend fun say(t: String) {
        stage.value = Stage.Speaking; caption.value = t
        speech.say(t)
    }

    private suspend fun hear(): Heard {
        stage.value = Stage.Listening
        val h = speech.listen(patients.value.flatMap { listOf(it.name) })
        stage.value = Stage.Thinking
        debug.value = debug.value.copy(transcript = h.text, engine = h.engine, sttSec = h.sttMs / 1000.0)
        return h
    }

    private suspend fun hearText(): String = hear().text.trim()

    private suspend fun runVisit(queued: Visit?) {
        vibrate(60)
        debug.value = DebugInfo()
        var heard = if (queued != null) Heard(Workers.transcribeIfNeeded(queued, Speech.LANGUAGE), queued.audioPath) else hear()
        if (heard.problem == "offline_no_hindi") {
            say("Internet nahi hai, aur phone mein offline Hindi nahi hai. Internet se judiye, phir mic dabaiye.")
            return
        }
        val spokeAt = speech.endedAt
        if (queued == null && heard.text.isBlank() && heard.audioPath == null) {
            say("Samajh nahi aaya. Phir se boliye.")
            heard = hear()
            if (heard.text.isBlank() && heard.audioPath == null) { say("Kuch sunai nahi diya. Mic dabaa kar phir boliye."); return }
        }

        when (Rules.command(heard.text)) {
            Rules.Command.PLAN -> { readPlan(); return }
            Rules.Command.MONEY -> { readMoney(); return }
            null -> {}
        }

        val draft = queued ?: Visit(transcript = heard.text, audioPath = heard.audioPath)
        if (heard.text.isBlank() || !Ai.available() || !speech.online()) return queue(draft)

        stage.value = Stage.Thinking
        val t0 = android.os.SystemClock.elapsedRealtime()
        var x: Extraction = runCatching { Ai.update(null, emptyMap(), heard.text, patients.value) }
            .onFailure { debug.value = debug.value.copy(json = "error: ${it.message}") }
            .getOrNull() ?: return queue(draft, if (speech.online()) "AI se jawab nahi mila. Awaaz save kar li hai, thodi der baad confirm karenge." else null)
        debug.value = debug.value.copy(json = x.raw, ai = Ai.label, claudeSec = (android.os.SystemClock.elapsedRealtime() - t0) / 1000.0)
        val form = Forms.form(x.form)

        suspend fun apply(speechText: String) {
            runCatching { Ai.update(form.id, x.values, speechText, patients.value) }.getOrNull()?.let { x = x.copy(values = it.values, unknown = x.unknown + it.unknown) }
        }

        // Ask to repeat only the garbled part.
        if (x.unclear.isNotBlank()) {
            say("${x.unclear} saaf nahi suna. Sirf woh phir se boliye.")
            hearText().takeIf { it.isNotBlank() && Rules.skip(it) == null }?.let { apply("Dobara bola (${x.unclear}): $it") }
        }

        // Patient: a registration creates a new one; otherwise phonetic match in code, ask when two match.
        val patient: Patient? = if (form.id == "pregnancy_registration") null else resolvePatient(x.heardName, x.candidateIds, form, heard.text) ?: run {
            say("Kis ke ghar gayi thi? Naam boliye.")
            resolvePatient(hearText(), emptyList(), form)
        }
        if (form.id != "pregnancy_registration" && patient == null) {
            return queue(draft, "Naam samajh nahi aaya. Yeh visit baad mein confirm karne ke liye rakh li hai.")
        }

        // Everything she said at once is already filled. Ask each important field (required, or read by a danger
        // rule) still missing, once, directly
        // (ask-when rules apply). An answer may fill several fields. Silence, a mic tap, or "silent"/"chhodo" skips to
        // the next question; "sab chhodo"/"bas" skips the rest.
        val asked = mutableSetOf<String>()
        while (true) {
            val all = x.values + Forms.computed(form.id, x.values, patient, draft.day)
            val f = Forms.toAsk(form, all).firstOrNull { it.id !in asked && it.id !in x.unknown } ?: break
            asked += f.id
            say(f.askHi)
            val ans = hearText()
            when (Rules.skip(ans)) {
                Rules.Skip.ALL -> break
                Rules.Skip.ONE -> {}
                null -> if (ans.isNotBlank()) apply("Sawal (${f.id}): ${f.askHi}\nJawab: $ans")
            }
        }

        // Read back, confirm by voice. A correction changes only that field.
        val name = patient?.fullName ?: x.values["woman_name"] ?: "Nayi mahila"
        repeat(4) {
            if (debug.value.toReadbackSec == null && spokeAt > 0)
                debug.value = debug.value.copy(toReadbackSec = (android.os.SystemClock.elapsedRealtime() - spokeAt) / 1000.0)
            val left = Forms.toAsk(form, x.values + Forms.computed(form.id, x.values, patient, draft.day)).size
            say(Forms.summary(form, x.values, name) + (if (left > 0) ". $left jaankari baaki hai" else "") + ". Sahi hai?")
            val ans = hearText()
            if (Rules.isYes(ans)) return save(form, x.values, patient, draft)
            if (ans.isBlank()) return@repeat
            val correction = if (ans.split(" ").size <= 2) { say("Kya badalna hai?"); hearText() } else ans
            if (correction.isNotBlank()) apply(Ai.correction(correction))
        }
        queue(draft, "Confirm nahi hua. Visit baad mein confirm karne ke liye rakh li hai.")
    }

    /** Patients this form can be about (e.g. PNC → mothers); everyone if none fit. */
    fun eligible(form: Form): List<Patient> {
        val kinds = Forms.kindsFor(form.id)
        return patients.value.filter { kinds.isEmpty() || it.kind in kinds }.ifEmpty { patients.value }
    }

    /**
     * Name → patient. Tries the AI's heard name, then her whole first sentence (so a name she already said is never
     * asked again), each against patients who fit the form and then the whole village; then the AI's guesses.
     * A name that is in nobody's list is offered as a new patient (created only when the visit is saved).
     */
    private suspend fun resolvePatient(heard: String, candidateIds: List<Long>, form: Form, transcript: String = ""): Patient? {
        val village = Rules.firstNameFits(heard, patients.value)
        val pool = Rules.firstNameFits(heard, eligible(form))
        var options = listOf(heard, transcript).filter { it.isNotBlank() }.firstNotNullOfOrNull { t ->
            Rules.matchPatients(t, pool).ifEmpty { Rules.matchPatients(t, village) }.ifEmpty { null }
        } ?: village.filter { it.id in candidateIds }
        if (options.size > 1) {
            say(options.take(3).joinToString(" ya ") { it.fullName } + "?")
            options = Rules.matchPatients(hearText(), options.take(3))
        }
        if (options.isEmpty()) return offerNew(Rules.nameOnly(heard), form)
        return options.singleOrNull()
    }

    /** "Kajal list mein nahi hai. Nayi jod doon?" Yes → a draft patient (id 0) that [save] adds to the village. */
    private suspend fun offerNew(name: String, form: Form): Patient? {
        if (name.isBlank()) return null
        val kind = Forms.kindsFor(form.id).firstOrNull() ?: "PREG"
        say("$name aapki list mein nahi hai. Nayi jod doon? Haan ya nahi boliye.")
        if (!Rules.isYes(hearText())) return null
        return Patient(name = name, family = "Naya parivaar", kind = kind)
    }

    private suspend fun save(form: Form, values: Map<String, String>, p0: Patient?, draft: Visit) {
        var p = p0
        if (form.id == "pregnancy_registration") { // PW-1 creates the woman in the village list
            val name = values["woman_name"] ?: "Nayi mahila"
            val family = values["husband_name"]?.let { "$it ka parivaar" } ?: "Naya parivaar"
            val lmp = values["lmp_date"]?.let { LocalDate.parse(it).toEpochDay() }
            p = Patient(name = name, family = family, kind = "PREG", lmpDay = lmp).let { it.copy(id = dao.savePatient(it)) }
        }
        if (p != null && p.id == 0L) p = p.copy(id = dao.savePatient(p)) // new patient offered during the visit
        val saved = filled(form, values, p, draft)
        dao.save(saved)
        val danger = saved.danger

        if (form.id == "delivery_outcome" && p != null) { // PW-3: she becomes a mother, the baby joins the list
            val d = values["delivery_date"]?.let { LocalDate.parse(it).toEpochDay() } ?: draft.day
            val home = values["delivery_place"] == "home"
            dao.savePatient(p.copy(kind = "MOTHER", birthDay = d, homeBirth = home))
            val baby = p.name.substringBefore(' ') + if (values["baby_sex"] == "female") " ki beti" else " ka beta"
            dao.savePatient(Patient(name = baby, family = p.name, kind = "NEWBORN", birthDay = d, homeBirth = home, motherId = p.id))
        }

        val fired = danger.mapNotNull { Forms.rules[it] }
        val refer = fired.filter { it.refer }
        if (refer.isNotEmpty()) return showDanger(p?.fullName ?: "", refer)
        stage.value = Stage.Saved
        vibrate(100)
        caption.value = "Save ho gaya ✅"
        speech.say("Save ho gaya.")
        fired.forEach { say(it.sayHi) } // advice and next steps (e.g. anaemia, positive pregnancy test)
        delay(1200)
    }

    /** The saved visit: values + computed fields, danger rules (fixed Kotlin rules) and missing-field flags. */
    private fun filled(form: Form, values: Map<String, String>, p: Patient?, draft: Visit): Visit {
        val all = values + Forms.computed(form.id, values, p, draft.day)
        val prevBabyWeight = visits.value
            .filter { it.status == "SAVED" && it.patientId == p?.id && it.form == "pnc_hbnc_visit" && it.id != draft.id }
            .maxByOrNull { it.day }?.values?.num("baby_weight_kg")
        val ageMonths = p?.birthDay?.let { ((draft.day - it) / 30.4).toInt() }
        return draft.copy(patientId = p?.id, status = "SAVED", form = form.id, values = all,
            danger = Rules.danger(form.id, all, prevBabyWeight, ageMonths), flags = Forms.missing(form, all).map { it.id })
    }

    /** What speaking into an open form gave: the form (AI picks it if none was chosen), merged values, matched patient. */
    data class Dictation(val formId: String, val values: Map<String, String>, val patientId: Long?)

    /**
     * Speak into the open form. The AI fills only what she says, on top of [current]; nothing is saved until she
     * taps Save. A second tap while listening stops the recording. [onResult] runs on the main thread.
     */
    fun dictate(formId: String?, current: Map<String, String>, patientId: Long?, onResult: (Dictation) -> Unit) {
        if (job?.isActive == true) {
            if (stage.value == Stage.Listening) speech.stop()
            return
        }
        job = viewModelScope.launch {
            try {
                vibrate(60)
                val text = hearText()
                if (text.isBlank()) return@launch say("Kuch sunai nahi diya. Mic dabaa kar phir boliye.")
                if (!Ai.available() || !speech.online()) return@launch say("Internet nahi hai. Abhi haath se bhariye.")
                val x = runCatching { Ai.update(formId, current, text, patients.value) }.getOrNull()
                    ?: return@launch say("Jawab nahi mila. Phir se boliye.")
                val form = Forms.form(x.form)
                // Keep a patient she already picked; otherwise one clear phonetic match from what she said.
                val pid = patientId ?: (if (form.id == "pregnancy_registration") null
                    else listOf(x.heardName, text).firstNotNullOfOrNull { t -> Rules.matchPatients(t, Rules.firstNameFits(x.heardName, eligible(form))).singleOrNull() }?.id)
                onResult(Dictation(form.id, x.values, pid))
                val changed = (x.values.keys + current.keys).count { current[it] != x.values[it] }
                say(if (changed == 0) "Koi nayi jaankari nahi mili. Phir se boliye." else "$changed jaankari bhar di. Dekh kar save dabaiye.")
            } finally { stage.value = Stage.Idle }
        }
    }

    /**
     * Save a form filled by hand. New or pending visits go through [save] (creates the woman on PW-1,
     * the baby on PW-3, shows danger alerts). Editing an already-saved visit only rewrites its values.
     */
    fun saveManual(old: Visit?, formId: String, patientId: Long?, raw: Map<String, String>) {
        if (job?.isActive == true) return
        val form = Forms.form(formId)
        val values = raw.mapNotNull { (k, v) -> form.field(k)?.let { f -> Forms.clean(f, v)?.let { k to it } } }.toMap()
        val p = patients.value.firstOrNull { it.id == patientId }
        job = viewModelScope.launch {
            try {
                if (old != null && old.status == "SAVED") {
                    val v = filled(form, values, p, old)
                    dao.save(v)
                    v.danger.mapNotNull { Forms.rules[it] }.filter { it.refer }
                        .let { if (it.isNotEmpty()) showDanger(p?.fullName ?: "", it) else screen.value = Screen.VisitDetail(old.id) }
                } else {
                    screen.value = Screen.Home
                    save(form, values, p, old ?: Visit())
                }
            } finally { stage.value = Stage.Idle }
        }
    }

    private suspend fun showDanger(name: String, rules: List<DangerRule>) {
        screen.value = Screen.Danger(name, rules.map { it.sayHi }, rules.any { it.severity == "refer_urgent" })
        vibrate(longArrayOf(0, 600, 200, 600, 200, 600))
        rules.forEach { say(it.sayHi) }
    }

    /** Offline / failed: keep the voice note, sync later, never auto-save AI output. */
    /** [reason]: what to tell her. Without one, the real cause is spoken; "no internet" only when actually offline. */
    private suspend fun queue(v: Visit, reason: String? = null) {
        dao.save(v.copy(status = "PENDING"))
        Workers.enqueueSync(getApplication())
        // Safety net that needs no internet: a spoken BP over 140/90.
        Rules.bpFromText(v.transcript)?.let { (s, d) ->
            if (s >= 140 || d >= 90) return showDanger("BP $s/$d", listOfNotNull(Forms.rules["anc_high_bp"]))
        }
        val warnKey = !Ai.available() && !keyWarned
        if (!Ai.available()) keyWarned = true
        say(when {
            reason != null -> reason
            warnKey -> "AI ki API key nahi daali gayi hai. Awaaz save kar li hai. Key daalne ke baad confirm karenge."
            !Ai.available() -> "Awaaz save kar li hai."
            v.transcript.isBlank() -> "Awaaz samajh nahi aayi. Awaaz save kar li hai, baad mein confirm karenge."
            !speech.online() -> "Internet nahi hai. Awaaz save kar li hai. Internet aane par confirm karenge."
            else -> "Awaaz save kar li hai, baad mein confirm karenge."
        })
    }

    // ---------- Voice commands ----------
    fun readPlan() = viewModelScope.launch {
        screen.value = Screen.Plan
        say(Rules.planSpeech(Rules.dueList(patients.value, visits.value)))
        stage.value = Stage.Idle
    }

    fun readMoney() = viewModelScope.launch {
        screen.value = Screen.Money
        say(Rules.moneySpeech(Rules.claim(visits.value, patients.value)))
        stage.value = Stage.Idle
    }

    /** Sends this month's claim to the ANM / ASHA facilitator through the share sheet (WhatsApp, SMS, email). */
    fun sendClaim() {
        val text = Rules.claimText(Rules.claim(visits.value, patients.value), patients.value)
        val month = LocalDate.now().let { "${it.year}-${it.monthValue}" }
        prefs.edit().putString("sent", month).apply(); sentMonth.value = month
        val send = android.content.Intent(android.content.Intent.ACTION_SEND).setType("text/plain")
            .putExtra(android.content.Intent.EXTRA_SUBJECT, "ASHA incentive claim")
            .putExtra(android.content.Intent.EXTRA_TEXT, text)
        getApplication<Application>().startActivity(
            android.content.Intent.createChooser(send, "ANM ko bhejein").addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    fun sayOnce(text: String) = viewModelScope.launch { speech.say(text) }

    fun go(s: Screen) { screen.value = s }

    private fun vibrate(ms: Long) = vibrator()?.vibrate(VibrationEffect.createOneShot(ms, VibrationEffect.DEFAULT_AMPLITUDE))
    private fun vibrate(pattern: LongArray) = vibrator()?.vibrate(VibrationEffect.createWaveform(pattern, -1))
    private fun vibrator() = getApplication<Application>().getSystemService(Vibrator::class.java)

    override fun onCleared() { speech.shutdown() }
}
