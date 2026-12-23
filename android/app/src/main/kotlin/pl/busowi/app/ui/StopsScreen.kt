package pl.busowi.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.NearMe
import androidx.compose.material.icons.filled.Navigation
import androidx.compose.material.icons.filled.Place
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material.icons.filled.Widgets
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import android.widget.Toast
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import pl.busowi.app.R
import pl.busowi.app.data.Favourites
import pl.busowi.app.data.LiveFeed
import pl.busowi.app.data.Timetable
import pl.busowi.app.widget.refreshDepartureWidgets
import pl.busowi.core.data.DepartureWindow
import pl.busowi.core.data.RouteStyle
import pl.busowi.core.data.StopGroup
import pl.busowi.core.navigation.Screen
import pl.busowi.core.realtime.LiveBoard
import pl.busowi.core.realtime.LiveDeparture
import pl.busowi.core.realtime.LiveStatus
import pl.busowi.core.search.naturalRouteOrder
import java.time.Duration
import java.time.Instant

private val BOARD_WINDOW: Duration = Duration.ofHours(3)
private val BOARD_GRACE: Duration = Duration.ofMinutes(15)
private const val EARLIER_STEP_MINUTES = 60

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun StopFinder(timetable: Timetable, favourites: Favourites, navigator: Navigator, modifier: Modifier) {
    var query by rememberSaveable { mutableStateOf("") }
    val favouriteNames by favourites.names.collectAsStateWithLifecycle()
    val recentNames by favourites.recent.collectAsStateWithLifecycle()
    val stops = remember(query, timetable) { timetable.search.search(query) }
    val lines = remember(query, timetable) { timetable.lines.search(query, limit = 24) }
    Column(modifier.fillMaxSize()) {
        SearchField(query, { query = it }, stringResource(R.string.search_hint))
        LazyColumn(Modifier.fillMaxSize()) {
            if (query.isBlank()) {
                item {
                    ElevatedCard(
                        onClick = { navigator.push(Screen.Nearby) },
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                    ) {
                        Row(
                            modifier = Modifier.padding(16.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(16.dp),
                        ) {
                            IconBubble(Icons.Filled.NearMe)
                            Column(Modifier.weight(1f)) {
                                Text(stringResource(R.string.nearby_stops), style = MaterialTheme.typography.titleMedium)
                                Text(
                                    stringResource(R.string.nearby_hint),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Icon(Icons.Filled.ChevronRight, contentDescription = null)
                        }
                    }
                }
                item { SectionTitle(stringResource(R.string.favourites)) }
                val groups = favouriteNames.mapNotNull(timetable.search::group)
                if (groups.isEmpty()) item { HintText(stringResource(R.string.no_favourites)) }
                items(groups, key = { "fav-" + it.name }) { StopRow(it, timetable, navigator, icon = Icons.Filled.Star) }
                val recent = recentNames.filter { it !in favouriteNames }.mapNotNull(timetable.search::group)
                if (recent.isNotEmpty()) {
                    item { SectionTitle(stringResource(R.string.recent)) }
                    items(recent, key = { "recent-" + it.name }) { StopRow(it, timetable, navigator, icon = Icons.Filled.History) }
                }
            } else {
                if (lines.isNotEmpty()) {
                    item { SectionTitle(stringResource(R.string.lines)) }
                    item {
                        FlowRow(
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            lines.forEach { route ->
                                RouteBadge(route.style, Modifier.clickable { navigator.push(Screen.Line(route.key)) }, large = true)
                            }
                        }
                    }
                    item { SectionTitle(stringResource(R.string.stops)) }
                }
                if (stops.isEmpty()) item { HintText(stringResource(R.string.no_results)) }
                items(stops, key = { it.name }) { StopRow(it, timetable, navigator) }
            }
        }
    }
}

@Composable
fun IconBubble(icon: ImageVector, size: androidx.compose.ui.unit.Dp = 40.dp) {
    Box(
        modifier = Modifier.size(size).background(MaterialTheme.colorScheme.primaryContainer, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.onPrimaryContainer, modifier = Modifier.size(size * 0.55f))
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LineBadges(lines: List<RouteStyle>, max: Int = 10) {
    if (lines.isEmpty()) return
    FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        lines.take(max).forEach { route ->
            Text(
                route.shortName,
                color = routeTextColor(route),
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier
                    .background(routeColor(route), MaterialTheme.shapes.small)
                    .padding(horizontal = 6.dp, vertical = 1.dp),
            )
        }
        if (lines.size > max) {
            Text("+${lines.size - max}", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
fun StopRow(
    group: StopGroup,
    timetable: Timetable,
    navigator: Navigator,
    trailing: String? = null,
    icon: ImageVector = Icons.Filled.Place,
) {
    val lines by produceState(emptyList<RouteStyle>(), group, timetable) {
        value = withContext(Dispatchers.IO) { timetable.stopLines.linesAt(group.stopIds) }
    }
    ListItem(
        leadingContent = { IconBubble(icon) },
        headlineContent = { Text(group.name, fontWeight = FontWeight.Medium) },
        supportingContent = { Column(Modifier.padding(top = 4.dp)) { LineBadges(lines) } },
        trailingContent = if (trailing != null) {
            { Text(trailing, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        } else null,
        modifier = Modifier.clickable { navigator.push(Screen.StopBoard(group.name)) },
    )
    HorizontalDivider(Modifier.padding(start = 72.dp), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
}

@Composable
fun SectionTitle(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 4.dp),
    )
}

@Composable
fun HintText(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(16.dp),
    )
}

@Composable
fun StopBoard(
    name: String,
    timetable: Timetable,
    liveFeed: LiveFeed,
    favourites: Favourites,
    navigator: Navigator,
    modifier: Modifier,
) {
    val group = remember(name, timetable) { timetable.search.group(name) }
    if (group == null) {
        Column(modifier) {
            BackTopBar({ TitleText(name) }, navigator)
            HintText(stringResource(R.string.no_results))
        }
        return
    }
    LaunchedEffect(group.name) { favourites.visited(group.name) }
    KeepLiveDataFresh(liveFeed)
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val liveState by liveFeed.state.collectAsStateWithLifecycle()
    val now by rememberNow()
    val favouriteNames by favourites.names.collectAsStateWithLifecycle()
    var anchorSeconds by rememberSaveable { mutableStateOf<Long?>(null) }
    var earlierMinutes by rememberSaveable { mutableIntStateOf(0) }
    var extraWindows by rememberSaveable { mutableIntStateOf(0) }
    var routeFilter by rememberSaveable { mutableStateOf<String?>(null) }
    val anchor = anchorSeconds?.let(Instant::ofEpochSecond)
    val minute = if (anchor == null) now.epochSecond / 60 else 0L
    val scheduled by produceState<DepartureWindow?>(null, group, timetable, anchorSeconds, earlierMinutes, extraWindows, minute) {
        val base = anchor ?: Instant.now()
        val start = base.minus(if (anchor == null) BOARD_GRACE else Duration.ZERO).minusSeconds(earlierMinutes * 60L)
        val end = base.plus(BOARD_WINDOW.multipliedBy(extraWindows + 1L))
        value = withContext(Dispatchers.IO) { timetable.repository.departureWindow(group.stopIds, start, base, end) }
    }
    val keepPast = earlierMinutes > 0 || anchor != null
    val board = remember(scheduled, liveState, now, keepPast) {
        scheduled?.let { LiveBoard.build(it.departures, liveState.usableSnapshot(now), now, keepPast) }
    }
    val routes = remember(board) {
        board.orEmpty().map { it.departure.route }.distinctBy { it.shortName }.sortedWith(naturalRouteOrder)
    }
    val visible = board?.filter { routeFilter == null || it.departure.route.shortName == routeFilter }
    val codes = remember(group) { group.stops.associate { it.id to it.code } }
    val isFavourite = group.name in favouriteNames
    val widgetMessage = stringResource(R.string.widget_set_done, group.name)
    Column(modifier.fillMaxSize()) {
        BackTopBar({ TitleText(group.name) }, navigator) {
            ActionIcon(Icons.Filled.Map, stringResource(R.string.show_on_map)) { navigator.push(Screen.StopMap(group.name)) }
            ActionIcon(
                if (isFavourite) Icons.Filled.Star else Icons.Filled.StarBorder,
                stringResource(if (isFavourite) R.string.remove_favourite else R.string.add_favourite),
                tint = if (isFavourite) MaterialTheme.colorScheme.primary else null,
            ) { favourites.toggle(group.name) }
            Box {
                var menuOpen by remember { mutableStateOf(false) }
                ActionIcon(Icons.Filled.MoreVert, stringResource(R.string.more_actions)) { menuOpen = true }
                DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.widget_set)) },
                        leadingIcon = { Icon(Icons.Filled.Widgets, null) },
                        onClick = {
                            menuOpen = false
                            favourites.setWidgetStop(group.name)
                            scope.launch { refreshDepartureWidgets(context) }
                            Toast.makeText(context, widgetMessage, Toast.LENGTH_SHORT).show()
                        },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.open_in_maps)) },
                        leadingIcon = { Icon(Icons.Filled.Navigation, null) },
                        onClick = {
                            menuOpen = false
                            openInMaps(context, group.stops.first())
                        },
                    )
                }
            }
        }
        LiveBanner(liveState, now)
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            DateTimeChip(anchor) { chosen ->
                anchorSeconds = chosen?.epochSecond
                earlierMinutes = 0
                extraWindows = 0
            }
            if (routes.size > 1) {
                FilterChip(selected = routeFilter == null, onClick = { routeFilter = null }, label = { Text(stringResource(R.string.all_lines)) })
                routes.forEach { route ->
                    FilterChip(
                        selected = routeFilter == route.shortName,
                        onClick = { routeFilter = if (routeFilter == route.shortName) null else route.shortName },
                        label = { Text(route.shortName, fontWeight = FontWeight.Bold) },
                        leadingIcon = { RouteIcon(route, 16.dp) },
                    )
                }
            }
        }
        LazyColumn(Modifier.fillMaxSize()) {
            item {
                if (scheduled?.earlierOmitted == true) HintText(stringResource(R.string.earlier_omitted))
                else TextButton(
                    onClick = { earlierMinutes += EARLIER_STEP_MINUTES },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(Icons.Filled.KeyboardArrowUp, contentDescription = null)
                    Text(stringResource(R.string.earlier))
                }
            }
            when {
                visible == null -> item { HintText(stringResource(R.string.loading_data)) }
                visible.isEmpty() -> item { HintText(stringResource(R.string.no_departures_range)) }
                else -> items(visible, key = { it.departure.listKey }) { departure ->
                    DepartureRow(
                        departure = departure,
                        platform = codes[departure.departure.stopId].orEmpty(),
                        now = now,
                        countdown = anchor == null,
                        past = !LiveBoard.isUpcoming(departure, now),
                    ) {
                        navigator.push(Screen.Trip(departure.departure.tripKey, departure.departure.serviceDate, departure.departure.sequence))
                    }
                    HorizontalDivider(Modifier.padding(start = 76.dp), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                }
            }
            item {
                if (scheduled?.laterOmitted == true) HintText(stringResource(R.string.later_omitted))
                else TextButton(
                    onClick = { extraWindows += 1 },
                    modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
                ) {
                    Icon(Icons.Filled.KeyboardArrowDown, contentDescription = null)
                    Text(stringResource(R.string.later))
                }
            }
        }
    }
}

