package com.myai.agent

import android.content.Context

data class VoiceOption(val id: String, val label: String)

object VoiceConfig {

    val VOICES = listOf(
        VoiceOption("RDWdsTU6N02BFftbIEAp", "Voice 1 (Pari Classic)"),
        VoiceOption("SFOUR4eYVddkydV15p4f", "Voice 2 (SFOUR...)"),
        VoiceOption("PGnJCOJM679NpBwi71JI", "Voice 3 (PGnJC...)"),
        VoiceOption("Be3X8pg7kLN4vyyMC3QN", "Voice 4 (Be3X8...)")
    )

    fun getSelectedVoiceId(context: Context): String {
        val prefs = context.getSharedPreferences("MyAIPrefs", Context.MODE_PRIVATE)
        return prefs.getString("selected_voice_id", VOICES[0].id) ?: VOICES[0].id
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
