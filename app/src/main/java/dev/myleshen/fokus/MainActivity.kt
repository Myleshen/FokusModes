package dev.myleshen.fokus

import android.Manifest
import android.app.AlarmManager
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.text.format.DateFormat
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import java.util.Date
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {

    private var hasDndAccess by mutableStateOf(false)
    private var notificationsOk by mutableStateOf(true)
    private var exactAlarmsOk by mutableStateOf(true)
    private var batteryOk by mutableStateOf(true)

    private val notificationPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            notificationsOk = granted
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        refreshAccess()
        handleShortcut(intent)
        if (!notificationsOk && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        setContent {
            val controller = FocusController.get(this)
            val allowed by controller.allowedContacts.collectAsState(initial = emptySet())
            var showPeople by rememberSaveable { mutableStateOf(false) }

            FokusTheme {
                if (showPeople) {
                    PeopleScreen(
                        allowed = allowed,
                        onToggle = { contactId, allow ->
                            controller.setPersonAllowed(contactId, allow)
                        },
                        onBack = { showPeople = false },
                    )
                } else {
                    FocusScreen(
                        hasDndAccess = hasDndAccess,
                        notificationsOk = notificationsOk,
                        exactAlarmsOk = exactAlarmsOk,
                        batteryOk = batteryOk,
                        onGrantDnd = {
                            runCatching {
                                startActivity(Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS))
                            }
                        },
                        onGrantNotifications = {
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                            }
                        },
                        onGrantExactAlarms = {
                            runCatching {
                                startActivity(
                                    Intent(
                                        Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,
                                        Uri.parse("package:$packageName"),
                                    ),
                                )
                            }
                        },
                        onGrantBattery = {
                            runCatching {
                                startActivity(
                                    Intent(
                                        Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                                        Uri.parse("package:$packageName"),
                                    ),
                                )
                            }.onFailure {
                                runCatching {
                                    startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
                                }
                            }
                        },
                        onOpenAppSettings = {
                            runCatching {
                                startActivity(
                                    Intent(
                                        Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                        Uri.parse("package:$packageName"),
                                    ),
                                )
                            }
                        },
                        controller = controller,
                        allowedCount = allowed.size,
                        onEditPeople = { showPeople = true },
                    )
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleShortcut(intent)
    }

    override fun onResume() {
        super.onResume()
        refreshAccess()
    }

    private fun handleShortcut(intent: Intent) {
        val stop = intent.getBooleanExtra("stop", false)
        val duration = intent.getIntExtra("duration", 0)
        if (!stop && duration <= 0) return
        intent.removeExtra("stop")
        intent.removeExtra("duration")

        val controller = FocusController.get(this)
        if (stop) {
            lifecycleScope.launch { controller.stop() }
        } else if (controller.hasDndAccess()) {
            lifecycleScope.launch { controller.start(duration) }
        }
    }

    private fun refreshAccess() {
        hasDndAccess = FocusController.get(this).hasDndAccess()
        notificationsOk = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
        exactAlarmsOk = getSystemService(AlarmManager::class.java).canScheduleExactAlarms()
        batteryOk = getSystemService(PowerManager::class.java)
            .isIgnoringBatteryOptimizations(packageName)
    }
}

@Composable
internal fun FokusTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = Color(0xFFB8C4FF),
            onPrimary = Color(0xFF10142A),
            background = Color(0xFF0E1116),
            onBackground = Color(0xFFE6E9EF),
            surface = Color(0xFF161B22),
            onSurface = Color(0xFFE6E9EF),
            surfaceVariant = Color(0xFF222A35),
            onSurfaceVariant = Color(0xFFC3CAD6),
            error = Color(0xFFFFB4AB),
        ),
        content = content,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun FocusScreen(
    hasDndAccess: Boolean,
    notificationsOk: Boolean,
    exactAlarmsOk: Boolean,
    batteryOk: Boolean,
    onGrantDnd: () -> Unit,
    onGrantNotifications: () -> Unit,
    onGrantExactAlarms: () -> Unit,
    onGrantBattery: () -> Unit,
    onOpenAppSettings: () -> Unit,
    controller: FocusController,
    allowedCount: Int,
    onEditPeople: () -> Unit,
) {
    val session by controller.session.collectAsState(initial = null)
    var selectedMinutes by rememberSaveable { mutableIntStateOf(60) }
    var showCustom by rememberSaveable { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    Scaffold { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text("Fokus", style = MaterialTheme.typography.headlineLarge)

            val active = session
            when {
                active != null -> ActiveSession(
                    session = active,
                    onEnd = {
                        scope.launch {
                            controller.stop().onFailure { error = it.message ?: "Could not stop" }
                        }
                    },
                    onExtend = {
                        scope.launch {
                            controller.extend(15).onFailure {
                                error = it.message ?: "Could not extend"
                            }
                        }
                    },
                    onPause = {
                        scope.launch {
                            controller.pause().onFailure { error = it.message ?: "Could not pause" }
                        }
                    },
                    onResume = {
                        scope.launch {
                            controller.resume().onFailure { error = it.message ?: "Could not resume" }
                        }
                    },
                )

                !hasDndAccess -> PermissionCard(
                    title = "Do Not Disturb access needed",
                    body = "Fokus uses Android's Do Not Disturb to silence everything except the people you choose.",
                    action = "Grant DND access",
                    onAction = onGrantDnd,
                )

                else -> StartSession(
                    selectedMinutes = selectedMinutes,
                    onSelectMinutes = { selectedMinutes = it },
                    onCustom = { showCustom = true },
                    onStart = {
                        error = null
                        scope.launch {
                            controller.start(selectedMinutes)
                                .onSuccess { outcome ->
                                    if (outcome.failedContacts.isNotEmpty()) {
                                        error = "Couldn't allow ${outcome.failedContacts.joinToString()}"
                                    }
                                }
                                .onFailure { error = it.message ?: "Could not start" }
                        }
                    },
                )


            }

            error?.let { message ->
                Text(message, color = MaterialTheme.colorScheme.error)
            }

            PeopleCard(count = allowedCount, onEdit = onEditPeople)

            EndSoundCard(controller)

            AccessCard(
                hasDndAccess = hasDndAccess,
                notificationsOk = notificationsOk,
                exactAlarmsOk = exactAlarmsOk,
                batteryOk = batteryOk,
                onGrantDnd = onGrantDnd,
                onGrantNotifications = onGrantNotifications,
                onGrantExactAlarms = onGrantExactAlarms,
                onGrantBattery = onGrantBattery,
            )

            if (!batteryOk) {
                KeepAliveCard(onOpenAppSettings)
            }
        }
    }

    if (showCustom) {
        CustomDurationDialog(
            initial = selectedMinutes,
            onDismiss = { showCustom = false },
            onConfirm = {
                selectedMinutes = it
                showCustom = false
            },
        )
    }
}

