package com.ahmed.island

import android.app.Activity
import android.app.AlertDialog
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Typeface
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : Activity() {

    private lateinit var statusV: TextView
    private val styleBtns = ArrayList<Button>()
    private val styleNames = listOf("⚫ أسود", "🎨 ألوان الجهاز", "🪟 شفاف")
    private val adbCmd = "adb shell pm grant com.ahmed.island android.permission.WRITE_SECURE_SETTINGS"

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun label(t: String, size: Float = 14f, bold: Boolean = false) = TextView(this).apply {
        text = t
        textSize = size
        if (bold) typeface = Typeface.DEFAULT_BOLD
        setPadding(0, dp(12), 0, dp(4))
    }

    private fun btn(t: String, onClick: () -> Unit) = Button(this).apply {
        text = t
        isAllCaps = false
        setOnClickListener { onClick() }
    }

    private fun hasSecure() =
        checkSelfPermission("android.permission.WRITE_SECURE_SETTINGS") == PackageManager.PERMISSION_GRANTED

    private fun toast(t: String) = Toast.makeText(this, t, Toast.LENGTH_LONG).show()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(24), dp(16), dp(32))
            layoutDirection = View.LAYOUT_DIRECTION_RTL
        }
        col.addView(label("🏝️ الجزيرة الديناميكية", 22f, true))
        statusV = label("", 14f)
        col.addView(statusV)

        // ---- permissions
        col.addView(label("الصلاحيات", 16f, true))
        col.addView(btn("1) السماح بالوصول للإشعارات") {
            startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
        })
        col.addView(btn("2) تفعيل خدمة الجزيرة (إمكانية الوصول)") {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        })
        col.addView(btn("3) السماح بالعرض فوق التطبيقات (مطلوب لفتح الإشعارات)") {
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
        })
        col.addView(label(
            "لو الخيارات رمادي: الإعدادات > التطبيقات > الجزيرة > ⋮ (فوق) > \"السماح بالإعدادات المقيّدة\" وارجع فعّلها.",
            12f
        ))

        // ---- style
        col.addView(label("الشكل (اضغط وهتشوف تجربة فورية)", 16f, true))
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        styleNames.forEachIndexed { i, _ ->
            val b = Button(this).apply {
                isAllCaps = false
                textSize = 12f
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                setOnClickListener {
                    Prefs.setStyle(this@MainActivity, i)
                    refresh()
                    IslandHub.refresh()
                    IslandHub.test(this@MainActivity)
                }
            }
            styleBtns.add(b)
            row.addView(b)
        }
        col.addView(row)

        // ---- behaviour
        col.addView(label("السلوك", 16f, true))
        col.addView(Switch(this).apply {
            text = "تشغيل الجزيرة"
            isChecked = Prefs.enabled(this@MainActivity)
            setOnCheckedChangeListener { _, v ->
                Prefs.setEnabled(this@MainActivity, v)
                IslandHub.refresh()
            }
        })
        col.addView(Switch(this).apply {
            text = "إخفاء الإشعار الأصلي (يظهر في الجزيرة بس)"
            isChecked = Prefs.hideOriginal(this@MainActivity)
            setOnCheckedChangeListener { _, v -> Prefs.setHideOriginal(this@MainActivity, v) }
        })
        col.addView(Switch(this).apply {
            text = "الضغطة الواحدة تفتح التطبيق (والضغط المطوّل يكبّر)"
            isChecked = Prefs.tapOpens(this@MainActivity)
            setOnCheckedChangeListener { _, v -> Prefs.setTapOpens(this@MainActivity, v) }
        })
        col.addView(Switch(this).apply {
            text = "إطار رفيع حوالين الكاميرا وقت الراحة"
            isChecked = Prefs.idleRing(this@MainActivity)
            setOnCheckedChangeListener { _, v ->
                Prefs.setIdleRing(this@MainActivity, v)
                IslandHub.refresh()
            }
        })
        col.addView(Switch(this).apply {
            text = "إظهار نص الرسالة على شاشة القفل"
            isChecked = Prefs.lockContent(this@MainActivity)
            setOnCheckedChangeListener { _, v -> Prefs.setLockContent(this@MainActivity, v) }
        })
        col.addView(Switch(this).apply {
            text = "قفل فقاعات إشعارات النظام (يحتاج أمر ADB)"
            isChecked = try {
                Settings.Global.getInt(contentResolver, "heads_up_notifications_enabled", 1) == 0
            } catch (e: Exception) {
                false
            }
            setOnCheckedChangeListener { b, v ->
                if (!hasSecure()) {
                    if (v) {
                        toast("لازم تنفّذ أمر ADB الأول")
                        b.isChecked = false
                    }
                } else {
                    try {
                        Settings.Global.putInt(contentResolver, "heads_up_notifications_enabled", if (v) 0 else 1)
                    } catch (e: Exception) {
                        toast("فشل: ${e.message}")
                    }
                }
            }
        })

        // ---- tools
        col.addView(label("أدوات", 16f, true))
        col.addView(btn("▶️ تجربة إشعار") {
            if (!IslandHub.ready()) toast("فعّل الوصول للإشعارات الأول") else IslandHub.test(this)
        })
        col.addView(btn("⏱️ تجربة نشاط (مؤقت 30 ثانية)") {
            if (!IslandHub.ready()) toast("فعّل الوصول للإشعارات الأول") else IslandHub.testActivity(this)
        })
        col.addView(btn("📱 التطبيقات اللي تظهر في الجزيرة") { showAppFilter() })
        col.addView(btn("📜 سجل الإشعارات") { showHistory() })

        // ---- never get killed
        col.addView(label("عشان النظام ميقفلهاش", 16f, true))
        col.addView(btn("🔋 إعدادات البطارية (اختار: بدون قيود)") {
            try {
                startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
            } catch (e: Exception) {
                startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
            }
        })
        col.addView(btn("⚙️ إعدادات التطبيق (التشغيل التلقائي)") {
            startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
        })
        col.addView(label(
            "• في إعدادات التطبيق: فعّل \"التشغيل التلقائي\" و\"التشغيل في الخلفية\" وخلّي البطارية \"بدون قيود\".\n" +
                "• افتح شاشة التطبيقات الأخيرة (Recents) واقفل بطاقة الجزيرة (أيقونة القفل أو اسحبها لتحت).",
            12f
        ))

        // ---- adb
        col.addView(label("أمر ADB (مرة واحدة من الكمبيوتر)", 16f, true))
        col.addView(TextView(this).apply {
            text = adbCmd
            textSize = 12f
            setTextIsSelectable(true)
            layoutDirection = View.LAYOUT_DIRECTION_LTR
        })
        col.addView(btn("تفعيل الخدمات تلقائياً (بعد الأمر)") {
            if (!hasSecure()) toast("لازم تنفّذ أمر ADB الأول") else {
                ensureServices()
                toast("تم ✅")
                refresh()
            }
        })

        setContentView(ScrollView(this).apply { addView(col) })
    }

    override fun onResume() {
        super.onResume()
        if (hasSecure()) ensureServices()
        refresh()
    }

    private fun enabledList(key: String) = Settings.Secure.getString(contentResolver, key) ?: ""

    private fun listenerEnabled() = enabledList("enabled_notification_listeners").contains("$packageName/")
    private fun a11yEnabled() = enabledList("enabled_accessibility_services").contains("$packageName/")

    private fun enableSecure(key: String, cn: ComponentName) {
        val cur = enabledList(key)
        if (cur.contains(cn.flattenToString()) || cur.contains(cn.flattenToShortString())) return
        Settings.Secure.putString(contentResolver, key, if (cur.isEmpty()) cn.flattenToString() else "$cur:${cn.flattenToString()}")
    }

    private fun ensureServices() {
        try {
            enableSecure("enabled_notification_listeners", ComponentName(this, IslandService::class.java))
            enableSecure("enabled_accessibility_services", ComponentName(this, IslandAccessibility::class.java))
            Settings.Secure.putInt(contentResolver, "accessibility_enabled", 1)
        } catch (e: Exception) {
            toast("فشل: ${e.message}")
        }
    }

    private fun refresh() {
        fun mark(b: Boolean) = if (b) "✅" else "❌"
        statusV.text = mark(listenerEnabled()) + " الوصول للإشعارات\n" +
            mark(a11yEnabled()) + " خدمة الجزيرة (شاشة القفل)\n" +
            mark(Settings.canDrawOverlays(this)) + " العرض فوق التطبيقات (لفتح الإشعارات)\n" +
            mark(hasSecure()) + " صلاحية ADB"
        val cur = Prefs.style(this)
        styleBtns.forEachIndexed { i, b -> b.text = (if (i == cur) "✓ " else "") + styleNames[i] }
    }

    private fun showAppFilter() {
        val seen = Prefs.seen(this).entries.sortedBy { it.value.lowercase() }
        if (seen.isEmpty()) {
            toast("لسه مفيش إشعارات وصلت. جرّب بعد أول إشعار.")
            return
        }
        val blocked = Prefs.blocked(this).toMutableSet()
        val labels = seen.map { it.value }.toTypedArray<CharSequence>()
        val checked = BooleanArray(seen.size) { !blocked.contains(seen[it].key) }
        AlertDialog.Builder(this)
            .setTitle("اختار التطبيقات اللي تظهر")
            .setMultiChoiceItems(labels, checked) { _, i, on ->
                if (on) blocked.remove(seen[i].key) else blocked.add(seen[i].key)
            }
            .setPositiveButton("حفظ") { _, _ -> Prefs.setBlocked(this, blocked) }
            .setNegativeButton("إلغاء", null)
            .show()
    }

    private fun showHistory() {
        val fmt = SimpleDateFormat("HH:mm  dd/MM", Locale.getDefault())
        val sb = StringBuilder()
        Prefs.history(this).take(40).forEach {
            sb.append(fmt.format(Date(it.optLong("t"))))
                .append("  •  ").append(it.optString("app")).append("\n")
                .append(it.optString("title")).append("\n")
                .append(it.optString("text")).append("\n\n")
        }
        AlertDialog.Builder(this)
            .setTitle("سجل الإشعارات")
            .setMessage(if (sb.isEmpty()) "مفيش إشعارات لسه" else sb.toString())
            .setPositiveButton("تمام", null)
            .show()
    }
}
