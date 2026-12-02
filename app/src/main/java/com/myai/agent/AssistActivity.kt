package com.myai.agent

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.widget.Toast

class AssistActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val service = AIControlService.instance
        if (service != null) {
            service.triggerAssistantPopupManually()
        } else {
            Toast.makeText(this, "Pehla Pari AI ma Access ON karo!", Toast.LENGTH_LONG).show()
            startActivity(Intent(this, MainActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            })
        }
        finish()
    }
}
