package android.database.sqlite

import android.database.Cursor
import java.io.Closeable

/** The word boxes are drawing data. A simulation has nothing to draw on. */
class SQLiteDatabase : Closeable {
    interface CursorFactory

    override fun close() {}
    fun rawQuery(sql: String, args: Array<String>?): Cursor = throw IllegalStateException("no database")

    companion object {
        @JvmStatic
        fun openDatabase(path: String, factory: CursorFactory?, flags: Int): SQLiteDatabase =
            throw IllegalStateException("no database")
    }
}
