package com.example.workoutplanner

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import androidx.core.app.NotificationCompat

class WorkoutTimerService : Service() {
    companion object {
        const val ACTION_START = "fit.progression.START"
        const val ACTION_PAUSE = "fit.progression.PAUSE"
        const val ACTION_RESUME = "fit.progression.RESUME"
        const val ACTION_STOP = "fit.progression.STOP"
        const val ACTION_STATE = "fit.progression.STATE"
        const val EXTRA_STAGE = "stage"
        const val EXTRA_EXERCISE = "exercise"
        const val EXTRA_SET = "set"
        const val EXTRA_LEFT = "left"
        const val EXTRA_TOTAL = "total"
        const val EXTRA_PAUSED = "paused"
        const val EXTRA_REPS = "reps"
        const val EXTRA_TEMPO = "tempo"
        const val EXTRA_REST = "rest"
        const val EXTRA_ROUTINE = "routine"
        const val EXTRA_LEVEL = "level"
        private const val CHANNEL_ID = "fit_workout_timer"
        private const val NOTIFICATION_ID = 7401
    }

    private val handler = Handler(Looper.getMainLooper())
    private var stage = "IDLE"
    private var exerciseIndex = 0
    private var setIndex = 0
    private var reps = 8
    private var tempo = 2
    private var restSeconds = 30
    private var stageDurationMs = 0L
    private var stageStartMs = 0L
    private var pausedRemainingMs = 0L
    private var paused = false
    private var totalStartMs = 0L
    private var pausedTotalMs = 0L
    private var pauseStartedMs = 0L
    private var wakeLock: PowerManager.WakeLock? = null
    private var tone: ToneGenerator? = null

    private val ticker = object : Runnable {
        override fun run() {
            if (stage == "IDLE" || stage == "DONE" || paused) return
            val now = android.os.SystemClock.elapsedRealtime()
            val elapsed = now - stageStartMs
            if (elapsed >= stageDurationMs) {
                onStageFinished()
            } else {
                publishState()
                updateNotification()
            }
            if (stage != "IDLE" && stage != "DONE" && !paused) handler.postDelayed(this, 250)
        }
    }

