package pt.nunandre.legocomplete

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel

class LegoViewModel(app: Application) : AndroidViewModel(app) {

    private val repo = LegoRepository(app)

    val sets: List<LegoSet> = repo.loadSets()

    /** setNum -> (part key -> found count) */
    private val found = mutableStateMapOf<String, Map<String, Int>>().apply {
        sets.forEach { put(it.setNum, repo.loadFound(it.setNum)) }
    }

    var selectedSetNum by mutableStateOf<String?>(null)
        private set

    val selectedSet: LegoSet? get() = sets.firstOrNull { it.setNum == selectedSetNum }

    fun open(set: LegoSet) { selectedSetNum = set.setNum }
    fun close() { selectedSetNum = null }

    fun foundCount(set: LegoSet, part: SetPart): Int = found[set.setNum]?.get(part.key) ?: 0

    fun foundTotal(set: LegoSet): Int =
        set.requiredParts.sumOf { minOf(foundCount(set, it), it.quantity) }

    fun missing(set: LegoSet, part: SetPart): Int = part.quantity - foundCount(set, part)

    fun add(set: LegoSet, part: SetPart, delta: Int) {
        val current = found[set.setNum].orEmpty()
        val next = (current[part.key] ?: 0) + delta
        val updated = current + (part.key to next.coerceIn(0, part.quantity))
        found[set.setNum] = updated
        repo.saveFound(set.setNum, updated)
    }

    fun markAll(set: LegoSet, part: SetPart) = add(set, part, part.quantity)

    fun reset(set: LegoSet) {
        found[set.setNum] = emptyMap()
        repo.saveFound(set.setNum, emptyMap())
    }
}
