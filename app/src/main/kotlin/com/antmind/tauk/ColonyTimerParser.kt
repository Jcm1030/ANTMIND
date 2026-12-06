package com.antmind.tauk

/** Converts a visible countdown into a duration. OCR context is intentionally not inferred. */
object ColonyTimerParser {
    fun durationMillis(value: String): Long? {
        val text = value.trim()
        val colon = Regex("""^(?:(\d{1,3}):)?(\d{1,2}):(\d{2})$""").matchEntire(text)
        if (colon != null) {
            val first = colon.groupValues[1].toLongOrNull()
            val middle = colon.groupValues[2].toLongOrNull() ?: return null
            val seconds = colon.groupValues[3].toLongOrNull() ?: return null
            val total = if (first != null) first * 3600L + middle * 60L + seconds
                else middle * 60L + seconds
            return total.takeIf { it > 0 }?.times(1000L)
        }
        val matches = Regex("""(?i)(\d+)\s*([dhms])""").findAll(text).toList()
        if (matches.isEmpty()) return null
        var totalSeconds = 0L
        for (match in matches) {
            val amount = match.groupValues[1].toLongOrNull() ?: return null
            val multiplier = when (match.groupValues[2].lowercase()) {
                "d" -> 86400L
                "h" -> 3600L
                "m" -> 60L
                else -> 1L
            }
            totalSeconds += amount * multiplier
        }
        return totalSeconds.takeIf { it > 0 }?.times(1000L)
    }
}