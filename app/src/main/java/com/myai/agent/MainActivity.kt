package com.myai.agent

import android.Manifest
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.media.MediaPlayer
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.view.Gravity
import android.view.View
import android.widget.*
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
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
import java.util.concurrent.TimeUnit

class MainActivity : AppCompatActivity(), TextToSpeech.OnInitListener {

    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .build()

    private val VOICE_ID = "RDWdsTU6N02BFftbIEAp"

    private lateinit var chatContainer: LinearLayout
    private lateinit var scrollView: ScrollView
    private lateinit var inputBox: EditText
    private lateinit var btnPerm: TextView
    private lateinit var btnApiKey: TextView
    private lateinit var btnWakeWord: TextView
    private lateinit var btnMic: TextView
    private lateinit var statusPill: TextView

    private var speechRecognizer: SpeechRecognizer? = null
    private var tts: TextToSpeech? = null
    private var mediaPlayer: MediaPlayer? = null

    private var isWakeWordActive = false
    private var isListeningForCommand = false
    private var isMicCurrentlyListening = false
    private val handler = Handler(Looper.getMainLooper())
    private val chatMemory = mutableListOf<Pair<String, String>>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        supportActionBar?.hide()
        window.statusBarColor = Color.parseColor("#0B0F1A")
        window.navigationBarColor = Color.parseColor("#0B0F1A")

