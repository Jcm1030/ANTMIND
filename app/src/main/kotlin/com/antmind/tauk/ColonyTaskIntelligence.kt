package com.antmind.tauk

/**
 * Produces reviewable suggestions from observed screen text.
 * It never presses game controls or assumes an action succeeded.
 */
object ColonyTaskIntelligence {

    data class Recommendation(
        val priority: String,
        val title: String,
        val reason: String,
        val evidence: String,
        val observedAt: Long
    )

    fun generate(observations: List<ColonyDatabase.Observation>): List<Recommendation> {
        if (observations.isEmpty()) return emptyList()

        val latestByKey = observations
            .groupBy { "${it.category}:${it.value.lowercase()}" }
            .mapValues { entry -> entry.value.maxByOrNull { it.observedAt }!! }
            .values

        val recommendations = mutableListOf<Recommendation>()

        latestByKey.forEach { observation ->
            when (observation.category) {
                "ACTION" -> {
                    val action = observation.value.lowercase()
                    val title = when {
                        action.contains("upgrade") -> "Review available upgrade"
                        action.contains("build") -> "Review available construction"
                        action.contains("claim") -> "Check whether a reward is ready"
                        action.contains("heal") -> "Review healing status"
                        else -> "Review detected action"
                    }
                    recommendations.add(
                        Recommendation(
                            "HIGH",
                            title,
                            "A possible action prompt appeared in a captured screen. Check its cost, requirements, and benefit before deciding.",
                            observation.value,
                            observation.observedAt
                        )
                    )
                }
                "TIMER" -> recommendations.add(
                    Recommendation(
                        "MEDIUM",
                        "Review colony timer",
                        "A countdown-like value was visible. Confirm what it belongs to before scheduling a reminder.",
                        observation.value,
                        observation.observedAt
                    )
                )
                "ACTIVITY" -> recommendations.add(
                    Recommendation(
                        "MEDIUM",
                        "Check active colony activity",
                        "Activity-related text was detected. Verify whether the march or gathering operation is still active.",
                        observation.value,
                        observation.observedAt
                    )
                )
                "RESOURCE" -> recommendations.add(
                    Recommendation(
                        "LOW",
                        "Review resource balance",
                        "A resource label was detected. Compare it with the cost of your intended upgrade before spending.",
                        observation.value,
                        observation.observedAt
                    )
                )
            }
        }

        val priorityOrder = mapOf("HIGH" to 0, "MEDIUM" to 1, "LOW" to 2)
        return recommendations
            .sortedWith(compareBy<Recommendation> { priorityOrder[it.priority] ?: 3 }
                .thenByDescending { it.observedAt })
            .take(12)
    }

    fun format(recommendations: List<Recommendation>): String {
        if (recommendations.isEmpty()) {
            return "No recommendations yet. Scan a colony screen to collect evidence."
        }
        return recommendations.joinToString("\n\n") { item ->
            "[${item.priority}] ${item.title}\n${item.reason}\nEvidence: ${item.evidence}"
        }
    }
}