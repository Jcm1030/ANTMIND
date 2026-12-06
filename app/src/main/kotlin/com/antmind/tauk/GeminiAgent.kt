package com.antmind.tauk

import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/** Small Gemini Developer API client. Calls must run off the main thread. */
object GeminiAgent {
    data class Proposal(val title: String, val priority: String, val reason: String, val verification: String)

    private const val MODEL = "gemini-3.5-flash-lite"

    fun testConnection(apiKey: String): String {
        return generate(apiKey, "Reply with exactly: ANTMIND GEMINI ONLINE")
    }

    fun generateColonyBriefing(
        apiKey: String,
        observations: List<ColonyDatabase.Observation>,
        tasks: List<ColonyDatabase.ColonyTask>
    ): String {
        val screenFacts = observations.take(35).joinToString("\n") {
            "- ${it.category}: ${it.value} (confidence: ${it.confidence})"
        }.ifBlank { "No screen observations recorded." }
        val taskFacts = tasks.filter { it.status == "OPEN" || it.status == "IN_PROGRESS" }
            .take(20).joinToString("\n") {
                "- [${it.priority}] ${it.title}: ${it.status}. ${it.details}"
            }.ifBlank { "No active tasks." }

        val prompt = """
            You are ANTMIND, a cautious colony strategy assistant for The Ants: Underground Kingdom.
            Analyze the supplied OCR observations and user task list. Treat OCR as uncertain evidence,
            never invent resource amounts, building levels, timers, or game state. Separate observed facts
            from assumptions. Give up to three useful priorities, explain why, and identify what the user
            should verify on the game screen. Do not claim to operate the game or execute actions.
            Any proposed interaction must be presented as a proposal requiring the user's approval.
            
            OBSERVATIONS:
            $screenFacts
            
            USER TASKS:
            $taskFacts
        """.trimIndent()
        return generate(apiKey, prompt)
    }

    fun generateColonyProposals(
        apiKey: String,
        observations: List<ColonyDatabase.Observation>,
        tasks: List<ColonyDatabase.ColonyTask>
    ): List<Proposal> {
        val facts = observations.take(40).joinToString("\\n") {
            "- ${it.category}: ${it.value} (confidence: ${it.confidence})"
        }.ifBlank { "No observations recorded." }
        val activeTasks = tasks.filter { it.status == "OPEN" || it.status == "IN_PROGRESS" }
            .take(20).joinToString("\\n") { "- ${it.title}: ${it.status}; ${it.details}" }
            .ifBlank { "No active tasks." }
        val prompt = """
            Analyze this colony evidence and return JSON only, with this exact shape:
            {"proposals":[{"title":"short action to consider","priority":"HIGH|MEDIUM|LOW","reason":"why this may help","verification":"what the player must verify in the game"}]}
            Return at most 3 proposals. Use only evidence below. Do not invent amounts, levels, timers,
            or game state. If evidence is insufficient, return {"proposals":[]}.
            These are advisory proposals only. Never include coordinates, tap instructions, or claims
            that an action was performed. The player must inspect the game and decide.

            OBSERVATIONS:
            $facts

            ACTIVE TASKS:
            $activeTasks
        """.trimIndent()
        val json = JSONObject(generate(apiKey, prompt, true))
        val array = json.optJSONArray("proposals") ?: return emptyList()
        val result = mutableListOf<Proposal>()
        for (index in 0 until minOf(array.length(), 3)) {
            val item = array.optJSONObject(index) ?: continue
            val title = item.optString("title").trim().take(100)
            val reason = item.optString("reason").trim().take(500)
            val verification = item.optString("verification").trim().take(400)
            val priority = item.optString("priority", "MEDIUM").uppercase()
            if (title.isBlank() || reason.isBlank()) continue
            result.add(Proposal(title, if (priority in setOf("HIGH", "MEDIUM", "LOW")) priority else "MEDIUM", reason, verification))
        }
        return result
    }

    private fun generate(apiKey: String, prompt: String, jsonMode: Boolean = false): String {
        require(apiKey.isNotBlank()) { "Save a Gemini API key first." }
        val endpoint = URL(
            "https://generativelanguage.googleapis.com/v1beta/models/" +
                MODEL + ":generateContent"
        )
        val connection = (endpoint.openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 15000
            readTimeout = 30000
            doOutput = true
            setRequestProperty("Content-Type", "application/json")
            setRequestProperty("x-goog-api-key", apiKey)
        }

        try {
            val body = JSONObject().apply {
                put("contents", JSONArray().put(JSONObject().apply {
                    put("parts", JSONArray().put(JSONObject().put("text", prompt)))
                }))
                put("generationConfig", JSONObject().apply {
                    put("temperature", 0.3)
                    put("maxOutputTokens", 700)
                    if (jsonMode) put("responseMimeType", "application/json")
                })
            }
            connection.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            val code = connection.responseCode
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            val response = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
            val json = JSONObject(response.ifBlank { "{}" })
            if (code !in 200..299) {
                val message = json.optJSONObject("error")?.optString("message")
                    ?: "Gemini request failed (HTTP $code)."
                throw IllegalStateException(message)
            }
            val candidates = json.optJSONArray("candidates")
                ?: throw IllegalStateException("Gemini returned no response candidates.")
            val parts = candidates.optJSONObject(0)?.optJSONObject("content")?.optJSONArray("parts")
                ?: throw IllegalStateException("Gemini response did not contain text.")
            val text = buildString {
                for (index in 0 until parts.length()) {
                    val part = parts.optJSONObject(index)
                    if (part != null) append(part.optString("text"))
                }
            }.trim()
            if (text.isBlank()) throw IllegalStateException("Gemini returned an empty response.")
            return text
        } finally {
            connection.disconnect()
        }
    }
}