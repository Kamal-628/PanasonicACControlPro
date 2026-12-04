package com.panasonicac.controlpro.ui

import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.panasonicac.controlpro.domain.AcLimits
import com.panasonicac.controlpro.domain.AcMode
import com.panasonicac.controlpro.domain.ConnectionStatus

/** Standard scrolling screen with title, edge-to-edge friendly. */
@Composable
fun ScreenColumn(title: String, modifier: Modifier = Modifier, actions: @Composable RowScope.() -> Unit = {}, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier.fillMaxSize().statusBarsPadding().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Row(Modifier.fillMaxWidth().padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(title, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            actions()
        }
        content()
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
fun SectionCard(title: String? = null, modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Surface(modifier.fillMaxWidth(), shape = RoundedCornerShape(24.dp), color = MaterialTheme.colorScheme.surface, tonalElevation = 2.dp) {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (title != null) Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            content()
        }
    }
}

@Composable
fun ConnectionChip(status: ConnectionStatus, onClick: () -> Unit) {
    val ok = status == ConnectionStatus.CONNECTED
    val color = when (status) {
        ConnectionStatus.CONNECTED -> Color(0xFF4CD08A); ConnectionStatus.DEMO -> Color(0xFFFFB86B)
        ConnectionStatus.CONNECTING -> Color(0xFF5CD6F5); else -> MaterialTheme.colorScheme.error
    }
    Surface(onClick = onClick, shape = CircleShape, color = MaterialTheme.colorScheme.surfaceVariant) {
        Row(Modifier.padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(9.dp).clip(CircleShape).background(color))
            Spacer(Modifier.width(8.dp))
            Text(status.label, style = MaterialTheme.typography.labelLarge)
        }
    }
}

@Composable
fun Banner(text: String, color: Color) {
    Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp), color = color.copy(alpha = 0.16f)) {
        Text(text, Modifier.padding(14.dp), style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
fun TemperatureDial(target: Float, room: Float?, power: Boolean, mode: AcMode, modifier: Modifier = Modifier) {
    val frac by animateFloatAsState(((target - AcLimits.MIN_TEMP) / (AcLimits.MAX_TEMP - AcLimits.MIN_TEMP)).coerceIn(0f, 1f),
        spring(stiffness = Spring.StiffnessLow), label = "sweep")
    val accent by animateColorAsState(if (power) modeColor(mode) else MaterialTheme.colorScheme.outline, label = "accent")
    val track = MaterialTheme.colorScheme.surfaceVariant
    Box(modifier.aspectRatio(1f), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize().padding(8.dp)) {
            val w = 22.dp.toPx()
            val tl = Offset(w / 2, w / 2); val sz = Size(size.width - w, size.height - w)
            drawArc(track, 135f, 270f, false, tl, sz, style = Stroke(w, cap = StrokeCap.Round))
            drawArc(accent, 135f, 270f * frac.coerceAtLeast(0.001f), false, tl, sz, style = Stroke(w, cap = StrokeCap.Round))
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(if (power) mode.label.uppercase() else "OFF", style = MaterialTheme.typography.labelLarge, color = accent, letterSpacing = 2.sp)
            AnimatedContent(targetState = target.toInt(), label = "temp", transitionSpec = {
                (slideInVertically { it / 2 } + fadeIn()) togetherWith (slideOutVertically { -it / 2 } + fadeOut())
            }) { t -> Text("$t°", fontSize = 84.sp, fontWeight = FontWeight.Light, color = MaterialTheme.colorScheme.onSurface) }
            Text(room?.let { "Room ${"%.1f".format(it)}°C" } ?: "Room temp unavailable",
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** Honest status of the latest command: pending vs confirmed vs not confirmed vs failed vs simulated. */
@Composable
fun CommandStatus(cmd: CommandUi, modifier: Modifier = Modifier) {
    AnimatedVisibility(cmd !is CommandUi.Idle, modifier) {
        val (text, color) = when (cmd) {
            is CommandUi.Pending -> "Waiting for the AC… (${cmd.what})" to MaterialTheme.colorScheme.primary
            is CommandUi.Done -> when (cmd.result) {
                is com.panasonicac.controlpro.domain.CommandResult.Confirmed -> "✓ " + cmd.result.message to Color(0xFF4CD08A)
                is com.panasonicac.controlpro.domain.CommandResult.Unconfirmed -> "… " + cmd.result.message to Color(0xFFFFB86B)
                is com.panasonicac.controlpro.domain.CommandResult.Simulated -> "◌ " + cmd.result.message to Color(0xFFFFB86B)
                is com.panasonicac.controlpro.domain.CommandResult.Failed -> "✗ " + cmd.result.message to MaterialTheme.colorScheme.error
            }
            CommandUi.Idle -> "" to Color.Transparent
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (cmd is CommandUi.Pending) { CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp); Spacer(Modifier.width(8.dp)) }
            Text(text, style = MaterialTheme.typography.bodySmall, color = color)
        }
    }
}

/** Explains why a control is unavailable instead of showing a fake one. */
@Composable
fun Unavailable(title: String, reason: String) {
    Column(Modifier.fillMaxWidth()) {
        Text(title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text("Unavailable – $reason", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
