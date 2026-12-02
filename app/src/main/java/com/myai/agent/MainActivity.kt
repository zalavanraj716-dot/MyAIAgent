package com.myai.agent

import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.widget.*
import androidx.appcompat.app.AppCompatActivity
import okhttp3.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException

class MainActivity : AppCompatActivity() {

    private val client = OkHttpClient()
    private lateinit var chatHistory: TextView
    private lateinit var scrollView: ScrollView
    private lateinit var inputBox: EditText

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(30, 40, 30, 30)
        }

        // Top Bar: Permission + API Key Buttons
        val topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
        }

        val btnPerm = Button(this).apply {
            text = "Accessibility"
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            setOnClickListener { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
        }

        val btnApiKey = Button(this).apply {
            text = "Set API Key"
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            setOnClickListener { showApiKeyDialog() }
        }

        topBar.addView(btnPerm)
        topBar.addView(btnApiKey)

        // Chat Display Area
        scrollView = ScrollView(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f
            )
        }

        chatHistory = TextView(this).apply {
            text = "🤖 My AI Agent Ready!\nPehla upar 'Set API Key' par click karine tamari Groq API key save karo.\n\n"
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
            hint = "AI ne kai pucho..."
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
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
        bottomBar.addView(btnSend)

        root.addView(topBar)
        root.addView(scrollView)
        root.addView(bottomBar)
        setContentView(root)
    }

    private fun showApiKeyDialog() {
        val prefs = getSharedPreferences("MyAIPrefs", Context.MODE_PRIVATE)
        val input = EditText(this).apply {
            hint = "gsk_..."
            setText(prefs.getString("groq_key", ""))
        }

        AlertDialog.Builder(this)
            .setTitle("Groq API Key Save Karo")
            .setView(input)
            .setPositiveButton("Save") { _, _ ->
                prefs.edit().putString("groq_key", input.text.toString().trim()).apply()
                Toast.makeText(this, "API Key Saved!", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun askGroqAI(userMessage: String) {
        val prefs = getSharedPreferences("MyAIPrefs", Context.MODE_PRIVATE)
        val apiKey = prefs.getString("groq_key", "") ?: ""

        if (apiKey.isEmpty()) {
            appendChat("AI: ⚠️ Pehla 'Set API Key' ma tamari Groq API key nakho.\n\n")
            return
        }

        val json = JSONObject().apply {
            put("model", "llama-3.3-70b-versatile")
            put("messages", JSONArray().apply {
                put(JSONObject().put("role", "system").put("content", "You are a helpful personal Android AI assistant. Reply concisely in the user's language."))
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
                runOnUiThread { appendChat("AI Error: ${e.message}\n\n") }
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
                        appendChat("AI: $reply\n\n")
                    } catch (e: Exception) {
                        appendChat("AI Error: $resText\n\n")
                    }
                }
            }
        })
    }

    private fun appendChat(text: String) {
        chatHistory.append(text)
        scrollView.post { scrollView.fullScroll(ScrollView.FOCUS_DOWN) }
    }
}
