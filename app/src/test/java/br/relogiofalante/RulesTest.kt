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
        assertEquals(12, alertMinutes(c.base).size)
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


    @Test fun diaInteiroEIntervaloQuebrado() {
        val all = c.copy(base = Rule(allDay = true))
        assertEquals((0..23).map { it * 60 }, alertMinutes(all.base))
        assertEquals(t("2026-12-30T00:00:00"), nextLocal(t("2026-12-29T23:00:00"), all))
        // Mesma hora no inicio e no fim continua valendo como o dia inteiro.
        assertEquals(24, alertMinutes(Rule(startMin = 1080, endMin = 1080)).size)
        val odd = c.copy(base = Rule(startMin = 480, endMin = 600, interval = 50))
        assertEquals(t("2026-12-29T09:40:00"), nextLocal(t("2026-12-29T08:50:00"), odd))
        assertEquals(t("2026-12-30T08:00:00"), nextLocal(t("2026-12-29T09:40:00"), odd))
    }

    private fun alertsOn(date: String, cfg: Config): List<String> {
        val out = mutableListOf<String>()
        var x = nextLocal(t("${date}T00:00:00").minusNanos(1), cfg)
        while (x != null && x.toLocalDate().toString() == date) { out += x.toLocalTime().toString(); x = nextLocal(x, cfg) }
        return out
    }

    @Test fun sextaDeMeiaEmMeiaHoraDas22As23() {
        // 2027-01-01 e sexta-feira. Padrao do usuario: 18:00 as 14:00 com sono das 2 as 6.
        val usual = c.copy(base = Rule(startMin = 1080, endMin = 840), sleeps = listOf(Sleep(120, 360)))
        val f = usual.copy(custom = mapOf(4 to Rule(startMin = 1320, endMin = 1380, interval = 30)))
        assertEquals(17, alertsOn("2026-12-31", f).size)
        assertEquals(listOf("22:00", "22:30", "23:00"), alertsOn("2027-01-01", f))
        assertEquals(alertsOn("2027-01-02", usual), alertsOn("2027-01-02", f))
        assertEquals(17, alertsOn("2027-01-02", f).size)
    }

    @Test fun diaProprioQueViraANoiteEDiaDesligado() {
        val f = c.copy(custom = mapOf(4 to Rule(startMin = 1380, endMin = 60, interval = 30)), days = 0b0011111)
        assertEquals(listOf("23:00", "23:30"), alertsOn("2027-01-01", f))
        assertEquals(listOf("00:00", "00:30", "01:00"), alertsOn("2027-01-02", f))
        assertEquals(emptyList<String>(), alertsOn("2027-01-03", f))
        assertNull(nextLocal(t("2027-01-02T09:00:00"), c.copy(days = 0)))
    }

    @Test fun doisSonosEGravacao() {
        val two = c.copy(base = Rule(allDay = true), sleeps = listOf(Sleep(120, 360), Sleep(780, 900)))
        assertEquals(18, alertsAwake(two, two.base))
        val on = alertsOn("2026-12-30", two)
        assertFalse("13:00" in on || "14:00" in on || "03:00" in on)
        assertTrue("15:00" in on && "06:00" in on)
        assertEquals(two.sleeps, decodeSleeps(encodeSleeps(two.sleeps)))
        assertEquals(emptyList<Sleep>(), decodeSleeps(""))
        val m = mapOf(4 to Rule(false, 1320, 1380, 30), 6 to Rule(true, 0, 0, 60))
        assertEquals(m, decodeCustom(encodeCustom(m)))
        assertEquals(emptyMap<Int, Rule>(), decodeCustom(null))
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
        val s = c.copy(sleeps = listOf(Sleep(120, 360)))
        assertEquals(8, alertsAwake(s, s.base))
        val hours = mutableListOf<Int>()
        var x = t("2026-12-29T21:33:00")
        repeat(9) { x = nextLocal(x, s)!!; hours += x.hour }
        assertEquals(listOf(22, 23, 0, 1, 6, 7, 8, 9, 22), hours)
        assertEquals(12, alertsAwake(c, c.base))
    }

    @Test fun sonoViraANoiteOuCobreTudo() {
        val s = c.copy(sleeps = listOf(Sleep(1380, 330)))
        assertEquals(t("2026-12-30T06:00:00"), nextLocal(t("2026-12-29T22:00:00"), s))
        assertNull(nextLocal(t("2026-12-29T12:00:00"), s.copy(sleeps = listOf(Sleep(1260, 600)))))
        assertEquals(12, alertsAwake(s.copy(sleeps = listOf(Sleep(120, 120))), s.base))
        assertEquals(ms("2026-12-30T06:00:00"), nextMillis(ms("2026-12-29T22:30:00"), z, c.copy(sleeps = listOf(Sleep(120, 360)), pauseUntil = ms("2026-12-30T03:00:00"))))
    }

    @Test fun faixaDoSonoNaLinhaDoTempo() {
        assertEquals(listOf(240..479), sleepRuns(c.copy(sleeps = listOf(Sleep(120, 360))), c.base))
        assertEquals(emptyList<IntRange>(), sleepRuns(c, c.base))
        val split = c.copy(base = Rule(allDay = true), sleeps = listOf(Sleep(1380, 60)))
        assertEquals(listOf(0..59, 1380..1439), sleepRuns(split, split.base))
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

    @Test fun quintaNormalMaisPersonalizado() {
        // 2026-12-31 e quinta-feira.
        val rule = Rule(startMin = 1290, endMin = 1380, interval = 30, add = true)
        val f = c.copy(base = Rule(startMin = 1080, endMin = 840), sleeps = listOf(Sleep(120, 360)), custom = mapOf(3 to rule))
        val thu = alertsOn("2026-12-31", f)
        assertEquals(listOf("18:00", "19:00", "20:00", "21:00", "21:30", "22:00", "22:30", "23:00"), thu.takeLast(8))
        assertEquals(listOf("00:00", "01:00", "06:00"), thu.take(3))
        assertEquals(19, thu.size)
        assertEquals(19, dayAlerts(f, 3).size)
        assertEquals(17, alertsOn("2027-01-01", f).size)
        // 24 horas + personalizado: dentro do trecho so vale o ritmo dele.
        val all = f.copy(base = Rule(allDay = true), sleeps = emptyList(), custom = mapOf(3 to rule.copy(startMin = 1275)))
        assertEquals(listOf("20:00", "21:00", "21:15", "21:45", "22:15", "22:45"), alertsOn("2026-12-31", all).takeLast(6))
    }

    @Test fun personalizadoSomadoViraANoiteSemRepetir() {
        val f = c.copy(custom = mapOf(3 to Rule(startMin = 1380, endMin = 60, interval = 30, add = true)))
        assertEquals(listOf("00:00", "00:30", "01:00", "02:00"), alertsOn("2027-01-01", f).take(4))
    }

    @Test fun diaSalvoNa13PassaASomar() {
        val r = decodeCustom("3,0,1290,1380,30").getValue(3)
        assertTrue(r.add)
        assertEquals(mapOf(3 to r.copy(add = false)), decodeCustom(encodeCustom(mapOf(3 to r.copy(add = false)))))
    }
}
