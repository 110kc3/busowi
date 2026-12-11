package pl.busowi.core.routing

import pl.busowi.core.data.Stop
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.sqrt

private const val METERS_PER_DEGREE_LAT = 111_320.0
private const val WALKING_METERS_PER_SECOND = 1.2
private const val DETOUR_FACTOR = 1.25

class Footpaths private constructor(
    private val offsets: IntArray,
    private val targets: IntArray,
    private val seconds: IntArray,
) {
    inline fun forEachFrom(stop: Int, action: (target: Int, walkSeconds: Int) -> Unit) {
        for (index in start(stop) until end(stop)) action(target(index), duration(index))
    }

    fun start(stop: Int): Int = offsets[stop]
    fun end(stop: Int): Int = offsets[stop + 1]
    fun target(index: Int): Int = targets[index]
    fun duration(index: Int): Int = seconds[index]

    companion object {
        fun build(stops: List<Stop>, maxMeters: Double = 400.0): Footpaths {
            val meanLatitude = stops.map { it.lat }.average().takeUnless { it.isNaN() } ?: 50.0
            val latitudeScale = cos(meanLatitude * PI / 180)
            val cellDegrees = maxMeters / METERS_PER_DEGREE_LAT
            val cells = HashMap<Long, MutableList<Stop>>()
            fun cellOf(lat: Double, lon: Double): Pair<Int, Int> =
                floor(lat / cellDegrees).toInt() to floor(lon * latitudeScale / cellDegrees).toInt()
            fun key(x: Int, y: Int): Long = (x.toLong() shl 32) or (y.toLong() and 0xFFFFFFFFL)
            stops.forEach { stop ->
                val (x, y) = cellOf(stop.lat, stop.lon)
                cells.getOrPut(key(x, y)) { ArrayList() }.add(stop)
            }
            val stopCount = (stops.maxOfOrNull { it.id } ?: -1) + 1
            val neighbours = Array(stopCount) { ArrayList<Pair<Int, Int>>() }
            stops.forEach { stop ->
                val (x, y) = cellOf(stop.lat, stop.lon)
                for (dx in -1..1) for (dy in -1..1) {
                    cells[key(x + dx, y + dy)]?.forEach { other ->
                        if (other.id != stop.id) {
                            val meters = distanceMeters(stop, other, latitudeScale)
                            if (meters <= maxMeters) {
                                neighbours[stop.id].add(other.id to (meters * DETOUR_FACTOR / WALKING_METERS_PER_SECOND).toInt())
                            }
                        }
                    }
                }
            }
            val offsets = IntArray(stopCount + 1)
            for (stop in 0 until stopCount) offsets[stop + 1] = offsets[stop] + neighbours[stop].size
            val targets = IntArray(offsets[stopCount])
            val seconds = IntArray(offsets[stopCount])
            for (stop in 0 until stopCount) {
                neighbours[stop].forEachIndexed { index, (target, walk) ->
                    targets[offsets[stop] + index] = target
                    seconds[offsets[stop] + index] = walk
                }
            }
            return Footpaths(offsets, targets, seconds)
        }

        private fun distanceMeters(a: Stop, b: Stop, latitudeScale: Double): Double {
            val dy = (a.lat - b.lat) * METERS_PER_DEGREE_LAT
            val dx = (a.lon - b.lon) * METERS_PER_DEGREE_LAT * latitudeScale
            return sqrt(dx * dx + dy * dy)
        }
    }
}
