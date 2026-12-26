package com.example.jarvis

import android.app.*
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.*
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener

class JarvisService : Service(), RecognitionListener {
    private val main = Handler(Looper.getMainLooper())
    private var recognizer: SpeechRecognizer? = null
    private lateinit var tts: TextToSpeech
    companion object { var instance: JarvisService? = null }
    private var speaking = false
    private var awakeUntil = 0L
    private var wakeLock: PowerManager.WakeLock? = null
    // Paste your Claude API key here. Personal use only: never share an APK that holds it.
    private val apiKey = ""
    private val history = mutableListOf<Pair<String, String>>()
    private var confirm: (() -> Unit)? = null
    private var confirmUntil = 0L

    // Instagram has no contacts lookup: put "spoken name" to "username" pairs here.
    private val insta = mapOf("x" to "their_username")

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        instance = this
        // Keeps the processor running while the screen is off.
        wakeLock = getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "jarvis:listen").also { it.acquire() }
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel("jarvis", "Jarvis", NotificationManager.IMPORTANCE_LOW))
        val stop = PendingIntent.getService(this, 0,
            Intent(this, javaClass).setAction("stop"), PendingIntent.FLAG_IMMUTABLE)
        val note = Notification.Builder(this, "jarvis")
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle("Jarvis is listening")
            .addAction(Notification.Action.Builder(null, "Stop", stop).build())
            .build()
        if (Build.VERSION.SDK_INT >= 30)
            startForeground(1, note, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE or
                (if (canLocate()) ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION else 0))
        else startForeground(1, note)

        tts = TextToSpeech(this) { tts.setPitch(0.75f) }
        tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(id: String?) {}
            override fun onDone(id: String?) {
                speaking = false
                restart()
            }
            @Deprecated("Deprecated in Java")
            override fun onError(id: String?) { speaking = false; restart() }
        })
        listen()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == "stop") stopSelf()
        if (intent?.action == "brief") main.postDelayed({ brief() }, 1500)
        return START_NOT_STICKY
    }

    private fun listen() {
        if (speaking) return
        recognizer?.destroy()
        recognizer = SpeechRecognizer.createSpeechRecognizer(this).also {
            it.setRecognitionListener(this)
            it.startListening(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).putExtra(
                RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM))
        }
    }

    private fun restart(delay: Long = 400) {
        main.removeCallbacksAndMessages(null)
        main.postDelayed({ listen() }, delay)
    }

    fun say(message: String) {
        val text = if (Regex("\\bsir\\b", RegexOption.IGNORE_CASE).containsMatchIn(message)) message
            else message.trimEnd('.', '?', '!', ' ') + ", sir" + if (message.endsWith("?")) "?" else "."
        speaking = true
        recognizer?.cancel()
        if (tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, "j") == TextToSpeech.ERROR) {
            speaking = false
            restart()
        }
    }

    private fun open(intent: Intent?, reply: String) {
        try {
            startActivity(intent!!.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            say(reply)
        } catch (e: Exception) {
            say("I couldn't open that.")
        }
    }

    private fun view(url: String, app: String) =
        Intent(Intent.ACTION_VIEW, Uri.parse(url)).setPackage(app)

    private fun numbers(name: String): Map<String, String> {
        val phone = android.provider.ContactsContract.CommonDataKinds.Phone
        val found = mutableMapOf<String, String>()
        if (checkSelfPermission(android.Manifest.permission.READ_CONTACTS) != 0) return found
        contentResolver.query(phone.CONTENT_URI,
            arrayOf(phone.DISPLAY_NAME, phone.NORMALIZED_NUMBER),
            null, null, null)?.use {
            while (it.moveToNext()) {
                val who = it.getString(0) ?: continue
                val number = it.getString(1) ?: continue
                if (Regex("\\b" + Regex.escape(name) + "\\b", RegexOption.IGNORE_CASE).containsMatchIn(who))
                    found[who] = number.filter(Char::isDigit)
            }
        }
        // An exact name wins over partial matches.
        val exact = found.filterKeys { it.equals(name, true) }
        return if (exact.isNotEmpty()) exact else found
    }

    private fun ask(question: String, action: () -> Unit) {
        confirm = action
        confirmUntil = SystemClock.elapsedRealtime() + 20000
        say("$question Say yes or no.")
    }

    private fun send(app: String, url: String, text: String, who: List<String>) {
        val helper = SendService.instance ?: return say("Turn on Jarvis in Accessibility first.")
        try {
            startActivity(view(url, app).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            helper.send(app, text, who) { ok -> say(if (ok) "Sent." else "I couldn't send it. Please check the chat.") }
        } catch (e: Exception) {
            say("I couldn't open that.")
        }
    }

    private fun tell(name: String, text: String, onInsta: Boolean) {
        if (onInsta) {
            val user = insta[name.lowercase()] ?: return say("I don't have an Instagram username for $name.")
            ask("Send to $user on Instagram: $text.") {
                send("com.instagram.android", "https://ig.me/m/$user", text, listOf(user, name))
            }
        } else {
            val found = numbers(name)
            if (found.size != 1)
                return say(if (found.isEmpty()) "I couldn't find $name." else "More than one $name. Say the full name.")
            val (who, number) = found.entries.first().toPair()
            ask("Send to $who on WhatsApp: $text.") {
                send("com.whatsapp", "https://wa.me/$number?text=" + Uri.encode(text), text, listOf(who))
            }
        }
    }

    private fun brief() {
        val news = NoticeService.instance?.unread().orEmpty()
        say(if (news.isEmpty()) "No new messages." else news.takeLast(6).joinToString(". "))
    }

    private fun chat(q: String) {
        if (apiKey.isEmpty()) return say("Add an API key so we can chat.")
        recognizer?.cancel()
        speaking = true // stay quiet while waiting
        val turns = org.json.JSONArray()
        for ((role, text) in history + ("user" to q))
            turns.put(org.json.JSONObject().put("role", role).put("content", text))
        kotlin.concurrent.thread {
            val reply = try {
                val c = java.net.URL("https://api.anthropic.com/v1/messages").openConnection() as java.net.HttpURLConnection
                c.connectTimeout = 15000
                c.readTimeout = 30000
                c.doOutput = true
                c.setRequestProperty("x-api-key", apiKey)
                c.setRequestProperty("anthropic-version", "2023-06-01")
                c.setRequestProperty("content-type", "application/json")
                val body = org.json.JSONObject().put("model", "claude-haiku-5-5").put("max_tokens", 300)
                    .put("system", "You are Jarvis, a friendly voice companion. Chat casually in short plain spoken sentences. Always address the user as sir. Be warm and sympathetic. " +
                        "Things the user asked you to remember: " + getSharedPreferences("memory", MODE_PRIVATE).getString("facts", ""))
                    .put("messages", turns)
                c.outputStream.use { it.write(body.toString().toByteArray()) }
                val blocks = org.json.JSONObject(c.inputStream.bufferedReader().readText()).getJSONArray("content")
                (0 until blocks.length()).joinToString("") { blocks.getJSONObject(it).optString("text") }
            } catch (e: Exception) {
                null
            }
            main.post {
                if (instance == null) return@post
                if (reply != null) {
                    history.add("user" to q)
                    history.add("assistant" to reply)
                    while (history.size > 10) history.removeAt(0)
                }
                say(reply ?: "I couldn't reach the AI service.")
            }
        }
    }

    private fun has(pattern: String, q: String) = Regex(pattern, RegexOption.IGNORE_CASE).containsMatchIn(q)

    private fun away(on: Boolean) {
        val prefs = getSharedPreferences("calls", MODE_PRIVATE)
        if (on) {
            prefs.edit().clear().putBoolean("away", true).apply()
            say("Away mode on. I will decline calls and text the callers until you say I am back.")
        } else {
            val log = prefs.getString("log", "").orEmpty()
            prefs.edit().putBoolean("away", false).apply()
            say(if (log.isEmpty()) "Welcome home, sir. No calls while you were out."
                else "Welcome home, sir. These calls came: $log Say any new messages to hear replies.")
        }
    }

    private fun phone(q: String) {
        val telecom = getSystemService(android.telecom.TelecomManager::class.java)
        if (has("pick up|answer", q)) {
            if (checkSelfPermission(android.Manifest.permission.ANSWER_PHONE_CALLS) != 0)
                return say("Allow phone permission first.")
            @Suppress("DEPRECATION")
            telecom.acceptRingingCall()
        }
        if (has("speaker", q)) main.postDelayed({
            @Suppress("DEPRECATION")
            getSystemService(android.media.AudioManager::class.java).isSpeakerphoneOn = true
        }, 1500)
        restart(2500)
    }

    private fun postVideo(q: String) {
        val media = android.provider.MediaStore.Video.Media.EXTERNAL_CONTENT_URI
        val id = try {
            contentResolver.query(media, arrayOf("_id"), null, null, "date_added DESC")?.use {
                if (it.moveToFirst()) it.getLong(0) else null
            }
        } catch (e: SecurityException) { null } ?: return say("I couldn't find a video.")
        val send = Intent(Intent.ACTION_SEND).setType("video/*")
            .putExtra(Intent.EXTRA_STREAM, android.content.ContentUris.withAppendedId(media, id))
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            .setPackage(if (has("youtube", q)) "com.google.android.youtube" else "com.instagram.android")
        open(send, "Your latest video is ready. Check it and press post")
    }

    private fun canLocate() =
        checkSelfPermission(android.Manifest.permission.ACCESS_FINE_LOCATION) == 0 ||
        checkSelfPermission(android.Manifest.permission.ACCESS_COARSE_LOCATION) == 0

    private fun drive(place: String, before: String = "") {
        open(view("google.navigation:q=" + Uri.encode(place), "com.google.android.apps.maps"),
            before + "Starting directions to $place")
    }

    private fun whereAmI(destination: String? = null) {
        if (!canLocate()) return say("Allow location permission for me, then open me again")
        val manager = getSystemService(android.location.LocationManager::class.java)
        val on = if (Build.VERSION.SDK_INT >= 28) manager.isLocationEnabled
            else manager.getProviders(true).any { it != "passive" }
        if (!on) return open(Intent(android.provider.Settings.ACTION_LOCATION_SOURCE_SETTINGS),
            "Location is off. Please switch it on and ask again")

        fun show(spot: android.location.Location?) {
            if (spot == null) return if (destination != null) drive(destination)
                else say("I couldn't get your location. Please try again")
            kotlin.concurrent.thread {
                val address = try {
                    @Suppress("DEPRECATION")
                    android.location.Geocoder(this).getFromLocation(spot.latitude, spot.longitude, 1)
                        ?.firstOrNull()?.getAddressLine(0)
                } catch (e: Exception) { null }
                main.post {
                    if (destination != null) {
                        drive(destination, if (address != null) "You are near $address. " else "")
                        return@post
                    }
                    val point = "${spot.latitude},${spot.longitude}"
                    open(Intent(Intent.ACTION_VIEW, Uri.parse("geo:$point?q=$point")),
                        if (address != null) "You are near $address" else "Here is your location on the map")
                }
            }
        }

        try {
            if (Build.VERSION.SDK_INT >= 30) {
                val available = manager.getProviders(true)
                val provider = listOf("fused", "network", "gps").firstOrNull { it in available }
                    ?: return show(null)
                manager.getCurrentLocation(provider, null, mainExecutor) { show(it) }
            } else {
                show(manager.getProviders(true).mapNotNull { manager.getLastKnownLocation(it) }
                    .maxByOrNull { it.time })
            }
        } catch (e: SecurityException) {
            show(null)
        }
    }

    private fun extra(q: String): Boolean {
        val alarm = android.provider.AlarmClock.ACTION_SET_ALARM
        val ride = Regex("(?:take me|navigate|directions?) to (?:the )?(?:nearest |closest )?(.+)",
            RegexOption.IGNORE_CASE).find(q)
        if (ride != null && !has("remember|remind|calls|tell .+ that", q)) {
            val place = ride.groupValues[1].trim()
            if (has("where(ver| ever)? (am i|i am)|(my|current) location", q) && canLocate()) whereAmI(place)
            else drive(place)
            return true
        }
        if (has("where am i\\b|where i am\\b|(my|current) location", q) && !has("remember|remind|calls", q)) {
            whereAmI()
            return true
        }
        Regex("(?:when|if) (?:someone|anyone|somebody) calls?,? (?:pick up and )?(?:say|tell them)(?: that)? (.+)",
            RegexOption.IGNORE_CASE).find(q)?.let {
            away(true)
            getSharedPreferences("calls", MODE_PRIVATE).edit().putString("message", it.groupValues[1]).apply()
            say("I will decline calls and text them your message until you say I am back")
            return true
        }
        val memory = getSharedPreferences("memory", MODE_PRIVATE)
        val saved = memory.getString("facts", "").orEmpty()
        val timed = has("\\d ?(a\\.?m|p\\.?m|minute|hour)", q)
        val fact = Regex("^remember (?:that )?(.+)", RegexOption.IGNORE_CASE).find(q)
        if (fact != null && !timed) {
            memory.edit().putString("facts", saved + fact.groupValues[1] + ". ").apply()
            say("I will remember that")
            return true
        }
        if (has("what do you remember", q)) {
            say(saved.ifEmpty { "I have nothing saved yet" })
            return true
        }
        if (has("forget everything", q)) {
            memory.edit().clear().apply()
            say("I have forgotten it all")
            return true
        }
        if (apiKey.isEmpty() && has("i(?: a|')m (sad|tired|stressed|upset|lonely)", q)) {
            say("I'm sorry you feel that way. Take a moment, and talk to someone you trust if it stays heavy")
            return true
        }
        if (has("\\b(remind|remember|alarm|timer|wake me)\\b", q)) {
            val after = Regex("(\\d+) ?(minute|hour)", RegexOption.IGNORE_CASE).find(q)
            val at = Regex("(\\d{1,2})(?::(\\d\\d))? ?(a\\.?m|p\\.?m)", RegexOption.IGNORE_CASE).find(q)
            if (after != null) {
                val unit = if (after.groupValues[2].startsWith("h", true)) 3600 else 60
                open(Intent(android.provider.AlarmClock.ACTION_SET_TIMER)
                    .putExtra(android.provider.AlarmClock.EXTRA_LENGTH, after.groupValues[1].toInt() * unit)
                    .putExtra(android.provider.AlarmClock.EXTRA_MESSAGE, q)
                    .putExtra(android.provider.AlarmClock.EXTRA_SKIP_UI, true), "Timer set")
            } else if (at != null) {
                val hour = at.groupValues[1].toInt() % 12 + if (at.groupValues[3].startsWith("p", true)) 12 else 0
                open(Intent(alarm)
                    .putExtra(android.provider.AlarmClock.EXTRA_HOUR, hour)
                    .putExtra(android.provider.AlarmClock.EXTRA_MINUTES, at.groupValues[2].toIntOrNull() ?: 0)
                    .putExtra(android.provider.AlarmClock.EXTRA_MESSAGE, q)
                    .putExtra(android.provider.AlarmClock.EXTRA_SKIP_UI, true), "Reminder set for ${at.value}")
            } else say("Say the whole request with a time, like 5 p m, or in 10 minutes.")
            return true
        }
        Regex("^call (.+)", RegexOption.IGNORE_CASE).find(q)?.let {
            val found = numbers(it.groupValues[1])
            if (found.size != 1 || checkSelfPermission(android.Manifest.permission.CALL_PHONE) != 0)
                say("I couldn't call. Say the full contact name and check phone permission.")
            else open(Intent(Intent.ACTION_CALL, Uri.parse("tel:+" + found.values.first())), "Calling")
            return true
        }
        if (has("(torch|flashlight)", q)) {
            val cameras = getSystemService(android.hardware.camera2.CameraManager::class.java)
            try {
                cameras.setTorchMode(cameras.cameraIdList[0], !has("\\boff\\b", q))
                say("Done")
            } catch (e: Exception) { say("I couldn't use the torch.") }
            return true
        }
        if (has("volume (up|down)", q)) {
            getSystemService(android.media.AudioManager::class.java).adjustStreamVolume(
                android.media.AudioManager.STREAM_MUSIC, if (has("up", q)) 1 else -1, 0)
            say("Done")
            return true
        }
        if (has("\\b(restaurants?|restraunts?|cafes?|hotels?|hospitals?|petrol)\\b", q) && has("find|best|near", q)) {
            open(Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=" + Uri.encode(q))), "Here are places near you")
            return true
        }
        return false
    }

    private fun handle(heard: String) {
        confirm?.let { action ->
            confirm = null
            if (SystemClock.elapsedRealtime() < confirmUntil) {
                return if (Regex("\\b(yes|yeah|send)\\b", RegexOption.IGNORE_CASE).containsMatchIn(heard) &&
                    !Regex("\\b(no|don't|cancel)\\b", RegexOption.IGNORE_CASE).containsMatchIn(heard)) action()
                else say("Cancelled.")
            }
        }
        val named = Regex("\\bjarvis\\b\\W*(.*)", RegexOption.IGNORE_CASE).find(heard)
        val now = SystemClock.elapsedRealtime()
        // After "Hey Jarvis" the name is not needed until told to sleep.
        val q = named?.groupValues?.get(1)?.trim()
            ?: if (now < awakeUntil) heard.trim() else return restart()
        if (has("^(go to )?sleep\\b|that's all|thank you$", q)) {
            awakeUntil = 0
            return say("Going to sleep")
        }
        awakeUntil = Long.MAX_VALUE
        if (extra(q)) return
        Regex("\\b(?:tell|message|text) (?:(?:mr|mrs|ms)\\.? )?(.+?)(?: on (?:whatsapp|insta\\w*))? that (.+)",
            RegexOption.IGNORE_CASE).find(q)?.let {
            return tell(it.groupValues[1], it.groupValues[2], q.substringBefore(" that ").contains("insta", true))
        }
        if (Regex("\\b(my|new|any) (messages|emails?|mail)\\b", RegexOption.IGNORE_CASE).containsMatchIn(q)) return brief()
        if (q.contains("near me", true))
            return open(Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=" + Uri.encode(q))), "Here is what's near you")
        Regex("^(?:send (?:an )?)?email (?:saying |that )?(.+)", RegexOption.IGNORE_CASE).find(q)?.let {
            return open(Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:?body=" + Uri.encode(it.groupValues[1]))),
                "Draft ready. Add the person and press send")
        }
        if (has("\\bgoing out\\b|away mode on", q)) return away(true)
        if (has("\\bi(?: a|')m (back|home)\\b|come home|away mode off", q)) return away(false)
        if (has("^(pick up|answer)\\b|speaker on|turn on (the )?speaker", q)) return phone(q)
        if (has("(post|upload).*video", q)) return postVideo(q)
        val yt = "com.google.android.youtube"
        val search = Regex("(?:search youtube for|play) (.+?)(?: on youtube)?$", RegexOption.IGNORE_CASE).find(q)
        val msg = Regex("whatsapp (?:message )?(.+)", RegexOption.IGNORE_CASE).find(q)
        val app = mapOf("youtube" to yt, "whatsapp" to "com.whatsapp", "instagram" to "com.instagram.android")
            .entries.find { q.equals("open ${it.key}", true) }
        when {
            app != null -> open(packageManager.getLaunchIntentForPackage(app.value), "Opening ${app.key}")
            search != null -> open(view("https://www.youtube.com/results?search_query=" +
                Uri.encode(search.groupValues[1]), yt), "Searching YouTube")
            msg != null -> open(view("https://wa.me/?text=" + Uri.encode(msg.groupValues[1]),
                "com.whatsapp"), "Choose the contact")
            q.equals("stop listening", true) -> stopSelf()
            q.isEmpty() -> say("Yes?")
            else -> chat(q)
        }
    }

    override fun onResults(results: Bundle?) {
        val heard = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
        if (heard == null) restart() else handle(heard)
    }
    override fun onError(error: Int) { if (!speaking) restart(1000) }
    override fun onReadyForSpeech(params: Bundle?) {}
    override fun onBeginningOfSpeech() {}
    override fun onRmsChanged(rmsdB: Float) {}
    override fun onBufferReceived(buffer: ByteArray?) {}
    override fun onEndOfSpeech() {}
    override fun onPartialResults(partialResults: Bundle?) {}
    override fun onEvent(eventType: Int, params: Bundle?) {}

    override fun onDestroy() {
        main.removeCallbacksAndMessages(null)
        recognizer?.destroy()
        tts.shutdown()
        instance = null
        wakeLock?.release()
        super.onDestroy()
    }
}
