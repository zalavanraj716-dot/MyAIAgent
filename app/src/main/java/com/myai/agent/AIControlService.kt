package com.myai.agent

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.Log
import android.view.Gravity
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import org.json.JSONArray

class AIControlService : AccessibilityService() {

    companion object {
        var instance: AIControlService? = null
        var onFloatingMicClick: (() -> Unit)? = null
    }

    private val handler = Handler(Looper.getMainLooper())
    private var windowManager: WindowManager? = null
    private var overlayView: LinearLayout? = null
    private var autoScrollRunnable: Runnable? = null

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        Log.d("AIControlService", "Pari Full Access Connected")
        showFloatingOverlay()
    }

    override fun onUnbind(intent: Intent?): Boolean {
        stopAutoScroll()
        removeFloatingOverlay()
        instance = null
        return super.onUnbind(intent)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {}

    override fun onInterrupt() {
        stopAutoScroll()
    }

    fun showFloatingOverlay() {
        if (overlayView != null) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !Settings.canDrawOverlays(this)) return

        try {
            windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
            val layoutType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
            } else {
                @Suppress("DEPRECATION")
                WindowManager.LayoutParams.TYPE_PHONE
            }

            val params = WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                layoutType,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
                PixelFormat.TRANSLUCENT
            ).apply {
                gravity = Gravity.TOP or Gravity.END
                x = 24
                y = 220
            }

            val bg = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = 50f
                setColor(Color.parseColor("#E60F172A"))
                setStroke(3, Color.parseColor("#A855F7"))
            }

            val container = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                background = bg
                setPadding(24, 14, 24, 14)
            }

            val micBtn = TextView(this).apply {
                text = "✨ Pari 🎤"
                textSize = 13f
                setTypeface(null, Typeface.BOLD)
                setTextColor(Color.WHITE)
                setOnClickListener {
                    stopAutoScroll()
                    onFloatingMicClick?.invoke()
                }
            }

            val stopBtn = TextView(this).apply {
                text = "  ⏹"
                textSize = 14f
                setTextColor(Color.parseColor("#F87171"))
                setOnClickListener {
                    stopAutoScroll()
                    Toast.makeText(this@AIControlService, "Pari Action Stopped", Toast.LENGTH_SHORT).show()
                }
            }

            container.addView(micBtn)
            container.addView(stopBtn)
            windowManager?.addView(container, params)
            overlayView = container
        } catch (e: Exception) {
            Log.e("AIControlService", "Overlay error: ${e.message}")
        }
    }

    fun removeFloatingOverlay() {
        try {
            overlayView?.let { windowManager?.removeView(it) }
            overlayView = null
        } catch (_: Exception) {}
    }

    fun getScreenSummary(): String {
        val root = rootInActiveWindow ?: return "Unknown screen"
        val items = mutableListOf<String>()
        collectScreenLabels(root, items)
        return items.distinct().take(25).joinToString(", ")
    }

    private fun collectScreenLabels(node: AccessibilityNodeInfo?, out: MutableList<String>) {
        if (node == null || out.size >= 25) return
        val t = node.text?.toString()?.trim()
        val d = node.contentDescription?.toString()?.trim()
        if (!t.isNullOrEmpty() && t.length <= 30) out.add(t)
        if (!d.isNullOrEmpty() && d.length <= 30) out.add(d)
        for (i in 0 until node.childCount) {
            collectScreenLabels(node.getChild(i), out)
        }
    }

    fun clickTarget(targetText: String, onAskConfirm: (String, () -> Unit) -> Unit): Boolean {
        val root = rootInActiveWindow ?: return false
        val pkg = root.packageName?.toString() ?: ""
        val aliases = expandAliases(targetText)

        val matched = findMatchingNode(root, aliases) ?: return false
        val executeClick = {
            var clickable: AccessibilityNodeInfo? = matched
            while (clickable != null && !clickable.isClickable) {
                clickable = clickable.parent
            }
            val clickedByNode = clickable?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true
            if (!clickedByNode) {
                val rect = Rect()
                matched.getBoundsInScreen(rect)
                if (!rect.isEmpty) {
                    tapAt(rect.exactCenterX(), rect.exactCenterY())
                }
            }
        }

        if (SafetyGuard.needsConfirmation(pkg, targetText)) {
            onAskConfirm("Pari '$targetText' par click karva mange che. Su tame permission aapo cho?") {
                executeClick()
            }
        } else {
            executeClick()
        }
        return true
    }

    private fun expandAliases(raw: String): List<String> {
        val q = raw.lowercase().trim()
        return when {
            q.contains("reel") || q.contains("રીલ") -> listOf("reels", "reel", "રીલ્સ")
            q.contains("search") || q.contains("શોધ") -> listOf("search", "explore", "search and explore")
            q.contains("like") || q.contains("લાઈક") -> listOf("like", "heart")
            q.contains("home") || q.contains("હોમ") -> listOf("home")
            q.contains("profile") || q.contains("પ્રોફાઇલ") -> listOf("profile")
            else -> listOf(q)
        }
    }

    private fun findMatchingNode(node: AccessibilityNodeInfo?, queries: List<String>): AccessibilityNodeInfo? {
        if (node == null) return null
        val t = node.text?.toString()?.lowercase()?.trim() ?: ""
        val d = node.contentDescription?.toString()?.lowercase()?.trim() ?: ""

        for (q in queries) {
            if ((t.isNotEmpty() && (t == q || t.contains(q))) ||
                (d.isNotEmpty() && (d == q || d.contains(q)))) {
                return node
            }
        }
        for (i in 0 until node.childCount) {
            val found = findMatchingNode(node.getChild(i), queries)
            if (found != null) return found
        }
        return null
    }

    private fun tapAt(x: Float, y: Float) {
        val path = Path().apply { moveTo(x, y) }
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0, 60))
            .build()
        dispatchGesture(gesture, null, null)
    }

    fun typeText(text: String): Boolean {
        val root = rootInActiveWindow ?: return false
        val focused = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT) ?: return false
        val args = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
        }
        return focused.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
    }

    fun scrollScreen(direction: String): Boolean {
        val dm = resources.displayMetrics
        val x = dm.widthPixels * 0.5f
        val startY = if (direction == "DOWN") dm.heightPixels * 0.80f else dm.heightPixels * 0.22f
        val endY = if (direction == "DOWN") dm.heightPixels * 0.22f else dm.heightPixels * 0.80f

        val path = Path().apply {
            moveTo(x, startY)
            lineTo(x, endY)
        }
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0, 200))
            .build()
        return dispatchGesture(gesture, null, null)
    }

    fun startAutoScroll(intervalMs: Long = 6500L) {
        stopAutoScroll()
        autoScrollRunnable = object : Runnable {
            override fun run() {
                scrollScreen("DOWN")
                handler.postDelayed(this, intervalMs)
            }
        }
        handler.postDelayed(autoScrollRunnable!!, 1200L)
    }

    fun stopAutoScroll() {
        autoScrollRunnable?.let { handler.removeCallbacks(it) }
        autoScrollRunnable = null
    }

    fun performGlobal(actionType: String): Boolean {
        return when (actionType) {
            "BACK" -> performGlobalAction(GLOBAL_ACTION_BACK)
            "HOME" -> performGlobalAction(GLOBAL_ACTION_HOME)
            "RECENTS" -> performGlobalAction(GLOBAL_ACTION_RECENTS)
            "NOTIFICATIONS" -> performGlobalAction(GLOBAL_ACTION_NOTIFICATIONS)
            else -> false
        }
    }

    fun openApp(appName: String): Boolean {
        val pm = packageManager
        val intent = Intent(Intent.ACTION_MAIN, null).apply {
            addCategory(Intent.CATEGORY_LAUNCHER)
        }
        val apps = pm.queryIntentActivities(intent, 0)
        val query = appName.lowercase().trim()

        for (app in apps) {
            val label = app.loadLabel(pm).toString().lowercase()
            if (label.contains(query) || query.contains(label)) {
                val launchIntent = pm.getLaunchIntentForPackage(app.activityInfo.packageName)
                if (launchIntent != null) {
                    launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    startActivity(launchIntent)
                    return true
                }
            }
        }
        return false
    }

    fun executeStepSequence(steps: JSONArray, onAskConfirm: (String, () -> Unit) -> Unit) {
        fun runStep(index: Int) {
            if (index >= steps.length()) return
            val step = steps.optJSONObject(index) ?: return
            val action = step.optString("action", "NONE").uppercase()
            val target = step.optString("target", "")

            var delayAfter = 600L
            when (action) {
                "OPEN_APP" -> {
                    openApp(target)
                    delayAfter = 2400L
                }
                "WAIT" -> {
                    delayAfter = target.toLongOrNull() ?: 1500L
                }
                "CLICK" -> {
                    clickTarget(target, onAskConfirm)
                    delayAfter = 1200L
                }
                "TYPE" -> {
                    typeText(target)
                    delayAfter = 700L
                }
                "SCROLL_DOWN" -> {
                    scrollScreen("DOWN")
                    delayAfter = 800L
                }
                "SCROLL_UP" -> {
                    scrollScreen("UP")
                    delayAfter = 800L
                }
                "AUTO_SCROLL" -> {
                    startAutoScroll(6500L)
                    delayAfter = 500L
                }
                "STOP_SCROLL" -> {
                    stopAutoScroll()
                    delayAfter = 300L
                }
                "BACK", "HOME", "RECENTS", "NOTIFICATIONS" -> {
                    performGlobal(action)
                    delayAfter = 700L
                }
                "SEARCH_YOUTUBE" -> {
                    val i = Intent(Intent.ACTION_VIEW, Uri.parse("https://www.youtube.com/results?search_query=${Uri.encode(target)}")).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    startActivity(i)
                    delayAfter = 2000L
                }
                "SEARCH_GOOGLE" -> {
                    val i = Intent(Intent.ACTION_VIEW, Uri.parse("https://www.google.com/search?q=${Uri.encode(target)}")).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    startActivity(i)
                    delayAfter = 2000L
                }
                "CALL" -> {
                    val i = Intent(Intent.ACTION_DIAL, Uri.parse("tel:$target")).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    startActivity(i)
                    delayAfter = 1000L
                }
            }
            handler.postDelayed({ runStep(index + 1) }, delayAfter)
        }
        runStep(0)
    }
}
