package pl.busowi.core

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.Instant
import pl.busowi.core.time.TRANSIT_ZONE

object Fixtures {
    val MONDAY: LocalDate = LocalDate.of(2026, 12, 14)
    const val ALPHA = 0
    const val BETA = 1
    const val BETA_PLATFORM_TWO = 2
    const val GAMMA = 3
    const val DELTA = 4

    fun at(hour: Int, minute: Int, date: LocalDate = MONDAY): Instant =
        LocalDateTime.of(date, java.time.LocalTime.of(hour, minute)).atZone(TRANSIT_ZONE).toInstant()

    fun network(): JdbcSqlDatabase {
        val database = JdbcSqlDatabase.withPackageSchema()
        listOf(
            "schema_version" to "1", "feed_version" to "fixture", "source" to "test",
            "built_at" to "2026-12-14T03:00:00+00:00", "first_date" to "20261213", "last_date" to "20261214",
        ).forEach { (key, value) -> database.execute("insert into meta values(?,?)", key, value) }
        listOf(
            arrayOf<Any>(ALPHA, "s-alpha", "Alpha", "01", 50.25, 19.0),
            arrayOf<Any>(BETA, "s-beta-1", "Beta", "01", 50.26, 19.0),
            arrayOf<Any>(BETA_PLATFORM_TWO, "s-beta-2", "Beta", "02", 50.2602, 19.0003),
            arrayOf<Any>(GAMMA, "s-gamma", "Gamma", "01", 50.28, 19.0),
            arrayOf<Any>(DELTA, "s-delta", "Delta", "01", 50.29, 19.01),
        ).forEach { database.execute("insert into stops values(?,?,?,?,?,?)", *it) }
        database.execute("insert into routes values(0,'r10','10','Alpha - Gamma',3,'FF0000','FFFFFF')")
        database.execute("insert into routes values(1,'r20','20','Beta - Delta',0,'0000FF','FFFFFF')")
        database.execute("insert into patterns values(0,3)")
        database.execute("insert into patterns values(1,2)")
        listOf(
            arrayOf(0, 0, ALPHA, 0, 0, 0, 1),
            arrayOf(0, 1, BETA, 300, 300, 0, 0),
            arrayOf(0, 2, GAMMA, 600, 600, 1, 0),
            arrayOf(1, 0, BETA_PLATFORM_TWO, 0, 0, 0, 1),
            arrayOf(1, 1, DELTA, 600, 600, 1, 0),
        ).forEach { database.execute("insert into pattern_stops values(?,?,?,?,?,?,?)", *it) }
        database.execute("insert into calendars values(0,2)")
        database.execute("insert into calendar_dates values(0,20261213)")
        database.execute("insert into calendar_dates values(0,20261214)")
        listOf(
            arrayOf<Any>(0, 0, 0, 0, "Gamma", "10/1", 0, 1, 8 * 3600),
            arrayOf<Any>(1, 0, 0, 0, "Gamma", "10/2", 0, 1, 9 * 3600),
            arrayOf<Any>(2, 1, 1, 0, "Delta", "20/1", 0, 1, 8 * 3600 + 7 * 60),
            arrayOf<Any>(3, 0, 0, 0, "Gamma", "10/3", 0, 1, 25 * 3600 + 30 * 60),
        ).forEach { database.execute("insert into trips values(?,?,?,?,?,?,?,?,?)", *it) }
        database.execute("insert into trip_realtime values(20261214,'1_100',0)")
        database.execute("insert into trip_realtime values(20261214,'1_102',2)")
        return database
    }
}
