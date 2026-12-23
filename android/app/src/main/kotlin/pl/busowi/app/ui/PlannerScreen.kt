package pl.busowi.app.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.DirectionsWalk
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Flag
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material.icons.filled.TripOrigin
import androidx.compose.material3.Button
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import pl.busowi.app.R
import pl.busowi.app.data.LiveFeed
import pl.busowi.app.data.Timetable
import pl.busowi.core.navigation.Screen
import pl.busowi.core.realtime.DelayResolver
import pl.busowi.core.realtime.LiveStatus
import pl.busowi.core.realtime.RealtimeSnapshot
import pl.busowi.core.routing.Journey
import pl.busowi.core.routing.RideLeg
import pl.busowi.core.routing.WalkLeg
import pl.busowi.core.routing.duration
import java.time.Duration
import java.time.Instant

class PlannerState {
    var originName by mutableStateOf<String?>(null)
    var targetName by mutableStateOf<String?>(null)
    var departAt by mutableStateOf<Instant?>(null)
    var arriveBy by mutableStateOf(false)
    var journeys by mutableStateOf<List<Journey>?>(null)
    var planning by mutableStateOf(false)

    fun swap() {
        val origin = originName
        originName = targetName
        targetName = origin
        journeys = null
    }
}

private const val SEARCH_ALTERNATIVES = 4
private val EARLIER_LOOKBACK: Duration = Duration.ofMinutes(90)

