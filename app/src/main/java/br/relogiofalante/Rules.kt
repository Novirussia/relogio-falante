package br.relogiofalante

import java.time.Duration
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId

// Regras puras (sem Android), cobertas pelos testes.

// Em repouso profundo o Android so libera um alarme a cada ~9 minutos.
const val MIN_INTERVAL = 10
const val MAX_INTERVAL = 720

/** Duracao do periodo em minutos. Inicio igual ao fim = o dia inteiro. */
fun spanMinutes(c: Config): Int = (c.endMin - c.startMin + 1440) % 1440

/** Quantos avisos cabem em um periodo. */
fun alertsPerWindow(c: Config): Int {
    val span = spanMinutes(c)
    return if (span == 0) (1439 / c.interval) + 1 else span / c.interval + 1
}

/** Proximo aviso estritamente depois de [after]; null se nenhum dia estiver marcado. */
fun nextLocal(after: LocalDateTime, c: Config): LocalDateTime? {
    val count = alertsPerWindow(c)
    for (d in -1L..8L) {
        val day = after.toLocalDate().plusDays(d)
        if (c.days and (1 shl (day.dayOfWeek.value - 1)) == 0) continue
        val start = day.atStartOfDay().plusMinutes(c.startMin.toLong())
        val k = if (after < start) 0L
        else Duration.between(start, after).toMinutes() / c.interval + 1
        if (k < count) return start.plusMinutes(k * c.interval)
    }
    return null
}

/** Proximo aviso em milissegundos, respeitando liga/desliga e a funcao sono. */
fun nextMillis(now: Long, zone: ZoneId, c: Config): Long? {
    if (!c.enabled) return null
    // Um aviso exatamente na hora em que o sono termina ja vale.
    val base = if (c.paused(now)) c.pauseUntil - 1 else now
    var t = LocalDateTime.ofInstant(Instant.ofEpochMilli(base), zone)
    repeat(200) {
        t = nextLocal(t, c) ?: return null
        val ms = t.atZone(zone).toInstant().toEpochMilli()
        if (ms > base) return ms
    }
    return null
}

private val HOURS = listOf(
    "", "uma", "duas", "três", "quatro", "cinco", "seis", "sete", "oito", "nove", "dez",
    "onze", "", "treze", "quatorze", "quinze", "dezesseis", "dezessete", "dezoito",
    "dezenove", "vinte", "vinte e uma", "vinte e duas", "vinte e três",
)

/** Hora por extenso: evita a voz dizer "vinte e dois horas". */
fun spokenTime(h: Int, m: Int): String {
    val hour = when (h) {
        0 -> "É meia-noite"
        12 -> "É meio-dia"
        1 -> "É uma hora"
        else -> "São ${HOURS[h]} horas"
    }
    return when (m) {
        0 -> hour
        1 -> "$hour e um minuto"
        else -> "$hour e $m minutos"
    }
}

data class Plan(val beep: Boolean, val voice: Boolean, val gain: Float)

/** Decide o que toca. Nunca pede para outro app pausar. */
fun planFor(c: Config, soundActive: Boolean, micOrCall: Boolean): Plan {
    val silent = Plan(false, false, 0f)
    if (micOrCall) return silent
    val v = c.volume.coerceIn(0, 100) / 100f
    val full = v * v
    if (!soundActive) return Plan(c.mode != Mode.VOICE, c.mode != Mode.BEEP, full)
    return when (c.whenPlaying) {
        WhenPlaying.LOW -> Plan(c.mode != Mode.VOICE, c.mode != Mode.BEEP, full * 0.35f)
        WhenPlaying.BEEP -> Plan(true, false, full * 0.35f)
        WhenPlaying.MUTE -> silent
    }
}
