package com.example.device

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R

private const val TAG = "WakeWordService"

class WakeWordService : Service() {

    private lateinit var prefs: WakeWordPrefs
    private val mainHandler = Handler(Looper.getMainLooper())
    private var speechRecognizer: SpeechRecognizer? = null

    private var isForegroundStarted = false
    private var isPaused = false
    private var isListeningCycleActive = false
    private var isStopping = false
    private var consecutiveErrors = 0

    private val restartRunnable = Runnable {
        if (!isStopping && !isPaused) {
            beginListeningCycle()
        }
    }

    override fun onCreate() {
        super.onCreate()
        prefs = WakeWordPrefs(this)
        createNotificationChannels()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                isStopping = true
                prefs.enabled = false
                stopListeningInternal()
                WakeWordEventBus.updateState {
                    it.copy(
                        isRunning = false,
                        isPaused = false,
                        wakePhrase = prefs.wakePhrase,
                        statusText = "Band hai",
                        lastHeard = ""
                    )
                }
                stopForegroundCompat()
                stopSelf()
                return START_NOT_STICKY
            }

            ACTION_PAUSE -> {
                isPaused = true
                mainHandler.removeCallbacks(restartRunnable)
                stopListeningInternal()
                if (isForegroundStarted) {
                    updateOngoingNotification("Chat ke liye mic paused hai")
                }
                WakeWordEventBus.updateState {
                    it.copy(
                        isPaused = true,
                        statusText = "Paused (chat active)"
                    )
                }
                return START_STICKY
            }

            ACTION_RESUME -> {
                if (isPaused) {
                    isPaused = false
                    consecutiveErrors = 0
                    if (isForegroundStarted) {
                        updateOngoingNotification("\"${prefs.wakePhrase}\" sun raha hoon…")
                    }
                    WakeWordEventBus.updateState {
                        it.copy(
                            isPaused = false,
                            statusText = "\"${prefs.wakePhrase}\" sun raha hoon…"
                        )
                    }
                    scheduleRestart(350L)
                }
                return START_STICKY
            }

            ACTION_UPDATE_PHRASE -> {
                val phrase = prefs.wakePhrase
                WakeWordEventBus.updateState {
                    it.copy(
                        wakePhrase = phrase,
                        statusText = if (isPaused) "Paused (chat active)" else "\"$phrase\" sun raha hoon…"
                    )
                }
                if (isForegroundStarted) {
                    updateOngoingNotification(
                        if (isPaused) "Chat ke liye mic paused hai" else "\"$phrase\" sun raha hoon…"
                    )
                }
                return START_STICKY
            }

