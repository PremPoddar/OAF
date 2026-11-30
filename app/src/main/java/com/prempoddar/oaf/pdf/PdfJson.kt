package com.prempoddar.oaf.pdf

import org.json.JSONArray
import org.json.JSONObject

/** Maps Kotlin values to JSON, as the engine's helpers do. */
internal fun toJson(value: Any?): Any = when (value) {
    null -> JSONObject.NULL
    is Map<*, *> -> JSONObject().apply { for ((k, v) in value) if (v != null) put(k.toString(), toJson(v)) }
    is Iterable<*> -> JSONArray().apply { value.forEach { put(toJson(it)) } }
    is IntArray -> JSONArray().apply { value.forEach { put(it) } }
    is FloatArray -> JSONArray().apply { value.forEach { put(it.toDouble()) } }
    is DoubleArray -> JSONArray().apply { value.forEach { put(it) } }
    is Array<*> -> JSONArray().apply { value.forEach { put(toJson(it)) } }
    is Float -> value.toDouble()
    is UInt -> value.toLong()
    is ULong -> value.toLong()
    is Int -> value.toLong()
    else -> value
}
