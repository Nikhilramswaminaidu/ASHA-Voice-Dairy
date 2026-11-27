package com.asha.voicediary

import android.app.Application
import android.content.Context
import android.os.VibrationEffect
import android.os.Vibrator
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.asha.voicediary.data.AppDb
import com.asha.voicediary.data.Patient
import com.asha.voicediary.data.Rate
import com.asha.voicediary.data.Visit
import com.asha.voicediary.logic.Rules
import com.asha.voicediary.voice.Extractor
import com.asha.voicediary.voice.Heard
import com.asha.voicediary.voice.Meta
import com.asha.voicediary.voice.Speech
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch

sealed interface Screen {
    data object Home : Screen
    data object Patients : Screen
    data class History(val patientId: Long? = null, val pregOnly: Boolean = false) : Screen
    data object Plan : Screen
    data object Money : Screen
    data object Alerts : Screen
    data class Danger(val name: String, val reasons: List<String>) : Screen
}

enum class Stage { Idle, Listening, Thinking, Speaking, Saved }

class AppVm(app: Application) : AndroidViewModel(app) {
    private val dao = AppDb.get(app).dao()
    val speech = Speech(app)
    private val prefs = app.getSharedPreferences("asha", Context.MODE_PRIVATE)

    val patients = dao.patients().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val visits = dao.visits().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val rates = dao.rates().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val screen = MutableStateFlow<Screen>(Screen.Home)
    val stage = MutableStateFlow(Stage.Idle)
    val caption = MutableStateFlow("") // what the phone last said
    val language = MutableStateFlow(prefs.getString("lang", "hi-IN")!!).also { speech.language = it.value }
    val verifiedMonth = MutableStateFlow(prefs.getString("verified", "")!!)

