package com.wajo.breakthrough

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

data class LogEntry(
    val timeMillis: Long,
    val numberDisplay: String,
    val source: String,
    val actionLabel: String,
    val reason: String
)

/**
 * On-device-only spike storage. No account, no server, no analytics; phone
 * numbers never leave this app's private preferences. Uses apply() so no
 * write blocks the caller, which matters inside the screening callback.
 */
class SpikeStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    var focusOn: Boolean
        get() = prefs.getBoolean(KEY_FOCUS, false)
        set(value) { prefs.edit().putBoolean(KEY_FOCUS, value).apply() }

    var watchRunning: Boolean
        get() = prefs.getBoolean(KEY_WATCH, false)
        set(value) { prefs.edit().putBoolean(KEY_WATCH, value).apply() }

    fun vips(): List<String> =
        prefs.getStringSet(KEY_VIPS, emptySet()).orEmpty().sorted()

    fun addVip(rawNumber: String): Boolean {
        val canonical = Rules.canonical(rawNumber)
        if (canonical.isEmpty()) return false
        val current = prefs.getStringSet(KEY_VIPS, emptySet()).orEmpty().toMutableSet()
        val added = current.add(canonical)
        if (added) prefs.edit().putStringSet(KEY_VIPS, current).apply()
        return added
    }

    fun removeVip(canonicalNumber: String) {
        val current = prefs.getStringSet(KEY_VIPS, emptySet()).orEmpty().toMutableSet()
        if (current.remove(canonicalNumber)) {
            prefs.edit().putStringSet(KEY_VIPS, current).apply()
        }
    }

    fun isVip(rawNumber: String): Boolean {
        val canonical = Rules.canonical(rawNumber)
        if (canonical.isEmpty()) return false
        return canonical in prefs.getStringSet(KEY_VIPS, emptySet()).orEmpty()
    }

    fun lastCallAt(rawNumber: String): Long {
        val canonical = Rules.canonical(rawNumber)
        if (canonical.isEmpty()) return 0L
        return prefs.getLong(KEY_LAST_PREFIX + canonical, 0L)
    }

    /** Records this call as the most recent one for its number. Call AFTER deciding. */
    fun recordCall(rawNumber: String, nowMillis: Long) {
        val canonical = Rules.canonical(rawNumber)
        if (canonical.isEmpty()) return
        prefs.edit().putLong(KEY_LAST_PREFIX + canonical, nowMillis).apply()
    }

    // ---------- decision log ----------

    fun appendLog(entry: LogEntry) {
        val existing = logs().toMutableList()
        existing.add(entry)
        val trimmed = existing.takeLast(MAX_LOG_ENTRIES)
        val array = JSONArray()
        trimmed.forEach { item ->
            array.put(
                JSONObject()
                    .put("t", item.timeMillis)
                    .put("n", item.numberDisplay)
                    .put("s", item.source)
                    .put("a", item.actionLabel)
                    .put("r", item.reason)
            )
        }
        prefs.edit().putString(KEY_LOG, array.toString()).apply()
    }

    fun logs(): List<LogEntry> {
        val raw = prefs.getString(KEY_LOG, null) ?: return emptyList()
        return try {
            val array = JSONArray(raw)
            List(array.length()) { index ->
                val obj = array.optJSONObject(index) ?: JSONObject()
                LogEntry(
                    timeMillis = obj.optLong("t", 0L),
                    numberDisplay = obj.optString("n", ""),
                    source = obj.optString("s", ""),
                    actionLabel = obj.optString("a", ""),
                    reason = obj.optString("r", "")
                )
            }
        } catch (e: Exception) {
            emptyList()
        }
    }

    fun clearLog() {
        prefs.edit().remove(KEY_LOG).apply()
    }

    // ---------- diagnostic event log ----------

    /**
     * One line per thing that happened, capped, so the verdict can tell
     * "service never created" apart from "bound but no calls" apart from
     * "the process was killed".
     */
    fun logEvent(tag: String, detail: String) {
        val existing = events().toMutableList()
        existing.add(Triple(System.currentTimeMillis(), tag, detail))
        val trimmed = existing.takeLast(MAX_EVENTS)
        val array = JSONArray()
        trimmed.forEach { (t, tag2, detail2) ->
            array.put(JSONObject().put("t", t).put("tag", tag2).put("d", detail2))
        }
        prefs.edit().putString(KEY_EVENTS, array.toString()).apply()
    }

    fun events(): List<Triple<Long, String, String>> {
        val raw = prefs.getString(KEY_EVENTS, null) ?: return emptyList()
        return try {
            val array = JSONArray(raw)
            List(array.length()) { index ->
                val obj = array.optJSONObject(index) ?: JSONObject()
                Triple(obj.optLong("t", 0L), obj.optString("tag", ""), obj.optString("d", ""))
            }
        } catch (e: Exception) {
            emptyList()
        }
    }

    fun firstEventAt(tag: String, detail: String): Long =
        events().firstOrNull { it.second == tag && it.third.startsWith(detail) }?.first ?: 0L

    fun ringingSeen(): Boolean = events().any { it.second == "PHONE" && it.third.contains("RINGING") }

    fun clearEvents() {
        prefs.edit().remove(KEY_EVENTS).apply()
    }

    companion object {
        private const val PREFS = "breakthrough_spike"
        private const val KEY_FOCUS = "focus_on"
        private const val KEY_WATCH = "watch_running"
        private const val KEY_VIPS = "vip_numbers"
        private const val KEY_LAST_PREFIX = "last_"
        private const val KEY_LOG = "log_json"
        private const val KEY_EVENTS = "events_json"
        private const val MAX_LOG_ENTRIES = 100
        private const val MAX_EVENTS = 300
    }
}
