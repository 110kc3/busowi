package pl.busowi.core.data

import pl.busowi.core.time.SECONDS_PER_DAY
import pl.busowi.core.time.gtfsStringToDate
import pl.busowi.core.time.secondsSinceServiceDayStart
import pl.busowi.core.time.serviceDateAt
import pl.busowi.core.time.toGtfsInt
import java.time.Duration
import java.time.Instant
import java.time.LocalDate

const val SUPPORTED_SCHEMA_VERSION = 1

private const val DEPARTED_GRACE_SECONDS = 15 * 60

const val BOARD_ROWS_PER_SIDE = 1000

private enum class RowOrder(val sql: String) { EARLIEST_FIRST("asc"), LATEST_FIRST("desc") }

class TimetableRepository(private val database: SqlDatabase) {

    fun packageInfo(): PackageInfo {
        val meta = database.query("select key, value from meta") { it.string(0) to it.string(1) }.toMap()
        return PackageInfo(
            schemaVersion = meta.getValue("schema_version").toInt(),
            feedVersion = meta["feed_version"].orEmpty(),
            source = meta["source"].orEmpty(),
            builtAt = meta["built_at"].orEmpty(),
            firstDate = gtfsStringToDate(meta.getValue("first_date")),
            lastDate = gtfsStringToDate(meta.getValue("last_date")),
        )
    }

    fun stops(): List<Stop> =
        database.query("select id, name, code, lat, lon from stops order by id") {
            Stop(it.int(0), it.string(1), it.string(2), it.double(3), it.double(4))
        }

    fun departures(
        stopIds: Collection<Int>,
        from: Instant,
        window: Duration = Duration.ofHours(3),
        limit: Int = 120,
    ): List<ScheduledDeparture> =
        departuresBetween(stopIds, from.minusSeconds(DEPARTED_GRACE_SECONDS.toLong()), from.plus(window), limit)

    fun departuresBetween(
        stopIds: Collection<Int>,
        start: Instant,
        end: Instant,
        limit: Int,
    ): List<ScheduledDeparture> = departuresInRange(stopIds, start, end, limit, RowOrder.EARLIEST_FIRST)

    fun departureWindow(
        stopIds: Collection<Int>,
        start: Instant,
        pivot: Instant,
        end: Instant,
        rowsPerSide: Int = BOARD_ROWS_PER_SIDE,
    ): DepartureWindow {
        val past = departuresInRange(stopIds, start, pivot.minusSeconds(1), rowsPerSide + 1, RowOrder.LATEST_FIRST)
        val upcoming = departuresInRange(stopIds, pivot, end, rowsPerSide + 1, RowOrder.EARLIEST_FIRST)
        return DepartureWindow(
            departures = past.take(rowsPerSide).reversed() + upcoming.take(rowsPerSide),
            earlierOmitted = past.size > rowsPerSide,
            laterOmitted = upcoming.size > rowsPerSide,
        )
    }

    private fun departuresInRange(
        stopIds: Collection<Int>,
        start: Instant,
        end: Instant,
        limit: Int,
        order: RowOrder,
    ): List<ScheduledDeparture> {
        if (stopIds.isEmpty() || end < start) return emptyList()
        val firstDate = serviceDateAt(start).minusDays(1)
        val lastDate = serviceDateAt(end)
        return generateSequence(firstDate) { it.plusDays(1) }
            .takeWhile { !it.isAfter(lastDate) }
            .flatMap { date ->
                val startSeconds = secondsSinceServiceDayStart(date, start)
                val endSeconds = secondsSinceServiceDayStart(date, end)
                if (endSeconds < 0 || startSeconds > 2 * SECONDS_PER_DAY) emptyList()
                else departuresOn(date, stopIds, startSeconds, endSeconds, limit, routeId = null, order)
            }
            .map { it to it.instant() }
            .sortedWith(
                when (order) {
                    RowOrder.EARLIEST_FIRST -> compareBy { it.second }
                    RowOrder.LATEST_FIRST -> compareByDescending { it.second }
                },
            )
            .take(limit)
            .map { it.first }
            .toList()
    }

    fun routeDeparturesOn(routeId: Int, stopId: Int, date: LocalDate): List<ScheduledDeparture> =
        departuresOn(date, listOf(stopId), 0, 2 * SECONDS_PER_DAY, 1000, routeId, RowOrder.EARLIEST_FIRST)

