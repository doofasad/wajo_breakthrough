package com.wajo.breakthrough

import android.Manifest
import android.app.NotificationManager
import android.app.role.RoleManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme(
                colorScheme = lightColorScheme(
                    primary = Color(0xFF00695C),
                    onPrimary = Color.White,
                    background = Color(0xFFFAFAF7),
                    onBackground = Color(0xFF17211E),
                    surface = Color(0xFFFFFFFF),
                    onSurface = Color(0xFF17211E)
                )
            ) {
                Surface(modifier = Modifier.fillMaxSize()) {
                    BreakthroughScreen()
                }
            }
        }
    }
}

private fun isDndAccessGranted(context: Context): Boolean {
    val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
    return manager.isNotificationPolicyAccessGranted
}

private fun isScreeningRoleAvailable(context: Context): Boolean {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return false
    val manager = context.getSystemService(RoleManager::class.java) ?: return false
    return manager.isRoleAvailable(RoleManager.ROLE_CALL_SCREENING)
}

private fun isScreeningRoleHeld(context: Context): Boolean {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return false
    val manager = context.getSystemService(RoleManager::class.java) ?: return false
    return manager.isRoleAvailable(RoleManager.ROLE_CALL_SCREENING) &&
        manager.isRoleHeld(RoleManager.ROLE_CALL_SCREENING)
}

private fun hasPermission(context: Context, permission: String): Boolean =
    ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED

private fun formatTime(millis: Long): String {
    if (millis <= 0L) return "Unknown time"
    return SimpleDateFormat("dd MMM HH:mm:ss", Locale.getDefault()).format(Date(millis))
}

@Composable
private fun SetupRow(
    title: String,
    status: String,
    buttonLabel: String,
    buttonEnabled: Boolean = true,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(text = title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            Text(text = status, style = MaterialTheme.typography.bodySmall)
        }
        TextButton(onClick = onClick, enabled = buttonEnabled) {
            Text(buttonLabel)
        }
    }
}

