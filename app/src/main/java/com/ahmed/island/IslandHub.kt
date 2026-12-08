package com.ahmed.island

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.WindowManager

/** Single place that owns the island and the list of live activities. */
object IslandHub {
    private val activities = LinkedHashMap<String, IslandActivity>()
    private val recent = ArrayList<IslandItem>()
    private var a11yCtx: Context? = null
    private var listenerCtx: Context? = null
    private var island: Island? = null
    private val main = Handler(Looper.getMainLooper())

    fun sorted(): List<IslandActivity> = activities.values.sortedByDescending { it.priority }

    fun ready(): Boolean = island != null
    fun usingAccessibility(): Boolean = a11yCtx != null

    fun setA11y(c: Context?) {
        a11yCtx = c
        rebuild()
    }

    fun setListener(c: Context?) {
        listenerCtx = c
        rebuild()
    }

    private fun rebuild() {
        island?.destroy()
        island = null
        val a = a11yCtx
        val l = listenerCtx
        island = when {
            a != null -> Island(a, WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY)
            l != null -> Island(l, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY)
            else -> null
        }
        island?.refresh()
    }

    fun alert(item: IslandItem) {
        if (item.inbox) addRecent(item)
        island?.enqueue(item)
    }

    fun refresh() {
        island?.refresh()
    }

    // ---- unread notifications (kept after the banner disappears)
    fun recentList(): List<IslandItem> = ArrayList(recent)
    fun recentCount(): Int = recent.size

    private fun addRecent(i: IslandItem) {
        recent.add(0, i)
        while (recent.size > 15) recent.removeAt(recent.size - 1)
        island?.recentChanged()
    }

    fun removeRecent(i: IslandItem) {
        if (recent.remove(i)) island?.recentChanged()
    }

    fun clearRecent() {
        if (recent.isNotEmpty()) {
            recent.clear()
            island?.recentChanged()
        }
    }

    fun setActivity(a: IslandActivity) {
        activities[a.key] = a
        island?.activitiesChanged()
    }

    fun removeActivity(key: String) {
        if (activities.remove(key) != null) island?.activitiesChanged()
    }

    fun clearAll() {
        activities.clear()
        island?.activitiesChanged()
    }

    fun test(ctx: Context) {
        val icon = try {
            ctx.packageManager.getApplicationIcon(ctx.packageName)
        } catch (e: Exception) {
            null
        }
        alert(
            IslandItem(
                title = "تجربة الجزيرة",
                text = "لو شايف الكلام ده يبقى الشكل شغال. اضغط عليّا عشان أتوسّع وأعرض النص كله وأزرار الأكشن",
                icon = icon,
                emoji = "✅",
                actions = listOf(IslandAction("تمام") {}, IslandAction("إغلاق") {}),
                inbox = true,
                durationMs = 5000
            )
        )
    }

    fun testActivity(ctx: Context) {
        setActivity(
            IslandActivity(
                "demo", 50,
                IslandItem(
                    title = "مؤقت تجريبي",
                    text = "ده نشاط شغال في الخلفية",
                    emoji = "⏱️",
                    chronoBase = SystemClock.elapsedRealtime(),
                    actions = listOf(IslandAction("إيقاف") { removeActivity("demo") }),
                    durationMs = 0
                )
            )
        )
        main.postDelayed({ removeActivity("demo") }, 30000)
    }
}
