package com.myai.agent

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.media.MediaPlayer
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
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import okhttp3.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.Locale

class AIControlService : AccessibilityService(), TextToSpeech.OnInitListener {

    companion object {
        var instance: AIControlService? = null
        var isWakeWordEnabled: Boolean = false
        var onChatSync: ((userMsg: String, pariReply: String, actionTag: String?) -> Unit)? = null
        var onStateChange: (() -> Unit)? = null
    }

    private val VOICE_ID = "RDWdsTU6N02BFftbIEAp"
    private val httpClient = OkHttpClient()
    private val handler = Handler(Looper.getMainLooper())

    private var windowManager: WindowManager? = null
    private var miniPillView: LinearLayout? = null
    private var assistantPopupView: LinearLayout? = null

    // Popup UI Elements
    private var tvPopupStatus: TextView? = null
    private var tvPopupUserText: TextView? = null
    private var tvPopupReplyText: TextView? = null
    private var tvPopupStepText: TextView? = null
    private var safetyButtonRow: LinearLayout? = null
    private var btnSafetyYes: TextView? = null
    private var btnSafetyNo: TextView? = null

    private var speechRecognizer: SpeechRecognizer? = null
    private var tts: TextToSpeech? = null
    private var mediaPlayer: MediaPlayer? = null

    private var isListeningForCommand = false
    private var isSpeaking = false
    private var autoScrollRunnable: Runnable? = null
    private var autoClosePopupRunnable: Runnable? = null

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        tts = TextToSpeech(this, this)
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager

        val prefs = getSharedPreferences("MyAIPrefs", Context.MODE_PRIVATE)
        isWakeWordEnabled = prefs.getBoolean("wake_word_enabled", false)

