package dev.myleshen.fokus

import android.Manifest
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun PeopleScreen(
    allowed: Set<Long>,
    onToggle: suspend (Long, Boolean) -> Result<Unit>,
    onBack: () -> Unit,
) {
    BackHandler(onBack = onBack)

    val context = LocalContext.current.applicationContext
    val repository = remember(context) { ContactsRepository(context) }
    val scope = rememberCoroutineScope()

    var hasAccess by remember {
        mutableStateOf(repository.hasReadPermission() && repository.hasWritePermission())
    }
    var denied by remember { mutableStateOf(false) }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) {
        hasAccess = repository.hasReadPermission() && repository.hasWritePermission()
        denied = !hasAccess
    }

    var query by rememberSaveable { mutableStateOf("") }
    var contacts by remember { mutableStateOf<List<ContactItem>>(emptyList()) }
    var loading by remember { mutableStateOf(hasAccess) }
    var inFlight by remember { mutableStateOf<Set<Long>>(emptySet()) }
    var error by remember { mutableStateOf<String?>(null) }

    fun toggle(contact: ContactItem) {
        if (contact.id in inFlight) return
        val next = contact.id !in allowed
        inFlight = inFlight + contact.id
        scope.launch {
            onToggle(contact.id, next)
                .onFailure { error = it.message ?: "Could not update contact" }
            inFlight = inFlight - contact.id
        }
    }

    LaunchedEffect(query, hasAccess) {
        if (!hasAccess) {
            loading = false
            return@LaunchedEffect
        }
        loading = true
        delay(200)
        error = null
        withContext(Dispatchers.IO) { runCatching { repository.search(query) } }
            .onSuccess { contacts = it }
            .onFailure { error = it.message ?: "Could not search contacts" }
        loading = false
    }

    Scaffold { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = 24.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = onBack) { Text("Back") }
                Text(
                    "Allowed people",
                    style = MaterialTheme.typography.headlineSmall,
                    modifier = Modifier.padding(start = 8.dp),
                )
            }

            Text(
                "Selected people are starred in Contacts so DND lets their calls and " +
                    "messages through. Fokus removes the star when the session ends.",
            )

            if (!hasAccess) {
                Card {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text("Contacts access needed", style = MaterialTheme.typography.titleMedium)
                        Text("Fokus reads your contacts and stars the people you allow.")
                        Button(
                            onClick = {
                                permissionLauncher.launch(
                                    arrayOf(
                                        Manifest.permission.READ_CONTACTS,
                                        Manifest.permission.WRITE_CONTACTS,
                                    ),
                                )
                            },
                        ) {
                            Text("Grant contacts access")
                        }
                        if (denied) {
                            Text(
                                "Contacts access is needed to choose people.",
                                color = MaterialTheme.colorScheme.error,
                            )
                        }
                    }
                }
            } else {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    singleLine = true,
                    label = { Text("Search contacts") },
                    modifier = Modifier.fillMaxWidth(),
                )

                error?.let { message ->
                    Text(message, color = MaterialTheme.colorScheme.error)
                }

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                ) {
                    when {
                        loading -> CircularProgressIndicator(
                            modifier = Modifier.align(Alignment.Center),
                        )

                        contacts.isEmpty() -> Text(
                            "No contacts with phone numbers",
                            modifier = Modifier.align(Alignment.Center),
                        )

                        else -> LazyColumn(modifier = Modifier.fillMaxSize()) {
                            items(contacts, key = { it.id }) { contact ->
                                ContactRow(
                                    contact = contact,
                                    selected = contact.id in allowed,
                                    enabled = contact.id !in inFlight,
                                    onClick = { toggle(contact) },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ContactRow(
    contact: ContactItem,
    selected: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .toggleable(
                value = selected,
                enabled = enabled,
                role = Role.Checkbox,
                onValueChange = { onClick() },
            )
            .padding(vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(checked = selected, onCheckedChange = null, enabled = enabled)
        Column {
            Text(contact.name)
            if (contact.starred) {
                Text(
                    "Already starred",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}
