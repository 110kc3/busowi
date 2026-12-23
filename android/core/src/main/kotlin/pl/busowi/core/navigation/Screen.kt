package pl.busowi.core.navigation

import pl.busowi.core.data.TripKey
import java.net.URLDecoder
import java.net.URLEncoder
import java.time.LocalDate

private const val CHARSET = "UTF-8"

sealed interface Screen {
    fun encode(): String

    data class StopBoard(val name: String) : Screen {
        override fun encode() = "stop|$name"
    }

    data class Trip(val trip: TripKey, val serviceDate: LocalDate, val highlightSequence: Int?) : Screen {
        override fun encode() = join("trip-key", serviceDate.toEpochDay(), highlightSequence ?: "", *fieldsOf(trip))
    }

    data class Line(val routeKey: String, val focusStopKey: String? = null) : Screen {
        override fun encode() = join("line-key", routeKey, focusStopKey ?: "")
    }

    data class LineTimetable(val routeKey: String, val stopKey: String) : Screen {
        override fun encode() = join("timetable-key", routeKey, stopKey)
    }

    data class TripMap(val trip: TripKey, val serviceDate: LocalDate) : Screen {
        override fun encode() = join("tripmap-key", serviceDate.toEpochDay(), *fieldsOf(trip))
    }

    data class StopMap(val name: String) : Screen {
        override fun encode() = "stopmap|$name"
    }

    data object Nearby : Screen {
        override fun encode() = "nearby"
    }

    companion object {
        fun decode(value: String): Screen? = runCatching {
            val fields = value.split('|')
            when (fields[0]) {
                "stop" -> StopBoard(value.substringAfter('|'))
                "stopmap" -> StopMap(value.substringAfter('|'))
                "nearby" -> Nearby
                "trip-key" -> decoded(fields).let { Trip(tripKeyFrom(it, 3), dateFrom(it[1]), it[2].toIntOrNull()) }
                "tripmap-key" -> decoded(fields).let { TripMap(tripKeyFrom(it, 2), dateFrom(it[1])) }
                "line-key" -> decoded(fields).let { Line(it[1], it[2].ifEmpty { null }) }
                "timetable-key" -> decoded(fields).let { LineTimetable(it[1], it[2]) }
                else -> null
            }
        }.getOrNull()

        private fun join(vararg fields: Any): String =
            fields.joinToString("|") { URLEncoder.encode(it.toString(), CHARSET) }

        private fun decoded(fields: List<String>): List<String> = fields.map { URLDecoder.decode(it, CHARSET) }

        private fun fieldsOf(trip: TripKey): Array<Any> =
            arrayOf(trip.routeKey, trip.shortName, trip.startSeconds, trip.headsign)

        private fun tripKeyFrom(fields: List<String>, first: Int) =
            TripKey(fields[first], fields[first + 1], fields[first + 2].toInt(), fields[first + 3])

        private fun dateFrom(epochDay: String): LocalDate = LocalDate.ofEpochDay(epochDay.toLong())
    }
}
