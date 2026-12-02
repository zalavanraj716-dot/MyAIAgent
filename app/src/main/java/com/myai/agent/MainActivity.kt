package com.myai.agent

import android.Manifest
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.MediaPlayer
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

        // Top Bar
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
            text = "Status: Ready (Mic ya 'Hi Pari' on karo)"
            textSize = 13f
            setPadding(10, 10, 10, 10)
        }

        // Chat Display
        scrollView = ScrollView(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f
            )
        }

        chatHistory = TextView(this).apply {
            text = "✨ Pari AI Ready!\n• 'API Keys' ma Groq ane ElevenLabs key save karo.\n• 'Hi Pari: ON' karine bolo: 'Hi Pari'!\n\n"
            textSize = 15f
            setPadding(10, 20, 10, 20)
        }
        scrollView.addView(chatHistory)

        // Bottom Input Bar
        val bottomBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        inputBox = EditText(this).apply {
            hint = "Pari ne kai kaho..."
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
            tts?.language = Locale("en", "IN")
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
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, "en-IN")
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

        // Check for Wake Word: "Hi Pari" / "Hey Pari" / "Pari"
        if (lower.contains("pari") || lower.contains("પરી")) {
            val commandAfterWake = lower.substringAfter("pari", "").trim()
            if (commandAfterWake.length > 2) {
                appendChat("You (Voice): $spoken\n")
                askGroqAI(commandAfterWake)
            } else {
                appendChat("Pari: Ha bolo, hu sambhalu chu!\n")
                speakWithPariVoice("Ha bolo, hu sambhalu chu!") {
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

        val json = JSONObject().apply {
            put("model", "openai/gpt-oss-120b")
            put("messages", JSONArray().apply {
                put(JSONObject().put("role", "system").put("content",
                    "Your name is Pari. Talk like a real, warm, expressive Indian girl—friendly, caring, playful, and natural with genuine emotions and hav-bhav. Match the user's language (Gujarati, Hinglish, or English). Keep replies short (1-3 sentences), use natural pauses (... or !), and NEVER use emojis, bullet points, or markdown symbols because your reply is spoken aloud."))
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
                        val reply = JSONObject(resText)
                            .getJSONArray("choices")
                            .getJSONObject(0)
                            .getJSONObject("message")
                            .getString("content")
                        appendChat("Pari: $reply\n\n")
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

    private fun speakWithPariVoice(text: String, onDone: () -> Unit) {
        val prefs = getSharedPreferences("MyAIPrefs", Context.MODE_PRIVATE)
        val elevenKey = prefs.getString("eleven_key", "") ?: ""

        if (elevenKey.isEmpty()) {
            // Fallback to phone's built-in TTS if ElevenLabs key not set
            tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "pari_tts")
            handler.postDelayed({ onDone() }, 2500)
            return
        }

        statusText.text = "🔊 Pari bole che..."
        val json = JSONObject().apply {
            put("text", text)
            put("model_id", "eleven_multilingual_v2")
            put("voice_settings", JSONObject().apply {
                put("stability", 0.35)
                put("similarity_boost", 0.80)
                put("style", 0.65)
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