@Composable
fun PlannerScreen(timetable: Timetable, liveFeed: LiveFeed, state: PlannerState, navigator: Navigator, modifier: Modifier) {
    KeepLiveDataFresh(liveFeed)
    val liveState by liveFeed.state.collectAsStateWithLifecycle()
    val now by rememberNow()
    val scope = rememberCoroutineScope()
    val snapshot = liveState.usableSnapshot(now)
    val origin = state.originName?.let(timetable.search::group)
    val target = state.targetName?.let(timetable.search::group)

    fun search(merge: (List<Journey>, List<Journey>) -> List<Journey>, find: () -> List<Journey>) {
        if (origin == null || target == null || state.planning) return
        state.planning = true
        scope.launch {
            val found = withContext(Dispatchers.Default) { runCatching(find).getOrDefault(emptyList()) }
            state.journeys = merge(state.journeys.orEmpty(), found)
            state.planning = false
        }
    }

    fun departingFrom(from: Instant) = timetable.planner.plan(origin!!.stopIds, target!!.stopIds, from, SEARCH_ALTERNATIVES)

    LazyColumn(modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
        item {
            ElevatedCard(Modifier.fillMaxWidth().padding(16.dp)) {
                Row(Modifier.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        StopPicker(stringResource(R.string.from), Icons.Filled.TripOrigin, state.originName, timetable) {
                            state.originName = it
                            state.journeys = null
                        }
                        StopPicker(stringResource(R.string.to), Icons.Filled.Flag, state.targetName, timetable) {
                            state.targetName = it
                            state.journeys = null
                        }
                    }
                    ActionIcon(Icons.Filled.SwapVert, stringResource(R.string.swap)) { state.swap() }
                }
                Row(
                    modifier = Modifier.padding(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    FilterChip(
                        selected = !state.arriveBy,
                        onClick = { state.arriveBy = false; state.journeys = null },
                        label = { Text(stringResource(R.string.depart_mode)) },
                    )
                    FilterChip(
                        selected = state.arriveBy,
                        onClick = { state.arriveBy = true; state.journeys = null },
                        label = { Text(stringResource(R.string.arrive_by)) },
                    )
                }
                Row(
                    modifier = Modifier.padding(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    DateTimeChip(state.departAt) { state.departAt = it; state.journeys = null }
                }
                Button(
                    enabled = !state.planning && origin != null && target != null && origin.name != target.name,
                    onClick = {
                        val time = state.departAt ?: Instant.now()
                        search({ _, found -> found }) {
                            if (state.arriveBy) timetable.planner.planArrivingBy(origin!!.stopIds, target!!.stopIds, time, SEARCH_ALTERNATIVES)
                            else departingFrom(time)
                        }
                    },
                    modifier = Modifier.fillMaxWidth().padding(16.dp),
                ) { Text(stringResource(if (state.planning) R.string.planning else R.string.plan)) }
            }
            LiveBanner(liveState, now)
        }
        val results = state.journeys
        if (results != null && results.isEmpty()) item { HintText(stringResource(R.string.no_journeys)) }
        if (!results.isNullOrEmpty()) {
            item {
                TextButton(
                    enabled = !state.planning,
                    onClick = {
                        val first = results.first().departure
                        search({ existing, found -> mergeJourneys(found.filter { it.departure < first }.takeLast(3), existing) }) {
                            departingFrom(first.minus(EARLIER_LOOKBACK))
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(Icons.Filled.KeyboardArrowUp, contentDescription = null)
                    Text(stringResource(R.string.earlier_journeys))
                }
            }
        }
        items(results.orEmpty()) { journey ->
            JourneyCard(journey, snapshot, now) { leg ->
                navigator.push(Screen.Trip(leg.tripKey, leg.serviceDate, leg.boardingSequence))
            }
        }
        if (!results.isNullOrEmpty()) {
            item {
                TextButton(
                    enabled = !state.planning,
                    onClick = {
                        val last = results.last().departure
                        search({ existing, found -> mergeJourneys(existing, found.filter { it.departure > last }) }) {
                            departingFrom(last.plusSeconds(60))
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(Icons.Filled.KeyboardArrowDown, contentDescription = null)
                    Text(stringResource(R.string.later_journeys))
                }
            }
        }
    }
}

private fun mergeJourneys(first: List<Journey>, second: List<Journey>): List<Journey> =
    (first + second).distinctBy { it.legs }.sortedBy { it.departure }

@Composable
private fun StopPicker(label: String, icon: ImageVector, selected: String?, timetable: Timetable, onSelected: (String) -> Unit) {
    var query by rememberSaveable(selected) { mutableStateOf(selected.orEmpty()) }
    val suggestions = remember(query, selected) {
        if (query == selected) emptyList() else timetable.search.search(query, limit = 10)
    }
    Column(Modifier.padding(start = 16.dp, top = 4.dp, bottom = 4.dp)) {
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            label = { Text(label) },
            leadingIcon = { Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
            singleLine = true,
            shape = MaterialTheme.shapes.medium,
            modifier = Modifier.fillMaxWidth(),
        )
        suggestions.forEach { group ->
            ListItem(
                headlineContent = { Text(group.name) },
                modifier = Modifier.clickable {
                    query = group.name
                    onSelected(group.name)
                },
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun JourneyCard(journey: Journey, snapshot: RealtimeSnapshot?, now: Instant, onOpenRide: (RideLeg) -> Unit) {
    ElevatedCard(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    "${clock(journey.departure)} – ${clock(journey.arrival)}",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f),
                )
                Surface(color = MaterialTheme.colorScheme.secondaryContainer, shape = MaterialTheme.shapes.small) {
                    Text(
                        stringResource(R.string.duration_minutes, journey.duration().toMinutes().toInt()),
                        style = MaterialTheme.typography.labelLarge,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                    )
                }
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                journey.legs.forEachIndexed { index, leg ->
                    if (index > 0) Icon(Icons.Filled.ChevronRight, contentDescription = null, modifier = Modifier.size(20.dp).align(Alignment.CenterVertically))
                    when (leg) {
                        is RideLeg -> RouteBadge(leg.route)
                        is WalkLeg -> Icon(
                            Icons.AutoMirrored.Filled.DirectionsWalk,
                            contentDescription = null,
                            modifier = Modifier.size(22.dp).align(Alignment.CenterVertically),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            val changes = (journey.rides.size - 1).coerceAtLeast(0)
            val startsIn = minutesUntil(journey.departure, now)
            Text(
                listOfNotNull(
                    if (changes == 0) stringResource(R.string.direct) else pluralStringResource(R.plurals.changes, changes, changes),
                    if (startsIn in 0..90) stringResource(R.string.leaves_in, startsIn) else null,
                ).joinToString(" · "),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
            journey.legs.forEach { leg ->
                when (leg) {
                    is RideLeg -> RideLegRow(leg, snapshot) { onOpenRide(leg) }
                    is WalkLeg -> Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.padding(start = 12.dp),
                    ) {
                        Icon(Icons.AutoMirrored.Filled.DirectionsWalk, contentDescription = null, modifier = Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(
                            stringResource(R.string.walk_to, leg.to.name, Duration.between(leg.departure, leg.arrival).toMinutes().toInt().coerceAtLeast(1)),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun RideLegRow(leg: RideLeg, snapshot: RealtimeSnapshot?, onClick: () -> Unit) {
    val status = if (snapshot == null) LiveStatus.Scheduled
    else DelayResolver.statusAt(leg.realtimeTripId?.let { snapshot.trips[it] }, leg.boardingSequence)
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 4.dp),
    ) {
        RouteBadge(leg.route)
        Column(Modifier.weight(1f)) {
            Text("${clock(leg.departure)}  ${leg.from.name}", fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                listOfNotNull("→ ${leg.headsign}", platformLabel(leg.from.code)).joinToString(" · "),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text("${clock(leg.arrival)}  ${leg.to.name}", style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Column(horizontalAlignment = Alignment.End) {
            if (status != LiveStatus.Scheduled && status != LiveStatus.Departed) StatusLabel(status)
            Icon(Icons.Filled.ChevronRight, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
