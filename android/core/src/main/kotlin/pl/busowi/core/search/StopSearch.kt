package pl.busowi.core.search

import pl.busowi.core.data.Stop
import pl.busowi.core.data.StopGroup
import java.text.Normalizer
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sqrt

private val COMBINING_MARKS = Regex("\\p{M}+")
private const val METRES_PER_DEGREE = 111_320.0
private val SEPARATORS = Regex("[^a-z0-9]+")

fun normalizeForSearch(text: String): String =
    Normalizer.normalize(text.lowercase().replace('ł', 'l'), Normalizer.Form.NFD)
        .replace(COMBINING_MARKS, "")
        .replace(SEPARATORS, " ")
        .trim()

data class NearbyGroup(val group: StopGroup, val metres: Int)

class StopSearch(stops: List<Stop>) {
    private data class Entry(val group: StopGroup, val normalized: String, val tokens: List<String>)

    val groups: List<StopGroup> = stops.groupBy { it.name }
        .map { (name, platforms) -> StopGroup(name, platforms.sortedBy { it.code }) }
        .sortedBy { it.name }

    private val entries = groups.map { group ->
        val normalized = normalizeForSearch(group.name)
        Entry(group, normalized, normalized.split(' '))
    }

    private val byName = groups.associateBy { it.name }

    private val byKey = stops.associateBy { it.key }

    fun group(name: String): StopGroup? = byName[name]

    fun stop(key: String): Stop? = byKey[key]

    fun nearby(lat: Double, lon: Double, limit: Int = 20): List<NearbyGroup> {
        val lonScale = cos(lat * PI / 180)
        return groups
            .map { group ->
                val closest = group.stops.minOf { stop ->
                    val dy = (stop.lat - lat) * METRES_PER_DEGREE
                    val dx = (stop.lon - lon) * METRES_PER_DEGREE * lonScale
                    sqrt(dx * dx + dy * dy)
                }
                NearbyGroup(group, closest.toInt())
            }
            .sortedBy { it.metres }
            .take(limit)
    }

    fun search(query: String, limit: Int = 100): List<StopGroup> {
        val queryTokens = normalizeForSearch(query).split(' ').filter { it.isNotEmpty() }
        if (queryTokens.isEmpty()) return emptyList()
        val prefix = queryTokens.joinToString(" ")
        return entries
            .filter { entry -> queryTokens.all { token -> entry.tokens.any { it.startsWith(token) } || entry.normalized.contains(token) } }
            .sortedWith(compareBy<Entry>({ !it.normalized.startsWith(prefix) }, { it.normalized.length }, { it.normalized }))
            .take(limit)
            .map { it.group }
    }
}
