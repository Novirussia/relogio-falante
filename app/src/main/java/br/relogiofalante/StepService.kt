package br.relogiofalante

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.util.Log
import com.google.android.gms.location.ActivityRecognition
import com.google.android.gms.location.ActivityTransition
import com.google.android.gms.location.ActivityTransitionRequest
import com.google.android.gms.location.ActivityTransitionResult
import com.google.android.gms.location.DetectedActivity

/** Mantem o contador de passos do aparelho registrado, com leituras em lote para poupar bateria. */
class StepService : Service(), SensorEventListener {

    companion object {
        private var running: StepService? = null
        private var live = false

        fun sensor(c: Context): Sensor? {
            val sm = c.getSystemService(SensorManager::class.java)
            return sm.getDefaultSensor(Sensor.TYPE_STEP_COUNTER, true) ?: sm.getDefaultSensor(Sensor.TYPE_STEP_COUNTER)
        }

        /** Liga (ou religa, se o sistema tiver encerrado) quando a contagem esta ativa. */
        fun ensure(c: Context) {
            val s = StepStore(c)
            if (!s.enabled || !s.allowed() || s.profile == null) return
            StepWatch.schedule(c)
            if (running != null) return
            try {
                c.startForegroundService(Intent(c, StepService::class.java))
            } catch (e: RuntimeException) {
                Log.w("RelogioFalante", "Sistema bloqueou o contador", e)
            }
        }

        fun stop(c: Context) {
            c.stopService(Intent(c, StepService::class.java))
            StepWatch.cancel(c)
            Motion.stop(c)
            StepStore(c).forgetReading()
        }

        /** Com a tela de passos aberta, atualiza na hora; fora dela, em lotes de 1 minuto. */
        fun setLive(on: Boolean) {
            if (live == on) return
            live = on
            running?.relisten()
        }
    }

    private lateinit var store: StepStore
    private var boot = 0
    private val main = Handler(Looper.getMainLooper())

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        try {
            startForeground(2, notification())
        } catch (e: RuntimeException) {
            // Permissao de atividade fisica retirada nos ajustes.
            stopSelf()
            return START_NOT_STICKY
        }
        if (running == null) {
            running = this
            store = StepStore(this)
            boot = Settings.Global.getInt(contentResolver, Settings.Global.BOOT_COUNT, 0)
            listen()
            if (store.skipVehicle) Motion.start(this)
        }
        return START_STICKY
    }

    /** Entrega o que esta no lote antes de trocar o ritmo de leitura, para nao perder nada. */
    private fun relisten() {
        getSystemService(SensorManager::class.java).flush(this)
        main.removeCallbacksAndMessages(null)
        main.postDelayed({ listen() }, 700L)
    }

    private fun listen() {
        val sm = getSystemService(SensorManager::class.java)
        val s = sensor(this) ?: return stopSelf()
        sm.unregisterListener(this)
        sm.registerListener(this, s, SensorManager.SENSOR_DELAY_NORMAL, if (live) 0 else 60_000_000)
    }

    override fun onSensorChanged(event: SensorEvent) {
        val now = System.currentTimeMillis()
        // Alguns aparelhos mandam marcas de tempo erradas: nesse caso vale o agora.
        val age = (SystemClock.elapsedRealtimeNanos() - event.timestamp) / 1_000_000
        store.record(event.values[0].toLong(), boot, if (age in 0..900_000L) now - age else now)
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}

    override fun onDestroy() {
        main.removeCallbacksAndMessages(null)
        getSystemService(SensorManager::class.java).unregisterListener(this)
        if (running === this) running = null
        super.onDestroy()
    }

    private fun notification(): Notification {
        val ch = NotificationChannel("passos", "Contador de passos", NotificationManager.IMPORTANCE_MIN)
        getSystemService(NotificationManager::class.java).createNotificationChannel(ch)
        return Notification.Builder(this, "passos")
            .setSmallIcon(R.drawable.ic_feet)
            .setContentTitle("Contando passos")
            .build()
    }
}

/**
 * Vigia independente do relogio: a cada 20 minutos confere se o contador esta vivo e o religa.
 * Os passos dados nesse meio tempo voltam pelo total acumulado do sensor.
 */
object StepWatch {
    private fun intent(c: Context): PendingIntent = PendingIntent.getBroadcast(
        c, 4, Intent(c, StepWatchReceiver::class.java),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )

    fun schedule(c: Context) {
        val am = c.getSystemService(AlarmManager::class.java)
        val at = System.currentTimeMillis() + 20 * 60_000L
        if (Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms()) {
            am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, intent(c))
        } else {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, intent(c))
        }
    }

    fun cancel(c: Context) = c.getSystemService(AlarmManager::class.java).cancel(intent(c))
}

class StepWatchReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) = StepService.ensure(context)
}

/** Reconhecimento de atividade do Google: avisa quando entra em carro, onibus ou bicicleta. */
object Motion {
    private fun intent(c: Context): PendingIntent = PendingIntent.getBroadcast(
        c, 3, Intent(c, MotionReceiver::class.java),
        PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
    )

    fun start(c: Context) {
        val enter = ActivityTransition.ACTIVITY_TRANSITION_ENTER
        val exit = ActivityTransition.ACTIVITY_TRANSITION_EXIT
        val list = listOf(
            DetectedActivity.IN_VEHICLE to enter, DetectedActivity.IN_VEHICLE to exit,
            DetectedActivity.ON_BICYCLE to enter, DetectedActivity.ON_BICYCLE to exit,
            DetectedActivity.WALKING to enter, DetectedActivity.RUNNING to enter,
        ).map { (type, change) ->
            ActivityTransition.Builder().setActivityType(type).setActivityTransition(change).build()
        }
        try {
            ActivityRecognition.getClient(c).requestActivityTransitionUpdates(ActivityTransitionRequest(list), intent(c))
        } catch (e: RuntimeException) {
            // Sem servicos do Google o contador segue funcionando, so sem este filtro.
            Log.w("RelogioFalante", "Filtro de veiculo indisponivel", e)
        }
    }

    fun stop(c: Context) {
        StepStore(c).vehicleSince = 0
        try {
            ActivityRecognition.getClient(c).removeActivityTransitionUpdates(intent(c))
        } catch (e: RuntimeException) {
            Log.w("RelogioFalante", "Filtro de veiculo indisponivel", e)
        }
    }
}

class MotionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val last = ActivityTransitionResult.extractResult(intent)?.transitionEvents?.lastOrNull() ?: return
        val riding = last.activityType == DetectedActivity.IN_VEHICLE || last.activityType == DetectedActivity.ON_BICYCLE
        val entered = last.transitionType == ActivityTransition.ACTIVITY_TRANSITION_ENTER
        StepStore(context).vehicleSince = if (riding && entered) System.currentTimeMillis() else 0
    }
}
