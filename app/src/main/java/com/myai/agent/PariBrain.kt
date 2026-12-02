package com.myai.agent

import android.content.Context
import okhttp3.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

object PariBrain {

    private val client = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .build()

    private val chatMemory = mutableListOf<Pair<String, String>>()

    fun remember(userMsg: String, reply: String) {
        chatMemory.add(userMsg to reply)
        if (chatMemory.size > 6) chatMemory.removeAt(0)
    }

    private fun buildHistoryContext(userMessage: String): String {
        if (chatMemory.isEmpty()) return userMessage
        val sb = StringBuilder("Recent conversation:\n")
        for ((u, a) in chatMemory.takeLast(3)) {
            sb.append("User: $u\nAssistant:$a\n")
        }
        sb.append("Current command: $userMessage")
        return sb.toString()
    }

    private fun getSystemPrompt(context: Context): String {
        val visibleScreen = AIControlService.instance?.getScreenSummary() ?: ""
        val persona = VoiceConfig.getPersona(context)

        val personaStyle = if (persona == "BOY") {
            """
            Talk like a real, friendly, smart Gujarati boy / best friend (bhai-dost vibe) with natural human hav-bhav, warmth, and humor.
            Use natural Gujarati expressions like 'અરે હા ભાઈ!', 'થઈ ગયું સમજ!', 'અરે વાહ, મસ્ત વાત છે!', 'હમણાં જ કરી નાખું!'.
            Sound 100% like a real guy talking to his friend, NEVER robotic.
            """.trimIndent()
        } else {
            """
            Your name is Pari. Talk like a real, sweet, playful, expressive Gujarati girl talking to a close friend with genuine emotions and hav-bhav.
            Use natural Gujarati girl expressions like 'અરે વાહ!', 'હા ચોક્કસ ને!', 'ઓહો, એમ વાત છે!', 'હમણાં જ કરી દઉં છું!'.
            Sound 100% like a real girl talking naturally, NEVER robotic.
            """.trimIndent()
        }

        return """
            $personaStyle
            ALWAYS reply in natural spoken Gujarati script (ગુજરાતી). Keep reply 1-2 short natural sentences. NEVER use emojis or markdown.
            SAFETY RULE: NEVER open or control UPI/banking/payment apps (GPay, PhonePe, Paytm, BHIM, Bank apps). For all other phone actions, execute freely.
            Current visible screen elements: [$visibleScreen]

            Break down the user's ENTIRE command into ALL required sequential steps from start to finish. NEVER stop halfway!
            Return ONLY valid JSON:
            {"reply": "short Gujarati reply", "steps": [{"action": "ACTION_NAME", "target": "value"}]}

            Available ACTION_NAME values:
            - NONE (target: "")
            - OPEN_APP (target: app name like "Instagram", "YouTube", "WhatsApp", "Chrome", "Settings", "Camera", "Gallery")
            - WAIT (target: milliseconds like "2500")
            - CLICK (target: button text or icon name on screen like "Reels", "Search", "Like", "Send", "Play")
            - LONG_CLICK (target: button text on screen)
            - TYPE (target: text to type into active box)
            - SUBMIT (target: "")
            - SCROLL_DOWN (target: count like "1" or "3")
            - SCROLL_UP (target: count like "1" or "2")
            - AUTO_SCROLL (target: "")
            - STOP_SCROLL (target: "")
            - BACK (target: "")
            - HOME (target: "")
            - RECENTS (target: "")
            - NOTIFICATIONS (target: "")
            - QUICK_SETTINGS (target: "")
            - SCREENSHOT (target: "")
            - LOCK_SCREEN (target: "")
            - VOLUME_UP (target: "")
            - VOLUME_DOWN (target: "")
            - MUTE (target: "")
            - MEDIA_PLAY_PAUSE (target: "")
            - MEDIA_NEXT (target: "")
            - OPEN_SETTINGS (target: "wifi" or "bluetooth" or "display" or "main")
            - SEARCH_YOUTUBE (target: search query)
            - SEARCH_GOOGLE (target: search query)
            - CALL (target: phone number)
        """.trimIndent()
    }

