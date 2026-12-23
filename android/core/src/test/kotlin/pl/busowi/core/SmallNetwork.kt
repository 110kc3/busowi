package pl.busowi.core

import pl.busowi.core.time.toGtfsInt
import java.time.LocalDate

data class Call(val stop: Int, val arrival: Int, val departure: Int = arrival)

class SmallNetwork(private val stopPositions: List<Pair<Double, Double>>) {
    val calls = ArrayList<List<Call>>()
    private val serviceDates = ArrayList<List<LocalDate>>()

    fun trip(vararg stops: Call, dates: List<LocalDate> = listOf(Fixtures.MONDAY)) = apply {
        calls.add(stops.toList())
        serviceDates.add(dates)
    }

    fun database(): JdbcSqlDatabase {
        val database = JdbcSqlDatabase.withPackageSchema()
        stopPositions.forEachIndexed { id, (lat, lon) ->
            database.execute("insert into stops values(?,?,?,?,?,?)", id, "s$id", "Stop $id", "01", lat, lon)
        }
        database.execute("insert into routes values(0,'r1','1','Line',3,'FF0000','FFFFFF')")
        calls.forEachIndexed { id, stops ->
            val start = stops.first().departure
            database.execute("insert into patterns values(?,?)", id, stops.size)
            stops.forEachIndexed { sequence, call ->
                database.execute(
                    "insert into pattern_stops values(?,?,?,?,?,0,0)",
                    id, sequence, call.stop, call.arrival - start, call.departure - start,
                )
            }
            database.execute("insert into calendars values(?,?)", id, serviceDates[id].size)
            serviceDates[id].forEach { date ->
                database.execute("insert into calendar_dates values(?,?)", id, date.toGtfsInt())
            }
            database.execute("insert into trips values(?,?,0,?,'End','',0,1,?)", id, id, id, start)
        }
        return database
    }
}

fun clockSeconds(hour: Int, minute: Int, second: Int = 0) = hour * 3600 + minute * 60 + second
