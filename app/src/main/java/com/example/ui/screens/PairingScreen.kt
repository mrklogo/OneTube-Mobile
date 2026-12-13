package com.example.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Lan
import androidx.compose.material.icons.filled.Radar
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.data.model.SyncStateRecord
import com.example.network.DiscoveredServer
import com.example.ui.PairingUiState

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PairingScreen(
    pairingState: PairingUiState,
    syncState: SyncStateRecord?,
    onBack: () -> Unit,
    onDiscover: () -> Unit,
    onSelectServer: (DiscoveredServer) -> Unit,
    onManualHostChange: (String) -> Unit,
    onDeviceNameChange: (String) -> Unit,
    onConnectManual: () -> Unit,
    onCancelPairing: () -> Unit,
    onUnpair: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier.fillMaxSize()) {
        TopAppBar(
            title = { Text(stringResource(R.string.pairing_title)) },
            navigationIcon = {
                IconButton(onClick = onBack, modifier = Modifier.testTag("pairing_back_button")) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.action_back))
                }
            }
        )

        LazyColumn(
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier
                .fillMaxSize()
                .imePadding()
                .navigationBarsPadding()
        ) {
            item {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = 600.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        text = stringResource(R.string.pairing_subtitle),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    // Currently paired status card
                    if (syncState?.serverId != null && !syncState.serverHost.isNullOrBlank()) {
                        Card(
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(14.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(Icons.Default.CheckCircle, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                Spacer(modifier = Modifier.width(10.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(syncState.serverName ?: syncState.serverHost, style = MaterialTheme.typography.titleMedium)
                                    Text(
                                        "${syncState.serverHost}:${syncState.httpPort}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                OutlinedButton(
                                    onClick = onUnpair,
                                    modifier = Modifier.testTag("pairing_unpair_button")
                                ) {
                                    Text(stringResource(R.string.action_unpair))
                                }
                            }
                        }
                    }

                    // Active 6-digit approval code card (§5.4)
                    if (pairingState.shortCode != null) {
                        Card(
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
                            shape = RoundedCornerShape(18.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(20.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Text(
                                    text = stringResource(R.string.pairing_code_title),
                                    style = MaterialTheme.typography.titleLarge
                                )
                                Text(
                                    text = pairingState.shortCode.chunked(3).joinToString(" "),
                                    style = MaterialTheme.typography.displaySmall.copy(
                                        fontWeight = FontWeight.Bold,
                                        letterSpacing = 6.sp
                                    ),
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.testTag("pairing_short_code")
                                )
                                Text(
                                    text = stringResource(R.string.pairing_code_instruction),
                                    style = MaterialTheme.typography.bodyMedium,
                                    textAlign = TextAlign.Center
                                )
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(stringResource(R.string.pairing_waiting), style = MaterialTheme.typography.labelMedium)
                                }
                                OutlinedButton(
                                    onClick = onCancelPairing,
                                    modifier = Modifier.testTag("pairing_cancel_button")
                                ) {
                                    Text(stringResource(R.string.action_cancel))
                                }
                            }
                        }
                    }

                    // Success or Error feedback
                    pairingState.pairedSuccessName?.let { name ->
                        Surface(
                            color = MaterialTheme.colorScheme.primaryContainer,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = stringResource(R.string.pairing_success, name),
                                style = MaterialTheme.typography.titleSmall,
                                modifier = Modifier.padding(14.dp)
                            )
                        }
                    }

                    pairingState.errorKey?.let { key ->
                        val msg = when (key) {
                            "rejected" -> stringResource(R.string.pairing_rejected)
                            "expired" -> stringResource(R.string.pairing_expired)
                            "client_version_unsupported" -> stringResource(R.string.status_version_unsupported)
                            else -> stringResource(R.string.pairing_error_unreachable, pairingState.errorArg.orEmpty())
                        }
                        Surface(
                            color = MaterialTheme.colorScheme.errorContainer,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = msg,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                                modifier = Modifier.padding(14.dp)
                            )
                        }
                    }

                    // Device name input
                    OutlinedTextField(
                        value = pairingState.deviceName,
                        onValueChange = onDeviceNameChange,
                        label = { Text(stringResource(R.string.pairing_device_name_label)) },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("pairing_device_name_input")
                    )

                    // UDP LAN Discovery section (§4.4)
                    Button(
                        onClick = onDiscover,
                        enabled = !pairingState.isDiscovering && !pairingState.isConnecting,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("pairing_discover_button")
                    ) {
                        if (pairingState.isDiscovering) {
                            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(stringResource(R.string.pairing_discovering))
                        } else {
                            Icon(Icons.Default.Radar, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(stringResource(R.string.pairing_discover_button))
                        }
                    }

                    if (pairingState.discoveredServers.isEmpty() && !pairingState.isDiscovering) {
                        Text(
                            text = stringResource(R.string.pairing_no_servers_found),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else if (pairingState.discoveredServers.isNotEmpty()) {
                        Text(
                            text = stringResource(R.string.pairing_discovered_servers),
                            style = MaterialTheme.typography.titleMedium
                        )
                    }
                }
            }

            items(pairingState.discoveredServers, key = { it.serverId }) { srv ->
                Surface(
                    color = MaterialTheme.colorScheme.surface,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = 600.dp)
                        .clickable { onSelectServer(srv) }
                        .testTag("discovered_server_${srv.serverId}")
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Default.Lan, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(srv.name, style = MaterialTheme.typography.titleMedium)
                            Text(
                                text = "${srv.candidateHosts.joinToString(", ")} · v${srv.version}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Text(
                            text = stringResource(R.string.pairing_connect_button),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }

            // Manual IPv4 / Hostname fallback (§4.4.6)
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = 600.dp)
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.pairing_manual_title),
                            style = MaterialTheme.typography.titleMedium
                        )
                        OutlinedTextField(
                            value = pairingState.manualHost,
                            onValueChange = onManualHostChange,
                            placeholder = { Text(stringResource(R.string.pairing_manual_hint)) },
                            singleLine = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("pairing_manual_host_input")
                        )
                        Button(
                            onClick = onConnectManual,
                            enabled = pairingState.manualHost.isNotBlank() && !pairingState.isConnecting,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("pairing_manual_connect_button")
                        ) {
                            Text(stringResource(R.string.pairing_connect_button))
                        }
                    }
                }
            }
        }
    }
}
