package com.asha.voicediary

import com.asha.voicediary.ai.Extraction
import com.asha.voicediary.data.PendingStatus.*
import com.asha.voicediary.data.PendingVisit
import com.asha.voicediary.logic.Forms
import com.asha.voicediary.logic.OfflineDangerCheck
import com.asha.voicediary.logic.Pending
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.BeforeClass
import org.junit.Test
import java.io.File
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

class PendingTest {
    companion object {
        @JvmStatic @BeforeClass fun load() = Forms.init(File("src/main/assets/asha-forms.json").readText())
    }

    private val x = Extraction("anc_visit", mapOf("bp_systolic" to "160", "bp_diastolic" to "110"), "Sunita Devi", listOf(1L), "", "RAW", setOf("twins"))
    private fun signs(t: String) = OfflineDangerCheck.check(t)

    // ---------- Offline danger check ----------
    @Test fun theThreeDemoSentences() {
        val demo = JSONObject(File("../test-sentences.json").readText()).getJSONArray("cases")
        val byId = List(demo.length()) { demo.getJSONObject(it) }.associate { it.getString("id") to it.getString("text") }
        assertTrue(signs(byId.getValue("a")).isEmpty())
        assertTrue(signs(byId.getValue("b")).isEmpty())
        assertEquals(listOf("बीपी ज़्यादा है: 160/110"), signs(byId.getValue("c")))
    }

    @Test fun bpEdges() {
        assertTrue(signs("BP 139/89 hai").isEmpty())
        assertEquals(1, signs("BP 140/90 hai").size)
        assertEquals(1, signs("BP 140 by 80").size)
        assertEquals(1, signs("बीपी 120 बाय 90").size)
    }

    @Test fun dangerWordsInBothScripts() {
        for (t in listOf("khoon aa raha hai", "खून आ रहा है", "bleeding ho rahi hai")) assertEquals(t, listOf("खून आ रहा है"), signs(t))
        for (t in listOf("use daure pad rahe hain", "दौरे पड़े", "fits aaye")) assertEquals(t, listOf("दौरे पड़ रहे हैं"), signs(t))
        for (t in listOf("woh behosh ho gayi", "बेहोश हो गई")) assertEquals(t, listOf("बेहोशी"), signs(t))
        for (t in listOf("tez bukhar hai", "तेज़ बुखार है", "bukhar bahut tez hai")) assertEquals(t, listOf("तेज़ बुखार"), signs(t))
        for (t in listOf("saans tez chal rahi hai", "साँस तेज़ है", "bachche ki tez saans")) assertEquals(t, listOf("साँस तेज़ चल रही है"), signs(t))
        for (t in listOf("bachcha hil nahi raha", "बच्चा हिल नहीं रहा", "bachche ki halchal band hai")) assertEquals(t, listOf("बच्चा हिल नहीं रहा"), signs(t))
    }

    @Test fun ordinaryWordsStayQuiet() {
        for (t in listOf("khoon nahi aaya", "खून की कमी है", "khoon ki jaanch hui", "daure nahi aaye", "पूरी विज़िट के दौरान सब ठीक", "bukhar nahi hai",
            "halka bukhar hai", "bachcha theek se hil raha hai", "बच्चा हिल रहा है", "saans theek hai", "bukhar tez nahi hai"))
            assertTrue("$t -> ${signs(t)}", signs(t).isEmpty())
    }

    // ---------- State changes ----------
    @Test fun normalPath() {
        val rec = PendingVisit(1, "a.m4a")
        val tr = Pending.to(rec, TRANSCRIBING)
        val ask = Pending.needsAnswers(tr, x, listOf("weight_kg"))
        assertEquals(NEEDS_ANSWERS, ask.status)
        assertEquals(listOf("weight_kg"), ask.missingFields)
        assertEquals(x.copy(raw = ""), Extraction.fromJson(ask.extractedJson)) // everything but the model's raw JSON survives
        assertEquals(NEEDS_ANSWERS, Pending.needsAnswers(ask, x, emptyList()).status) // asked, not confirmed: stays
        assertEquals(RECORDED, Pending.to(tr, RECORDED).status) // no internet mid-way: try again
        val failed = Pending.failed(tr)
        assertEquals(Pending.TYPE_IT, failed.errorMessage)
        assertEquals("", Pending.to(failed, RECORDED).errorMessage) // "try again"
    }

