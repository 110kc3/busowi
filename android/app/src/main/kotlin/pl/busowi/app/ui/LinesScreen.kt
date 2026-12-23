package pl.busowi.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DepartureBoard
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material3.Icon
import androidx.compose.ui.graphics.Color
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
import pl.busowi.core.data.Route
import pl.busowi.core.data.RouteVariant
import pl.busowi.core.data.ScheduledDeparture
import pl.busowi.core.data.byServiceHour
import pl.busowi.core.data.indexToShow
import pl.busowi.core.data.instant
import pl.busowi.core.navigation.Screen
import pl.busowi.core.time.TRANSIT_ZONE
import pl.busowi.core.time.serviceDateAt
import java.time.Instant
import java.time.LocalDate

private enum class LineGroup(val title: Int) { TRAM(R.string.trams), TROLLEYBUS(R.string.trolleybuses), METRO(R.string.metrolines), BUS(R.string.buses), NIGHT(R.string.night_lines), OTHER(R.string.other_lines) }

private fun groupOf(route: Route): LineGroup {
    val name = route.style.shortName.uppercase()
    return when {
        route.style.type == 0 -> LineGroup.TRAM
        route.style.type == 11 -> LineGroup.TROLLEYBUS
        name.startsWith("N") -> LineGroup.NIGHT
        name.startsWith("M") && name.drop(1).all(Char::isDigit) -> LineGroup.METRO
        name.isNotEmpty() && name.all(Char::isDigit) -> LineGroup.BUS
        else -> LineGroup.OTHER
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LinesScreen(timetable: Timetable, navigator: Navigator, modifier: Modifier) {
    var query by rememberSaveable { mutableStateOf("") }
    val grouped = remember(query, timetable) {
        val routes = if (query.isBlank()) timetable.lines.all else timetable.lines.search(query, limit = Int.MAX_VALUE)
        routes.groupBy(::groupOf).toSortedMap()
    }
    Column(modifier.fillMaxSize()) {
        SearchField(query, { query = it }, stringResource(R.string.search_lines))
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 16.dp)) {
            if (grouped.isEmpty()) item { HintText(stringResource(R.string.no_lines)) }
            grouped.forEach { (group, routes) ->
                item(key = group.name) {
                    SectionTitle(stringResource(group.title))
                    FlowRow(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        routes.forEach { route ->
                            RouteBadge(route.style, Modifier.clickable { navigator.push(Screen.Line(route.key)) }, large = true)
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun LineScreen(screen: Screen.Line, timetable: Timetable, navigator: Navigator, modifier: Modifier) {
    val route = remember(screen.routeKey, timetable) { timetable.lines.route(screen.routeKey) }
    val variants by produceState<List<RouteVariant>?>(null, screen.routeKey, timetable) {
        value = withContext(Dispatchers.IO) { route?.let { timetable.repository.routeVariants(it.id) }.orEmpty() }
    }
    var chosenKey by rememberSaveable { mutableStateOf<String?>(null) }
    val loaded = variants.orEmpty()
    val selected = remember(loaded, chosenKey) { loaded.indexToShow(chosenKey, screen.focusStopKey) }
    Column(modifier.fillMaxSize()) {
        BackTopBar(
            title = {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    route?.let { RouteBadge(it.style, large = true) }
                    TitleText(loaded.getOrNull(selected)?.let { "→ ${it.headsign}" } ?: route?.longName.orEmpty())
                }
            },
            navigator = navigator,
        ) {
            val current = loaded.getOrNull(selected)
            if (current != null && loaded.any { it.direction != current.direction }) {
                ActionIcon(Icons.Filled.SwapHoriz, stringResource(R.string.swap)) {
                    chosenKey = loaded.first { it.direction != current.direction }.key
                }
            }
        }
        val list = variants
        if (list == null) {
            HintText(stringResource(R.string.loading_data))
            return@Column
        }
        val variant = list.getOrNull(selected)
        if (variant == null) {
            HintText(stringResource(R.string.line_not_in_timetable))
            return@Column
        }
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            list.forEachIndexed { index, option ->
                FilterChip(
                    selected = index == selected,
                    onClick = { chosenKey = option.key },
                    label = { Text("→ ${option.headsign} · ${stringResource(R.string.variant_trips, option.tripCount)}") },
                )
            }
        }
        LazyColumn(Modifier.fillMaxSize()) {
            itemsIndexed(variant.stops, key = { index, stop -> "$index-${stop.id}" }) { index, stop ->
                val color = route?.let { routeColor(it.style) } ?: MaterialTheme.colorScheme.primary
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { navigator.push(Screen.LineTimetable(screen.routeKey, stop.key)) }
                        .height(56.dp)
                        .padding(horizontal = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    Box(Modifier.width(18.dp).fillMaxHeight(), contentAlignment = Alignment.Center) {
                        Column(Modifier.fillMaxHeight(), horizontalAlignment = Alignment.CenterHorizontally) {
                            Box(Modifier.width(4.dp).weight(1f).background(if (index == 0) Color.Transparent else color))
                            Box(Modifier.width(4.dp).weight(1f).background(if (index == variant.stops.lastIndex) Color.Transparent else color))
                        }
                        Box(
                            Modifier
                                .size(if (index == 0 || index == variant.stops.lastIndex) 14.dp else 10.dp)
                                .background(MaterialTheme.colorScheme.surface, CircleShape)
                                .border(3.dp, color, CircleShape),
                        )
                    }
                    Column(Modifier.weight(1f)) {
                        Text(
                            stop.name,
                            fontWeight = if (stop.key == screen.focusStopKey || index == 0 || index == variant.stops.lastIndex) FontWeight.Bold else FontWeight.Normal,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Icon(Icons.Filled.Schedule, contentDescription = stringResource(R.string.timetable), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LineTimetableScreen(screen: Screen.LineTimetable, timetable: Timetable, navigator: Navigator, modifier: Modifier) {
    val route = remember(screen.routeKey, timetable) { timetable.lines.route(screen.routeKey) }
    val stop = remember(screen.stopKey, timetable) { timetable.search.stop(screen.stopKey) }
    var daySeconds by rememberSaveable { mutableStateOf<Long?>(null) }
    val now by rememberNow()
    val date: LocalDate = daySeconds?.let { serviceDateAt(Instant.ofEpochSecond(it)) } ?: serviceDateAt(now)
    val departures by produceState<List<ScheduledDeparture>?>(null, screen, timetable, date) {
        value = if (route == null || stop == null) emptyList()
        else withContext(Dispatchers.IO) { timetable.repository.routeDeparturesOn(route.id, stop.id, date) }
    }
    Column(modifier.fillMaxSize()) {
        BackTopBar(
            title = {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    route?.let { RouteBadge(it.style, large = true) }
                    TitleText(stop?.name.orEmpty())
                }
            },
            navigator = navigator,
        ) {
            if (stop != null) ActionIcon(Icons.Filled.DepartureBoard, stringResource(R.string.departures)) { navigator.push(Screen.StopBoard(stop.name)) }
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
            route == null || stop == null -> HintText(stringResource(R.string.line_not_in_timetable))
            list == null -> HintText(stringResource(R.string.loading_data))
            list.isEmpty() -> HintText(stringResource(R.string.no_departures_day))
            else -> {
                val byHour = remember(list) { list.byServiceHour() }
                val firstNextDayRow = byHour.firstOrNull { it.isNextDay }
                val nextTrip = list.firstOrNull { it.instant() >= now }
                LazyColumn(Modifier.fillMaxSize()) {
                    items(byHour, key = { it.serviceHour }) { row ->
                        if (row == firstNextDayRow) {
                            Text(
                                longDate(date.plusDays(1)),
                                style = MaterialTheme.typography.titleSmall,
                                modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 4.dp),
                            )
                        }
                        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)) {
                            Text(
                                "%02d".format(row.departures.first().instant().atZone(TRANSIT_ZONE).hour),
                                fontWeight = FontWeight.Bold,
                                style = MaterialTheme.typography.titleMedium,
                                modifier = Modifier.width(40.dp),
                            )
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                row.departures.forEach { departure ->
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
                                                navigator.push(Screen.Trip(departure.tripKey, departure.serviceDate, departure.sequence))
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
