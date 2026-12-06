package com.antmind.tauk

import com.google.mlkit.vision.text.Text

/** Maps OCR line positions to coarse screen regions; it does not identify icons. */
object ScreenLayoutAnalyzer {
    fun findTopLeftWorkerRatio(result: Text, screenWidth: Int, screenHeight: Int): String? {
        if (screenWidth <= 0 || screenHeight <= 0) return null
        val candidates = mutableListOf<Triple<Int, Int, Float>>()
        val ratioRegex = Regex("""(\d{1,2})\s*/\s*(\d{1,2})""")
        for (block in result.textBlocks) {
            for (line in block.lines) {
                val bounds = line.boundingBox ?: continue
                val centerX = (bounds.left + bounds.right) / 2f / screenWidth
                val centerY = (bounds.top + bounds.bottom) / 2f / screenHeight
                if (centerX > 0.48f || centerY > 0.60f) continue
                val match = ratioRegex.find(line.text) ?: continue
                val busy = match.groupValues[1].toIntOrNull() ?: continue
                val total = match.groupValues[2].toIntOrNull() ?: continue
                if (total !in 2..8 || busy > total) continue
                candidates.add(Triple(busy, total, centerY))
            }
        }
        val firstHudCounter = candidates.minByOrNull { it.third } ?: return null
        return "busy: ${firstHudCounter.first} / total: ${firstHudCounter.second}"
    }

    fun analyze(result: Text, screenWidth: Int, screenHeight: Int): String {
        if (screenWidth <= 0 || screenHeight <= 0) return "Screen dimensions unavailable."
        val entries = mutableListOf<String>()
        for (block in result.textBlocks) {
            for (line in block.lines) {
                val bounds = line.boundingBox ?: continue
                val centerX = (bounds.left + bounds.right) / 2f / screenWidth
                val centerY = (bounds.top + bounds.bottom) / 2f / screenHeight
                val vertical = when {
                    centerY < 0.22f -> "TOP HUD"
                    centerY > 0.78f -> "BOTTOM BAR"
                    else -> "CENTER AREA"
                }
                val horizontal = when {
                    centerX < 0.33f -> "LEFT"
                    centerX > 0.67f -> "RIGHT"
                    else -> "CENTER"
                }
                val x = (centerX * 100).toInt().coerceIn(0, 100)
                val y = (centerY * 100).toInt().coerceIn(0, 100)
                entries.add(vertical + " / " + horizontal + "  •  " + classifyText(line.text) + "\n" + line.text + "  [x:" + x + "%, y:" + y + "%]")
            }
        }
        return if (entries.isEmpty()) "No positioned text found. Keep visible game labels on screen." else entries.distinct().take(24).joinToString("\n\n")
    }

    private fun classifyText(value: String): String {
        val text = value.lowercase()
        return when {
            listOf("upgrade", "build", "claim", "confirm", "collect", "heal", "train").any { text.contains(it) } -> "POSSIBLE ACTION LABEL — review manually"
            listOf("meat", "plant", "water", "honeydew", "sand", "food").any { text.contains(it) } -> "POSSIBLE RESOURCE LABEL"
            text.matches(Regex(".*\\\\d{1,2}:\\\\d{2}(:\\\\d{2})?.*")) -> "POSSIBLE TIMER"
            else -> "TEXT REGION"
        }
    }
}