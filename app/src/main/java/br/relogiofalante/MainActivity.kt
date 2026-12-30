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

@SuppressLint("SetTextI18n")
class MainActivity : Activity() {
    private val ink = Color.parseColor("#F2EDE4")
    private val soft = Color.parseColor("#9AA5B8")
    private val card = Color.parseColor("#19212F")
    private val chip = Color.parseColor("#263145")
    private val amber = Color.parseColor("#FFB454")
    private val dark = Color.parseColor("#0E1420")

    private val main = Handler(Looper.getMainLooper())
    private lateinit var cfg: Config
    private lateinit var root: LinearLayout
    private lateinit var clockView: TextView
    private lateinit var statusView: TextView
    private var wasPaused = false
    private var more = false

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
            setPadding(dp(20), dp(28), dp(20), dp(36))
        }
        setContentView(ScrollView(this).apply { addView(root) })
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

    private fun change(v: Config) {
        cfg = v
        Store.save(this, v)
        render()
    }

    private fun updateStatus() {
        clockView.text = LocalTime.now().format(HHMM)
        val now = System.currentTimeMillis()
        val next = nextMillis(now, ZoneId.systemDefault(), cfg)
        statusView.text = when {
            !cfg.enabled -> "Desligado"
            next == null -> if (cfg.days == 0) "Escolha pelo menos um dia" else "O sono cobre todos os avisos"
            cfg.paused(now) -> "Em sono. Volta às ${clock(cfg.pauseUntil)}\nPróximo aviso: ${describe(next)}"
            asleep(cfg, LocalTime.now().let { it.hour * 60 + it.minute }) ->
                "Em sono até ${clockMin(cfg.sleepEnd)}\nPróximo aviso: ${describe(next)}"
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

    private fun render() {
        root.removeAllViews()
        wasPaused = cfg.paused(System.currentTimeMillis())

        clockView = text("", 72f, ink).apply {
            typeface = Typeface.create("sans-serif-light", Typeface.NORMAL)
            gravity = Gravity.CENTER
        }
        statusView = text("", 16f, if (cfg.enabled) amber else soft).apply { gravity = Gravity.CENTER }
        root.addView(clockView)
        root.addView(statusView)
        updateStatus()

        root.addView(button(if (cfg.enabled) "Desligar" else "Ligar", !cfg.enabled) {
            change(cfg.copy(enabled = !cfg.enabled, pauseUntil = 0L))
        }, spaced(20))

        section("Horário") { box ->
            box.addView(row(
                chip("Das ${clockMin(cfg.startMin)}", false) { pickTime(cfg.startMin) { change(cfg.copy(startMin = it)) } },
                chip("Às ${clockMin(cfg.endMin)}", false) { pickTime(cfg.endMin) { change(cfg.copy(endMin = it)) } },
            ))
            val n = alertsAwake(cfg)
            val whole = if (spanMinutes(cfg) == 0) "O dia inteiro. " else ""
            box.addView(text("$whole$n ${if (n == 1) "aviso" else "avisos"} por período, contados a partir das ${clockMin(cfg.startMin)}.", 13f, soft), spaced(10))
        }

        section("Avisar a cada") { box ->
            val fixed = listOf(15, 30, 60, 120)
            val chips = fixed.map { m -> chip(duration(m), cfg.interval == m) { change(cfg.copy(interval = m)) } }
            box.addView(row(*chips.toTypedArray()))
            val custom = cfg.interval !in fixed
            box.addView(row(chip(if (custom) "Outro: ${duration(cfg.interval)}" else "Outro intervalo", custom) {
                askMinutes("Intervalo em minutos", MIN_INTERVAL, MAX_INTERVAL) { change(cfg.copy(interval = it)) }
            }), spaced(8))
        }

        section("Sono todo dia") { box ->
            box.addView(row(
                chip("Desligado", !cfg.sleepOn) { change(cfg.copy(sleepOn = false)) },
                chip("Ligado", cfg.sleepOn) { change(cfg.copy(sleepOn = true)) },
            ))
            if (cfg.sleepOn) {
                box.addView(row(
                    chip("Para às ${clockMin(cfg.sleepStart)}", false) { pickTime(cfg.sleepStart) { change(cfg.copy(sleepStart = it)) } },
                    chip("Volta às ${clockMin(cfg.sleepEnd)}", false) { pickTime(cfg.sleepEnd) { change(cfg.copy(sleepEnd = it)) } },
                ), spaced(8))
                box.addView(text(
                    if (cfg.sleepStart == cfg.sleepEnd) "Escolha horários diferentes para o sono funcionar."
                    else "Silêncio das ${clockMin(cfg.sleepStart)} até as ${clockMin(cfg.sleepEnd)}. Às ${clockMin(cfg.sleepEnd)} ele já pode avisar.",
                    13f, soft
                ), spaced(10))
            } else {
                box.addView(text("Ligue para escolher a hora de parar e a de voltar.", 13f, soft), spaced(10))
            }
        }

        if (cfg.enabled) section("Pausar só agora") { box ->
            if (wasPaused) {
                box.addView(text("Pausado até ${clock(cfg.pauseUntil)}. Depois volta sozinho.", 15f, ink))
                box.addView(button("Voltar agora", false) { change(cfg.copy(pauseUntil = 0L)) }, spaced(12))
            } else {
                val opts = listOf(30, 60, 120, 480).map { m -> chip(duration(m), false) { sleepFor(m) } }
                box.addView(row(*opts.toTypedArray()))
                box.addView(row(chip("Outro tempo", false) {
                    askMinutes("Pausar por quantos minutos?", 1, 7 * 1440) { sleepFor(it) }
                }), spaced(8))
            }
        }

        root.addView(button("Testar agora", false) { SpeakService.start(this, true) }, spaced(16))
        root.addView(button(if (more) "Menos opções" else "Mais opções", false) {
            more = !more
            render()
        }, spaced(8))
        if (more) moreOptions()
    }

    private fun moreOptions() {
        section("Dias em que o período começa") { box ->
            val names = listOf("S", "T", "Q", "Q", "S", "S", "D")
            val full = listOf("Segunda", "Terça", "Quarta", "Quinta", "Sexta", "Sábado", "Domingo")
            val chips = names.mapIndexed { i, s ->
                chip(s, cfg.days and (1 shl i) != 0) { change(cfg.copy(days = cfg.days xor (1 shl i))) }
                    .apply { contentDescription = full[i] }
            }
            box.addView(row(*chips.toTypedArray()))
        }
        section("O que tocar") { box ->
            box.addView(row(
                chip("Bipe e voz", cfg.mode == Mode.BOTH) { change(cfg.copy(mode = Mode.BOTH)) },
                chip("Só bipe", cfg.mode == Mode.BEEP) { change(cfg.copy(mode = Mode.BEEP)) },
                chip("Só voz", cfg.mode == Mode.VOICE) { change(cfg.copy(mode = Mode.VOICE)) },
            ))
        }
        section("Se já tiver som tocando") { box ->
            box.addView(row(
                chip("Baixinho", cfg.whenPlaying == WhenPlaying.LOW) { change(cfg.copy(whenPlaying = WhenPlaying.LOW)) },
                chip("Só bipe", cfg.whenPlaying == WhenPlaying.BEEP) { change(cfg.copy(whenPlaying = WhenPlaying.BEEP)) },
                chip("Mudo", cfg.whenPlaying == WhenPlaying.MUTE) { change(cfg.copy(whenPlaying = WhenPlaying.MUTE)) },
            ))
        }
        section("Tipo de bipe") { box ->
            val chips = Beep.NAMES.mapIndexed { i, s -> chip(s, cfg.beep == i) { change(cfg.copy(beep = i)) } }
            box.addView(row(*chips.toTypedArray()))
        }
        section("Volume") { box ->
            box.addView(SeekBar(this).apply {
                max = 100
                progress = cfg.volume
                contentDescription = "Volume do aviso"
                setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(s: SeekBar, p: Int, fromUser: Boolean) {}
                    override fun onStartTrackingTouch(s: SeekBar) {}
                    override fun onStopTrackingTouch(s: SeekBar) { change(cfg.copy(volume = s.progress.coerceAtLeast(5))) }
                })
            })
            box.addView(text("Soma com o volume de alarme do celular (ou de mídia, no fone).", 13f, soft), spaced(8))
        }
        section("Para não falhar com a tela apagada") { box ->
            val free = getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(packageName)
            box.addView(text(
                if (free) "Economia de bateria: liberado." else "Economia de bateria: ainda pode bloquear os avisos.",
                14f, if (free) ink else amber
            ))
            if (!free) box.addView(button("Liberar bateria", false) {
                open(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName")))
            }, spaced(10))
            box.addView(text("Em Xiaomi, abra os ajustes do app e ligue também \"Início automático\".", 13f, soft), spaced(10))
            box.addView(button("Ajustes do app", false) {
                open(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
            }, spaced(10))
        }
    }

    private fun open(i: Intent) {
        try {
            startActivity(i)
        } catch (e: RuntimeException) {
            Toast.makeText(this, "Abra pelos ajustes do celular", Toast.LENGTH_LONG).show()
        }
    }

    private fun sleepFor(minutes: Int) =
        change(cfg.copy(pauseUntil = System.currentTimeMillis() + minutes * 60_000L, lastPause = minutes))

    private fun pickTime(cur: Int, ok: (Int) -> Unit) {
        TimePickerDialog(this, { _, h, m -> ok(h * 60 + m) }, cur / 60, cur % 60, true).show()
    }

    private fun askMinutes(title: String, min: Int, max: Int, ok: (Int) -> Unit) {
        val input = EditText(this).apply {
            inputType = InputType.TYPE_CLASS_NUMBER
            hint = "$min a $max"
        }
        AlertDialog.Builder(this).setTitle(title).setView(input)
            .setPositiveButton("OK") { _, _ ->
                val n = input.text.toString().toIntOrNull()
                if (n != null && n in min..max) ok(n)
                else Toast.makeText(this, "Use um número de $min a $max", Toast.LENGTH_LONG).show()
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }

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

    private fun section(title: String, fill: (LinearLayout) -> Unit) {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = shape(card, 18)
            setPadding(dp(16), dp(14), dp(16), dp(16))
        }
        box.addView(text(title, 15f, soft).apply { setPadding(0, 0, 0, dp(10)) })
        fill(box)
        root.addView(box, spaced(14))
    }

    private fun chip(label: String, on: Boolean, click: () -> Unit) = text(label, 15f, if (on) dark else ink).apply {
        gravity = Gravity.CENTER
        minHeight = dp(48)
        background = shape(if (on) amber else chip, 12)
        isSelected = on
        isClickable = true
        setOnClickListener { click() }
    }

    private fun button(label: String, strong: Boolean, click: () -> Unit) = chip(label, strong, click).apply {
        textSize = 17f
        minHeight = dp(54)
        isSelected = false
    }

    private fun row(vararg views: View) = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        views.forEachIndexed { i, v ->
            addView(v, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f).apply {
                if (i > 0) leftMargin = dp(8)
            })
        }
    }
}
