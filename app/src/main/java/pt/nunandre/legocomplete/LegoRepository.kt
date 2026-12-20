package pt.nunandre.legocomplete

import android.content.Context
import kotlinx.serialization.json.Json
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString

/**
 * Reads the set inventories bundled in assets/sets.json and keeps, per set,
 * how many of each part were already found (stored in SharedPreferences).
 */
class LegoRepository(private val context: Context) {

    private val json = Json { ignoreUnknownKeys = true }
    private val prefs = context.getSharedPreferences("found_parts", Context.MODE_PRIVATE)

    fun loadSets(): List<LegoSet> =
        context.assets.open("sets.json").bufferedReader().use {
            json.decodeFromString<SetsFile>(it.readText()).sets
        }

    fun loadFound(setNum: String): Map<String, Int> {
        val raw = prefs.getString(setNum, null) ?: return emptyMap()
        return runCatching { json.decodeFromString<Map<String, Int>>(raw) }.getOrDefault(emptyMap())
    }

    fun saveFound(setNum: String, found: Map<String, Int>) {
        val clean = found.filterValues { it > 0 }
        prefs.edit().apply {
            if (clean.isEmpty()) remove(setNum) else putString(setNum, json.encodeToString(clean))
        }.apply()
    }
}
