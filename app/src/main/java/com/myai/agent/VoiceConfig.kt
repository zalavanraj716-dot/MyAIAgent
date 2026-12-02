package com.myai.agent

import android.content.Context

data class VoiceOption(val id: String, val label: String)

object VoiceConfig {

    val VOICES = listOf(
        VoiceOption("priya", "👩 Priya (Sweet Gujarati Girl)"),
        VoiceOption("kavya", "👩 Kavya (Playful Girl)"),
        VoiceOption("shubh", "👨 Shubh (Friendly Boy)"),
        VoiceOption("rohan", "👨 Rohan (Deep Boy)")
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
