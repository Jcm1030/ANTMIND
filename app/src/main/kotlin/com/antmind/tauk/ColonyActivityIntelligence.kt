package com.antmind.tauk

/**
 * Turns recent OCR observations into reviewable colony work items.
 * It proposes plans only; it never controls game input.
 */
object ColonyActivityIntelligence {
    data class TaskSuggestion(
        val title: String,
        val category: String,
        val priority: String,
        val details: String,
        val evidence: String,
        val observedAt: Long
    )

    fun suggest(observations: List<ColonyDatabase.Observation>): List<TaskSuggestion> {
        val cutoff = System.currentTimeMillis() - 6L * 60L * 60L * 1000L
        val recent = observations.filter { it.observedAt >= cutoff }
        if (recent.isEmpty()) return emptyList()

        val latest = recent
            .groupBy { "${it.category}:${it.value.lowercase()}" }
            .values.mapNotNull { group -> group.maxByOrNull { it.observedAt } }

        val suggestions = mutableListOf<TaskSuggestion>()
        latest.forEach { item ->
            val value = item.value.lowercase()
            val suggestion = when (item.category) {
                "ACTIVITY" -> when {
                    value.contains("gather") -> TaskSuggestion(
                        "Verify gathering operation", "GATHERING", "MEDIUM",
                        "Check the selected resource, remaining march capacity, and whether the gathering party is still active.",
                        item.value, item.observedAt
                    )
                    value.contains("march") -> TaskSuggestion(
                        "Review active march", "MARCH", "MEDIUM",
                        "Check destination, troop availability, and return status before assigning another march.",
                        item.value, item.observedAt
                    )
                    else -> null
                }
                "ACTION" -> when {
                    value.contains("upgrade") -> TaskSuggestion(
                        "Evaluate building upgrade", "DEVELOPMENT", "HIGH",
                        "Verify building, prerequisites, resource cost, and expected benefit before committing.",
                        item.value, item.observedAt
                    )
                    value.contains("build") -> TaskSuggestion(
                        "Evaluate construction option", "DEVELOPMENT", "HIGH",
                        "Verify the selected structure, location, cost, and whether it supports your current colony priorities.",
                        item.value, item.observedAt
                    )
                    value.contains("heal") -> TaskSuggestion(
                        "Review troop healing", "RECOVERY", "HIGH",
                        "Check injured units, healing capacity, and resource cost.",
                        item.value, item.observedAt
                    )
                    value.contains("claim") -> TaskSuggestion(
                        "Check available reward", "REWARD", "LOW",
                        "Verify the reward and any conditions before claiming it.",
                        item.value, item.observedAt
                    )
                    else -> null
                }
                "TIMER" -> TaskSuggestion(
                    "Verify countdown and next step", "SCHEDULING", "LOW",
                    "Identify which building or activity owns this countdown, then schedule a reminder if useful.",
                    item.value, item.observedAt
                )
                else -> null
            }
            if (suggestion != null) suggestions.add(suggestion)
        }

        val order = mapOf("HIGH" to 0, "MEDIUM" to 1, "LOW" to 2)
        return suggestions
            .distinctBy { "${it.title}:${it.evidence}" }
            .sortedWith(compareBy<TaskSuggestion> { order[it.priority] ?: 3 }
                .thenByDescending { it.observedAt })
            .take(12)
    }
}