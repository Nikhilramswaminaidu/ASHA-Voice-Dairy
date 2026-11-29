package com.asha.voicediary

import com.asha.voicediary.data.DemoData
import com.asha.voicediary.logic.Forms
import com.asha.voicediary.ai.Ai
import com.asha.voicediary.ai.Extraction
import com.asha.voicediary.voice.SentenceRunner
import com.asha.voicediary.voice.TranscriptJoiner
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.BeforeClass
import org.junit.Test
import java.io.File
import java.time.LocalDate

class VoiceTest {
    companion object {
        @JvmStatic @BeforeClass fun load() = Forms.init(File("src/main/assets/asha-forms.json").readText())
    }

    @Test fun registrationNameSaidOnceIsNotAskedAgain() {
        val raw = """{"form_id":"pregnancy_registration","patient_name_heard":"काजल के घर","patient_ids":[],"values":[],"unclear_part":""}"""
        val x = com.asha.voicediary.ai.Prompt.parse(raw, null, emptyMap())
        assertEquals("काजल", x.values["woman_name"])
        val kept = com.asha.voicediary.ai.Prompt.parse(raw, "pregnancy_registration", mapOf("woman_name" to "Kajal Devi"))
        assertEquals("Kajal Devi", kept.values["woman_name"])
    }

    @Test fun joinsRecognizerSessions() {
        assertEquals("BP 150 by 100", TranscriptJoiner.join("BP 150", "150 by 100"))
        assertEquals("Sunita ke ghar gayi wajan 55", TranscriptJoiner.join("  Sunita ke  ghar gayi ", " wajan 55 "))
        assertEquals("haan", TranscriptJoiner.join("", "haan"))
        assertEquals("haan", TranscriptJoiner.join("haan", ""))
        assertEquals("theek hai", TranscriptJoiner.join("theek", "Theek hai"))
    }

    @Test fun runnerChecksAgainstExpectedValues() = runBlocking {
        // Fake extraction that returns each case's expected values: every case must pass, so the checker is sound.
        val today = LocalDate.now()
        val cases = SentenceRunner.cases(today).associateBy { it.text }
        val pool = DemoData.patients(today.toEpochDay()) + SentenceRunner.kavita
        val fake: suspend (String?, Map<String, String>, String, List<com.asha.voicediary.data.Patient>) -> Extraction = { form, cur, speech, _ ->
            val c = cases[speech] ?: cases.values.first { speech.endsWith(it.text) }
            val asked = Forms.form(c.form).fields.filter { it.asked }.map { it.id }.toSet()
            val vals = c.expect.filterKeys { it in asked }.mapValues { (_, v) -> if (v == "*") "x" else v }
            Extraction(form ?: c.form, cur + vals, c.patient ?: "", pool.filter { it.name == c.patient }.map { it.id }, "")
        }
        val out = SentenceRunner.runAll(DemoData.patients(today.toEpochDay()), today, fake)
        out.filter { !it.pass }.forEach { println("${it.case.id}: ${it.problems}") }
        assertTrue(out.all { it.pass })
    }

    /** Real Claude run of the plan's sentences. Skipped unless the chosen provider's key is in local.properties. */
    @Test fun liveTestSentences() = runBlocking {
        assumeTrue("no AI key", Ai.available())
        val out = SentenceRunner.runAll(DemoData.patients(LocalDate.now().toEpochDay()), gapMs = 5_000)
        val report = buildString {
            out.forEach { appendLine("${if (it.pass) "PASS" else "FAIL"} | ${it.case.id} | ${it.case.title} | ${it.ms} ms | ${it.problems.joinToString("; ")}") }
            appendLine("model: ${Ai.label}")
            appendLine("median ms: ${out.map { it.ms }.sorted()[out.size / 2]}")
            out.forEach { appendLine("RAW ${it.case.id}: ${it.raw}") }
        }
        File("build/test-sentences.txt").writeText(report)
        println(report)
    }
}
