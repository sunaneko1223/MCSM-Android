package io.github.sunaneko1223.mcsm.data

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull

// PC からの JSON を気軽に読むための小物

fun JsonElement?.obj(): JsonObject = this as? JsonObject ?: JsonObject(emptyMap())
fun JsonElement?.arr(): List<JsonElement> = (this as? JsonArray)?.toList() ?: emptyList()
fun JsonElement?.prim(): JsonPrimitive? = this as? JsonPrimitive

fun JsonObject.str(k: String): String? = (this[k] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.content
fun JsonObject.s(k: String): String = str(k) ?: ""
fun JsonObject.int(k: String): Int? = (this[k] as? JsonPrimitive)?.let { it.intOrNull ?: it.doubleOrNull?.toInt() }
fun JsonObject.dbl(k: String): Double? = (this[k] as? JsonPrimitive)?.doubleOrNull
fun JsonObject.bool(k: String): Boolean = (this[k] as? JsonPrimitive)?.booleanOrNull ?: false
fun JsonObject.o(k: String): JsonObject = this[k].obj()
fun JsonObject.a(k: String): List<JsonElement> = this[k].arr()
fun JsonObject.strs(k: String): List<String> = a(k).mapNotNull { (it as? JsonPrimitive)?.content }

/** jsonOf("a" to 1, "b" to "x") */
fun jsonOf(vararg pairs: Pair<String, Any?>): JsonObject = buildJsonObject {
    for ((k, v) in pairs) put(k, toJson(v))
}

fun toJson(v: Any?): JsonElement = when (v) {
    null -> JsonNull
    is JsonElement -> v
    is String -> JsonPrimitive(v)
    is Number -> JsonPrimitive(v)
    is Boolean -> JsonPrimitive(v)
    is Map<*, *> -> buildJsonObject { v.forEach { (k, x) -> put(k.toString(), toJson(x)) } }
    is Iterable<*> -> buildJsonArray { v.forEach { add(toJson(it)) } }
    else -> JsonPrimitive(v.toString())
}

fun fmtMb(mb: Double?): String = when {
    mb == null -> "-"
    mb >= 1024 -> String.format("%.1f GB", mb / 1024)
    else -> "${mb.toInt()} MB"
}

fun fmtBytes(b: Double?): String = fmtMb(b?.div(1048576))

fun fmtTime(t: Double?): String {
    if (t == null || t <= 0) return "-"
    val f = java.text.SimpleDateFormat("M/d HH:mm", java.util.Locale.JAPAN)
    return f.format(java.util.Date((t * 1000).toLong()))
}

/** JSON を、== で比べられる普通の値(Map・List・文字・数・真偽)にする。保存の「変えたか」の比べに使う。 */
fun JsonElement?.plain(): Any? = when (this) {
    null, is JsonNull -> null
    is JsonPrimitive -> when {
        isString -> content
        booleanOrNull != null -> booleanOrNull
        longOrNull != null -> longOrNull!!.let { if (it in Int.MIN_VALUE..Int.MAX_VALUE) it.toInt() else it }
        doubleOrNull != null -> doubleOrNull
        else -> content
    }
    is JsonArray -> map { it.plain() }
    is JsonObject -> mapValues { it.value.plain() }
}

@Suppress("UNCHECKED_CAST")
fun JsonObject.plainMap(): Map<String, Any?> = plain() as Map<String, Any?>
