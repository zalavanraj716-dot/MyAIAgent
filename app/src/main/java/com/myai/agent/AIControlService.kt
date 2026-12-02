package com.myai.agent

import android.accessibilityservice.AccessibilityService
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.util.Log

class AIControlService : AccessibilityService() {

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
    }

    override fun onInterrupt() {
        Log.d("AIControlService", "Service Interrupted")
    }

    fun performSafeClick(
        node: AccessibilityNodeInfo,
        packageName: String,
        actionLabel: String,
        onAskUserConfirmation: (String, () -> Unit) -> Unit
    ) {
        if (SafetyGuard.needsConfirmation(packageName, actionLabel)) {
            onAskUserConfirmation("Su hu '$actionLabel' par click karu?") {
                node.performAction(AccessibilityNodeInfo.ACTION_CLICK)
            }
        } else {
            node.performAction(AccessibilityNodeInfo.ACTION_CLICK)
        }
    }
}
