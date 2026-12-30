package br.relogiofalante

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WalkTest {
    private val p = Profile(70.0, 175, 30)

    @Test fun contadorSobreviveAReinicio() {
        val r = Reading(total = 5000, boot = 3)
        assertEquals(0, newSteps(Reading(), 9000, 3))
        assertEquals(40, newSteps(r, 5040, 3))
        assertEquals(120, newSteps(r, 120, 4))
        assertEquals(6000, newSteps(r, 6000, 4))
        assertEquals(24, plausible(5000, 1000))
        assertEquals(100, plausible(100, 60_000))
    }

    @Test fun caloriasPeloRitmo() {
        // Caminhada a 100 passos/min fica perto de 3 METs, como nos estudos CADENCE-Adults.
        assertTrue(vo2(100.0, p) / 3.5 in 2.8..3.8)
        assertTrue(vo2(130.0, p) / 3.5 in 4.8..6.6)
        assertTrue(vo2(100.0, p.copy(age = 70)) / 3.5 in 2.6..3.8)
        val slow = activeKcalPerMinute(70.0, p)
        val fast = activeKcalPerMinute(120.0, p)
        assertTrue(slow in 0.3..2.0 && fast > slow * 2)
        assertTrue(activeKcalPerMinute(100.0, p.copy(kg = 95.0)) > activeKcalPerMinute(100.0, p))
        for (kg in listOf(40.0, 70.0, 140.0)) for (cm in listOf(150, 175, 200)) for (age in listOf(12, 30, 90))
            for (c in 60..170 step 10) assertTrue(activeKcalPerMinute(c.toDouble(), Profile(kg, cm, age)) in 0.0..30.0)
    }

    @Test fun dezMilPassosDaoNumerosPossiveis() {
        val d = addSteps(WalkDay(), 8, 10_000, 100.0, p, 1.0)
        assertEquals(10_000.0, d.steps, 0.01)
        assertTrue(d.kcal in 200.0..400.0)
        assertTrue(d.meters in 6500.0..8000.0)
        assertEquals(6000.0, d.seconds, 0.1)
        assertEquals(10_000.0, d.hours[8], 0.01)
        val back = decodeDay(encodeDay(d.copy(ignored = 7)))
        assertEquals(d.kcal, back.kcal, 0.01)
        assertEquals(7, back.ignored)
        assertEquals(WalkDay(), decodeDay("lixo"))
    }

    @Test fun ritmoAcompanhaESeRecuperaDePausa() {
        var c = USUAL_CADENCE
        repeat(60) { c = nextCadence(c, 1, 500) }
        assertEquals(120.0, c, 1.0)
        assertEquals(USUAL_CADENCE, nextCadence(c, 1, 600_000), 0.0)
        assertEquals(110.0, nextCadence(90.0, 110, 60_000), 0.01)
    }

    @Test fun calibracaoESequencia() {
        assertEquals(100.0 / 95, calibration(100, 95)!!, 0.0001)
        assertNull(calibration(100, 40))
        assertNull(calibration(100, 0))
        assertEquals(2, streak(listOf(100.0, 9000.0, 8000.0, 10.0, 9000.0), 8000))
        assertEquals(1, streak(listOf(8000.0, 0.0), 8000))
        assertEquals(0, streak(emptyList(), 8000))
    }
}
