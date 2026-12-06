package com.antmind.tauk

/**
 * Converts OCR text into cautious, explainable screen observations.
 * Values are estimates from visible text and must be verified in-game.
 */
object ColonyScreenAnalyzer {

    data class Insight(
        val category: String,
        val value: String,
        val confidence: String
    )

    private val resourceLabels = listOf(
        "meat", "plant", "wet soil", "sand", "honeydew",
        "water", "food", "fungus", "leaves"
    )

    private val buildingLabels = listOf(
        "queen", "nursery", "hatchery", "carrier", "guard",
        "ranged", "shooter", "melee", "food depot", "plant depot",
        "wet soil depot", "sand depot", "evolution", "alliance",
        "tunnel", "entrance", "hill"
    )

    private val timerRegex = Regex(
        """(?i)\b(?:\d{1,2}:)?\d{1,2}:\d{2}\b|\b\d+\s*(?:d|h|m|s)\b"""
    )
    private val numberRegex = Regex("""[\d,.]+\s*[KMB]?""", RegexOption.IGNORE_CASE)
    private val levelRegex = Regex(
        """(?i)\b(?:level|lvl|lv)\s*[:.]?\s*(\d{1,3})\b"""
    )
    fun analyze(rawText: String, workerRatioText: String? = null): List<Insight> {
        if (rawText.isBlank()) return emptyList()

        val lines = rawText.lines()
            .map { it.trim().replace(Regex("""\s+"""), " ") }
            .filter { it.isNotBlank() }

        val insights = mutableListOf<Insight>()

        // Worker ratio is supplied only by the positioned top-left HUD detector.
        val selectedWorkerRatio = workerRatioText
        if (!selectedWorkerRatio.isNullOrBlank()) {
            insights.add(
                Insight(
                    "WORKERS_AVAILABLE",
                    selectedWorkerRatio,
                    "Positioned top-left worker counter; verify"
                )
            )
        }

        for ((lineIndex, line) in lines.withIndex()) {
            val normalized = line.lowercase()

            val resource = resourceLabels.firstOrNull { normalized.contains(it) }
            if (resource != null) {
                val amount = numberRegex.findAll(line).lastOrNull()?.value?.trim()
                insights.add(
                    Insight(
                        "RESOURCE",
                        if (amount != null) "$resource: $amount" else "$resource: amount unclear",
                        if (amount != null) "Text match; verify" else "Partial"
                    )
                )
            }

            val building = buildingLabels.firstOrNull { normalized.contains(it) }
            if (building != null) {
                insights.add(Insight("BUILDING", building, "Text match"))
                val level = levelRegex.find(line)?.groupValues?.getOrNull(1)
                    ?: lines.getOrNull(lineIndex + 1)?.let { levelRegex.find(it)?.groupValues?.getOrNull(1) }
                if (level != null) {
                    insights.add(
                        Insight("BUILDING_LEVEL", "$building: level $level", "Text match; verify")
                    )
                }
            }

            val timer = timerRegex.find(line)?.value
            if (timer != null) {
                insights.add(Insight("TIMER", timer, "Text match"))
            }

            when {
                normalized.contains("upgrade") -> insights.add(Insight("ACTION", "Upgrade prompt detected", "Text match"))
                normalized.contains("build") -> insights.add(Insight("ACTION", "Build prompt detected", "Text match"))
                normalized.contains("claim") -> insights.add(Insight("ACTION", "Claim prompt detected", "Text match"))
                normalized.contains("gather") -> insights.add(Insight("ACTIVITY", "Gathering text detected", "Text match"))
                normalized.contains("march") -> insights.add(Insight("ACTIVITY", "March text detected", "Text match"))
                normalized.contains("heal") -> insights.add(Insight("ACTION", "Healing prompt detected", "Text match"))
            }
        }

        return insights.distinctBy { "${it.category}:${it.value}" }.take(30)
    }

    fun format(insights: List<Insight>): String {
        if (insights.isEmpty()) {
            return "No structured observations yet. Keep the relevant game screen visible and scan again."
        }
        return insights.joinToString("\n") { "• ${it.category}: ${it.value}  [${it.confidence}]" }
    }
}