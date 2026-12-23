package pl.busowi.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.AltRoute
import androidx.compose.material.icons.automirrored.outlined.AltRoute
import androidx.compose.material.icons.filled.DirectionsBus
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.Place
import androidx.compose.material.icons.outlined.DirectionsBus
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Map
import androidx.compose.material.icons.outlined.Place
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import pl.busowi.app.BusowiApplication
import pl.busowi.app.R
import pl.busowi.app.data.DataState
import pl.busowi.core.navigation.Screen

enum class Tab(val label: Int, val selectedIcon: ImageVector, val icon: ImageVector) {
    STOPS(R.string.tab_stops, Icons.Filled.Place, Icons.Outlined.Place),
    LINES(R.string.tab_lines, Icons.Filled.DirectionsBus, Icons.Outlined.DirectionsBus),
    MAP(R.string.tab_map, Icons.Filled.Map, Icons.Outlined.Map),
    PLANNER(R.string.tab_planner, Icons.AutoMirrored.Filled.AltRoute, Icons.AutoMirrored.Outlined.AltRoute),
    ABOUT(R.string.tab_about, Icons.Filled.Info, Icons.Outlined.Info),
}

@Composable
fun BusowiApp(app: BusowiApplication, initialStop: StopRequest? = null) {
    val state by app.timetable.state.collectAsStateWithLifecycle()
    when (val current = state) {
        is DataState.Ready -> MainTabs(current, app, initialStop)
        DataState.Loading -> CenteredMessage(stringResource(R.string.loading_data), progress = true)
        DataState.Downloading -> CenteredMessage(stringResource(R.string.downloading_data), progress = true)
        is DataState.Failed -> CenteredMessage(
            stringResource(R.string.data_failed, current.message),
            action = stringResource(R.string.retry) to app.timetable::refreshNow,
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MainTabs(state: DataState.Ready, app: BusowiApplication, initialStop: StopRequest?) {
    var tab by rememberSaveable { mutableStateOf(Tab.STOPS) }
    val navigator = rememberNavigator()
    val planner = remember { PlannerState() }
    val stateHolder = rememberSaveableStateHolder()
    val timetable = state.timetable
    val top = navigator.top
    LaunchedEffect(initialStop) {
        if (initialStop != null) {
            tab = Tab.STOPS
            navigator.clear()
            navigator.push(Screen.StopBoard(initialStop.name))
        }
    }
    if (top != null) BackHandler { navigator.pop() }
    val fullBleed = (top == null && tab == Tab.MAP) || top is Screen.TripMap || top is Screen.StopMap
    Scaffold(
        contentWindowInsets = if (fullBleed) WindowInsets(0, 0, 0, 0) else androidx.compose.material3.ScaffoldDefaults.contentWindowInsets,
        bottomBar = {
            NavigationBar {
                Tab.entries.forEach { entry ->
                    val selected = tab == entry && top == null
                    NavigationBarItem(
                        selected = selected,
                        onClick = {
                            tab = entry
                            navigator.clear()
                        },
                        icon = { Icon(if (selected) entry.selectedIcon else entry.icon, contentDescription = null) },
                        label = { Text(stringResource(entry.label), maxLines = 1) },
                    )
                }
            }
        },
    ) { padding ->
        val modifier = Modifier.padding(if (fullBleed) PaddingValues(bottom = padding.calculateBottomPadding()) else padding)
            .consumeWindowInsets(padding)
        val screenKey = top?.let { "${navigator.stack.size}:${it.encode()}" } ?: "tab:${tab.name}"
        stateHolder.SaveableStateProvider(screenKey) {
            key(screenKey) {
                when (top) {
                    null -> when (tab) {
                        Tab.STOPS -> StopFinder(timetable, app.favourites, navigator, modifier)
                        Tab.LINES -> LinesScreen(timetable, navigator, modifier)
                        Tab.MAP -> MapScreen(timetable, app.vehicleFeed, app.offlineMaps, navigator, modifier)
                        Tab.PLANNER -> PlannerScreen(timetable, app.liveFeed, planner, navigator, modifier)
                        Tab.ABOUT -> AboutScreen(state, app.timetable, app.offlineMaps, app.favourites, modifier)
                    }
                    is Screen.StopBoard -> StopBoard(top.name, timetable, app.liveFeed, app.favourites, navigator, modifier)
                    is Screen.Trip -> TripScreen(top, timetable, app.liveFeed, navigator, modifier)
                    is Screen.Line -> LineScreen(top, timetable, navigator, modifier)
                    is Screen.LineTimetable -> LineTimetableScreen(top, timetable, navigator, modifier)
                    is Screen.TripMap, is Screen.StopMap ->
                        MapScreen(timetable, app.vehicleFeed, app.offlineMaps, navigator, modifier, focus = top)
                    Screen.Nearby -> NearbyScreen(timetable, navigator, modifier)
                }
            }
        }
    }
}

@Composable
private fun CenteredMessage(message: String, progress: Boolean = false, action: Pair<String, () -> Unit>? = null) {
    Column(
        modifier = Modifier.fillMaxSize().padding(32.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(Icons.Filled.DirectionsBus, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
        if (progress) CircularProgressIndicator()
        Text(message, textAlign = TextAlign.Center)
        action?.let { (label, onClick) -> Button(onClick = onClick) { Text(label) } }
    }
}
