package pl.busowi.app

import android.app.Application
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onRoot
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.annotation.SQLiteMode
import pl.busowi.app.data.AndroidSqlDatabase
import pl.busowi.app.data.DataState
import pl.busowi.app.data.Favourites
import pl.busowi.app.data.LiveFeed
import pl.busowi.app.data.OfflineMaps
import pl.busowi.app.data.Timetable
import pl.busowi.app.data.TimetableHolder
import pl.busowi.app.ui.AboutScreen
import pl.busowi.app.ui.BusowiTheme
import pl.busowi.app.ui.LineScreen
import pl.busowi.app.ui.LineTimetableScreen
import pl.busowi.app.ui.LinesScreen
import pl.busowi.app.ui.Navigator
import pl.busowi.app.ui.NearbyScreen
import pl.busowi.app.ui.PlannerScreen
import pl.busowi.app.ui.PlannerState
import pl.busowi.app.ui.Screen
import pl.busowi.app.ui.StopBoard
import pl.busowi.app.ui.StopFinder
import pl.busowi.app.ui.TripScreen
import pl.busowi.core.navigation.Screen
import pl.busowi.core.realtime.RealtimeClient
import java.io.File
import java.time.Instant

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@SQLiteMode(SQLiteMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi", application = Application::class)
class ScreenshotTest {
    @get:Rule
    val compose = createComposeRule()

    private val packagePath = System.getenv("BUSOWI_PACKAGE").orEmpty()
    private lateinit var timetable: Timetable
    private lateinit var favourites: Favourites
    private val liveFeed = LiveFeed(RealtimeClient())
    private val rynek = "Katowice Rynek"

    @Before
    fun open() {
        assumeTrue(packagePath.isNotEmpty() && File(packagePath).exists())
        val database = AndroidSqlDatabase.openReadOnly(File(packagePath))
        timetable = Timetable(database, database::close)
        favourites = Favourites(ApplicationProvider.getApplicationContext())
        if (rynek !in favourites.names.value) favourites.toggle(rynek)
        favourites.visited("Gliwice Centrum Przesiadkowe")
        compose.mainClock.autoAdvance = false
    }

    private fun shoot(name: String, dark: Boolean = false, waitFor: String? = null, act: () -> Unit = {}, content: @Composable () -> Unit) {
        compose.setContent {
            BusowiTheme(dark = dark) {
                Surface(Modifier.fillMaxSize()) { content() }
            }
        }
        compose.mainClock.advanceTimeBy(500)
        act()
        val deadline = System.currentTimeMillis() + 25_000
        while (System.currentTimeMillis() < deadline) {
            compose.mainClock.advanceTimeBy(500)
            Thread.sleep(150)
            val loading = compose.onAllNodesWithText("Opening timetable…", substring = true).fetchSemanticsNodes().isNotEmpty()
            val ready = waitFor == null || compose.onAllNodesWithText(waitFor, substring = true).fetchSemanticsNodes().isNotEmpty()
            if (!loading && ready) break
        }
        compose.mainClock.advanceTimeBy(1_000)
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/$name.png")
    }

    @Test
    fun stopFinder() = shoot("01-stops") { StopFinder(timetable, favourites, Navigator(emptyList()), Modifier) }

    @Test
    fun stopBoard() = shoot("02-board") { StopBoard(rynek, timetable, liveFeed, favourites, Navigator(emptyList()), Modifier) }

    @Test
    fun stopBoardDark() = shoot("03-board-dark", dark = true) {
        StopBoard(rynek, timetable, liveFeed, favourites, Navigator(emptyList()), Modifier)
    }

    @Test
    fun trip() {
        val group = timetable.search.group(rynek)!!
        val departure = timetable.repository.departures(group.stopIds, Instant.now()).first()
        shoot("04-trip") {
            TripScreen(Screen.Trip(departure.tripKey, departure.serviceDate, departure.sequence), timetable, liveFeed, Navigator(emptyList()), Modifier)
        }
    }

    @Test
    fun lines() = shoot("05-lines") { LinesScreen(timetable, Navigator(emptyList()), Modifier) }

    @Test
    fun line() {
        val route = timetable.lines.search("6").first()
        shoot("06-line") { LineScreen(Screen.Line(route.key), timetable, Navigator(emptyList()), Modifier) }
    }

    @Test
    fun lineTimetable() {
        val route = timetable.lines.search("6").first()
        val stop = timetable.repository.routeVariants(route.id).first().stops[3]
        shoot("07-timetable") { LineTimetableScreen(Screen.LineTimetable(route.key, stop.key), timetable, Navigator(emptyList()), Modifier) }
    }

    @Test
    fun planner() {
        val state = PlannerState().apply {
            originName = "Gliwice Centrum Przesiadkowe"
            targetName = "Sosnowiec Dworzec PKP"
            journeys = timetable.planner.plan(
                timetable.search.group(originName!!)!!.stopIds,
                timetable.search.group(targetName!!)!!.stopIds,
                Instant.now(),
            )
        }
        shoot("08-planner") { PlannerScreen(timetable, liveFeed, state, Navigator(emptyList()), Modifier) }
    }

    @Test
    fun nearby() = shoot("09-nearby") { NearbyScreen(timetable, Navigator(emptyList()), Modifier) }

    @Test
    fun about() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val scope = CoroutineScope(SupervisorJob())
        shoot("10-about") {
            AboutScreen(DataState.Ready(timetable), TimetableHolder(context, scope), OfflineMaps(context, scope), favourites, Modifier)
        }
    }

    @Test
    fun search() = shoot("11-search", act = { compose.onNode(hasSetTextAction()).performTextInput("katow") }) {
        StopFinder(timetable, favourites, Navigator(emptyList()), Modifier)
    }

    @Test
    fun linesSearch() = shoot("12-lines-search", act = { compose.onNode(hasSetTextAction()).performTextInput("7") }) {
        LinesScreen(timetable, Navigator(emptyList()), Modifier)
    }
}