@Composable
private fun CustomDurationDialog(
    initial: Int,
    onDismiss: () -> Unit,
    onConfirm: (Int) -> Unit,
) {
    var text by rememberSaveable { mutableStateOf(initial.toString()) }
    val value = text.trim().toIntOrNull()
    val valid = value != null && value in 1..1440

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Custom duration") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = text,
                    onValueChange = { input ->
                        if (input.length <= 4 && input.all { it.isDigit() }) text = input
                    },
                    label = { Text("Minutes") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    isError = text.isNotEmpty() && !valid,
                )
                if (text.isNotEmpty() && !valid) {
                    Text(
                        "Enter 1–1440 minutes",
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { if (valid) onConfirm(value!!) }, enabled = valid) {
                Text("Set")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        },
    )
}

@Composable
private fun KeepAliveCard(onOpenAppSettings: () -> Unit) {
    Card {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text("Keep Fokus alive", style = MaterialTheme.typography.titleMedium)
            Text(
                "ColorOS can stop background timers. Auto-launch is not on the app info page: open Settings → Battery → Auto-launch and allow Fokus. Then set Battery usage to Unrestricted.",
            )
            Text(
                "If your ColorOS build hides Auto-launch, keep Battery usage Unrestricted; the session end is also registered as a system alarm.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            TextButton(onClick = onOpenAppSettings) { Text("Open app info") }
        }
    }
}

