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
    ): List<ScheduledDeparture> {
        if (stopIds.isEmpty()) return emptyList()
        val today = serviceDateAt(from)
        val earliest = Duration.ofSeconds(DEPARTED_GRACE_SECONDS.toLong())
        return listOf(today.minusDays(1), today)
            .flatMap { date ->
                val start = secondsSinceServiceDayStart(date, from.minus(earliest))
                val end = secondsSinceServiceDayStart(date, from.plus(window))
                if (end < 0 || start > 2 * SECONDS_PER_DAY) emptyList()
                else departuresOn(date, stopIds, start, end, limit)
            }
            .sortedBy { secondsSinceServiceDayStart(today, it.instant()) }
            .take(limit)
    }

    private fun departuresOn(
        date: LocalDate,
        stopIds: Collection<Int>,
        startSeconds: Int,
        endSeconds: Int,
        limit: Int,
    ): List<ScheduledDeparture> {
        val day = date.toGtfsInt()
        val placeholders = stopIds.joinToString(",") { "?" }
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
            order by departure
            limit ?
        """.trimIndent()
        val args = listOf<Any>(day, day) + stopIds.toList() + listOf(startSeconds, endSeconds, limit)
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

data class TripSummary(val tripId: Int, val route: RouteStyle, val headsign: String)

fun ScheduledDeparture.instant(): Instant = pl.busowi.core.time.instantOf(serviceDate, departureSeconds)
