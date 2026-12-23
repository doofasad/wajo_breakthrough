package com.wajo.breakthrough

import org.junit.Assert.assertEquals
import org.junit.Test

class RulesTest {
    private val now = 1_700_000_000_000L

    @Test
    fun focusOffRingsForAnyone() {
        val decision = Rules.decide("9000000001", false, 0L, now, focusOn = false)
        assertEquals(Action.RING, decision.action)
        assertEquals("focus_off", decision.reasonCode)
    }

    @Test
    fun vipRingsThroughInFocus() {
        val decision = Rules.decide("9000000001", true, 0L, now, focusOn = true)
        assertEquals(Action.RING, decision.action)
        assertEquals("vip", decision.reasonCode)
    }

    @Test
    fun repeatCallerWithinThreeMinutesRings() {
        val decision = Rules.decide("9000000001", false, now - 60_000L, now, focusOn = true)
        assertEquals(Action.RING, decision.action)
        assertEquals("repeat", decision.reasonCode)
    }

    @Test
    fun repeatCallerExactlyAtWindowEdgeRings() {
        val decision = Rules.decide(
            "9000000001", false, now - Rules.REPEAT_WINDOW_MS, now, focusOn = true
        )
        assertEquals(Action.RING, decision.action)
        assertEquals("repeat", decision.reasonCode)
    }

    @Test
    fun repeatCallerOneMillisecondPastWindowIsSilenced() {
        val decision = Rules.decide(
            "9000000001", false, now - Rules.REPEAT_WINDOW_MS - 1L, now, focusOn = true
        )
        assertEquals(Action.SILENCE, decision.action)
        assertEquals("unknown", decision.reasonCode)
    }

    @Test
    fun unknownCallerIsSilencedInFocus() {
        val decision = Rules.decide("9000000001", false, 0L, now, focusOn = true)
        assertEquals(Action.SILENCE, decision.action)
        assertEquals("unknown", decision.reasonCode)
    }

    @Test
    fun withheldNumberIsSilencedInFocus() {
        val decision = Rules.decide("", false, 0L, now, focusOn = true)
        assertEquals(Action.SILENCE, decision.action)
        assertEquals("withheld", decision.reasonCode)
    }

    @Test
    fun vipBeatsRepeatWindow() {
        // A VIP with an even older last-call time still rings: VIP wins.
        val decision = Rules.decide("9000000001", true, now - Rules.REPEAT_WINDOW_MS - 1L, now, focusOn = true)
        assertEquals(Action.RING, decision.action)
        assertEquals("vip", decision.reasonCode)
    }

    @Test
    fun canonicalStripsCountryCodeAndFormatting() {
        assertEquals("9876543210", Rules.canonical("+91 98765 43210"))
        assertEquals("9876543210", Rules.canonical("09876543210"))
        assertEquals("9876543210", Rules.canonical("9876543210"))
        assertEquals("", Rules.canonical(""))
    }
}
