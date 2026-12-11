package pl.busowi.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import pl.busowi.app.R
import pl.busowi.app.data.DataState
import pl.busowi.app.data.Favourites
import pl.busowi.app.data.LiveFeed
import pl.busowi.app.data.TimetableHolder

private enum class Tab(val label: Int, val glyph: String) {
    STOPS(R.string.tab_stops, "🚏"),
    LINES(R.string.tab_lines, "🚌"),
    PLANNER(R.string.tab_planner, "🧭"),
    ABOUT(R.string.tab_about, "ℹ"),
}

@Composable
fun BusowiApp(holder: TimetableHolder, liveFeed: LiveFeed, favourites: Favourites) {
    val state by holder.state.collectAsStateWithLifecycle()
    when (val current = state) {
        is DataState.Ready -> MainTabs(current, holder, liveFeed, favourites)
        DataState.Loading -> CenteredMessage(stringResource(R.string.loading_data), progress = true)
        DataState.Downloading -> CenteredMessage(stringResource(R.string.downloading_data), progress = true)
        is DataState.Failed -> CenteredMessage(
            stringResource(R.string.data_failed, current.message),
            action = stringResource(R.string.retry) to holder::refreshNow,
        )
    }
}

@Composable
private fun MainTabs(state: DataState.Ready, holder: TimetableHolder, liveFeed: LiveFeed, favourites: Favourites) {
    var tab by rememberSaveable { mutableStateOf(Tab.STOPS) }
    val navigator = rememberNavigator()
    val planner = remember { PlannerState() }
    val stateHolder = rememberSaveableStateHolder()
    val timetable = state.timetable
    val top = navigator.top
    if (top != null) BackHandler { navigator.pop() }
    Scaffold(
        bottomBar = {
            NavigationBar {
                Tab.entries.forEach { entry ->
                    NavigationBarItem(
                        selected = tab == entry && top == null,
                        onClick = {
                            tab = entry
                            navigator.clear()
                        },
                        icon = { Text(entry.glyph) },
                        label = { Text(stringResource(entry.label)) },
                    )
                }
            }
        },
    ) { padding ->
        val modifier = Modifier.padding(padding)
        val screenKey = top?.let { "${navigator.stack.size}:${it.encode()}" } ?: "tab:${tab.name}"
        stateHolder.SaveableStateProvider(screenKey) {
            key(screenKey) {
                when (top) {
                    null -> when (tab) {
                        Tab.STOPS -> StopFinder(timetable, favourites, navigator, modifier)
                        Tab.LINES -> LinesScreen(timetable, navigator, modifier)
                        Tab.PLANNER -> PlannerScreen(timetable, liveFeed, planner, navigator, modifier)
                        Tab.ABOUT -> AboutScreen(state, holder, modifier)
                    }
                    is Screen.StopBoard -> StopBoard(top.name, timetable, liveFeed, favourites, navigator, modifier)
                    is Screen.Trip -> TripScreen(top, timetable, liveFeed, navigator, modifier)
                    is Screen.Line -> LineScreen(top, timetable, navigator, modifier)
                    is Screen.LineTimetable -> LineTimetableScreen(top, timetable, navigator, modifier)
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
        if (progress) CircularProgressIndicator()
        Text(message)
        action?.let { (label, onClick) -> Button(onClick = onClick) { Text(label) } }
    }
}
