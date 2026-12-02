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
            sb.append("User: $u\nPari:$a\n")
        }
        sb.append("Current command: $userMessage")
        return sb.toString()
    }

    private fun getSystemPrompt(): String {
        val visibleScreen = AIControlService.instance?.getScreenSummary() ?: ""
        return """
            Your name is Pari. You are a warm, sweet, expressive Gujarati girl acting as the user's personal full-control Android AI assistant.
            ALWAYS reply in natural, lively Gujarati script (ગુજરાતી) with genuine girl emotions and hav-bhav (like 'હા ચોક્કસ!', 'અરે વાહ!', 'થઈ ગયું સમજો!'). Keep reply 1-2 short spoken sentences. No emojis or markdown.
            Current visible screen elements: [$visibleScreen]

            CRITICAL RULE: Break down the user's ENTIRE command into ALL required sequential steps from start to finish. NEVER stop halfway!
            Return ONLY valid JSON:
            {"reply": "short Gujarati reply", "steps": [{"action": "ACTION_NAME", "target": "value"}]}

            Available ACTION_NAME values:
            - NONE (target: "") -> for normal chat only
            - OPEN_APP (target: app name like "Instagram", "YouTube", "WhatsApp", "Chrome", "Settings", "Camera")
            - WAIT (target: milliseconds like "2500")
            - CLICK (target: button text or icon name on screen like "Reels", "Search", "Like", "Send", "Play")
            - TYPE (target: text to type into input field)
            - SUBMIT (target: "") -> presses Enter/Search on keyboard
            - SCROLL_DOWN (target: count like "1" or "3")
            - SCROLL_UP (target: count like "1" or "2")
            - AUTO_SCROLL (target: "") -> continuous auto scrolling
            - STOP_SCROLL (target: "")
            - BACK (target: "")
            - HOME (target: "")
            - RECENTS (target: "")
            - NOTIFICATIONS (target: "")
            - SEARCH_YOUTUBE (target: search query)
            - SEARCH_GOOGLE (target: search query)
            - CALL (target: phone number)

            Example 1 ("Instagram ma jaine 3 reel scroll kar"):
            {"reply": "હા ચોક્કસ! ઇન્સ્ટાગ્રામ ખોલીને ત્રણ રીલ્સ સ્ક્રોલ કરું છું.", "steps": [{"action": "OPEN_APP", "target": "Instagram"}, {"action": "WAIT", "target": "2500"}, {"action": "CLICK", "target": "Reels"}, {"action": "WAIT", "target": "1500"}, {"action": "SCROLL_DOWN", "target": "3"}]}

            Example 2 ("YouTube khol ane Gujarati garba search kar"):
            {"reply": "અરે વાહ, હમણાં જ યુટ્યુબ પર ગુજરાતી ગરબા શોધું છું!", "steps": [{"action": "SEARCH_YOUTUBE", "target": "Gujarati garba"}]}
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

        // 0ms Instant Local Shortcuts for common full commands
        if ((lower.contains("instagram") || lower.contains("ઇન્સ્ટાગ્રામ")) &&
            (lower.contains("reel") || lower.contains("રીલ") || lower.contains("scroll") || lower.contains("સ્ક્રોલ"))) {
            val countMatch = Regex("(\\d+)").find(lower)?.groupValues?.get(1) ?: "2"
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
            val reply = "હા ચોક્કસ! ઇન્સ્ટાગ્રામ ખોલીને રીલ્સ સ્ક્રોલ કરું છું."
            remember(userMessage, reply)
            onResult(reply, steps, "Instant")
            return
        }

        if (lower == "scroll" || lower == "scroll down" || lower.contains("નીચે સ્ક્રોલ") || lower.contains("આગળ સ્ક્રોલ")) {
            val countMatch = Regex("(\\d+)").find(lower)?.groupValues?.get(1) ?: "1"
            val steps = JSONArray().put(JSONObject().put("action", "SCROLL_DOWN").put("target", countMatch))
            val reply = "થઈ ગયું!"
            remember(userMessage, reply)
            onResult(reply, steps, "Instant")
            return
        }

        if (lower == "stop" || lower == "બસ" || lower.contains("રોક")) {
            val steps = JSONArray().put(JSONObject().put("action", "STOP_SCROLL").put("target", ""))
            val reply = "સારું, રોકી દીધું!"
            remember(userMessage, reply)
            onResult(reply, steps, "Instant")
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
                val reply = res.optString("reply", "હા, હું કરું છું!")
                val steps = res.optJSONArray("steps") ?: JSONArray()
                remember(userMessage, reply)
                onResult(reply, steps, provider)
            }
            val fail: (String) -> Unit = { err ->
                tryNext(index + 1, "$provider:$err")
            }

            when (provider) {
                "Gemini" -> callGemini(key, prompt, ok, fail)
                "Groq" -> callGroq(key, prompt, ok, fail)
                "OpenRouter" -> callOpenRouter(key, prompt, ok, fail)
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

    private fun callGemini(apiKey: String, prompt: String, onSuccess: (JSONObject) -> Unit, onError: (String) -> Unit) {
        val json = JSONObject().apply {
            put("systemInstruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", getSystemPrompt()))))
            put("contents", JSONArray().put(JSONObject().put("parts", JSONArray().put(JSONObject().put("text", prompt)))))
            put("generationConfig", JSONObject().apply {
                put("responseMimeType", "application/json")
                put("temperature", 0.7)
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

    private fun callGroq(apiKey: String, prompt: String, onSuccess: (JSONObject) -> Unit, onError: (String) -> Unit) {
        val json = JSONObject().apply {
            put("model", "openai/gpt-oss-120b")
            put("max_tokens", 1000)
            put("temperature", 0.7)
            put("reasoning_effort", "low")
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
                if (!response.isSuccessful) { onError(bodyStr); return }
                try {
                    val text = JSONObject(bodyStr).getJSONArray("choices").getJSONObject(0)
                        .getJSONObject("message").getString("content")
                    onSuccess(extractJson(text))
                } catch (e: Exception) { onError(bodyStr) }
            }
        })
    }

    private fun callOpenRouter(apiKey: String, prompt: String, onSuccess: (JSONObject) -> Unit, onError: (String) -> Unit) {
        val json = JSONObject().apply {
            put("model", "openrouter/free")
            put("max_tokens", 1000)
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
