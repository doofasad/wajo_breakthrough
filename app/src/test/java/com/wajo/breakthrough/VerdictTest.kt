package com.wajo.breakthrough

import org.junit.Assert.assertTrue
import org.junit.Test

class VerdictTest {

    /** A device where everything works: the healthy baseline for the branches. */
    private fun facts(
        apiLevel: Int = 35,
        roleAvailable: Boolean = true,
        roleHeld: Boolean = true,
        serviceCreated: Boolean = true,
        serviceBound: Boolean = true,
        callsScreened: Int = 0,
        callsWithNumber: Int = 0,
        ringingSeen: Boolean = true,
        watchRunning: Boolean = true
    ) = SpikeFacts(
        apiLevel = apiLevel,
        roleAvailable = roleAvailable,
        roleHeld = roleHeld,
        serviceCreated = serviceCreated,
        serviceBound = serviceBound,
        callsScreened = callsScreened,
        callsWithNumber = callsWithNumber,
        ringingSeen = ringingSeen,
        watchRunning = watchRunning
    )

    @Test
    fun readableNumberMeansWorking() {
        assertTrue(Verdict.verdict(facts(callsScreened = 2, callsWithNumber = 2)).contains("Working."))
    }

    @Test
    fun screenedButNumberWithheldMeansVipImpossible() {
        assertTrue(Verdict.verdict(facts(callsScreened = 2)).contains("withholding numbers"))
    }

    @Test
    fun boundButNoCallsMeansOemRoutingSuspect() {
        assertTrue(Verdict.verdict(facts()).contains("not routing calls"))
    }

    @Test
    fun createdButNeverBoundMeansPaperRole() {
        assertTrue(Verdict.verdict(facts(serviceBound = false)).contains("on paper"))
    }

    @Test
    fun unboundServiceWithRingingSeenMeansOemBlocked() {
        val text = Verdict.verdict(facts(serviceCreated = false, serviceBound = false))
        assertTrue(text.contains("reports ringing"))
    }

    @Test
    fun unboundServiceWithoutRingingMeansProcessAlive() {
        val text = Verdict.verdict(facts(serviceCreated = false, serviceBound = false, ringingSeen = false))
        assertTrue(text.contains("not killed"))
    }

    @Test
    fun nothingAtAllMeansWatchNotRunning() {
        val text = Verdict.verdict(
            facts(serviceCreated = false, serviceBound = false, ringingSeen = false, watchRunning = false)
        )
        assertTrue(text.contains("watch is not running"))
    }

    @Test
    fun roleNotOfferedMeansNotificationOnly() {
        assertTrue(Verdict.verdict(facts(roleAvailable = false)).contains("notification-only"))
    }

    @Test
    fun roleAvailableButNotHeldAsksForTheGrant() {
        assertTrue(Verdict.verdict(facts(roleHeld = false)).contains("not granted"))
    }

    @Test
    fun oldAndroidWithoutCallsPointsAtCallerIdSetting() {
        assertTrue(Verdict.verdict(facts(apiLevel = 28)).contains("caller ID and spam"))
    }

    @Test
    fun oldAndroidWithReadableNumberStillWorks() {
        assertTrue(Verdict.verdict(facts(apiLevel = 28, callsScreened = 1, callsWithNumber = 1)).contains("older Android"))
    }
}
