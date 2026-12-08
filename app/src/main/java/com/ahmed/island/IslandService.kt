package com.ahmed.island

import android.app.KeyguardManager
import android.app.Notification
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.media.AudioManager
import android.media.AudioRecordingConfiguration
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.BatteryManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification

/** Reads notifications, calls, music, charging and mic usage and feeds them to the island. */
class IslandService : NotificationListenerService() {

    companion object {
        @Volatile
        var instance: IslandService? = null
    }

    private val main = Handler(Looper.getMainLooper())
    private var batteryRx: BroadcastReceiver? = null
    private var recCb: AudioManager.AudioRecordingCallback? = null
    private var msm: MediaSessionManager? = null
    private var controllers: List<MediaController> = emptyList()
    private var lastPlugged: Boolean? = null
    private var fullShown = false
    private var micActive = false
    private var lastSig = ""
    private var lastSigTime = 0L
    private var lastPlayingAt = 0L
    private val callAlerted = HashSet<String>()

    // ---------------------------------------------------------------- lifecycle

    override fun onListenerConnected() {
        instance = this
        IslandHub.setListener(this)
        registerBattery()
        registerMic()
        registerMedia()
        try {
            activeNotifications?.forEach { process(it, true) }
        } catch (e: Exception) {
        }
    }

    override fun onListenerDisconnected() {
        cleanup()
        try {
            requestRebind(ComponentName(this, IslandService::class.java))
        } catch (e: Exception) {
        }
    }

    override fun onDestroy() {
        cleanup()
        super.onDestroy()
    }

    private fun cleanup() {
        batteryRx?.let {
            try {
                unregisterReceiver(it)
            } catch (e: Exception) {
            }
        }
        batteryRx = null
        recCb?.let {
            try {
                getSystemService(AudioManager::class.java)?.unregisterAudioRecordingCallback(it)
            } catch (e: Exception) {
            }
        }
        recCb = null
        try {
            msm?.removeOnActiveSessionsChangedListener(sessionsListener)
        } catch (e: Exception) {
        }
        msm = null
        controllers.forEach {
            try {
                it.unregisterCallback(mediaCb)
            } catch (e: Exception) {
            }
        }
        controllers = emptyList()
        IslandHub.clearAll()
        IslandHub.setListener(null)
        instance = null
    }

    // ---------------------------------------------------------------- helpers

    private fun appLabel(pkg: String): String = try {
        packageManager.getApplicationLabel(packageManager.getApplicationInfo(pkg, 0)).toString()
    } catch (e: Exception) {
        pkg
    }

    private fun appIcon(pkg: String): Drawable? = try {
        packageManager.getApplicationIcon(pkg)
    } catch (e: Exception) {
        null
    }

    private fun contentTap(n: Notification): (() -> Unit)? {
        val pi = n.contentIntent ?: return null
        return { Launch.send(this, pi) }
    }

    private fun tintFor(label: String): Int {
        val s = label.lowercase()
        val red = listOf("decline", "reject", "hang", "end call", "end", "dismiss", "رفض", "إنهاء", "انهاء", "قطع", "إنهاء المكالمة")
        val green = listOf("answer", "accept", "pick", "رد", "قبول", "إجابة", "اجابة")
        return when {
            red.any { s.contains(it) } -> 2
            green.any { s == it || s.startsWith(it) } -> 1
            else -> 0
        }
    }

    private fun actionsFrom(n: Notification, call: Boolean = false): List<IslandAction> {
        val out = ArrayList<IslandAction>()
        n.actions?.forEach { a ->
            val l = a.title?.toString()
            val ai = a.actionIntent
            val hasReply = a.remoteInputs != null && a.remoteInputs.isNotEmpty()
            if (l != null && ai != null && !hasReply && out.size < 3) {
                out.add(IslandAction(l, false, null, if (call) tintFor(l) else 0) { Launch.send(this, ai) })
            }
        }
        return out
    }

