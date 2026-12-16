package za.route.data.migration

import java.security.MessageDigest
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive

@Serializable
internal data class LegacyPreference(val type: String, val value: JsonElement)

/** Capture the types as well as the values in one SharedPreferences.all read. */
internal class LegacyInventory(values: Map<String, *>) {
    val preferences = values.toSortedMap().mapValues { (_, value) ->
        when (value) {
            is String -> LegacyPreference("string", JsonPrimitive(value))
            is Long -> LegacyPreference("long", JsonPrimitive(value))
            is Int -> LegacyPreference("int", JsonPrimitive(value))
            is Boolean -> LegacyPreference("boolean", JsonPrimitive(value))
            is Float -> LegacyPreference("float-bits", JsonPrimitive(value.toRawBits()))
            is Set<*> -> LegacyPreference("string-set", JsonArray(value.map { it as String }.sorted().map(::JsonPrimitive)))
            else -> error("Unsupported SharedPreferences value type")
        }
    }
    val serialized = Json.encodeToString(preferences)
    val fingerprint = digest(serialized)
}

// Hash UTF-16 code units so that even malformed surrogate pairs in a preference remain distinct.
internal fun digest(value: String): String {
    val hash = MessageDigest.getInstance("SHA-256")
    for (unit in value) {
        hash.update((unit.code ushr 8).toByte())
        hash.update(unit.code.toByte())
    }
    return hash.digest().joinToString("") { "%02x".format(it) }
}
