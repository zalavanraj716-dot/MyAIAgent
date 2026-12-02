package com.myai.agent

object SafetyGuard {

    private val UPI_BANKING_PACKAGES = setOf(
        "com.google.android.apps.nbu.paisa.user",
        "com.phonepe.app",
        "net.one97.paytm",
        "in.org.npci.upiapp",
        "com.dreamplug.androidapp",
        "in.amazon.mShop.android.shopping",
        "com.sbi.lotusintouch",
        "com.sbi.SBIFreedomPlus",
        "com.snapwork.hdfc",
        "com.csam.icici.bank.imobile",
        "com.axis.mobile",
        "com.msf.kbank.mobile",
        "com.bankofbaroda.mconnect"
    )

    private val UPI_KEYWORDS = listOf(
        "gpay", "google pay", "phonepe", "paytm", "bhim",
        "upi", "cred", "yono", "netbanking", "upi pin"
    )

    fun isUpiBlocked(packageName: String, text: String = ""): Boolean {
        val pkgLower = packageName.lowercase()
        val textLower = text.lowercase()
        if (UPI_BANKING_PACKAGES.contains(packageName) ||
            pkgLower.contains("bank") || pkgLower.contains("upi") || pkgLower.contains("paisa")) {
            return true
        }
        return UPI_KEYWORDS.any { textLower.contains(it) }
    }

    fun needsConfirmation(packageName: String, actionText: String): Boolean {
        return isUpiBlocked(packageName, actionText)
    }
}
