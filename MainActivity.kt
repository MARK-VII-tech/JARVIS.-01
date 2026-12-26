package com.example.jarvis

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.widget.TextView

class MainActivity : Activity() {
    private lateinit var status: TextView
    private var askedRole = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        status = TextView(this).apply { textSize = 22f; gravity = Gravity.CENTER; setPadding(48, 48, 48, 48) }
        setContentView(status)
        val wanted = mutableListOf(Manifest.permission.RECORD_AUDIO, Manifest.permission.READ_CONTACTS)
        if (Build.VERSION.SDK_INT >= 33) wanted.add(Manifest.permission.POST_NOTIFICATIONS)
        wanted.add(Manifest.permission.ANSWER_PHONE_CALLS)
        wanted.add(Manifest.permission.SEND_SMS)
        wanted.add(Manifest.permission.CALL_PHONE)
        wanted.add(if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_VIDEO
            else Manifest.permission.READ_EXTERNAL_STORAGE)
        wanted.add(Manifest.permission.ACCESS_FINE_LOCATION)
        wanted.add(Manifest.permission.ACCESS_COARSE_LOCATION)
        requestPermissions(wanted.toTypedArray(), 1)
    }

    // Starts listening as soon as permissions are in place. No button.
    override fun onResume() {
        super.onResume()
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            status.text = "Allow the microphone for Jarvis in Settings."
        } else if (!Settings.canDrawOverlays(this)) {
            status.text = "Turn on \"Display over other apps\" for Jarvis, then come back."
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
        } else if (SendService.instance == null) {
            status.text = "Turn on Jarvis under Accessibility, then come back."
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        } else if (NoticeService.instance == null) {
            status.text = "Allow notification access for Jarvis, then come back."
            startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
        } else {
            startForegroundService(Intent(this, JarvisService::class.java).setAction("brief"))
            if (Build.VERSION.SDK_INT >= 29 && !askedRole) {
                askedRole = true
                val roles = getSystemService(android.app.role.RoleManager::class.java)
                if (!roles.isRoleHeld(android.app.role.RoleManager.ROLE_CALL_SCREENING))
                    startActivityForResult(roles.createRequestRoleIntent(android.app.role.RoleManager.ROLE_CALL_SCREENING), 2)
            }
            status.text = "Listening.\n\nSay \"Jarvis, open YouTube\"."
        }
    }

    override fun onRequestPermissionsResult(code: Int, p: Array<out String>, r: IntArray) {
        onResume()
    }
}