    private fun departuresOn(
        date: LocalDate,
        stopIds: Collection<Int>,
        startSeconds: Int,
        endSeconds: Int,
        limit: Int,
        routeId: Int?,
        order: RowOrder,
    ): List<ScheduledDeparture> {
        val day = date.toGtfsInt()
        val placeholders = stopIds.joinToString(",") { "?" }
        val routeFilter = if (routeId == null) "" else "and t.route = ?"
        val sql = """
            select t.id, r.short_name, r.type, r.color, r.text_color, t.headsign, ps.stop, ps.seq,
                   t.start_time + ps.departure_offset as departure,
                   (select tr.realtime_trip_id from trip_realtime tr where tr.trip = t.id and tr.date = ?)
            from pattern_stops ps
            join patterns p on p.id = ps.pattern
            join trips t on t.pattern = ps.pattern
            join calendar_dates cd on cd.calendar = t.calendar and cd.date = ?
            join routes r on r.id = t.route
            where ps.stop in ($placeholders)
              and ps.pickup_type != 1
              and ps.seq < p.stop_count - 1
              and t.start_time + ps.departure_offset between ? and ?
              $routeFilter
            order by departure ${order.sql}
            limit ?
        """.trimIndent()
        val args = listOf<Any>(day, day) + stopIds.toList() + listOf(startSeconds, endSeconds) +
            listOfNotNull(routeId) + listOf(limit)
        return database.query(sql, args) {
            ScheduledDeparture(
                tripId = it.int(0),
                route = RouteStyle(it.string(1), it.int(2), it.string(3), it.string(4)),
                headsign = it.string(5),
                stopId = it.int(6),
                sequence = it.int(7),
                serviceDate = date,
                departureSeconds = it.int(8),
                realtimeTripId = it.stringOrNull(9),
            )
        }
    }

    fun patternRoutes(): Map<Int, Set<Int>> {
        val result = HashMap<Int, MutableSet<Int>>()
        database.forEachRow("select distinct pattern, route from trips") { row ->
            result.getOrPut(row.int(0)) { HashSet() }.add(row.int(1))
        }
        return result
    }

    fun patternsAt(stopIds: Collection<Int>): List<Int> {
        if (stopIds.isEmpty()) return emptyList()
        val placeholders = stopIds.joinToString(",") { "?" }
        return database.query(
            "select distinct pattern from pattern_stops where stop in ($placeholders) and pickup_type != 1",
            stopIds.toList(),
        ) { it.int(0) }
    }

    fun routes(): List<Route> =
        database.query("select id, short_name, type, color, text_color, long_name from routes") {
            Route(it.int(0), RouteStyle(it.string(1), it.int(2), it.string(3), it.string(4)), it.string(5))
        }

    fun routeVariants(routeId: Int): List<RouteVariant> {
        val variants = database.query(
            """
            select t.pattern, min(t.direction), max(t.headsign), count(*) as trip_count
            from trips t
            where t.route = ?
            group by t.pattern
            order by min(t.direction), trip_count desc
            """.trimIndent(),
            listOf(routeId),
        ) { Triple(it.int(0), it.int(1), it.string(2)) to it.int(3) }
        return variants
            .map { (head, count) -> RouteVariant(head.first, head.second, head.third, count, patternStops(head.first)) }
            .groupBy { it.direction to it.stops.map(Stop::id) }
            .values
            .map { same -> same.first().copy(tripCount = same.sumOf { it.tripCount }) }
            .sortedWith(compareBy<RouteVariant>({ it.direction }, { -it.tripCount }))
    }

    private fun patternStops(pattern: Int): List<Stop> =
        database.query(
            """
            select s.id, s.name, s.code, s.lat, s.lon
            from pattern_stops ps join stops s on s.id = ps.stop
            where ps.pattern = ?
            order by ps.seq
            """.trimIndent(),
            listOf(pattern),
        ) { Stop(it.int(0), it.string(1), it.string(2), it.double(3), it.double(4)) }

