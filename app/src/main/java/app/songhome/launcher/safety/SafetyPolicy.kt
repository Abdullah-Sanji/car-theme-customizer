package app.songhome.launcher.safety

import kotlinx.serialization.Serializable

enum class EventKind { CRASH, FREEZE }

@Serializable
data class SafetyEvent(val kind: EventKind, val atMillis: Long)

enum class Verdict { NORMAL, SAFE_MODE, HAND_BACK }

object SafetyPolicy {
    const val WINDOW_MS = 600_000L
    const val FREEZE_MS = 5_000L

    /** Counts events with now - WINDOW_MS <= at <= now; future timestamps (clock skew) are ignored. */
    fun verdict(events: List<SafetyEvent>, nowMillis: Long): Verdict {
        val recent = events.count { it.atMillis <= nowMillis && it.atMillis >= nowMillis - WINDOW_MS }
        return when {
            recent == 0 -> Verdict.NORMAL
            recent == 1 -> Verdict.SAFE_MODE
            else -> Verdict.HAND_BACK
        }
    }

    /** A heartbeat in the future (clock jumped back) is not a freeze. */
    fun isFrozen(lastHeartbeatMillis: Long, nowMillis: Long): Boolean =
        lastHeartbeatMillis <= nowMillis && nowMillis - lastHeartbeatMillis >= FREEZE_MS
}
