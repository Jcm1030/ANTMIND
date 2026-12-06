package com.antmind.tauk

import android.graphics.Bitmap
import android.graphics.Rect
import com.google.mlkit.vision.text.Text

/**
 * Finds every visible building-level label in the current OCR frame.
 * Each sighting keeps its own screen position; repeated building names are not collapsed.
 */
object BuildingUpgradeScout {
    data class Candidate(
        val building: String,
        val level: Int,
        val xPercent: Int,
        val yPercent: Int,
        val labelBounds: Rect? = null
    ) {
        fun toPayload(): String = "$building|$level|$xPercent|$yPercent"
    }

    private val levelPattern = Regex("""(?i)\b(?:level|lvl|lv)\s*[:.]?\s*(\d{1,3})\b""")
    private val inlineNamePattern = Regex("""(?i)^(.+?)\s+(?:level|lvl|lv)\s*[:.]?\s*\d{1,3}\b""")
    private val ignoredLabels = listOf(
        "upgrade", "upgrade now", "diamond", "cancel", "confirm",
        "evolution", "workers", "march", "available"
    )

    fun detect(result: Text, screenWidth: Int, screenHeight: Int): List<Candidate> {
        if (screenWidth <= 0 || screenHeight <= 0) return emptyList()
        val candidates = mutableListOf<Candidate>()
        for (block in result.textBlocks) {
            val lines = block.lines
            for (index in lines.indices) {
                val line = lines[index]
                val match = levelPattern.find(line.text) ?: continue
                val level = match.groupValues[1].toIntOrNull() ?: continue
                if (level !in 1..999) continue
                val bounds = line.boundingBox ?: continue
                val inlineName = inlineNamePattern.find(line.text)?.groupValues?.getOrNull(1)?.trim()
                val previousName = if (inlineName.isNullOrBlank() && index > 0) {
                    lines[index - 1].text.trim()
                } else null
                val name = (inlineName ?: previousName).orEmpty()
                    .replace(Regex("""\s+"""), " ").trim()
                if (name.length !in 2..32) continue
                if (ignoredLabels.any { name.equals(it, ignoreCase = true) }) continue
                if (name.any { it.isDigit() }) continue
                val centerX = (bounds.left + bounds.right) / 2f / screenWidth
                val centerY = (bounds.top + bounds.bottom) / 2f / screenHeight
                candidates.add(
                    Candidate(
                        name,
                        level,
                        (centerX * 100).toInt().coerceIn(0, 100),
                        (centerY * 100).toInt().coerceIn(0, 100),
                        Rect(bounds)
                    )
                )
            }
        }
        return candidates.distinctBy { it.toPayload() }
    }

    /** Crops a portrait-ish region around the OCR label, extending upward to include the likely building body. */
    fun cropBuildingRegion(source: Bitmap, candidate: Candidate): Bitmap? {
        val label = candidate.labelBounds ?: return null
        val cropWidth = (label.width() * 5).coerceAtLeast(180).coerceAtMost(source.width)
        val cropHeight = (label.height() * 9).coerceAtLeast(180).coerceAtMost(source.height)
        val centerX = (label.left + label.right) / 2
        val centerY = (label.top + label.bottom) / 2
        val left = (centerX - cropWidth / 2).coerceIn(0, source.width - cropWidth)
        val top = (centerY - (cropHeight * 0.78f).toInt()).coerceIn(0, source.height - cropHeight)
        return try {
            Bitmap.createBitmap(source, left, top, cropWidth, cropHeight)
        } catch (_: Exception) {
            null
        }
    }

    fun fromPayload(payload: String): Candidate? {
        val parts = payload.split("|")
        if (parts.size != 4) return null
        val name = parts[0].trim()
        val level = parts[1].toIntOrNull() ?: return null
        val x = parts[2].toIntOrNull() ?: return null
        val y = parts[3].toIntOrNull() ?: return null
        if (name.isBlank() || level !in 1..999 || x !in 0..100 || y !in 0..100) return null
        return Candidate(name, level, x, y)
    }

    fun format(candidates: List<Candidate>): String {
        if (candidates.isEmpty()) return "No building name + level pair visible. Slightly move the game view until the building label and level appear, then scan again."
        return candidates.joinToString("\n") {
            "• ${it.building} Lv.${it.level}  [x:${it.xPercent}%, y:${it.yPercent}%]"
        }
    }
}