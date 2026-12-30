package br.relogiofalante

import android.content.Context

/** O que tocar em cada aviso. */
enum class Mode { BOTH, BEEP, VOICE }

/** O que fazer quando ja existe musica, video ou jogo com som. */
enum class WhenPlaying { LOW, BEEP, MUTE }

data class Config(
    val enabled: Boolean = false,
    val startMin: Int = 22 * 60,
    val endMin: Int = 9 * 60,
    val interval: Int = 60,
    /** Bit 0 = segunda ... bit 6 = domingo. Vale o dia em que o periodo COMECA. */
    val days: Int = 0b1111111,
    val beep: Int = 0,
    val beepVolume: Int = 100,
    val voiceVolume: Int = 65,
    val vibrate: Boolean = true,
    val mode: Mode = Mode.BOTH,
    val whenPlaying: WhenPlaying = WhenPlaying.LOW,
    val pauseUntil: Long = 0L,
    val lastPause: Int = 60,
    /** Sono diario: nenhum aviso de [sleepStart] ate antes de [sleepEnd]. */
    val sleepOn: Boolean = false,
    val sleepStart: Int = 2 * 60,
    val sleepEnd: Int = 6 * 60,
) {
    fun paused(now: Long) = pauseUntil > now
}

object Store {
    private fun prefs(c: Context) = c.getSharedPreferences("config", Context.MODE_PRIVATE)

    fun load(c: Context): Config {
        val p = prefs(c)
        val d = Config()
        return Config(
            enabled = p.getBoolean("enabled", d.enabled),
            startMin = p.getInt("start", d.startMin),
            endMin = p.getInt("end", d.endMin),
            interval = p.getInt("interval", d.interval).coerceIn(MIN_INTERVAL, MAX_INTERVAL),
            days = p.getInt("days", d.days),
            beep = p.getInt("beepType", d.beep),
            beepVolume = p.getInt("beepVolume", d.beepVolume),
            voiceVolume = p.getInt("voiceVolume", d.voiceVolume),
            vibrate = p.getBoolean("vibrate", d.vibrate),
            mode = Mode.entries.getOrElse(p.getInt("mode", 0)) { d.mode },
            whenPlaying = WhenPlaying.entries.getOrElse(p.getInt("playing", 0)) { d.whenPlaying },
            pauseUntil = p.getLong("pause", 0L),
            lastPause = p.getInt("lastPause", d.lastPause),
            sleepOn = p.getBoolean("sleepOn", d.sleepOn),
            sleepStart = p.getInt("sleepStart", d.sleepStart),
            sleepEnd = p.getInt("sleepEnd", d.sleepEnd),
        )
    }

    /** Salva e ja reagenda o proximo aviso. */
    fun save(c: Context, v: Config) {
        prefs(c).edit()
            .putBoolean("enabled", v.enabled)
            .putInt("start", v.startMin)
            .putInt("end", v.endMin)
            .putInt("interval", v.interval)
            .putInt("days", v.days)
            .putInt("beepType", v.beep)
            .putInt("beepVolume", v.beepVolume)
            .putInt("voiceVolume", v.voiceVolume)
            .putBoolean("vibrate", v.vibrate)
            .putInt("mode", v.mode.ordinal)
            .putInt("playing", v.whenPlaying.ordinal)
            .putLong("pause", v.pauseUntil)
            .putInt("lastPause", v.lastPause)
            .putBoolean("sleepOn", v.sleepOn)
            .putInt("sleepStart", v.sleepStart)
            .putInt("sleepEnd", v.sleepEnd)
            .apply()
        Scheduler.reschedule(c)
    }
}
