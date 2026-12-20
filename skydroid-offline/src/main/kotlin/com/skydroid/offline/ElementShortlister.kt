package com.skydroid.offline

import com.skydroid.protocol.ScreenElement
import kotlin.math.sqrt

/**
 * Ranks visible screen elements down to the top [limit] candidates so Needle 3's prompt stays
 * small and accurate (well under its ~20-24 tool/candidate sweet spot).
 */
object ElementShortlister {
    private val stopWords = setOf(
        "the", "a", "an", "to", "on", "in", "at", "for", "of", "and", "or", "is", "it",
        "me", "my", "please", "can", "you", "could", "would", "that", "this", "tap", "click", "press",
    )

    fun shortlist(
        instruction: String,
        elements: List<ScreenElement>,
        limit: Int = 10,
        queryEmbedding: FloatArray? = null,
        elementEmbedding: ((ScreenElement) -> FloatArray?)? = null,
    ): List<ScreenElement> {
        if (elements.size <= limit) return elements
        val queryTokens = tokenize(instruction)
        return elements
            .map { el ->
                val score = scoreElement(el, queryTokens, queryEmbedding, elementEmbedding)
                el to score
            }
            .sortedWith(compareByDescending<Pair<ScreenElement, Double>> { it.second }.thenBy { it.first.index })
            .take(limit)
            .map { it.first }
    }

    private fun scoreElement(
        el: ScreenElement,
        queryTokens: Set<String>,
        queryEmbedding: FloatArray?,
        elementEmbedding: ((ScreenElement) -> FloatArray?)?,
    ): Double {
        var score = 0.0
        val labelTokens = tokenize(el.label)
        val idTokens = tokenize(el.identifier.substringAfterLast('/'))

        if (queryTokens.isNotEmpty()) {
            val labelMatches = queryTokens.count { q ->
                labelTokens.any { l -> l == q || (q.length >= 3 && (l.startsWith(q) || q.startsWith(l))) }
            }
            val idMatches = queryTokens.count { q ->
                idTokens.any { id -> id == q || (q.length >= 3 && id.startsWith(q)) }
            }
            score += labelMatches * 10.0 + idMatches * 4.0
        }

        if (el.clickable || el.kind in setOf("Button", "Key", "Switch", "Toggle", "Tab")) score += 2.0
        if (el.editable || el.kind in setOf("TextField", "SearchField", "EditText", "TextView")) score += 2.5
        if (el.label.isNotBlank()) score += 0.5
        if (el.label.equals("unlabelled key", ignoreCase = true)) score -= 0.5

        if (queryEmbedding != null && elementEmbedding != null) {
            val vec = elementEmbedding(el)
            if (vec != null) {
                score += cosineSimilarity(queryEmbedding, vec) * 6.0
            }
        }
        return score
    }

    fun tokenize(text: String): Set<String> = text.lowercase()
        .split(Regex("""[^\p{L}\p{N}]+"""))
        .filter { it.length >= 2 && it !in stopWords }
        .toSet()

    fun cosineSimilarity(a: FloatArray, b: FloatArray): Double {
        val len = minOf(a.size, b.size)
        if (len == 0) return 0.0
        var dot = 0.0
        var na = 0.0
        var nb = 0.0
        for (i in 0 until len) {
            val va = a[i].toDouble()
            val vb = b[i].toDouble()
            dot += va * vb
            na += va * va
            nb += vb * vb
        }
        val denom = sqrt(na) * sqrt(nb)
        return if (denom > 0.0) dot / denom else 0.0
    }
}
