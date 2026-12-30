package br.relogiofalante

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.app.AlertDialog
import android.app.TimePickerDialog
import android.content.Intent
import android.content.pm.PackageManager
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
import android.widget.FrameLayout
import android.widget.ImageView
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

private enum class Page { HOME, SOUND, DAYS, DAY, STEPS }

private val DAY_NAMES = listOf("Segunda", "Terça", "Quarta", "Quinta", "Sexta", "Sábado", "Domingo")

/** Tela principal enxuta: relogio, liga/desliga, linha do tempo e quatro linhas de ajuste. */
@SuppressLint("SetTextI18n", "UseSwitchCompatOrMaterialCode")
class MainActivity : Activity() {
    private val ink = Color.parseColor("#F7F2E9")
    private val soft = Color.parseColor("#AEB8CA")
    private val card = Color.parseColor("#1A2333")
    private val line = Color.parseColor("#2C384E")
    private val dark = Color.parseColor("#0E1420")
    private val amber = Color.parseColor("#FFB454")

    private val main = Handler(Looper.getMainLooper())
    private lateinit var cfg: Config
    private lateinit var scroll: ScrollView
    private lateinit var root: LinearLayout
    private lateinit var feet: ImageView
    private lateinit var steps: StepStore
    private var ring: RingView? = null
    private var walkText: TextView? = null
    private var clockView: TextView? = null
    private var statusView: TextView? = null
    private var wasPaused = false
    private var page = Page.HOME
    private var day = 0

