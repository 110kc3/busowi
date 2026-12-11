package pl.busowi.app.widget

import android.content.Context
import android.content.Intent
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.action.ActionParameters
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.ActionCallback
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.appwidget.updateAll
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import pl.busowi.app.BusowiApplication
import pl.busowi.app.R
import pl.busowi.app.data.DataState
import pl.busowi.app.ui.EXTRA_STOP_NAME
import pl.busowi.app.ui.MainActivity
import pl.busowi.app.ui.clock
import pl.busowi.app.ui.minutesUntil
import pl.busowi.app.ui.routeColor
import pl.busowi.app.ui.routeTextColor
import pl.busowi.app.ui.wholeMinutes
import pl.busowi.core.realtime.LiveBoard
import pl.busowi.core.realtime.LiveStatus
import java.time.Duration
import java.time.Instant
import kotlin.math.abs

private const val ROWS = 6
private val LateColor = Color(0xFFC62828)
private val OnTimeColor = Color(0xFF1B7F4B)

private data class WidgetRow(
    val route: String,
    val background: Color,
    val foreground: Color,
    val headsign: String,
    val time: String,
    val status: String?,
    val statusColor: Color,
)

private sealed interface WidgetContent {
    data class Message(val text: String) : WidgetContent
    data class Board(val stopName: String, val rows: List<WidgetRow>, val updated: String) : WidgetContent
}

class DepartureWidget : GlanceAppWidget() {
    override val sizeMode: SizeMode = SizeMode.Exact

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val content = runCatching { load(context) }.getOrElse { WidgetContent.Message(context.getString(R.string.loading_data)) }
        provideContent {
            GlanceTheme {
                WidgetBody(context, content)
            }
        }
    }

    private suspend fun load(context: Context): WidgetContent {
        val app = context.applicationContext as BusowiApplication
        val ready = withTimeoutOrNull(20_000) { app.timetable.state.first { it is DataState.Ready } } as? DataState.Ready
            ?: return WidgetContent.Message(context.getString(R.string.loading_data))
        val stopName = app.favourites.stopForWidget() ?: return WidgetContent.Message(context.getString(R.string.widget_empty))
        val group = ready.timetable.search.group(stopName) ?: return WidgetContent.Message(context.getString(R.string.widget_empty))
        withTimeoutOrNull(8_000) { app.liveFeed.refreshIfOlderThan(Duration.ofSeconds(30)) }
        val now = Instant.now()
        val departures = withContext(Dispatchers.IO) {
            ready.timetable.repository.departures(group.stopIds, now, Duration.ofHours(3), 40)
        }
        val board = LiveBoard.build(departures, app.liveFeed.state.value.usableSnapshot(now), now).take(ROWS)
        val rows = board.map { departure ->
            val minutes = minutesUntil(departure.expected, now)
            val status = departure.status
            WidgetRow(
                route = departure.departure.route.shortName,
                background = routeColor(departure.departure.route),
                foreground = routeTextColor(departure.departure.route),
                headsign = departure.departure.headsign,
                time = if (minutes in 0..59) context.getString(R.string.minutes_short, minutes) else clock(departure.expected),
                status = when (status) {
                    is LiveStatus.Live -> wholeMinutes(status.delaySeconds).let { delay ->
                        when {
                            delay > 0 -> context.getString(R.string.late, delay)
                            delay < 0 -> context.getString(R.string.early, abs(delay))
                            else -> context.getString(R.string.on_time)
                        }
                    }
                    LiveStatus.Canceled -> context.getString(R.string.canceled)
                    else -> null
                },
                statusColor = if (status is LiveStatus.Live && wholeMinutes(status.delaySeconds) <= 0) OnTimeColor else LateColor,
            )
        }
        return WidgetContent.Board(group.name, rows, clock(now))
    }
}

@Composable
private fun WidgetBody(context: Context, content: WidgetContent) {
    val stopName = (content as? WidgetContent.Board)?.stopName
    val openIntent = Intent(context, MainActivity::class.java)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        .apply { if (stopName != null) putExtra(EXTRA_STOP_NAME, stopName) }
    Column(
        modifier = GlanceModifier
            .fillMaxSize()
            .background(GlanceTheme.colors.widgetBackground)
            .cornerRadius(20.dp)
            .padding(12.dp)
            .clickable(actionStartActivity(openIntent)),
    ) {
        Row(modifier = GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = stopName ?: context.getString(R.string.app_name),
                style = TextStyle(fontWeight = FontWeight.Bold, fontSize = 15.sp, color = GlanceTheme.colors.onSurface),
                maxLines = 1,
                modifier = GlanceModifier.defaultWeight(),
            )
            if (content is WidgetContent.Board) {
                Text(
                    text = content.updated,
                    style = TextStyle(fontSize = 11.sp, color = GlanceTheme.colors.onSurfaceVariant),
                )
                Spacer(GlanceModifier.width(6.dp))
            }
            Image(
                provider = ImageProvider(R.drawable.ic_widget_refresh),
                contentDescription = context.getString(R.string.refresh),
                modifier = GlanceModifier.size(26.dp).padding(3.dp).clickable(actionRunCallback<RefreshWidgetAction>()),
            )
        }
        Spacer(GlanceModifier.height(6.dp))
        when (content) {
            is WidgetContent.Message -> Text(
                text = content.text,
                style = TextStyle(fontSize = 13.sp, color = GlanceTheme.colors.onSurfaceVariant),
            )
            is WidgetContent.Board -> {
                if (content.rows.isEmpty()) {
                    Text(
                        text = context.getString(R.string.no_departures_range),
                        style = TextStyle(fontSize = 13.sp, color = GlanceTheme.colors.onSurfaceVariant),
                    )
                }
                content.rows.forEach { row -> DepartureLine(row) }
            }
        }
    }
}

@Composable
private fun DepartureLine(row: WidgetRow) {
    Row(
        modifier = GlanceModifier.fillMaxWidth().padding(vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = GlanceModifier.width(46.dp).background(ColorProvider(row.background)).cornerRadius(6.dp).padding(vertical = 2.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = row.route,
                style = TextStyle(color = ColorProvider(row.foreground), fontWeight = FontWeight.Bold, fontSize = 13.sp),
                maxLines = 1,
            )
        }
        Spacer(GlanceModifier.width(8.dp))
        Text(
            text = row.headsign,
            style = TextStyle(fontSize = 13.sp, color = GlanceTheme.colors.onSurface),
            maxLines = 1,
            modifier = GlanceModifier.defaultWeight(),
        )
        if (row.status != null) {
            Text(
                text = row.status,
                style = TextStyle(fontSize = 11.sp, color = ColorProvider(row.statusColor), fontWeight = FontWeight.Medium),
                maxLines = 1,
            )
            Spacer(GlanceModifier.width(6.dp))
        }
        Text(
            text = row.time,
            style = TextStyle(fontSize = 14.sp, fontWeight = FontWeight.Bold, color = GlanceTheme.colors.onSurface),
            maxLines = 1,
        )
    }
}

class RefreshWidgetAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        DepartureWidget().update(context, glanceId)
    }
}

class DepartureWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = DepartureWidget()
}

suspend fun refreshDepartureWidgets(context: Context) {
    runCatching { DepartureWidget().updateAll(context) }
}