    // ---------------------------------------------------------------- notifications

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        process(sbn, false)
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification) {
        IslandHub.removeActivity("n:" + sbn.key)
        callAlerted.remove(sbn.key)
    }

    private fun process(sbn: StatusBarNotification, initial: Boolean) {
        if (!Prefs.enabled(this)) return
        val pkg = sbn.packageName
        if (pkg == packageName) return
        val n = sbn.notification ?: return
        val ex = n.extras
        val label = appLabel(pkg)
        Prefs.addSeen(this, pkg, label)
        if (Prefs.blocked(this).contains(pkg)) return

        val isMedia = n.category == Notification.CATEGORY_TRANSPORT ||
            ex.getString(Notification.EXTRA_TEMPLATE)?.endsWith("MediaStyle") == true
        if (isMedia) return

        val title = ex.getCharSequence(Notification.EXTRA_TITLE)?.toString() ?: ""
        val text = (ex.getCharSequence(Notification.EXTRA_BIG_TEXT)
            ?: ex.getCharSequence(Notification.EXTRA_TEXT))?.toString() ?: ""
        val icon = appIcon(pkg)
        val ongoing = sbn.isOngoing || (n.flags and Notification.FLAG_FOREGROUND_SERVICE != 0)

        if (n.category == Notification.CATEGORY_CALL) {
            handleCall(sbn, n, title, label, icon)
            return
        }
        if (ongoing) {
            handleOngoing(sbn, n, title, text, label, icon)
            return
        }
        if (initial) return
        if (n.flags and Notification.FLAG_GROUP_SUMMARY != 0) return
        if (title.isEmpty() && text.isEmpty()) return

        val sig = sbn.key + "|" + title + "|" + text
        val now = System.currentTimeMillis()
        if (sig == lastSig && now - lastSigTime < 1500) return
        lastSig = sig
        lastSigTime = now

        Prefs.addHistory(this, label, title, text)

        // Lock screen: only "new notification from X", without the message itself.
        val locked = getSystemService(KeyguardManager::class.java)?.isKeyguardLocked == true
        val hide = locked && !Prefs.lockContent(this)
        val shownTitle = when {
            hide -> label
            title.isNotEmpty() -> "$label • $title"
            else -> label
        }
        val shownText = if (hide) "لديك إشعار جديد" else text

        IslandHub.alert(
            IslandItem(
                title = shownTitle,
                text = shownText,
                icon = icon,
                onTap = contentTap(n),
                actions = if (hide) emptyList() else actionsFrom(n),
                durationMs = 5000,
                inbox = true
            )
        )

        if (Prefs.hideOriginal(this) && sbn.isClearable) {
            cancelNotification(sbn.key)
        }
    }

    private fun handleCall(sbn: StatusBarNotification, n: Notification, title: String, label: String, icon: Drawable?) {
        val ex = n.extras
        val chrono = ex.getBoolean(Notification.EXTRA_SHOW_CHRONOMETER, false) && n.`when` > 0
        val base = if (chrono) SystemClock.elapsedRealtime() - (System.currentTimeMillis() - n.`when`) else null
        val incoming = !chrono
        val item = IslandItem(
            title = if (title.isNotEmpty()) title else label,
            text = (if (incoming) "مكالمة واردة" else "مكالمة جارية") + " • " + label,
            icon = icon,
            emoji = "📞",
            chronoBase = base,
            onTap = contentTap(n),
            actions = actionsFrom(n, true),
            durationMs = 20000,
            autoExpand = incoming
        )
        IslandHub.setActivity(IslandActivity("n:" + sbn.key, 100, item))
        if (incoming && callAlerted.add(sbn.key)) IslandHub.alert(item)
    }

    private fun handleOngoing(
        sbn: StatusBarNotification, n: Notification, title: String, text: String, label: String, icon: Drawable?
    ) {
        val ex = n.extras
        val hasChrono = ex.getBoolean(Notification.EXTRA_SHOW_CHRONOMETER, false) && n.`when` > 0
        val max = ex.getInt(Notification.EXTRA_PROGRESS_MAX, 0)
        val prog = ex.getInt(Notification.EXTRA_PROGRESS, 0)
        if (!hasChrono && max <= 0) return
        val base = if (hasChrono) SystemClock.elapsedRealtime() - (System.currentTimeMillis() - n.`when`) else null
        val right = if (max > 0) "${prog * 100 / max}%" else null
        IslandHub.setActivity(
            IslandActivity(
                "n:" + sbn.key, 30,
                IslandItem(
                    title = if (title.isNotEmpty()) title else label,
                    text = text,
                    icon = icon,
                    emoji = if (hasChrono) "⏱️" else "⬇️",
                    rightText = right,
                    progress = if (max > 0) prog * 100 / max else -1,
                    chronoBase = base,
                    onTap = contentTap(n),
                    actions = actionsFrom(n),
                    durationMs = 0
                )
            )
        )
    }

    // ---------------------------------------------------------------- charging

    private fun registerBattery() {
        if (batteryRx != null) return
        val rx = object : BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) {
                val plugged = i.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0
                val scale = i.getIntExtra(BatteryManager.EXTRA_SCALE, 100).coerceAtLeast(1)
                val level = i.getIntExtra(BatteryManager.EXTRA_LEVEL, 0) * 100 / scale
                val prev = lastPlugged
                lastPlugged = plugged
                if (!Prefs.enabled(this@IslandService)) return
                if (plugged) {
                    IslandHub.setActivity(
                        IslandActivity(
                            "battery", 20,
                            IslandItem(
                                title = "جاري الشحن",
                                text = "البطارية $level%",
                                emoji = "⚡",
                                rightText = "$level%",
                                durationMs = 0
                            )
                        )
                    )
                } else {
                    IslandHub.removeActivity("battery")
                }
                if (prev != null && prev != plugged) {
                    fullShown = false
                    IslandHub.alert(
                        IslandItem(
                            title = if (plugged) "بدأ الشحن" else "تم فصل الشاحن",
                            text = "البطارية $level%",
                            emoji = if (plugged) "⚡" else "🔌",
                            durationMs = 3000
                        )
                    )
                } else if (plugged && level >= 100 && !fullShown) {
                    fullShown = true
                    IslandHub.alert(
                        IslandItem(title = "البطارية اكتملت", text = "تقدر تفصل الشاحن", emoji = "🔋", durationMs = 3000)
                    )
                }
            }
        }
        val filter = IntentFilter(Intent.ACTION_BATTERY_CHANGED)
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(rx, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            registerReceiver(rx, filter)
        }
        batteryRx = rx
    }

    // ---------------------------------------------------------------- microphone

    private fun registerMic() {
        if (recCb != null) return
        val am = getSystemService(AudioManager::class.java) ?: return
        val cb = object : AudioManager.AudioRecordingCallback() {
            override fun onRecordingConfigChanged(configs: MutableList<AudioRecordingConfiguration>?) {
                val active = !configs.isNullOrEmpty()
                if (active != micActive) {
                    micActive = active
                    if (active && Prefs.enabled(this@IslandService)) {
                        IslandHub.setActivity(
                            IslandActivity(
                                "mic", 40,
                                IslandItem(
                                    title = "الميكروفون يعمل",
                                    text = "في تطبيق بيستخدم الميكروفون دلوقتي",
                                    emoji = "🎙️",
                                    rightText = "●",
                                    durationMs = 0
                                )
                            )
                        )
                    } else {
                        IslandHub.removeActivity("mic")
                    }
                }
            }
        }
        am.registerAudioRecordingCallback(cb, main)
        recCb = cb
    }

    // ---------------------------------------------------------------- music

    private val mediaCb = object : MediaController.Callback() {
        override fun onPlaybackStateChanged(state: PlaybackState?) {
            updateMusic()
        }

        override fun onMetadataChanged(metadata: MediaMetadata?) {
            updateMusic()
        }
    }

    private val sessionsListener = MediaSessionManager.OnActiveSessionsChangedListener { list ->
        bindSessions(list ?: emptyList())
    }

    private fun registerMedia() {
        if (msm != null) return
        val m = getSystemService(MediaSessionManager::class.java) ?: return
        val cn = ComponentName(this, IslandService::class.java)
        try {
            m.addOnActiveSessionsChangedListener(sessionsListener, cn)
            msm = m
            bindSessions(m.getActiveSessions(cn))
        } catch (e: SecurityException) {
        }
    }

    private fun bindSessions(list: List<MediaController>) {
        controllers.forEach {
            try {
                it.unregisterCallback(mediaCb)
            } catch (e: Exception) {
            }
        }
        controllers = list
        list.forEach { it.registerCallback(mediaCb) }
        updateMusic()
    }

    private fun updateMusic() {
        val now = SystemClock.elapsedRealtime()
        val playing = controllers.firstOrNull { it.playbackState?.state == PlaybackState.STATE_PLAYING }
        if (playing != null) lastPlayingAt = now
        val c = playing ?: controllers.firstOrNull {
            it.playbackState?.state == PlaybackState.STATE_PAUSED && now - lastPlayingAt < 60000
        }
        if (c == null || !Prefs.enabled(this)) {
            IslandHub.removeActivity("music")
            return
        }
        if (playing == null) {
            // paused: keep the pill for one minute so it can be resumed from the island
            main.postDelayed({ updateMusic() }, 61000)
        }
        val isPlaying = playing != null
        val md = c.metadata
        val title = md?.getString(MediaMetadata.METADATA_KEY_TITLE) ?: "الموسيقى"
        val artist = md?.getString(MediaMetadata.METADATA_KEY_ARTIST) ?: ""
        val art = md?.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART) ?: md?.getBitmap(MediaMetadata.METADATA_KEY_ART)
        val icon: Drawable? = art?.let { BitmapDrawable(resources, it) }
        val tc = c.transportControls
        IslandHub.setActivity(
            IslandActivity(
                "music", 60,
                IslandItem(
                    title = title,
                    text = artist,
                    icon = icon,
                    emoji = "🎵",
                    rightText = if (isPlaying) "♪" else "⏸",
                    circleIcon = true,
                    durationMs = 0,
                    actions = listOf(
                        IslandAction("prev", true, "prev") { tc.skipToPrevious() },
                        IslandAction("play", true, if (isPlaying) "pause" else "play") {
                            if (c.playbackState?.state == PlaybackState.STATE_PLAYING) tc.pause() else tc.play()
                        },
                        IslandAction("next", true, "next") { tc.skipToNext() }
                    ),
                    onTap = {
                        try {
                            c.sessionActivity?.send()
                        } catch (e: Exception) {
                        }
                    }
                )
            )
        )
    }
}
