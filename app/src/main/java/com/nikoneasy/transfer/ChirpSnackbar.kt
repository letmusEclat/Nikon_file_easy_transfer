package com.nikoneasy.transfer

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nikoneasy.transfer.service.TransferService

@Composable
internal fun rememberChirpStatus(connection: ConnectionStatus, fromNfc: Boolean): ChirpStatus {
    val progress = TransferService.progress.collectAsStateWithLifecycle()
    val stage by remember(progress) { derivedStateOf { progress.value.stage } }
    return remember(connection, stage, fromNfc) {
        ChirpStatus(connection, stage, NfcStage.forConnection(connection, fromNfc))
    }
}

@Composable
internal fun ChirpSnackbar(status: ChirpStatus, inline: Boolean) {
    val host = remember { SnackbarHostState() }
    var previous by remember { mutableStateOf(status) }

    // A new status cancels the previous snackbar rather than queuing outdated connection steps.
    LaunchedEffect(status) {
        val announcement = status.announcementAfter(previous)
        previous = status
        if (announcement != null && (!inline || announcement != status.message)) {
            host.showSnackbar(announcement, withDismissAction = true, duration = SnackbarDuration.Short)
        }
    }
    SnackbarHost(host, modifier = Modifier.fillMaxWidth()) { data ->
        Snackbar(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
            containerColor = Panel,
            contentColor = Color.White,
            shape = RoundedCornerShape(18.dp),
            dismissAction = {
                IconButton(onClick = { data.dismiss() }) {
                    Icon(Icons.Default.Close, "Cerrar aviso", tint = MaterialTheme.colorScheme.primary)
                }
            }
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                ChirpPortrait(status, Modifier.size(40.dp))
                Text(data.visuals.message, style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}
