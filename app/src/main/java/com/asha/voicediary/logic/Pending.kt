package com.asha.voicediary.logic

import com.asha.voicediary.ai.Extraction
import com.asha.voicediary.data.PendingStatus
import com.asha.voicediary.data.PendingStatus.*
import com.asha.voicediary.data.PendingVisit
import com.asha.voicediary.data.Patient
import com.asha.voicediary.data.Visit
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** The state changes of a visit waiting to be finished, and the life of its recording. No Android, so it is testable. */
object Pending {
    const val TYPE_IT = "रिकॉर्डिंग दोबारा सुनके टाइप करें / Listen again and type it"
    const val AUDIO_GONE = "रिकॉर्डिंग 7 दिन बाद हटा दी गई। हाथ से भरें / Recording deleted after 7 days"

    private val next: Map<PendingStatus, Set<PendingStatus>> = mapOf(
        RECORDED to setOf(TRANSCRIBING, NEEDS_ANSWERS, FAILED, DONE),
        TRANSCRIBING to setOf(RECORDED, NEEDS_ANSWERS, FAILED, DONE),
        NEEDS_ANSWERS to setOf(NEEDS_ANSWERS, DONE),
        FAILED to setOf(RECORDED, DONE),
        DONE to emptySet(),
    )

    fun to(p: PendingVisit, s: PendingStatus): PendingVisit {
        check(s in next.getValue(p.status)) { "${p.status} -> $s" }
        return p.copy(status = s, errorMessage = "")
    }

    fun failed(p: PendingVisit, why: String = TYPE_IT) = to(p, FAILED).copy(errorMessage = why)

    fun needsAnswers(p: PendingVisit, x: Extraction, missing: List<String>) =
        to(p, NEEDS_ANSWERS).copy(extractedJson = x.toJson(), missingFields = missing)

    /** Confirmed: nothing of the recording or what she said stays in the queue (the register has the visit). */
    private fun done(p: PendingVisit) =
        to(p, DONE).copy(audioPath = "", transcript = "", extractedJson = "", missingFields = emptyList())

    /** [persist] writes the register and the DONE row together; only then is the recording deleted. */
    suspend fun finish(p: PendingVisit, persist: suspend (PendingVisit) -> Unit) {
        persist(done(p))
        deleteAudio(p)
    }

    fun deleteAudio(p: PendingVisit) { if (p.audioPath.isNotBlank()) File(p.audioPath).delete() }

    /** The day the visit happened, not the day it is finished: schedules, age and pay depend on it. */
    fun day(p: PendingVisit): LocalDate = Instant.ofEpochMilli(p.recordedAt).atZone(ZoneId.systemDefault()).toLocalDate()

    fun draft(p: PendingVisit) = Visit(day = day(p).toEpochDay(), createdAt = p.recordedAt, transcript = p.transcript)

    fun missing(x: Extraction, patient: Patient?, day: Long): List<String> {
        val form = Forms.form(x.form)
        return Forms.toAsk(form, x.values + Forms.computed(form.id, x.values, patient, day)).map { it.id }.filter { it !in x.unknown }
    }

    // ---------- Recordings are never kept past 7 days, and never deleted without a day's warning ----------
    enum class Expiry { KEEP, WARN, DELETE }
    private const val DAY = 86_400_000L

    fun expiry(p: PendingVisit, now: Long): Expiry = when {
        p.audioPath.isBlank() || p.status == TRANSCRIBING || p.status == DONE -> Expiry.KEEP
        p.expiryWarnedAt == 0L -> if (now - p.recordedAt >= 6 * DAY) Expiry.WARN else Expiry.KEEP
        now - p.recordedAt >= 7 * DAY && now - p.expiryWarnedAt >= DAY -> Expiry.DELETE
        else -> Expiry.KEEP
    }

    fun audioExpired(p: PendingVisit): PendingVisit {
        val q = p.copy(audioPath = "")
        return if (p.transcript.isBlank() && p.status != NEEDS_ANSWERS) (if (p.status == FAILED) q.copy(errorMessage = AUDIO_GONE) else failed(q, AUDIO_GONE)) else q
    }

    /** HIV status is never recorded, even if said: the word and what follows it are dropped from the stored transcript. */
    fun redactHiv(text: String) = text.replace(Regex(
        "(?i)(?<![\\p{L}\\p{M}])(?:h\\.?\\s?i\\.?\\s?v|aids|एच\\s?आई\\s?वी|एचआइवी|एड्स)(?![\\p{L}\\p{M}])" +
            "(?:\\s+(?:test|टेस्ट|status|स्टेटस|report|रिपोर्ट|positive|पॉज़िटिव|पॉजिटिव|negative|नेगेटिव|nikla|निकला|aaya|आया|hai|है|tha|था|ka|का|ki|की)(?![\\p{L}\\p{M}]))*"), "[…]")
}
