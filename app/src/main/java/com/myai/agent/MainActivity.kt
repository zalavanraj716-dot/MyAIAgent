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
        .readTimeout(20, TimeUnit.SECONDS)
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

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        supportActionBar?.hide()
        window.statusBarColor = Color.parseColor("#0B0F1A")
        window.navigationBarColor = Color.parseColor("#0B0F1A")

        tts = TextToSpeech(this, this)
        checkAudioPermission()

        // Main Root with Premium Dark Gradient
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(Color.parseColor("#0B0F1A"), Color.parseColor("#131B2E"))
            )
            setPadding(dp(14), dp(14), dp(14), dp(12))
        }

        // 1. Premium Header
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
            text = "Personal Gujarati Voice Agent"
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

        // 2. Live ON/OFF Control Bar
        val controlBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, dp(12))
        }

        btnPerm = makeStatusButton("🔴 Access: OFF") {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        }

        btnApiKey = makeStatusButton("🔴 Keys: OFF") {
            showApiKeyDialog()
        }

        btnWakeWord = makeStatusButton("⚪ Hi Pari: OFF") {
            toggleWakeWordMode()
        }

        controlBar.addView(btnPerm, makeWeightParams(1f, dp(4)))
        controlBar.addView(btnApiKey, makeWeightParams(1f, dp(4)))
        controlBar.addView(btnWakeWord, makeWeightParams(1.2f, 0))

        // 3. Chat Bubbles Area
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

        // 4. Floating Premium Bottom Input Bar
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
                    askGroqAI(msg)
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

        addBubble("નમસ્તે! હું પરી છું. ઉપરના બટનથી Access અને Keys ચેક કરી લો, પછી મને કઈ પણ કહો!", isUser = false)
        initSpeechRecognizer()
        refreshAllStatuses()
    }

    override fun onResume() {
        super.onResume()
        refreshAllStatuses()
    }

    private fun refreshAllStatuses() {
        // 1. Accessibility Status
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

        // 2. API Keys Status
        val prefs = getSharedPreferences("MyAIPrefs", Context.MODE_PRIVATE)
        val hasGroq = !prefs.getString("groq_key", "").isNullOrEmpty()
        val hasEleven = !prefs.getString("eleven_key", "").isNullOrEmpty()
        when {
            hasGroq && hasEleven -> {
                btnApiKey.text = "🟢 Keys: ON"
                btnApiKey.setTextColor(Color.parseColor("#4ADE80"))
                btnApiKey.background = makePill("#052E16", "#22C55E", 16f)
            }
            hasGroq -> {
                btnApiKey.text = "🟡 Groq Only"
                btnApiKey.setTextColor(Color.parseColor("#FACC15"))
                btnApiKey.background = makePill("#422006", "#EAB308", 16f)
            }
            else -> {
                btnApiKey.text = "🔴 Keys: OFF"
                btnApiKey.setTextColor(Color.parseColor("#F87171"))
                btnApiKey.background = makePill("#450A0A", "#EF4444", 16f)
            }
        }

        // 3. Wake Word Status
        if (isWakeWordActive) {
            btnWakeWord.text = "🟢 Hi Pari: ON"
            btnWakeWord.setTextColor(Color.parseColor("#4ADE80"))
            btnWakeWord.background = makePill("#052E16", "#22C55E", 16f)
        } else {
            btnWakeWord.text = "⚪ Hi Pari: OFF"
            btnWakeWord.setTextColor(Color.parseColor("#CBD5E1"))
            btnWakeWord.background = makePill("#1E293B", "#475569", 16f)
        }

        // 4. Mic Button Status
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
            textSize = if (isAction) 12f else 15f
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
            askGroqAI(spoken)
            return
        }

        if (lower.contains("pari") || lower.contains("પરી")) {
            val commandAfterWake = spoken
                .replace(Regex("(?i)(hi|hey|hello)?\\s*(pari|પરી)"), "")
                .trim()
            if (commandAfterWake.length > 2) {
                addBubble("🎤 $spoken", isUser = true)
                askGroqAI(commandAfterWake)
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
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(14), dp(20), dp(8))
        }

        val groqInput = EditText(this).apply {
            hint = "Groq API Key (gsk_...)"
            setText(prefs.getString("groq_key", ""))
        }

        val elevenInput = EditText(this).apply {
            hint = "ElevenLabs API Key (sk_...)"
            setText(prefs.getString("eleven_key", ""))
        }

        layout.addView(TextView(this).apply { text = "Groq API Key (Fast AI Brain):" })
        layout.addView(groqInput)
        layout.addView(TextView(this).apply { text = "\nElevenLabs API Key (Pari Voice):" })
        layout.addView(elevenInput)

        AlertDialog.Builder(this)
            .setTitle("🔑 API Keys Settings")
            .setView(layout)
            .setPositiveButton("Save") { _, _ ->
                prefs.edit()
                    .putString("groq_key", groqInput.text.toString().trim())
                    .putString("eleven_key", elevenInput.text.toString().trim())
                    .apply()
                refreshAllStatuses()
                Toast.makeText(this, "API Keys Saved!", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun askGroqAI(userMessage: String) {
        val prefs = getSharedPreferences("MyAIPrefs", Context.MODE_PRIVATE)
        val apiKey = prefs.getString("groq_key", "") ?: ""

        if (apiKey.isEmpty()) {
            addBubble("⚠️ Pehla upar 'Keys' par click karine Groq API Key save karo.", isUser = false)
            return
        }

        setStatus("Thinking...", "#FACC15")

        val systemPrompt = """
            Your name is Pari. You are a real, warm, sweet, expressive Gujarati girl acting as the user's personal Android AI assistant.
            ALWAYS reply in natural, short Gujarati script (ગુજરાતી) with genuine girl emotions (like 'હા ચોક્કસ!', 'અરે વાહ!', 'થઈ ગયું!'). Max 1-2 short sentences. No emojis or markdown.
            Return ONLY valid JSON: {"reply": "short Gujarati reply", "action": "ACTION_NAME", "target": "value"}
            Actions: NONE, OPEN_APP, CLICK, TYPE, SCROLL_DOWN, SCROLL_UP, BACK, HOME, RECENTS, NOTIFICATIONS, SEARCH_YOUTUBE, SEARCH_GOOGLE, CALL.
        """.trimIndent()

        val json = JSONObject().apply {
            put("model", "llama-3.1-8b-instant")
            put("max_tokens", 120)
            put("temperature", 0.7)
            put("response_format", JSONObject().put("type", "json_object"))
            put("messages", JSONArray().apply {
                put(JSONObject().put("role", "system").put("content", systemPrompt))
                put(JSONObject().put("role", "user").put("content", userMessage))
            })
        }

        val body = json.toString().toRequestBody("application/json".toMediaType())
        val request = Request.Builder()
            .url("https://api.groq.com/openai/v1/chat/completions")
            .addHeader("Authorization", "Bearer $apiKey")
            .post(body)
            .build()

        client.newCall(request).enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                runOnUiThread {
                    setStatus("Error", "#F87171")
                    addBubble("Network Error: ${e.message}", isUser = false)
                    if (isWakeWordActive) startListening()
                }
            }

            override fun onResponse(call: Call, response: Response) {
                val resText = response.body?.string() ?: ""
                runOnUiThread {
                    try {
                        val content = JSONObject(resText)
                            .getJSONArray("choices")
                            .getJSONObject(0)
                            .getJSONObject("message")
                            .getString("content")

                        val aiJson = JSONObject(content)
                        val reply = aiJson.optString("reply", "હા, હું કરું છું!")
                        val action = aiJson.optString("action", "NONE")
                        val target = aiJson.optString("target", "")

                        addBubble(reply, isUser = false)
                        if (action != "NONE") {
                            addBubble("⚡ Action: $action ($target)", isUser = false, isAction = true)
                            executePhoneAction(action, target)
                        }

                        speakWithPariVoice(reply) {
                            setStatus("Ready", "#38BDF8")
                            if (isWakeWordActive) startListening()
                        }
                    } catch (e: Exception) {
                        setStatus("Error", "#F87171")
                        addBubble("AI Error: $resText", isUser = false)
                        if (isWakeWordActive) startListening()
                    }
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