    private val tick = object : Runnable {
        override fun run() {
            if (cfg.paused(System.currentTimeMillis()) != wasPaused) render() else updateStatus()
            updateSteps()
            main.postDelayed(this, 1000L)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(24), dp(20), dp(104))
        }
        scroll = ScrollView(this).apply { addView(root) }
        steps = StepStore(this)
        feet = ImageView(this).apply {
            setImageResource(R.drawable.ic_feet)
            setColorFilter(dark)
            background = shape(amber, 30)
            elevation = dp(6).toFloat()
            scaleType = ImageView.ScaleType.CENTER
            contentDescription = "Contador de passos"
            setOnClickListener { go(Page.STEPS) }
        }
        setContentView(FrameLayout(this).apply {
            addView(scroll)
            addView(feet, FrameLayout.LayoutParams(dp(60), dp(60), Gravity.BOTTOM or Gravity.END).apply {
                rightMargin = dp(20)
                bottomMargin = dp(20)
            })
        })
    }

    override fun onResume() {
        super.onResume()
        cfg = Store.load(this)
        Scheduler.reschedule(this)
        StepService.ensure(this)
        render()
        main.postDelayed(tick, 1000L)
    }

    override fun onPause() {
        main.removeCallbacks(tick)
        StepService.setLive(false)
        super.onPause()
    }

    @Deprecated("Suficiente para uma tela so")
    override fun onBackPressed() {
        when (page) {
            Page.HOME -> finish()
            Page.DAY -> go(Page.DAYS)
            else -> go(Page.HOME)
        }
    }

    private fun go(to: Page) {
        page = to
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
        ring = null
        walkText = null
        feet.visibility = if (page == Page.HOME) View.VISIBLE else View.GONE
        StepService.setLive(page == Page.STEPS)
        wasPaused = cfg.paused(System.currentTimeMillis())
        when (page) {
            Page.HOME -> renderHome()
            Page.SOUND -> renderSound()
            Page.DAYS -> renderDays()
            Page.DAY -> renderDay()
            Page.STEPS -> renderSteps()
        }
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
            ruleRows(box, cfg.base) { change(cfg.copy(base = it)) }
            divider(box)
            sleepRows(box)
            timeline(box, cfg.base)
        }

        card(12) { box -> box.addView(row("Dias da semana", daysLabel(), cfg.custom.isNotEmpty() || cfg.days != 0b1111111) { go(Page.DAYS) }) }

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

        root.addView(text("Som e bateria", 16f, ink).apply {
            gravity = Gravity.CENTER
            minHeight = dp(52)
            setOnClickListener { go(Page.SOUND) }
        }, spaced(6))
    }

    /** 24 horas, comeca, termina e intervalo: iguais no padrao e em cada dia. */
    private fun ruleRows(box: LinearLayout, r: Rule, ok: (Rule) -> Unit) {
        box.addView(switchRow("24 horas", r.allDay, 17f) { ok(r.copy(allDay = it)) })
        divider(box)
        if (!r.allDay) {
            box.addView(row("Primeiro aviso", clockMin(r.startMin)) {
                pickTime("Primeiro aviso às", r.startMin) { ok(r.copy(startMin = it)) }
            })
            divider(box)
            box.addView(row("Último aviso", clockMin(r.endMin)) {
                pickTime("Último aviso às", r.endMin) { ok(r.copy(endMin = it)) }
            })
            divider(box)
        }
        box.addView(row("Repete a cada", longDuration(r.interval)) { pickInterval(r.interval) { ok(r.copy(interval = it)) } })
    }

    private fun sleepRows(box: LinearLayout) {
        if (cfg.sleeps.isEmpty()) {
            box.addView(row("Sono", "Desligado", false) { pickSleep(null) })
            return
        }
        cfg.sleeps.forEachIndexed { i, s ->
            val label = if (cfg.sleeps.size == 1) "Sono" else "Sono ${i + 1}"
            box.addView(row(label, "${clockMin(s.start)} às ${clockMin(s.end)}") { editSleep(i) })
        }
        if (cfg.sleeps.size < 5) box.addView(text("+  Adicionar outro sono", 16f, amber).apply {
            gravity = Gravity.CENTER_VERTICAL
            minHeight = dp(48)
            setOnClickListener { pickSleep(null) }
        })
    }

    private fun timeline(
        box: LinearLayout, r: Rule, alerts: List<Int> = alertMinutes(r), highlight: IntRange? = null
    ) {
        box.addView(TimelineView(this, cfg, r, alerts, highlight), LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, dp(64)
        ).apply { topMargin = dp(8) })
        val n = alerts.count { !asleep(cfg, it) }
        val label = when (n) {
            0 -> "O sono cobre todos os avisos"
            1 -> "Fala a hora 1 vez por dia"
            else -> "Fala a hora $n vezes por dia"
        }
        box.addView(text(label, 14f, soft).apply {
            gravity = Gravity.CENTER
            setPadding(0, dp(2), 0, dp(14))
        })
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
            next == null -> if (cfg.days == 0) "Todos os dias estão desligados" else "O sono cobre todos os avisos"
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

    private fun title(name: String, back: Page) {
        root.addView(text("‹  Voltar", 17f, amber).apply {
            minHeight = dp(48)
            gravity = Gravity.CENTER_VERTICAL
            setOnClickListener { go(back) }
        })
        root.addView(text(name, 26f, ink), spaced(4))
    }

    // --- dias da semana ---

    private fun renderDays() {
        title("Dias da semana", Page.HOME)
        root.addView(text("Todos seguem o horário padrão. Toque em um dia para mudar só ele.", 15f, soft), spaced(8))
        card(16) { box ->
            DAY_NAMES.forEachIndexed { i, name ->
                if (i > 0) divider(box)
                box.addView(row(name, dayValue(i), !cfg.dayOn(i) || i in cfg.custom) {
                    day = i
                    go(Page.DAY)
                })
            }
        }
    }

    private fun dayValue(i: Int): String {
        val r = cfg.custom[i]
        return when {
            !cfg.dayOn(i) -> "Desligado"
            r == null -> "Padrão"
            r.add -> "Normal + ${clockMin(r.startMin)} às ${clockMin(r.endMin)}"
            r.allDay -> "24 horas, ${duration(r.interval)}"
            else -> "${clockMin(r.startMin)} às ${clockMin(r.endMin)}, ${duration(r.interval)}"
        }
    }

    private fun renderDay() {
        title(DAY_NAMES[day], Page.DAYS)
        val own = cfg.custom[day]
        val state = if (!cfg.dayOn(day)) 3 else if (own == null) 0 else if (own.add) 1 else 2
        val states = listOf("Igual ao padrão", "Normal + personalizado", "Só personalizado", "Desligado")
        card(16) { box ->
            box.addView(row("Neste dia", states[state]) {
                choose(DAY_NAMES[day], states, state) {
                    val on = cfg.days or (1 shl day)
                    val r = own ?: Rule(startMin = 22 * 60, endMin = 23 * 60, interval = 30)
                    change(when (it) {
                        0 -> cfg.copy(days = on, custom = cfg.custom - day)
                        1 -> cfg.copy(days = on, custom = cfg.custom + (day to r.copy(allDay = false, add = true)))
                        2 -> cfg.copy(days = on, custom = cfg.custom + (day to r.copy(add = false)))
                        else -> cfg.copy(days = cfg.days and (1 shl day).inv())
                    })
                }
            })
        }
        if (own == null || state == 3) return
        val save = { r: Rule -> change(cfg.copy(custom = cfg.custom + (day to r))) }
        val night = !own.allDay && own.endMin < own.startMin
        if (own.add) {
            card(12) { box ->
                box.addView(row("Muda às", clockMin(own.startMin)) {
                    pickTime("Mudar às", own.startMin) { save(own.copy(startMin = it)) }
                })
                divider(box)
                box.addView(row("Até", clockMin(own.endMin)) {
                    pickTime("Personalizado até", own.endMin) { save(own.copy(endMin = it)) }
                })
                divider(box)
                box.addView(row("Nesse horário, repete a cada", duration(own.interval)) {
                    pickInterval(own.interval) { save(own.copy(interval = it)) }
                })
                val last = if (night || own.startMin == own.endMin) 1439 else own.endMin
                timeline(box, Rule(allDay = true), dayAlerts(cfg, day), own.startMin..last)
            }
            root.addView(text(
                "Das ${clockMin(own.startMin)} às ${clockMin(own.endMin)}${if (night) " do dia seguinte" else ""}, " +
                    "fala a cada ${longDuration(own.interval)}. Fora disso, segue o horário padrão. O sono continua valendo.",
                14f, soft
            ), spaced(12))
        } else {
            card(12) { box ->
                ruleRows(box, own, save)
                timeline(box, own)
            }
            val note = if (night) "Este horário vira a noite e continua na madrugada do dia seguinte. O sono também vale aqui."
            else "Neste dia só vale este horário. O sono também vale aqui."
            root.addView(text(note, 14f, soft), spaced(12))
        }
    }

    // --- som e bateria ---

    private fun renderSound() {
        title("Som e bateria", Page.HOME)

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

    private fun daysLabel(): String {
        val changed = DAY_NAMES.indices.filter { !cfg.dayOn(it) || it in cfg.custom }
        return when (changed.size) {
            0 -> "Todos iguais"
            1 -> "${DAY_NAMES[changed[0]]} diferente"
            else -> "${changed.size} diferentes"
        }
    }

    // --- passos ---

    private fun renderSteps() {
        title("Passos", Page.HOME)
        if (StepService.sensor(this) == null) {
            root.addView(text("Este celular não tem o sensor de passos.", 16f, soft), spaced(12))
            return
        }
        val ready = steps.profile != null
        if (steps.enabled && !steps.allowed()) {
            root.addView(text("Falta a permissão de Atividade física. Toque para liberar.", 15f, amber).apply {
                setPadding(0, dp(12), 0, dp(12))
                setOnClickListener { askSteps() }
            }, spaced(8))
        }
        if (steps.enabled && !batteryFree()) {
            root.addView(text("A economia de bateria pode parar a contagem em segundo plano. Toque para liberar.", 15f, amber).apply {
                setPadding(0, dp(12), 0, dp(12))
                setOnClickListener { freeBattery() }
            }, spaced(8))
        }
        if (steps.enabled && ready) showWalk()
        else root.addView(text("Informe seus dados para calcular as calorias. Eles ficam só neste celular.", 15f, soft), spaced(8))

        card(16) { box ->
            box.addView(row("Peso", if (steps.kg > 0) "${number(steps.kg)} kg" else "Informar") {
                askNumber("Peso em kg", 20.0, 300.0) { steps.kg = it; render() }
            })
            divider(box)
            box.addView(row("Altura", if (steps.cm > 0) "${steps.cm} cm" else "Informar") {
                askNumber("Altura em centímetros", 100.0, 230.0) { steps.cm = it.toInt(); render() }
            })
            divider(box)
            box.addView(row("Idade", if (steps.age > 0) "${steps.age} anos" else "Informar") {
                askNumber("Idade", 10.0, 110.0) { steps.age = it.toInt(); render() }
            })
        }
        if (!steps.enabled) {
            root.addView(button("Começar a contar") {
                if (ready) askSteps() else toast("Preencha peso, altura e idade")
            }, spaced(12))
            return
        }

        card(12) { box ->
            box.addView(row("Meta diária", "${thousands(steps.goal)} passos") {
                askNumber("Passos por dia", 500.0, 50000.0) { steps.goal = it.toInt(); render() }
            })
            divider(box)
            box.addView(switchRow("Falar passos com a hora", steps.speak, 17f) { steps.speak = it })
            divider(box)
            box.addView(switchRow("Ignorar em carro e bicicleta", steps.skipVehicle, 17f) {
                steps.skipVehicle = it
                if (it) Motion.start(this) else Motion.stop(this)
            })
            divider(box)
            if (steps.calibrationStart >= 0) box.addView(row("Calibrando", "Já dei 100 passos") { endCalibration() })
            else box.addView(row("Calibrar", if (steps.factor == 1.0) "Fazer" else "Ajuste ${percent(steps.factor)}") { startCalibration() })
        }
        root.addView(button("Parar de contar") {
            steps.enabled = false
            StepService.stop(this)
            render()
        }, spaced(12))
        root.addView(text(
            "As calorias são só as gastas andando, sem o gasto do corpo em repouso. Calorias e distância são estimativas. " +
                "O celular precisa estar com você, de preferência no bolso. A contagem segue com o app fechado; " +
                "no Xiaomi, deixe o Início automático ligado.", 14f, soft
        ), spaced(14))
    }

    private fun showWalk() {
        val today = LocalDate.now()
        ring = RingView(this).also {
            root.addView(it, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(230)).apply { topMargin = dp(12) })
        }
        walkText = text("", 16f, ink).apply { gravity = Gravity.CENTER }.also { root.addView(it, spaced(10)) }
        updateSteps()

        card(16) { box ->
            box.addView(text("Hoje, por hora", 15f, soft).apply { setPadding(0, dp(14), 0, dp(8)) })
            chart(box, BarsView(this, steps.day(today).hours, List(24) { if (it % 6 == 0) "$it" else "" }, LocalTime.now().hour))
        }
        card(12) { box ->
            val dates = (13 downTo 0).map { today.minusDays(it.toLong()) }
            val values = dates.map { steps.day(it).steps }
            val run = streak(values.reversed(), steps.goal)
            val label = if (run > 1) "Últimos 14 dias. Meta batida $run dias seguidos" else "Últimos 14 dias"
            box.addView(text(label, 15f, soft).apply { setPadding(0, dp(14), 0, dp(8)) })
            chart(box, BarsView(this, values, dates.map { "${it.dayOfMonth}" }, 13))
        }
    }

    private fun chart(box: LinearLayout, v: View) = box.addView(
        v, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(110)).apply { bottomMargin = dp(14) }
    )

    private fun updateSteps() {
        val view = ring ?: return
        val d = steps.day(LocalDate.now())
        view.show(d.steps.toInt(), steps.goal)
        val main = "${d.kcal.toInt()} kcal   ·   ${number(d.meters / 1000)} km   ·   ${duration((d.seconds / 60).toInt())}"
        val riding = if (steps.inVehicle(System.currentTimeMillis())) "\nEm veículo ou bicicleta: passos não contam" else ""
        val skipped = if (d.ignored > 0) "\n${thousands(d.ignored)} passos falsos ignorados" else ""
        walkText?.text = main + riding + skipped
    }

    private fun number(v: Double) = "%.1f".format(java.util.Locale("pt", "BR"), v)

    private fun percent(f: Double) = "%+.0f%%".format((f - 1) * 100)

    /** Pede a permissao (Android 10 ou mais novo) e liga a contagem. */
    private fun askSteps() {
        if (steps.allowed()) startSteps()
        else requestPermissions(arrayOf(Manifest.permission.ACTIVITY_RECOGNITION), 5)
    }

    private fun startSteps() {
        steps.enabled = true
        StepService.ensure(this)
        render()
    }

    override fun onRequestPermissionsResult(code: Int, names: Array<String>, results: IntArray) {
        super.onRequestPermissionsResult(code, names, results)
        if (code != 5) return
        if (results.firstOrNull() == PackageManager.PERMISSION_GRANTED) startSteps()
        else {
            toast("Em Permissões, libere Atividade física")
            open(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
        }
    }

    private fun startCalibration() {
        AlertDialog.Builder(this).setTitle("Calibrar com 100 passos")
            .setMessage("Fique parado, toque em Começar e coloque o celular onde costuma levar. " +
                "Ande contando exatamente 100 passos, pare, espere 10 segundos e volte aqui.")
            .setPositiveButton("Começar") { _, _ ->
                steps.calibrationStart = steps.rawSum
                render()
            }
            .setNegativeButton("Voltar ao original") { _, _ ->
                steps.factor = 1.0
                render()
            }
            .show()
    }

    private fun endCalibration() {
        val measured = steps.rawSum - steps.calibrationStart
        val f = calibration(100, measured)
        steps.calibrationStart = -1
        if (f != null) {
            steps.factor = f
            toast("O sensor contou $measured. Ajuste salvo: ${percent(f)}")
        } else toast("O sensor contou $measured, muito longe de 100. Tente de novo")
        render()
    }

    private fun askNumber(title: String, min: Double, max: Double, ok: (Double) -> Unit) {
        val input = EditText(this).apply {
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
            hint = "${min.toInt()} a ${max.toInt()}"
        }
        AlertDialog.Builder(this).setTitle(title).setView(input)
            .setPositiveButton("OK") { _, _ ->
                val n = input.text.toString().replace(',', '.').toDoubleOrNull()
                if (n != null && n in min..max) ok(n) else toast("Use um número de ${min.toInt()} a ${max.toInt()}")
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    // --- escolhas ---

    private fun pickInterval(current: Int, ok: (Int) -> Unit) {
        val fixed = listOf(15, 30, 60, 120)
        choose("Repetir a cada", fixed.map { longDuration(it) } + "Outro", fixed.indexOf(current).let { if (it < 0) 4 else it }) {
            if (it < 4) ok(fixed[it]) else askMinutes("Intervalo em minutos", MIN_INTERVAL, MAX_INTERVAL, ok)
        }
    }

    private fun editSleep(i: Int) {
        val s = cfg.sleeps[i]
        AlertDialog.Builder(this).setTitle("Sono das ${clockMin(s.start)} às ${clockMin(s.end)}")
            .setItems(arrayOf("Mudar horário", "Remover")) { _, item ->
                if (item == 0) pickSleep(i) else change(cfg.copy(sleeps = cfg.sleeps - s))
            }.show()
    }

    /** Pergunta a hora de parar e, em seguida, a de voltar. [index] nulo adiciona um novo. */
    private fun pickSleep(index: Int?) {
        val cur = index?.let { cfg.sleeps[it] } ?: if (cfg.sleeps.isEmpty()) Sleep(120, 360) else Sleep(780, 840)
        pickTime("Dormir às", cur.start) { from ->
            pickTime("Voltar a avisar às", cur.end) { to ->
                if (from == to) toast("Escolha dois horários diferentes")
                else {
                    val kept = cfg.sleeps.filterIndexed { i, _ -> i != index }
                    change(cfg.copy(sleeps = (kept + Sleep(from, to)).distinct()))
                }
            }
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
