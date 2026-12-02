package com.myai.agent

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.Base64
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
import java.util.concurrent.TimeUnit

object PariVoicePlayer {

    private val handler = Handler(Looper.getMainLooper())
    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .build()

    private var mediaPlayer: MediaPlayer? = null
    private var tts: TextToSpeech? = null
    private var ttsReady = false

    fun stop() {
        handler.post {
            try { mediaPlayer?.stop() } catch (_: Exception) {}
            try { mediaPlayer?.release() } catch (_: Exception) {}
            mediaPlayer = null
            try { tts?.stop() } catch (_: Exception) {}
        }
    }

    fun speak(
        context: Context,
        displayText: String,
        spokenText: String = displayText,
        onDone: () -> Unit = {}
    ) {
        val appCtx = context.applicationContext
        val prefs = appCtx.getSharedPreferences("MyAIPrefs", Context.MODE_PRIVATE)
        val sarvamKey = prefs.getString("sarvam_key", "")?.trim() ?: ""
        val speaker = VoiceConfig.getSelectedVoiceId(appCtx).trim()
        val persona = VoiceConfig.getPersona(appCtx)

        stop()

        if (sarvamKey.isEmpty()) {
            handler.post {
                Toast.makeText(appCtx, "⚠️ Sarvam AI Key save nathi! 'Brains' ma key nakho.", Toast.LENGTH_SHORT).show()
            }
            speakFallbackTts(appCtx, displayText, persona, onDone)
            return
        }

        val cleanText = displayText.trim().take(480)
        requestSarvamTts(
            apiKey = sarvamKey,
            speaker = speaker,
            text = cleanText,
            onSuccessAudio = { wavBytes ->
                playAudioBytes(appCtx, wavBytes, onDone) {
                    speakFallbackTts(appCtx, displayText, persona, onDone)
                }
            },
            onFail = { errMsg ->
                handler.post {
                    Toast.makeText(appCtx, "Sarvam Error: $errMsg", Toast.LENGTH_LONG).show()
                }
                speakFallbackTts(appCtx, displayText, persona, onDone)
            }
        )
    }

    private fun requestSarvamTts(
        apiKey: String,
        speaker: String,
        text: String,
        onSuccessAudio: (ByteArray) -> Unit,
        onFail: (String) -> Unit
    ) {
        val json = JSONObject().apply {
            put("inputs", JSONArray().put(text))
            put("target_language_code", "gu-IN")
            put("speaker", speaker)
            put("model", "bulbul:v3")
            put("pace", 1.0)
            put("enable_preprocessing", true)
        }

        val body = json.toString().toRequestBody("application/json".toMediaType())
        val request = Request.Builder()
            .url("https://api.sarvam.ai/text-to-speech")
            .addHeader("api-subscription-key", apiKey)
            .post(body)
            .build()

        httpClient.newCall(request).enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                onFail(e.message ?: "Network error")
            }

            override fun onResponse(call: Call, response: Response) {
                val respStr = response.body?.string() ?: ""
                if (!response.isSuccessful) {
                    onFail("HTTP ${response.code}: ${respStr.take(80)}")
                    return
                }
                try {
                    val b64 = JSONObject(respStr).getJSONArray("audios").getString(0)
                    val audioBytes = Base64.decode(b64, Base64.DEFAULT)
                    if (audioBytes.size > 100) {
                        onSuccessAudio(audioBytes)
                    } else {
                        onFail("Empty audio")
                    }
                } catch (e: Exception) {
                    onFail(e.message ?: "Parse error")
                }
            }
        })
    }

    private fun playAudioBytes(
        appCtx: Context,
        audioBytes: ByteArray,
        onDone: () -> Unit,
        onError: () -> Unit
    ) {
        handler.post {
            try {
                appCtx.cacheDir.listFiles()?.forEach {
                    if (it.name.startsWith("pari_tts_")) it.delete()
                }
                val tempFile = File(appCtx.cacheDir, "pari_tts_${System.currentTimeMillis()}.wav")
                FileOutputStream(tempFile).use { it.write(audioBytes) }

                try { mediaPlayer?.release() } catch (_: Exception) {}
                mediaPlayer = MediaPlayer().apply {
                    setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                            .build()
                    )
                    setDataSource(tempFile.absolutePath)
                    setOnCompletionListener { mp ->
                        try { mp.release() } catch (_: Exception) {}
                        if (mediaPlayer === mp) mediaPlayer = null
                        tempFile.delete()
                        onDone()
                    }
                    setOnErrorListener { mp, _, _ ->
                        try { mp.release() } catch (_: Exception) {}
                        if (mediaPlayer === mp) mediaPlayer = null
                        tempFile.delete()
                        onError()
                        true
                    }
                    prepare()
                    start()
                }
            } catch (_: Exception) {
                onError()
            }
        }
    }

    private fun speakFallbackTts(
        appCtx: Context,
        text: String,
        persona: String,
        onDone: () -> Unit
    ) {
        handler.post {
            val runTts = {
                val guLocale = Locale("gu", "IN")
                val res = tts?.isLanguageAvailable(guLocale) ?: TextToSpeech.LANG_NOT_SUPPORTED
                tts?.language = if (res >= TextToSpeech.LANG_AVAILABLE) guLocale else Locale("hi", "IN")
                tts?.setPitch(if (persona == "BOY") 0.80f else 1.15f)
                tts?.setSpeechRate(1.02f)

                var finished = false
                val completeOnce = {
                    if (!finished) {
                        finished = true
                        handler.post { onDone() }
                    }
                }

                tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(utteranceId: String?) {}
                    override fun onDone(utteranceId: String?) = completeOnce()
                    @Deprecated("Deprecated in Java")
                    override fun onError(utteranceId: String?) = completeOnce()
                })

                tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "pari_${System.currentTimeMillis()}")
                val estimatedMs = (text.length * 85L).coerceIn(2200L, 9000L)
                handler.postDelayed({ completeOnce() }, estimatedMs)
            }

            if (tts != null && ttsReady) {
                runTts()
            } else {
                tts = TextToSpeech(appCtx) { status ->
                    if (status == TextToSpeech.SUCCESS) {
                        ttsReady = true
                        runTts()
                    } else {
                        handler.post { onDone() }
                    }
                }
            }
        }
    }
}
