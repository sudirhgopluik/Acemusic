package com.acemusic.studio.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.StopCircle
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.acemusic.studio.data.LiveServerState
import com.acemusic.studio.data.LiveServerStatus
import com.acemusic.studio.ui.theme.StudioAmber
import com.acemusic.studio.ui.theme.StudioCyan
import com.acemusic.studio.ui.theme.StudioEmerald
import com.acemusic.studio.ui.theme.StudioRose
import com.acemusic.studio.ui.theme.StudioSurfaceHigh

@Composable
fun LiveServerControlCard(
    status: LiveServerStatus,
    isBusy: Boolean,
    idleTimeoutMinutes: Int,
    onStartServer: () -> Unit,
    onStopServer: () -> Unit,
    onRefreshStatus: () -> Unit,
    modifier: Modifier = Modifier
) {
    val isActive = status.serverState in setOf(
        LiveServerState.STARTING,
        LiveServerState.READY,
        LiveServerState.GENERATING
    )
    val badgeColor = when (status.serverState) {
        LiveServerState.READY -> StudioEmerald
        LiveServerState.GENERATING -> StudioCyan
        LiveServerState.STARTING -> StudioAmber
        LiveServerState.ERROR -> StudioRose
        LiveServerState.STOPPED, LiveServerState.OFFLINE -> Color(0xFF9CA3AF)
    }
    val badgeLabel = when (status.serverState) {
        LiveServerState.READY -> "READY • GPU HANGAT"
        LiveServerState.GENERATING -> "MERENDER..."
        LiveServerState.STARTING -> "WARMING UP"
        LiveServerState.STOPPED -> "STOPPED"
        LiveServerState.ERROR -> "ERROR"
        LiveServerState.OFFLINE -> "OFFLINE"
    }

    Card(
        modifier = modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = StudioSurfaceHigh),
        shape = RoundedCornerShape(16.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                    Icon(
                        imageVector = Icons.Rounded.Bolt,
                        contentDescription = null,
                        tint = badgeColor,
                        modifier = Modifier.size(22.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Column {
                        Text(
                            text = "Live Server GPU (Zero-Tunnel)",
                            style = MaterialTheme.typography.titleMedium
                        )
                        Text(
                            text = status.gpu ?: "Kaggle Queue + Outbox • Auto-stop $idleTimeoutMinutes mnt idle",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(badgeColor.copy(alpha = 0.18f))
                        .padding(horizontal = 8.dp, vertical = 4.dp)
                ) {
                    Text(
                        text = badgeLabel,
                        color = badgeColor,
                        fontWeight = FontWeight.Bold,
                        fontSize = 10.sp
                    )
                }
            }

            if (status.message.isNotBlank()) {
                Text(
                    text = status.message,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (!isActive) {
                    Button(
                        onClick = onStartServer,
                        enabled = !isBusy,
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        if (isBusy) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.onPrimary
                            )
                        } else {
                            Icon(Icons.Rounded.PowerSettingsNew, contentDescription = null, modifier = Modifier.size(18.dp))
                        }
                        Spacer(Modifier.width(6.dp))
                        Text("Hidupkan Server GPU", fontWeight = FontWeight.SemiBold)
                    }
                } else {
                    Button(
                        onClick = onStopServer,
                        enabled = !isBusy,
                        colors = ButtonDefaults.buttonColors(containerColor = StudioRose),
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        if (isBusy) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                                color = Color.White
                            )
                        } else {
                            Icon(Icons.Rounded.StopCircle, contentDescription = null, modifier = Modifier.size(18.dp))
                        }
                        Spacer(Modifier.width(6.dp))
                        Text("Matikan GPU (Stop)", fontWeight = FontWeight.SemiBold, color = Color.White)
                    }
                }

                IconButton(onClick = onRefreshStatus, enabled = !isBusy) {
                    Icon(Icons.Rounded.Refresh, contentDescription = "Refresh Status Server")
                }
            }
        }
    }
}
