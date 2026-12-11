package pl.busowi.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import pl.busowi.app.R
import pl.busowi.app.data.Timetable
import pl.busowi.core.data.RouteVariant
import pl.busowi.core.data.ScheduledDeparture
import pl.busowi.core.data.instant
import pl.busowi.core.time.TRANSIT_ZONE
import pl.busowi.core.time.serviceDateAt
import java.time.Instant
import java.time.LocalDate

@Composable
fun LinesScreen(timetable: Timetable, navigator: Navigator, modifier: Modifier) {
    var query by rememberSaveable { mutableStateOf("") }
    val routes = remember(query, timetable) {
        if (query.isBlank()) timetable.lines.all else timetable.lines.search(query, limit = Int.MAX_VALUE)
    }
    Column(modifier.fillMaxSize()) {
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            label = { Text(stringResource(R.string.search_lines)) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth().padding(16.dp),
        )
        LazyColumn {
            if (routes.isEmpty()) item { HintText(stringResource(R.string.no_lines)) }
            items(routes, key = { it.id }) { route ->
                ListItem(
                    leadingContent = { RouteBadge(route.style) },
                    headlineContent = { Text(route.longName, maxLines = 2, overflow = TextOverflow.Ellipsis) },
                    modifier = Modifier.clickable { navigator.push(Screen.Line(route.id)) },
                )
                HorizontalDivider()
            }
        }
    }
}

@Composable
fun LineScreen(screen: Screen.Line, timetable: Timetable, navigator: Navigator, modifier: Modifier) {
    val route = remember(screen.routeId, timetable) { timetable.lines.route(screen.routeId) }
    val variants by produceState<List<RouteVariant>?>(null, screen.routeId, timetable) {
        value = withContext(Dispatchers.IO) { timetable.repository.routeVariants(screen.routeId) }
    }
    var chosen by rememberSaveable { mutableIntStateOf(-1) }
    val loaded = variants.orEmpty()
    val selected = if (chosen in loaded.indices) chosen else defaultVariant(loaded, screen.focusStopId)
    Column(modifier.fillMaxSize()) {
        BackTopBar(
            title = {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    route?.let { RouteBadge(it.style) }
                    TitleText(route?.longName.orEmpty())
                }
            },
            navigator = navigator,
        ) {
            val current = loaded.getOrNull(selected)
            if (current != null && loaded.any { it.direction != current.direction }) {
                GlyphButton("⇄", stringResource(R.string.swap)) {
                    chosen = loaded.indexOfFirst { it.direction != current.direction }
                }
            }
        }
        val list = variants
        if (list == null) {
            HintText(stringResource(R.string.loading_data))
            return@Column
        }
        val variant = list.getOrNull(selected) ?: return@Column
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            list.forEachIndexed { index, option ->
                FilterChip(
                    selected = index == selected,
                    onClick = { chosen = index },
                    label = { Text("→ ${option.headsign} · ${stringResource(R.string.variant_trips, option.tripCount)}") },
                )
            }
        }
        LazyColumn(Modifier.fillMaxSize()) {
            itemsIndexed(variant.stops, key = { index, stop -> "$index-${stop.id}" }) { index, stop ->
                ListItem(
                    leadingContent = { Text("${index + 1}", color = MaterialTheme.colorScheme.onSurfaceVariant) },
                    headlineContent = {
                        Text(stop.name, fontWeight = if (stop.id == screen.focusStopId) FontWeight.Bold else FontWeight.Normal)
                    },
                    supportingContent = { Text(stringResource(R.string.platform, stop.code)) },
                    modifier = Modifier.clickable { navigator.push(Screen.LineTimetable(screen.routeId, stop.id)) },
                )
                HorizontalDivider()
            }
        }
    }
}

private fun defaultVariant(variants: List<RouteVariant>, focusStopId: Int?): Int =
    variants.indexOfFirst { variant -> focusStopId != null && variant.stops.any { it.id == focusStopId } }
        .takeIf { it >= 0 } ?: 0

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LineTimetableScreen(screen: Screen.LineTimetable, timetable: Timetable, navigator: Navigator, modifier: Modifier) {
    val route = remember(screen.routeId, timetable) { timetable.lines.route(screen.routeId) }
    val stop = remember(screen.stopId, timetable) {
        timetable.search.groups.firstNotNullOfOrNull { group -> group.stops.firstOrNull { it.id == screen.stopId } }
    }
    var daySeconds by rememberSaveable { mutableStateOf<Long?>(null) }
    val now by rememberNow()
    val date: LocalDate = daySeconds?.let { serviceDateAt(Instant.ofEpochSecond(it)) } ?: serviceDateAt(now)
    val departures by produceState<List<ScheduledDeparture>?>(null, screen, timetable, date) {
        value = withContext(Dispatchers.IO) { timetable.repository.routeDeparturesOn(screen.routeId, screen.stopId, date) }
    }
    Column(modifier.fillMaxSize()) {
        BackTopBar(
            title = {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    route?.let { RouteBadge(it.style) }
                    TitleText(stop?.let { "${it.name} (${it.code})" }.orEmpty())
                }
            },
            navigator = navigator,
        ) {
            if (stop != null) GlyphButton("🚏", stringResource(R.string.departures)) { navigator.push(Screen.StopBoard(stop.name)) }
        }
        Row(Modifier.padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            DateTimeChip(daySeconds?.let(Instant::ofEpochSecond)) { daySeconds = it?.epochSecond }
        }
        Text(
            longDate(date),
            style = MaterialTheme.typography.titleSmall,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
        )
        val list = departures
        when {
            list == null -> HintText(stringResource(R.string.loading_data))
            list.isEmpty() -> HintText(stringResource(R.string.no_departures_day))
            else -> {
                val byHour = remember(list) { list.groupBy { it.instant().atZone(TRANSIT_ZONE).hour }.toList() }
                val nextTrip = list.firstOrNull { it.instant() >= now }
                LazyColumn(Modifier.fillMaxSize()) {
                    items(byHour, key = { (hour, entries) -> "$hour-${entries.first().tripId}" }) { (hour, entries) ->
                        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)) {
                            Text(
                                "%02d".format(hour),
                                fontWeight = FontWeight.Bold,
                                style = MaterialTheme.typography.titleMedium,
                                modifier = Modifier.width(40.dp),
                            )
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                entries.forEach { departure ->
                                    val minute = departure.instant().atZone(TRANSIT_ZONE).minute
                                    val isNext = departure == nextTrip
                                    Text(
                                        "%02d".format(minute),
                                        fontWeight = if (isNext) FontWeight.Bold else FontWeight.Normal,
                                        color = if (isNext) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                                        modifier = Modifier
                                            .background(
                                                if (isNext) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant,
                                                RoundedCornerShape(6.dp),
                                            )
                                            .clickable {
                                                navigator.push(Screen.Trip(departure.tripId, departure.serviceDate, departure.sequence))
                                            }
                                            .padding(horizontal = 8.dp, vertical = 4.dp),
                                    )
                                }
                            }
                        }
                        HorizontalDivider()
                    }
                }
            }
        }
    }
}
