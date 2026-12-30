package br.relogiofalante

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.view.View

/** Desenha o periodo inteiro: um ponto por aviso e a faixa em que ele dorme. */
@SuppressLint("ViewConstructor")
class TimelineView(
    context: Context,
    private val cfg: Config,
    private val rule: Rule,
    private val alerts: List<Int> = alertMinutes(rule),
    /** Trecho personalizado do dia, em minutos, destacado na linha. */
    private val highlight: IntRange? = null,
) : View(context) {
    private val d = resources.displayMetrics.density
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val on = Color.parseColor(if (cfg.enabled) "#FFB454" else "#AEB8CA")
    private val track = Color.parseColor("#3A4863")
    private val night = Color.parseColor("#3D4699")
    private val dim = Color.parseColor("#6F7E9C")
    private val label = Color.parseColor("#AEB8CA")

    init {
        contentDescription = "Linha do tempo dos avisos"
    }

    override fun onDraw(canvas: Canvas) {
        val span = spanMinutes(rule)
        val left = 10 * d
        val usable = width - 2 * left
        val y = 24 * d
        fun x(offset: Int) = left + usable * offset / span

        paint.color = track
        canvas.drawRoundRect(left, y - d, width - left, y + d, d, d, paint)

        paint.color = night
        for (r in sleepRuns(cfg, rule)) {
            // Termina antes do ponto da volta, para nao encobrir o aviso.
            val end = maxOf(x(r.last) - 9 * d, x(r.first) + 4 * d)
            canvas.drawRoundRect(x(r.first) - 7 * d, y - 11 * d, end, y + 11 * d, 11 * d, 11 * d, paint)
        }

        highlight?.let {
            paint.color = Color.parseColor("#6B4E22")
            canvas.drawRoundRect(x(it.first) - 7 * d, y - 11 * d, x(it.last) + 7 * d, y + 11 * d, 11 * d, 11 * d, paint)
        }

        val count = alerts.size
        val wholeHours = alerts.all { it % 60 == 0 }
        val all = wholeHours && count <= 13
        paint.textSize = 12 * d
        paint.textAlign = Paint.Align.CENTER
        val start = if (rule.allDay) 0 else rule.startMin
        alerts.forEach { min ->
            val off = (min - start + 1440) % 1440
            val quiet = asleep(cfg, min)
            if (!quiet) {
                paint.color = on
                canvas.drawCircle(x(off), y, (if (count <= 17) 5f else if (count <= 40) 3.5f else 2f) * d, paint)
            }
            if (all) {
                paint.color = if (quiet) dim else label
                canvas.drawText("%02d".format(min / 60), x(off), y + 30 * d, paint)
            }
        }
        if (!all) {
            paint.color = label
            paint.textAlign = Paint.Align.LEFT
            canvas.drawText(if (rule.allDay) "00:00" else clockMin(rule.startMin), 0f, y + 30 * d, paint)
            paint.textAlign = Paint.Align.RIGHT
            canvas.drawText(if (rule.allDay) "24:00" else clockMin(rule.endMin), width.toFloat(), y + 30 * d, paint)
        }
    }
}
