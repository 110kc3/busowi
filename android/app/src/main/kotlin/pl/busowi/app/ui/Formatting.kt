package pl.busowi.app.ui

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DirectionsBus
import androidx.compose.material.icons.filled.Tram
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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

private const val TRAM = 0
private const val TROLLEYBUS = 11
private val TrolleyTeal = Color(0xFF00796B)
private val AirportPurple = Color(0xFF6A1B9A)
private val ReplacementAmber = Color(0xFFF9A825)
private val LetterSlate = Color(0xFF455A64)

fun routeColor(route: RouteStyle): Color {
    val name = route.shortName.uppercase()
    return when {
        route.type == TRAM -> TramRed
        route.type == TROLLEYBUS -> TrolleyTeal
        name.startsWith("Z") -> ReplacementAmber
        name.startsWith("N") -> NightNavy
        name == "AP" -> AirportPurple
        name.startsWith("M") && name.drop(1).all(Char::isDigit) -> MetroOrange
        name.isNotEmpty() && name.none(Char::isDigit) -> LetterSlate
        else -> BusBlue
    }
}

fun routeTextColor(route: RouteStyle): Color = if (routeColor(route) == ReplacementAmber) Color(0xFF212121) else Color.White

fun routeIcon(route: RouteStyle): ImageVector = if (route.type == TRAM) Icons.Filled.Tram else Icons.Filled.DirectionsBus

@Composable
fun RouteBadge(route: RouteStyle, modifier: Modifier = Modifier, large: Boolean = false) {
    Box(
        modifier = modifier
            .widthIn(min = if (large) 56.dp else 46.dp)
            .heightIn(min = if (large) 34.dp else 28.dp)
            .background(routeColor(route), RoundedCornerShape(8.dp))
            .padding(horizontal = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = route.shortName,
            color = routeTextColor(route),
            fontWeight = FontWeight.Bold,
            fontSize = if (large) 18.sp else 15.sp,
            textAlign = TextAlign.Center,
            maxLines = 1,
        )
    }
}

@Composable
fun RouteIcon(route: RouteStyle, size: Dp = 18.dp) {
    Icon(routeIcon(route), contentDescription = null, tint = routeColor(route), modifier = Modifier.size(size))
}

@Composable
fun LiveDot(color: Color = StatusColors.onTime, size: Dp = 8.dp) {
    val transition = rememberInfiniteTransition(label = "live")
    val alpha by transition.animateFloat(
        initialValue = 1f,
        targetValue = 0.25f,
        animationSpec = infiniteRepeatable(tween(900), RepeatMode.Reverse),
        label = "liveAlpha",
    )
    Box(Modifier.size(size).alpha(alpha).background(color, CircleShape))
}

@Composable
fun statusText(status: LiveStatus): Pair<String, Color> = when (status) {
    is LiveStatus.Live -> {
        val minutes = wholeMinutes(status.delaySeconds)
        when {
            minutes > 0 -> stringResource(R.string.late, minutes) to StatusColors.late
            minutes < 0 -> stringResource(R.string.early, abs(minutes)) to StatusColors.early
            else -> stringResource(R.string.on_time) to StatusColors.onTime
        }
    }
    LiveStatus.Canceled -> stringResource(R.string.canceled) to StatusColors.late
    LiveStatus.Skipped -> stringResource(R.string.skipped) to StatusColors.late
    LiveStatus.Departed -> stringResource(R.string.departed) to MaterialTheme.colorScheme.onSurfaceVariant
    LiveStatus.Scheduled -> stringResource(R.string.scheduled_only) to MaterialTheme.colorScheme.onSurfaceVariant
}

@Composable
fun StatusLabel(status: LiveStatus) {
    val (text, color) = statusText(status)
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        if (status is LiveStatus.Live) LiveDot(color, 6.dp)
        Text(text, color = color, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
    }
}

private val POST_CODE = Regex("""^\d+-\d{3}(\d{2})[a-z]?$""")

fun postNumber(code: String): String? =
    POST_CODE.matchEntire(code)?.groupValues?.get(1)?.trimStart('0')?.ifEmpty { null }

@Composable
fun platformLabel(code: String): String? = postNumber(code)?.let { stringResource(R.string.platform, it) }