            else -> {
                if (!hasMicPermission()) {
                    Log.w(TAG, "RECORD_AUDIO permission missing; stopping WakeWordService")
                    prefs.enabled = false
                    WakeWordEventBus.updateState {
                        it.copy(
                            isRunning = false,
                            isPaused = false,
                            statusText = "Mic permission zaroori hai"
                        )
                    }
                    stopSelf()
                    return START_NOT_STICKY
                }

                if (!SpeechRecognizer.isRecognitionAvailable(this)) {
                    Log.w(TAG, "SpeechRecognizer unavailable on this device")
                    prefs.enabled = false
                    WakeWordEventBus.updateState {
                        it.copy(
                            isRunning = false,
                            isPaused = false,
                            statusText = "Voice recognition unavailable"
                        )
                    }
                    stopSelf()
                    return START_NOT_STICKY
                }

                isStopping = false
                isPaused = false
                prefs.enabled = true

                if (!ensureForegroundStarted()) {
                    prefs.enabled = false
                    stopSelf()
                    return START_NOT_STICKY
                }

                WakeWordEventBus.updateState {
                    it.copy(
                        isRunning = true,
                        isPaused = false,
                        wakePhrase = prefs.wakePhrase,
                        statusText = "\"${prefs.wakePhrase}\" sun raha hoon…"
                    )
                }
                scheduleRestart(200L)
                return START_STICKY
            }
        }
    }

    private fun hasMicPermission(): Boolean =
        ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED

    private fun ensureForegroundStarted(): Boolean {
        if (isForegroundStarted) return true
        return try {
            val notification = buildOngoingNotification("\"${prefs.wakePhrase}\" sun raha hoon…")
            val fgsType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
            } else {
                0
            }
            ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, fgsType)
            isForegroundStarted = true
            true
        } catch (e: Exception) {
            Log.e(TAG, "Failed to start foreground microphone service", e)
            WakeWordEventBus.updateState {
                it.copy(
                    isRunning = false,
                    isPaused = false,
                    statusText = "Service start nahi ho payi"
                )
            }
            false
        }
    }

    private fun beginListeningCycle() {
        if (isStopping || isPaused || isListeningCycleActive) return
        if (!hasMicPermission()) {
            stopSelf()
            return
        }

        try {
            if (speechRecognizer == null) {
                speechRecognizer = SpeechRecognizer.createSpeechRecognizer(this).apply {
                    setRecognitionListener(recognitionListener)
                }
            }
            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(
                    RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                    RecognizerIntent.LANGUAGE_MODEL_FREE_FORM
                )
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, "hi-IN")
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, "hi-IN")
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
            }
            isListeningCycleActive = true
            speechRecognizer?.startListening(intent)
        } catch (e: Exception) {
            Log.e(TAG, "Wake listener cycle start failed", e)
            isListeningCycleActive = false
            destroyRecognizer()
            scheduleRestart(2500L)
        }
    }

    private fun stopListeningInternal() {
        mainHandler.removeCallbacks(restartRunnable)
        isListeningCycleActive = false
        try {
            speechRecognizer?.cancel()
        } catch (_: Exception) {
        }
        destroyRecognizer()
    }

    private fun destroyRecognizer() {
        try {
            speechRecognizer?.destroy()
        } catch (_: Exception) {
        }
        speechRecognizer = null
    }

    private fun scheduleRestart(delayMs: Long) {
        if (isStopping || isPaused) return
        mainHandler.removeCallbacks(restartRunnable)
        mainHandler.postDelayed(restartRunnable, delayMs)
    }

    private fun checkTranscriptCandidates(candidates: List<String>, isFinal: Boolean) {
        if (candidates.isEmpty() || isStopping || isPaused) return
        val first = candidates.firstOrNull()?.trim().orEmpty()
        if (first.isNotEmpty()) {
            WakeWordEventBus.updateState {
                it.copy(lastHeard = first.take(60))
            }
        }

        val wakePhrase = prefs.wakePhrase
        val flexible = prefs.flexibleMatch
        for (candidate in candidates) {
            val result = WakeWordMatcher.match(
                transcript = candidate,
                wakePhrase = wakePhrase,
                flexibleMatch = flexible
            )
            if (result.matched) {
                Log.i(TAG, "Wake phrase matched! hasCommand=${!result.command.isNullOrBlank()}")
                onWakeDetected(result.command)
                return
            }
        }

        if (isFinal) {
            scheduleRestart(300L)
        }
    }

    private fun onWakeDetected(command: String?) {
        // Pause immediately so the main VoiceEngine can grab the mic cleanly
        isPaused = true
        mainHandler.removeCallbacks(restartRunnable)
        stopListeningInternal()
        triggerSubtleHaptic()

        WakeWordEventBus.updateState {
            it.copy(
                isPaused = true,
                statusText = "Wake word suna! RJ activate ho raha hai…"
            )
        }
        WakeWordEventBus.emitWake(command)
        postWakeAlertNotification(command)

        // Try bringing MainActivity forward (allowed on some OEMs/foreground states)
        runCatching {
            val launchIntent = Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra(EXTRA_WAKE_TRIGGERED, true)
                if (!command.isNullOrBlank()) {
                    putExtra(EXTRA_WAKE_COMMAND, command)
                }
            }
            startActivity(launchIntent)
        }

        // Auto-resume fallback in case the app never sends ACTION_RESUME (e.g., user ignored wake notification)
        mainHandler.postDelayed({
            if (!isStopping && isPaused) {
                isPaused = false
                if (isForegroundStarted) {
                    updateOngoingNotification("\"${prefs.wakePhrase}\" sun raha hoon…")
                }
                WakeWordEventBus.updateState {
                    it.copy(
                        isPaused = false,
                        statusText = "\"${prefs.wakePhrase}\" sun raha hoon…"
                    )
                }
                scheduleRestart(400L)
            }
        }, 12_000L)
    }

    private fun triggerSubtleHaptic() {
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val manager = getSystemService(VibratorManager::class.java)
                manager?.defaultVibrator?.vibrate(
                    VibrationEffect.createOneShot(90L, VibrationEffect.DEFAULT_AMPLITUDE)
                )
            } else {
                @Suppress("DEPRECATION")
                val vibrator = getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    vibrator?.vibrate(
                        VibrationEffect.createOneShot(90L, VibrationEffect.DEFAULT_AMPLITUDE)
                    )
                } else {
                    @Suppress("DEPRECATION")
                    vibrator?.vibrate(90L)
                }
            }
        }
    }

    private fun createNotificationChannels() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(NotificationManager::class.java) ?: return
            val ongoing = NotificationChannel(
                CHANNEL_ONGOING_ID,
                getString(R.string.wake_word_notif_channel),
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = getString(R.string.wake_word_notif_channel_desc)
                setShowBadge(false)
            }
            val alert = NotificationChannel(
                CHANNEL_ALERT_ID,
                "RJ Wake Activation",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Shown briefly when your custom wake word activates RJ Assistant"
                setShowBadge(false)
            }
            nm.createNotificationChannel(ongoing)
            nm.createNotificationChannel(alert)
        }
    }

    private fun buildOngoingNotification(text: String): Notification {
        val openIntent = PendingIntent.getActivity(
            this,
            100,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val stopIntent = PendingIntent.getService(
            this,
            101,
            Intent(this, WakeWordService::class.java).apply { action = ACTION_STOP },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(this, CHANNEL_ONGOING_ID)
            .setSmallIcon(R.drawable.ic_rj_notification)
            .setContentTitle(getString(R.string.app_name))
            .setContentText(text)
            .setOngoing(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setContentIntent(openIntent)
            .addAction(
                R.drawable.ic_rj_notification,
                getString(R.string.wake_word_notif_stop),
                stopIntent
            )
            .build()
    }

    private fun updateOngoingNotification(text: String) {
        runCatching {
            val nm = getSystemService(NotificationManager::class.java)
            nm?.notify(NOTIFICATION_ID, buildOngoingNotification(text))
        }
    }

    private fun postWakeAlertNotification(command: String?) {
        runCatching {
            val openIntent = PendingIntent.getActivity(
                this,
                102,
                Intent(this, MainActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                        Intent.FLAG_ACTIVITY_SINGLE_TOP or
                        Intent.FLAG_ACTIVITY_CLEAR_TOP
                    putExtra(EXTRA_WAKE_TRIGGERED, true)
                    if (!command.isNullOrBlank()) {
                        putExtra(EXTRA_WAKE_COMMAND, command)
                    }
                },
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val body = if (!command.isNullOrBlank()) {
                "Command mila: \"$command\""
            } else {
                "Tap karein aur bolna shuru karein."
            }
            val notif = NotificationCompat.Builder(this, CHANNEL_ALERT_ID)
                .setSmallIcon(R.drawable.ic_rj_notification)
                .setContentTitle("RJ sun raha hai!")
                .setContentText(body)
                .setAutoCancel(true)
                .setTimeoutAfter(6000L)
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setContentIntent(openIntent)
                .build()
            val nm = getSystemService(NotificationManager::class.java)
            nm?.notify(ALERT_NOTIFICATION_ID, notif)
        }
    }

    private fun stopForegroundCompat() {
        if (!isForegroundStarted) return
        isForegroundStarted = false
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
    }

    private val recognitionListener = object : RecognitionListener {
        override fun onReadyForSpeech(params: Bundle?) {
            consecutiveErrors = 0
        }

        override fun onBeginningOfSpeech() {}
        override fun onRmsChanged(rmsdB: Float) {}
        override fun onBufferReceived(buffer: ByteArray?) {}
        override fun onEndOfSpeech() {
            isListeningCycleActive = false
        }

        override fun onError(error: Int) {
            isListeningCycleActive = false
            if (isStopping || isPaused) return

            when (error) {
                SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> {
                    Log.w(TAG, "Stopping wake service: insufficient mic permissions")
                    prefs.enabled = false
                    WakeWordEventBus.updateState {
                        it.copy(
                            isRunning = false,
                            statusText = "Mic permission hatayi gayi"
                        )
                    }
                    stopForegroundCompat()
                    stopSelf()
                }
                SpeechRecognizer.ERROR_NO_MATCH,
                SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> {
                    consecutiveErrors = 0
                    scheduleRestart(350L)
                }
                SpeechRecognizer.ERROR_RECOGNIZER_BUSY,
                SpeechRecognizer.ERROR_CLIENT -> {
                    consecutiveErrors++
                    destroyRecognizer()
                    scheduleRestart((1200L * consecutiveErrors.coerceAtMost(4)))
                }
                SpeechRecognizer.ERROR_NETWORK,
                SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> {
                    consecutiveErrors++
                    scheduleRestart((2500L * consecutiveErrors.coerceAtMost(4)))
                }
                else -> {
                    consecutiveErrors++
                    scheduleRestart((1500L * consecutiveErrors.coerceAtMost(4)))
                }
            }
        }

        override fun onResults(results: Bundle?) {
            isListeningCycleActive = false
            consecutiveErrors = 0
            val matches = results
                ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                ?.filter { it.isNotBlank() }
                .orEmpty()
            checkTranscriptCandidates(matches, isFinal = true)
        }

        override fun onPartialResults(partialResults: Bundle?) {
            val matches = partialResults
                ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                ?.filter { it.isNotBlank() }
                .orEmpty()
            checkTranscriptCandidates(matches, isFinal = false)
        }

        override fun onEvent(eventType: Int, params: Bundle?) {}
    }

    override fun onDestroy() {
        isStopping = true
        mainHandler.removeCallbacksAndMessages(null)
        stopListeningInternal()
        stopForegroundCompat()
        WakeWordEventBus.updateState {
            it.copy(isRunning = false, isPaused = false, statusText = "Band hai")
        }
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        const val ACTION_START = "com.example.action.WAKE_START"
        const val ACTION_STOP = "com.example.action.WAKE_STOP"
        const val ACTION_PAUSE = "com.example.action.WAKE_PAUSE"
        const val ACTION_RESUME = "com.example.action.WAKE_RESUME"
        const val ACTION_UPDATE_PHRASE = "com.example.action.WAKE_UPDATE_PHRASE"

        const val EXTRA_WAKE_TRIGGERED = "extra_wake_triggered"
        const val EXTRA_WAKE_COMMAND = "extra_wake_command"

        private const val CHANNEL_ONGOING_ID = "rj_wake_word_ongoing"
        private const val CHANNEL_ALERT_ID = "rj_wake_word_alert"
        private const val NOTIFICATION_ID = 4101
        private const val ALERT_NOTIFICATION_ID = 4102

        fun start(context: Context) {
            val intent = Intent(context, WakeWordService::class.java).apply {
                action = ACTION_START
            }
            ContextCompat.startForegroundService(context, intent)
        }

        fun stop(context: Context) {
            val intent = Intent(context, WakeWordService::class.java).apply {
                action = ACTION_STOP
            }
            runCatching { context.startService(intent) }
        }

        fun pause(context: Context) {
            if (!WakeWordEventBus.serviceState.value.isRunning) return
            val intent = Intent(context, WakeWordService::class.java).apply {
                action = ACTION_PAUSE
            }
            runCatching { context.startService(intent) }
        }

        fun resume(context: Context) {
            if (!WakeWordEventBus.serviceState.value.isRunning) return
            val intent = Intent(context, WakeWordService::class.java).apply {
                action = ACTION_RESUME
            }
            runCatching { context.startService(intent) }
        }

        fun notifyPhraseUpdated(context: Context) {
            if (!WakeWordEventBus.serviceState.value.isRunning) return
            val intent = Intent(context, WakeWordService::class.java).apply {
                action = ACTION_UPDATE_PHRASE
            }
            runCatching { context.startService(intent) }
        }
    }
}