@Composable
private fun BreakthroughScreen() {
    val context = LocalContext.current
    val store = remember { SpikeStore(context) }

    var focusOn by remember { mutableStateOf(store.focusOn) }
    var vips by remember { mutableStateOf(store.vips()) }
    var logs by remember { mutableStateOf(store.logs().reversed()) }
    var events by remember { mutableStateOf(store.events().takeLast(10).reversed()) }
    var verdictText by remember { mutableStateOf("") }
    var vipInput by remember { mutableStateOf("") }
    var message by remember { mutableStateOf<String?>(null) }
    var refreshTick by remember { mutableIntStateOf(0) }

    fun refreshAll() {
        focusOn = store.focusOn
        vips = store.vips()
        logs = store.logs().reversed()
        events = store.events().takeLast(10).reversed()
        val facts = SpikeFacts(
            apiLevel = Build.VERSION.SDK_INT,
            roleAvailable = isScreeningRoleAvailable(context),
            roleHeld = isScreeningRoleHeld(context),
            serviceCreated = store.firstEventAt("SERVICE", "created") > 0L,
            serviceBound = store.firstEventAt("SERVICE", "bound") > 0L,
            callsScreened = store.events().count { it.second == "CALL" },
            callsWithNumber = store.events().count {
                it.second == "CALL" && !it.third.contains("(no number)")
            },
            ringingSeen = store.ringingSeen(),
            watchRunning = store.watchRunning
        )
        verdictText = Verdict.verdict(facts)
        refreshTick += 1
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) refreshAll()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { refreshAll() }

    val roleLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { refreshAll() }

    fun openIntent(intent: Intent, failureMessage: String) {
        try {
            context.startActivity(intent)
        } catch (e: Exception) {
            message = failureMessage
        }
    }

    fun simulate(number: String, isVipFlag: Boolean, lastCallOffsetMs: Long?, label: String) {
        val now = System.currentTimeMillis()
        val last = if (lastCallOffsetMs == null) 0L else now - lastCallOffsetMs
        val decision = Rules.decide(
            rawNumber = number,
            isVip = isVipFlag,
            lastCallAtMillis = last,
            nowMillis = now,
            focusOn = store.focusOn
        )
        store.appendLog(
            LogEntry(
                timeMillis = now,
                numberDisplay = number,
                source = "simulation",
                actionLabel = decision.action.name,
                reason = "${decision.reasonCode} - ${decision.explanation}"
            )
        )
        message = "$label: ${decision.action.name} - ${decision.explanation}"
        refreshAll()
    }

    // Read on every recomposition so returning from Settings refreshes statuses.
    val tick = refreshTick
    val dndGranted = if (tick >= 0) isDndAccessGranted(context) else false
    val screeningHeld = if (tick >= 0) isScreeningRoleHeld(context) else false
    val phoneGranted = if (tick >= 0) hasPermission(context, Manifest.permission.READ_PHONE_STATE) else false
    val notificationsGranted = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        if (tick >= 0) hasPermission(context, Manifest.permission.POST_NOTIFICATIONS) else false
    } else {
        true
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Column {
            Text("Breakthrough", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(4.dp))
            Text(
                "Spike build: while focus is on, silence everyone except VIPs and repeat callers.",
                style = MaterialTheme.typography.bodyLarge
            )
            Text(
                "Everything stays on this phone. No account, no server, no network permission.",
                style = MaterialTheme.typography.bodySmall
            )
        }

        Card(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("What the spike found", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text(verdictText, style = MaterialTheme.typography.bodyMedium)
                Text(
                    "Evidence: service created " +
                        (if (store.firstEventAt("SERVICE", "created") > 0L) "yes" else "no") +
                        ", bound " +
                        (if (store.firstEventAt("SERVICE", "bound") > 0L) "yes" else "no") +
                        ", calls screened " + store.events().count { it.second == "CALL" } +
                        ", ringing seen " + store.ringingSeen(),
                    style = MaterialTheme.typography.bodySmall
                )
            }
        }

        Card(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Focus mode", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                        Text(
                            if (focusOn) "On - screening decides every incoming call" else "Off - calls ring normally",
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                    Switch(
                        checked = focusOn,
                        onCheckedChange = { checked ->
                            store.focusOn = checked
                            focusOn = checked
                            try {
                                if (checked) WatchService.start(context) else WatchService.stop(context)
                            } catch (e: Exception) {
                                message = "Focus saved, but the watch could not start: ${e.message}"
                            }
                            if (checked) {
                                message = "Focus on. Turn it on only for the real test calls."
                            }
                        }
                    )
                }
                if (message != null) {
                    Text(message.orEmpty(), style = MaterialTheme.typography.bodyMedium)
                }
            }
        }

        Card(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Setup checklist", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text(
                    "Do these once. Status refreshes when you come back to this screen.",
                    style = MaterialTheme.typography.bodySmall
                )
                SetupRow(
                    title = "Call screening role",
                    status = when {
                        Build.VERSION.SDK_INT < Build.VERSION_CODES.Q -> "Needs Android 10 or newer"
                        screeningHeld -> "Granted - Breakthrough can screen calls"
                        else -> "Not granted - without this, calls cannot be silenced before ringing"
                    },
                    buttonLabel = if (screeningHeld) "Granted" else "Set up",
                    buttonEnabled = !screeningHeld && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q,
                    onClick = {
                        val roleManager = context.getSystemService(RoleManager::class.java)
                        if (roleManager != null &&
                            roleManager.isRoleAvailable(RoleManager.ROLE_CALL_SCREENING)
                        ) {
                            roleLauncher.launch(roleManager.createRequestRoleIntent(RoleManager.ROLE_CALL_SCREENING))
                        } else {
                            message = "This phone does not offer a call screening role to this app."
                        }
                    }
                )
                SetupRow(
                    title = "Do Not Disturb access",
                    status = if (dndGranted) "Granted" else "Not granted - needed for focus/DND control in later builds",
                    buttonLabel = if (dndGranted) "Granted" else "Open",
                    buttonEnabled = !dndGranted,
                    onClick = {
                        openIntent(
                            Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS),
                            "Could not open Do Not Disturb access settings."
                        )
                    }
                )
                SetupRow(
                    title = "Phone permission",
                    status = if (phoneGranted) "Granted - incoming numbers can be logged" else "Not granted - call sightings cannot be logged",
                    buttonLabel = if (phoneGranted) "Granted" else "Request",
                    buttonEnabled = !phoneGranted,
                    onClick = {
                        permissionLauncher.launch(arrayOf(Manifest.permission.READ_PHONE_STATE))
                    }
                )
                SetupRow(
                    title = "Notifications",
                    status = if (notificationsGranted) "Granted" else "Not granted - focus notification may be hidden",
                    buttonLabel = if (notificationsGranted) "Granted" else "Request",
                    buttonEnabled = !notificationsGranted,
                    onClick = {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            permissionLauncher.launch(arrayOf(Manifest.permission.POST_NOTIFICATIONS))
                        }
                    }
                )
                SetupRow(
                    title = "Battery",
                    status = "OEM battery savers can kill background apps. Set Breakthrough to unrestricted if calls are missed.",
                    buttonLabel = "Open",
                    onClick = {
                        openIntent(
                            Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS),
                            "Could not open battery settings. Open Settings > Battery > Breakthrough manually."
                        )
                    }
                )
            }
        }

        Card(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("VIP numbers", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text(
                    "VIPs ring through even in focus. Spike version uses typed numbers, no contacts access.",
                    style = MaterialTheme.typography.bodySmall
                )
                OutlinedTextField(
                    value = vipInput,
                    onValueChange = { vipInput = it },
                    label = { Text("Phone number") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Button(
                    onClick = {
                        val added = store.addVip(vipInput)
                        message = if (added) {
                            "VIP added."
                        } else {
                            "Enter a valid phone number, or that VIP is already added."
                        }
                        if (added) vipInput = ""
                        refreshAll()
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Add VIP")
                }
                if (vips.isEmpty()) {
                    Text("No VIP numbers yet.", style = MaterialTheme.typography.bodyMedium)
                } else {
                    vips.forEach { vip ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(vip, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                            TextButton(onClick = {
                                store.removeVip(vip)
                                refreshAll()
                            }) { Text("Remove") }
                        }
                    }
                }
            }
        }

        Card(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Simulate a call", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text(
                    "Simulation only checks the decision rule. It does not place a real call.",
                    style = MaterialTheme.typography.bodySmall
                )
                OutlinedButton(
                    onClick = { simulate("9000000001", false, null, "Unknown caller") },
                    modifier = Modifier.fillMaxWidth()
                ) { Text("Simulate unknown caller") }
                OutlinedButton(
                    onClick = {
                        val firstVip = store.vips().firstOrNull()
                        if (firstVip == null) {
                            message = "Add a VIP number first, then simulate a VIP call."
                        } else {
                            simulate(firstVip, true, null, "VIP caller")
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                ) { Text("Simulate VIP caller") }
                OutlinedButton(
                    onClick = { simulate("9000000001", false, 60_000L, "Repeat caller") },
                    modifier = Modifier.fillMaxWidth()
                ) { Text("Simulate repeat caller (1 minute later)") }
            }
        }

        Card(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "Decision log",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(onClick = {
                        store.clearLog()
                        refreshAll()
                    }) { Text("Clear") }
                }
                Text(
                    "Newest first. This log is the spike evidence: check it after every real test call.",
                    style = MaterialTheme.typography.bodySmall
                )
                if (logs.isEmpty()) {
                    Text("No calls or simulations logged yet.", style = MaterialTheme.typography.bodyMedium)
                } else {
                    logs.forEach { entry ->
                        Column {
                            Text(
                                "${entry.numberDisplay} - ${entry.actionLabel}",
                                style = MaterialTheme.typography.bodyLarge,
                                fontWeight = FontWeight.Medium
                            )
                            Text(
                                "${formatTime(entry.timeMillis)} - ${entry.source} - ${entry.reason}",
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                    }
                }
            }
        }

        Card(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "Diagnostics",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(onClick = {
                        store.clearEvents()
                        refreshAll()
                    }) { Text("Clear") }
                }
                Text(
                    "Raw events, newest first. SERVICE created/bound, CALL screened, PHONE and AUDIO sightings, WATCH lifecycle.",
                    style = MaterialTheme.typography.bodySmall
                )
                if (events.isEmpty()) {
                    Text("No events yet.", style = MaterialTheme.typography.bodyMedium)
                } else {
                    events.forEach { (t, tag, detail) ->
                        Text(
                            formatTime(t) + "  " + tag + "  " + detail,
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }
            }
        }

        Text(
            "Real test: turn focus on, then from another phone call once as an unknown number, once from a VIP number, and twice in a row from a non-VIP number within 3 minutes. Then run the DND test: turn system Do Not Disturb on, keep focus on, and call from the VIP number. A VIP ring while DND is on is the one behaviour this product promises.",
            style = MaterialTheme.typography.bodyMedium
        )
        Spacer(Modifier.height(8.dp))
    }
}
