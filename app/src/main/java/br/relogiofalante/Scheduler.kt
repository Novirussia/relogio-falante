package br.relogiofalante

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import java.time.LocalTime
import java.time.ZoneId

object Scheduler {
    const val EXTRA_AT = "at"

    fun next(c: Context): Long? =
        nextMillis(System.currentTimeMillis(), ZoneId.systemDefault(), Store.load(c))

    /** Mantem sempre um unico alarme marcado: o do proximo aviso. */
    fun reschedule(c: Context) {
        val am = c.getSystemService(AlarmManager::class.java)
        val at = next(c)
        val intent = Intent(c, AlarmReceiver::class.java).putExtra(EXTRA_AT, at ?: 0L)
        val pi = PendingIntent.getBroadcast(
            c, 1, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        am.cancel(pi)
        if (at == null) return
        if (Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms()) {
            am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
        } else {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
        }
    }
}

class AlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val at = intent.getLongExtra(Scheduler.EXTRA_AT, 0L)
        StepService.ensure(context)
        val now = System.currentTimeMillis()
        val cfg = Store.load(context)
        Scheduler.reschedule(context)
        // Se o sistema atrasou demais, melhor pular do que falar fora de hora.
        if (!cfg.enabled || cfg.paused(now) || now - at > 10 * 60_000L) return
        val t = LocalTime.now()
        if (asleep(cfg, t.hour * 60 + t.minute)) return
        try {
            SpeakService.start(context, false)
        } catch (e: RuntimeException) {
            Log.w("RelogioFalante", "Sistema bloqueou o aviso", e)
        }
    }
}

/** Celular reiniciou, app atualizou ou o relogio/fuso mudou: agenda de novo. */
class SystemReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        Scheduler.reschedule(context)
        StepService.ensure(context)
    }
}
