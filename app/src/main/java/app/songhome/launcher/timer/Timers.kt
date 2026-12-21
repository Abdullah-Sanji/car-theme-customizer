package app.songhome.launcher.timer

import app.songhome.launcher.settings.Prefs
import org.json.JSONException
import org.json.JSONObject

sealed class TimerState {
    object Idle : TimerState() { override fun toString() = "Idle" }
    data class Running(val remainingMs: Long) : TimerState()
    object Done : TimerState() { override fun toString() = "Done" }
}

/**
 * The end times of the timer cards, kept in the main prefs (`timers`: `{"<cardId>":{"end":ms,"dur":ms}}`) so a timer keeps
 * counting through process death. Wall-clock based: [TimerState.Running.remainingMs] is `min(end - now, dur)`, so a clock set
 * backwards never shows more than the timer's own length. Nothing here schedules anything: no alarm, no service. A corrupt
 * value reads as no timers and the next write replaces it. Prefs not loaded yet: everything reads Idle and writes are dropped.
 */
class Timers(private val prefs: () -> Prefs?) {
    private class Entry(val end: Long, val dur: Long)

    private fun read(p: Prefs): MutableMap<String, Entry> {
        val out = LinkedHashMap<String, Entry>()
        val raw = p.timers
        if (raw.isEmpty()) return out
        try {
            val o = JSONObject(raw)
            for (id in o.keys()) {
                val e = o.optJSONObject(id) ?: continue
                if (!e.has("end") || !e.has("dur")) continue
                val end = e.get("end") as? Number ?: continue
                val dur = e.get("dur") as? Number ?: continue
                if (dur.toLong() <= 0) continue
                out[id] = Entry(end.toLong(), dur.toLong())
            }
        } catch (e: JSONException) {
            out.clear()
        }
        return out
    }

    private fun write(p: Prefs, m: Map<String, Entry>) {
        val o = JSONObject()
        for ((id, e) in m) o.put(id, JSONObject().put("end", e.end).put("dur", e.dur))
        p.timers = if (m.isEmpty()) "" else o.toString()
    }

    fun state(cardId: String, nowMs: Long): TimerState {
        val p = prefs() ?: return TimerState.Idle
        val e = read(p)[cardId] ?: return TimerState.Idle
        val left = e.end - nowMs
        return if (left <= 0) TimerState.Done else TimerState.Running(minOf(left, e.dur))
    }

    /** Starts (or restarts) the timer of [cardId] for [minutes], clamped to 1..180. */
    fun start(cardId: String, minutes: Int, nowMs: Long) {
        val p = prefs() ?: return
        val m = read(p)
        // Timers that ended more than a day ago and were never cleared are forgotten.
        m.entries.removeAll { nowMs - it.value.end > STALE_MS }
        val dur = minutes.coerceIn(MIN_MINUTES, MAX_MINUTES) * MINUTE_MS
        m[cardId] = Entry(nowMs + dur, dur)
        write(p, m)
    }

    /** +5 minutes on a running timer; the remaining time never goes over 10 hours. Not running: starts 5 minutes. */
    fun addFive(cardId: String, nowMs: Long) {
        val p = prefs() ?: return
        val m = read(p)
        val e = m[cardId]
        if (e == null || e.end <= nowMs) return start(cardId, 5, nowMs)
        val end = minOf(e.end + 5 * MINUTE_MS, nowMs + MAX_TOTAL_MS)
        val dur = minOf(maxOf(e.dur + 5 * MINUTE_MS, end - nowMs), MAX_TOTAL_MS)
        m[cardId] = Entry(end, dur)
        write(p, m)
    }

    fun clear(cardId: String) {
        val p = prefs() ?: return
        val m = read(p)
        if (m.remove(cardId) != null) write(p, m)
    }

    /** Forgets the timers of cards that are not in [liveIds]. */
    internal fun prune(liveIds: Set<String>) {
        val p = prefs() ?: return
        val m = read(p)
        if (m.keys.retainAll(liveIds)) write(p, m)
    }

    companion object {
        const val MIN_MINUTES = 1
        const val MAX_MINUTES = 180
        private const val MINUTE_MS = 60_000L
        const val MAX_TOTAL_MS = 10 * 60 * MINUTE_MS
        private const val STALE_MS = 24 * 60 * MINUTE_MS
    }
}
