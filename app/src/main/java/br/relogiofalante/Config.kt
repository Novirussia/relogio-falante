package br.relogiofalante

import android.content.Context
import android.content.SharedPreferences

/** O que tocar em cada aviso. */
enum class Mode { BOTH, BEEP, VOICE }

/** O que fazer quando ja existe musica, video ou jogo com som. */
enum class WhenPlaying { LOW, BEEP, MUTE }

/** Horario de avisos: usado no padrao e nos dias personalizados. */
data class Rule(
    val allDay: Boolean = false,
    val startMin: Int = 22 * 60,
    val endMin: Int = 9 * 60,
    val interval: Int = 60,
    /** So nos dias: fora deste horario o dia continua seguindo o padrao. */
    val add: Boolean = false,
)

/** Silencio de [start] ate antes de [end], em minutos do dia. */
data class Sleep(val start: Int, val end: Int)

data class Config(
    val enabled: Boolean = false,
    val base: Rule = Rule(),
    /** Bit 0 = segunda ... bit 6 = domingo. Desligado = dia inteiro em silencio. */
    val days: Int = 0b1111111,
    /** Dias com horario proprio (0 = segunda). Os outros seguem [base]. */
    val custom: Map<Int, Rule> = emptyMap(),
    val sleeps: List<Sleep> = emptyList(),
    val beep: Int = 0,
    val beepVolume: Int = 100,
    val voiceVolume: Int = 65,
    val vibrate: Boolean = true,
    val mode: Mode = Mode.BOTH,
    val whenPlaying: WhenPlaying = WhenPlaying.LOW,
    val pauseUntil: Long = 0L,
    val lastPause: Int = 60,
) {
    fun paused(now: Long) = pauseUntil > now
    fun dayOn(day: Int) = days and (1 shl day) != 0
}

object Store {
    private fun prefs(c: Context) = c.getSharedPreferences("config", Context.MODE_PRIVATE)

    fun load(c: Context): Config {
        val p = prefs(c)
        val d = Config()
        return Config(
            enabled = p.getBoolean("enabled", d.enabled),
            base = Rule(
                allDay = p.getBoolean("allDay", d.base.allDay),
                startMin = p.getInt("start", d.base.startMin),
                endMin = p.getInt("end", d.base.endMin),
                interval = p.getInt("interval", d.base.interval).coerceIn(MIN_INTERVAL, MAX_INTERVAL),
            ),
            days = p.getInt("days", d.days),
            beep = p.getInt("beepType", d.beep),
            beepVolume = p.getInt("beepVolume", d.beepVolume),
            voiceVolume = p.getInt("voiceVolume", d.voiceVolume),
            vibrate = p.getBoolean("vibrate", d.vibrate),
            mode = Mode.entries.getOrElse(p.getInt("mode", 0)) { d.mode },
            whenPlaying = WhenPlaying.entries.getOrElse(p.getInt("playing", 0)) { d.whenPlaying },
            pauseUntil = p.getLong("pause", 0L),
            lastPause = p.getInt("lastPause", d.lastPause),
            custom = decodeCustom(p.getString("custom", null)),
            sleeps = p.getString("sleeps", null)?.let { decodeSleeps(it) } ?: oldSleep(p),
        )
    }

    /** Ate a versao 1.2 existia um unico sono. */
    private fun oldSleep(p: SharedPreferences): List<Sleep> =
        if (p.getBoolean("sleepOn", false)) listOf(Sleep(p.getInt("sleepStart", 120), p.getInt("sleepEnd", 360)))
        else emptyList()

    /** Salva e ja reagenda o proximo aviso. */
    fun save(c: Context, v: Config) {
        prefs(c).edit()
            .putBoolean("enabled", v.enabled)
            .putBoolean("allDay", v.base.allDay)
            .putInt("start", v.base.startMin)
            .putInt("end", v.base.endMin)
            .putInt("interval", v.base.interval)
            .putInt("days", v.days)
            .putInt("beepType", v.beep)
            .putInt("beepVolume", v.beepVolume)
            .putInt("voiceVolume", v.voiceVolume)
            .putBoolean("vibrate", v.vibrate)
            .putInt("mode", v.mode.ordinal)
            .putInt("playing", v.whenPlaying.ordinal)
            .putLong("pause", v.pauseUntil)
            .putInt("lastPause", v.lastPause)
            .putString("custom", encodeCustom(v.custom))
            .putString("sleeps", encodeSleeps(v.sleeps))
            .apply()
        Scheduler.reschedule(c)
    }
}
