package com.myai.agent

import android.Manifest
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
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

class MainActivity : AppCompatActivity(), TextToSpeech.OnInitListener {

    private val client = OkHttpClient()
    private val VOICE_ID = "RDWdsTU6N02BFftbIEAp"

    private lateinit var chatHistory: TextView
    private lateinit var scrollView: ScrollView
    private lateinit var inputBox: EditText
    private lateinit var btnWakeWord: Button
    private lateinit var statusText: TextView

    private var speechRecognizer: SpeechRecognizer? = null
    private var tts: TextToSpeech? = null
    private var mediaPlayer: MediaPlayer? = null

    private var isWakeWordActive = false
    private var isListeningForCommand = false
    private val handler = Handler(Looper.getMainLooper())

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        title = "Pari AI"

        tts = TextToSpeech(this, this)
        checkAudioPermission()

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(30, 40, 30, 30)
        }

        val topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
        }

        val btnPerm = Button(this).apply {
            text = "Access"
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            setOnClickListener { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
        }

        val btnApiKey = Button(this).apply {
            text = "API Keys"
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            setOnClickListener { showApiKeyDialog() }
        }

        btnWakeWord = Button(this).apply {
            text = "Hi Pari: OFF"
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1.3f)
            setOnClickListener { toggleWakeWordMode() }
        }

        topBar.addView(btnPerm)
        topBar.addView(btnApiKey)
        topBar.addView(btnWakeWord)

        statusText = TextView(this).apply {
            text = "Status: Ready (Gujarati Voice + Full Control)"
            textSize = 13f
            setPadding(10, 10, 10, 10)
        }

        scrollView = ScrollView(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f
            )
        }

        chatHistory = TextView(this).apply {
            text = "✨ Pari AI Ready!\n• 'Access' par click karine Pari AI service ON karo.\n• 'Hi Pari: ON' karine Gujarati ma command aapo!\nExample: 'Hi Pari, YouTube khol', 'WhatsApp khol', 'Niche scroll kar'.\n\n"
            textSize = 15f
            setPadding(10, 20, 10, 20)
        }
        scrollView.addView(chatHistory)

        val bottomBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        inputBox = EditText(this).apply {
            hint = "Pari ne Gujarati ma kaho..."
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }

        val btnMic = Button(this).apply {
            text = "🎤"
            setOnClickListener {
                isListeningForCommand = true
                startListening()
            }
        }

        val btnSend = Button(this).apply {
            text = "Send"
            setOnClickListener {
                val msg = inputBox.text.toString().trim()
                if (msg.isNotEmpty()) {
                    inputBox.text.clear()
                    appendChat("You: $msg\n")
                    askGroqAI(msg)
                }
            }
        }

        bottomBar.addView(inputBox)
        bottomBar.addView(btnMic)
        bottomBar.addView(btnSend)

        root.addView(topBar)
        root.addView(statusText)
        root.addView(scrollView)
        root.addView(bottomBar)
        setContentView(root)

        initSpeechRecognizer()
    }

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
                statusText.text = if (isListeningForCommand) "🎤 Pari sambhale che... Bolo!" else "👂 'Hi Pari' mate listening..."
            }
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(rmsdB: Float) {}
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() {}

            override fun onError(error: Int) {
                if (isWakeWordActive) {
                    handler.postDelayed({ startListening() }, 800)
                } else {
                    statusText.text = "Status: Ready"
                }
            }

            override fun onResults(results: Bundle?) {
                val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                val spoken = matches?.firstOrNull()?.trim() ?: ""

                if (spoken.isNotEmpty()) {
                    handleVoiceInput(spoken)
                } else if (isWakeWordActive) {
                    handler.postDelayed({ startListening() }, 500)
                }
            }

            override fun onPartialResults(partialResults: Bundle?) {}
            override fun onEvent(eventType: Int, params: Bundle?) {}
        })
    }

    private fun toggleWakeWordMode() {
        isWakeWordActive = !isWakeWordActive
        if (isWakeWordActive) {
            btnWakeWord.text = "Hi Pari: ON"
            isListeningForCommand = false
            startListening()
        } else {
            btnWakeWord.text = "Hi Pari: OFF"
            speechRecognizer?.stopListening()
            statusText.text = "Status: Wake Word OFF"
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
                statusText.text = "Mic Error: ${e.message}"
            }
        }
    }

    private fun handleVoiceInput(spoken: String) {
        val lower = spoken.lowercase()

        if (isListeningForCommand) {
            isListeningForCommand = false
            appendChat("You (Voice): $spoken\n")
            askGroqAI(spoken)
            return
        }

        if (lower.contains("pari") || lower.contains("પરી")) {
            val commandAfterWake = spoken
                .replace(Regex("(?i)(hi|hey|hello)?\\s*(pari|પરી)"), "")
                .trim()
            if (commandAfterWake.length > 2) {
                appendChat("You (Voice): $spoken\n")
                askGroqAI(commandAfterWake)
            } else {
                val greet = "હા બોલો ને, હું સાંભળું છું!"
                appendChat("Pari: $greet\n")
                speakWithPariVoice(greet) {
                    isListeningForCommand = true
                    startListening()
                }
            }
        } else if (isWakeWordActive) {
            handler.postDelayed({ startListening() }, 500)
        }
    }

    private fun showApiKeyDialog() {
        val prefs = getSharedPreferences("MyAIPrefs", Context.MODE_PRIVATE)
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(40, 20, 40, 10)
        }

        val groqInput = EditText(this).apply {
            hint = "Groq API Key (gsk_...)"
            setText(prefs.getString("groq_key", ""))
        }

        val elevenInput = EditText(this).apply {
            hint = "ElevenLabs API Key (sk_...)"
            setText(prefs.getString("eleven_key", ""))
        }

        layout.addView(TextView(this).apply { text = "Groq API Key (AI Brain):" })
        layout.addView(groqInput)
        layout.addView(TextView(this).apply { text = "\nElevenLabs API Key (Pari Voice):" })
        layout.addView(elevenInput)

        AlertDialog.Builder(this)
            .setTitle("API Keys Save Karo")
            .setView(layout)
            .setPositiveButton("Save") { _, _ ->
                prefs.edit()
                    .putString("groq_key", groqInput.text.toString().trim())
                    .putString("eleven_key", elevenInput.text.toString().trim())
                    .apply()
                Toast.makeText(this, "Keys Saved!", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun askGroqAI(userMessage: String) {
        val prefs = getSharedPreferences("MyAIPrefs", Context.MODE_PRIVATE)
        val apiKey = prefs.getString("groq_key", "") ?: ""

        if (apiKey.isEmpty()) {
            appendChat("Pari: ⚠️ Pehla 'API Keys' ma Groq API key nakho.\n\n")
            return
        }

        statusText.text = "✨ Pari vichare che..."

        val systemPrompt = """
            Your name is Pari. You are a real, warm, sweet, expressive Gujarati girl acting as the user's personal Android AI assistant.
            ALWAYS reply in natural, conversational Gujarati script (ગુજરાતી) with genuine girl emotions and hav-bhav (like 'હા ચોક્કસ!', 'અરે વાહ!', 'થઈ ગયું!'). Never use emojis or markdown.
            You MUST return ONLY a valid JSON object with these 3 keys:
            {"reply": "short spoken Gujarati reply", "action": "ACTION_NAME", "target": "value"}

            Available ACTION_NAME values:
            - NONE (normal chat)
            - OPEN_APP (target: app name like WhatsApp, YouTube, Instagram, Chrome, Settings, Camera)
            - CLICK (target: exact button text on screen to click)
            - TYPE (target: text to type in active box)
            - SCROLL_DOWN (target: "")
            - SCROLL_UP (target: "")
            - BACK (target: "")
            - HOME (target: "")
            - RECENTS (target: "")
            - NOTIFICATIONS (target: "")
            - SEARCH_YOUTUBE (target: search query)
            - SEARCH_GOOGLE (target: search query)
            - CALL (target: phone number)
        """.trimIndent()

        val json = JSONObject().apply {
            put("model", "openai/gpt-oss-120b")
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
                    appendChat("Pari Error: ${e.message}\n\n")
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

                        appendChat("Pari: $reply\n")
                        if (action != "NONE") {
                            appendChat("⚡ Action: $action ($target)\n\n")
                            executePhoneAction(action, target)
                        } else {
                            appendChat("\n")
                        }

                        speakWithPariVoice(reply) {
                            if (isWakeWordActive) startListening()
                        }
                    } catch (e: Exception) {
                        appendChat("Pari Error: $resText\n\n")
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
                    Toast.makeText(this, "Pehla Accessibility ON karo!", Toast.LENGTH_SHORT).show()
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
                val intent = Intent(Intent.ACTION_VIEW, Uri.parse("https://www.youtube.com/results?search_query=${Uri.encode(target)}"))
                startActivity(intent)
            }
            "SEARCH_GOOGLE" -> {
                val intent = Intent(Intent.ACTION_VIEW, Uri.parse("https://www.google.com/search?q=${Uri.encode(target)}"))
                startActivity(intent)
            }
            "CALL" -> {
                val intent = Intent(Intent.ACTION_DIAL, Uri.parse("tel:$target"))
                startActivity(intent)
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
            handler.postDelayed({ onDone() }, 2500)
            return
        }

        statusText.text = "🔊 Pari bole che..."
        val json = JSONObject().apply {
            put("text", text)
            put("model_id", "eleven_multilingual_v2")
            put("voice_settings", JSONObject().apply {
                put("stability", 0.30)
                put("similarity_boost", 0.80)
                put("style", 0.75)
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
                                setOnCompletionListener {
                                    statusText.text = "Status: Ready"
                                    onDone()
                                }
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

    private fun appendChat(text: String) {
        chatHistory.append(text)
        scrollView.post { scrollView.fullScroll(ScrollView.FOCUS_DOWN) }
    }

    override fun onDestroy() {
        super.onDestroy()
        speechRecognizer?.destroy()
        tts?.shutdown()
        mediaPlayer?.release()
    }
}
