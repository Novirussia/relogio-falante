package br.relogiofalante

import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.tanh

/** Gera os bipes por codigo: nenhum arquivo de som dentro do app. */
object Beep {
    val NAMES = listOf("Triplo forte", "Relógio", "Sino", "Grave")
    private const val RATE = 44100

    private class Note(val freq: Double, val at: Double, val len: Double, val decay: Double)

    private fun notes(type: Int) = when (type) {
        2 -> listOf(Note(1046.5, 0.0, 1.1, 4.0), Note(1568.0, 0.18, 1.0, 4.5))
        3 -> listOf(Note(440.0, 0.0, 0.28, 3.0), Note(330.0, 0.32, 0.4, 4.0))
        1 -> listOf(Note(2000.0, 0.0, 0.09, 0.0), Note(2000.0, 0.17, 0.09, 0.0))
        // Faixa em que o ouvido e o alto-falante do celular rendem mais.
        else -> List(3) { Note(2900.0, it * 0.27, 0.17, 0.0) }
    }

    fun samples(type: Int): ShortArray {
        val ns = notes(type)
        val mix = DoubleArray(((ns.maxOf { it.at + it.len } + 0.08) * RATE).toInt())
        for (n in ns) {
            val off = (n.at * RATE).toInt()
            val count = (n.len * RATE).toInt()
            for (i in 0 until count) {
                val t = i.toDouble() / RATE
                // Entrada e saida suaves evitam estalos.
                val edge = min(1.0, min(t, n.len - t) / 0.006)
                val tone = sin(2 * PI * n.freq * t)
                // No triplo, a onda quase quadrada carrega mais energia sem estourar.
                val body = if (type == 0) tanh(4 * tone) else tone
                mix[off + i] += body * edge * exp(-n.decay * t)
            }
        }
        val peak = mix.maxOf { kotlin.math.abs(it) }
        return ShortArray(mix.size) { (mix[it] / peak * 0.97 * 32767).toInt().toShort() }
    }

    fun wav(type: Int): ByteArray {
        val s = samples(type)
        val b = ByteBuffer.allocate(44 + s.size * 2).order(ByteOrder.LITTLE_ENDIAN)
        b.put("RIFF".toByteArray()).putInt(36 + s.size * 2).put("WAVEfmt ".toByteArray())
        b.putInt(16).putShort(1).putShort(1).putInt(RATE).putInt(RATE * 2).putShort(2).putShort(16)
        b.put("data".toByteArray()).putInt(s.size * 2)
        s.forEach { b.putShort(it) }
        return b.array()
    }
}