    override fun onCreate() {
        super.onCreate()
        tone = ToneGenerator(AudioManager.STREAM_NOTIFICATION, 90)
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> startWorkout(intent)
            ACTION_PAUSE -> pauseWorkout()
            ACTION_RESUME -> resumeWorkout()
            ACTION_STOP -> stopWorkout()
        }
        return START_NOT_STICKY
    }

    private fun startWorkout(intent: Intent) {
        reps = intent.getIntExtra(EXTRA_REPS, 8).coerceIn(1, 100)
        tempo = intent.getIntExtra(EXTRA_TEMPO, 2).coerceIn(1, 4)
        restSeconds = intent.getIntExtra(EXTRA_REST, 30).coerceIn(5, 180)
        exerciseIndex = 0
        setIndex = 0
        paused = false
        pausedTotalMs = 0L
        totalStartMs = android.os.SystemClock.elapsedRealtime()
        stage = "EXERCISE"
        beginStage(reps * tempo * 1000L)
        acquireWakeLock()
        startForeground(NOTIFICATION_ID, buildNotification())
        handler.removeCallbacks(ticker)
        handler.post(ticker)
        publishState()
    }

    private fun beginStage(duration: Long) {
        stageDurationMs = duration
        stageStartMs = android.os.SystemClock.elapsedRealtime()
        pausedRemainingMs = duration
    }

    private fun onStageFinished() {
        beep()
        when (stage) {
            "EXERCISE" -> {
                if (setIndex < 2) {
                    stage = "REST"
                    beginStage(restSeconds * 1000L)
                } else if (exerciseIndex < 2) {
                    stage = "REST"
                    beginStage(restSeconds * 1000L)
                } else {
                    stage = "DONE"
                    publishState()
                    updateNotification(done = true)
                    releaseWakeLock()
                    handler.removeCallbacks(ticker)
                    stopForeground(STOP_FOREGROUND_DETACH)
                    stopSelf()
                    return
                }
            }
            "REST" -> {
                if (setIndex < 2) {
                    setIndex++
                } else {
                    exerciseIndex++
                    setIndex = 0
                }
                stage = "EXERCISE"
                beginStage(reps * tempo * 1000L)
            }
        }
        publishState()
        updateNotification()
    }

    private fun pauseWorkout() {
        if (stage == "IDLE" || stage == "DONE" || paused) return
        val now = android.os.SystemClock.elapsedRealtime()
        pausedRemainingMs = (stageDurationMs - (now - stageStartMs)).coerceAtLeast(0L)
        paused = true
        pauseStartedMs = now
        handler.removeCallbacks(ticker)
        publishState()
        updateNotification()
    }

    private fun resumeWorkout() {
        if (!paused) return
        pausedTotalMs += android.os.SystemClock.elapsedRealtime() - pauseStartedMs
        paused = false
        beginStage(pausedRemainingMs)
        handler.removeCallbacks(ticker)
        handler.post(ticker)
        publishState()
        updateNotification()
    }

    private fun stopWorkout() {
        handler.removeCallbacks(ticker)
        stage = "IDLE"
        paused = false
        releaseWakeLock()
        publishState()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun publishState() {
        val now = android.os.SystemClock.elapsedRealtime()
        val left = if (paused) pausedRemainingMs else (stageDurationMs - (now - stageStartMs)).coerceAtLeast(0L)
        val total = if (totalStartMs == 0L) 0 else ((now - totalStartMs - pausedTotalMs - if (paused) (now - pauseStartedMs) else 0L) / 1000L).toInt().coerceAtLeast(0)
        sendBroadcast(Intent(ACTION_STATE).setPackage(packageName).apply {
            putExtra(EXTRA_STAGE, stage)
            putExtra(EXTRA_EXERCISE, exerciseIndex)
            putExtra(EXTRA_SET, setIndex)
            putExtra(EXTRA_LEFT, ((left + 999L) / 1000L).toInt())
            putExtra(EXTRA_TOTAL, total)
            putExtra(EXTRA_PAUSED, paused)
        })
    }

    private fun buildNotification(done: Boolean = false): Notification {
        val text = when {
            done -> "Workout completed"
            paused -> "Workout paused"
            stage == "REST" -> "Rest · ${((stageDurationMs - (android.os.SystemClock.elapsedRealtime() - stageStartMs)).coerceAtLeast(0L) / 1000L)} s"
            else -> "Exercise ${exerciseIndex + 1}/3 · Set ${setIndex + 1}/3"
        }
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setContentTitle("FIT PROGRESSION")
            .setContentText(text)
            .setOngoing(!done && stage != "IDLE")
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
    }

    private fun updateNotification(done: Boolean = false) {
        val manager = getSystemService(NotificationManager::class.java)
        manager.notify(NOTIFICATION_ID, buildNotification(done))
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(CHANNEL_ID, "Workout timer", NotificationManager.IMPORTANCE_LOW)
            channel.description = "Keeps the workout timer running while the screen is off"
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }

    private fun beep() {
        try {
            tone?.startTone(ToneGenerator.TONE_PROP_BEEP, 350)
        } catch (_: Exception) { }
    }

    private fun acquireWakeLock() {
        try {
            val pm = getSystemService(POWER_SERVICE) as PowerManager
            wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "FitProgression:WorkoutTimer").apply {
                setReferenceCounted(false)
                acquire(4 * 60 * 60 * 1000L)
            }
        } catch (_: Exception) { }
    }

    private fun releaseWakeLock() {
        try {
            if (wakeLock?.isHeld == true) wakeLock?.release()
        } catch (_: Exception) { }
        wakeLock = null
    }

    override fun onDestroy() {
        handler.removeCallbacks(ticker)
        releaseWakeLock()
        tone?.release()
        tone = null
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
