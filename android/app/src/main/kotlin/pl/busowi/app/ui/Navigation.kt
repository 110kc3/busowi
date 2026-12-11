package pl.busowi.app.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import java.time.LocalDate

sealed interface Screen {
    fun encode(): String

    data class StopBoard(val name: String) : Screen {
        override fun encode() = "stop|$name"
    }

    data class Trip(val tripId: Int, val serviceDate: LocalDate, val highlightSequence: Int?) : Screen {
        override fun encode() = "trip|$tripId|${serviceDate.toEpochDay()}|${highlightSequence ?: -1}"
    }

    data class Line(val routeId: Int, val focusStopId: Int? = null) : Screen {
        override fun encode() = "line|$routeId|${focusStopId ?: -1}"
    }

    data class LineTimetable(val routeId: Int, val stopId: Int) : Screen {
        override fun encode() = "timetable|$routeId|$stopId"
    }

    data class TripMap(val tripId: Int, val serviceDate: LocalDate) : Screen {
        override fun encode() = "tripmap|$tripId|${serviceDate.toEpochDay()}"
    }

    data class StopMap(val name: String) : Screen {
        override fun encode() = "stopmap|$name"
    }

    data object Nearby : Screen {
        override fun encode() = "nearby"
    }

    companion object {
        fun decode(value: String): Screen? = runCatching {
            val parts = value.split('|')
            when (parts[0]) {
                "stop" -> StopBoard(value.substringAfter('|'))
                "trip" -> Trip(parts[1].toInt(), LocalDate.ofEpochDay(parts[2].toLong()), parts[3].toInt().takeIf { it >= 0 })
                "line" -> Line(parts[1].toInt(), parts[2].toInt().takeIf { it >= 0 })
                "timetable" -> LineTimetable(parts[1].toInt(), parts[2].toInt())
                "nearby" -> Nearby
                "tripmap" -> TripMap(parts[1].toInt(), LocalDate.ofEpochDay(parts[2].toLong()))
                "stopmap" -> StopMap(value.substringAfter('|'))
                else -> null
            }
        }.getOrNull()
    }
}

class Navigator(initial: List<Screen>) {
    val stack = mutableStateListOf<Screen>().apply { addAll(initial) }

    val top: Screen? get() = stack.lastOrNull()

    fun push(screen: Screen) {
        if (stack.lastOrNull() != screen) stack.add(screen)
    }

    fun pop() {
        if (stack.isNotEmpty()) stack.removeAt(stack.lastIndex)
    }

    fun clear() = stack.clear()

    companion object {
        val saver: Saver<Navigator, List<String>> = Saver(
            save = { navigator -> navigator.stack.map { it.encode() } },
            restore = { saved -> Navigator(saved.mapNotNull(Screen::decode)) },
        )
    }
}

@Composable
fun rememberNavigator(): Navigator = rememberSaveable(saver = Navigator.saver) { Navigator(emptyList()) }