    @Test fun forbiddenChanges() {
        val done = PendingVisit(1, status = DONE)
        for (s in entriesOf()) assertThrows(IllegalStateException::class.java) { Pending.to(done, s) }
        assertThrows(IllegalStateException::class.java) { Pending.to(PendingVisit(1, status = NEEDS_ANSWERS), TRANSCRIBING) }
        assertThrows(IllegalStateException::class.java) { Pending.to(PendingVisit(1, status = FAILED), NEEDS_ANSWERS) }
    }
    private fun entriesOf() = com.asha.voicediary.data.PendingStatus.entries

    @Test fun missingSkipsWhatSheDoesNotKnow() {
        val m = Pending.missing(x, null, LocalDate.now().toEpochDay())
        assertTrue("weight_kg" in m); assertFalse("twins" in m); assertFalse("bp_systolic" in m)
    }

    // ---------- The recording ----------
    @Test fun confirmDeletesTheRecordingAndWhatSheSaid() = runBlocking {
        val f = File.createTempFile("visit", ".m4a").apply { writeText("x") }
        val p = Pending.needsAnswers(PendingVisit(1, f.absolutePath, transcript = "Sunita..."), x, emptyList())
        var stored: PendingVisit? = null
        Pending.finish(p) { assertTrue("register first, then delete", f.exists()); stored = it }
        assertFalse(f.exists())
        assertEquals(PendingVisit(1, "", p.recordedAt, status = DONE), stored)
    }

    @Test fun failedSaveKeepsTheRecording() = runBlocking {
        val f = File.createTempFile("visit", ".m4a")
        runCatching { Pending.finish(PendingVisit(1, f.absolutePath, status = NEEDS_ANSWERS)) { error("disk full") } }
        assertTrue(f.exists()); f.delete(); Unit
    }

    @Test fun recordingExpiresAfterSevenDaysWithAWarningFirst() {
        val day = 86_400_000L
        val p = PendingVisit(1, "a.m4a", recordedAt = 0, status = FAILED)
        assertEquals(Pending.Expiry.KEEP, Pending.expiry(p, 5 * day))
        assertEquals(Pending.Expiry.WARN, Pending.expiry(p, 6 * day))
        assertEquals(Pending.Expiry.WARN, Pending.expiry(p, 30 * day)) // phone was off: still warn first
        assertEquals(Pending.Expiry.KEEP, Pending.expiry(p.copy(expiryWarnedAt = 30 * day), 30 * day + 1))
        assertEquals(Pending.Expiry.DELETE, Pending.expiry(p.copy(expiryWarnedAt = 30 * day), 31 * day))
        assertEquals(Pending.AUDIO_GONE, Pending.audioExpired(p).errorMessage)
        assertEquals(NEEDS_ANSWERS, Pending.audioExpired(p.copy(status = NEEDS_ANSWERS, transcript = "t")).status) // can still be finished
    }

    @Test fun visitKeepsTheDayItWasRecorded() {
        val at = LocalDateTime.of(2026, 11, 28, 23, 50).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        assertEquals(LocalDate.of(2026, 11, 28).toEpochDay(), Pending.draft(PendingVisit(1, recordedAt = at)).day)
    }

    @Test fun hivStatusIsNeverStored() {
        assertEquals("wajan 55 […] BP 120 by 80", Pending.redactHiv("wajan 55 HIV positive hai BP 120 by 80"))
        assertEquals("[…] वज़न 55", Pending.redactHiv("एचआईवी टेस्ट नेगेटिव आया वज़न 55"))
        assertEquals("archive theek", Pending.redactHiv("archive theek"))
    }
}
