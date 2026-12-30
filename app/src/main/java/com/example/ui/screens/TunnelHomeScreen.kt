package com.example.ui.screens

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoMode
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.R
import com.example.model.DnsServerProfile
import com.example.model.ServerHealth
import com.example.model.ServerStatus
import com.example.model.TunnelState
import com.example.ui.components.LatencyTelemetryChart
import com.example.ui.components.ServerStatusPill
import com.example.ui.components.TelemetryMetricTile
import com.example.ui.components.TunnelPowerOrb
import com.example.ui.components.formatBytes
import com.example.ui.components.formatDuration
import com.example.ui.components.formatSpeed
import com.example.ui.components.statusColor
import com.example.ui.theme.LocalMagicColors
import com.example.vpn.TunnelSnapshot
import kotlinx.coroutines.delay

@Composable
fun TunnelHomeScreen(
    snapshot: TunnelSnapshot,
    onToggleVpn: () -> Unit,
    onSelectServer: (String) -> Unit,
    onToggleAutoFailover: (Boolean) -> Unit,
    onRefreshServers: () -> Unit,
    onOpenServers: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val magic = LocalMagicColors.current
    val active = snapshot.activeServer
    val activeHealth = snapshot.healthMap[active.id] ?: ServerHealth(active.id)

    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(snapshot.tunnelState, snapshot.stats.connectedSinceMs) {
        if (snapshot.stats.connectedSinceMs != null) {
            while (true) {
                nowMs = System.currentTimeMillis()
                delay(1000L)
            }
        }
    }

    val statusTextColor by animateColorAsState(
        targetValue = when (snapshot.tunnelState) {
            TunnelState.CONNECTED -> magic.emerald
            TunnelState.CONNECTING -> MaterialTheme.colorScheme.secondary
            TunnelState.SWITCHING -> magic.amber
            TunnelState.ERROR -> magic.rose
            TunnelState.DISCONNECTED -> MaterialTheme.colorScheme.onSurfaceVariant
        },
        label = "status_color",
    )

    val previewPainter = if (LocalInspectionMode.current) {
        painterResource(R.drawable.img_tunnel_hero_bg_1798628139060)
    } else {
        null
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        // Header + Brand + Auto-Failover quick pill
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 680.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(34.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(
                                Brush.linearGradient(
                                    listOf(
                                        MaterialTheme.colorScheme.primary,
                                        MaterialTheme.colorScheme.secondary,
                                    ),
                                ),
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Lock,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onPrimary,
                            modifier = Modifier.size(19.dp),
                        )
                    }
                    Column {
                        Text(
                            text = stringResource(R.string.app_name),
                            style = MaterialTheme.typography.titleLarge,
                            color = MaterialTheme.colorScheme.onBackground,
                        )
                        Text(
                            text = "DNS-туннель · DoH",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                // Auto-Failover toggle chip with full 48dp touch height
                val autoOn = snapshot.failoverConfig.enabled
                Surface(
                    modifier = Modifier
                        .testTag("home_auto_failover_toggle")
                        .clip(RoundedCornerShape(999.dp))
                        .clickable(role = Role.Switch) { onToggleAutoFailover(!autoOn) },
                    shape = RoundedCornerShape(999.dp),
                    color = if (autoOn) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
                    border = BorderStroke(
                        1.dp,
                        if (autoOn) MaterialTheme.colorScheme.primary.copy(alpha = 0.55f) else magic.border,
                    ),
                ) {
                    Row(
                        modifier = Modifier
                            .padding(horizontal = 12.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.AutoMode,
                            contentDescription = null,
                            tint = if (autoOn) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(16.dp),
                        )
                        Text(
                            text = if (autoOn) "Авто: ВКЛ" else "Авто: ВЫКЛ",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = if (autoOn) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }

        // Hero Tunnel Control Card with atmospheric generated artwork
        item {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 680.dp),
                shape = RoundedCornerShape(26.dp),
                color = MaterialTheme.colorScheme.surfaceContainer,
                border = BorderStroke(
                    1.dp,
                    if (snapshot.tunnelState == TunnelState.CONNECTED) {
                        MaterialTheme.colorScheme.primary.copy(alpha = 0.42f)
                    } else {
                        magic.border
                    },
                ),
            ) {
                Box(modifier = Modifier.fillMaxWidth()) {
                    // Subtle fiber-optic tunnel artwork
                    AsyncImage(
                        model = R.drawable.img_tunnel_hero_bg_1798628139060,
                        contentDescription = stringResource(R.string.cd_hero_background),
                        placeholder = previewPainter,
                        error = previewPainter,
                        contentScale = ContentScale.Crop,
                        alpha = if (magic.isDark) 0.46f else 0.14f,
                        modifier = Modifier
                            .matchParentSize(),
                    )
                    // Scrim for crisp contrast
                    Box(
                        modifier = Modifier
                            .matchParentSize()
                            .background(
                                Brush.verticalGradient(
                                    colors = listOf(
                                        MaterialTheme.colorScheme.surfaceContainer.copy(alpha = if (magic.isDark) 0.35f else 0.80f),
                                        MaterialTheme.colorScheme.surfaceContainer.copy(alpha = if (magic.isDark) 0.86f else 0.94f),
                                    ),
                                ),
                            ),
                    )

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp, vertical = 22.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        // Top status pill + timer
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Surface(
                                shape = RoundedCornerShape(999.dp),
                                color = statusTextColor.copy(alpha = 0.14f),
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(7.dp)
                                            .background(statusTextColor, CircleShape),
                                    )
                                    Text(
                                        text = snapshot.tunnelState.labelRu,
                                        style = MaterialTheme.typography.labelLarge,
                                        color = statusTextColor,
                                    )
                                }
                            }

                            Text(
                                text = formatDuration(snapshot.stats.connectedSinceMs, nowMs),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }

                        Spacer(Modifier.height(10.dp))

                        TunnelPowerOrb(
                            tunnelState = snapshot.tunnelState,
                            onClick = onToggleVpn,
                        )

                        Spacer(Modifier.height(8.dp))

                        Text(
                            text = active.name,
                            style = MaterialTheme.typography.headlineMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = snapshot.stats.activeEndpoint?.takeIf {
                                snapshot.tunnelState == TunnelState.CONNECTED
                            } ?: active.host,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )

                        Spacer(Modifier.height(12.dp))

                        // Active server tags row
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.85f),
                                border = BorderStroke(1.dp, magic.border.copy(alpha = 0.6f)),
                            ) {
                                Text(
                                    text = "DoH RFC 8484",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                )
                            }
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.85f),
                                border = BorderStroke(1.dp, magic.border.copy(alpha = 0.6f)),
                            ) {
                                Text(
                                    text = active.region,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                )
                            }
                            if (snapshot.stats.failoverCount > 0) {
                                Surface(
                                    shape = RoundedCornerShape(8.dp),
                                    color = magic.amberContainer,
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.SwapHoriz,
                                            contentDescription = null,
                                            tint = magic.amber,
                                            modifier = Modifier.size(12.dp),
                                        )
                                        Text(
                                            text = "${snapshot.stats.failoverCount}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = magic.amber,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // 3-column Live Telemetry strip
        item {
            val pingValue = when {
                snapshot.stats.lastLatencyMs != null && snapshot.tunnelState == TunnelState.CONNECTED ->
                    "${snapshot.stats.lastLatencyMs} мс"
                activeHealth.latencyMs != null -> "${activeHealth.latencyMs} мс"
                activeHealth.status == ServerStatus.CHECKING -> "…"
                else -> "—"
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 680.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                TelemetryMetricTile(
                    label = stringResource(R.string.metric_ping),
                    value = pingValue,
                    icon = Icons.Rounded.Bolt,
                    accent = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.weight(1f),
                )
                TelemetryMetricTile(
                    label = stringResource(R.string.metric_speed),
                    value = formatSpeed(snapshot.stats.speedBytesPerSec),
                    icon = Icons.Rounded.Speed,
                    accent = magic.emerald,
                    modifier = Modifier.weight(1f),
                )
                TelemetryMetricTile(
                    label = stringResource(R.string.metric_queries),
                    value = snapshot.stats.queriesResolved.toString(),
                    icon = Icons.Rounded.Dns,
                    accent = MaterialTheme.colorScheme.secondary,
                    modifier = Modifier.weight(1f),
                )
            }
        }

        // Live Latency Chart Card
        item {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 680.dp),
                shape = RoundedCornerShape(22.dp),
                color = MaterialTheme.colorScheme.surfaceContainer,
                border = BorderStroke(1.dp, magic.border.copy(alpha = 0.7f)),
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column {
                            Text(
                                text = stringResource(R.string.metric_latency_chart),
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            val trafficSummary = if (snapshot.stats.bytesUp + snapshot.stats.bytesDown > 0L) {
                                "DNS: ↑ ${formatBytes(snapshot.stats.bytesUp)}  ↓ ${formatBytes(snapshot.stats.bytesDown)}"
                            } else if (snapshot.stats.averageLatencyMs != null) {
                                "Средний отклик: ${snapshot.stats.averageLatencyMs} мс"
                            } else {
                                "Мониторинг каждые ${snapshot.failoverConfig.checkIntervalSeconds} с"
                            }
                            Text(
                                text = trafficSummary,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }

                        IconButton(
                            onClick = onRefreshServers,
                            enabled = !snapshot.isCheckingAll,
                            modifier = Modifier.testTag("home_refresh_pings_button"),
                        ) {
                            if (snapshot.isCheckingAll) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    strokeWidth = 2.dp,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.Rounded.Refresh,
                                    contentDescription = stringResource(R.string.cd_refresh_pings),
                                    tint = MaterialTheme.colorScheme.primary,
                                )
                            }
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    LatencyTelemetryChart(
                        points = snapshot.latencyHistory,
                        thresholdMs = snapshot.failoverConfig.maxLatencyMs,
                    )
                }
            }
        }

        // Quick Server Switcher Section Header
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 680.dp)
                    .padding(top = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "Быстрое переключение",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onBackground,
                )
                Surface(
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .clickable(onClick = onOpenServers)
                        .testTag("open_all_servers_button"),
                    color = Color.Transparent,
                ) {
                    Text(
                        text = "Все (${snapshot.servers.size})",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 12.dp),
                    )
                }
            }
        }

        // Horizontal Server Pills
        item {
            LazyRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 680.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                items(snapshot.servers, key = { it.id }) { server ->
                    val health = snapshot.healthMap[server.id] ?: ServerHealth(server.id)
                    QuickServerCard(
                        server = server,
                        health = health,
                        isSelected = server.id == snapshot.selectedServerId,
                        onClick = { onSelectServer(server.id) },
                    )
                }
            }
        }

        item { Spacer(Modifier.height(8.dp)) }
    }
}

@Composable
private fun QuickServerCard(
    server: DnsServerProfile,
    health: ServerHealth,
    isSelected: Boolean,
    onClick: () -> Unit,
) {
    val magic = LocalMagicColors.current
    val dotColor = statusColor(health.status)
    Surface(
        modifier = Modifier
            .width(164.dp)
            .testTag("quick_server_${server.id}")
            .clip(RoundedCornerShape(18.dp))
            .clickable(role = Role.Button, onClick = onClick),
        shape = RoundedCornerShape(18.dp),
        color = if (isSelected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f) else MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(
            width = if (isSelected) 1.5.dp else 1.dp,
            color = if (isSelected) MaterialTheme.colorScheme.primary else magic.border.copy(alpha = 0.7f),
        ),
    ) {
        Column(
            modifier = Modifier.padding(13.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .background(dotColor, CircleShape),
                )
                ServerStatusPill(
                    status = health.status,
                    latencyMs = health.latencyMs,
                )
            }
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = server.name,
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = server.host,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}
