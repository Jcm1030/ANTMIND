package com.antmind.tauk

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

/**
 * Local history of observations and user decisions.
 */
class ColonyDatabase(private val appContext: Context) :
    SQLiteOpenHelper(appContext.applicationContext, DATABASE_NAME, null, DATABASE_VERSION) {

    data class Observation(
        val category: String,
        val value: String,
        val confidence: String,
        val observedAt: Long
    )

    data class ApprovalRequest(
        val id: Long,
        val priority: String,
        val title: String,
        val reason: String,
        val evidence: String,
        val status: String,
        val createdAt: Long
    )

    data class ScheduledReminder(
        val id: Long,
        val title: String,
        val triggerAt: Long,
        val status: String
    )

    data class ColonyTask(
        val id: Long,
        val title: String,
        val category: String,
        val priority: String,
        val details: String,
        val status: String,
        val updatedAt: Long
    )

    data class ActionVerification(
        val requestId: Long,
        val title: String,
        val status: String,
        val updatedAt: Long
    )

    data class BuildingInventoryRow(
        val building: String,
        val level: Int,
        val count: Int,
        val lastSeen: Long
    )

    data class BuildingImageRow(
        val building: String,
        val level: Int,
        val imagePng: ByteArray,
        val lastSeen: Long
    )

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE observations (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                category TEXT NOT NULL,
                value TEXT NOT NULL,
                confidence TEXT NOT NULL,
                observed_at INTEGER NOT NULL
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX idx_observations_time ON observations(observed_at DESC)")
        db.execSQL("CREATE INDEX idx_observations_category ON observations(category)")
        createApprovalTable(db)
        createReminderTable(db)
        createTaskTable(db)
        createActionVerificationTable(db)
        createBuildingInventoryTable(db)
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) createApprovalTable(db)
        if (oldVersion < 3) createReminderTable(db)
        if (oldVersion < 4) createTaskTable(db)
        if (oldVersion < 5) createActionVerificationTable(db)
        if (oldVersion < 6) createBuildingInventoryTable(db)
        if (oldVersion == 6) db.execSQL("ALTER TABLE building_inventory ADD COLUMN image_png BLOB")
    }

    private fun createBuildingInventoryTable(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS building_inventory (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                building_name TEXT NOT NULL,
                level INTEGER NOT NULL,
                x_bucket INTEGER NOT NULL,
                y_bucket INTEGER NOT NULL,
                first_seen INTEGER NOT NULL,
                last_seen INTEGER NOT NULL,
                sightings INTEGER NOT NULL DEFAULT 1,
                image_png BLOB,
                UNIQUE(building_name, x_bucket, y_bucket)
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_building_inventory_name ON building_inventory(building_name, level)")
    }

    private fun createActionVerificationTable(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS action_verifications (
                request_id INTEGER PRIMARY KEY,
                status TEXT NOT NULL DEFAULT 'AWAITING',
                updated_at INTEGER NOT NULL,
                FOREIGN KEY(request_id) REFERENCES approval_requests(id)
            )
            """.trimIndent()
        )
    }

    private fun createTaskTable(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS colony_tasks (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                title TEXT NOT NULL,
                category TEXT NOT NULL,
                priority TEXT NOT NULL,
                details TEXT NOT NULL,
                status TEXT NOT NULL DEFAULT 'OPEN',
                created_at INTEGER NOT NULL,
                updated_at INTEGER NOT NULL
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_colony_tasks_status ON colony_tasks(status, updated_at DESC)")
    }

    private fun createReminderTable(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS scheduled_reminders (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                title TEXT NOT NULL,
                trigger_at INTEGER NOT NULL,
                status TEXT NOT NULL DEFAULT 'SCHEDULED',
                created_at INTEGER NOT NULL,
                completed_at INTEGER
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_reminders_time ON scheduled_reminders(status, trigger_at)")
    }

    private fun createApprovalTable(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS approval_requests (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                priority TEXT NOT NULL,
                title TEXT NOT NULL,
                reason TEXT NOT NULL,
                evidence TEXT NOT NULL,
                status TEXT NOT NULL DEFAULT 'PENDING',
                created_at INTEGER NOT NULL,
                decided_at INTEGER
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_approval_status ON approval_requests(status, created_at DESC)")
    }

    fun savePendingRequests(recommendations: List<ColonyTaskIntelligence.Recommendation>) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            for (item in recommendations) {
                val exists = db.query(
                    "approval_requests",
                    arrayOf("id"),
                    "title = ? AND evidence = ?",
                    arrayOf(item.title, item.evidence),
                    null, null, null, "1"
                ).use { it.moveToFirst() }

                if (!exists) {
                    val values = ContentValues().apply {
                        put("priority", item.priority)
                        put("title", item.title)
                        put("reason", item.reason)
                        put("evidence", item.evidence)
                        put("status", "PENDING")
                        put("created_at", item.observedAt)
                    }
                    db.insert("approval_requests", null, values)
                }
            }
            db.execSQL(
                "DELETE FROM approval_requests WHERE id NOT IN " +
                    "(SELECT id FROM approval_requests ORDER BY created_at DESC, id DESC LIMIT 200)"
            )
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    fun saveControlApprovalRequests(payloads: List<String>) {
        if (payloads.isEmpty()) return
        val db = writableDatabase
        db.beginTransaction()
        try {
            for (payload in payloads) {
                val parts = payload.split("|")
                if (parts.size != 5) continue
                val label = parts[0].trim().take(48)
                val action = label.lowercase()
                if (listOf("upgrade", "build", "claim", "heal", "train", "collect",
                        "confirm", "research", "accelerate", "gather").none { action.contains(it) }) continue
                val x = parts[1].toIntOrNull() ?: continue
                val y = parts[2].toIntOrNull() ?: continue
                val width = parts[3].toIntOrNull() ?: continue
                val height = parts[4].toIntOrNull() ?: continue
                val title = "Review game action: $label"
                val evidence = "Detected control center: $x% x, $y% y; estimated size: $width% x $height% of screen."
                val exists = db.query(
                    "approval_requests", arrayOf("id"),
                    "title = ? AND evidence = ?",
                    arrayOf(title, evidence), null, null, null, "1"
                ).use { it.moveToFirst() }
                if (!exists) {
                    val values = ContentValues().apply {
                        put("priority", "REVIEW")
                        put("title", title)
                        put("reason", "ANTMIND detected action text inside a colored screen region. Verify that this is the intended game control.")
                        put("evidence", evidence)
                        put("status", "PENDING")
                        put("created_at", System.currentTimeMillis())
                    }
                    db.insert("approval_requests", null, values)
                }
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    fun saveAiProposals(proposals: List<GeminiAgent.Proposal>): Int {
        if (proposals.isEmpty()) return 0
        val db = writableDatabase
        var saved = 0
        db.beginTransaction()
        try {
            for (proposal in proposals.take(3)) {
                val title = "AI recommendation: ${proposal.title.take(100)}"
                val evidence = "AI advisory only. No screen target or tap coordinates are attached. Player verification: ${proposal.verification}"
                val exists = db.query(
                    "approval_requests", arrayOf("id"),
                    "title = ? AND status = 'PENDING'",
                    arrayOf(title), null, null, null, "1"
                ).use { it.moveToFirst() }
                if (!exists) {
                    val values = ContentValues().apply {
                        put("priority", proposal.priority)
                        put("title", title)
                        put("reason", proposal.reason.take(500))
                        put("evidence", evidence.take(700))
                        put("status", "PENDING")
                        put("created_at", System.currentTimeMillis())
                    }
                    if (db.insert("approval_requests", null, values) > 0) saved++
                }
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        return saved
    }

    fun createUserProposal(title: String): Long {
        val cleanTitle = title.trim().take(120)
        if (cleanTitle.isBlank()) return -1L
        val values = ContentValues().apply {
            put("priority", "USER")
            put("title", "User proposal: $cleanTitle")
            put("reason", "Manually proposed by the user for review.")
            put("evidence", "User-created proposal. No screen target or tap coordinates are attached.")
            put("status", "PENDING")
            put("created_at", System.currentTimeMillis())
        }
        return writableDatabase.insert("approval_requests", null, values)
    }

    fun getRecentApprovalRequests(limit: Int = 30): List<ApprovalRequest> {
        val requests = mutableListOf<ApprovalRequest>()
        readableDatabase.query(
            "approval_requests",
            arrayOf("id", "priority", "title", "reason", "evidence", "status", "created_at"),
            null, null, null, null,
            "created_at DESC, id DESC",
            limit.coerceIn(1, 200).toString()
        ).use { cursor ->
            while (cursor.moveToNext()) {
                requests.add(
                    ApprovalRequest(
                        cursor.getLong(0), cursor.getString(1), cursor.getString(2),
                        cursor.getString(3), cursor.getString(4), cursor.getString(5),
                        cursor.getLong(6)
                    )
                )
            }
        }
        return requests
    }

    fun decideApprovalRequest(id: Long, approved: Boolean) {
        val values = ContentValues().apply {
            put("status", if (approved) "APPROVED" else "REJECTED")
            put("decided_at", System.currentTimeMillis())
        }
        writableDatabase.update(
            "approval_requests",
            values,
            "id = ? AND status = 'PENDING'",
            arrayOf(id.toString())
        )
    }

    fun markTapAwaitingVerification(requestId: Long) {
        val db = writableDatabase
        val isApprovedGameAction = db.query(
            "approval_requests", arrayOf("id"),
            "id = ? AND status = 'APPROVED' AND title LIKE 'Review game action:%'",
            arrayOf(requestId.toString()), null, null, null, "1"
        ).use { it.moveToFirst() }
        if (!isApprovedGameAction) return
        val values = ContentValues().apply {
            put("request_id", requestId)
            put("status", "AWAITING")
            put("updated_at", System.currentTimeMillis())
        }
        db.insertWithOnConflict(
            "action_verifications", null, values, SQLiteDatabase.CONFLICT_REPLACE
        )
    }

    fun recordTapOutcome(requestId: Long, outcome: String): Boolean {
        if (outcome !in setOf("SUCCESS", "FAILED", "UNCERTAIN")) return false
        val values = ContentValues().apply {
            put("status", outcome)
            put("updated_at", System.currentTimeMillis())
        }
        return writableDatabase.update(
            "action_verifications",
            values,
            "request_id = ? AND status = 'AWAITING'",
            arrayOf(requestId.toString())
        ) > 0
    }

    fun getLatestAwaitingVerification(): ActionVerification? {
        readableDatabase.rawQuery(
            """
            SELECT v.request_id, a.title, v.status, v.updated_at
            FROM action_verifications v
            INNER JOIN approval_requests a ON a.id = v.request_id
            WHERE v.status = 'AWAITING'
            ORDER BY v.updated_at DESC
            LIMIT 1
            """.trimIndent(), null
        ).use { cursor ->
            if (!cursor.moveToFirst()) return null
            return ActionVerification(
                cursor.getLong(0), cursor.getString(1),
                cursor.getString(2), cursor.getLong(3)
            )
        }
    }

    fun createReminder(title: String, triggerAt: Long): Long {
        val values = ContentValues().apply {
            put("title", title)
            put("trigger_at", triggerAt)
            put("status", "SCHEDULED")
            put("created_at", System.currentTimeMillis())
        }
        return writableDatabase.insert("scheduled_reminders", null, values)
    }

    fun getScheduledReminders(limit: Int = 30): List<ScheduledReminder> {
        val result = mutableListOf<ScheduledReminder>()
        readableDatabase.query(
            "scheduled_reminders",
            arrayOf("id", "title", "trigger_at", "status"),
            "status = 'SCHEDULED'",
            null, null, null,
            "trigger_at ASC",
            limit.coerceIn(1, 100).toString()
        ).use { cursor ->
            while (cursor.moveToNext()) {
                result.add(ScheduledReminder(
                    cursor.getLong(0), cursor.getString(1),
                    cursor.getLong(2), cursor.getString(3)
                ))
            }
        }
        return result
    }

    fun markReminderFired(id: Long) {
        val values = ContentValues().apply {
            put("status", "FIRED")
            put("completed_at", System.currentTimeMillis())
        }
        writableDatabase.update(
            "scheduled_reminders", values,
            "id = ? AND status = 'SCHEDULED'", arrayOf(id.toString())
        )
    }

    fun finishReminder(id: Long, completed: Boolean) {
        val values = ContentValues().apply {
            put("status", if (completed) "DONE" else "CANCELLED")
            put("completed_at", System.currentTimeMillis())
        }
        writableDatabase.update(
            "scheduled_reminders", values,
            "id = ? AND status = 'SCHEDULED'", arrayOf(id.toString())
        )
    }

    fun addColonyTask(title: String, category: String, priority: String, details: String): Long {
        val now = System.currentTimeMillis()
        val values = ContentValues().apply {
            put("title", title)
            put("category", category)
            put("priority", priority)
            put("details", details)
            put("status", "OPEN")
            put("created_at", now)
            put("updated_at", now)
        }
        return writableDatabase.insert("colony_tasks", null, values)
    }

    fun getColonyTasks(limit: Int = 50): List<ColonyTask> {
        val result = mutableListOf<ColonyTask>()
        readableDatabase.query(
            "colony_tasks",
            arrayOf("id", "title", "category", "priority", "details", "status", "updated_at"),
            null, null, null, null,
            "CASE status WHEN 'IN_PROGRESS' THEN 0 WHEN 'OPEN' THEN 1 ELSE 2 END, updated_at DESC",
            limit.coerceIn(1, 100).toString()
        ).use { cursor ->
            while (cursor.moveToNext()) {
                result.add(ColonyTask(
                    cursor.getLong(0), cursor.getString(1), cursor.getString(2),
                    cursor.getString(3), cursor.getString(4), cursor.getString(5),
                    cursor.getLong(6)
                ))
            }
        }
        return result
    }

    fun updateColonyTaskStatus(id: Long, status: String) {
        if (status !in setOf("OPEN", "IN_PROGRESS", "DONE", "DISMISSED")) return
        val values = ContentValues().apply {
            put("status", status)
            put("updated_at", System.currentTimeMillis())
        }
        writableDatabase.update("colony_tasks", values, "id = ?", arrayOf(id.toString()))
    }

    private fun saveBuildingCandidate(db: SQLiteDatabase, payload: String, now: Long, imagePng: ByteArray? = null) {
        val candidate = BuildingUpgradeScout.fromPayload(payload) ?: return
        val name = candidate.building.trim().lowercase()
        if (name.isBlank()) return
        // Five-percent screen buckets reduce duplicate OCR sightings of the same visible instance.
        val xBucket = (candidate.xPercent / 5).coerceIn(0, 20)
        val yBucket = (candidate.yPercent / 5).coerceIn(0, 20)
        val existingId = db.query(
            "building_inventory", arrayOf("id"),
            "building_name = ? AND x_bucket = ? AND y_bucket = ?",
            arrayOf(name, xBucket.toString(), yBucket.toString()),
            null, null, null, "1"
        ).use { cursor -> if (cursor.moveToFirst()) cursor.getLong(0) else null }

        if (existingId == null) {
            val values = ContentValues().apply {
                put("building_name", candidate.building.trim())
                put("level", candidate.level)
                put("x_bucket", xBucket)
                put("y_bucket", yBucket)
                put("first_seen", now)
                put("last_seen", now)
                put("sightings", 1)
                if (imagePng != null) put("image_png", imagePng)
            }
            db.insert("building_inventory", null, values)
        } else {
            val update = ContentValues().apply {
                put("level", candidate.level)
                put("last_seen", now)
                if (imagePng != null) put("image_png", imagePng)
            }
            db.update("building_inventory", update, "id = ?", arrayOf(existingId.toString()))
            db.execSQL("UPDATE building_inventory SET sightings = sightings + 1 WHERE id = ?", arrayOf(existingId))
        }
    }

    fun getRecentBuildingImages(limit: Int = 20): List<BuildingImageRow> {
        val result = mutableListOf<BuildingImageRow>()
        readableDatabase.query(
            "building_inventory",
            arrayOf("building_name", "level", "image_png", "last_seen"),
            "image_png IS NOT NULL", null, null, null,
            "last_seen DESC, id DESC", limit.coerceIn(1, 50).toString()
        ).use { cursor ->
            while (cursor.moveToNext()) {
                val bytes = cursor.getBlob(2) ?: continue
                result.add(BuildingImageRow(cursor.getString(0), cursor.getInt(1), bytes, cursor.getLong(3)))
            }
        }
        return result
    }

    fun getBuildingInventory(): List<BuildingInventoryRow> {
        val result = mutableListOf<BuildingInventoryRow>()
        readableDatabase.rawQuery(
            """
            SELECT building_name, level, COUNT(*), MAX(last_seen)
            FROM building_inventory
            GROUP BY building_name, level
            ORDER BY building_name COLLATE NOCASE, level
            """.trimIndent(), null
        ).use { cursor ->
            while (cursor.moveToNext()) {
                result.add(
                    BuildingInventoryRow(
                        cursor.getString(0), cursor.getInt(1),
                        cursor.getInt(2), cursor.getLong(3)
                    )
                )
            }
        }
        return result
    }

    fun saveInsights(
        insights: List<ColonyScreenAnalyzer.Insight>,
        buildingImages: Map<String, ByteArray> = emptyMap()
    ) {
        if (insights.isEmpty()) return
        val db = writableDatabase
        val now = System.currentTimeMillis()
        db.beginTransaction()
        try {
            for (insight in insights) {
                val values = ContentValues().apply {
                    put("category", insight.category)
                    put("value", insight.value)
                    put("confidence", insight.confidence)
                    put("observed_at", now)
                }
                db.insert("observations", null, values)
                if (insight.category == "BUILDING_INSTANCE") {
                    saveBuildingCandidate(db, insight.value, now, buildingImages[insight.value])
                }
            }
            db.execSQL(
                """
                DELETE FROM observations
                WHERE id NOT IN (
                    SELECT id FROM observations
                    ORDER BY observed_at DESC, id DESC
                    LIMIT $MAX_ROWS
                )
                """.trimIndent()
            )
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        cleanupStorageIfNeeded()
    }

    /** Keeps local history bounded and removes stale temporary cache files. */
    fun cleanupStorageIfNeeded(force: Boolean = false) {
        val prefs = appContext.getSharedPreferences("antmind_maintenance", Context.MODE_PRIVATE)
        val now = System.currentTimeMillis()
        val lastRun = prefs.getLong("last_cleanup_at", 0L)
        if (!force && now - lastRun < CLEANUP_INTERVAL_MS) return

        val db = writableDatabase
        db.beginTransaction()
        try {
            val pendingCutoff = now - PENDING_RETENTION_MS
            db.delete(
                "approval_requests",
                "status = 'PENDING' AND created_at < ? AND id NOT IN (SELECT request_id FROM action_verifications WHERE status = 'AWAITING')",
                arrayOf(pendingCutoff.toString())
            )
            db.execSQL(
                "DELETE FROM action_verifications WHERE status != 'AWAITING' AND request_id NOT IN (" +
                    "SELECT request_id FROM action_verifications ORDER BY updated_at DESC LIMIT 100)"
            )
            db.execSQL(
                "DELETE FROM approval_requests WHERE status != 'PENDING' AND id NOT IN (" +
                    "SELECT id FROM approval_requests WHERE status != 'PENDING' ORDER BY created_at DESC, id DESC LIMIT 200) " +
                    "AND id NOT IN (SELECT request_id FROM action_verifications WHERE status = 'AWAITING')"
            )
            db.execSQL(
                "DELETE FROM scheduled_reminders WHERE status != 'SCHEDULED' AND id NOT IN (" +
                    "SELECT id FROM scheduled_reminders WHERE status != 'SCHEDULED' ORDER BY created_at DESC, id DESC LIMIT 100)"
            )
            db.execSQL(
                "DELETE FROM colony_tasks WHERE status IN ('DONE', 'DISMISSED') AND id NOT IN (" +
                    "SELECT id FROM colony_tasks WHERE status IN ('DONE', 'DISMISSED') ORDER BY updated_at DESC, id DESC LIMIT 100)"
            )
            db.execSQL(
                "DELETE FROM observations WHERE id NOT IN (" +
                    "SELECT id FROM observations ORDER BY observed_at DESC, id DESC LIMIT $MAX_ROWS)"
            )
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }

        val cacheCutoff = now - CACHE_RETENTION_MS
        appContext.cacheDir.listFiles()?.forEach { file ->
            if (file.isFile && file.lastModified() < cacheCutoff) {
                try { file.delete() } catch (_: Exception) { }
            }
        }
        try {
            db.rawQuery("PRAGMA wal_checkpoint(TRUNCATE)", null).use { it.moveToFirst() }
        } catch (_: Exception) {
        }
        prefs.edit().putLong("last_cleanup_at", now).apply()
    }

    fun getRecentObservations(limit: Int = 20): List<Observation> {
        val safeLimit = limit.coerceIn(1, MAX_ROWS)
        val observations = mutableListOf<Observation>()
        readableDatabase.query(
            "observations",
            arrayOf("category", "value", "confidence", "observed_at"),
            null, null, null, null,
            "observed_at DESC, id DESC",
            safeLimit.toString()
        ).use { cursor ->
            while (cursor.moveToNext()) {
                observations.add(
                    Observation(
                        cursor.getString(0), cursor.getString(1),
                        cursor.getString(2), cursor.getLong(3)
                    )
                )
            }
        }
        return observations
    }

    companion object {
        private const val DATABASE_NAME = "antmind_colony.db"
        private const val DATABASE_VERSION = 7
        private const val MAX_ROWS = 500
        private const val CLEANUP_INTERVAL_MS = 30L * 60L * 1000L
        private const val PENDING_RETENTION_MS = 14L * 24L * 60L * 60L * 1000L
        private const val CACHE_RETENTION_MS = 7L * 24L * 60L * 60L * 1000L
    }
}