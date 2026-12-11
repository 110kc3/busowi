package pl.busowi.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import pl.busowi.app.R
import pl.busowi.core.data.RouteStyle
import pl.busowi.core.realtime.LiveStatus
import pl.busowi.core.time.TRANSIT_ZONE
import java.time.Duration
import java.time.Instant
import java.time.format.DateTimeFormatter
import kotlin.math.abs
import kotlin.math.roundToInt

private val clockFormat: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm").withZone(TRANSIT_ZONE)

fun clock(instant: Instant): String = clockFormat.format(instant)

fun wholeMinutes(seconds: Int): Int = (seconds / 60.0).roundToInt()

fun minutesUntil(instant: Instant, now: Instant): Int = Duration.between(now, instant).seconds.let { (it / 60.0).roundToInt() }

private fun parseColor(hex: String): Color? =
    hex.takeIf { it.length == 6 }?.toLongOrNull(16)?.let { Color(0xFF000000 or it) }

private val TRAM_COLOR = Color(0xFFB71C1C)
private val BUS_COLOR = Color(0xFF1565C0)

@Composable
fun RouteBadge(route: RouteStyle, modifier: Modifier = Modifier) {
    val background = parseColor(route.color)?.takeIf { route.color != "FFFFFF" }
        ?: if (route.type == 0) TRAM_COLOR else BUS_COLOR
    val foreground = parseColor(route.textColor)?.takeIf { route.textColor != route.color } ?: Color.White
    Text(
        text = route.shortName,
        color = foreground,
        fontWeight = FontWeight.Bold,
        textAlign = TextAlign.Center,
        modifier = modifier
            .widthIn(min = 48.dp)
            .background(background, RoundedCornerShape(6.dp))
            .padding(horizontal = 6.dp, vertical = 2.dp),
    )
}

@Composable
fun StatusLabel(status: LiveStatus) {
    val (text, color) = when (status) {
        is LiveStatus.Live -> {
            val minutes = wholeMinutes(status.delaySeconds)
            when {
                minutes > 0 -> stringResource(R.string.late, minutes) to LateColor
                minutes < 0 -> stringResource(R.string.early, abs(minutes)) to LateColor
                else -> stringResource(R.string.on_time) to OnTimeColor
            }
        }
        LiveStatus.Canceled -> stringResource(R.string.canceled) to LateColor
        LiveStatus.Skipped -> stringResource(R.string.skipped) to LateColor
        LiveStatus.Departed, LiveStatus.Scheduled ->
            stringResource(R.string.scheduled_only) to MaterialTheme.colorScheme.onSurfaceVariant
    }
    Text(text, color = color, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
}
