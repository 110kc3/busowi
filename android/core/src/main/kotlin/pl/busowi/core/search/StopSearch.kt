package pl.busowi.core.search

import pl.busowi.core.data.Stop
import pl.busowi.core.data.StopGroup
import java.text.Normalizer

private val COMBINING_MARKS = Regex("\\p{M}+")
private val SEPARATORS = Regex("[^a-z0-9]+")

fun normalizeForSearch(text: String): String =
    Normalizer.normalize(text.lowercase().replace('ł', 'l'), Normalizer.Form.NFD)
        .replace(COMBINING_MARKS, "")
        .replace(SEPARATORS, " ")
        .trim()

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

    fun group(name: String): StopGroup? = byName[name]

    fun search(query: String, limit: Int = 30): List<StopGroup> {
        val queryTokens = normalizeForSearch(query).split(' ').filter { it.isNotEmpty() }
        if (queryTokens.isEmpty()) return emptyList()
        val prefix = queryTokens.joinToString(" ")
        return entries
            .filter { entry -> queryTokens.all { token -> entry.tokens.any { it.startsWith(token) } } }
            .sortedWith(compareBy<Entry>({ !it.normalized.startsWith(prefix) }, { it.normalized.length }, { it.normalized }))
            .take(limit)
            .map { it.group }
    }
}
