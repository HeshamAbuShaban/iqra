package android.content

import android.content.pm.PackageManager
import android.content.res.AssetManager
import java.io.File

/** A phone's storage under `sim.home`, and nothing else a context can do. */
open class Context {
    private fun dir(name: String) = File(System.getProperty("sim.home"), name).also { it.mkdirs() }

    open fun getAssets(): AssetManager = AssetManager()
    open fun getFilesDir(): File = dir("files")
    open fun getCacheDir(): File = dir("cache")
    open fun getExternalFilesDir(type: String?): File? = dir("external/" + type.orEmpty())
    open fun getDatabasePath(name: String): File = File(dir("databases"), name)
    open fun getPackageManager(): PackageManager = PackageManager()
    open fun getPackageName(): String = "com.iqra.quran"
    open fun getApplicationContext(): Context = this
    open fun getSharedPreferences(name: String, mode: Int): SharedPreferences =
        preferences.getOrPut(name) { Preferences() }
    open fun getSystemService(name: String): Any? = null
    open fun getString(id: Int): String = "string $id"
    open fun getString(id: Int, vararg args: Any?): String = "string $id"

    companion object {
        private val preferences = HashMap<String, SharedPreferences>()
    }
}

interface SharedPreferences {
    fun edit(): Editor
    fun contains(k: String): Boolean
    fun getAll(): Map<String, *>
    fun getBoolean(k: String, d: Boolean): Boolean
    fun getInt(k: String, d: Int): Int
    fun getLong(k: String, d: Long): Long
    fun getFloat(k: String, d: Float): Float
    fun getString(k: String, d: String?): String?
    fun getStringSet(k: String, d: Set<String>?): Set<String>?

    interface Editor {
        fun putBoolean(k: String, v: Boolean): Editor
        fun putInt(k: String, v: Int): Editor
        fun putLong(k: String, v: Long): Editor
        fun putFloat(k: String, v: Float): Editor
        fun putString(k: String, v: String?): Editor
        fun putStringSet(k: String, v: Set<String>?): Editor
        fun remove(k: String): Editor
        fun clear(): Editor
        fun apply()
        fun commit(): Boolean
    }
}

private class Preferences : SharedPreferences {
    private val values = HashMap<String, Any?>()

    override fun edit() = object : SharedPreferences.Editor {
        private val changes = ArrayList<() -> Unit>()
        private fun later(f: () -> Unit): SharedPreferences.Editor {
            changes.add(f)
            return this
        }

        override fun putBoolean(k: String, v: Boolean) = later { values[k] = v }
        override fun putInt(k: String, v: Int) = later { values[k] = v }
        override fun putLong(k: String, v: Long) = later { values[k] = v }
        override fun putFloat(k: String, v: Float) = later { values[k] = v }
        override fun putString(k: String, v: String?) = later { values[k] = v }
        override fun putStringSet(k: String, v: Set<String>?) = later { values[k] = v }
        override fun remove(k: String) = later { values.remove(k) }
        override fun clear() = later { values.clear() }
        override fun apply() = changes.forEach { it() }
        override fun commit(): Boolean {
            apply()
            return true
        }
    }

    override fun contains(k: String) = k in values
    override fun getAll() = values
    override fun getBoolean(k: String, d: Boolean) = values[k] as? Boolean ?: d
    override fun getInt(k: String, d: Int) = values[k] as? Int ?: d
    override fun getLong(k: String, d: Long) = values[k] as? Long ?: d
    override fun getFloat(k: String, d: Float) = values[k] as? Float ?: d
    override fun getString(k: String, d: String?) = values[k] as? String ?: d

    @Suppress("UNCHECKED_CAST")
    override fun getStringSet(k: String, d: Set<String>?) = values[k] as? Set<String> ?: d
}
