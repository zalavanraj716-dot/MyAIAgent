package com.myai.agent

import android.Manifest
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.*
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat

class MainActivity : AppCompatActivity() {

    private lateinit var chatContainer: LinearLayout
    private lateinit var scrollView: ScrollView
    private lateinit var inputBox: EditText
    private lateinit var btnPerm: TextView
    private lateinit var btnOverlay: TextView
    private lateinit var btnApiKey: TextView
    private lateinit var btnWakeWord: TextView
    private lateinit var btnMic: TextView
    private lateinit var statusPill: TextView

    private var localRecognizer: SpeechRecognizer? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        supportActionBar?.hide()
        window.statusBarColor = Color.parseColor("#0B0F1A")
        window.navigationBarColor = Color.parseColor("#0B0F1A")

        requestAllPermissions()

        AIControlService.onChatSync = { userMsg, pariReply, actionTag ->
            runOnUiThread {
                addBubble("🎤 $userMsg", isUser = true)
                addBubble(pariReply, isUser = false)
                if (!actionTag.isNullOrEmpty()) {
                    addBubble("⚡ $actionTag", isUser = false, isAction = true)
                }
            }
        }

        AIControlService.onStateChange = {
            runOnUiThread { refreshAllStatuses() }
        }

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(Color.parseColor("#0B0F1A"), Color.parseColor("#131B2E"))
            )
            setPadding(dp(12), dp(14), dp(12), dp(12))
        }

        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(4), dp(4), dp(4), dp(10))
        }

        val titleBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }

        val appTitle = TextView(this).apply {
            text = "✨ Pari AI"
            textSize = 22f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.WHITE)
        }

        val appSub = TextView(this).apply {
            text = "Always-Ready Gujarati AI Agent"
            textSize = 12f
            setTextColor(Color.parseColor("#94A3B8"))
        }

        titleBox.addView(appTitle)
        titleBox.addView(appSub)

        statusPill = TextView(this).apply {
            text = "● Ready"
            textSize = 12f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.parseColor("#38BDF8"))
            setPadding(dp(12), dp(6), dp(12), dp(6))
            background = makePill("#1E293B", "#38BDF8", 20f)
        }

        header.addView(titleBox)
        header.addView(statusPill)

        val controlBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, dp(10))
        }

        btnPerm = makeStatusButton("🔴 Access") {
            Toast.makeText(this, "Installed Apps -> Pari AI -> ON karo", Toast.LENGTH_LONG).show()
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        }

        btnOverlay = makeStatusButton("🔴 Float") {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !Settings.canDrawOverlays(this)) {
                Toast.makeText(this, "Pari AI ne Display Over Other Apps allow karo", Toast.LENGTH_LONG).show()
                startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
            } else {
                AIControlService.instance?.showMiniPill()
                Toast.makeText(this, "Floating Button Active!", Toast.LENGTH_SHORT).show()
                refreshAllStatuses()
            }
        }

        btnApiKey = makeStatusButton("🔴 Brains") {
            showApiKeyDialog()
        }

        btnWakeWord = makeStatusButton("⚪ Hi Pari") {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO)
                != PackageManager.PERMISSION_GRANTED) {
                requestAllPermissions()
                return@makeStatusButton
            }
            val service = AIControlService.instance
            if (service == null) {
                Toast.makeText(this, "Pehla 'Access' ON karo jethi app bandh hoy to pan Hi Pari chale!", Toast.LENGTH_LONG).show()
                startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
            } else {
                val nextState = !AIControlService.isWakeWordEnabled
                service.setWakeWordActive(nextState)
                Toast.makeText(
                    this,
                    if (nextState) "🟢 Hi Pari ON! Have app bandh hase to pan sambhalse" else "⚪ Hi Pari OFF",
                    Toast.LENGTH_SHORT
                ).show()
                refreshAllStatuses()
            }
        }

        controlBar.addView(btnPerm, makeWeightParams(1f, dp(4)))
        controlBar.addView(btnOverlay, makeWeightParams(1f, dp(4)))
        controlBar.addView(btnApiKey, makeWeightParams(1f, dp(4)))
        controlBar.addView(btnWakeWord, makeWeightParams(1.1f, 0))

        scrollView = ScrollView(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f
            )
            isVerticalScrollBarEnabled = false
        }

        chatContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(4), dp(8), dp(4), dp(8))
        }
        scrollView.addView(chatContainer)

        val bottomBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12), dp(6), dp(8), dp(6))
            background = makePill("#1A233A", "#334155", 28f)
        }

        inputBox = EditText(this).apply {
            hint = "Pari ne aakho command kaho..."
            setHintTextColor(Color.parseColor("#64748B"))
            setTextColor(Color.WHITE)
            textSize = 14f
            background = null
            setPadding(dp(8), dp(8), dp(8), dp(8))
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }

        btnMic = TextView(this).apply {
            text = "🎤"
            textSize = 19f
            gravity = Gravity.CENTER
            isClickable = true
            isFocusable = true
            setPadding(dp(14), dp(9), dp(14), dp(9))
            background = makePill("#3B0764", "#A855F7", 24f)
            addPressEffect(this)
            setOnClickListener { handleMicButtonClick() }
        }

        val btnSend = TextView(this).apply {
            text = "➤"
            textSize = 19f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            isClickable = true
            isFocusable = true
            setPadding(dp(15), dp(9), dp(15), dp(9))
            background = makePill("#2563EB", "#60A5FA", 24f)
            addPressEffect(this)
            setOnClickListener {
                val msg = inputBox.text.toString().trim()
                if (msg.isNotEmpty()) {
                    inputBox.text.clear()
                    sendTextCommand(msg)
                }
            }
        }

        val micParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { marginEnd = dp(6) }

        bottomBar.addView(inputBox)
        bottomBar.addView(btnMic, micParams)
        bottomBar.addView(btnSend)

        root.addView(header)
        root.addView(controlBar)
        root.addView(scrollView)
        root.addView(bottomBar)
        setContentView(root)

        addBubble("નમસ્તે! ઉપર 'Access', 'Float' અને 'Hi Pari' ON કરી દો. પછી એપ બંધ હશે તો પણ 'Hi Pari' બોલતા જ Google જેવું પોપઅપ ખુલશે!", isUser = false)
        refreshAllStatuses()
    }

    private fun handleMicButtonClick() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO)
            != PackageManager.PERMISSION_GRANTED) {
            requestAllPermissions()
            return
        }
        val service = AIControlService.instance
        val canDraw = Build.VERSION.SDK_INT < Build.VERSION_CODES.M || Settings.canDrawOverlays(this)

        if (service != null && canDraw) {
            service.triggerAssistantPopupManually()
        } else {
            // Built-in fallback mic so button ALWAYS works inside app!
            startLocalMicFallback()
        }
    }

    private fun startLocalMicFallback() {
        try {
            localRecognizer?.destroy()
            localRecognizer = SpeechRecognizer.createSpeechRecognizer(this)
            localRecognizer?.setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) {
                    setStatus("Listening...", "#4ADE80")
                    btnMic.text = "🔴"
                }
                override fun onBeginningOfSpeech() {}
                override fun onRmsChanged(rmsdB: Float) {}
                override fun onBufferReceived(buffer: ByteArray?) {}
                override fun onEndOfSpeech() {
                    btnMic.text = "🎤"
                }
                override fun onError(error: Int) {
                    btnMic.text = "🎤"
                    setStatus("Ready", "#38BDF8")
                    Toast.makeText(this@MainActivity, "Fari mic dabavine bolo", Toast.LENGTH_SHORT).show()
                }
                override fun onResults(results: Bundle?) {
                    btnMic.text = "🎤"
                    val spoken = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        ?.firstOrNull()?.trim() ?: ""
                    if (spoken.isNotEmpty()) {
                        sendTextCommand(spoken)
                    } else {
                        setStatus("Ready", "#38BDF8")
                    }
                }
                override fun onPartialResults(partialResults: Bundle?) {}
                override fun onEvent(eventType: Int, params: Bundle?) {}
            })

            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, "gu-IN")
                putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 2000L)
            }
            localRecognizer?.startListening(intent)
        } catch (e: Exception) {
            Toast.makeText(this, "Mic error: ${e.message}", Toast.LENGTH_SHORT).show()
        }
    }

    private fun sendTextCommand(msg: String) {
        addBubble(msg, isUser = true)
        setStatus("Thinking...", "#FACC15")
        PariBrain.processCommand(
            context = this,
            userMessage = msg,
            onStatus = { st -> runOnUiThread { setStatus(st, "#FACC15") } },
            onResult = { reply, steps, source ->
                runOnUiThread {
                    addBubble(reply, isUser = false)
                    if (steps.length() > 0) {
                        addBubble("⚡ $source • ${steps.length()} steps", isUser = false, isAction = true)
                        val service = AIControlService.instance
                        if (service == null) {
                            Toast.makeText(this, "Pehla 'Access' ON karo!", Toast.LENGTH_LONG).show()
                        } else {
                            service.executeStepSequence(steps)
                        }
                    }
                    AIControlService.instance?.speakOut(reply) {
                        runOnUiThread { setStatus("Ready", "#38BDF8") }
                    } ?: setStatus("Ready", "#38BDF8")
                }
            },
            onError = { err ->
                runOnUiThread {
                    setStatus("Error", "#F87171")
                    addBubble("AI Error: $err", isUser = false)
                }
            }
        )
    }

    override fun onResume() {
        super.onResume()
        AIControlService.instance?.showMiniPill()
        refreshAllStatuses()
    }

    private fun refreshAllStatuses() {
        val isAccessOn = AIControlService.instance != null
        btnPerm.text = if (isAccessOn) "🟢 Access" else "🔴 Access"
        btnPerm.setTextColor(Color.parseColor(if (isAccessOn) "#4ADE80" else "#F87171"))
        btnPerm.background = makePill(if (isAccessOn) "#052E16" else "#450A0A", if (isAccessOn) "#22C55E" else "#EF4444", 16f)

        val isOverlayOn = Build.VERSION.SDK_INT < Build.VERSION_CODES.M || Settings.canDrawOverlays(this)
        btnOverlay.text = if (isOverlayOn) "🟢 Float" else "🔴 Float"
        btnOverlay.setTextColor(Color.parseColor(if (isOverlayOn) "#4ADE80" else "#F87171"))
        btnOverlay.background = makePill(if (isOverlayOn) "#052E16" else "#450A0A", if (isOverlayOn) "#22C55E" else "#EF4444", 16f)

        val prefs = getSharedPreferences("MyAIPrefs", Context.MODE_PRIVATE)
        var count = 0
        if (!prefs.getString("groq_key", "").isNullOrEmpty()) count++
        if (!prefs.getString("gemini_key", "").isNullOrEmpty()) count++
        if (!prefs.getString("openrouter_key", "").isNullOrEmpty()) count++
        if (!prefs.getString("eleven_key", "").isNullOrEmpty()) count++

        btnApiKey.text = if (count >= 2) "🟢 $count/4" else if (count == 1) "🟡 1/4" else "🔴 0/4"
        btnApiKey.setTextColor(Color.parseColor(if (count >= 2) "#4ADE80" else if (count == 1) "#FACC15" else "#F87171"))
        btnApiKey.background = makePill(
            if (count >= 2) "#052E16" else if (count == 1) "#422006" else "#450A0A",
            if (count >= 2) "#22C55E" else if (count == 1) "#EAB308" else "#EF4444",
            16f
        )

        val wakeOn = AIControlService.isWakeWordEnabled && isAccessOn
        btnWakeWord.text = if (wakeOn) "🟢 Hi Pari" else "⚪ Hi Pari"
        btnWakeWord.setTextColor(Color.parseColor(if (wakeOn) "#4ADE80" else "#CBD5E1"))
        btnWakeWord.background = makePill(if (wakeOn) "#052E16" else "#1E293B", if (wakeOn) "#22C55E" else "#475569", 16f)
    }

    private fun setStatus(text: String, colorHex: String) {
        statusPill.text = "● $text"
        statusPill.setTextColor(Color.parseColor(colorHex))
        statusPill.background = makePill("#1E293B", colorHex, 20f)
    }

    private fun addBubble(message: String, isUser: Boolean, isAction: Boolean = false) {
        val wrapper = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = when {
                isAction -> Gravity.CENTER
                isUser -> Gravity.END
                else -> Gravity.START
            }
            setPadding(0, dp(4), 0, dp(4))
        }

        val bubble = TextView(this).apply {
            text = message
            textSize = if (isAction) 11f else 15f
            setTextColor(if (isAction) Color.parseColor("#38BDF8") else Color.WHITE)
            setPadding(dp(14), dp(10), dp(14), dp(10))
            maxWidth = (resources.displayMetrics.widthPixels * 0.78).toInt()
            background = when {
                isAction -> makePill("#0F172A", "#0284C7", 14f)
                isUser -> makePill("#2563EB", "#60A5FA", 18f)
                else -> makePill("#1E293B", "#334155", 18f)
            }
        }

        wrapper.addView(bubble)
        chatContainer.addView(wrapper)
        scrollView.post { scrollView.fullScroll(View.FOCUS_DOWN) }
    }

    private fun showApiKeyDialog() {
        val prefs = getSharedPreferences("MyAIPrefs", Context.MODE_PRIVATE)
        val scroll = ScrollView(this)
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(14), dp(20), dp(8))
        }

        val geminiInput = EditText(this).apply {
            hint = "AIza... (Fastest + Best Gujarati Hav-Bhav)"
            setText(prefs.getString("gemini_key", ""))
        }
        val groqInput = EditText(this).apply {
            hint = "gsk_... (Fast Action Brain)"
            setText(prefs.getString("groq_key", ""))
        }
        val openRouterInput = EditText(this).apply {
            hint = "sk-or-... (Backup Free Brain)"
            setText(prefs.getString("openrouter_key", ""))
        }
        val elevenInput = EditText(this).apply {
            hint = "sk_... (Pari Real Girl Voice)"
            setText(prefs.getString("eleven_key", ""))
        }

        layout.addView(TextView(this).apply { text = "1. Google Gemini API Key (Fastest):" })
        layout.addView(geminiInput)
        layout.addView(TextView(this).apply { text = "\n2. Groq API Key:" })
        layout.addView(groqInput)
        layout.addView(TextView(this).apply { text = "\n3. OpenRouter API Key:" })
        layout.addView(openRouterInput)
        layout.addView(TextView(this).apply { text = "\n4. ElevenLabs API Key:" })
        layout.addView(elevenInput)
        scroll.addView(layout)

        AlertDialog.Builder(this)
            .setTitle("🧠 Multi-Brain API Settings")
            .setView(scroll)
            .setPositiveButton("Save All") { _, _ ->
                prefs.edit()
                    .putString("gemini_key", geminiInput.text.toString().trim())
                    .putString("groq_key", groqInput.text.toString().trim())
                    .putString("openrouter_key", openRouterInput.text.toString().trim())
                    .putString("eleven_key", elevenInput.text.toString().trim())
                    .apply()
                refreshAllStatuses()
                Toast.makeText(this, "All Keys Saved!", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun makeStatusButton(label: String, onClick: () -> Unit): TextView {
        return TextView(this).apply {
            text = label
            textSize = 11f
            setTypeface(null, Typeface.BOLD)
            gravity = Gravity.CENTER
            isClickable = true
            isFocusable = true
            setPadding(dp(6), dp(10), dp(6), dp(10))
            addPressEffect(this)
            setOnClickListener { onClick() }
        }
    }

    private fun addPressEffect(view: View) {
        view.setOnTouchListener { v, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> v.alpha = 0.65f
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> v.alpha = 1.0f
            }
            false
        }
    }

    private fun makePill(bgHex: String, borderHex: String, radiusDp: Float): GradientDrawable {
        return GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(radiusDp.toInt()).toFloat()
            setColor(Color.parseColor(bgHex))
            setStroke(dp(1), Color.parseColor(borderHex))
        }
    }

    private fun makeWeightParams(weight: Float, rightMargin: Int): LinearLayout.LayoutParams {
        return LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, weight).apply {
            marginEnd = rightMargin
        }
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private fun requestAllPermissions() {
        val perms = mutableListOf(Manifest.permission.RECORD_AUDIO)
        if (Build.VERSION.SDK_INT >= 33) {
            perms.add(Manifest.permission.POST_NOTIFICATIONS)
        }
        val missing = perms.filter {
            ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED
        }
        if (missing.isNotEmpty()) {
            ActivityCompat.requestPermissions(this, missing.toTypedArray(), 101)
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        localRecognizer?.destroy()
    }
}