@Composable
private fun StartSession(
    selectedMinutes: Int,
    onSelectMinutes: (Int) -> Unit,
    onCustom: () -> Unit,
    onStart: () -> Unit,
) {
    val presets = listOf(15, 30, 60, 90)
    Text("Start a focus session", style = MaterialTheme.typography.titleMedium)
    Text("Only starred contacts and repeat callers will ring. Alarms still work.")
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        presets.forEach { minutes ->
            FilterChip(
                selected = selectedMinutes == minutes,
                onClick = { onSelectMinutes(minutes) },
                label = { Text("${minutes}m") },
            )
        }
        FilterChip(
            selected = selectedMinutes !in presets,
            onClick = onCustom,
            label = { Text(if (selectedMinutes in presets) "Custom" else "${selectedMinutes}m") },
        )
    }
    Button(onClick = onStart, modifier = Modifier.fillMaxWidth()) {
        Text("Start for $selectedMinutes min")
    }
}

@Composable
private fun ActiveSession(
    session: FocusSession,
    onEnd: () -> Unit,
    onExtend: () -> Unit,
    onPause: () -> Unit,
    onResume: () -> Unit,
) {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    val context = LocalContext.current

    LaunchedEffect(session.endsAt, session.paused) {
        if (session.paused) return@LaunchedEffect
        while (true) {
            now = System.currentTimeMillis()
            delay(1_000)
        }
    }

    val remaining = if (session.paused) {
        session.remainingMs
    } else {
        (session.endsAt - now).coerceAtLeast(0)
    }
    val total = session.totalMs.takeIf { it > 0 } ?: (session.durationMinutes * 60_000L)
    val progress = if (total > 0L) (remaining.toFloat() / total).coerceIn(0f, 1f) else 1f
    val trackColor = MaterialTheme.colorScheme.surfaceVariant
    val progressColor = MaterialTheme.colorScheme.primary

    Text(
        if (session.paused) "Focus paused" else "Focus active",
        style = MaterialTheme.typography.titleMedium,
    )
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.Center,
    ) {
        Box(
            modifier = Modifier.size(220.dp),
            contentAlignment = Alignment.Center,
        ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val stroke = 14.dp.toPx()
            val inset = stroke / 2f
            val arcSize = Size(size.width - stroke, size.height - stroke)
            val topLeft = Offset(inset, inset)
            drawArc(
                color = trackColor,
                startAngle = -90f,
                sweepAngle = 360f,
                useCenter = false,
                topLeft = topLeft,
                size = arcSize,
                style = Stroke(stroke, cap = StrokeCap.Round),
            )
            drawArc(
                color = progressColor,
                startAngle = -90f,
                sweepAngle = 360f * progress,
                useCenter = false,
                topLeft = topLeft,
                size = arcSize,
                style = Stroke(stroke, cap = StrokeCap.Round),
            )
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(formatRemaining(remaining), style = MaterialTheme.typography.displaySmall)
            Text(
                if (session.paused) {
                    "DND still on"
                } else {
                    "Until ${DateFormat.getTimeFormat(context).format(Date(session.endsAt))}"
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        if (session.paused) {
            Button(onClick = onResume) { Text("Resume") }
        } else {
            OutlinedButton(onClick = onPause) { Text("Pause") }
        }
        Button(onClick = onEnd) { Text("End") }
        OutlinedButton(onClick = onExtend) { Text("+15 min") }
    }
}

@Composable
private fun PermissionCard(
    title: String,
    body: String,
    action: String,
    onAction: () -> Unit,
) {
    Card {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(body)
            Button(onClick = onAction) { Text(action) }
        }
    }
}

@Composable
private fun PeopleCard(count: Int, onEdit: () -> Unit) {
    Card {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("Allowed people", style = MaterialTheme.typography.titleMedium)
                Text(
                    if (count == 0) {
                        "No one yet. Only repeat callers and alarms will ring."
                    } else {
                        "$count ${if (count == 1) "person" else "people"} can reach you."
                    },
                )
            }
            TextButton(onClick = onEdit) { Text("Edit") }
        }
    }
}

