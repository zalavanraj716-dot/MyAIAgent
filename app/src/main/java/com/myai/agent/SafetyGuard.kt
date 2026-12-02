package com.myai.agent

object SafetyGuard {

    private val RESTRICTED_PACKAGES = setOf(
        "com.google.android.apps.nbu.paisa.user",
        "com.phonepe.app",
        "net.one97.paytm",
        "in.org.npci.upiapp",
        "com.whatsapp"
    )

    private val SENSITIVE_KEYWORDS = listOf(
        "pay", "send", "delete", "remove", "uninstall",
        "transfer", "confirm", "buy", "order", "upi", "pin", "erase"
    )

    fun needsConfirmation(packageName: String, actionText: String): Boolean {
        val textLower = actionText.lowercase()
        if (RESTRICTED_PACKAGES.contains(packageName) &&
            SENSITIVE_KEYWORDS.any { textLower.contains(it) }) {
            return true
        }
        if (SENSITIVE_KEYWORDS.any { textLower.contains(it) }) {
            return true
        }
        return false
    }
}
