package br.relogiofalante

import android.annotation.SuppressLint
import android.app.Activity
import android.app.AlertDialog
import android.app.TimePickerDialog
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val HHMM = DateTimeFormatter.ofPattern("HH:mm")

fun clock(ms: Long): String = Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()).format(HHMM)
fun clockMin(m: Int): String = "%02d:%02d".format(m / 60, m % 60)
fun duration(m: Int): String = when {
    m < 60 -> "$m min"
    m % 60 == 0 -> "${m / 60}h"
    else -> "${m / 60}h${"%02d".format(m % 60)}"
}
fun longDuration(m: Int): String = when {
    m < 60 -> if (m == 1) "1 minuto" else "$m minutos"
    m == 60 -> "1 hora"
    m % 60 == 0 -> "${m / 60} horas"
    else -> duration(m)
}

/** Tela principal enxuta: relogio, liga/desliga, linha do tempo e quatro linhas de ajuste. */
@SuppressLint("SetTextI18n", "UseSwitchCompatOrMaterialCode")
class MainActivity : Activity() {
    private val ink = Color.parseColor("#F7F2E9")
    private val soft = Color.parseColor("#AEB8CA")
    private val card = Color.parseColor("#1A2333")
    private val line = Color.parseColor("#2C384E")
    private val amber = Color.parseColor("#FFB454")

    private val main = Handler(Looper.getMainLooper())
    private lateinit var cfg: Config
    private lateinit var scroll: ScrollView
    private lateinit var root: LinearLayout
    private var clockView: TextView? = null
    private var statusView: TextView? = null
    private var wasPaused = false
    private var options = false

