package com.example.va.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.va.ChatUiState

@Composable
fun DashboardScreen(
    state: ChatUiState,
    onRefresh: () -> Unit,
    onToggleServer: () -> Unit,
    onClearMemory: () -> Unit,
    onBack: () -> Unit,
) {
    Column(modifier = Modifier.fillMaxSize()) {
        TextButton(onClick = onBack, modifier = Modifier.padding(horizontal = 8.dp)) {
            Text("Back to chat")
        }
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                Section("Device inspector") {
                    Text(state.deviceSummary.ifBlank { "No device snapshot yet." })
                    Text("Accessibility: ${if (state.accessibilityEnabled) "on" else "off"}")
                    TextButton(onClick = onRefresh) { Text("Refresh observation") }
                }
            }
            item {
                Section("Live screen inspector") {
                    Text(state.screenKind.ifBlank { "No observation" })
                    Text(
                        state.uiTreeText.ifBlank { "UI tree is empty until Accessibility is enabled." },
                        style = MaterialTheme.typography.bodySmall,
                    )
                    state.screenshotPath?.let { Text("Screenshot: $it", style = MaterialTheme.typography.bodySmall) }
                }
            }
            item {
                Section("Agent monitor") {
                    Text("State: ${state.agentState}")
                    state.agentSteps.takeLast(8).forEach { Text(it, style = MaterialTheme.typography.bodySmall) }
                }
            }
            item {
                Section("Debugging") {
                    if (state.failureLog.isEmpty()) {
                        Text("No recorded failures.")
                    } else {
                        state.failureLog.takeLast(8).forEach { Text(it, style = MaterialTheme.typography.bodySmall) }
                    }
                }
            }
            item {
                Section("Local control API") {
                    Text("Bound to 127.0.0.1:${state.controlPort}. Token required.")
                    Text("Server: ${if (state.controlServerRunning) "running" else "stopped"}")
                    if (state.controlTokenHint.isNotBlank()) {
                        Text("Token: ${state.controlTokenHint}", style = MaterialTheme.typography.bodySmall)
                    }
                    TextButton(onClick = onToggleServer) {
                        Text(if (state.controlServerRunning) "Stop server" else "Start server")
                    }
                }
            }
            item {
                Section("Memory") {
                    Text("Conversations, tasks, and traces stay on this phone. Secrets are redacted.")
                    TextButton(onClick = onClearMemory) { Text("Delete local memory") }
                }
            }
            items(state.installedApps.take(12)) { app ->
                Text(app, style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

@Composable
private fun Section(title: String, content: @Composable () -> Unit) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(title, fontWeight = FontWeight.SemiBold)
            content()
        }
    }
}
