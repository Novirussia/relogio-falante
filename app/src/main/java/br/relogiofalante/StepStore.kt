package br.relogiofalante

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** Tudo do pedometro fica so neste celular. */
class StepStore(private val c: Context) {
    private val p = c.getSharedPreferences("passos", Context.MODE_PRIVATE)

    var enabled: Boolean
        get() = p.getBoolean("enabled", false)
        set(v) = p.edit().putBoolean("enabled", v).apply()
    var skipVehicle: Boolean
        get() = p.getBoolean("skipVehicle", true)
        set(v) = p.edit().putBoolean("skipVehicle", v).apply()
    var speak: Boolean
        get() = p.getBoolean("speak", false)
        set(v) = p.edit().putBoolean("speak", v).apply()
    var goal: Int
        get() = p.getInt("goal", 8000)
        set(v) = p.edit().putInt("goal", v).apply()
    var kg: Double
        get() = p.getString("kg", null)?.toDoubleOrNull() ?: 0.0
        set(v) = p.edit().putString("kg", v.toString()).apply()
    var cm: Int
        get() = p.getInt("cm", 0)
        set(v) = p.edit().putInt("cm", v).apply()
    var age: Int
        get() = p.getInt("age", 0)
        set(v) = p.edit().putInt("age", v).apply()
    var factor: Double
        get() = p.getString("factor", null)?.toDoubleOrNull() ?: 1.0
        set(v) = p.edit().putString("factor", v.toString()).apply()

    /** Soma bruta do sensor desde a instalacao; base da calibracao. */
    val rawSum: Long get() = p.getLong("rawSum", 0)
    var calibrationStart: Long
        get() = p.getLong("calStart", -1)
        set(v) = p.edit().putLong("calStart", v).apply()

    /** Momento em que entrou em veiculo ou bicicleta; 0 = nao esta. */
    var vehicleSince: Long
        get() = p.getLong("vehicle", 0)
        set(v) = p.edit().putLong("vehicle", v).apply()

    val profile: Profile? get() = if (kg > 0 && cm > 0 && age > 0) Profile(kg, cm, age) else null

    /** Se o aviso de saida se perder, o bloqueio expira sozinho em 3 horas. */
    fun inVehicle(now: Long) = skipVehicle && vehicleSince > 0 && now - vehicleSince in 0..3 * 3_600_000L

    fun allowed() = Build.VERSION.SDK_INT < 29 ||
        c.checkSelfPermission(Manifest.permission.ACTIVITY_RECOGNITION) == PackageManager.PERMISSION_GRANTED

    fun day(d: LocalDate): WalkDay = decodeDay(p.getString("d$d", null))

    /** Ao desligar, os passos dados com a contagem parada nao entram depois. */
    fun forgetReading() = p.edit().putLong("total", -1).apply()

    /** Recebe o total acumulado do sensor e soma so a diferenca ao dia certo. */
    fun record(total: Long, boot: Int, at: Long) {
        val user = profile ?: return
        val last = Reading(
            p.getLong("total", -1), p.getInt("boot", 0), p.getLong("at", 0),
            p.getString("cadence", null)?.toDoubleOrNull() ?: USUAL_CADENCE
        )
        val elapsed = at - last.at
        val n = plausible(newSteps(last, total, boot), elapsed)
        val cadence = nextCadence(last.cadence, n, elapsed)
        val e = p.edit().putLong("total", total).putInt("boot", boot).putLong("at", at)
            .putString("cadence", cadence.toString())
        if (n > 0) {
            e.putLong("rawSum", rawSum + n)
            val time = Instant.ofEpochMilli(at).atZone(ZoneId.systemDefault())
            val date = time.toLocalDate()
            val old = day(date)
            val new = if (inVehicle(at)) old.copy(ignored = old.ignored + n.toInt())
            else addSteps(old, time.hour, n, cadence, user, factor)
            e.putString("d$date", encodeDay(new))
        }
        e.apply()
    }
}
