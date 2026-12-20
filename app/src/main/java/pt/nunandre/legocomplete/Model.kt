package pt.nunandre.legocomplete

import kotlinx.serialization.Serializable

@Serializable
data class SetsFile(val sets: List<LegoSet>)

@Serializable
data class LegoSet(
    val setNum: String,
    val name: String,
    val year: Int? = null,
    val numParts: Int,
    val imageUrl: String? = null,
    val instructionsUrl: String? = null,
    val parts: List<SetPart>,
) {
    /** Parts that count for completion (spares are extras in the box). */
    val requiredParts: List<SetPart> get() = parts.filter { !it.isSpare }
    val requiredCount: Int get() = requiredParts.sumOf { it.quantity }
    val shortNum: String get() = setNum.substringBefore("-")
}

@Serializable
data class SetPart(
    val partNum: String,
    val name: String,
    val colorId: Int,
    val colorName: String,
    val colorRgb: String,
    val quantity: Int,
    val isSpare: Boolean = false,
    val imageUrl: String? = null,
) {
    /** Stable id of one line of the inventory. */
    val key: String get() = "$partNum|$colorId|${if (isSpare) "s" else "r"}"
}
