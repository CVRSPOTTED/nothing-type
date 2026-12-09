package dev.nothingtype.keyboard

import java.text.Normalizer
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.sqrt

data class GlidePoint(val x: Float, val y: Float) {
    internal fun distanceSquared(other: GlidePoint): Float {
        val dx = x - other.x
        val dy = y - other.y
        return dx * dx + dy * dy
    }
}

internal class GlideLexicon(words: List<String>) {
    private data class Entry(val word: String, val keys: String, val rank: Int)

    private val endpoints = words.mapIndexedNotNull { rank, word ->
        val keys = word.filter(Char::isLetter)
        if (keys.length !in 2..24) null else Entry(word, keys, rank)
    }.groupBy { endpoint(fold(it.keys.first()), fold(it.keys.last())) }

    fun decode(trace: List<GlidePoint>, layout: Map<Char, GlidePoint>): List<String> {
        if (trace.size < 2 || layout.size < 2) return emptyList()
        val input = sample(trace)
        if (input.length < 0.9f) return emptyList()
        val first = near(trace.first(), layout)
        val last = near(trace.last(), layout)
        val candidates = first.flatMap { start ->
            last.flatMap { end -> endpoints[endpoint(start, end)].orEmpty() }
        }.distinct()

        return candidates.mapNotNull { entry ->
            val route = entry.keys.map { layout[it] ?: layout[fold(it)] ?: return@mapNotNull null }
            val startError = route.first().distanceSquared(trace.first())
            val endError = route.last().distanceSquared(trace.last())
            val path = sample(route)
            if (path.length < 0.65f || startError > 2.25f || endError > 2.25f) return@mapNotNull null
            val error = input.points.indices.sumOf { i ->
                input.points[i].distanceSquared(path.points[i]).toDouble()
            } / SAMPLE_COUNT
            if (error > 1.5) return@mapNotNull null
            val score = error + 0.32 * (startError + endError) +
                0.13 * abs(ln((path.length / input.length).toDouble())) + 0.033 * ln(1.0 + entry.rank)
            entry.word to score
        }.sortedBy { it.second }.take(3).map { it.first }
    }

    private fun near(point: GlidePoint, layout: Map<Char, GlidePoint>): List<Char> =
        layout.entries.sortedBy { it.value.distanceSquared(point) }.take(3).map { fold(it.key) }.distinct()

    private data class Path(val length: Float, val points: List<GlidePoint>)

    private fun sample(points: List<GlidePoint>): Path {
        val lengths = FloatArray(points.size)
        for (index in 1 until points.size) {
            lengths[index] = lengths[index - 1] + sqrt(points[index - 1].distanceSquared(points[index]))
        }
        val total = lengths.last()
        if (total == 0f) return Path(0f, List(SAMPLE_COUNT) { points.first() })
        var next = 1
        val sampled = List(SAMPLE_COUNT) { index ->
            val distance = total * index / (SAMPLE_COUNT - 1)
            while (next < points.lastIndex && lengths[next] <= distance) next++
            val segment = lengths[next] - lengths[next - 1]
            val t = if (segment == 0f) 0f else (distance - lengths[next - 1]) / segment
            val from = points[next - 1]
            val to = points[next]
            GlidePoint(from.x + (to.x - from.x) * t, from.y + (to.y - from.y) * t)
        }
        return Path(total, sampled)
    }

    private fun endpoint(start: Char, end: Char) = (start.code shl 16) or end.code

    private fun fold(letter: Char): Char = when (letter) {
        'ł' -> 'l'
        'œ' -> 'o'
        'æ' -> 'a'
        'ß' -> 's'
        else -> if (letter.code < 128) letter else Normalizer.normalize(letter.toString(), Normalizer.Form.NFD).first()
    }

    private companion object {
        const val SAMPLE_COUNT = 20
    }
}