        showMiniPill()
        if (isWakeWordEnabled) {
            startBackgroundWakeListening()
        }
        onStateChange?.invoke()
        Log.d("AIControlService", "Pari Full Service Connected")
    }

    override fun onUnbind(intent: Intent?): Boolean {
        stopAutoScroll()
        destroyRecognizer()
        removeMiniPill()
        hideAssistantPopup()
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

    fun setWakeWordActive(enabled: Boolean) {
        isWakeWordEnabled = enabled
        getSharedPreferences("MyAIPrefs", Context.MODE_PRIVATE)
            .edit().putBoolean("wake_word_enabled", enabled).apply()
        onStateChange?.invoke()

        if (enabled) {
            isListeningForCommand = false
            startBackgroundWakeListening()
        } else {
            isListeningForCommand = false
            destroyRecognizer()
        }
    }

    fun triggerAssistantPopupManually() {
        handler.post {
            stopAutoScroll()
            cancelAutoClose()
            showAssistantPopup("🎤 સાંભળું છું...", "બોલો, શું કામ કરું?", "")
            isListeningForCommand = true
            startRecognizerInternal()
        }
    }

    // --- 1. Small Floating Trigger Pill ---
    fun showMiniPill() {
        if (miniPillView != null) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !Settings.canDrawOverlays(this)) return

        try {
            val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
            else @Suppress("DEPRECATION") WindowManager.LayoutParams.TYPE_PHONE

            val params = WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                type,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
                PixelFormat.TRANSLUCENT
            ).apply {
                gravity = Gravity.CENTER_VERTICAL or Gravity.END
                x = 12
                y = -120
            }

            val pill = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(22, 14, 22, 14)
                background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = 50f
                    setColor(Color.parseColor("#E60F172A"))
                    setStroke(3, Color.parseColor("#A855F7"))
                }
                setOnClickListener { triggerAssistantPopupManually() }
            }

            val label = TextView(this).apply {
                text = "✨ Pari"
                textSize = 13f
                setTypeface(null, Typeface.BOLD)
                setTextColor(Color.WHITE)
            }

            pill.addView(label)
            windowManager?.addView(pill, params)
            miniPillView = pill
        } catch (e: Exception) {
            Log.e("AIControlService", "MiniPill error: ${e.message}")
        }
    }

    private fun removeMiniPill() {
        try {
            miniPillView?.let { windowManager?.removeView(it) }
            miniPillView = null
        } catch (_: Exception) {}
    }

    // --- 2. Google-Assistant-Style Bottom Sheet Popup ---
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

            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(18), dp(14), dp(18), dp(16))
                background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadii = floatArrayOf(dp(26).toFloat(), dp(26).toFloat(), dp(26).toFloat(), dp(26).toFloat(), 0f, 0f, 0f, 0f)
                    setColor(Color.parseColor("#F50B1120"))
                    setStroke(dp(2), Color.parseColor("#8B5CF6"))
                }
            }

            // Top Header Row
            val topRow = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }

            val title = TextView(this).apply {
                text = "✨ Pari AI"
                textSize = 17f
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

            // User Speech Text
            tvPopupUserText = TextView(this).apply {
                text = userText
                textSize = 15f
                setTypeface(null, Typeface.BOLD)
                setTextColor(Color.parseColor("#E2E8F0"))
                setPadding(0, dp(10), 0, dp(4))
            }

            // Pari Reply Text
            tvPopupReplyText = TextView(this).apply {
                text = replyText
                textSize = 15f
                setTextColor(Color.parseColor("#C084FC"))
                setPadding(0, dp(2), 0, dp(6))
                visibility = if (replyText.isEmpty()) View.GONE else View.VISIBLE
            }

            // Step Progress Text
            tvPopupStepText = TextView(this).apply {
                text = ""
                textSize = 12f
                setTextColor(Color.parseColor("#38BDF8"))
                setPadding(0, dp(2), 0, dp(8))
                visibility = View.GONE
            }

            // Safety Confirmation Row (Hidden unless needed)
            safetyButtonRow = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER
                setPadding(0, dp(6), 0, dp(8))
                visibility = View.GONE
            }

            btnSafetyYes = TextView(this).apply {
                text = "✅ હા, કરો"
                textSize = 14f
                setTypeface(null, Typeface.BOLD)
                setTextColor(Color.WHITE)
                gravity = Gravity.CENTER
                setPadding(dp(18), dp(10), dp(18), dp(10))
                background = GradientDrawable().apply {
                    cornerRadius = dp(16).toFloat()
                    setColor(Color.parseColor("#16A34A"))
                }
            }

            btnSafetyNo = TextView(this).apply {
                text = "❌ ના, રોકો"
                textSize = 14f
                setTypeface(null, Typeface.BOLD)
                setTextColor(Color.WHITE)
                gravity = Gravity.CENTER
                setPadding(dp(18), dp(10), dp(18), dp(10))
                background = GradientDrawable().apply {
                    cornerRadius = dp(16).toFloat()
                    setColor(Color.parseColor("#DC2626"))
                }
            }

            val yesParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(8) }
            val noParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            safetyButtonRow?.addView(btnSafetyYes, yesParams)
            safetyButtonRow?.addView(btnSafetyNo, noParams)

            // Bottom Google-like Glowing Gradient Wave Bar + Mic Tap
            val waveBar = TextView(this).apply {
                text = "🎤  Tap to speak again"
                textSize = 13f
                setTypeface(null, Typeface.BOLD)
                setTextColor(Color.WHITE)
                gravity = Gravity.CENTER
                setPadding(dp(12), dp(10), dp(12), dp(10))
                background = GradientDrawable(
                    GradientDrawable.Orientation.LEFT_RIGHT,
                    intArrayOf(
                        Color.parseColor("#2563EB"),
                        Color.parseColor("#9333EA"),
                        Color.parseColor("#EC4899"),
                        Color.parseColor("#06B6D4")
                    )
                ).apply { cornerRadius = dp(20).toFloat() }
                setOnClickListener { triggerAssistantPopupManually() }
            }

            card.addView(topRow)
            card.addView(tvPopupUserText)
            card.addView(tvPopupReplyText)
            card.addView(tvPopupStepText)
            card.addView(safetyButtonRow)
            card.addView(waveBar)

            windowManager?.addView(card, params)
            assistantPopupView = card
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

    private fun showSafetyInPopup(question: String, onYes: () -> Unit) {
        handler.post {
            cancelAutoClose()
            showAssistantPopup("⚠️ Safety Lock", question, "પરમિશન આપો તો જ આગળ વધીશ:")
            safetyButtonRow?.visibility = View.VISIBLE
            btnSafetyYes?.setOnClickListener {
                safetyButtonRow?.visibility = View.GONE
                onYes()
            }
            btnSafetyNo?.setOnClickListener {
                safetyButtonRow?.visibility = View.GONE
                updateAssistantPopup("🛑 Blocked", "Action રોકી દેવામાં આવી છે.", "", "")
                scheduleAutoClose(2000L)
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
            safetyButtonRow = null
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

    // --- 3. Continuous Background "Hi Pari" Wake Word Listener ---
    private fun startBackgroundWakeListening() {
        if (!isWakeWordEnabled || isSpeaking) return
        handler.postDelayed({ startRecognizerInternal() }, 300)
    }

    private fun destroyRecognizer() {
        handler.post {
            try {
                speechRecognizer?.cancel()
                speechRecognizer?.destroy()
            } catch (_: Exception) {}
            speechRecognizer = null
        }
    }

    private fun startRecognizerInternal() {
        handler.post {
            if (isSpeaking) return@post
            try {
                destroyRecognizer()
                speechRecognizer = SpeechRecognizer.createSpeechRecognizer(this)
                speechRecognizer?.setRecognitionListener(object : RecognitionListener {
                    override fun onReadyForSpeech(params: Bundle?) {
                        if (isListeningForCommand) {
                            updateAssistantPopup("🎤 સાંભળું છું...", null, null, null)
                        }
                    }
                    override fun onBeginningOfSpeech() {}
                    override fun onRmsChanged(rmsdB: Float) {}
                    override fun onBufferReceived(buffer: ByteArray?) {}
                    override fun onEndOfSpeech() {}

                    override fun onError(error: Int) {
                        if (isListeningForCommand) {
                            isListeningForCommand = false
                            updateAssistantPopup("● Ready", "કંઈ સંભળાયું નહીં, ફરી ટ્રાય કરો.", null, null)
                            scheduleAutoClose(2500L)
                        }
                        if (isWakeWordEnabled && !isSpeaking) {
                            handler.postDelayed({ startRecognizerInternal() }, 700)
                        }
                    }

                    override fun onPartialResults(partialResults: Bundle?) {
                        val partial = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
                        if (!partial.isNullOrEmpty() && isListeningForCommand) {
                            updateAssistantPopup("🎤 બોલો...", "🗣️ $partial", null, null)
                        }
                    }

                    override fun onResults(results: Bundle?) {
                        val spoken = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                            ?.firstOrNull()?.trim() ?: ""

                        if (spoken.isNotEmpty()) {
                            handleSpokenText(spoken)
                        } else if (isWakeWordEnabled && !isSpeaking) {
                            handler.postDelayed({ startRecognizerInternal() }, 400)
                        }
                    }

                    override fun onEvent(eventType: Int, params: Bundle?) {}
                })

                val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE, "gu-IN")
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, "gu-IN")
                    putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                }
                speechRecognizer?.startListening(intent)
            } catch (e: Exception) {
                Log.e("AIControlService", "Recognizer start failed: ${e.message}")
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

        // Wake Word Check ("Hi Pari" / "Hey Pari" / "Pari" / "હાય પરી" / "ભરી")
        if (Regex("(?i)(pari|પરી|ભરી|ફરી)").containsMatchIn(lower)) {
            val commandAfterWake = spoken
                .replace(Regex("(?i)(hi|hey|hello|હાય|હા|હે)?\\s*(pari|પરી|ભરી|ફરી)"), "")
                .trim()

            if (commandAfterWake.length > 2) {
                executeFullVoiceCommand(commandAfterWake)
            } else {
                // Google Assistant style popup pops up immediately!
                val greet = "હા બોલો ને, હું સાંભળું છું!"
                showAssistantPopup("🎤 સાંભળું છું...", "✨ Hi Pari", greet)
                speakOut(greet) {
                    isListeningForCommand = true
                    startRecognizerInternal()
                }
            }
        } else if (isWakeWordEnabled && !isSpeaking) {
            handler.postDelayed({ startRecognizerInternal() }, 400)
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
                        if (isWakeWordEnabled) startBackgroundWakeListening()
                    }
                }
            },
            onError = { err ->
                handler.post {
                    updateAssistantPopup("⚠️ Error", "🗣️ $command", err, "")
                    scheduleAutoClose(4000L)
                    if (isWakeWordEnabled) startBackgroundWakeListening()
                }
            }
        )
    }

    // --- 4. Smart Multi-Step Executor with Retry ---
    fun executeStepSequence(steps: JSONArray, onAllDone: (() -> Unit)? = null) {
        val total = steps.length()
        if (total == 0) {
            onAllDone?.invoke()
            return
        }

        fun runStep(index: Int) {
            if (index >= total) {
                updateAssistantPopup("✅ પૂર્ણ!", null, null, "બધા $total સ્ટેપ પૂરા થઈ ગયા!")
                onAllDone?.invoke()
                return
            }

            val step = steps.optJSONObject(index) ?: run { runStep(index + 1); return }
            val action = step.optString("action", "NONE").uppercase()
            val target = step.optString("target", "")

            updateAssistantPopup("⚡ કામ ચાલુ છે...", null, null, "Step ${index + 1}/$total: $action ($target)")

            when (action) {
                "NONE" -> runStep(index + 1)
                "OPEN_APP" -> {
                    openApp(target)
                    handler.postDelayed({ runStep(index + 1) }, 2400L)
                }
                "WAIT" -> {
                    val ms = target.toLongOrNull() ?: 1500L
                    handler.postDelayed({ runStep(index + 1) }, ms)
                }
                "CLICK" -> {
                    clickTargetWithRetry(target, retriesLeft = 4) {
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
                    scrollMultiple("DOWN", count) {
                        runStep(index + 1)
                    }
                }
                "SCROLL_UP" -> {
                    val count = (target.toIntOrNull() ?: 1).coerceIn(1, 10)
                    scrollMultiple("UP", count) {
                        runStep(index + 1)
                    }
                }
                "AUTO_SCROLL" -> {
                    startAutoScroll(6000L)
                    runStep(index + 1)
                }
                "STOP_SCROLL" -> {
                    stopAutoScroll()
                    runStep(index + 1)
                }
                "BACK", "HOME", "RECENTS", "NOTIFICATIONS" -> {
                    performGlobal(action)
                    handler.postDelayed({ runStep(index + 1) }, 800L)
                }
                "SEARCH_YOUTUBE" -> {
                    val i = Intent(Intent.ACTION_VIEW, Uri.parse("https://www.youtube.com/results?search_query=${Uri.encode(target)}")).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    startActivity(i)
                    handler.postDelayed({ runStep(index + 1) }, 2200L)
                }
                "SEARCH_GOOGLE" -> {
                    val i = Intent(Intent.ACTION_VIEW, Uri.parse("https://www.google.com/search?q=${Uri.encode(target)}")).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    startActivity(i)
                    handler.postDelayed({ runStep(index + 1) }, 2200L)
                }
                "CALL" -> {
                    val i = Intent(Intent.ACTION_DIAL, Uri.parse("tel:$target")).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    startActivity(i)
                    handler.postDelayed({ runStep(index + 1) }, 1200L)
                }
                else -> runStep(index + 1)
            }
        }

        runStep(0)
    }

    private fun clickTargetWithRetry(targetText: String, retriesLeft: Int, onStepContinue: () -> Unit) {
        val root = rootInActiveWindow
        val pkg = root?.packageName?.toString() ?: ""
        val aliases = expandAliases(targetText)
        val matched = findMatchingNode(root, aliases)

        if (matched != null) {
            val doClick = {
                var clickable: AccessibilityNodeInfo? = matched
                while (clickable != null && !clickable.isClickable) {
                    clickable = clickable.parent
                }
                val ok = clickable?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true
                if (!ok) {
                    val rect = Rect()
                    matched.getBoundsInScreen(rect)
                    if (!rect.isEmpty) tapAt(rect.exactCenterX(), rect.exactCenterY())
                }
                onStepContinue()
            }

            if (SafetyGuard.needsConfirmation(pkg, targetText)) {
                showSafetyInPopup("Pari '$targetText' par click karva mange che.") {
                    doClick()
                }
            } else {
                doClick()
            }
        } else if (retriesLeft > 0) {
            handler.postDelayed({
                clickTargetWithRetry(targetText, retriesLeft - 1, onStepContinue)
            }, 750L)
        } else {
            onStepContinue()
        }
    }

    private fun scrollMultiple(direction: String, count: Int, onDone: () -> Unit) {
        fun doOne(rem: Int) {
            if (rem <= 0) {
                onDone()
                return
            }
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
        for (i in 0 until node.childCount) {
            collectScreenLabels(node.getChild(i), out)
        }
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
                (d.isNotEmpty() && (d == q || d.contains(q)))) {
                return node
            }
        }
        for (i in 0 until node.childCount) {
            val found = findMatchingNode(node.getChild(i), queries)
            if (found != null) return found
        }
        return null
    }

    private fun tapAt(x: Float, y: Float) {
        val path = Path().apply { moveTo(x, y) }
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0, 60))
            .build()
        dispatchGesture(gesture, null, null)
    }

    private fun typeTextSmart(text: String): Boolean {
        val root = rootInActiveWindow ?: return false
        val targetNode = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT) ?: findEditableNode(root) ?: return false
        targetNode.performAction(AccessibilityNodeInfo.ACTION_CLICK)
        val args = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
        }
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

        val path = Path().apply {
            moveTo(x, startY)
            lineTo(x, endY)
        }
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
            else -> false
        }
    }

    fun openApp(appName: String): Boolean {
        val pm = packageManager
        val intent = Intent(Intent.ACTION_MAIN, null).apply {
            addCategory(Intent.CATEGORY_LAUNCHER)
        }
        val apps = pm.queryIntentActivities(intent, 0)
        val query = appName.lowercase().trim()

        for (app in apps) {
            val label = app.loadLabel(pm).toString().lowercase()
            if (label.contains(query) || query.contains(label)) {
                val launchIntent = pm.getLaunchIntentForPackage(app.activityInfo.packageName)
                if (launchIntent != null) {
                    launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    startActivity(launchIntent)
                    return true
                }
            }
        }
        return false
    }

    // --- 5. Expressive ElevenLabs / Gujarati TTS Voice ---
    fun speakOut(text: String, onDone: () -> Unit) {
        isSpeaking = true
        destroyRecognizer()

        val prefs = getSharedPreferences("MyAIPrefs", Context.MODE_PRIVATE)
        val elevenKey = prefs.getString("eleven_key", "") ?: ""

        if (elevenKey.isEmpty()) {
            tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "pari_tts")
            handler.postDelayed({
                isSpeaking = false
                onDone()
            }, 2200L)
            return
        }

        val json = JSONObject().apply {
            put("text", text)
            put("model_id", "eleven_flash_v2_5")
            put("voice_settings", JSONObject().apply {
                put("stability", 0.32)
                put("similarity_boost", 0.80)
                put("style", 0.70)
                put("use_speaker_boost", true)
            })
        }

        val body = json.toString().toRequestBody("application/json".toMediaType())
        val request = Request.Builder()
            .url("https://api.elevenlabs.io/v1/text-to-speech/$VOICE_ID")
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
                                setOnCompletionListener {
                                    isSpeaking = false
                                    onDone()
                                }
                                prepare()
                                start()
                            }
                        }
                    } catch (e: Exception) {
                        handler.post {
                            isSpeaking = false
                            onDone()
                        }
                    }
                }
            }
        })
    }
}