    fun processCommand(
        context: Context,
        userMessage: String,
        onStatus: (String) -> Unit,
        onResult: (reply: String, steps: JSONArray, source: String) -> Unit,
        onError: (String) -> Unit
    ) {
        val lower = userMessage.lowercase().trim()

        // Hard block UPI / Banking commands
        if (SafetyGuard.isUpiBlocked("", lower)) {
            val reply = "માફ કરજો, UPI અને બેંકિંગ એપ્સ સેફ્ટી માટે લોક રાખી છે. બાકીનું કોઈ પણ કામ કહો!"
            onResult(reply, JSONArray(), "UPI Lock")
            return
        }

        // 0ms Instant Shortcuts
        if ((lower.contains("instagram") || lower.contains("ઇન્સ્ટાગ્રામ")) &&
            (lower.contains("reel") || lower.contains("રીલ") || lower.contains("scroll") || lower.contains("સ્ક્રોલ"))) {
            val countMatch = Regex("(\\d+)").find(lower)?.groupValues?.get(1) ?: "3"
            val steps = JSONArray().apply {
                put(JSONObject().put("action", "OPEN_APP").put("target", "Instagram"))
                put(JSONObject().put("action", "WAIT").put("target", "2500"))
                put(JSONObject().put("action", "CLICK").put("target", "Reels"))
                put(JSONObject().put("action", "WAIT").put("target", "1500"))
                if (lower.contains("auto") || lower.contains("ચાલુ") || lower.contains("બધી")) {
                    put(JSONObject().put("action", "AUTO_SCROLL").put("target", ""))
                } else {
                    put(JSONObject().put("action", "SCROLL_DOWN").put("target", countMatch))
                }
            }
            val reply = if (VoiceConfig.getPersona(context) == "BOY")
                "હા ભાઈ, હમણાં જ ઇન્સ્ટાગ્રામ ખોલીને રીલ્સ સ્ક્રોલ કરી દઉં!"
            else
                "હા ચોક્કસ ને! ઇન્સ્ટાગ્રામ ખોલીને રીલ્સ સ્ક્રોલ કરું છું."
            remember(userMessage, reply)
            onResult(reply, steps, "Instant")
            return
        }

        if (lower.contains("screenshot") || lower.contains("સ્ક્રીનશોટ")) {
            val steps = JSONArray().put(JSONObject().put("action", "SCREENSHOT").put("target", ""))
            onResult("લો, સ્ક્રીનશોટ લઈ લીધો!", steps, "Instant")
            return
        }

        if (lower == "stop" || lower == "બસ" || lower.contains("રોક")) {
            val steps = JSONArray().put(JSONObject().put("action", "STOP_SCROLL").put("target", ""))
            onResult("સારું, રોકી દીધું!", steps, "Instant")
            return
        }

        val prefs = context.getSharedPreferences("MyAIPrefs", Context.MODE_PRIVATE)
        val geminiKey = prefs.getString("gemini_key", "") ?: ""
        val groqKey = prefs.getString("groq_key", "") ?: ""
        val openRouterKey = prefs.getString("openrouter_key", "") ?: ""

        if (geminiKey.isEmpty() && groqKey.isEmpty() && openRouterKey.isEmpty()) {
            onError("પહેલા એપમાં 'Brains' બટન પર ક્લિક કરીને API Key સેવ કરો.")
            return
        }

        val prompt = buildHistoryContext(userMessage)
        val sysPrompt = getSystemPrompt(context)
        onStatus("વિચારું છું...")

        val chain = mutableListOf<Pair<String, String>>()
        if (geminiKey.isNotEmpty()) chain.add("Gemini" to geminiKey)
        if (groqKey.isNotEmpty()) chain.add("Groq" to groqKey)
        if (openRouterKey.isNotEmpty()) chain.add("OpenRouter" to openRouterKey)

        fun tryNext(index: Int, lastErr: String) {
            if (index >= chain.size) {
                onError(lastErr)
                return
            }
            val (provider, key) = chain[index]
            val ok: (JSONObject) -> Unit = { res ->
                val reply = res.optString("reply", "હા, થઈ ગયું!")
                val steps = res.optJSONArray("steps") ?: JSONArray()
                remember(userMessage, reply)
                onResult(reply, steps, provider)
            }
            val fail: (String) -> Unit = { err -> tryNext(index + 1, "$provider:$err") }

            when (provider) {
                "Gemini" -> callGemini(key, sysPrompt, prompt, ok, fail)
                "Groq" -> callGroq(key, sysPrompt, prompt, ok, fail)
                "OpenRouter" -> callOpenRouter(key, sysPrompt, prompt, ok, fail)
            }
        }
        tryNext(0, "Unknown Error")
    }

