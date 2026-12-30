package br.relogiofalante

import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.temporal.ChronoUnit

// Regras puras (sem Android), cobertas pelos testes.

// Em repouso profundo o Android so libera um alarme a cada ~9 minutos.
const val MIN_INTERVAL = 10
const val MAX_INTERVAL = 720

private fun Rule.start() = if (allDay) 0 else startMin

/** Duracao do periodo em minutos. Inicio igual ao fim tambem vale como 24 horas. */
fun spanMinutes(r: Rule): Int =
    if (r.allDay || r.startMin == r.endMin) 1439 else (r.endMin - r.startMin + 1440) % 1440

/** Minutos do dia em que o periodo avisa, em ordem, sem considerar o sono. */
fun alertMinutes(r: Rule): List<Int> =
    (0..spanMinutes(r) step r.interval).map { (r.start() + it) % 1440 }

private fun inWindow(r: Rule, minute: Int) = (minute - r.start() + 1440) % 1440 <= spanMinutes(r)

private fun hits(r: Rule, minute: Int) =
    inWindow(r, minute) && (minute - r.start() + 1440) % 1440 % r.interval == 0

/** O minuto cai em algum sono? O inicio ja silencia; o fim ja volta a avisar. */
fun asleep(c: Config, minuteOfDay: Int): Boolean = c.sleeps.any {
    (minuteOfDay - it.start + 1440) % 1440 < (it.end - it.start + 1440) % 1440
}

/** Avisos do periodo que nao caem no sono. */
fun alertsAwake(c: Config, r: Rule): Int = alertMinutes(r).count { !asleep(c, it) }

/** Trechos do periodo cobertos pelo sono, em minutos desde o inicio. */
fun sleepRuns(c: Config, r: Rule): List<IntRange> {
    val span = spanMinutes(r)
    val runs = mutableListOf<IntRange>()
    var from = -1
    for (m in 0..span + 1) {
        val quiet = m <= span && asleep(c, (r.start() + m) % 1440)
        if (quiet && from < 0) from = m
        if (!quiet && from >= 0) {
            runs += from until m
            from = -1
        }
    }
    return runs
}

/**
 * Avisa neste minuto deste dia (0 = segunda)? Cada dia vale da meia-noite a meia-noite.
 * Dentro de um horario personalizado so ele manda, mesmo quando vira a noite; fora dele,
 * o dia segue o padrao (somar) ou fica quieto (so personalizado).
 */
fun alertAt(c: Config, day: Int, minute: Int): Boolean {
    if (asleep(c, minute)) return false
    val own = if (c.dayOn(day)) c.custom[day] else null
    if (own != null && minute >= own.start() && inWindow(own, minute)) return hits(own, minute)
    val before = (day + 6) % 7
    val spill = if (c.dayOn(before)) c.custom[before] else null
    if (spill != null && minute < spill.start() && inWindow(spill, minute)) return hits(spill, minute)
    return c.dayOn(day) && (own == null || own.add) && hits(c.base, minute)
}

/** Todos os avisos de um dia da semana, ja com sono e personalizacao. */
fun dayAlerts(c: Config, day: Int): List<Int> = (0..1439).filter { alertAt(c, day, it) }

/** Proximo aviso estritamente depois de [after]; null se nunca houver aviso. */
fun nextLocal(after: LocalDateTime, c: Config): LocalDateTime? {
    val base = after.truncatedTo(ChronoUnit.MINUTES)
    val day = base.dayOfWeek.value - 1
    val minute = base.hour * 60 + base.minute
    for (i in 1..8 * 1440) {
        val m = minute + i
        if (alertAt(c, (day + m / 1440) % 7, m % 1440)) return base.plusMinutes(i.toLong())
    }
    return null
}

fun encodeSleeps(l: List<Sleep>) = l.joinToString(";") { "${it.start},${it.end}" }

fun decodeSleeps(s: String): List<Sleep> = s.split(";").mapNotNull { part ->
    val n = part.split(",").mapNotNull { it.toIntOrNull() }
    if (n.size == 2 && n.all { it in 0..1439 }) Sleep(n[0], n[1]) else null
}

fun encodeCustom(m: Map<Int, Rule>) = m.entries.joinToString(";") { (d, r) ->
    "$d,${if (r.allDay) 1 else 0},${r.startMin},${r.endMin},${r.interval},${if (r.add) 1 else 0}"
}

fun decodeCustom(s: String?): Map<Int, Rule> = s.orEmpty().split(";").mapNotNull { part ->
    val n = part.split(",").mapNotNull { it.toIntOrNull() }
    // Na 1.3 eram 5 campos e nao dava para somar ao padrao; agora somar e o normal.
    if (n.size in 5..6 && n[0] in 0..6 && n[2] in 0..1439 && n[3] in 0..1439)
        n[0] to Rule(n[1] == 1, n[2], n[3], n[4].coerceIn(MIN_INTERVAL, MAX_INTERVAL), n.getOrElse(5) { 1 } == 1)
    else null
}.toMap()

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

data class Plan(val beep: Boolean, val voice: Boolean, val beepGain: Float, val voiceGain: Float)

private const val OVER_OTHER_SOUND = 0.35f

/** Teto do bipe no fone: o som sai colado no ouvido. */
private const val MAX_PHONES_BEEP = 0.3f

private fun gain(volume: Int): Float = (volume.coerceIn(0, 100) / 100f).let { it * it }

/** Decide o que toca. Nunca pede para outro app pausar. */
fun planFor(c: Config, soundActive: Boolean, micOrCall: Boolean, phones: Boolean = false): Plan {
    val silent = Plan(false, false, 0f, 0f)
    if (micOrCall || (soundActive && c.whenPlaying == WhenPlaying.MUTE)) return silent
    val k = if (soundActive) OVER_OTHER_SOUND else 1f
    val beepGain = (gain(c.beepVolume) * k).coerceAtMost(if (phones) MAX_PHONES_BEEP else 1f)
    val voiceGain = gain(c.voiceVolume) * k
    if (soundActive && c.whenPlaying == WhenPlaying.BEEP) return Plan(true, false, beepGain, voiceGain)
    return Plan(c.mode != Mode.VOICE, c.mode != Mode.BEEP, beepGain, voiceGain)
}
