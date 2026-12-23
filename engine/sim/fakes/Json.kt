package org.json

/** `org.json` with Android's semantics, for the part of it the app uses. */
class JSONException(message: String) : RuntimeException(message)

private class Parser(private val s: String) {
    private var i = 0

    fun space() {
        while (i < s.length && s[i].isWhitespace()) i++
    }

    private fun here(): Char = if (i < s.length) s[i] else throw JSONException("End of input")

    fun value(): Any? {
        space()
        return when (here()) {
            '{' -> obj()
            '[' -> array()
            '"' -> text()
            else -> literal()
        }
    }

    private fun obj(): JSONObject {
        val out = JSONObject()
        i++
        space()
        if (here() == '}') { i++; return out }
        while (true) {
            space()
            if (here() != '"') throw JSONException("Name expected at $i")
            val key = text()
            space()
            if (here() != ':') throw JSONException("':' expected at $i")
            i++
            out.members[key] = value()
            space()
            when (here()) {
                ',' -> i++
                '}' -> { i++; return out }
                else -> throw JSONException("Unterminated object at $i")
            }
        }
    }

    private fun array(): JSONArray {
        val out = JSONArray()
        i++
        space()
        if (here() == ']') { i++; return out }
        while (true) {
            out.items.add(value())
            space()
            when (here()) {
                ',' -> i++
                ']' -> { i++; return out }
                else -> throw JSONException("Unterminated array at $i")
            }
        }
    }

    private fun text(): String {
        i++
        val b = StringBuilder()
        while (true) {
            val c = here()
            i++
            if (c == '"') return b.toString()
            if (c != '\\') { b.append(c); continue }
            val e = here()
            i++
            when (e) {
                'n' -> b.append('\n')
                't' -> b.append('\t')
                'r' -> b.append('\r')
                'b' -> b.append('\b')
                'f' -> b.append('\u000c')
                'u' -> { b.append(s.substring(i, i + 4).toInt(16).toChar()); i += 4 }
                else -> b.append(e)
            }
        }
    }

    private fun literal(): Any? {
        val from = i
        while (i < s.length && s[i] !in ",]}: \n\r\t") i++
        return when (val t = s.substring(from, i)) {
            "null" -> JSONObject.NULL
            "true" -> true
            "false" -> false
            else -> t.toLongOrNull()?.let { if (it in Int.MIN_VALUE..Int.MAX_VALUE) it.toInt() else it }
                ?: t.toDoubleOrNull() ?: throw JSONException("Bad literal '$t' at $from")
        }
    }
}

private fun quote(s: String): String {
    val b = StringBuilder("\"")
    for (c in s) when {
        c == '"' -> b.append("\\\"")
        c == '\\' -> b.append("\\\\")
        c == '/' -> b.append("\\/")
        c == '\n' -> b.append("\\n")
        c == '\t' -> b.append("\\t")
        c == '\r' -> b.append("\\r")
        c < ' ' -> b.append("\\u%04x".format(c.code))
        else -> b.append(c)
    }
    return b.append('"').toString()
}

private fun encode(v: Any?): String = when (v) {
    null, JSONObject.NULL -> "null"
    is JSONObject, is JSONArray, is Boolean -> v.toString()
    is Float -> encode(v.toDouble())
    is Double -> when {
        v.isNaN() || v.isInfinite() -> throw JSONException("Forbidden numeric value: $v")
        v == v.toLong().toDouble() -> v.toLong().toString()
        else -> v.toString()
    }
    is Number -> v.toString()
    else -> quote(v.toString())
}

private fun number(v: Any?): Double? = when (v) {
    is Number -> v.toDouble()
    is String -> v.toDoubleOrNull()
    else -> null
}

class JSONObject() {
    internal val members = LinkedHashMap<String, Any?>()

    constructor(s: String) : this() {
        val v = Parser(s).value() as? JSONObject ?: throw JSONException("Not a JSONObject")
        members.putAll(v.members)
    }

    fun has(k: String) = members.containsKey(k)
    fun isNull(k: String) = members[k] == null || members[k] === NULL
    fun length() = members.size
    fun keys(): MutableIterator<String> = members.keys.iterator()
    fun remove(k: String): Any? = members.remove(k)

