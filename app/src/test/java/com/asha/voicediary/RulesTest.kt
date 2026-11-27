package com.asha.voicediary

import com.asha.voicediary.data.Patient
import com.asha.voicediary.data.Rate
import com.asha.voicediary.data.Visit
import com.asha.voicediary.logic.Rules
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate

class RulesTest {
    private val t = LocalDate.of(2026, 11, 27).toEpochDay()
    private val sunitaD = Patient(1, "Sunita Devi", "Ramesh ka parivaar", "PREG", lmpDay = t - 210)
    private val sunitaK = Patient(2, "Sunita Kumari", "Suresh ka parivaar", "PREG", lmpDay = t - 120)
    private val baby = Patient(5, "Pooja ka beta", "Pooja Sharma", "NEWBORN", birthDay = t - 7)
    private val raju = Patient(7, "Raju", "Meena Kumari ka beta", "CHILD", birthDay = t - 75)
    private val all = listOf(sunitaD, sunitaK, baby, raju)

    @Test fun dangerSigns() {
        val spoken = Visit(type = "pregnancy_check", pregMonth = 7, bpSys = 150, bpDia = 100, symptoms = listOf("swelling"))
        assertEquals(2, Rules.dangerSigns(spoken, "PREG").size)
        assertTrue(Rules.dangerSigns(Visit(type = "pregnancy_check", bpSys = 120, bpDia = 80), "PREG").isEmpty())
        assertEquals(1, Rules.dangerSigns(Visit(type = "pregnancy_check", bpSys = 130, bpDia = 90), "PREG").size) // diastolic alone
        assertEquals(1, Rules.dangerSigns(Visit(type = "newborn", symptoms = listOf("yellow_skin")), "NEWBORN").size)
        assertEquals(1, Rules.dangerSigns(Visit(hb = 6.5), null).size)
        assertTrue(Rules.dangerSigns(Visit(type = "newborn", symptoms = listOf("cough")), "NEWBORN").isEmpty())
    }

    @Test fun bpFromText() {
        assertEquals(150 to 100, Rules.bpFromText("BP 150 by 100 hai"))
        assertEquals(140 to 90, Rules.bpFromText("bp 140/90"))
        assertNull(Rules.bpFromText("wazan 50 kilo"))
    }

    @Test fun phoneticNames() {
        assertEquals(listOf(sunitaD, sunitaK), Rules.matchPatients("Suneeta ke ghar gayi thi", all)) // ambiguous -> ask
        assertEquals(listOf(sunitaD), Rules.matchPatients("Sunitha Devi", all))
        assertEquals(listOf(sunitaK), Rules.matchPatients("Kumari", listOf(sunitaD, sunitaK)))
        assertEquals(listOf(raju), Rules.matchPatients("Raju", all))
        assertTrue(Rules.matchPatients("ghar gayi thi", all).isEmpty())
    }

    @Test fun yesNoAndCommands() {
        assertTrue(Rules.isYes("Haan, sahi hai"))
        assertTrue(Rules.isYes("theek hai"))
        assertFalse(Rules.isYes("nahi, BP 140 tha"))
        assertTrue(Rules.isNo("sahi nahi hai"))
        assertEquals(Rules.Command.PLAN, Rules.command("Aaj kiske ghar jaana hai?"))
        assertEquals(Rules.Command.MONEY, Rules.command("Is mahine kitna paisa banega?"))
        assertNull(Rules.command("Sunita Devi ke ghar gayi thi"))
    }

    @Test fun dueList() {
        val visits = listOf(Visit(patientId = 2, day = t - 5, status = "SAVED", type = "pregnancy_check"))
        val due = Rules.dueList(all, visits, t).map { it.patient.id }
        assertEquals(listOf(1L, 5L, 7L), due) // Sunita D never checked, baby day 7, Raju 10-week vaccine
    }

    @Test fun claimTotals() {
        val rates = listOf(Rate("pregnancy_check", "ANC", 100), Rate("newborn", "HBNC", 50))
        val visits = listOf(
            Visit(day = t, status = "SAVED", type = "pregnancy_check"),
            Visit(day = t, status = "SAVED", type = "newborn"),
            Visit(day = t, status = "PENDING", type = "newborn"), // unconfirmed: not paid
            Visit(day = t - 60, status = "SAVED", type = "newborn"), // other month
        )
        assertEquals(150, Rules.claim(visits, rates, LocalDate.ofEpochDay(t)).sumOf { it.amount })
    }

    @Test fun readBack() {
        val v = Visit(pregMonth = 7, bpSys = 150, bpDia = 100, symptoms = listOf("swelling"), medsMissing = listOf("iron ki goli"))
        assertEquals("Sunita Devi, 7 mahine, BP 150 by 100, sujan hai, iron ki goli chahiye", Rules.summary(v, "Sunita Devi"))
    }
}
