package com.myai.agent

import android.content.Context

data class VoiceOption(val id: String, val label: String)

object VoiceConfig {

    val VOICES = listOf(
        VoiceOption("EXAVITQu4vr4xnSDxMaL", "👩 Sarah (Sweet Girl)"),
        VoiceOption("FGY2WhTYpPnrIDTdsKH5", "👩 Laura (Playful Girl)"),
        VoiceOption("IKne3meq5aSn9XLyUdCD", "👨 Charlie (Friendly Boy)"),
        VoiceOption("JBFqnCBsd6RMkjVDRZzb", "👨 George (Deep Boy)")
    )

    fun getSelectedVoiceId(context: Context): String {
        val prefs = context.getSharedPreferences("MyAIPrefs", Context.MODE_PRIVATE)
        val saved = prefs.getString("selected_voice_id", VOICES[0].id) ?: VOICES[0].id
        return if (VOICES.any { it.id == saved }) saved else VOICES[0].id
    }

    fun setSelectedVoiceId(context: Context, voiceId: String) {
        context.getSharedPreferences("MyAIPrefs", Context.MODE_PRIVATE)
            .edit().putString("selected_voice_id", voiceId).apply()
    }

    fun getPersona(context: Context): String {
        val prefs = context.getSharedPreferences("MyAIPrefs", Context.MODE_PRIVATE)
        return prefs.getString("selected_persona", "GIRL") ?: "GIRL"
    }

    fun setPersona(context: Context, persona: String) {
        context.getSharedPreferences("MyAIPrefs", Context.MODE_PRIVATE)
            .edit().putString("selected_persona", persona).apply()
    }
}