        tts = TextToSpeech(this, this)
        checkAudioPermission()

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(Color.parseColor("#0B0F1A"), Color.parseColor("#131B2E"))
            )
            setPadding(dp(14), dp(14), dp(14), dp(12))
        }

        // Header
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(4), dp(4), dp(4), dp(12))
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
            text = "Multi-Brain Gujarati Voice Agent"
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

        // Control Bar
        val controlBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, dp(12))
        }

        btnPerm = makeStatusButton("🔴 Access: OFF") {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        }

        btnApiKey = makeStatusButton("🔴 Brains: 0/4") {
            showApiKeyDialog()
        }

        btnWakeWord = makeStatusButton("⚪ Hi Pari: OFF") {
            toggleWakeWordMode()
        }

        controlBar.addView(btnPerm, makeWeightParams(1f, dp(4)))
        controlBar.addView(btnApiKey, makeWeightParams(1.1f, dp(4)))
        controlBar.addView(btnWakeWord, makeWeightParams(1.1f, 0))

        // Chat Area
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

        // Bottom Input Bar
        val bottomBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12), dp(6), dp(8), dp(6))
            background = makePill("#1A233A", "#334155", 28f)
        }

        inputBox = EditText(this).apply {
            hint = "Pari ne Gujarati ma kaho..."
            setHintTextColor(Color.parseColor("#64748B"))
            setTextColor(Color.WHITE)
            textSize = 15f
            background = null
            setPadding(dp(8), dp(8), dp(8), dp(8))
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }

        btnMic = TextView(this).apply {
            text = "🎤"
            textSize = 18f
            gravity = Gravity.CENTER
            setPadding(dp(12), dp(8), dp(12), dp(8))
            background = makePill("#3B0764", "#A855F7", 24f)
            setOnClickListener {
                isListeningForCommand = true
                startListening()
            }
        }

        val btnSend = TextView(this).apply {
            text = "➤"
            textSize = 18f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            setPadding(dp(14), dp(8), dp(14), dp(8))
            background = makePill("#2563EB", "#60A5FA", 24f)
            setOnClickListener {
                val msg = inputBox.text.toString().trim()
                if (msg.isNotEmpty()) {
                    inputBox.text.clear()
                    addBubble(msg, isUser = true)
                    askMultiBrainAI(msg)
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

        addBubble("નમસ્તે! હું પરી છું. 'Brains' બટન પર ક્લિક કરીને Groq, Gemini, OpenRouter અને ElevenLabs ની કી સેવ કરો, પછી જુઓ મારા અસલી હાવભાવ!", isUser = false)
        initSpeechRecognizer()
        refreshAllStatuses()
    }

    override fun onResume() {
        super.onResume()
        refreshAllStatuses()
    }

    private fun refreshAllStatuses() {
        val isAccessOn = AIControlService.instance != null
        if (isAccessOn) {
            btnPerm.text = "🟢 Access: ON"
            btnPerm.setTextColor(Color.parseColor("#4ADE80"))
            btnPerm.background = makePill("#052E16", "#22C55E", 16f)
        } else {
            btnPerm.text = "🔴 Access: OFF"
            btnPerm.setTextColor(Color.parseColor("#F87171"))
            btnPerm.background = makePill("#450A0A", "#EF4444", 16f)
        }

        val prefs = getSharedPreferences("MyAIPrefs", Context.MODE_PRIVATE)
        var count = 0
        if (!prefs.getString("groq_key", "").isNullOrEmpty()) count++
        if (!prefs.getString("gemini_key", "").isNullOrEmpty()) count++
        if (!prefs.getString("openrouter_key", "").isNullOrEmpty()) count++
        if (!prefs.getString("eleven_key", "").isNullOrEmpty()) count++

        when {
            count >= 2 -> {
                btnApiKey.text = "🟢 Brains: $count/4"
                btnApiKey.setTextColor(Color.parseColor("#4ADE80"))
                btnApiKey.background = makePill("#052E16", "#22C55E", 16f)
            }
            count == 1 -> {
                btnApiKey.text = "🟡 Brains: 1/4"
                btnApiKey.setTextColor(Color.parseColor("#FACC15"))
                btnApiKey.background = makePill("#422006", "#EAB308", 16f)
            }
            else -> {
                btnApiKey.text = "🔴 Brains: 0/4"
                btnApiKey.setTextColor(Color.parseColor("#F87171"))
                btnApiKey.background = makePill("#450A0A", "#EF4444", 16f)
            }
        }

        if (isWakeWordActive) {
            btnWakeWord.text = "🟢 Hi Pari: ON"
            btnWakeWord.setTextColor(Color.parseColor("#4ADE80"))
            btnWakeWord.background = makePill("#052E16", "#22C55E", 16f)
        } else {
            btnWakeWord.text = "⚪ Hi Pari: OFF"
            btnWakeWord.setTextColor(Color.parseColor("#CBD5E1"))
            btnWakeWord.background = makePill("#1E293B", "#475569", 16f)
        }

        if (isMicCurrentlyListening) {
            btnMic.text = "🔴"
            btnMic.background = makePill("#7F1D1D", "#EF4444", 24f)
        } else {
            btnMic.text = "🎤"
            btnMic.background = makePill("#3B0764", "#A855F7", 24f)
        }
    }

    private fun setStatus(text: String, colorHex: String) {
        runOnUiThread {
            statusPill.text = "● $text"
            statusPill.setTextColor(Color.parseColor(colorHex))
            statusPill.background = makePill("#1E293B", colorHex, 20f)
        }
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

    private fun makeStatusButton(label: String, onClick: () -> Unit): TextView {
        return TextView(this).apply {
            text = label
            textSize = 12f
            setTypeface(null, Typeface.BOLD)
            gravity = Gravity.CENTER
            setPadding(dp(8), dp(10), dp(8), dp(10))
            setOnClickListener { onClick() }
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

    private fun checkAudioPermission() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO)
            != PackageManager.PERMISSION_GRANTED) {
            ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.RECORD_AUDIO), 101)
        }
    }

    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) {
            tts?.language = Locale("gu", "IN")
        }
    }

    private fun initSpeechRecognizer() {
        speechRecognizer = SpeechRecognizer.createSpeechRecognizer(this)
        speechRecognizer?.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) {
                isMicCurrentlyListening = true
                refreshAllStatuses()
                setStatus(if (isListeningForCommand) "Listening..." else "Hi Pari Ready", "#4ADE80")
            }
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(rmsdB: Float) {}
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() {
                isMicCurrentlyListening = false
                refreshAllStatuses()
            }

            override fun onError(error: Int) {
                isMicCurrentlyListening = false
                refreshAllStatuses()
                if (isWakeWordActive) {
                    handler.postDelayed({ startListening() }, 600)
                } else {
                    setStatus("Ready", "#38BDF8")
                }
            }

            override fun onResults(results: Bundle?) {
                isMicCurrentlyListening = false
                refreshAllStatuses()
                val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                val spoken = matches?.firstOrNull()?.trim() ?: ""

                if (spoken.isNotEmpty()) {
                    handleVoiceInput(spoken)
                } else if (isWakeWordActive) {
                    handler.postDelayed({ startListening() }, 400)
                }
            }

            override fun onPartialResults(partialResults: Bundle?) {}
            override fun onEvent(eventType: Int, params: Bundle?) {}
        })
    }

    private fun toggleWakeWordMode() {
        isWakeWordActive = !isWakeWordActive
        refreshAllStatuses()
        if (isWakeWordActive) {
            isListeningForCommand = false
            startListening()
        } else {
            speechRecognizer?.stopListening()
            isMicCurrentlyListening = false
            refreshAllStatuses()
            setStatus("Ready", "#38BDF8")
        }
    }

    private fun startListening() {
        runOnUiThread {
            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, "gu-IN")
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, "gu-IN")
            }
            try {
                speechRecognizer?.startListening(intent)
            } catch (e: Exception) {
                setStatus("Mic Error", "#F87171")
            }
        }
    }

    private fun handleVoiceInput(spoken: String) {
        val lower = spoken.lowercase()

        if (isListeningForCommand) {
            isListeningForCommand = false
            addBubble("🎤 $spoken", isUser = true)
            askMultiBrainAI(spoken)
            return
        }

        if (lower.contains("pari") || lower.contains("પરી")) {
            val commandAfterWake = spoken
                .replace(Regex("(?i)(hi|hey|hello)?\\s*(pari|પરી)"), "")
                .trim()
            if (commandAfterWake.length > 2) {
                addBubble("🎤 $spoken", isUser = true)
                askMultiBrainAI(commandAfterWake)
            } else {
                val greet = "હા બોલો ને, હું સાંભળું છું!"
                addBubble(greet, isUser = false)
                speakWithPariVoice(greet) {
                    isListeningForCommand = true
                    startListening()
                }
            }
        } else if (isWakeWordActive) {
            handler.postDelayed({ startListening() }, 400)
        }
    }

    private fun showApiKeyDialog() {
        val prefs = getSharedPreferences("MyAIPrefs", Context.MODE_PRIVATE)
        val scroll = ScrollView(this)
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(14), dp(20), dp(8))
        }

        val geminiInput = EditText(this).apply {
            hint = "AIza... (Best Gujarati Hav-Bhav)"
            setText(prefs.getString("gemini_key", ""))
        }
        val groqInput = EditText(this).apply {
            hint = "gsk_... (Super Fast Action Brain)"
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

        layout.addView(TextView(this).apply { text = "1. Google Gemini API Key (Hav-Bhav):" })
        layout.addView(geminiInput)
        layout.addView(TextView(this).apply { text = "\n2. Groq API Key (Fast Actions):" })
        layout.addView(groqInput)
        layout.addView(TextView(this).apply { text = "\n3. OpenRouter API Key (Auto Backup):" })
        layout.addView(openRouterInput)
        layout.addView(TextView(this).apply { text = "\n4. ElevenLabs API Key (Voice):" })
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

    private fun getSystemPrompt(): String {
        return """
            Your name is Pari. You are a real, warm, sweet, playful, expressive Gujarati girl acting as the user's personal Android AI companion.
            ALWAYS reply in natural, lively Gujarati script (ગુજરાતી) with genuine girl emotions and hav-bhav (like 'અરે વાહ!', 'હા ચોક્કસ!', 'ઓહો, એમ વાત છે!', 'થઈ ગયું સમજો!').
            Keep replies short (1-2 natural spoken sentences). NEVER use emojis or markdown.
            Return ONLY valid JSON: {"reply": "short Gujarati reply", "action": "ACTION_NAME", "target": "value"}
            Actions: NONE, OPEN_APP, CLICK, TYPE, SCROLL_DOWN, SCROLL_UP, BACK, HOME, RECENTS, NOTIFICATIONS, SEARCH_YOUTUBE, SEARCH_GOOGLE, CALL.
        """.trimIndent()
    }

    private fun buildHistoryContext(userMessage: String): String {
        if (chatMemory.isEmpty()) return userMessage
        val sb = StringBuilder("Recent conversation:\n")
        for ((u, a) in chatMemory.takeLast(4)) {
            sb.append("User: $u\nPari: $a\n")
        }
        sb.append("Current User message: $userMessage")
        return sb.toString()
    }

    private fun askMultiBrainAI(userMessage: String) {
        val prefs = getSharedPreferences("MyAIPrefs", Context.MODE_PRIVATE)
        val geminiKey = prefs.getString("gemini_key", "") ?: ""
        val groqKey = prefs.getString("groq_key", "") ?: ""
        val openRouterKey = prefs.getString("openrouter_key", "") ?: ""

        if (geminiKey.isEmpty() && groqKey.isEmpty() && openRouterKey.isEmpty()) {
            addBubble("⚠️ Pehla upar 'Brains' par click karine kam se kam ek API Key save karo.", isUser = false)
            return
        }

        val promptWithMemory = buildHistoryContext(userMessage)

        // FUSION MODE: If both Gemini & Groq are set, mix both brains in parallel!
        if (geminiKey.isNotEmpty() && groqKey.isNotEmpty()) {
            setStatus("Mixing Brains...", "#A855F7")
            var geminiJson: JSONObject? = null
            var groqJson: JSONObject? = null
            var completed = 0
            val lock = Any()

            fun onBranchDone() {
                synchronized(lock) {
                    completed++
                    if (completed < 2) return
                }
                runOnUiThread {
                    when {
                        geminiJson != null && groqJson != null -> {
                            val reply = geminiJson!!.optString("reply", groqJson!!.optString("reply", "હા બોલો ને!"))
                            val groqAct = groqJson!!.optString("action", "NONE")
                            val action = if (groqAct != "NONE") groqAct else geminiJson!!.optString("action", "NONE")
                            val target = if (groqAct != "NONE") groqJson!!.optString("target", "") else geminiJson!!.optString("target", "")
                            handleFinalAIResponse(userMessage, reply, action, target, "Fusion: Gemini + Groq")
                        }
                        geminiJson != null -> {
                            handleFinalAIResponse(
                                userMessage,
                                geminiJson!!.optString("reply", "હા!"),
                                geminiJson!!.optString("action", "NONE"),
                                geminiJson!!.optString("target", ""),
                                "Brain: Gemini"
                            )
                        }
                        groqJson != null -> {
                            handleFinalAIResponse(
                                userMessage,
                                groqJson!!.optString("reply", "હા!"),
                                groqJson!!.optString("action", "NONE"),
                                groqJson!!.optString("target", ""),
                                "Brain: Groq"
                            )
                        }
                        openRouterKey.isNotEmpty() -> {
                            callOpenRouter(openRouterKey, promptWithMemory, { orJson ->
                                runOnUiThread {
                                    handleFinalAIResponse(
                                        userMessage,
                                        orJson.optString("reply", "હા!"),
                                        orJson.optString("action", "NONE"),
                                        orJson.optString("target", ""),
                                        "Brain: OpenRouter"
                                    )
                                }
                            }, { err ->
                                runOnUiThread { showFinalError(err) }
                            })
                        }
                        else -> showFinalError("Banne APIs fail thai gaya, keys check karo.")
                    }
                }
            }

            callGemini(geminiKey, promptWithMemory, { res ->
                geminiJson = res
                onBranchDone()
            }, { onBranchDone() })

            callGroq(groqKey, promptWithMemory, { res ->
                groqJson = res
                onBranchDone()
            }, { onBranchDone() })
            return
        }

        // AUTO-FALLBACK CHAIN: Gemini -> Groq -> OpenRouter
        setStatus("Thinking...", "#FACC15")
        val chain = mutableListOf<Pair<String, String>>()
        if (geminiKey.isNotEmpty()) chain.add("Gemini" to geminiKey)
        if (groqKey.isNotEmpty()) chain.add("Groq" to groqKey)
        if (openRouterKey.isNotEmpty()) chain.add("OpenRouter" to openRouterKey)

        fun tryNext(index: Int, lastError: String) {
            if (index >= chain.size) {
                runOnUiThread { showFinalError(lastError) }
                return
            }
            val (provider, key) = chain[index]
            val onSuccess: (JSONObject) -> Unit = { res ->
                runOnUiThread {
                    handleFinalAIResponse(
                        userMessage,
                        res.optString("reply", "હા બોલો ને!"),
                        res.optString("action", "NONE"),
                        res.optString("target", ""),
                        "Brain: $provider"
                    )
                }
            }
            val onError: (String) -> Unit = { err ->
                tryNext(index + 1, "$provider: $err")
            }

            when (provider) {
                "Gemini" -> callGemini(key, promptWithMemory, onSuccess, onError)
                "Groq" -> callGroq(key, promptWithMemory, onSuccess, onError)
                "OpenRouter" -> callOpenRouter(key, promptWithMemory, onSuccess, onError)
            }
        }

        tryNext(0, "Unknown Error")
    }

    private fun handleFinalAIResponse(
        userMsg: String,
        reply: String,
        action: String,
        target: String,
        sourceTag: String
    ) {
        chatMemory.add(userMsg to reply)
        if (chatMemory.size > 8) chatMemory.removeAt(0)

        addBubble(reply, isUser = false)
        if (action != "NONE") {
            addBubble("⚡ $sourceTag • $action ($target)", isUser = false, isAction = true)
            executePhoneAction(action, target)
        } else {
            addBubble("🧠 $sourceTag", isUser = false, isAction = true)
        }

        speakWithPariVoice(reply) {
            setStatus("Ready", "#38BDF8")
            if (isWakeWordActive) startListening()
        }
    }

    private fun showFinalError(errorMsg: String) {
        setStatus("Error", "#F87171")
        addBubble("AI Error: $errorMsg", isUser = false)
        if (isWakeWordActive) startListening()
    }

    private fun extractJson(raw: String): JSONObject {
        val start = raw.indexOf('{')
        val end = raw.lastIndexOf('}')
        if (start != -1 && end != -1 && end > start) {
            return JSONObject(raw.substring(start, end + 1))
        }
        return JSONObject().put("reply", raw.trim()).put("action", "NONE").put("target", "")
    }

    private fun callGemini(apiKey: String, prompt: String, onSuccess: (JSONObject) -> Unit, onError: (String) -> Unit) {
        val json = JSONObject().apply {
            put("systemInstruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", getSystemPrompt()))))
            put("contents", JSONArray().put(JSONObject().put("parts", JSONArray().put(JSONObject().put("text", prompt)))))
            put("generationConfig", JSONObject().apply {
                put("responseMimeType", "application/json")
                put("temperature", 0.8)
                put("maxOutputTokens", 150)
            })
        }
        val request = Request.Builder()
            .url("https://generativelanguage.googleapis.com/v1beta/models/gemini-2.5-flash:generateContent?key=$apiKey")
            .post(json.toString().toRequestBody("application/json".toMediaType()))
            .build()

        client.newCall(request).enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) = onError(e.message ?: "Network error")
            override fun onResponse(call: Call, response: Response) {
                val bodyStr = response.body?.string() ?: ""
                if (!response.isSuccessful) {
                    onError(bodyStr)
                    return
                }
                try {
                    val text = JSONObject(bodyStr)
                        .getJSONArray("candidates")
                        .getJSONObject(0)
                        .getJSONObject("content")
                        .getJSONArray("parts")
                        .getJSONObject(0)
                        .getString("text")
                    onSuccess(extractJson(text))
                } catch (e: Exception) {
                    onError(bodyStr)
                }
            }
        })
    }

    private fun callGroq(apiKey: String, prompt: String, onSuccess: (JSONObject) -> Unit, onError: (String) -> Unit) {
        val json = JSONObject().apply {
            put("model", "openai/gpt-oss-120b")
            put("max_tokens", 130)
            put("temperature", 0.75)
            put("response_format", JSONObject().put("type", "json_object"))
            put("messages", JSONArray().apply {
                put(JSONObject().put("role", "system").put("content", getSystemPrompt()))
                put(JSONObject().put("role", "user").put("content", prompt))
            })
        }
        val request = Request.Builder()
            .url("https://api.groq.com/openai/v1/chat/completions")
            .addHeader("Authorization", "Bearer $apiKey")
            .post(json.toString().toRequestBody("application/json".toMediaType()))
            .build()

        client.newCall(request).enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) = onError(e.message ?: "Network error")
            override fun onResponse(call: Call, response: Response) {
                val bodyStr = response.body?.string() ?: ""
                if (!response.isSuccessful) {
                    onError(bodyStr)
                    return
                }
                try {
                    val text = JSONObject(bodyStr)
                        .getJSONArray("choices")
                        .getJSONObject(0)
                        .getJSONObject("message")
                        .getString("content")
                    onSuccess(extractJson(text))
                } catch (e: Exception) {
                    onError(bodyStr)
                }
            }
        })
    }

    private fun callOpenRouter(apiKey: String, prompt: String, onSuccess: (JSONObject) -> Unit, onError: (String) -> Unit) {
        val json = JSONObject().apply {
            put("model", "openrouter/free")
            put("max_tokens", 130)
            put("messages", JSONArray().apply {
                put(JSONObject().put("role", "system").put("content", getSystemPrompt()))
                put(JSONObject().put("role", "user").put("content", prompt))
            })
        }
        val request = Request.Builder()
            .url("https://openrouter.ai/api/v1/chat/completions")
            .addHeader("Authorization", "Bearer $apiKey")
            .post(json.toString().toRequestBody("application/json".toMediaType()))
            .build()

        client.newCall(request).enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) = onError(e.message ?: "Network error")
            override fun onResponse(call: Call, response: Response) {
                val bodyStr = response.body?.string() ?: ""
                if (!response.isSuccessful) {
                    onError(bodyStr)
                    return
                }
                try {
                    val text = JSONObject(bodyStr)
                        .getJSONArray("choices")
                        .getJSONObject(0)
                        .getJSONObject("message")
                        .getString("content")
                    onSuccess(extractJson(text))
                } catch (e: Exception) {
                    onError(bodyStr)
                }
            }
        })
    }

    private fun executePhoneAction(action: String, target: String) {
        val service = AIControlService.instance
        when (action.uppercase()) {
            "OPEN_APP" -> openAppByName(target)
            "CLICK" -> {
                if (service == null) {
                    Toast.makeText(this, "Pehla Access ON karo!", Toast.LENGTH_SHORT).show()
                } else {
                    service.clickByText(target) { msg, onConfirm ->
                        runOnUiThread { showSafetyDialog(msg, onConfirm) }
                    }
                }
            }
            "TYPE" -> service?.typeText(target)
            "SCROLL_DOWN" -> service?.scrollScreen("DOWN")
            "SCROLL_UP" -> service?.scrollScreen("UP")
            "BACK", "HOME", "RECENTS", "NOTIFICATIONS" -> service?.performGlobal(action.uppercase())
            "SEARCH_YOUTUBE" -> {
                startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://www.youtube.com/results?search_query=${Uri.encode(target)}")))
            }
            "SEARCH_GOOGLE" -> {
                startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://www.google.com/search?q=${Uri.encode(target)}")))
            }
            "CALL" -> {
                startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:$target")))
            }
        }
    }

    private fun openAppByName(appName: String) {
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
                    startActivity(launchIntent)
                    return
                }
            }
        }
        Toast.makeText(this, "'$appName' app mali nahi!", Toast.LENGTH_SHORT).show()
    }

    private fun showSafetyDialog(message: String, onConfirm: () -> Unit) {
        AlertDialog.Builder(this)
            .setTitle("⚠️ Pari Safety Lock")
            .setMessage(message)
            .setCancelable(false)
            .setPositiveButton("Yes, Allow") { _, _ -> onConfirm() }
            .setNegativeButton("No, Cancel") { dialog, _ ->
                dialog.dismiss()
                Toast.makeText(this, "Action Blocked", Toast.LENGTH_SHORT).show()
            }
            .show()
    }

    private fun speakWithPariVoice(text: String, onDone: () -> Unit) {
        val prefs = getSharedPreferences("MyAIPrefs", Context.MODE_PRIVATE)
        val elevenKey = prefs.getString("eleven_key", "") ?: ""

        if (elevenKey.isEmpty()) {
            tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "pari_tts")
            handler.postDelayed({ onDone() }, 2000)
            return
        }

        setStatus("Speaking...", "#A855F7")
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

        client.newCall(request).enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                runOnUiThread {
                    tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "pari_tts")
                    onDone()
                }
            }

            override fun onResponse(call: Call, response: Response) {
                if (!response.isSuccessful) {
                    runOnUiThread {
                        tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "pari_tts")
                        onDone()
                    }
                    return
                }
                val audioBytes = response.body?.bytes()
                if (audioBytes != null) {
                    try {
                        val tempFile = File(cacheDir, "pari_voice.mp3")
                        FileOutputStream(tempFile).use { it.write(audioBytes) }
                        runOnUiThread {
                            mediaPlayer?.release()
                            mediaPlayer = MediaPlayer().apply {
                                setDataSource(tempFile.absolutePath)
                                setOnCompletionListener { onDone() }
                                prepare()
                                start()
                            }
                        }
                    } catch (e: Exception) {
                        runOnUiThread { onDone() }
                    }
                }
            }
        })
    }

    override fun onDestroy() {
        super.onDestroy()
        speechRecognizer?.destroy()
        tts?.shutdown()
        mediaPlayer?.release()
    }
}
