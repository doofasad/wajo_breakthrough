package com.wajo.breakthrough

/** What the screening service should do with a call while focus is on. */
enum class Action { RING, SILENCE }

data class Decision(
    val action: Action,
    val reasonCode: String,
    val explanation: String
)

/**
 * Pure decision rules for the spike, free of Android APIs so they run as JVM
 * unit tests: rules decide, Android adapters apply.
 *
 *   - Focus off: every call rings normally.
 *   - Focus on:  VIP rings, a repeat call from the same number inside the
 *     window rings, everything else (including withheld numbers) is silenced.
 *
 * Silencing means "not allowed to ring, not rejected": the caller can still
 * reach voicemail, and the call log and missed-call notice survive.
 */
object Rules {
    const val REPEAT_WINDOW_MS: Long = 3 * 60 * 1000L

    /**
     * Canonical form for matching: digits only, last 10 digits when longer.
     * +91 98765..., 098765... and 98765... compare equal for typical Indian
     * numbers while staying simple and predictable.
     */
    fun canonical(raw: String): String {
        val digits = raw.filter { it.isDigit() }
        return if (digits.length > 10) digits.takeLast(10) else digits
    }

    fun decide(
        rawNumber: String,
        isVip: Boolean,
        lastCallAtMillis: Long,
        nowMillis: Long,
        focusOn: Boolean,
        repeatWindowMs: Long = REPEAT_WINDOW_MS
    ): Decision {
        if (!focusOn) {
            return Decision(Action.RING, "focus_off", "Focus is off, so calls ring normally.")
        }
        val number = canonical(rawNumber)
        if (number.isEmpty()) {
            return Decision(Action.SILENCE, "withheld", "Withheld number while focus is on.")
        }
        if (isVip) {
            return Decision(Action.RING, "vip", "VIP caller rings through.")
        }
        val sinceLast = nowMillis - lastCallAtMillis
        if (lastCallAtMillis > 0L && sinceLast in 0..repeatWindowMs) {
            return Decision(Action.RING, "repeat", "Second call within the window rings through.")
        }
        return Decision(Action.SILENCE, "unknown", "Not a VIP and no recent repeat call.")
    }
}