    private fun extractJson(raw: String): JSONObject {
        val start = raw.indexOf('{')
        val end = raw.lastIndexOf('}')
        if (start != -1 && end != -1 && end > start) {
            return JSONObject(raw.substring(start, end + 1))
        }
        return JSONObject().put("reply", raw.trim()).put("steps", JSONArray())
    }

    private fun callGemini(apiKey: String, sysPrompt: String, prompt: String, onSuccess: (JSONObject) -> Unit, onError: (String) -> Unit) {
        val json = JSONObject().apply {
            put("systemInstruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", sysPrompt))))
            put("contents", JSONArray().put(JSONObject().put("parts", JSONArray().put(JSONObject().put("text", prompt)))))
            put("generationConfig", JSONObject().apply {
                put("responseMimeType", "application/json")
                put("temperature", 0.75)
                put("maxOutputTokens", 1200)
                put("thinkingConfig", JSONObject().put("thinkingBudget", 0))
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
                if (!response.isSuccessful) { onError(bodyStr); return }
                try {
                    val text = JSONObject(bodyStr).getJSONArray("candidates").getJSONObject(0)
                        .getJSONObject("content").getJSONArray("parts").getJSONObject(0).getString("text")
                    onSuccess(extractJson(text))
                } catch (e: Exception) { onError(bodyStr) }
            }
        })
    }

    private fun callGroq(apiKey: String, sysPrompt: String, prompt: String, onSuccess: (JSONObject) -> Unit, onError: (String) -> Unit) {
        val json = JSONObject().apply {
            put("model", "openai/gpt-oss-120b")
            put("max_tokens", 1000)
            put("temperature", 0.75)
            put("reasoning_effort", "low")
            put("messages", JSONArray().apply {
                put(JSONObject().put("role", "system").put("content", sysPrompt))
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
                if (!response.isSuccessful) { onError(bodyStr); return }
                try {
                    val text = JSONObject(bodyStr).getJSONArray("choices").getJSONObject(0)
                        .getJSONObject("message").getString("content")
                    onSuccess(extractJson(text))
                } catch (e: Exception) { onError(bodyStr) }
            }
        })
    }

    private fun callOpenRouter(apiKey: String, sysPrompt: String, prompt: String, onSuccess: (JSONObject) -> Unit, onError: (String) -> Unit) {
        val json = JSONObject().apply {
            put("model", "openrouter/free")
            put("max_tokens", 1000)
            put("messages", JSONArray().apply {
                put(JSONObject().put("role", "system").put("content", sysPrompt))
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
                if (!response.isSuccessful) { onError(bodyStr); return }
                try {
                    val text = JSONObject(bodyStr).getJSONArray("choices").getJSONObject(0)
                        .getJSONObject("message").getString("content")
                    onSuccess(extractJson(text))
                } catch (e: Exception) { onError(bodyStr) }
            }
        })
    }
}
