package br.relogiofalante

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.VibrationEffect
import android.os.Vibrator
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.widget.Toast
import java.io.File
import java.time.LocalDate
import java.time.LocalTime
import java.util.Locale

/** Vive poucos segundos: bipa, fala a hora e se encerra. Nunca pede foco de audio. */
class SpeakService : Service() {

    companion object {
        private const val EXTRA_TEST = "test"
        private var wake: PowerManager.WakeLock? = null

        fun start(c: Context, test: Boolean) {
            // Segura o processador acordado ate o aviso terminar (com limite).
            val w = wake ?: c.getSystemService(PowerManager::class.java)
                .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "relogiofalante:aviso")
                .also { it.setReferenceCounted(false); wake = it }
            w.acquire(60_000L)
            try {
                c.startForegroundService(
                    Intent(c, SpeakService::class.java).putExtra(EXTRA_TEST, test)
                )
            } catch (e: RuntimeException) {
                release()
                throw e
            }
        }

        private fun release() {
            wake?.let { if (it.isHeld) it.release() }
        }
    }

    private val main = Handler(Looper.getMainLooper())
    private lateinit var audio: AudioManager
    private var tts: TextToSpeech? = null
    private var player: MediaPlayer? = null
    private var busy = false
    private var test = false
    private var plan = Plan(false, false, 0f, 0f)
    private var beepType = 0

    private var beepDone = false
    private var voiceReady = false
    private var voiceFailed = false
    private var voiceStarted = false

    private val voiceFile get() = File(cacheDir, "voz.wav")

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startForeground(1, notification())
        if (busy) return START_NOT_STICKY
        busy = true
        test = intent?.getBooleanExtra(EXTRA_TEST, false) ?: false
        audio = getSystemService(AudioManager::class.java)
        val cfg = Store.load(this)
        beepType = cfg.beep
        plan = planFor(cfg, audio.isMusicActive, micOrCall(), onPhones())
        if (!plan.beep && !plan.voice) {
            if (test) toast("Agora ele ficaria mudo (ligação, gravação ou som tocando)")
            finish()
            return START_NOT_STICKY
        }
        main.postDelayed({ if (!voiceReady) voiceFail() }, 12_000L)
        main.postDelayed({ finish() }, 45_000L)
        // A voz e preparada enquanto o bipe toca.
        if (plan.voice) prepareVoice() else voiceFailed = true
        if (cfg.vibrate) buzz()
        if (plan.beep) playBeep() else beepDone = true
        return START_NOT_STICKY
    }

    private fun micOrCall(): Boolean {
        if (audio.mode != AudioManager.MODE_NORMAL) return true
        val recording = setOf(
            MediaRecorder.AudioSource.DEFAULT, MediaRecorder.AudioSource.MIC,
            MediaRecorder.AudioSource.CAMCORDER, MediaRecorder.AudioSource.VOICE_COMMUNICATION,
            MediaRecorder.AudioSource.VOICE_RECOGNITION, MediaRecorder.AudioSource.UNPROCESSED,
        )
        return audio.activeRecordingConfigurations.any {
            it.clientAudioSource in recording &&
                (Build.VERSION.SDK_INT < 29 || !it.isClientSilenced)
        }
    }

    private fun onPhones(): Boolean {
        val phones = setOf(
            AudioDeviceInfo.TYPE_WIRED_HEADSET, AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
            AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, AudioDeviceInfo.TYPE_USB_HEADSET,
            AudioDeviceInfo.TYPE_HEARING_AID, AudioDeviceInfo.TYPE_BLE_HEADSET,
        )
        return audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS).any { it.type in phones }
    }

    /** O canal de alarme sai tambem no alto-falante; com fone, usa o canal de midia. */
    private fun usage() =
        if (onPhones()) AudioAttributes.USAGE_MEDIA else AudioAttributes.USAGE_ALARM

    private fun play(file: File, speech: Boolean, then: () -> Unit) {
        player?.release()
        val p = MediaPlayer()
        player = p
        try {
            p.setAudioAttributes(
                AudioAttributes.Builder().setUsage(usage()).setContentType(
                    if (speech) AudioAttributes.CONTENT_TYPE_SPEECH
                    else AudioAttributes.CONTENT_TYPE_SONIFICATION
                ).build()
            )
            p.setDataSource(file.path)
            val gain = if (speech) plan.voiceGain else plan.beepGain
            p.setVolume(gain, gain)
            p.setOnCompletionListener { then() }
            p.setOnErrorListener { _, _, _ -> then(); true }
            p.prepare()
            p.start()
        } catch (e: Exception) {
            main.post { then() }
        }
    }

    /** Tres pulsos no ritmo do bipe triplo; como alarme, vale tambem com a tela apagada. */
    @Suppress("DEPRECATION")
    private fun buzz() {
        val v = getSystemService(Vibrator::class.java) ?: return
        if (!v.hasVibrator()) return
        v.vibrate(
            VibrationEffect.createWaveform(longArrayOf(0, 180, 90, 180, 90, 180), -1),
            AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).build()
        )
    }

    private fun playBeep() {
        val f = File(cacheDir, "bipe.wav")
        f.writeBytes(Beep.wav(beepType))
        play(f, false) { beepDone = true; advance() }
    }

    private fun prepareVoice() {
        voiceFile.delete()
        tts = TextToSpeech(applicationContext) { status ->
            main.post { onVoiceEngine(status) }
        }
    }

    private fun onVoiceEngine(status: Int) {
        val t = tts
        if (!busy || t == null) return
        if (status != TextToSpeech.SUCCESS ||
            t.setLanguage(Locale("pt", "BR")) < TextToSpeech.LANG_AVAILABLE
        ) return voiceFail()
        t.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) {}
            override fun onDone(utteranceId: String?) {
                main.post { voiceReady = true; advance() }
            }
            @Deprecated("Exigido pela classe base")
            override fun onError(utteranceId: String?) {
                main.post { voiceFail() }
            }
        })
        val now = LocalTime.now()
        val r = t.synthesizeToFile(spokenTime(now.hour, now.minute) + spokenSteps(), Bundle(), voiceFile, "hora")
        if (r != TextToSpeech.SUCCESS) voiceFail()
    }

    private fun spokenSteps(): String {
        val s = StepStore(this)
        val n = s.day(LocalDate.now()).steps.toInt()
        return if (s.enabled && s.speak && n > 1) ". Você deu $n passos hoje" else ""
    }

    private fun voiceFail() {
        if (!busy || voiceFailed || voiceReady) return
        voiceFailed = true
        if (test) toast("Voz em português não encontrada. Instale em Ajustes > Conversão de texto em voz")
        // Modo "so voz" sem voz disponivel: ao menos bipa.
        if (!plan.beep) { beepDone = false; playBeep() } else advance()
    }

    private fun advance() {
        if (!busy || !beepDone || voiceStarted) return
        if (voiceFailed) return finish()
        if (!voiceReady) return
        voiceStarted = true
        play(voiceFile, true) { finish() }
    }

    private fun finish() {
        busy = false
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onTimeout(startId: Int) = finish()

    override fun onDestroy() {
        busy = false
        main.removeCallbacksAndMessages(null)
        player?.release()
        tts?.shutdown()
        release()
        super.onDestroy()
    }

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_LONG).show()

    /** Exigida pelo Android; silenciosa e some junto com o servico. */
    private fun notification(): Notification {
        val ch = NotificationChannel("aviso", "Aviso de hora", NotificationManager.IMPORTANCE_MIN)
        getSystemService(NotificationManager::class.java).createNotificationChannel(ch)
        return Notification.Builder(this, "aviso")
            .setSmallIcon(R.drawable.ic_clock)
            .setContentTitle("Falando a hora")
            .build()
    }
}