    private val tick = object : Runnable {
        override fun run() {
            if (cfg.paused(System.currentTimeMillis()) != wasPaused) render() else updateStatus()
            main.postDelayed(this, 1000L)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(24), dp(20), dp(32))
        }
        scroll = ScrollView(this).apply { addView(root) }
        setContentView(scroll)
    }

    override fun onResume() {
        super.onResume()
        cfg = Store.load(this)
        Scheduler.reschedule(this)
        render()
        main.postDelayed(tick, 1000L)
    }

    override fun onPause() {
        main.removeCallbacks(tick)
        super.onPause()
    }

    @Deprecated("Suficiente para uma tela so")
    override fun onBackPressed() {
        if (options) showOptions(false) else finish()
    }

    private fun showOptions(on: Boolean) {
        options = on
        render()
        scroll.scrollTo(0, 0)
    }

    private fun change(v: Config) {
        cfg = v
        Store.save(this, v)
        render()
    }

    private fun render() {
        root.removeAllViews()
        clockView = null
        statusView = null
        wasPaused = cfg.paused(System.currentTimeMillis())
        if (options) renderOptions() else renderHome()
    }

    // --- tela principal ---

    private fun renderHome() {
        val clock = text("", 76f, ink).apply {
            typeface = Typeface.create("sans-serif-light", Typeface.NORMAL)
            gravity = Gravity.CENTER
        }
        val status = text("", 17f, if (cfg.enabled) amber else soft).apply { gravity = Gravity.CENTER }
        clockView = clock
        statusView = status
        root.addView(clock)
        root.addView(status)
        updateStatus()

        card(24) { box ->
            box.addView(switchRow("Falar a hora", cfg.enabled) { change(cfg.copy(enabled = it, pauseUntil = 0L)) })
        }

        card(12) { box ->
            box.addView(row("Começa", clockMin(cfg.startMin)) {
                pickTime("Começar a avisar às", cfg.startMin) { change(cfg.copy(startMin = it)) }
            })
            divider(box)
            box.addView(row("Termina", clockMin(cfg.endMin)) {
                pickTime("Parar de avisar às", cfg.endMin) { change(cfg.copy(endMin = it)) }
            })
            divider(box)
            box.addView(row("Repete a cada", longDuration(cfg.interval)) { pickInterval() })
            divider(box)
            val sleep = if (cfg.sleepOn) "${clockMin(cfg.sleepStart)} às ${clockMin(cfg.sleepEnd)}" else "Desligado"
            box.addView(row("Sono", sleep, cfg.sleepOn) { editSleep() })

            box.addView(TimelineView(this, cfg), LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(64)
            ).apply { topMargin = dp(8) })
            box.addView(text(summary(), 14f, soft).apply {
                gravity = Gravity.CENTER
                setPadding(0, dp(2), 0, dp(14))
            })
        }

        if (cfg.enabled && !batteryFree()) {
            root.addView(text("A economia de bateria pode bloquear os avisos. Toque para liberar.", 15f, amber).apply {
                gravity = Gravity.CENTER
                setPadding(dp(12), dp(14), dp(12), dp(14))
                setOnClickListener { freeBattery() }
            }, spaced(8))
        }

        val test = button("Testar") { SpeakService.start(this, true) }
        val buttons = when {
            !cfg.enabled -> listOf(test)
            wasPaused -> listOf(button("Voltar agora") { change(cfg.copy(pauseUntil = 0L)) }, test)
            else -> listOf(button("Pausar") { pickPause() }, test)
        }
        root.addView(LinearLayout(this).apply {
            buttons.forEachIndexed { i, b ->
                addView(b, LinearLayout.LayoutParams(0, dp(54), 1f).apply { if (i > 0) leftMargin = dp(12) })
            }
        }, spaced(12))

        root.addView(text("Som, dias e bateria", 16f, ink).apply {
            gravity = Gravity.CENTER
            minHeight = dp(52)
            setOnClickListener { showOptions(true) }
        }, spaced(6))
    }

    private fun summary(): String {
        val n = alertsAwake(cfg)
        return when {
            n == 0 -> "O sono cobre todos os avisos"
            n == 1 -> "Fala a hora 1 vez por período"
            else -> "Fala a hora $n vezes por período"
        }
    }

    private fun updateStatus() {
        val clock = clockView ?: return
        val status = statusView ?: return
        val time = LocalTime.now()
        val now = System.currentTimeMillis()
        val next = nextMillis(now, ZoneId.systemDefault(), cfg)
        clock.text = time.format(HHMM)
        status.text = when {
            !cfg.enabled -> "Desligado"
            next == null -> if (cfg.days == 0) "Escolha pelo menos um dia" else "O sono cobre todos os avisos"
            cfg.paused(now) -> "Pausado até ${clock(cfg.pauseUntil)}. Próximo aviso: ${describe(next)}"
            asleep(cfg, time.hour * 60 + time.minute) -> "Em sono. Próximo aviso: ${describe(next)}"
            else -> "Próximo aviso: ${describe(next)}"
        }
    }

    private fun describe(ms: Long): String {
        val day = Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()).toLocalDate()
        val today = LocalDate.now()
        return when (day) {
            today -> clock(ms)
            today.plusDays(1) -> "amanhã, ${clock(ms)}"
            else -> "${day.format(DateTimeFormatter.ofPattern("dd/MM"))}, ${clock(ms)}"
        }
    }

    // --- som, dias e bateria ---

    private fun renderOptions() {
        root.addView(text("‹  Voltar", 17f, amber).apply {
            minHeight = dp(48)
            gravity = Gravity.CENTER_VERTICAL
            setOnClickListener { showOptions(false) }
        })
        root.addView(text("Som, dias e bateria", 26f, ink), spaced(4))

        card(16) { box ->
            val modes = listOf("Bipe e voz", "Só bipe", "Só voz")
            box.addView(row("O que tocar", modes[cfg.mode.ordinal]) {
                choose("O que tocar", modes, cfg.mode.ordinal) { change(cfg.copy(mode = Mode.entries[it])) }
            })
            divider(box)
            box.addView(row("Bipe", Beep.NAMES[cfg.beep]) {
                choose("Tipo de bipe", Beep.NAMES, cfg.beep) { change(cfg.copy(beep = it)) }
            })
            divider(box)
            box.addView(switchRow("Vibrar junto", cfg.vibrate, 17f) { change(cfg.copy(vibrate = it)) })
            divider(box)
            val playing = listOf("Fala baixinho", "Só bipe", "Fica mudo")
            box.addView(row("Com som tocando", playing[cfg.whenPlaying.ordinal]) {
                choose("Se já tiver som tocando", playing, cfg.whenPlaying.ordinal) {
                    change(cfg.copy(whenPlaying = WhenPlaying.entries[it]))
                }
            })
            divider(box)
            volume(box, "Volume do bipe", cfg.beepVolume) { change(cfg.copy(beepVolume = it)) }
            volume(box, "Volume da voz", cfg.voiceVolume) { change(cfg.copy(voiceVolume = it)) }
            box.addView(text("Também depende do volume de alarme do celular ou, no fone, do volume de mídia.", 14f, soft)
                .apply { setPadding(0, dp(8), 0, dp(16)) })
        }

        card(12) { box -> box.addView(row("Dias", daysLabel()) { pickDays() }) }

        card(12) { box ->
            val free = batteryFree()
            box.addView(row("Bateria", if (free) "Liberada" else "Liberar") { if (!free) freeBattery() })
            divider(box)
            box.addView(row("Início automático", "Abrir ajustes") {
                open(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
            })
            box.addView(text("No Xiaomi, ligue o Início automático para os avisos funcionarem com a tela apagada.", 14f, soft)
                .apply { setPadding(0, 0, 0, dp(16)) })
        }
        root.addView(button("Testar") { SpeakService.start(this, true) }, spaced(12))
    }

    private fun volume(box: LinearLayout, label: String, value: Int, ok: (Int) -> Unit) {
        box.addView(text(label, 17f, ink).apply { setPadding(0, dp(16), 0, dp(8)) })
        box.addView(SeekBar(this).apply {
            max = 100
            progress = value
            contentDescription = label
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(s: SeekBar, p: Int, fromUser: Boolean) {}
                override fun onStartTrackingTouch(s: SeekBar) {}
                override fun onStopTrackingTouch(s: SeekBar) = ok(s.progress.coerceAtLeast(5))
            })
        })
    }

    private fun daysLabel(): String = when (cfg.days) {
        0b1111111 -> "Todos"
        0b0011111 -> "Seg a sex"
        0b1100000 -> "Fim de semana"
        0 -> "Nenhum"
        else -> listOf("seg", "ter", "qua", "qui", "sex", "sáb", "dom")
            .filterIndexed { i, _ -> cfg.days and (1 shl i) != 0 }.joinToString(", ")
    }

    // --- escolhas ---

    private fun pickInterval() {
        val fixed = listOf(15, 30, 60, 120)
        choose("Repetir a cada", fixed.map { longDuration(it) } + "Outro", fixed.indexOf(cfg.interval).let { if (it < 0) 4 else it }) {
            if (it < 4) change(cfg.copy(interval = fixed[it]))
            else askMinutes("Intervalo em minutos", MIN_INTERVAL, MAX_INTERVAL) { m -> change(cfg.copy(interval = m)) }
        }
    }

    private fun editSleep() {
        if (!cfg.sleepOn) return pickSleep()
        AlertDialog.Builder(this).setTitle("Sono")
            .setItems(arrayOf("Mudar horário", "Desligar o sono")) { _, i ->
                if (i == 0) pickSleep() else change(cfg.copy(sleepOn = false))
            }.show()
    }

    /** Pergunta a hora de parar e, em seguida, a de voltar. */
    private fun pickSleep() = pickTime("Dormir às", cfg.sleepStart) { from ->
        pickTime("Voltar a avisar às", cfg.sleepEnd) { to ->
            if (from == to) toast("Escolha dois horários diferentes")
            else change(cfg.copy(sleepOn = true, sleepStart = from, sleepEnd = to))
        }
    }

    private fun pickPause() {
        val fixed = listOf(30, 60, 120, 480)
        AlertDialog.Builder(this).setTitle("Pausar por")
            .setItems((fixed.map { longDuration(it) } + "Outro tempo").toTypedArray()) { _, i ->
                if (i < 4) pauseFor(fixed[i]) else askMinutes("Pausar por quantos minutos?", 1, 7 * 1440) { pauseFor(it) }
            }.show()
    }

    private fun pauseFor(minutes: Int) =
        change(cfg.copy(pauseUntil = System.currentTimeMillis() + minutes * 60_000L, lastPause = minutes))

    private fun pickDays() {
        val names = arrayOf("Segunda", "Terça", "Quarta", "Quinta", "Sexta", "Sábado", "Domingo")
        var days = cfg.days
        AlertDialog.Builder(this).setTitle("Dias em que começa")
            .setMultiChoiceItems(names, BooleanArray(7) { days and (1 shl it) != 0 }) { _, i, on ->
                days = if (on) days or (1 shl i) else days and (1 shl i).inv()
            }
            .setPositiveButton("OK") { _, _ -> change(cfg.copy(days = days)) }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    private fun choose(title: String, items: List<String>, current: Int, ok: (Int) -> Unit) {
        AlertDialog.Builder(this).setTitle(title)
            .setSingleChoiceItems(items.toTypedArray(), current) { d, i ->
                d.dismiss()
                ok(i)
            }.show()
    }

    private fun pickTime(title: String, cur: Int, ok: (Int) -> Unit) {
        val d = TimePickerDialog(this, { _, h, m -> ok(h * 60 + m) }, cur / 60, cur % 60, true)
        d.setTitle(title)
        d.show()
    }

    private fun askMinutes(title: String, min: Int, max: Int, ok: (Int) -> Unit) {
        val input = EditText(this).apply {
            inputType = InputType.TYPE_CLASS_NUMBER
            hint = "$min a $max"
        }
        AlertDialog.Builder(this).setTitle(title).setView(input)
            .setPositiveButton("OK") { _, _ ->
                val n = input.text.toString().toIntOrNull()
                if (n != null && n in min..max) ok(n) else toast("Use um número de $min a $max")
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    private fun batteryFree() =
        getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(packageName)

    private fun freeBattery() =
        open(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName")))

    private fun open(i: Intent) {
        try {
            startActivity(i)
        } catch (e: RuntimeException) {
            toast("Abra pelos ajustes do celular")
        }
    }

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_LONG).show()

    // --- pecas da tela ---

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun shape(color: Int, r: Int) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(r).toFloat()
    }

    private fun spaced(top: Int) = LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
    ).apply { topMargin = dp(top) }

    private fun text(s: String, size: Float, color: Int) = TextView(this).apply {
        text = s
        textSize = size
        setTextColor(color)
    }

    private fun card(top: Int, fill: (LinearLayout) -> Unit) {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = shape(card, 20)
            setPadding(dp(18), 0, dp(18), 0)
        }
        fill(box)
        root.addView(box, spaced(top))
    }

    private fun divider(box: LinearLayout) = box.addView(
        View(this).apply { background = shape(line, 0) },
        LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1))
    )

    /** Nome a esquerda, valor atual a direita; tocar abre a escolha. */
    private fun row(label: String, value: String, strong: Boolean = true, click: () -> Unit) = LinearLayout(this).apply {
        gravity = Gravity.CENTER_VERTICAL
        minimumHeight = dp(58)
        addView(text(label, 17f, ink))
        addView(text(value, 17f, if (strong) amber else soft).apply {
            gravity = Gravity.END
            setPadding(dp(16), 0, 0, 0)
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        setOnClickListener { click() }
    }

    private fun switchRow(label: String, on: Boolean, size: Float = 19f, change: (Boolean) -> Unit) = Switch(this).apply {
        text = label
        textSize = size
        setTextColor(ink)
        minHeight = dp(58)
        isChecked = on
        setOnCheckedChangeListener { _, v -> change(v) }
    }

    private fun button(label: String, click: () -> Unit) = text(label, 17f, ink).apply {
        gravity = Gravity.CENTER
        minHeight = dp(54)
        background = shape(line, 27)
        setOnClickListener { click() }
    }
}
