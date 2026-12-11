package pl.busowi.core.data

interface SqlRow {
    fun int(index: Int): Int
    fun long(index: Int): Long
    fun double(index: Int): Double
    fun string(index: Int): String
    fun isNull(index: Int): Boolean
}

interface SqlDatabase {
    fun forEachRow(sql: String, args: List<Any> = emptyList(), consume: (SqlRow) -> Unit)
}

fun <T> SqlDatabase.query(sql: String, args: List<Any> = emptyList(), mapRow: (SqlRow) -> T): List<T> {
    val results = ArrayList<T>()
    forEachRow(sql, args) { row -> results.add(mapRow(row)) }
    return results
}

fun SqlRow.stringOrNull(index: Int): String? = if (isNull(index)) null else string(index)
