package com.antmind.tauk

import android.graphics.Bitmap
import android.graphics.Color
import com.google.mlkit.vision.text.Text
import kotlin.math.max
import kotlin.math.min

/** Detects likely colored controls containing recognized action text. Never taps. */
object ScreenControlDetector {
    data class Candidate(
        val label: String,
        val centerX: Int,
        val centerY: Int,
        val width: Int,
        val height: Int
    ) {
        fun toPayload(): String =
            listOf(label, centerX.toString(), centerY.toString(), width.toString(), height.toString())
                .joinToString("|")
    }

    private data class Band(var left: Int, var right: Int, var top: Int, var bottom: Int)

    private val actionWords = listOf(
        "upgrade", "build", "claim", "heal", "train", "collect",
        "confirm", "research", "accelerate", "gather"
    )

    fun detect(bitmap: Bitmap, text: Text): List<Candidate> {
        val scale = max(1, bitmap.width / 240)
        val gridWidth = max(1, bitmap.width / scale)
        val gridHeight = max(1, bitmap.height / scale)
        val active = mutableListOf<Band>()
        val finished = mutableListOf<Band>()

        for (y in 0 until gridHeight step 2) {
            val runs = mutableListOf<Pair<Int, Int>>()
            var start = -1
            for (x in 0 until gridWidth) {
                val pixel = bitmap.getPixel(min(bitmap.width - 1, x * scale), min(bitmap.height - 1, y * scale))
                val red = Color.red(pixel) / 255f
                val green = Color.green(pixel) / 255f
                val blue = Color.blue(pixel) / 255f
                val high = max(red, max(green, blue))
                val low = min(red, min(green, blue))
                val saturation = if (high <= 0f) 0f else (high - low) / high
                val colored = saturation > 0.38f && high > 0.28f && high < 0.98f
                if (colored && start < 0) start = x
                if ((!colored || x == gridWidth - 1) && start >= 0) {
                    val end = if (colored && x == gridWidth - 1) x else x - 1
                    if (end - start + 1 >= gridWidth * 0.08f) runs.add(Pair(start, end))
                    start = -1
                }
            }
            val updated = mutableListOf<Band>()
            for (run in runs) {
                val match = active.firstOrNull { band ->
                    run.second >= band.left - 2 && run.first <= band.right + 2
                }
                if (match != null) {
                    match.left = min(match.left, run.first)
                    match.right = max(match.right, run.second)
                    match.bottom = y
                    updated.add(match)
                } else updated.add(Band(run.first, run.second, y, y))
            }
            for (band in active) if (band !in updated) finished.add(band)
            active.clear()
            active.addAll(updated)
        }
        finished.addAll(active)

        return finished.mapNotNull { band ->
            val widthRatio = (band.right - band.left + 1f) / gridWidth
            val heightRatio = (band.bottom - band.top + 1f) / gridHeight
            if (widthRatio !in 0.08f..0.62f || heightRatio !in 0.018f..0.18f) return@mapNotNull null
            val left = band.left * scale
            val right = min(bitmap.width, (band.right + 1) * scale)
            val top = band.top * scale
            val bottom = min(bitmap.height, (band.bottom + 1) * scale)
            val labels = text.textBlocks.flatMap { it.lines }.filter { line ->
                val box = line.boundingBox
                box != null && box.centerX() in left..right && box.centerY() in top..bottom
            }.map { it.text.trim() }
            val action = labels.firstOrNull { label ->
                val lower = label.lowercase()
                actionWords.any { word -> lower.contains(word) }
            } ?: return@mapNotNull null
            Candidate(
                action.take(48),
                ((band.left + band.right) / 2f / gridWidth * 100).toInt(),
                ((band.top + band.bottom) / 2f / gridHeight * 100).toInt(),
                ((band.right - band.left + 1f) / gridWidth * 100).toInt(),
                ((band.bottom - band.top + 1f) / gridHeight * 100).toInt()
            )
        }.distinctBy { "${it.label.lowercase()}:${it.centerX}:${it.centerY}" }.take(12)
    }

    fun format(candidates: List<Candidate>): String {
        if (candidates.isEmpty()) {
            return "No action-labeled colored control candidates found. Only recognized action text inside a colored region is listed."
        }
        return candidates.mapIndexed { index, item ->
            "Candidate ${index + 1}: ${item.label} • center ${item.centerX}%/${item.centerY}% • size ${item.width}%×${item.height}%"
        }.joinToString("\n")
    }
}