    private var job: Job? = null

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
        return h
    }

    private suspend fun hearText(): String = hear().text.trim()

    private suspend fun runVisit(queued: Visit?) {
        vibrate(60)
        var heard = if (queued != null) Heard(Workers.transcribeIfNeeded(queued, language.value), queued.audioPath) else hear()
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
        if (heard.text.isBlank() || !Extractor.available() || !speech.online()) return queue(draft)

        stage.value = Stage.Thinking
        val first = runCatching { Extractor.update(null, heard.text, patients.value) }.getOrNull() ?: return queue(draft)
        var (v, meta) = first
        v = v.copy(id = draft.id, transcript = draft.transcript, audioPath = draft.audioPath, day = draft.day, createdAt = draft.createdAt)

        suspend fun apply(speechText: String) {
            runCatching { Extractor.update(v, speechText, patients.value, meta) }.getOrNull()?.let { (nv, nm) ->
                v = nv.copy(patientId = v.patientId); meta = nm
            }
        }

        // Ask to repeat only the garbled part.
        if (meta.unclear.isNotBlank()) {
            say("${meta.unclear} saaf nahi suna. Sirf woh phir se boliye.")
            hearText().takeIf { it.isNotBlank() }?.let { apply("Dobara bola (${meta.unclear}): $it") }
        }

        // Patient: phonetic match in code; ask when two match.
        val patient = resolvePatient(meta) ?: run {
            say("Kis ke ghar gayi thi? Naam boliye.")
            Rules.matchPatients(hearText(), patients.value).singleOrNull()
        }
        if (patient == null) {
            say("Naam samajh nahi aaya. Yeh visit baad mein confirm karne ke liye rakh li hai.")
            return queue(draft)
        }
        v = v.copy(patientId = patient.id)
        val name = patient.fullName

        // Up to 3 short questions for missing required fields.
        val missing = Rules.requiredFields(v).filter { f ->
            !Rules.hasValue(v, f) || (f == "symptoms" && meta.status["symptoms"] == "missing")
        }
        missing.take(3).forEach { f ->
            val q = Rules.question(f, name)
            say(q)
            hearText().takeIf { it.isNotBlank() }?.let { apply("Sawal: $q\nJawab: $it") }
        }

        // Read back, confirm by voice. A correction changes only that field.
        repeat(4) {
            say(Rules.summary(v, name) + ". Sahi hai?")
            val ans = hearText()
            if (Rules.isYes(ans)) return save(v, patient)
            if (ans.isBlank()) return@repeat
            val correction = if (ans.split(" ").size <= 2) { say("Kya badalna hai?"); hearText() } else ans
            if (correction.isNotBlank()) apply("Sudhaar (correction) — sirf yeh badlo: $correction")
        }
        say("Confirm nahi hua. Visit baad mein confirm karne ke liye rakh li hai.")
        queue(draft)
    }

    private suspend fun resolvePatient(meta: Meta): Patient? {
        val all = patients.value
        var options = Rules.matchPatients(meta.heardName, all)
            .ifEmpty { all.filter { it.id in meta.candidateIds } }
        if (options.size > 1) {
            val ask = options.take(3).joinToString(" ya ") { it.fullName } + "?"
            say(ask)
            val ans = hearText()
            options = Rules.matchPatients(ans, options.take(3))
        }
        return options.singleOrNull()
    }

    private suspend fun save(v0: Visit, p: Patient) {
        val missing = Rules.requiredFields(v0).filterNot { Rules.hasValue(v0, it) }
        val v = v0.copy(status = "SAVED", danger = Rules.dangerSigns(v0, p.kind), flags = missing)
        dao.save(v)
        if (v.danger.isNotEmpty()) return showDanger(p.fullName, v.danger)
        stage.value = Stage.Saved
        vibrate(100)
        caption.value = "Save ho gaya ✅"
        speech.say("Save ho gaya.")
        delay(1500)
    }

    private suspend fun showDanger(name: String, reasons: List<String>) {
        screen.value = Screen.Danger(name, reasons)
        vibrate(longArrayOf(0, 600, 200, 600, 200, 600))
        say(Rules.ALERT_LINE)
    }

    /** Offline / failed: keep the voice note, sync later, never auto-save AI output. */
    private suspend fun queue(v: Visit) {
        dao.save(v.copy(status = "PENDING"))
        Workers.enqueueSync(getApplication())
        // Safety net that needs no internet: a spoken BP over 140/90.
        Rules.bpFromText(v.transcript)?.let { (s, d) ->
            if (s >= 140 || d >= 90) return showDanger("Is visit", listOf("BP $s/$d (140/90 ya zyada)"))
        }
        say("Internet nahi hai. Awaaz save kar li hai. Internet aane par confirm karenge.")
    }

    // ---------- Voice commands ----------
    fun readPlan() = viewModelScope.launch {
        screen.value = Screen.Plan
        say(Rules.planSpeech(Rules.dueList(patients.value, visits.value)))
        stage.value = Stage.Idle
    }

    fun readMoney() = viewModelScope.launch {
        screen.value = Screen.Money
        say(Rules.moneySpeech(Rules.claim(visits.value, rates.value)))
        stage.value = Stage.Idle
    }

    fun sayOnce(text: String) = viewModelScope.launch { speech.say(text) }

    // ---------- Settings / edits (no typing: +/- buttons) ----------
    fun changeRate(r: Rate, delta: Int) = viewModelScope.launch {
        dao.saveRates(listOf(r.copy(rupees = (r.rupees + delta).coerceAtLeast(0))))
    }

    fun verifyMonth(month: String) {
        prefs.edit().putString("verified", month).apply(); verifiedMonth.value = month
    }

    fun cycleLanguage() {
        val i = LANGS.indexOfFirst { it.first == language.value }
        val next = LANGS[(i + 1) % LANGS.size].first
        prefs.edit().putString("lang", next).apply()
        language.value = next; speech.language = next
    }

    fun go(s: Screen) { screen.value = s }

    private fun vibrate(ms: Long) = vibrator()?.vibrate(VibrationEffect.createOneShot(ms, VibrationEffect.DEFAULT_AMPLITUDE))
    private fun vibrate(pattern: LongArray) = vibrator()?.vibrate(VibrationEffect.createWaveform(pattern, -1))
    private fun vibrator() = getApplication<Application>().getSystemService(Vibrator::class.java)

    override fun onCleared() { speech.shutdown() }

    companion object {
        val LANGS = listOf(
            "hi-IN" to "हिंदी", "mr-IN" to "मराठी", "bn-IN" to "বাংলা", "gu-IN" to "ગુજરાતી",
            "pa-IN" to "ਪੰਜਾਬੀ", "ta-IN" to "தமிழ்", "te-IN" to "తెలుగు", "kn-IN" to "ಕನ್ನಡ", "od-IN" to "ଓଡ଼ିଆ",
        )
    }
}
