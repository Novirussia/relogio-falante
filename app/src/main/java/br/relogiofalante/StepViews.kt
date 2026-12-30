package br.relogiofalante

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.view.View
import kotlin.math.max
import kotlin.math.min

private val INK = Color.parseColor("#F7F2E9")
private val SOFT = Color.parseColor("#AEB8CA")
private val AMBER = Color.parseColor("#FFB454")
private val TRACK = Color.parseColor("#2C384E")
private val INDIGO = Color.parseColor("#5B66C9")

fun thousands(n: Int): String = "%,d".format(java.util.Locale("pt", "BR"), n)

/** Anel de progresso da meta com o total de passos no meio. */
@SuppressLint("ViewConstructor")
class RingView(context: Context) : View(context) {
    private val d = resources.displayMetrics.density
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND }
    private var steps = 0
    private var goal = 1

    fun show(steps: Int, goal: Int) {
        if (steps == this.steps && goal == this.goal) return
        this.steps = steps
        this.goal = max(1, goal)
        contentDescription = "${thousands(steps)} passos hoje, meta de ${thousands(goal)}"
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        val r = min(width, height) / 2f - 10 * d
        val cx = width / 2f
        val cy = height / 2f
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 14 * d
        paint.color = TRACK
        canvas.drawCircle(cx, cy, r, paint)
        if (steps > 0) {
            paint.color = AMBER
            canvas.drawArc(cx - r, cy - r, cx + r, cy + r, -90f, 360f * min(1f, steps.toFloat() / goal), false, paint)
        }
        paint.style = Paint.Style.FILL
        paint.textAlign = Paint.Align.CENTER
        paint.color = INK
        paint.textSize = 50 * d
        canvas.drawText(thousands(steps), cx, cy + 10 * d, paint)
        paint.color = SOFT
        paint.textSize = 15 * d
        canvas.drawText("passos hoje", cx, cy + 36 * d, paint)
        canvas.drawText("meta ${thousands(goal)}", cx, cy - 46 * d, paint)
    }
}

/** Barras simples; [marked] destaca hoje ou a hora atual. */
@SuppressLint("ViewConstructor")
class BarsView(
    context: Context,
    private val values: List<Double>,
    private val labels: List<String>,
    private val marked: Int,
) : View(context) {
    private val d = resources.displayMetrics.density
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

    init {
        contentDescription = "Maior valor: ${thousands((values.maxOrNull() ?: 0.0).toInt())} passos"
    }

    override fun onDraw(canvas: Canvas) {
        val slot = width.toFloat() / values.size
        val bar = min(slot * 0.62f, 18 * d)
        val floor = height - 20 * d
        val top = max(1.0, values.maxOrNull() ?: 1.0)
        paint.textAlign = Paint.Align.CENTER
        paint.textSize = 12 * d
        values.forEachIndexed { i, v ->
            val x = slot * i + slot / 2
            val h = max(3 * d, (floor * (v / top)).toFloat())
            paint.color = if (v < 1) TRACK else if (i == marked) AMBER else INDIGO
            canvas.drawRoundRect(x - bar / 2, floor - h, x + bar / 2, floor, 3 * d, 3 * d, paint)
            paint.color = if (i == marked) INK else SOFT
            canvas.drawText(labels[i], x, height - 4 * d, paint)
        }
    }
}
