package com.myai.agent

import android.Manifest
import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.graphics.Color
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.util.Log
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.ContextCompat
import okhttp3.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.Locale
import kotlin.math.sqrt

class AIControlService : AccessibilityService(), TextToSpeech.OnInitListener {

    companion object {
        var instance: AIControlService? = null
        var isWakeWordEnabled: Boolean = false
        var onChatSync: ((userMsg: String, pariReply: String, actionTag: String?) -> Unit)? = null
        var onStateChange: (() -> Unit)? = null
        private const val CHANNEL_ID = "pari_voice_channel"
        private const val NOTIF_ID = 1001
    }

    private val httpClient = OkHttpClient()
    private val handler = Handler(Looper.getMainLooper())

    private var windowManager: WindowManager? = null
    private var assistantPopupView: LinearLayout? = null

    private var tvPopupStatus: TextView? = null
    private var tvPopupUserText: TextView? = null
    private var tvPopupReplyText: TextView? = null
    private var tvPopupStepText: TextView? = null

    private var speechRecognizer: SpeechRecognizer? = null
    private var tts: TextToSpeech? = null
    private var mediaPlayer: MediaPlayer? = null

    private var isListeningForCommand = false
    private var isSpeaking = false
    private var isRecognizerBusy = false

    @Volatile private var vadRunning = false
    private var vadThread: Thread? = null

    private var autoScrollRunnable: Runnable? = null
    private var autoClosePopupRunnable: Runnable? = null

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        tts = TextToSpeech(this, this)
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager

        val prefs = getSharedPreferences("MyAIPrefs", Context.MODE_PRIVATE)
        isWakeWordEnabled = prefs.getBoolean("wake_word_enabled", false)

