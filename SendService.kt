package com.example.jarvis

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo

// Presses Send, only for a message the user has just confirmed by voice.
class SendService : AccessibilityService() {
    companion object { var instance: SendService? = null }
    private val main = Handler(Looper.getMainLooper())

    override fun onServiceConnected() { instance = this }
    override fun onUnbind(intent: Intent?): Boolean { instance = null; return false }
    override fun onAccessibilityEvent(event: AccessibilityEvent?) {}
    override fun onInterrupt() {}

    fun send(app: String, text: String, who: List<String>, done: (Boolean) -> Unit) {
        main.removeCallbacksAndMessages(null)
        var tries = 0
        fun step() {
            val root = rootInActiveWindow
            if (root != null && root.packageName == app) {
                val nodes = mutableListOf<AccessibilityNodeInfo>()
                fun walk(n: AccessibilityNodeInfo) {
                    nodes.add(n)
                    for (i in 0 until n.childCount) n.getChild(i)?.let { walk(it) }
                }
                walk(root)
                val box = nodes.firstOrNull { it.isEditable }
                // Never send unless the open chat shows the right name.
                val rightChat = nodes.any { n -> !n.isEditable && who.any {
                    n.text?.toString().equals(it, true) } }
                if (box != null && rightChat) {
                    if (box.text?.toString() != text) {
                        box.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, Bundle().apply {
                            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text) })
                    } else {
                        val button = nodes.firstOrNull { it.isClickable &&
                            (it.viewIdResourceName == "com.whatsapp:id/send" ||
                             it.contentDescription?.toString().equals("Send", true) ||
                             it.text?.toString().equals("Send", true)) }
                        if (button != null) {
                            done(button.performAction(AccessibilityNodeInfo.ACTION_CLICK))
                            return
                        }
                    }
                }
            }
            if (++tries < 15) main.postDelayed({ step() }, 800) else done(false)
        }
        main.postDelayed({ step() }, 2500)
    }
}
