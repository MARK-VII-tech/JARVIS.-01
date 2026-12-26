package com.example.jarvis

import android.app.Notification
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification

// Reads message, email and call notifications. Nothing here is sent to the AI.
class NoticeService : NotificationListenerService() {
    companion object { var instance: NoticeService? = null }
    private val apps = mapOf("com.whatsapp" to "WhatsApp", "com.instagram.android" to "Instagram",
        "com.google.android.gm" to "Gmail", "com.google.android.apps.messaging" to "Messages")
    private var lastCall = ""

    override fun onListenerConnected() { instance = this }
    override fun onListenerDisconnected() { instance = null }

    private fun title(n: StatusBarNotification) =
        n.notification.extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()

    fun unread(): List<String> = activeNotifications.orEmpty()
        .filter { it.packageName in apps && it.notification.category != Notification.CATEGORY_CALL &&
            it.notification.flags and Notification.FLAG_GROUP_SUMMARY == 0 }
        .sortedBy { it.postTime }
        .map { "${apps[it.packageName]}, ${title(it)}: " +
            (it.notification.extras.getCharSequence(Notification.EXTRA_TEXT) ?: "") }

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        if (sbn.notification.category != Notification.CATEGORY_CALL) return
        val caller = title(sbn)
        if (caller.isEmpty() || sbn.key + caller == lastCall) return
        lastCall = sbn.key + caller
        JarvisService.instance?.say("Call from $caller")
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification) {
        if (lastCall.startsWith(sbn.key)) lastCall = ""
    }
}
