package com.ahmed.island

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

object Prefs {
    private fun p(c: Context) = c.getSharedPreferences("island", Context.MODE_PRIVATE)

    fun enabled(c: Context) = p(c).getBoolean("enabled", true)
    fun setEnabled(c: Context, v: Boolean) = p(c).edit().putBoolean("enabled", v).apply()

    fun hideOriginal(c: Context) = p(c).getBoolean("hide_original", true)
    fun setHideOriginal(c: Context, v: Boolean) = p(c).edit().putBoolean("hide_original", v).apply()

    /** Show message content on the lock screen (default: only "new notification from X"). */
    fun lockContent(c: Context) = p(c).getBoolean("lock_content", false)
    fun setLockContent(c: Context, v: Boolean) = p(c).edit().putBoolean("lock_content", v).apply()

    /** true: a single tap opens the app (long-press expands). false: tap expands (long-press opens the app). */
    fun tapOpens(c: Context) = p(c).getBoolean("tap_opens", true)
    fun setTapOpens(c: Context, v: Boolean) = p(c).edit().putBoolean("tap_opens", v).apply()

    /** Thin ring around the camera when nothing is happening. */
    fun idleRing(c: Context) = p(c).getBoolean("idle_ring", true)
    fun setIdleRing(c: Context, v: Boolean) = p(c).edit().putBoolean("idle_ring", v).apply()

    fun style(c: Context) = p(c).getInt("style", 0)
    fun setStyle(c: Context, v: Int) = p(c).edit().putInt("style", v).apply()

    fun blocked(c: Context): Set<String> = HashSet(p(c).getStringSet("blocked", emptySet()) ?: emptySet())
    fun setBlocked(c: Context, s: Set<String>) = p(c).edit().putStringSet("blocked", HashSet(s)).apply()

    /** Apps that posted notifications so far: package -> label. */
    fun seen(c: Context): Map<String, String> {
        val out = LinkedHashMap<String, String>()
        for (e in p(c).getStringSet("seen", emptySet()) ?: emptySet()) {
            val i = e.indexOf('|')
            if (i > 0) out[e.substring(0, i)] = e.substring(i + 1)
        }
        return out
    }

    fun addSeen(c: Context, pkg: String, label: String) {
        val cur = HashSet(p(c).getStringSet("seen", emptySet()) ?: emptySet())
        val entry = "$pkg|$label"
        if (cur.none { it.startsWith("$pkg|") }) {
            cur.add(entry)
            p(c).edit().putStringSet("seen", cur).apply()
        }
    }

    fun addHistory(c: Context, app: String, title: String, text: String) {
        val old = try {
            JSONArray(p(c).getString("history", "[]"))
        } catch (e: Exception) {
            JSONArray()
        }
        val out = JSONArray()
        out.put(
            JSONObject()
                .put("app", app)
                .put("title", title)
                .put("text", text)
                .put("t", System.currentTimeMillis())
        )
        for (i in 0 until minOf(old.length(), 59)) out.put(old.get(i))
        p(c).edit().putString("history", out.toString()).apply()
    }

    fun history(c: Context): List<JSONObject> {
        val arr = try {
            JSONArray(p(c).getString("history", "[]"))
        } catch (e: Exception) {
            JSONArray()
        }
        val list = ArrayList<JSONObject>()
        for (i in 0 until arr.length()) list.add(arr.getJSONObject(i))
        return list
    }
}