@Composable
private fun EndSoundCard(controller: FocusController) {
    val sound by controller.endSound.collectAsState(initial = EndSoundSettings())
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var volume by remember(sound.volumePercent) { mutableFloatStateOf(sound.volumePercent.toFloat()) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            controller.setEndSoundFile(uri)
                .onSuccess {
                    Toast.makeText(context, "Custom end sound set", Toast.LENGTH_SHORT).show()
                }
                .onFailure {
                    Toast.makeText(context, it.message ?: "Could not use that file", Toast.LENGTH_LONG)
                        .show()
                }
        }
    }

    Card {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text("End sound", style = MaterialTheme.typography.titleMedium)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Play when a session ends")
                    Text(
                        if (sound.customPath == null) "System alarm sound" else "Custom sound",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = sound.enabled,
                    onCheckedChange = { scope.launch { controller.setEndSoundEnabled(it) } },
                )
            }
            Text("Maximum volume: ${volume.toInt()}% of media volume")
            Slider(
                value = volume,
                onValueChange = { volume = it },
                onValueChangeFinished = {
                    scope.launch { controller.setEndSoundVolume(volume.toInt()) }
                },
                valueRange = 10f..100f,
                steps = 8,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { picker.launch(arrayOf("audio/*")) }) {
                    Text(if (sound.customPath == null) "Choose sound" else "Change sound")
                }
                if (sound.customPath != null) {
                    TextButton(onClick = { scope.launch { controller.clearEndSoundFile() } }) {
                        Text("Use default")
                    }
                }
                TextButton(onClick = { controller.previewEndSound() }) { Text("Preview") }
            }
        }
    }
}

@Composable
private fun AccessCard(
    hasDndAccess: Boolean,
    notificationsOk: Boolean,
    exactAlarmsOk: Boolean,
    batteryOk: Boolean,
    onGrantDnd: () -> Unit,
    onGrantNotifications: () -> Unit,
    onGrantExactAlarms: () -> Unit,
    onGrantBattery: () -> Unit,
) {
    Card {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("System access", style = MaterialTheme.typography.titleMedium)
            AccessRow("Do Not Disturb", hasDndAccess, onGrantDnd)
            AccessRow("Notifications", notificationsOk, onGrantNotifications)
            AccessRow("Exact alarms", exactAlarmsOk, onGrantExactAlarms)
            AccessRow("Battery exemption", batteryOk, onGrantBattery)
        }
    }
}

@Composable
private fun AccessRow(label: String, ok: Boolean, onFix: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column {
            Text(label)
            Text(
                if (ok) "Allowed" else "Not allowed",
                style = MaterialTheme.typography.bodySmall,
            )
        }
        if (!ok) {
            TextButton(onClick = onFix) { Text("Fix") }
        }
    }
}

private fun formatRemaining(millis: Long): String {
    val totalSeconds = millis / 1_000
    val hours = totalSeconds / 3_600
    val minutes = (totalSeconds % 3_600) / 60
    val seconds = totalSeconds % 60
    return if (hours > 0) {
        "%d:%02d:%02d".format(hours, minutes, seconds)
    } else {
        "%02d:%02d".format(minutes, seconds)
    }
}
