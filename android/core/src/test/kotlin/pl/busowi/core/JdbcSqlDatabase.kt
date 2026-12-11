package pl.busowi.core

import pl.busowi.core.data.SqlDatabase
import pl.busowi.core.data.SqlRow
import java.sql.Connection
import java.sql.DriverManager
import java.sql.ResultSet

class JdbcSqlDatabase(val connection: Connection) : SqlDatabase, AutoCloseable {

    override fun forEachRow(sql: String, args: List<Any>, consume: (SqlRow) -> Unit) {
        connection.prepareStatement(sql).use { statement ->
            args.forEachIndexed { index, value -> statement.setObject(index + 1, value) }
            statement.executeQuery().use { results ->
                val row = ResultSetRow(results)
                while (results.next()) consume(row)
            }
        }
    }

    fun execute(sql: String, vararg args: Any?) {
        connection.prepareStatement(sql).use { statement ->
            args.forEachIndexed { index, value -> statement.setObject(index + 1, value) }
            statement.executeUpdate()
        }
    }

    override fun close() = connection.close()

    private class ResultSetRow(private val results: ResultSet) : SqlRow {
        override fun int(index: Int) = results.getInt(index + 1)
        override fun long(index: Int) = results.getLong(index + 1)
        override fun double(index: Int) = results.getDouble(index + 1)
        override fun string(index: Int): String = results.getString(index + 1) ?: ""
        override fun isNull(index: Int): Boolean = results.getObject(index + 1) == null
    }

    companion object {
        fun open(path: String): JdbcSqlDatabase = JdbcSqlDatabase(DriverManager.getConnection("jdbc:sqlite:$path"))

        fun withPackageSchema(): JdbcSqlDatabase {
            val database = JdbcSqlDatabase(DriverManager.getConnection("jdbc:sqlite::memory:"))
            val schema = JdbcSqlDatabase::class.java.getResource("/schema-v1.sql")!!.readText()
            database.connection.createStatement().use { statement ->
                schema.split(";").map { it.trim() }.filter { it.isNotEmpty() }.forEach { statement.execute(it) }
            }
            return database
        }
    }
}
