package com.wajo.breakthrough

import android.content.Intent
import android.os.IBinder
import android.telecom.Call
import android.telecom.CallScreeningService

/**
 * Applies the rules to real calls, before the phone rings, and logs three
 * separately-failing facts: SERVICE created, SERVICE bound, CALL screened.
 * The decision itself lives in Rules; this class only reads state, records
 * the call, logs evidence, and responds.
 */
class ScreeningService : CallScreeningService() {

    override fun onCreate() {
        super.onCreate()
        SpikeStore(this).logEvent("SERVICE", "created")
    }

    override fun onBind(intent: Intent?): IBinder? {
        SpikeStore(this).logEvent("SERVICE", "bound")
        return super.onBind(intent)
    }

    override fun onUnbind(intent: Intent?): Boolean {
        SpikeStore(this).logEvent("SERVICE", "unbound")
        return super.onUnbind(intent)
    }

    override fun onScreenCall(callDetails: Call.Details) {
        val store = SpikeStore(this)
        val rawNumber = callDetails.handle?.schemeSpecificPart?.toString().orEmpty()
        val now = System.currentTimeMillis()

        val decision = Rules.decide(
            rawNumber = rawNumber,
            isVip = store.isVip(rawNumber),
            lastCallAtMillis = store.lastCallAt(rawNumber),
            nowMillis = now,
            focusOn = store.focusOn
        )

        // Record AFTER deciding, so a second call can see the first call.
        store.recordCall(rawNumber, now)
        store.appendLog(
            LogEntry(
                timeMillis = now,
                numberDisplay = rawNumber.ifBlank { "Withheld" },
                source = "screening",
                actionLabel = decision.action.name,
                reason = "${decision.reasonCode} - ${decision.explanation}"
            )
        )
        store.logEvent(
            "CALL",
            "screened " + (if (rawNumber.isBlank()) "(no number)" else rawNumber) +
                " -> " + decision.action.name + " (" + decision.reasonCode + ")"
        )

        val response = CallResponse.Builder()
            .setDisallowCall(decision.action == Action.SILENCE)
            .setRejectCall(false)
            .setSkipCallLog(false)
            .setSkipNotification(false)
            .build()
        respondToCall(callDetails, response)
    }
}
