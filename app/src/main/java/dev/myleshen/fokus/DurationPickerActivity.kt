package dev.myleshen.fokus

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

class DurationPickerActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            FokusTheme {
                DurationPicker(
                    onStart = { minutes ->
                        FocusController.get(this).start(minutes)
                    },
                    onClose = { finish() },
                )
            }
        }
    }
}

@Composable
private fun DurationPicker(
    onStart: suspend (Int) -> Result<StartOutcome>,
    onClose: () -> Unit,
) {
    var selected by rememberSaveable { mutableIntStateOf(60) }
    var custom by rememberSaveable { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    val customValue = custom.trim().toIntOrNull()
    val customValid = custom.isBlank() || (customValue != null && customValue in 1..1440)
    val startMinutes = customValue ?: selected
    val scope = rememberCoroutineScope()
    val context = LocalContext.current

    Box(
        modifier = Modifier.fillMaxSize().padding(24.dp),
        contentAlignment = Alignment.Center,
    ) {
        Card(modifier = Modifier.fillMaxWidth().widthIn(max = 360.dp)) {
            Column(
                modifier = Modifier.padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Text("Start focus", style = MaterialTheme.typography.headlineSmall)
                Text("Choose how long to stay focused.")

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(15, 30, 60, 90).forEach { minutes ->
                        FilterChip(
                            selected = custom.isBlank() && selected == minutes,
                            onClick = {
                                custom = ""
                                selected = minutes
                            },
                            label = { Text("${minutes}m") },
                        )
                    }
                }

                OutlinedTextField(
                    value = custom,
                    onValueChange = { input ->
                        if (input.length <= 4 && input.all { it.isDigit() }) {
                            custom = input
                            error = null
                        }
                    },
                    label = { Text("Custom minutes") },
                    placeholder = { Text("e.g. 10 or 120") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    isError = custom.isNotBlank() && !customValid,
                    modifier = Modifier.fillMaxWidth(),
                )
                if (custom.isNotBlank() && !customValid) {
                    Text(
                        "Enter 1–1440 minutes",
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }

                Button(
                    onClick = {
                        if (!customValid) {
                            error = "Enter 1–1440 minutes"
                        } else {
                            scope.launch {
                                onStart(startMinutes)
                                    .onSuccess { onClose() }
                                    .onFailure { error = it.message ?: "Could not start" }
                            }
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                    enabled = customValid,
                ) {
                    Text("Start for $startMinutes min")
                }

                error?.let {
                    Text(it, color = MaterialTheme.colorScheme.error)
                    TextButton(onClick = {
                        context.startActivity(Intent(context, MainActivity::class.java))
                        onClose()
                    }) {
                        Text("Open Fokus")
                    }
                }

                TextButton(onClick = onClose, modifier = Modifier.fillMaxWidth()) {
                    Text("Cancel")
                }
            }
        }
    }
}
