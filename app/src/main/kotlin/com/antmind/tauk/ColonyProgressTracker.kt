package com.antmind.tauk

/**
 * Builds a compact progress snapshot from locally stored OCR observations.
 * OCR-derived values remain estimates until the user verifies them.
 */
object ColonyProgressTracker {

    data class ResourceSnapshot(
        val name: String,
        val amount: String,
        val observedAt: Long
    )

    data class BuildingSnapshot(
        val name: String,
        val level: String?,
        val observedAt: Long
    )

    data class Snapshot(
        val resources: List<ResourceSnapshot>,
        val buildings: List<BuildingSnapshot>
    )

    fun build(observations: List<ColonyDatabase.Observation>): Snapshot {
        val latestResources = linkedMapOf<String, ResourceSnapshot>()
        val latestBuildings = linkedMapOf<String, BuildingSnapshot>()

        observations.sortedBy { it.observedAt }.forEach { observation ->
            when (observation.category) {
                "RESOURCE" -> {
                    val parts = observation.value.split(":", limit = 2)
                    if (parts.size == 2 && !parts[1].contains("unclear", true)) {
                        val name = parts[0].trim()
                        latestResources[name] = ResourceSnapshot(
                            name, parts[1].trim(), observation.observedAt
                        )
                    }
                }
                "BUILDING" -> {
                    val name = observation.value.trim()
                    val old = latestBuildings[name]
                    latestBuildings[name] = BuildingSnapshot(
                        name, old?.level, observation.observedAt
                    )
                }
                "BUILDING_LEVEL" -> {
                    val match = Regex("""(?i)^(.+?):\s*level\s*(\d+)$""")
                        .find(observation.value)
                    if (match != null) {
                        val name = match.groupValues[1].trim()
                        latestBuildings[name] = BuildingSnapshot(
                            name, match.groupValues[2], observation.observedAt
                        )
                    }
                }
            }
        }

        return Snapshot(
            resources = latestResources.values.toList().takeLast(12),
            buildings = latestBuildings.values.toList().takeLast(20)
        )
    }

    fun format(snapshot: Snapshot): String {
        val lines = mutableListOf<String>()
        lines.add("RESOURCES")
        if (snapshot.resources.isEmpty()) {
            lines.add("No readable resource amounts yet.")
        } else {
            snapshot.resources.forEach {
                lines.add("• ${it.name}: ${it.amount}")
            }
        }

        lines.add("")
        lines.add("BUILDINGS")
        if (snapshot.buildings.isEmpty()) {
            lines.add("No building labels detected yet.")
        } else {
            snapshot.buildings.forEach {
                val level = it.level?.let { value -> " — Level $value" } ?: " — level not detected"
                lines.add("• ${it.name}$level")
            }
        }
        lines.add("")
        lines.add("OCR estimates only — verify values in the game.")
        return lines.joinToString("\n")
    }
}