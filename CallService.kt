package com.example.jarvis

import android.telecom.Call
import android.telecom.CallScreeningService
import android.telephony.SmsManager

// Runs even when Jarvis is stopped. Acts only while away mode is on.
class CallService : CallScreeningService() {
    override fun onScreenCall(details: Call.Details) {
        val prefs = getSharedPreferences("calls", MODE_PRIVATE)
        val incoming = android.os.Build.VERSION.SDK_INT >= 29 &&
            details.callDirection == Call.Details.DIRECTION_INCOMING
        if (!incoming || !prefs.getBoolean("away", false)) {
            respondToCall(details, CallResponse.Builder().build())
            return
        }
        respondToCall(details, CallResponse.Builder().setDisallowCall(true).setRejectCall(true).build())

        val number = details.handle?.schemeSpecificPart.orEmpty()
        val time = java.text.SimpleDateFormat("h:mm a", java.util.Locale.US).format(java.util.Date())
        var note = "${number.ifEmpty { "A private number" }} at $time."
        val texted = prefs.getStringSet("texted", emptySet()).orEmpty()
        if (number.isNotEmpty() && number !in texted) {
            try {
                @Suppress("DEPRECATION")
                SmsManager.getDefault().sendTextMessage(number, null,
                    "This is Jarvis, an automatic assistant. " +
                        prefs.getString("message", "He is busy or not at home. Reply with your message.").orEmpty().take(110),
                    null, null)
                prefs.edit().putStringSet("texted", texted + number).apply()
                note += " I sent a text."
            } catch (e: Exception) {
                note += " The text failed."
            }
        }
        prefs.edit().putString("log", prefs.getString("log", "") + note + " ").apply()
    }
}
