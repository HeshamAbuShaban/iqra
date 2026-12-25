package android.database

import java.io.Closeable

interface Cursor : Closeable {
    fun moveToNext(): Boolean
    fun getInt(i: Int): Int
    fun getLong(i: Int): Long
}
