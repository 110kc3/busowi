package pl.busowi.app.data

import android.database.Cursor
import android.database.sqlite.SQLiteCursor
import android.database.sqlite.SQLiteDatabase
import pl.busowi.core.data.SqlDatabase
import pl.busowi.core.data.SqlRow
import java.io.Closeable
import java.io.File

class AndroidSqlDatabase private constructor(private val database: SQLiteDatabase) : SqlDatabase, Closeable {

    override fun forEachRow(sql: String, args: List<Any>, consume: (SqlRow) -> Unit) {
        val factory = SQLiteDatabase.CursorFactory { _, driver, editTable, query ->
            args.forEachIndexed { index, value ->
                when (value) {
                    is Int -> query.bindLong(index + 1, value.toLong())
                    is Long -> query.bindLong(index + 1, value)
                    is Double -> query.bindDouble(index + 1, value)
                    else -> query.bindString(index + 1, value.toString())
                }
            }
            SQLiteCursor(driver, editTable, query)
        }
        database.rawQueryWithFactory(factory, sql, null, null).use { cursor ->
            val row = CursorRow(cursor)
            while (cursor.moveToNext()) consume(row)
        }
    }

    override fun close() = database.close()

    private class CursorRow(private val cursor: Cursor) : SqlRow {
        override fun int(index: Int) = cursor.getInt(index)
        override fun long(index: Int) = cursor.getLong(index)
        override fun double(index: Int) = cursor.getDouble(index)
        override fun string(index: Int): String = cursor.getString(index) ?: ""
        override fun isNull(index: Int) = cursor.isNull(index)
    }

    companion object {
        fun openReadOnly(file: File): AndroidSqlDatabase = AndroidSqlDatabase(
            SQLiteDatabase.openDatabase(
                file.path,
                null,
                SQLiteDatabase.OPEN_READONLY or SQLiteDatabase.NO_LOCALIZED_COLLATORS,
            )
        )
    }
}
