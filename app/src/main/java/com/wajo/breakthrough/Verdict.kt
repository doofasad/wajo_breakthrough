package com.wajo.breakthrough

/**
 * Everything the spike's verdict needs, gathered by the UI from the system
 * and the event log. Pure data, no Android types, so the verdict branches
 * are unit-testable on the JVM.
 */
data class SpikeFacts(
    val apiLevel: Int,
    val roleAvailable: Boolean,
    val roleHeld: Boolean,
    val serviceCreated: Boolean,
    val serviceBound: Boolean,
    val callsScreened: Int,
    val callsWithNumber: Int,
    val ringingSeen: Boolean,
    val watchRunning: Boolean
)

/**
 * The verdict engine: turns raw spike evidence into the one plain-language
 * sentence that answers "is the call half of Breakthrough possible here?".
 *
 * Branch order matters and is tested: a readable number beats everything,
 * then withheld numbers, then how far along the binding chain the system got.
 */
object Verdict {
    /** The Call Screening role arrived in Android 10 (API 29). */
    const val ROLE_API_LEVEL = 29

    fun verdict(f: SpikeFacts): String {
        val hasRoleApi = f.apiLevel >= ROLE_API_LEVEL
        return when {
            !hasRoleApi && f.callsWithNumber == 0 ->
                "Android ${f.apiLevel} has no Call Screening role. Pick this app as the " +
                    "caller ID and spam app in the Phone app settings, then call this phone " +
                    "from another number to test the older path."
            !hasRoleApi && f.callsWithNumber > 0 ->
                "Working on an older Android: the screening path fired and a number was readable."
            !f.roleAvailable ->
                "This device does not offer the Call Screening role at all. The call half of " +
                    "Breakthrough is impossible here; the product would be notification-only."
            !f.roleHeld ->
                "The role is available but not granted yet. Request the call screening role, " +
                    "allow it, then call this phone from another number."
            f.callsWithNumber > 0 ->
                "Working. Role held and " + f.callsWithNumber + " incoming call(s) carried a " +
                    "readable number, so VIP breakthrough can work on this device."
            f.callsScreened > 0 ->
                "Role held and the service fired, but no call carried a number. The carrier or " +
                    "phone maker is withholding numbers, so VIP breakthrough cannot work here."
            f.serviceBound ->
                "Role held, and the system created and bound the screening service, but no call " +
                    "has reached it. Call this phone from another number. If a real call still " +
                    "leaves this unchanged, the OEM is not routing calls to the screening service."
            f.serviceCreated ->
                "The system created the screening service but never bound it. The role is held " +
                    "on paper only; try a reboot, then retest."
            f.watchRunning && f.ringingSeen ->
                "The phone reports ringing but nothing ever reaches the screening service. The " +
                    "role is held on paper but this OEM does not route calls to it."
            f.watchRunning ->
                "Nothing has reached the app yet and the watch is alive, so the process was not " +
                    "killed. Call this phone from another number, then check again."
            else ->
                "Nothing has reached the app yet and the watch is not running. Reopen the app to " +
                    "start the watch, then make a test call."
        }
    }
}
