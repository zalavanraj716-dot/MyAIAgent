package com.myai.agent

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.widget.Toast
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
        val elevenKey = prefs.getString("eleven_key", "")?.trim() ?: ""
        val voiceId = VoiceConfig.getSelectedVoiceId(appCtx).trim()
        val persona = VoiceConfig.getPersona(appCtx)

        stop()

        if (elevenKey.isEmpty()) {
            handler.post {
                Toast.makeText(
                    appCtx,
                    "⚠️ ElevenLabs API Key save nathi! 'Brains' ma key nakho.",
                    Toast.LENGTH_SHORT
                ).show()
            }
            speakFallbackTts(appCtx, displayText, persona, onDone)
            return
        }

        val textForEleven = spokenText.ifBlank { displayText }
        requestElevenLabs(
            appCtx = appCtx,
            apiKey = elevenKey,
            voiceId = voiceId,
            text = textForEleven,
            modelId = "eleven_multilingual_v2",
            includeStyle = true,
            onSuccessAudio = { bytes ->
                playMp3Bytes(appCtx, bytes, onDone) {
                    speakFallbackTts(appCtx, displayText, persona, onDone)
                }
            },
            onFail = { code, reason ->
                if (code == 400 || code == 422) {
                    requestElevenLabs(
                        appCtx = appCtx,
                        apiKey = elevenKey,
                        voiceId = voiceId,
                        text = textForEleven,
                        modelId = "eleven_flash_v2_5",
                        includeStyle = false,
                        onSuccessAudio = { bytes ->
                            playMp3Bytes(appCtx, bytes, onDone) {
                                speakFallbackTts(appCtx, displayText, persona, onDone)
                            }
                        },
                        onFail = { code2, reason2 ->
                            handler.post {
                                Toast.makeText(appCtx, "ElevenLabs Error ($code2): $reason2", Toast.LENGTH_LONG).show()
                            }
                            speakFallbackTts(appCtx, displayText, persona, onDone)
                        }
                    )
                } else {
                    handler.post {
                        Toast.makeText(appCtx, "ElevenLabs Error ($code): $reason", Toast.LENGTH_LONG).show()
                    }
                    speakFallbackTts(appCtx, displayText, persona, onDone)
                }
            }
        )
    }

    private fun requestElevenLabs(
        appCtx: Context,
        apiKey: String,
        voiceId: String,
        text: String,
        modelId: String,
        includeStyle: Boolean,
        onSuccessAudio: (ByteArray) -> Unit,
        onFail: (Int, String) -> Unit
    ) {
        val voiceSettings = JSONObject().apply {
            put("stability", 0.32)
            put("similarity_boost", 0.80)
            if (includeStyle) {
                put("style", 0.68)
                put("use_speaker_boost", true)
            }
        }

        val json = JSONObject().apply {
            put("text", text)
            put("model_id", modelId)
            put("voice_settings", voiceSettings)
        }

        val body = json.toString().toRequestBody("application/json".toMediaType())
        val request = Request.Builder()
            .url("https://api.elevenlabs.io/v1/text-to-speech/$voiceId?output_format=mp3_44100_128")
            .addHeader("xi-api-key", apiKey)
            .addHeader("Accept", "audio/mpeg")
            .post(body)
            .build()

        httpClient.newCall(request).enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                onFail(0, e.message ?: "Network error")
            }

            override fun onResponse(call: Call, response: Response) {
                if (!response.isSuccessful) {
                    val errBody = response.body?.string() ?: ""
                    val msg = try {
                        val obj = JSONObject(errBody)
                        obj.optJSONObject("detail")?.optString("message")
                            ?: obj.optString("detail", errBody.take(90))
                    } catch (_: Exception) {
                        errBody.take(90)
                    }
                    onFail(response.code, msg.ifBlank { "HTTP ${response.code}" })
                    return
                }
                val bytes = response.body?.bytes()
                if (bytes != null && bytes.size > 100) {
                    onSuccessAudio(bytes)
                } else {
                    onFail(response.code, "Empty audio received")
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
            } catch (e: Exception) {
                Toast.makeText(appCtx, "Audio Play Error: ${e.message}", Toast.LENGTH_SHORT).show()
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
            val doSpeak = {
                tts?.language = Locale("gu", "IN")
                tts?.setPitch(if (persona == "BOY") 0.80f else 1.15f)
                tts?.setSpeechRate(1.02f)

                var doneCalled = false
                val finishOnce = {
                    if (!doneCalled) {
                        doneCalled = true
                        handler.post { onDone() }
                    }
                }

                tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(utteranceId: String?) {}
                    override fun onDone(utteranceId: String?) { finishOnce() }
                    @Deprecated("Deprecated in Java")
                    override fun onError(utteranceId: String?) { finishOnce() }
                })

                tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "pari_${System.currentTimeMillis()}")
                handler.postDelayed({ finishOnce() }, 5000L)
            }

            if (tts != null && ttsReady) {
                doSpeak()
            } else {
                tts = TextToSpeech(appCtx) { status ->
                    if (status == TextToSpeech.SUCCESS) {
                        ttsReady = true
                        doSpeak()
                    } else {
                        handler.post { onDone() }
                    }
                }
            }
        }
    }
}
