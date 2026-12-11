package com.joy.clapfinder

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.media.Ringtone
import android.media.RingtoneManager
import android.os.Build
import android.os.IBinder
import android.os.VibrationEffect
import android.os.Vibrator
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.abs

class ClapService : Service() {

    companion object {
        const val ACTION_START = "com.joy.clapfinder.START"
        const val ACTION_STOP = "com.joy.clapfinder.STOP"
        const val ACTION_STOP_ALARM = "com.joy.clapfinder.STOP_ALARM"
        const val BROADCAST_STATE = "com.joy.clapfinder.STATE"

        private const val PREF = "clap_prefs"
        private const val CHANNEL_ID = "clapfinder_channel"
        private const val NOTIF_ID = 4040

        var isListening = false
            private set
        var isAlarming = false
            private set

        fun getSensitivity(ctx: Context): Int =
            ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE).getInt("sens", 65)

        fun setSensitivity(ctx: Context, v: Int) {
            ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit().putInt("sens", v.coerceIn(20, 95)).apply()
        }

        fun isDoubleClap(ctx: Context): Boolean =
            ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE).getBoolean("double_clap", true)

        fun setDoubleClap(ctx: Context, v: Boolean) {
            ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit().putBoolean("double_clap", v).apply()
        }

        fun isFlashOn(ctx: Context): Boolean =
            ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE).getBoolean("flash", true)

        fun setFlashOn(ctx: Context, v: Boolean) {
            ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit().putBoolean("flash", v).apply()
        }

        fun isVibrateOn(ctx: Context): Boolean =
            ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE).getBoolean("vibrate", true)

        fun setVibrateOn(ctx: Context, v: Boolean) {
            ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit().putBoolean("vibrate", v).apply()
        }
    }

    private val running = AtomicBoolean(false)
    private var listenThread: Thread? = null
    private var alarmThread: Thread? = null
    private var ringtone: Ringtone? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> startListening()
            ACTION_STOP_ALARM -> {
                stopAlarm()
                updateNotif("তালি শুনছি...")
                notifyUi()
            }
            ACTION_STOP -> {
                stopAll()
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
        }
        return START_STICKY
    }

    @SuppressLint("MissingPermission")
    private fun startListening() {
        if (running.get()) return
        isListening = true
        updateNotif("তালি শুনছি...")
        notifyUi()

        running.set(true)
        listenThread = Thread {
            val sampleRate = 16_000
            val minBuf = AudioRecord.getMinBufferSize(
                sampleRate,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT
            ).coerceAtLeast(1024)

            val recorder = try {
                AudioRecord(
                    MediaRecorder.AudioSource.MIC,
                    sampleRate,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    minBuf * 2
                )
            } catch (_: Exception) {
                null
            }

            if (recorder == null || recorder.state != AudioRecord.STATE_INITIALIZED) {
                isListening = false
                running.set(false)
                notifyUi()
                return@Thread
            }

            val buf = ShortArray(minBuf / 2)
            recorder.startRecording()

            var lastClapMs = 0L
            var clapCount = 0
            var prevQuiet = true

            try {
                while (running.get()) {
                    val read = recorder.read(buf, 0, buf.size)
                    if (read <= 0) continue

                    if (isAlarming) {
                        Thread.sleep(150)
                        continue
                    }

                    var peak = 0
                    for (i in 0 until read) {
                        val a = abs(buf[i].toInt())
                        if (a > peak) peak = a
                    }

                    // Sensitivity 20..95 -> threshold 28000 down to 6000
                    val sens = getSensitivity(this)
                    val threshold = 32_000 - (sens * 270)

                    val now = System.currentTimeMillis()
                    if (peak > threshold && prevQuiet) {
                        prevQuiet = false
                        if (isDoubleClap(this)) {
                            if (now - lastClapMs in 180L..1600L) {
                                clapCount++
                            } else {
                                clapCount = 1
                            }
                            lastClapMs = now
                            if (clapCount >= 2) {
                                clapCount = 0
                                triggerAlarm()
                            }
                        } else {
                            if (now - lastClapMs > 500L) {
                                lastClapMs = now
                                triggerAlarm()
                            }
                        }
                    } else if (peak < threshold * 0.45) {
                        prevQuiet = true
                    }
                }
            } catch (_: Exception) {
            } finally {
                try {
                    recorder.stop()
                    recorder.release()
                } catch (_: Exception) {
                }
            }
        }.also { it.start() }
    }

    private fun triggerAlarm() {
        if (isAlarming) return
        isAlarming = true
        updateNotif("ফোন পাওয়া গেছে! বন্ধ করতে ট্যাপ করুন")
        notifyUi()

        try {
            val uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
                ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
            ringtone = RingtoneManager.getRingtone(applicationContext, uri)?.apply {
                audioAttributes = AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ALARM)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
                play()
            }
        } catch (_: Exception) {
        }

        if (isVibrateOn(this)) {
            try {
                val vib = getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
                vib.vibrate(VibrationEffect.createWaveform(longArrayOf(0, 400, 250, 400), 0))
            } catch (_: Exception) {
            }
        }

        if (isFlashOn(this)) {
            alarmThread = Thread {
                val cm = getSystemService(Context.CAMERA_SERVICE) as CameraManager
                val camId = try {
                    cm.cameraIdList.firstOrNull { id ->
                        cm.getCameraCharacteristics(id).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
                    }
                } catch (_: Exception) {
                    null
                }
                var on = false
                while (isAlarming && camId != null) {
                    on = !on
                    try {
                        cm.setTorchMode(camId, on)
                        Thread.sleep(260)
                    } catch (_: Exception) {
                        break
                    }
                }
                if (camId != null) {
                    try {
                        cm.setTorchMode(camId, false)
                    } catch (_: Exception) {
                    }
                }
            }.also { it.start() }
        }
    }

    private fun stopAlarm() {
        isAlarming = false
        try {
            ringtone?.stop()
        } catch (_: Exception) {
        }
        ringtone = null
        try {
            val vib = getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
            vib.cancel()
        } catch (_: Exception) {
        }
        try {
            alarmThread?.join(500)
        } catch (_: Exception) {
        }
        alarmThread = null
    }

    private fun stopAll() {
        running.set(false)
        isListening = false
        stopAlarm()
        try {
            listenThread?.join(800)
        } catch (_: Exception) {
        }
        listenThread = null
        notifyUi()
    }

    private fun updateNotif(text: String) {
        val mgr = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val ch = NotificationChannel(CHANNEL_ID, "ClapFinder", NotificationManager.IMPORTANCE_LOW)
        mgr.createNotificationChannel(ch)

        val openIntent = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val builder = Notification.Builder(this, CHANNEL_ID)
            .setContentTitle("ClapFinder")
            .setContentText(text)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentIntent(openIntent)
            .setOngoing(true)

        if (isAlarming) {
            val stopAlarmIntent = PendingIntent.getService(
                this, 1,
                Intent(this, ClapService::class.java).setAction(ACTION_STOP_ALARM),
                PendingIntent.FLAG_IMMUTABLE
            )
            builder.addAction(Notification.Action.Builder(null, "অ্যালার্ম বন্ধ করুন", stopAlarmIntent).build())
        }

        val notif = builder.build()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            startForeground(NOTIF_ID, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
        } else {
            startForeground(NOTIF_ID, notif)
        }
    }

    private fun notifyUi() {
        sendBroadcast(Intent(BROADCAST_STATE).setPackage(packageName))
    }

    override fun onDestroy() {
        stopAll()
        super.onDestroy()
    }
}