        if (isWakeWordEnabled) {
            startForegroundMicService()
            startSilentVadGate()
        }
        onStateChange?.invoke()
    }

    override fun onUnbind(intent: Intent?): Boolean {
        stopAutoScroll()
        stopSilentVadGate()
        cleanupRecognizer()
        hideAssistantPopup()
        stopForeground(STOP_FOREGROUND_REMOVE)
        tts?.shutdown()
        mediaPlayer?.release()
        instance = null
        onStateChange?.invoke()
        return super.onUnbind(intent)
    }

    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) {
            tts?.language = Locale("gu", "IN")
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {}

    override fun onInterrupt() {
        stopAutoScroll()
    }

    private fun startForegroundMicService() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO)
            != PackageManager.PERMISSION_GRANTED) return

        val manager = getSystemService(NotificationManager::class.java)
        val channel = NotificationChannel(
            CHANNEL_ID,
            "Pari AI Voice Standby",
            NotificationManager.IMPORTANCE_LOW
        )
        manager.createNotificationChannel(channel)

        val openIntent = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE
        )

        val notif = Notification.Builder(this, CHANNEL_ID)
            .setContentTitle("✨ Pari AI Standby")
            .setContentText("'Hi Pari' bolo — popup khulse!")
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentIntent(openIntent)
            .setOngoing(true)
            .build()

        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                startForeground(NOTIF_ID, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
            } else {
                startForeground(NOTIF_ID, notif)
            }
        } catch (e: Exception) {
            Log.e("AIControlService", "Foreground error: ${e.message}")
        }
    }

    fun setWakeWordActive(enabled: Boolean) {
        isWakeWordEnabled = enabled
        getSharedPreferences("MyAIPrefs", Context.MODE_PRIVATE)
            .edit().putBoolean("wake_word_enabled", enabled).apply()
        onStateChange?.invoke()

        if (enabled) {
            startForegroundMicService()
            isListeningForCommand = false
            startSilentVadGate()
        } else {
            isListeningForCommand = false
            stopSilentVadGate()
            cleanupRecognizer()
            stopForeground(STOP_FOREGROUND_REMOVE)
        }
    }

    fun triggerAssistantPopupManually() {
        handler.post {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !Settings.canDrawOverlays(this)) {
                Toast.makeText(this, "Pehla Display Over Other Apps allow karo!", Toast.LENGTH_LONG).show()
                val i = Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                startActivity(i)
                return@post
            }
            stopAutoScroll()
            cancelAutoClose()
            stopSilentVadGate()
            showAssistantPopup("🎤 સાંભળું છું...", "બોલો, શું કામ કરું?", "")
            isListeningForCommand = true
            startSpeechSilently()
        }
    }

    private fun startSilentVadGate() {
        if (!isWakeWordEnabled || isSpeaking || isListeningForCommand || vadRunning) return
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO)
            != PackageManager.PERMISSION_GRANTED) return

        vadRunning = true
        vadThread = Thread {
            val sampleRate = 16000
            val minBuf = AudioRecord.getMinBufferSize(
                sampleRate,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT
            ).coerceAtLeast(3200)

            var recorder: AudioRecord? = null
            try {
                recorder = AudioRecord(
                    MediaRecorder.AudioSource.VOICE_RECOGNITION,
                    sampleRate,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    minBuf
                )
                if (recorder.state == AudioRecord.STATE_INITIALIZED) {
                    val buffer = ShortArray(minBuf / 2)
                    recorder.startRecording()
                    var loudHits = 0

                    while (vadRunning && isWakeWordEnabled && !isSpeaking && !isListeningForCommand) {
                        val read = recorder?.read(buffer, 0, buffer.size) ?: 0
                        if (read > 0) {
                            var sumSq = 0.0
                            for (i in 0 until read) {
                                val s = buffer[i].toDouble()
                                sumSq += s * s
                            }
                            val rms = sqrt(sumSq / read)
                            if (rms > 1500.0) {
                                loudHits++
                                if (loudHits >= 2) {
                                    vadRunning = false
                                    try { recorder?.stop(); recorder?.release() } catch (_: Exception) {}
                                    recorder = null
                                    handler.post { startSpeechSilently() }
                                    break
                                }
                            } else {
                                loudHits = 0
                            }
                        }
                    }
                }
            } catch (e: Exception) {
                Log.e("AIControlService", "VAD error: ${e.message}")
            } finally {
                try { recorder?.stop() } catch (_: Exception) {}
                try { recorder?.release() } catch (_: Exception) {}
                vadRunning = false
            }
        }
        vadThread?.start()
    }

    private fun stopSilentVadGate() {
        vadRunning = false
        try { vadThread?.interrupt() } catch (_: Exception) {}
        vadThread = null
    }

    private fun suppressBeepBriefly() {
        try {
            val am = getSystemService(AUDIO_SERVICE) as AudioManager
            am.adjustStreamVolume(AudioManager.STREAM_NOTIFICATION, AudioManager.ADJUST_MUTE, 0)
            am.adjustStreamVolume(AudioManager.STREAM_SYSTEM, AudioManager.ADJUST_MUTE, 0)
            handler.postDelayed({
                try {
                    am.adjustStreamVolume(AudioManager.STREAM_NOTIFICATION, AudioManager.ADJUST_UNMUTE, 0)
                    am.adjustStreamVolume(AudioManager.STREAM_SYSTEM, AudioManager.ADJUST_UNMUTE, 0)
                } catch (_: Exception) {}
            }, 450L)
        } catch (_: Exception) {}
    }

    private fun showAssistantPopup(status: String, userText: String, replyText: String) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !Settings.canDrawOverlays(this)) return
        cancelAutoClose()

        if (assistantPopupView != null) {
            updateAssistantPopup(status, userText, replyText, null)
            return
        }

        try {
            val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
            else @Suppress("DEPRECATION") WindowManager.LayoutParams.TYPE_PHONE

            val params = WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                type,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT
            ).apply {
                gravity = Gravity.BOTTOM
                x = 0
                y = 0
            }

            val dm = resources.displayMetrics
            fun dp(v: Int) = (v * dm.density).toInt()

            val outer = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadii = floatArrayOf(dp(28).toFloat(), dp(28).toFloat(), dp(28).toFloat(), dp(28).toFloat(), 0f, 0f, 0f, 0f)
                    setColor(Color.parseColor("#F50B1120"))
                    setStroke(dp(2), Color.parseColor("#6366F1"))
                }
            }

            val glowLine = View(this).apply {
                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(4))
                background = GradientDrawable(
                    GradientDrawable.Orientation.LEFT_RIGHT,
                    intArrayOf(
                        Color.parseColor("#4285F4"),
                        Color.parseColor("#9B72CB"),
                        Color.parseColor("#D96570"),
                        Color.parseColor("#06B6D4")
                    )
                )
            }

            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(18), dp(14), dp(18), dp(18))
            }

            val topRow = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }

            val title = TextView(this).apply {
                text = "✨ Pari AI"
                textSize = 18f
                setTypeface(null, Typeface.BOLD)
                setTextColor(Color.WHITE)
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }

            tvPopupStatus = TextView(this).apply {
                text = status
                textSize = 12f
                setTypeface(null, Typeface.BOLD)
                setTextColor(Color.parseColor("#38BDF8"))
                setPadding(dp(10), dp(4), dp(10), dp(4))
                background = GradientDrawable().apply {
                    cornerRadius = dp(14).toFloat()
                    setColor(Color.parseColor("#1E293B"))
                }
            }

            val closeBtn = TextView(this).apply {
                text = "  ✕"
                textSize = 18f
                setTextColor(Color.parseColor("#94A3B8"))
                setPadding(dp(8), dp(2), dp(4), dp(2))
                setOnClickListener {
                    stopAutoScroll()
                    hideAssistantPopup()
                }
            }

            topRow.addView(title)
            topRow.addView(tvPopupStatus)
            topRow.addView(closeBtn)

            tvPopupUserText = TextView(this).apply {
                text = userText
                textSize = 16f
                setTypeface(null, Typeface.BOLD)
                setTextColor(Color.parseColor("#F1F5F9"))
                setPadding(0, dp(10), 0, dp(4))
            }

            tvPopupReplyText = TextView(this).apply {
                text = replyText
                textSize = 15f
                setTextColor(Color.parseColor("#C084FC"))
                setPadding(0, dp(2), 0, dp(6))
                visibility = if (replyText.isEmpty()) View.GONE else View.VISIBLE
            }

            tvPopupStepText = TextView(this).apply {
                text = ""
                textSize = 12f
                setTextColor(Color.parseColor("#38BDF8"))
                setPadding(0, dp(2), 0, dp(8))
                visibility = View.GONE
            }

            val micPill = TextView(this).apply {
                text = "🎤  ફરી બોલો"
                textSize = 14f
                setTypeface(null, Typeface.BOLD)
                setTextColor(Color.WHITE)
                gravity = Gravity.CENTER
                setPadding(dp(14), dp(11), dp(14), dp(11))
                background = GradientDrawable(
                    GradientDrawable.Orientation.LEFT_RIGHT,
                    intArrayOf(
                        Color.parseColor("#2563EB"),
                        Color.parseColor("#9333EA"),
                        Color.parseColor("#EC4899")
                    )
                ).apply { cornerRadius = dp(22).toFloat() }
                setOnClickListener { triggerAssistantPopupManually() }
            }

            card.addView(topRow)
            card.addView(tvPopupUserText)
            card.addView(tvPopupReplyText)
            card.addView(tvPopupStepText)
            card.addView(micPill)

            outer.addView(glowLine)
            outer.addView(card)

            windowManager?.addView(outer, params)
            assistantPopupView = outer
        } catch (e: Exception) {
            Log.e("AIControlService", "Popup error: ${e.message}")
        }
    }

    private fun updateAssistantPopup(status: String?, userText: String?, replyText: String?, stepText: String?) {
        handler.post {
            status?.let { tvPopupStatus?.text = it }
            userText?.let { tvPopupUserText?.text = it }
            replyText?.let {
                tvPopupReplyText?.text = it
                tvPopupReplyText?.visibility = if (it.isEmpty()) View.GONE else View.VISIBLE
            }
            stepText?.let {
                tvPopupStepText?.text = it
                tvPopupStepText?.visibility = if (it.isEmpty()) View.GONE else View.VISIBLE
            }
        }
    }

    private fun hideAssistantPopup() {
        handler.post {
            cancelAutoClose()
            try {
                assistantPopupView?.let { windowManager?.removeView(it) }
            } catch (_: Exception) {}
            assistantPopupView = null
        }
    }

    private fun scheduleAutoClose(delayMs: Long = 3500L) {
        cancelAutoClose()
        autoClosePopupRunnable = Runnable { hideAssistantPopup() }
        handler.postDelayed(autoClosePopupRunnable!!, delayMs)
    }

    private fun cancelAutoClose() {
        autoClosePopupRunnable?.let { handler.removeCallbacks(it) }
        autoClosePopupRunnable = null
    }

    private fun cleanupRecognizer() {
        handler.post {
            isRecognizerBusy = false
            try {
                speechRecognizer?.cancel()
                speechRecognizer?.destroy()
            } catch (_: Exception) {}
            speechRecognizer = null
        }
    }

    private fun startSpeechSilently() {
        handler.post {
            if (isSpeaking) return@post
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO)
                != PackageManager.PERMISSION_GRANTED) return@post

            try {
                cleanupRecognizer()
                suppressBeepBriefly()

                speechRecognizer = SpeechRecognizer.createSpeechRecognizer(this)
                speechRecognizer?.setRecognitionListener(object : RecognitionListener {
                    override fun onReadyForSpeech(params: Bundle?) {
                        isRecognizerBusy = true
                        if (isListeningForCommand) {
                            updateAssistantPopup("🎤 સાંભળું છું... બોલો!", null, null, null)
                        }
                    }

                    override fun onBeginningOfSpeech() {}
                    override fun onRmsChanged(rmsdB: Float) {}
                    override fun onBufferReceived(buffer: ByteArray?) {}
                    override fun onEndOfSpeech() {
                        isRecognizerBusy = false
                    }

                    override fun onError(error: Int) {
                        isRecognizerBusy = false
                        cleanupRecognizer()
                        if (isListeningForCommand) {
                            isListeningForCommand = false
                            updateAssistantPopup("● Ready", "કંઈ સંભળાયું નહીં, ફરી ટચ કરીને બોલો.", null, null)
                            scheduleAutoClose(2800L)
                        }
                        if (isWakeWordEnabled && !isSpeaking) {
                            handler.postDelayed({ startSilentVadGate() }, 600L)
                        }
                    }

                    override fun onPartialResults(partialResults: Bundle?) {
                        val partial = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
                        if (!partial.isNullOrEmpty() && isListeningForCommand) {
                            updateAssistantPopup("🎤 સાંભળું છું...", "🗣️ $partial", null, null)
                        }
                    }

                    override fun onResults(results: Bundle?) {
                        isRecognizerBusy = false
                        cleanupRecognizer()
                        val spoken = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                            ?.firstOrNull()?.trim() ?: ""

                        if (spoken.isNotEmpty()) {
                            handleSpokenText(spoken)
                        } else if (isWakeWordEnabled && !isSpeaking) {
                            handler.postDelayed({ startSilentVadGate() }, 500L)
                        }
                    }

                    override fun onEvent(eventType: Int, params: Bundle?) {}
                })

                val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE, "gu-IN")
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, "gu-IN")
                    putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                    putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 2000L)
                    putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 1800L)
                }
                isRecognizerBusy = true
                speechRecognizer?.startListening(intent)
            } catch (e: Exception) {
                isRecognizerBusy = false
                if (isWakeWordEnabled && !isSpeaking) {
                    handler.postDelayed({ startSilentVadGate() }, 1000L)
                }
            }
        }
    }

    private fun handleSpokenText(spoken: String) {
        val lower = spoken.lowercase()

        if (isListeningForCommand) {
            isListeningForCommand = false
            executeFullVoiceCommand(spoken)
            return
        }

        val wakeRegex = Regex("(?i)(pari|bari|hari|પરી|ભરી|ફરી|બરી|હરી)")
        if (wakeRegex.containsMatchIn(lower)) {
            val commandAfterWake = spoken
                .replace(Regex("(?i)(hi|hey|hello|હાય|હા|હે|ભાઈ|આઈ)?\\s*(pari|bari|hari|પરી|ભરી|ફરી|બરી|હરી)"), "")
                .trim()

            if (commandAfterWake.length > 2) {
                executeFullVoiceCommand(commandAfterWake)
            } else {
                val greet = if (VoiceConfig.getPersona(this) == "BOY")
                    "હા ભાઈ બોલ, સાંભળું છું!"
                else
                    "હા બોલો ને, હું સાંભળું છું!"
                showAssistantPopup("🎤 સાંભળું છું...", "✨ Hi Pari", greet)
                speakOut(greet) {
                    isListeningForCommand = true
                    startSpeechSilently()
                }
            }
        } else if (isWakeWordEnabled && !isSpeaking) {
            handler.postDelayed({ startSilentVadGate() }, 500L)
        }
    }

    private fun executeFullVoiceCommand(command: String) {
        showAssistantPopup("🧠 વિચારું છું...", "🗣️ $command", "")

        PariBrain.processCommand(
            context = this,
            userMessage = command,
            onStatus = { st -> updateAssistantPopup("🧠 $st", null, null, null) },
            onResult = { reply, steps, source ->
                handler.post {
                    updateAssistantPopup("⚡ $source", "🗣️ $command", reply, "")
                    onChatSync?.invoke(command, reply, if (steps.length() > 0) "$source • ${steps.length()} steps" else source)

                    if (steps.length() > 0) {
                        executeStepSequence(steps) {
                            if (!isSpeaking) scheduleAutoClose(3000L)
                        }
                    }

                    speakOut(reply) {
                        if (steps.length() == 0) scheduleAutoClose(3000L)
                        if (isWakeWordEnabled) handler.postDelayed({ startSilentVadGate() }, 500L)
                    }
                }
            },
            onError = { err ->
                handler.post {
                    updateAssistantPopup("⚠️ Error", "🗣️ $command", err, "")
                    scheduleAutoClose(4000L)
                    if (isWakeWordEnabled) handler.postDelayed({ startSilentVadGate() }, 600L)
                }
            }
        )
    }

    fun executeStepSequence(steps: JSONArray, onAllDone: (() -> Unit)? = null) {
        val total = steps.length()
        if (total == 0) { onAllDone?.invoke(); return }

        fun runStep(index: Int) {
            if (index >= total) {
                updateAssistantPopup("✅ પૂર્ણ!", null, null, "બધા $total સ્ટેપ પૂરા થઈ ગયા!")
                onAllDone?.invoke()
                return
            }

            val currentPkg = rootInActiveWindow?.packageName?.toString() ?: ""
            val step = steps.optJSONObject(index) ?: run { runStep(index + 1); return }
            val action = step.optString("action", "NONE").uppercase()
            val target = step.optString("target", "")

            if (SafetyGuard.isUpiBlocked(currentPkg, target)) {
                updateAssistantPopup("🔒 UPI Lock", "UPI / Banking એપ સેફ્ટી માટે લોક છે.", "", "")
                onAllDone?.invoke()
                return
            }

            updateAssistantPopup("⚡ કામ ચાલુ છે...", null, null, "Step ${index + 1}/$total: $action ($target)")

            when (action) {
                "NONE" -> runStep(index + 1)
                "OPEN_APP" -> {
                    openApp(target)
                    handler.postDelayed({ runStep(index + 1) }, 2400L)
                }
                "WAIT" -> {
                    handler.postDelayed({ runStep(index + 1) }, target.toLongOrNull() ?: 1500L)
                }
                "CLICK" -> {
                    clickTargetWithRetry(target, longClick = false, retriesLeft = 4) {
                        handler.postDelayed({ runStep(index + 1) }, 1000L)
                    }
                }
                "LONG_CLICK" -> {
                    clickTargetWithRetry(target, longClick = true, retriesLeft = 3) {
                        handler.postDelayed({ runStep(index + 1) }, 1000L)
                    }
                }
                "TYPE" -> {
                    typeTextSmart(target)
                    handler.postDelayed({ runStep(index + 1) }, 800L)
                }
                "SUBMIT" -> {
                    submitInputSmart()
                    handler.postDelayed({ runStep(index + 1) }, 1200L)
                }
                "SCROLL_DOWN" -> {
                    val count = (target.toIntOrNull() ?: 1).coerceIn(1, 10)
                    scrollMultiple("DOWN", count) { runStep(index + 1) }
                }
                "SCROLL_UP" -> {
                    val count = (target.toIntOrNull() ?: 1).coerceIn(1, 10)
                    scrollMultiple("UP", count) { runStep(index + 1) }
                }
                "AUTO_SCROLL" -> {
                    startAutoScroll(6000L)
                    runStep(index + 1)
                }
                "STOP_SCROLL" -> {
                    stopAutoScroll()
                    runStep(index + 1)
                }
                "BACK", "HOME", "RECENTS", "NOTIFICATIONS", "QUICK_SETTINGS", "SCREENSHOT", "LOCK_SCREEN" -> {
                    performGlobal(action)
                    handler.postDelayed({ runStep(index + 1) }, 800L)
                }
                "VOLUME_UP", "VOLUME_DOWN", "MUTE" -> {
                    controlVolume(action)
                    handler.postDelayed({ runStep(index + 1) }, 500L)
                }
                "MEDIA_PLAY_PAUSE", "MEDIA_NEXT" -> {
                    controlMedia(action)
                    handler.postDelayed({ runStep(index + 1) }, 500L)
                }
                "OPEN_SETTINGS" -> {
                    openSystemSettings(target)
                    handler.postDelayed({ runStep(index + 1) }, 1500L)
                }
                "SEARCH_YOUTUBE" -> {
                    startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://www.youtube.com/results?search_query=${Uri.encode(target)}")).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    })
                    handler.postDelayed({ runStep(index + 1) }, 2200L)
                }
                "SEARCH_GOOGLE" -> {
                    startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://www.google.com/search?q=${Uri.encode(target)}")).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    })
                    handler.postDelayed({ runStep(index + 1) }, 2200L)
                }
                "CALL" -> {
                    startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:$target")).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    })
                    handler.postDelayed({ runStep(index + 1) }, 1200L)
                }
                else -> runStep(index + 1)
            }
        }
        runStep(0)
    }

    private fun controlVolume(mode: String) {
        val am = getSystemService(AUDIO_SERVICE) as AudioManager
        when (mode) {
            "VOLUME_UP" -> am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_RAISE, AudioManager.FLAG_SHOW_UI)
            "VOLUME_DOWN" -> am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_LOWER, AudioManager.FLAG_SHOW_UI)
            "MUTE" -> am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_TOGGLE_MUTE, AudioManager.FLAG_SHOW_UI)
        }
    }

    private fun controlMedia(mode: String) {
        val am = getSystemService(AUDIO_SERVICE) as AudioManager
        val keyCode = if (mode == "MEDIA_NEXT") KeyEvent.KEYCODE_MEDIA_NEXT else KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE
        am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, keyCode))
        am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, keyCode))
    }

    private fun openSystemSettings(section: String) {
        val action = when (section.lowercase()) {
            "wifi" -> Settings.ACTION_WIFI_SETTINGS
            "bluetooth" -> Settings.ACTION_BLUETOOTH_SETTINGS
            "display" -> Settings.ACTION_DISPLAY_SETTINGS
            else -> Settings.ACTION_SETTINGS
        }
        startActivity(Intent(action).apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) })
    }

    private fun clickTargetWithRetry(targetText: String, longClick: Boolean, retriesLeft: Int, onStepContinue: () -> Unit) {
        val root = rootInActiveWindow
        val pkg = root?.packageName?.toString() ?: ""
        if (SafetyGuard.isUpiBlocked(pkg, targetText)) {
            onStepContinue()
            return
        }
        val matched = findMatchingNode(root, expandAliases(targetText))
        if (matched != null) {
            var clickable: AccessibilityNodeInfo? = matched
            while (clickable != null && !clickable.isClickable) clickable = clickable.parent
            val act = if (longClick) AccessibilityNodeInfo.ACTION_LONG_CLICK else AccessibilityNodeInfo.ACTION_CLICK
            val ok = clickable?.performAction(act) == true
            if (!ok) {
                val rect = Rect()
                matched.getBoundsInScreen(rect)
                if (!rect.isEmpty) tapAt(rect.exactCenterX(), rect.exactCenterY(), if (longClick) 600L else 60L)
            }
            onStepContinue()
        } else if (retriesLeft > 0) {
            handler.postDelayed({ clickTargetWithRetry(targetText, longClick, retriesLeft - 1, onStepContinue) }, 750L)
        } else {
            onStepContinue()
        }
    }

    private fun scrollMultiple(direction: String, count: Int, onDone: () -> Unit) {
        fun doOne(rem: Int) {
            if (rem <= 0) { onDone(); return }
            scrollScreen(direction)
            handler.postDelayed({ doOne(rem - 1) }, 1300L)
        }
        doOne(count)
    }

    fun getScreenSummary(): String {
        val root = rootInActiveWindow ?: return ""
        val items = mutableListOf<String>()
        collectScreenLabels(root, items)
        return items.distinct().take(25).joinToString(", ")
    }

    private fun collectScreenLabels(node: AccessibilityNodeInfo?, out: MutableList<String>) {
        if (node == null || out.size >= 25) return
        val t = node.text?.toString()?.trim()
        val d = node.contentDescription?.toString()?.trim()
        if (!t.isNullOrEmpty() && t.length <= 30) out.add(t)
        if (!d.isNullOrEmpty() && d.length <= 30) out.add(d)
        for (i in 0 until node.childCount) collectScreenLabels(node.getChild(i), out)
    }

    private fun expandAliases(raw: String): List<String> {
        val q = raw.lowercase().trim()
        return when {
            q.contains("reel") || q.contains("રીલ") -> listOf("reels", "reel", "રીલ્સ")
            q.contains("search") || q.contains("શોધ") -> listOf("search", "explore", "search and explore")
            q.contains("like") || q.contains("લાઈક") -> listOf("like", "heart")
            q.contains("home") || q.contains("હોમ") -> listOf("home")
            q.contains("profile") || q.contains("પ્રોફાઇલ") -> listOf("profile")
            q.contains("send") || q.contains("મોકલ") -> listOf("send")
            else -> listOf(q)
        }
    }

    private fun findMatchingNode(node: AccessibilityNodeInfo?, queries: List<String>): AccessibilityNodeInfo? {
        if (node == null) return null
        val t = node.text?.toString()?.lowercase()?.trim() ?: ""
        val d = node.contentDescription?.toString()?.lowercase()?.trim() ?: ""
        for (q in queries) {
            if ((t.isNotEmpty() && (t == q || t.contains(q))) ||
                (d.isNotEmpty() && (d == q || d.contains(q)))) return node
        }
        for (i in 0 until node.childCount) {
            val found = findMatchingNode(node.getChild(i), queries)
            if (found != null) return found
        }
        return null
    }

    private fun tapAt(x: Float, y: Float, durationMs: Long = 60L) {
        val path = Path().apply { moveTo(x, y) }
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0, durationMs))
            .build()
        dispatchGesture(gesture, null, null)
    }

    private fun typeTextSmart(text: String): Boolean {
        val root = rootInActiveWindow ?: return false
        val targetNode = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT) ?: findEditableNode(root) ?: return false
        targetNode.performAction(AccessibilityNodeInfo.ACTION_CLICK)
        val args = Bundle().apply { putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text) }
        return targetNode.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
    }

    private fun findEditableNode(node: AccessibilityNodeInfo?): AccessibilityNodeInfo? {
        if (node == null) return null
        if (node.isEditable) return node
        for (i in 0 until node.childCount) {
            val found = findEditableNode(node.getChild(i))
            if (found != null) return found
        }
        return null
    }

    private fun submitInputSmart() {
        val root = rootInActiveWindow ?: return
        val focused = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && focused != null) {
            focused.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER.id)
        }
    }

    fun scrollScreen(direction: String): Boolean {
        val dm = resources.displayMetrics
        val x = dm.widthPixels * 0.5f
        val startY = if (direction == "DOWN") dm.heightPixels * 0.80f else dm.heightPixels * 0.22f
        val endY = if (direction == "DOWN") dm.heightPixels * 0.22f else dm.heightPixels * 0.80f
        val path = Path().apply { moveTo(x, startY); lineTo(x, endY) }
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0, 200))
            .build()
        return dispatchGesture(gesture, null, null)
    }

    fun startAutoScroll(intervalMs: Long = 6000L) {
        stopAutoScroll()
        autoScrollRunnable = object : Runnable {
            override fun run() {
                scrollScreen("DOWN")
                handler.postDelayed(this, intervalMs)
            }
        }
        handler.postDelayed(autoScrollRunnable!!, 1000L)
    }

    fun stopAutoScroll() {
        autoScrollRunnable?.let { handler.removeCallbacks(it) }
        autoScrollRunnable = null
    }

    fun performGlobal(actionType: String): Boolean {
        return when (actionType) {
            "BACK" -> performGlobalAction(GLOBAL_ACTION_BACK)
            "HOME" -> performGlobalAction(GLOBAL_ACTION_HOME)
            "RECENTS" -> performGlobalAction(GLOBAL_ACTION_RECENTS)
            "NOTIFICATIONS" -> performGlobalAction(GLOBAL_ACTION_NOTIFICATIONS)
            "QUICK_SETTINGS" -> performGlobalAction(GLOBAL_ACTION_QUICK_SETTINGS)
            "SCREENSHOT" -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) performGlobalAction(GLOBAL_ACTION_TAKE_SCREENSHOT) else false
            "LOCK_SCREEN" -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) performGlobalAction(GLOBAL_ACTION_LOCK_SCREEN) else false
            else -> false
        }
    }

    fun openApp(appName: String): Boolean {
        if (SafetyGuard.isUpiBlocked("", appName)) return false
        val pm = packageManager
        val intent = Intent(Intent.ACTION_MAIN, null).apply { addCategory(Intent.CATEGORY_LAUNCHER) }
        val apps = pm.queryIntentActivities(intent, 0)
        val query = appName.lowercase().trim()
        for (app in apps) {
            val label = app.loadLabel(pm).toString().lowercase()
            val pkg = app.activityInfo.packageName
            if ((label.contains(query) || query.contains(label)) && !SafetyGuard.isUpiBlocked(pkg, label)) {
                val launchIntent = pm.getLaunchIntentForPackage(pkg)
                if (launchIntent != null) {
                    launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    startActivity(launchIntent)
                    return true
                }
            }
        }
        return false
    }

    fun speakOut(text: String, onDone: () -> Unit) {
        isSpeaking = true
        stopSilentVadGate()
        cleanupRecognizer()

        val prefs = getSharedPreferences("MyAIPrefs", Context.MODE_PRIVATE)
        val elevenKey = prefs.getString("eleven_key", "") ?: ""
        val selectedVoiceId = VoiceConfig.getSelectedVoiceId(this)

        if (elevenKey.isEmpty()) {
            tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "pari_tts")
            handler.postDelayed({ isSpeaking = false; onDone() }, 2200L)
            return
        }

        val json = JSONObject().apply {
            put("text", text)
            put("model_id", "eleven_flash_v2_5")
            put("voice_settings", JSONObject().apply {
                put("stability", 0.30)
                put("similarity_boost", 0.82)
                put("style", 0.72)
                put("use_speaker_boost", true)
            })
        }

        val body = json.toString().toRequestBody("application/json".toMediaType())
        val request = Request.Builder()
            .url("https://api.elevenlabs.io/v1/text-to-speech/$selectedVoiceId")
            .addHeader("xi-api-key", elevenKey)
            .addHeader("Accept", "audio/mpeg")
            .post(body)
            .build()

        httpClient.newCall(request).enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                handler.post {
                    tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "pari_tts")
                    isSpeaking = false
                    onDone()
                }
            }

            override fun onResponse(call: Call, response: Response) {
                if (!response.isSuccessful) {
                    handler.post {
                        tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "pari_tts")
                        isSpeaking = false
                        onDone()
                    }
                    return
                }
                val audioBytes = response.body?.bytes()
                if (audioBytes != null) {
                    try {
                        val tempFile = File(cacheDir, "pari_voice.mp3")
                        FileOutputStream(tempFile).use { it.write(audioBytes) }
                        handler.post {
                            mediaPlayer?.release()
                            mediaPlayer = MediaPlayer().apply {
                                setDataSource(tempFile.absolutePath)
                                setOnCompletionListener { isSpeaking = false; onDone() }
                                prepare()
                                start()
                            }
                        }
                    } catch (e: Exception) {
                        handler.post { isSpeaking = false; onDone() }
                    }
                }
            }
        })
    }
}
