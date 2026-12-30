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

/** O minuto do dia cai no sono diario? O inicio ja silencia; o fim ja volta a avisar. */
fun asleep(c: Config, minuteOfDay: Int): Boolean {
    val len = (c.sleepEnd - c.sleepStart + 1440) % 1440
    return c.sleepOn && (minuteOfDay - c.sleepStart + 1440) % 1440 < len
}

/** Avisos do periodo que nao caem no sono. */
fun alertsAwake(c: Config): Int =
    (0 until alertsPerWindow(c)).count { !asleep(c, (c.startMin + it * c.interval) % 1440) }

/** Proximo aviso depois de [after], pulando o sono; null se nunca houver aviso. */
fun nextLocal(after: LocalDateTime, c: Config): LocalDateTime? {
    var from = after
    repeat(20) {
        val t = nextIgnoringSleep(from, c) ?: return null
        val minute = t.hour * 60 + t.minute
        if (!asleep(c, minute)) return t
        // Salta direto para o fim do sono; um aviso exatamente nessa hora ja vale.
        from = t.plusMinutes(((c.sleepEnd - minute + 1440) % 1440).toLong()).minusNanos(1)
    }
    return null
}

private fun nextIgnoringSleep(after: LocalDateTime, c: Config): LocalDateTime? {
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
