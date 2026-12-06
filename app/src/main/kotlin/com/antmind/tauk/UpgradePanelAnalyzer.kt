package com.antmind.tauk

import com.google.mlkit.vision.text.Text

/**
 * Distinguishes the paid "Upgrade now" choice from the normal "Upgrade" choice.
 * This is detection-only: it never performs a gesture.
 */
object UpgradePanelAnalyzer {
    data class Detection(
        val status: String,
        val safeUpgradeX: Int?,
        val safeUpgradeY: Int?,
        val detail: String
    ) {
        fun toPayload(): String =
            listOf(status, safeUpgradeX?.toString() ?: "-", safeUpgradeY?.toString() ?: "-", detail)
                .joinToString("|")
    }

    private data class Label(val x: Float, val y: Float, val text: String)

    fun detect(result: Text, screenWidth: Int, screenHeight: Int): Detection? {
        if (screenWidth <= 0 || screenHeight <= 0) return null
        val labels = result.textBlocks.flatMap { it.lines }.mapNotNull { line ->
            val bounds = line.boundingBox ?: return@mapNotNull null
            val normalized = line.text.trim().lowercase()
                .replace(Regex("""[^a-z ]"""), " ")
                .replace(Regex("""\s+"""), " ")
                .trim()
            if (normalized != "upgrade" && normalized != "upgrade now") return@mapNotNull null
            Label(
                bounds.centerX().toFloat() / screenWidth,
                bounds.centerY().toFloat() / screenHeight,
                normalized
            )
        }

        val paid = labels.filter { it.text == "upgrade now" }
        val normal = labels.filter { it.text == "upgrade" }
        if (paid.isEmpty() && normal.isEmpty()) return null
        if (paid.isEmpty()) {
            return Detection(
                "UPGRADE_COMMAND_ONLY", null, null,
                "Upgrade command visible; open its details to inspect both upgrade choices."
            )
        }
        if (normal.isEmpty()) {
            return Detection(
                "PAID_OPTION_ONLY", null, null,
                "Upgrade now detected. Normal Upgrade option not yet verified; do not tap."
            )
        }

        val pairs = paid.flatMap { paidLabel ->
            normal.filter { normalLabel ->
                normalLabel.x > paidLabel.x + 0.04f &&
                    kotlin.math.abs(normalLabel.y - paidLabel.y) <= 0.16f
            }.map { paidLabel to it }
        }
        val selected = pairs.maxByOrNull { it.second.x }
        if (selected == null) {
            return Detection(
                "UPGRADE_CHOICES_AMBIGUOUS", null, null,
                "Both labels detected, but the normal Upgrade option is not clearly to the right of Upgrade now."
            )
        }

        val (paidLabel, normalLabel) = selected
        val x = (normalLabel.x * 100).toInt().coerceIn(0, 100)
        val y = (normalLabel.y * 100).toInt().coerceIn(0, 100)
        return Detection(
            "NORMAL_UPGRADE_CANDIDATE",
            x,
            y,
            "Paired choices detected: left Upgrade now (paid option) and right Upgrade (normal option). Candidate only; verify visually."
        )
    }

    fun fromPayload(payload: String): Detection? {
        val parts = payload.split("|", limit = 4)
        if (parts.size != 4) return null
        val status = parts[0]
        val x = parts[1].takeIf { it != "-" }?.toIntOrNull()
        val y = parts[2].takeIf { it != "-" }?.toIntOrNull()
        if (status !in setOf(
                "UPGRADE_COMMAND_ONLY", "PAID_OPTION_ONLY",
                "UPGRADE_CHOICES_AMBIGUOUS", "NORMAL_UPGRADE_CANDIDATE"
            )) return null
        if (status == "NORMAL_UPGRADE_CANDIDATE" && (x == null || y == null || x !in 0..100 || y !in 0..100)) return null
        return Detection(status, x, y, parts[3])
    }
}