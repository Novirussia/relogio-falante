package br.relogiofalante

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId

class RulesTest {
    private val c = Config(enabled = true)
    private val z = ZoneId.of("America/Sao_Paulo")
    private fun t(s: String) = LocalDateTime.parse(s)
    private fun ms(s: String) = t(s).atZone(z).toInstant().toEpochMilli()

    @Test fun noiteDas22As9TemDozeAvisos() {
        assertEquals(12, alertsPerWindow(c))
        val hours = mutableListOf<Int>()
        var x = t("2026-12-29T21:33:00")
        repeat(13) { x = nextLocal(x, c)!!; hours += x.hour }
        assertEquals(listOf(22, 23, 0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 22), hours)
    }

    @Test fun naoRepeteOAvisoDoMomento() {
        assertEquals(t("2026-12-29T23:00:00"), nextLocal(t("2026-12-29T22:00:00.050"), c))
        assertEquals(t("2026-12-29T23:00:00"), nextLocal(t("2026-12-29T22:59:59.999"), c))
        assertEquals(t("2026-12-30T22:00:00"), nextLocal(t("2026-12-30T09:00:00"), c))
    }

    @Test fun diaValePeloInicioDoPeriodo() {
        val friday = c.copy(days = 1 shl 4)
        // 2027-01-01 e sexta: continua na madrugada de sabado e so volta na outra sexta.
        assertEquals(t("2027-01-02T03:00:00"), nextLocal(t("2027-01-02T02:10:00"), friday))
        assertEquals(t("2027-01-08T22:00:00"), nextLocal(t("2027-01-02T09:00:00"), friday))
        assertNull(nextLocal(t("2027-01-02T09:00:00"), c.copy(days = 0)))
    }

    @Test fun diaInteiroEIntervaloQuebrado() {
        val all = c.copy(startMin = 0, endMin = 0)
        assertEquals(24, alertsPerWindow(all))
        assertEquals(t("2026-12-30T00:00:00"), nextLocal(t("2026-12-29T23:00:00"), all))
        val odd = c.copy(startMin = 480, endMin = 600, interval = 50)
        assertEquals(t("2026-12-29T09:40:00"), nextLocal(t("2026-12-29T08:50:00"), odd))
        assertEquals(t("2026-12-30T08:00:00"), nextLocal(t("2026-12-29T09:40:00"), odd))
    }

    @Test fun sonoPulaEVoltaSozinho() {
        val now = ms("2026-12-29T22:30:00")
        assertEquals(ms("2026-12-30T01:00:00"), nextMillis(now, z, c.copy(pauseUntil = ms("2026-12-30T00:30:00"))))
        assertEquals(ms("2026-12-30T01:00:00"), nextMillis(now, z, c.copy(pauseUntil = ms("2026-12-30T01:00:00"))))
        assertEquals(ms("2026-12-29T23:00:00"), nextMillis(now, z, c.copy(pauseUntil = now - 1)))
        assertNull(nextMillis(now, z, c.copy(enabled = false)))
    }

    @Test fun mudancaDeHorarioDeVeraoNaoTrava() {
        val ny = ZoneId.of("America/New_York")
        var now = t("2026-10-31T20:00:00").atZone(ny).toInstant().toEpochMilli()
        repeat(30) { val n = nextMillis(now, ny, c)!!; assertTrue(n > now); now = n }
    }

    @Test fun horaFalada() {
        assertEquals("São vinte e duas horas", spokenTime(22, 0))
        assertEquals("É uma hora", spokenTime(1, 0))
        assertEquals("É meia-noite", spokenTime(0, 0))
        assertEquals("É meio-dia e 30 minutos", spokenTime(12, 30))
        for (h in 0..23) assertFalse(spokenTime(h, 5).contains("  "))
    }

    @Test fun somTocandoELigacao() {
        val normal = planFor(c, false, false)
        val low = planFor(c, true, false)
        assertTrue(low.beep && low.voice && low.voiceGain < normal.voiceGain && low.beepGain < normal.beepGain)
        assertFalse(planFor(c.copy(whenPlaying = WhenPlaying.BEEP), true, false).voice)
        assertFalse(planFor(c.copy(whenPlaying = WhenPlaying.MUTE), true, false).beep)
        assertFalse(planFor(c, false, true).beep)
    }

    @Test fun bipesValidos() {
        for (i in Beep.NAMES.indices) {
            val w = Beep.wav(i)
            assertEquals("RIFF", String(w, 0, 4))
            assertTrue(Beep.samples(i).maxOf { it.toInt() } in 20000..32767)
        }
    }

    @Test fun sonoDiarioDas2As6() {
        val s = c.copy(sleepOn = true)
        assertEquals(8, alertsAwake(s))
        val hours = mutableListOf<Int>()
        var x = t("2026-12-29T21:33:00")
        repeat(9) { x = nextLocal(x, s)!!; hours += x.hour }
        assertEquals(listOf(22, 23, 0, 1, 6, 7, 8, 9, 22), hours)
        assertEquals(12, alertsAwake(s.copy(sleepOn = false)))
    }

    @Test fun sonoViraANoiteOuCobreTudo() {
        val s = c.copy(sleepOn = true, sleepStart = 23 * 60, sleepEnd = 5 * 60 + 30)
        assertEquals(t("2026-12-30T06:00:00"), nextLocal(t("2026-12-29T22:00:00"), s))
        assertNull(nextLocal(t("2026-12-29T12:00:00"), s.copy(sleepStart = 21 * 60, sleepEnd = 10 * 60)))
        assertEquals(12, alertsAwake(s.copy(sleepStart = 120, sleepEnd = 120)))
        assertEquals(ms("2026-12-30T06:00:00"), nextMillis(ms("2026-12-29T22:30:00"), z, c.copy(sleepOn = true, pauseUntil = ms("2026-12-30T03:00:00"))))
    }

    @Test fun faixaDoSonoNaLinhaDoTempo() {
        assertEquals(listOf(240..479), sleepRuns(c.copy(sleepOn = true)))
        assertEquals(emptyList<IntRange>(), sleepRuns(c))
        val split = c.copy(startMin = 0, endMin = 0, sleepOn = true, sleepStart = 23 * 60, sleepEnd = 60)
        assertEquals(listOf(0..59, 1380..1439), sleepRuns(split))
    }

    @Test fun bipeForteVozMediaEFoneProtegido() {
        val p = planFor(c, false, false)
        assertEquals(1f, p.beepGain, 0.001f)
        assertTrue(p.voiceGain in 0.3f..0.6f)
        assertTrue(planFor(c, false, false, phones = true).beepGain <= 0.3f)
        // O triplo carrega bem mais energia que o bipe antigo.
        fun rms(i: Int) = Beep.samples(i).let { s -> Math.sqrt(s.sumOf { it.toDouble() * it } / s.size) }
        assertTrue(rms(0) > rms(1) * 1.3)
    }
}
