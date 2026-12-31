package com.arashsajjadi.vocabsprig.sync.backup

import android.content.ContentValues
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import androidx.sqlite.db.SupportSQLiteDatabase

/**
 * Copies whole tables between two databases of the same schema. Reading them inside one transaction gives a
 * consistent copy without ever touching database files, and it leaves no deleted rows behind in free pages.
 */
internal object TableCopy {
    /** The app's tables, without SQLite's and Room's own or the hidden tables behind full-text indexes. */
    fun tables(db: SupportSQLiteDatabase): List<String> {
        val found = LinkedHashMap<String, String>()
        db.query("SELECT name, sql FROM sqlite_master WHERE type = 'table'").use {
            while (it.moveToNext()) found[it.getString(0)] = it.getString(1).orEmpty()
        }
        val virtual = found.filterValues { it.startsWith("CREATE VIRTUAL", ignoreCase = true) }.keys
        return found.keys.filter { name ->
            name != "android_metadata" && name != "room_master_table" && !name.startsWith("sqlite_") &&
                virtual.none { name.startsWith("${it}_") }
        }
    }

    fun clear(db: SupportSQLiteDatabase, table: String) = db.execSQL("DELETE FROM `$table`")

    /** Copies the rows of [table] matching [where], replacing any with the same key. */
    fun copy(from: SupportSQLiteDatabase, to: SupportSQLiteDatabase, table: String, where: String? = null) {
        // Full-text rows are addressed by a row id that a plain SELECT * leaves out.
        val virtual = from.query("SELECT sql FROM sqlite_master WHERE name = '$table'").use {
            it.moveToFirst() && it.getString(0).orEmpty().startsWith("CREATE VIRTUAL", ignoreCase = true)
        }
        val columns = if (virtual) "rowid, *" else "*"
        val filter = where?.let { " WHERE $it" }.orEmpty()
        from.query("SELECT $columns FROM `$table`$filter").use { cursor ->
            val names = cursor.columnNames
            while (cursor.moveToNext()) {
                val values = ContentValues(names.size)
                names.forEachIndexed { i, name ->
                    val key = "`$name`"
                    when (cursor.getType(i)) {
                        Cursor.FIELD_TYPE_NULL -> values.putNull(key)
                        Cursor.FIELD_TYPE_INTEGER -> values.put(key, cursor.getLong(i))
                        Cursor.FIELD_TYPE_FLOAT -> values.put(key, cursor.getDouble(i))
                        Cursor.FIELD_TYPE_BLOB -> values.put(key, cursor.getBlob(i))
                        else -> values.put(key, cursor.getString(i))
                    }
                }
                to.insert("`$table`", SQLiteDatabase.CONFLICT_REPLACE, values)
            }
        }
    }
}
