package dev.nothingtype.ime

import dev.nothingtype.settings.GlyphDevice
import dev.nothingtype.settings.GlyphEffect
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.roundToInt

/** Typing events carry only their timing here. The latest character is rendered separately. */
internal class GlyphEffects(private val device: GlyphDevice = GlyphDevice.PHONE_3) {
    private data class Hit(val time: Long, val step: Int, val column: Int, val row: Int, val interval: Long)
    private data class Spark(val delay: Int, val x: Int, val y: Int)

    private val hits = ArrayDeque<Hit>()
    private val size = device.matrixSize
    private val center = size / 2
    private val scale = center / 12.0
    private val activePixels = (0 until size * size).filter { device.hasPixel(it % size, it / size) }.toIntArray()
    private val distances = DoubleArray(size * size) { index ->
        hypot((index % size - center).toDouble(), (index / size - center).toDouble())
    }
    private var nextStep = 0
    private var nextColumn = 0
    private var nextRow = 0

    fun tap(now: Long, newLine: Boolean = false) {
        if (hits.lastOrNull()?.let { now - it.time >= 800L } == true) clear()
        if (newLine) {
            nextColumn = 0
            nextRow = (nextRow + 1) % 2
        }
        val interval = hits.lastOrNull()?.let { now - it.time } ?: 360L
        if (hits.size == MAX_HITS) hits.removeFirst()
        hits.addLast(Hit(now, nextStep, nextColumn, nextRow, interval))
        nextStep = (nextStep + 1) % 24
        if (++nextColumn == CARET_COLUMNS) {
            nextColumn = 0
            nextRow = (nextRow + 1) % 2
        }
    }

    fun clear() {
        hits.clear()
        nextStep = 0
        nextColumn = 0
        nextRow = 0
    }

    /** One byte per pixel: 0 is off, 1 and 2 are the effect levels. */
    fun levels(effect: GlyphEffect, now: Long): ByteArray? {
        while (hits.firstOrNull()?.let { now - it.time >= effect.durationMs } == true) hits.removeFirst()
        if (hits.isEmpty()) return null

        val pixels = ByteArray(distances.size)
        for (hit in hits) {
            val age = (now - hit.time).coerceAtLeast(0L)
            when (effect) {
                GlyphEffect.PULSE -> pulse(pixels, age)
                GlyphEffect.SCANNER -> scan(pixels, age)
                GlyphEffect.ELLIPSIS -> ellipsis(pixels, hit, age)
                GlyphEffect.CARET -> caret(pixels, hit, age, hit === hits.last())
                GlyphEffect.RHYTHM -> if (hit === hits.last()) rhythm(pixels, hit, age)
                GlyphEffect.MOSAIC -> mosaic(pixels, hit, age)
                GlyphEffect.SPARKS -> scatter(pixels, age, centers[hit.step % centers.size])
            }
        }
        return pixels
    }

    private fun pulse(pixels: ByteArray, age: Long) {
        val radius = age * 0.025 * scale
        val level = if (age < 280) 2 else 1
        for (index in activePixels) {
            val distance = distances[index]
            if (abs(distance - radius) < maxOf(0.7, 0.9 * scale)) {
                pixels[index] = maxOf(pixels[index].toInt(), level).toByte()
            }
        }
    }

    private fun scan(pixels: ByteArray, age: Long) {
        val stripe = -center + age * 0.048 * scale
        for (index in activePixels) {
            if (abs(index / size - center) > (9 * scale).roundToInt()) continue
            val distance = abs(index % size - center - stripe)
            if (distance < maxOf(1.1, 2 * scale)) {
                val level = if (distance < maxOf(0.65, 0.9 * scale)) 2 else 1
                pixels[index] = maxOf(pixels[index].toInt(), level).toByte()
            }
        }
    }

    private fun ellipsis(pixels: ByteArray, hit: Hit, age: Long) {
        val x = (hit.step % 3 - 1) * 6
        stamp(pixels, x, 0, 2, 2, if (age < 215) 2 else 1)
    }

    private fun caret(pixels: ByteArray, hit: Hit, age: Long, latest: Boolean) {
        val x = (hit.column - 2) * 4
        val y = if (hit.row == 0) -4 else 4
        stamp(pixels, x, y, 1, if (latest) 5 else 1, if (latest && age < 390) 2 else 1)
    }

    private fun rhythm(pixels: ByteArray, hit: Hit, age: Long) {
        val power = ((460L - hit.interval).coerceIn(0, 390) / 50).toInt()
        val fade = (age / 95).toInt()
        for (bar in -1..1) {
            val height = (5 + power - abs(bar) * 3 - fade).coerceIn(1, 15)
            stamp(pixels, bar * 6, (8 - height / 2), 2, height, if (age < 320) 2 else 1)
        }
    }

    private fun mosaic(pixels: ByteArray, hit: Hit, age: Long) {
        val (x, y) = tiles[hit.step % tiles.size]
        stamp(pixels, x, y, 4, 4, if (age < 265) 2 else 1)
    }

    private fun stamp(pixels: ByteArray, x: Int, y: Int, width: Int, height: Int, level: Int) {
        val columns = (width * scale).roundToInt().coerceAtLeast(1)
        val rows = (height * scale).roundToInt().coerceAtLeast(1)
        val left = center + (x * scale).roundToInt() - columns / 2
        val top = center + (y * scale).roundToInt() - rows / 2
        for (row in top until top + rows) for (column in left until left + columns) {
            if (column !in 0 until size || row !in 0 until size || !device.hasPixel(column, row)) continue
            val index = row * size + column
            pixels[index] = maxOf(pixels[index].toInt(), level).toByte()
        }
    }

    private fun scatter(pixels: ByteArray, age: Long, origin: Pair<Int, Int>) {
        for (spark in sparks) {
            val elapsed = age - spark.delay
            if (elapsed !in 0L..234L) continue
            val spread = if (elapsed < 120) 1 else 2
            val x = ((origin.first + spark.x * spread) * scale).roundToInt() + center
            val y = ((origin.second + spark.y * spread) * scale).roundToInt() + center
            if (x !in 0 until size || y !in 0 until size) continue
            val index = y * size + x
            if (device.hasPixel(x, y)) {
                val level = if (elapsed < 100) 2 else 1
                pixels[index] = maxOf(pixels[index].toInt(), level).toByte()
            }
        }
    }

    private companion object {
        const val MAX_HITS = 8
        const val CARET_COLUMNS = 5
        val tiles = listOf(-6 to -6, 0 to -6, 6 to -6, 6 to 0, 6 to 6, 0 to 6, -6 to 6, -6 to 0)
        val centers = listOf(-4 to 2, 5 to -3, -1 to -5, 4 to 5, -6 to -1, 2 to 2)
        val sparks = listOf(Spark(0, -1, -1), Spark(27, 2, 0), Spark(48, -1, 2),
            Spark(64, 2, 2), Spark(80, -3, -1), Spark(108, 0, -3))
    }
}