    fun tripDetails(tripId: Int, date: LocalDate): TripDetails? {
        val header = database.query(
            """
            select r.short_name, r.type, r.color, r.text_color, t.headsign, t.route
            from trips t join routes r on r.id = t.route
            where t.id = ?
            """.trimIndent(),
            listOf(tripId),
        ) { RouteStyle(it.string(0), it.int(1), it.string(2), it.string(3)) to (it.string(4) to it.int(5)) }
            .firstOrNull() ?: return null
        val stops = database.query(
            """
            select ps.seq, s.id, s.name, s.code, s.lat, s.lon,
                   t.start_time + ps.arrival_offset, t.start_time + ps.departure_offset,
                   ps.pickup_type, ps.drop_off_type
            from trips t
            join pattern_stops ps on ps.pattern = t.pattern
            join stops s on s.id = ps.stop
            where t.id = ?
            order by ps.seq
            """.trimIndent(),
            listOf(tripId),
        ) {
            TripStop(
                sequence = it.int(0),
                stop = Stop(it.int(1), it.string(2), it.string(3), it.double(4), it.double(5)),
                arrivalSeconds = it.int(6),
                departureSeconds = it.int(7),
                pickupType = it.int(8),
                dropOffType = it.int(9),
            )
        }
        return TripDetails(
            tripId = tripId,
            serviceDate = date,
            route = header.first,
            routeId = header.second.second,
            headsign = header.second.first,
            realtimeTripId = realtimeTripId(tripId, date),
            stops = stops,
        )
    }

    fun tripSummaries(tripIds: Collection<Int>): Map<Int, TripSummary> {
        if (tripIds.isEmpty()) return emptyMap()
        val placeholders = tripIds.joinToString(",") { "?" }
        return database.query(
            """
            select t.id, r.short_name, r.type, r.color, r.text_color, t.headsign
            from trips t join routes r on r.id = t.route
            where t.id in ($placeholders)
            """.trimIndent(),
            tripIds.toList(),
        ) {
            TripSummary(it.int(0), RouteStyle(it.string(1), it.int(2), it.string(3), it.string(4)), it.string(5))
        }.associateBy { it.tripId }
    }

    fun vehicleTrips(realtimeTripIds: Collection<String>, dates: List<LocalDate>): Map<String, VehicleTrip> {
        if (realtimeTripIds.isEmpty()) return emptyMap()
        val result = HashMap<String, VehicleTrip>()
        dates.forEach { date ->
            realtimeTripIds.filter { it !in result }.chunked(500).forEach { chunk ->
                val placeholders = chunk.joinToString(",") { "?" }
                database.forEachRow(
                    """
                    select tr.realtime_trip_id, t.id, r.short_name, r.type, r.color, r.text_color, t.headsign
                    from trip_realtime tr
                    join trips t on t.id = tr.trip
                    join routes r on r.id = t.route
                    where tr.date = ? and tr.realtime_trip_id in ($placeholders)
                    """.trimIndent(),
                    listOf<Any>(date.toGtfsInt()) + chunk,
                ) { row ->
                    val summary = TripSummary(row.int(1), RouteStyle(row.string(2), row.int(3), row.string(4), row.string(5)), row.string(6))
                    result[row.string(0)] = VehicleTrip(row.string(0), date, summary)
                }
            }
        }
        return result
    }

    fun realtimeTripId(tripId: Int, date: LocalDate): String? =
        database.query(
            "select realtime_trip_id from trip_realtime where trip = ? and date = ?",
            listOf(tripId, date.toGtfsInt()),
        ) { it.string(0) }.firstOrNull()

    fun forEachStopTimeOn(date: LocalDate, minimumStartSeconds: Int, consume: (SqlRow) -> Unit) {
        database.forEachRow(
            """
            select t.id, ps.seq, ps.stop,
                   t.start_time + ps.arrival_offset, t.start_time + ps.departure_offset,
                   ps.pickup_type, ps.drop_off_type
            from trips t
            join calendar_dates cd on cd.calendar = t.calendar and cd.date = ?
            join pattern_stops ps on ps.pattern = t.pattern
            where t.start_time >= ?
            order by t.id, ps.seq
            """.trimIndent(),
            listOf(date.toGtfsInt(), minimumStartSeconds),
            consume,
        )
    }
}

data class VehicleTrip(val realtimeTripId: String, val serviceDate: LocalDate, val summary: TripSummary)

data class TripSummary(val tripId: Int, val route: RouteStyle, val headsign: String)

fun ScheduledDeparture.instant(): Instant = pl.busowi.core.time.instantOf(serviceDate, departureSeconds)
