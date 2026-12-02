package com.myai.agent

import android.app.AlertDialog
import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity

class MainActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(50, 80, 50, 50)
        }

        val title = TextView(this).apply {
            text = "My AI Agent (Safety Lock Active)"
            textSize = 20f
        }

        val btnPermission = Button(this).apply {
            text = "1. Enable Accessibility Control"
            setOnClickListener {
                startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
            }
        }

        val btnTestSafety = Button(this).apply {
            text = "2. Test Safety Lock (UPI / Delete)"
            setOnClickListener {
                testSafetyAction("com.google.android.apps.nbu.paisa.user", "Pay ₹500")
            }
        }

        layout.addView(title)
        layout.addView(btnPermission)
        layout.addView(btnTestSafety)
        setContentView(layout)
    }

    private fun testSafetyAction(packageName: String, actionLabel: String) {
        if (SafetyGuard.needsConfirmation(packageName, actionLabel)) {
            showSafetyDialog("AI '$actionLabel' karva mange che. Su tame permission aapo cho?") {
                Toast.makeText(this, "Confirmed: Action Allowed", Toast.LENGTH_SHORT).show()
            }
        } else {
            Toast.makeText(this, "Safe Action: Done Automatically", Toast.LENGTH_SHORT).show()
        }
    }

    private fun showSafetyDialog(message: String, onConfirm: () -> Unit) {
        AlertDialog.Builder(this)
            .setTitle("⚠️ Safety Lock")
            .setMessage(message)
            .setCancelable(false)
            .setPositiveButton("Yes, Allow") { _, _ -> onConfirm() }
            .setNegativeButton("No, Cancel") { dialog, _ ->
                dialog.dismiss()
                Toast.makeText(this, "Action Blocked by User", Toast.LENGTH_SHORT).show()
            }
            .show()
    }
}
