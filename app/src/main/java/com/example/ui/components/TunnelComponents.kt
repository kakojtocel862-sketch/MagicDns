package com.example.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.ShowChart
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.model.LatencyPoint
import com.example.model.ServerStatus
import com.example.model.TunnelState
import com.example.ui.theme.LocalMagicColors
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin

@Composable
fun TunnelPowerOrb(
    tunnelState: TunnelState,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val magic = LocalMagicColors.current
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (isPressed) 0.94f else 1f,
        animationSpec = spring(dampingRatio = 0.6f, stiffness = 450f),
        label = "orb_scale",
    )

    val accentColor by animateColorAsState(
        targetValue = when (tunnelState) {
            TunnelState.CONNECTED -> MaterialTheme.colorScheme.primary
            TunnelState.CONNECTING -> MaterialTheme.colorScheme.secondary
            TunnelState.SWITCHING -> magic.amber
            TunnelState.ERROR -> magic.rose
            TunnelState.DISCONNECTED -> MaterialTheme.colorScheme.outline
        },
        animationSpec = tween(320),
        label = "orb_accent",
    )

    val secondaryAccent by animateColorAsState(
        targetValue = when (tunnelState) {
            TunnelState.CONNECTED -> magic.emerald
            TunnelState.CONNECTING -> MaterialTheme.colorScheme.primary
            TunnelState.SWITCHING -> MaterialTheme.colorScheme.primary
            TunnelState.ERROR -> magic.rose
            TunnelState.DISCONNECTED -> MaterialTheme.colorScheme.surfaceContainerHighest
        },
        animationSpec = tween(320),
        label = "orb_secondary_accent",
    )

    val infiniteTransition = rememberInfiniteTransition(label = "orb_pulse")
    val pulse by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(2200, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "pulse_ring",
    )
    val orbitAngle by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(9000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "orbit_angle",
    )

    val isActive = tunnelState == TunnelState.CONNECTED ||
        tunnelState == TunnelState.CONNECTING ||
        tunnelState == TunnelState.SWITCHING

    val cdLabel = stringResource(R.string.cd_tunnel_power_button)
    val coreBg = MaterialTheme.colorScheme.surfaceContainerHigh

    Box(
        modifier = modifier
            .size(186.dp)
            .scale(scale)
            .semantics { contentDescription = cdLabel }
            .testTag("vpn_power_button"),
        contentAlignment = Alignment.Center,
    ) {
        // Atmospheric rings & orbiting telemetry nodes
        Canvas(modifier = Modifier.fillMaxSize()) {
            val center = Offset(size.width / 2f, size.height / 2f)
            val baseRadius = size.minDimension * 0.34f

            // Soft radial halo behind orb
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        accentColor.copy(alpha = if (isActive) 0.28f else 0.10f),
                        Color.Transparent,
                    ),
                    center = center,
                    radius = size.minDimension * 0.5f,
                ),
                center = center,
                radius = size.minDimension * 0.5f,
            )

            // Expanding pulse wave when active
            if (isActive) {
                val r1 = baseRadius + (size.minDimension * 0.16f) * pulse
                val alpha1 = (1f - pulse) * 0.45f
                drawCircle(
                    color = accentColor.copy(alpha = alpha1),
                    radius = r1,
                    center = center,
                    style = Stroke(width = 2.dp.toPx()),
                )

                val pulse2 = (pulse + 0.5f) % 1f
                val r2 = baseRadius + (size.minDimension * 0.16f) * pulse2
                val alpha2 = (1f - pulse2) * 0.30f
                drawCircle(
                    color = secondaryAccent.copy(alpha = alpha2),
                    radius = r2,
                    center = center,
                    style = Stroke(width = 1.5.dp.toPx()),
                )
            }

            // Static outer guide ring
            val guideRadius = size.minDimension * 0.43f
            drawCircle(
                color = accentColor.copy(alpha = if (isActive) 0.36f else 0.22f),
                radius = guideRadius,
                center = center,
                style = Stroke(
                    width = 1.dp.toPx(),
                    pathEffect = if (isActive) null else PathEffect.dashPathEffect(floatArrayOf(12f, 10f), 0f),
                ),
            )

            // Orbiting signal dots when active
            if (isActive) {
                val rad1 = orbitAngle * (PI / 180.0)
                val dot1 = Offset(
                    x = center.x + (guideRadius * cos(rad1)).toFloat(),
                    y = center.y + (guideRadius * sin(rad1)).toFloat(),
                )
                drawCircle(color = accentColor, radius = 4.dp.toPx(), center = dot1)

                val rad2 = (orbitAngle + 180f) * (PI / 180.0)
                val dot2 = Offset(
                    x = center.x + (guideRadius * cos(rad2)).toFloat(),
                    y = center.y + (guideRadius * sin(rad2)).toFloat(),
                )
                drawCircle(color = secondaryAccent, radius = 3.dp.toPx(), center = dot2)
            }
        }

        // Tactile clickable orb core
        Surface(
            modifier = Modifier
                .size(124.dp)
                .clip(CircleShape)
                .clickable(
                    interactionSource = interactionSource,
                    indication = ripple(bounded = true, color = accentColor),
                    role = Role.Button,
                    onClick = onClick,
                ),
            shape = CircleShape,
            color = coreBg,
            border = BorderStroke(
                width = if (isActive) 2.5.dp else 1.5.dp,
                brush = Brush.linearGradient(
                    colors = listOf(accentColor, secondaryAccent),
                ),
            ),
            tonalElevation = 6.dp,
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(
                                accentColor.copy(alpha = if (isActive) 0.18f else 0.06f),
                                Color.Transparent,
                            ),
                        ),
                    ),
                contentAlignment = Alignment.Center,
            ) {
                when (tunnelState) {
                    TunnelState.CONNECTING -> {
                        CircularProgressIndicator(
                            modifier = Modifier.size(44.dp),
                            color = accentColor,
                            strokeWidth = 3.dp,
                        )
                    }
                    TunnelState.SWITCHING -> {
                        Icon(
                            imageVector = Icons.Rounded.SwapHoriz,
                            contentDescription = null,
                            tint = accentColor,
                            modifier = Modifier.size(44.dp),
                        )
                    }
                    TunnelState.CONNECTED -> {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Icon(
                                imageVector = Icons.Rounded.Shield,
                                contentDescription = null,
                                tint = accentColor,
                                modifier = Modifier.size(40.dp),
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = "ВКЛ",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = accentColor,
                            )
                        }
                    }
                    TunnelState.DISCONNECTED, TunnelState.ERROR -> {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Icon(
                                imageVector = Icons.Rounded.PowerSettingsNew,
                                contentDescription = null,
                                tint = if (tunnelState == TunnelState.ERROR) magic.rose else MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.size(40.dp),
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = "ПУСК",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun TelemetryMetricTile(
    label: String,
    value: String,
    icon: ImageVector,
    accent: Color,
    modifier: Modifier = Modifier,
) {
    val magic = LocalMagicColors.current
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(1.dp, magic.border.copy(alpha = 0.7f)),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = accent,
                    modifier = Modifier.size(15.dp),
                )
                Text(
                    text = label,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Text(
                text = value,
                style = MaterialTheme.typography.titleMedium.copy(
                    fontFamily = MaterialTheme.typography.labelMedium.fontFamily,
                    fontWeight = FontWeight.Bold,
                ),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
fun LatencyTelemetryChart(
    points: List<LatencyPoint>,
    thresholdMs: Long,
    modifier: Modifier = Modifier,
) {
    val magic = LocalMagicColors.current
    val primary = MaterialTheme.colorScheme.primary
    val amber = magic.amber
    val gridColor = magic.border.copy(alpha = 0.55f)

    if (points.isEmpty()) {
        Box(
            modifier = modifier
                .fillMaxWidth()
                .height(126.dp),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.ShowChart,
                    contentDescription = null,
                    tint = magic.mutedText,
                    modifier = Modifier.size(28.dp),
                )
                Text(
                    text = "Подключитесь или проверьте серверы для графика отклика",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        return
    }

    val maxSample = points.maxOf { it.latencyMs }
    val chartMax = max(maxSample, thresholdMs).coerceAtLeast(150L) * 1.18f

    Column(modifier = modifier.fillMaxWidth()) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(120.dp),
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val w = size.width
                val h = size.height
                val topPad = 10.dp.toPx()
                val bottomPad = 10.dp.toPx()
                val drawableH = (h - topPad - bottomPad).coerceAtLeast(1f)

                // Horizontal subtle grid lines
                listOf(0f, 0.5f, 1f).forEach { frac ->
                    val y = topPad + drawableH * frac
                    drawLine(
                        color = gridColor,
                        start = Offset(0f, y),
                        end = Offset(w, y),
                        strokeWidth = 1.dp.toPx(),
                    )
                }

                // Auto-failover threshold dashed line
                val thresholdY = topPad + drawableH * (1f - (thresholdMs / chartMax).coerceIn(0f, 1f))
                drawLine(
                    color = amber.copy(alpha = 0.7f),
                    start = Offset(0f, thresholdY),
                    end = Offset(w, thresholdY),
                    strokeWidth = 1.2.dp.toPx(),
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f), 0f),
                )

                val stepX = if (points.size > 1) w / (points.size - 1).toFloat() else w / 2f
                val coords = points.mapIndexed { idx, p ->
                    val x = if (points.size > 1) idx * stepX else w / 2f
                    val y = topPad + drawableH * (1f - (p.latencyMs / chartMax).coerceIn(0f, 1f))
                    Offset(x, y)
                }

                if (coords.size >= 2) {
                    val linePath = Path().apply {
                        moveTo(coords.first().x, coords.first().y)
                        for (i in 1 until coords.size) {
                            val prev = coords[i - 1]
                            val curr = coords[i]
                            val cx = (prev.x + curr.x) / 2f
                            cubicTo(cx, prev.y, cx, curr.y, curr.x, curr.y)
                        }
                    }
                    val fillPath = Path().apply {
                        addPath(linePath)
                        lineTo(coords.last().x, h - bottomPad)
                        lineTo(coords.first().x, h - bottomPad)
                        close()
                    }
                    drawPath(
                        path = fillPath,
                        brush = Brush.verticalGradient(
                            colors = listOf(primary.copy(alpha = 0.28f), Color.Transparent),
                            startY = topPad,
                            endY = h,
                        ),
                    )
                    drawPath(
                        path = linePath,
                        color = primary,
                        style = Stroke(width = 2.4.dp.toPx(), cap = StrokeCap.Round),
                    )
                }

                coords.forEachIndexed { idx, pt ->
                    val isFailover = points[idx].isFailoverEvent
                    val isLast = idx == coords.lastIndex
                    if (isFailover || isLast) {
                        drawCircle(
                            color = if (isFailover) amber else primary,
                            radius = if (isFailover) 4.5.dp.toPx() else 4.dp.toPx(),
                            center = pt,
                        )
                    }
                }
            }
        }
        Spacer(Modifier.height(6.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = "Порог: $thresholdMs мс",
                style = MaterialTheme.typography.labelSmall,
                color = magic.amber,
            )
            Text(
                text = "Макс: $maxSample мс",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
fun ServerStatusPill(
    status: ServerStatus,
    latencyMs: Long?,
    modifier: Modifier = Modifier,
) {
    val fg = statusColor(status)
    val bg = statusContainerColor(status)
    val text = when {
        status == ServerStatus.CHECKING -> "…"
        latencyMs != null && (status == ServerStatus.ONLINE || status == ServerStatus.BUSY) -> "$latencyMs мс"
        else -> status.labelRu
    }

    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(999.dp),
        color = bg,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(6.dp)
                    .background(fg, CircleShape),
            )
            Text(
                text = text,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = fg,
                maxLines = 1,
            )
        }
    }
}