@Composable
private fun DepartureRow(
    departure: LiveDeparture,
    platform: String,
    now: Instant,
    countdown: Boolean,
    past: Boolean,
    onClick: () -> Unit,
) {
    val canceled = departure.status == LiveStatus.Canceled
    val live = departure.status is LiveStatus.Live
    ListItem(
        colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = Modifier.clickable(onClick = onClick).alpha(if (past) 0.5f else 1f),
        leadingContent = { RouteBadge(departure.departure.route, large = true) },
        headlineContent = {
            Text(
                departure.departure.headsign,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textDecoration = if (canceled) TextDecoration.LineThrough else null,
            )
        },
        supportingContent = {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                platformLabel(platform)?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                if (past && !live) {
                    Text(stringResource(R.string.departed), style = MaterialTheme.typography.labelMedium)
                } else {
                    StatusLabel(departure.status)
                }
            }
        },
        trailingContent = {
            Column(horizontalAlignment = Alignment.End, modifier = Modifier.widthIn(min = 56.dp)) {
                val minutes = minutesUntil(departure.expected, now)
                val big = when {
                    past -> clock(departure.expected)
                    countdown && minutes <= 0 -> stringResource(R.string.now_departing)
                    countdown && minutes < 60 -> stringResource(R.string.minutes_short, minutes)
                    else -> clock(departure.expected)
                }
                Text(
                    big,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = if (live && !past) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                    textDecoration = if (canceled) TextDecoration.LineThrough else null,
                )
                val scheduledClock = clock(departure.scheduled)
                if (big != scheduledClock) {
                    Text(
                        scheduledClock,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textDecoration = if (live && departure.expected != departure.scheduled) TextDecoration.LineThrough else null,
                    )
                }
            }
        },
    )
}
