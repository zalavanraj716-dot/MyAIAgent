package com.myai.agent

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import okhttp3.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.Locale
import java.util.concurrent.TimeUnit

object PariVoicePlayer {

    private val handler = Handler(Looper.getMainLooper())
    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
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
        val elevenKey = prefs.getString("eleven_key", "")?.trim() ?: ""
        val voiceId = VoiceConfig.getSelectedVoiceId(appCtx).trim()
        val persona = VoiceConfig.getPersona(appCtx)

        stop()

        if (elevenKey.isEmpty() || voiceId.isEmpty()) {
            speakNaturalTts(appCtx, displayText, persona, onDone)
            return
        }

        val textForEleven = spokenText.ifBlank { displayText }
        requestEleven(appCtx, elevenKey, voiceId, textForEleven, { bytes ->
            playMp3Bytes(appCtx, bytes, onDone) {
                speakNaturalTts(appCtx, displayText, persona, onDone)
            }
        }, {
            // Free tier 402 or quota error -> seamlessly use natural Girl/Boy TTS without error popup
            speakNaturalTts(appCtx, displayText, persona, onDone)
        })
    }

    private fun requestEleven(
        appCtx: Context,
        apiKey: String,
        voiceId: String,
        text: String,
        onSuccessAudio: (ByteArray) -> Unit,
        onFallback: () -> Unit
    ) {
        val json = JSONObject().apply {
            put("text", text)
            put("model_id", "eleven_multilingual_v2")
            put("voice_settings", JSONObject().apply {
                put("stability", 0.35)
                put("similarity_boost", 0.78)
                put("style", 0.55)
                put("use_speaker_boost", true)
            })
        }

        val body = json.toString().toRequestBody("application/json".toMediaType())
        val request = Request.Builder()
            .url("https://api.elevenlabs.io/v1/text-to-speech/$voiceId?output_format=mp3_44100_128")
            .addHeader("xi-api-key", apiKey)
            .addHeader("Accept", "audio/mpeg")
            .post(body)
            .build()

        httpClient.newCall(request).enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) = onFallback()

            override fun onResponse(call: Call, response: Response) {
                if (!response.isSuccessful) {
                    onFallback()
                    return
                }
                val bytes = response.body?.bytes()
                if (bytes != null && bytes.size > 100) {
                    onSuccessAudio(bytes)
                } else {
                    onFallback()
                }
            }
        })
    }

    private fun playMp3Bytes(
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
                val tempFile = File(appCtx.cacheDir, "pari_tts_${System.currentTimeMillis()}.mp3")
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

    private fun speakNaturalTts(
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

                if (persona == "BOY") {
                    tts?.setPitch(0.78f)
                    tts?.setSpeechRate(1.04f)
                } else {
                    tts?.setPitch(1.18f)
                    tts?.setSpeechRate(1.00f)
                }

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