    fun opt(k: String): Any? = members[k]
    fun get(k: String): Any = members[k] ?: throw JSONException("No value for $k")
    fun getInt(k: String): Int = number(get(k))?.toInt() ?: throw JSONException("$k is not an int")
    fun getLong(k: String): Long = (get(k) as? Number)?.toLong() ?: throw JSONException("$k is not a long")
    fun getString(k: String): String = get(k).toString()
    fun getJSONArray(k: String): JSONArray = get(k) as? JSONArray ?: throw JSONException("$k is not a JSONArray")
    fun getJSONObject(k: String): JSONObject = get(k) as? JSONObject ?: throw JSONException("$k is not a JSONObject")

    fun optInt(k: String): Int = optInt(k, 0)
    fun optInt(k: String, d: Int): Int = number(members[k])?.toInt() ?: d
    fun optLong(k: String): Long = optLong(k, 0L)
    fun optLong(k: String, d: Long): Long = when (val v = members[k]) {
        is Number -> v.toLong()
        is String -> v.toLongOrNull() ?: d
        else -> d
    }
    fun optDouble(k: String): Double = optDouble(k, Double.NaN)
    fun optDouble(k: String, d: Double): Double = number(members[k]) ?: d
    fun optBoolean(k: String): Boolean = optBoolean(k, false)
    fun optBoolean(k: String, d: Boolean): Boolean =
        members[k] as? Boolean ?: (members[k] as? String)?.lowercase()?.toBooleanStrictOrNull() ?: d
    fun optString(k: String): String = optString(k, "")
    fun optString(k: String, d: String): String = members[k]?.toString() ?: d
    fun optJSONArray(k: String): JSONArray? = members[k] as? JSONArray
    fun optJSONObject(k: String): JSONObject? = members[k] as? JSONObject

    fun put(k: String, v: Int): JSONObject = put(k, v as Any?)
    fun put(k: String, v: Long): JSONObject = put(k, v as Any?)
    fun put(k: String, v: Boolean): JSONObject = put(k, v as Any?)
    fun put(k: String, v: Double): JSONObject {
        if (v.isNaN() || v.isInfinite()) throw JSONException("Forbidden numeric value: $v")
        return put(k, v as Any?)
    }
    fun put(k: String, v: Any?): JSONObject {
        if (v == null) members.remove(k) else members[k] = v
        return this
    }

    override fun toString(): String =
        members.entries.joinToString(",", "{", "}") { quote(it.key) + ":" + encode(it.value) }
    fun toString(indent: Int): String = toString()

    companion object {
        @JvmField
        val NULL: Any = object { override fun toString() = "null" }
    }
}

class JSONArray() {
    internal val items = ArrayList<Any?>()

    constructor(s: String) : this() {
        val v = Parser(s).value() as? JSONArray ?: throw JSONException("Not a JSONArray")
        items.addAll(v.items)
    }

    constructor(c: Collection<*>) : this() {
        items.addAll(c)
    }

    fun length() = items.size

    fun opt(i: Int): Any? = items.getOrNull(i)
    fun get(i: Int): Any = items.getOrNull(i) ?: throw JSONException("Index $i out of range")
    fun getInt(i: Int): Int = number(get(i))?.toInt() ?: throw JSONException("$i is not an int")
    fun getLong(i: Int): Long = (get(i) as? Number)?.toLong() ?: throw JSONException("$i is not a long")
    fun getString(i: Int): String = get(i).toString()
    fun getJSONObject(i: Int): JSONObject = get(i) as? JSONObject ?: throw JSONException("$i is not a JSONObject")
    fun getJSONArray(i: Int): JSONArray = get(i) as? JSONArray ?: throw JSONException("$i is not a JSONArray")

    fun optInt(i: Int): Int = optInt(i, 0)
    fun optInt(i: Int, d: Int): Int = number(opt(i))?.toInt() ?: d
    fun optLong(i: Int): Long = optLong(i, 0L)
    fun optLong(i: Int, d: Long): Long = (opt(i) as? Number)?.toLong() ?: d
    fun optDouble(i: Int): Double = number(opt(i)) ?: Double.NaN
    fun optString(i: Int): String = optString(i, "")
    fun optString(i: Int, d: String): String = opt(i)?.toString() ?: d
    fun optJSONArray(i: Int): JSONArray? = opt(i) as? JSONArray
    fun optJSONObject(i: Int): JSONObject? = opt(i) as? JSONObject

    fun put(v: Int): JSONArray = put(v as Any?)
    fun put(v: Long): JSONArray = put(v as Any?)
    fun put(v: Double): JSONArray = put(v as Any?)
    fun put(v: Boolean): JSONArray = put(v as Any?)
    fun put(v: Any?): JSONArray {
        items.add(v)
        return this
    }

    override fun toString(): String = items.joinToString(",", "[", "]") { encode(it) }
}
