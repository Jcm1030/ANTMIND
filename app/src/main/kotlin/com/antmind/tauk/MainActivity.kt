package com.antmind.tauk

import android.app.Activity
import android.Manifest
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.graphics.Color
import android.graphics.BitmapFactory
import android.graphics.Typeface
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ImageView
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast

class MainActivity : Activity() {

    private val backgroundColor = Color.rgb(12, 20, 18)
    private val panelColor = Color.rgb(25, 42, 35)
    private val accentColor = Color.rgb(111, 210, 145)
    private val textColor = Color.rgb(235, 245, 238)
    private val mutedColor = Color.rgb(158, 184, 167)
    private val captureRequestCode = 7101
    private var ocrResultView: TextView? = null
    private var insightResultView: TextView? = null
    private var screenMapView: TextView? = null
    private var controlCandidatesView: TextView? = null
    private var historyResultView: TextView? = null
    private var recommendationsView: TextView? = null
    private var progressTrackerView: TextView? = null
    private var approvalContainer: LinearLayout? = null
    private var accessibilityStatusView: TextView? = null
    private var timerCandidateView: TextView? = null
    private var reminderTitleInput: EditText? = null
    private var reminderContainer: LinearLayout? = null
    private var taskSuggestionsContainer: LinearLayout? = null
    private var taskPlanContainer: LinearLayout? = null
    private var geminiResponseView: TextView? = null
    private var buildingImageContainer: LinearLayout? = null
    private lateinit var colonyDatabase: ColonyDatabase
    private var receiverRegistered = false

    private val ocrReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            val recognized = intent?.getStringExtra(ScreenCaptureService.EXTRA_TEXT).orEmpty()
            val workerRatio = intent?.getStringExtra(ScreenCaptureService.EXTRA_WORKER_RATIO)
            val screenLayout = intent?.getStringExtra(ScreenCaptureService.EXTRA_LAYOUT).orEmpty()
            val controls = intent?.getStringExtra(ScreenCaptureService.EXTRA_CONTROLS).orEmpty()
            val controlPayloads = intent?.getStringArrayListExtra(ScreenCaptureService.EXTRA_CONTROL_PAYLOADS) ?: arrayListOf()
            val buildingSightings = intent?.getStringArrayListExtra(ScreenCaptureService.EXTRA_BUILDING_SIGHTINGS) ?: arrayListOf()
            val upgradePanelPayload = intent?.getStringExtra(ScreenCaptureService.EXTRA_UPGRADE_PANEL)
            runOnUiThread {
                ocrResultView?.text = if (recognized.isBlank()) {
                    "No readable text detected yet. Keep the game screen visible."
                } else {
                    recognized
                }
                screenMapView?.text = screenLayout.ifBlank { "No screen map received yet." }
                controlCandidatesView?.text = controls.ifBlank { "No control candidates detected." }
                colonyDatabase.saveControlApprovalRequests(controlPayloads)
                val insights = ColonyScreenAnalyzer.analyze(recognized, workerRatio).toMutableList()
                buildingSightings.forEach { payload ->
                    val candidate = BuildingUpgradeScout.fromPayload(payload) ?: return@forEach
                    insights.add(
                        ColonyScreenAnalyzer.Insight(
                            "BUILDING_INSTANCE",
                            candidate.toPayload(),
                            "OCR name + level + screen position; verify"
                        )
                    )
                }
                upgradePanelPayload?.let { payload ->
                    val detection = UpgradePanelAnalyzer.fromPayload(payload) ?: return@let
                    insights.add(
                        ColonyScreenAnalyzer.Insight(
                            "UPGRADE_PANEL",
                            detection.toPayload(),
                            "OCR paired-choice detection; not a verified tap target"
                        )
                    )
                }
                insightResultView?.text = ColonyScreenAnalyzer.format(insights)
                // Building sightings are persisted directly by ScreenCaptureService on every OCR pass.
                colonyDatabase.saveInsights(insights.filter { it.category != "BUILDING_INSTANCE" })
                refreshObservationHistory()
                refreshRecommendations()
                refreshProgressTracker()
                refreshBuildingImageLibrary()
                refreshApprovalCenter()
                refreshSmartSchedule()
                refreshTaskPlanner()
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        colonyDatabase = ColonyDatabase(this)
        renderDashboard()
        val filter = IntentFilter(ScreenCaptureService.ACTION_RESULT)
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(ocrReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            @Suppress("DEPRECATION")
            registerReceiver(ocrReceiver, filter)
        }
        receiverRegistered = true
    }

    override fun onResume() {
        super.onResume()
        AntmindAccessibilityService.instance?.markAntmindDashboardVisible(true)
        refreshAccessibilityStatus()
        if (::colonyDatabase.isInitialized) refreshApprovalCenter()
    }

    override fun onPause() {
        AntmindAccessibilityService.instance?.markAntmindDashboardVisible(false)
        super.onPause()
    }

    override fun onDestroy() {
        if (receiverRegistered) {
            unregisterReceiver(ocrReceiver)
            receiverRegistered = false
        }
        if (::colonyDatabase.isInitialized) {
            colonyDatabase.close()
        }
        super.onDestroy()
    }

    private fun renderDashboard() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(28), dp(20), dp(20))
            setBackgroundColor(backgroundColor)
        }

        val scroll = ScrollView(this)
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        scroll.addView(content)

        val brand = TextView(this).apply {
            text = "ANTMIND"
            textSize = 30f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(textColor)
        }
        content.addView(brand)

        val subtitle = TextView(this).apply {
            text = "COLONY INTELLIGENCE SYSTEM"
            textSize = 11f
            letterSpacing = 0.16f
            setTextColor(accentColor)
            setPadding(0, dp(4), 0, dp(22))
        }
        content.addView(subtitle)

        content.addView(sectionTitle("GEMINI AI AGENT"))
        content.addView(bodyText("Connect your Gemini Developer API key. The key is encrypted with Android Keystore on this device. ANTMIND sends colony observations only when you request an AI briefing."))
        val geminiKeyInput = EditText(this).apply {
            hint = "Paste Gemini API key"
            inputType = android.text.InputType.TYPE_CLASS_TEXT or
                android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD
            setSingleLine(true)
            textSize = 14f
            setTextColor(textColor)
            setHintTextColor(mutedColor)
        }
        content.addView(geminiKeyInput)
        val saveGeminiKey = actionButton("SAVE GEMINI API KEY")
        saveGeminiKey.setOnClickListener {
            val key = geminiKeyInput.text?.toString().orEmpty().trim()
            if (key.isBlank()) {
                Toast.makeText(this, "Paste your Gemini API key first.", Toast.LENGTH_SHORT).show()
            } else {
                try {
                    GeminiKeyStore(this).save(key)
                    geminiKeyInput.text?.clear()
                    Toast.makeText(this, "Gemini key encrypted and saved on this device.", Toast.LENGTH_LONG).show()
                } catch (error: Exception) {
                    Toast.makeText(this, "Could not save key: ${error.message}", Toast.LENGTH_LONG).show()
                }
            }
        }
        content.addView(saveGeminiKey)

        val testGemini = actionButton("TEST GEMINI CONNECTION")
        testGemini.setOnClickListener {
            val key = try { GeminiKeyStore(this).read() } catch (error: Exception) { null }
            if (key.isNullOrBlank()) {
                Toast.makeText(this, "Save your Gemini API key first.", Toast.LENGTH_SHORT).show()
            } else {
                geminiResponseView?.text = "Connecting to Gemini…"
                Thread {
                    try {
                        val result = GeminiAgent.testConnection(key)
                        runOnUiThread {
                            geminiResponseView?.text = result
                            Toast.makeText(this, "Gemini connection successful.", Toast.LENGTH_SHORT).show()
                        }
                    } catch (error: Exception) {
                        runOnUiThread {
                            geminiResponseView?.text = "Connection failed: ${error.message}"
                        }
                    }
                }.start()
            }
        }
        content.addView(testGemini)

        val askGemini = actionButton("ASK GEMINI FOR COLONY BRIEFING")
        askGemini.setOnClickListener {
            val key = try { GeminiKeyStore(this).read() } catch (error: Exception) { null }
            if (key.isNullOrBlank()) {
                Toast.makeText(this, "Save your Gemini API key first.", Toast.LENGTH_SHORT).show()
            } else {
                val observations = colonyDatabase.getRecentObservations(100)
                val tasks = colonyDatabase.getColonyTasks(50)
                geminiResponseView?.text = "ANTMIND is analyzing your saved colony observations…"
                Thread {
                    try {
                        val result = GeminiAgent.generateColonyBriefing(key, observations, tasks)
                        runOnUiThread { geminiResponseView?.text = result }
                    } catch (error: Exception) {
                        runOnUiThread {
                            geminiResponseView?.text = "AI briefing failed: ${error.message}"
                        }
                    }
                }.start()
            }
        }
        content.addView(askGemini)

        val generateAiProposals = actionButton("GENERATE AI ACTION PROPOSALS")
        generateAiProposals.setOnClickListener {
            val key = try { GeminiKeyStore(this).read() } catch (error: Exception) { null }
            if (key.isNullOrBlank()) {
                Toast.makeText(this, "Save your Gemini API key first.", Toast.LENGTH_SHORT).show()
            } else {
                val observations = colonyDatabase.getRecentObservations(100)
                val tasks = colonyDatabase.getColonyTasks(50)
                geminiResponseView?.text = "Gemini is preparing advisory proposals…"
                generateAiProposals.isEnabled = false
                Thread {
                    try {
                        val proposals = GeminiAgent.generateColonyProposals(key, observations, tasks)
                        val saved = colonyDatabase.saveAiProposals(proposals)
                        runOnUiThread {
                            generateAiProposals.isEnabled = true
                            geminiResponseView?.text = if (proposals.isEmpty()) {
                                "No proposals generated. Capture more colony screens with useful resource, building, timer, or task information, then try again."
                            } else {
                                "Gemini generated ${proposals.size} advisory proposal(s); ${saved} new item(s) added to Approval Center.\\n\\n" +
                                    proposals.joinToString("\\n\\n") { "[${it.priority}] ${it.title}\\n${it.reason}\\nVerify: ${it.verification}" }
                            }
                            refreshApprovalCenter()
                            Toast.makeText(this, "AI proposals ready for your review.", Toast.LENGTH_SHORT).show()
                        }
                    } catch (error: Exception) {
                        runOnUiThread {
                            generateAiProposals.isEnabled = true
                            geminiResponseView?.text = "Proposal generation failed: ${error.message}"
                        }
                    }
                }.start()
            }
        }
        content.addView(generateAiProposals)

        geminiResponseView = TextView(this).apply {
            text = "Gemini agent is not connected yet."
            textSize = 13f
            setTextColor(textColor)
            setPadding(dp(14), dp(14), dp(14), dp(14))
            setBackgroundColor(panelColor)
        }
        content.addView(geminiResponseView)

        content.addView(sectionTitle("COLONY OVERVIEW"))
        content.addView(infoCard("COLONY STATUS", "Awaiting your first game scan"))
        content.addView(infoCard("RESOURCES", "No colony data recorded"))
        content.addView(infoCard("ACTIVE TASKS", "No tasks tracked yet"))

        content.addView(sectionTitle("SCREEN RECOGNITION"))
        content.addView(bodyText("Start a user-approved Android screen-sharing session. ANTMIND will read visible text locally on this device."))
        val startCapture = actionButton("START SCREEN RECOGNITION")
        startCapture.setOnClickListener { requestScreenCapture() }
        content.addView(startCapture)

        val stopCapture = actionButton("STOP SCREEN RECOGNITION")
        stopCapture.setOnClickListener {
            startService(Intent(this, ScreenCaptureService::class.java).apply {
                action = ScreenCaptureService.ACTION_STOP
            })
            Toast.makeText(this, "Screen recognition stopped", Toast.LENGTH_SHORT).show()
        }
        content.addView(stopCapture)

        content.addView(sectionTitle("LATEST RECOGNITION"))
        ocrResultView = TextView(this).apply {
            text = "No screen text captured yet."
            textSize = 13f
            setTextColor(textColor)
            setPadding(dp(14), dp(14), dp(14), dp(14))
            setBackgroundColor(panelColor)
        }
        content.addView(ocrResultView)

        content.addView(sectionTitle("SCREEN INSIGHTS"))
        insightResultView = TextView(this).apply {
            text = "Waiting for screen text to analyze."
            textSize = 13f
            setTextColor(textColor)
            setPadding(dp(14), dp(14), dp(14), dp(14))
            setBackgroundColor(panelColor)
        }
        content.addView(insightResultView)

        content.addView(sectionTitle("SCREEN MAP — POSITIONED LABELS"))
        content.addView(bodyText("ANTMIND groups recognized text by approximate screen position. Action labels are candidates only; icons and buttons are not yet semantically identified or tapped."))
        screenMapView = TextView(this).apply {
            text = "Waiting for a screen scan with visible text positions."
            textSize = 12f
            setTextColor(textColor)
            setPadding(dp(14), dp(14), dp(14), dp(14))
            setBackgroundColor(panelColor)
        }
        content.addView(screenMapView)

        content.addView(sectionTitle("VISUAL CONTROL CANDIDATES"))
        content.addView(bodyText("ANTMIND looks for recognized action words inside colored regions. Matching candidates are added to the Approval Center with approximate screen coordinates. Detection can be wrong; approval records your decision only and never taps the game."))
        controlCandidatesView = TextView(this).apply {
            text = "Waiting for visual control analysis."
            textSize = 12f
            setTextColor(textColor)
            setPadding(dp(14), dp(14), dp(14), dp(14))
            setBackgroundColor(panelColor)
        }
        content.addView(controlCandidatesView)

        content.addView(sectionTitle("COLONY OBSERVATION HISTORY"))
        historyResultView = TextView(this).apply {
            text = "No observations saved yet."
            textSize = 13f
            setTextColor(textColor)
            setPadding(dp(14), dp(14), dp(14), dp(14))
            setBackgroundColor(panelColor)
        }
        content.addView(historyResultView)
        refreshObservationHistory()

        content.addView(sectionTitle("RESOURCE & BUILDING TRACKER"))
        progressTrackerView = TextView(this).apply {
            text = "No colony progress recorded yet."
            textSize = 13f
            setTextColor(textColor)
            setPadding(dp(14), dp(14), dp(14), dp(14))
            setBackgroundColor(panelColor)
        }
        content.addView(progressTrackerView)
        refreshProgressTracker()

        content.addView(sectionTitle("BUILDING IMAGE LIBRARY"))
        content.addView(bodyText("Recent individual building crops saved in the local colony database. Images include the detected name and level label; verify the crop before relying on it."))
        buildingImageContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        content.addView(buildingImageContainer)
        refreshBuildingImageLibrary()

        content.addView(sectionTitle("COLONY RECOMMENDATIONS"))
        content.addView(bodyText("Suggestions are based only on observed screen text. Review them before taking any action."))
        recommendationsView = TextView(this).apply {
            text = "No recommendations yet."
            textSize = 13f
            setTextColor(textColor)
            setPadding(dp(14), dp(14), dp(14), dp(14))
            setBackgroundColor(panelColor)
        }
        content.addView(recommendationsView)
        refreshRecommendations()

        content.addView(sectionTitle("COLONY TASK PLANNER"))
        content.addView(bodyText("Suggestions are based on recent screen observations. Add only the tasks you want to track; update their status as you work."))
        content.addView(bodyText("SUGGESTED TASKS"))
        taskSuggestionsContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        content.addView(taskSuggestionsContainer)
        content.addView(bodyText("YOUR TASK PLAN"))
        taskPlanContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        content.addView(taskPlanContainer)
        refreshTaskPlanner()

        content.addView(sectionTitle("APPROVAL CENTER"))
        content.addView(bodyText("Create your own action proposal or review suggestions detected by ANTMIND. Approval records your decision; it does not execute a game action."))
        val proposalInput = EditText(this).apply {
            hint = "Describe an action to propose..."
            setSingleLine(true)
            textSize = 14f
            setTextColor(textColor)
            setHintTextColor(mutedColor)
        }
        content.addView(proposalInput)
        val proposeButton = actionButton("PROPOSE AN ACTION")
        proposeButton.setOnClickListener {
            val proposal = proposalInput.text?.toString().orEmpty()
            if (proposal.isBlank()) {
                Toast.makeText(this, "Enter an action to propose first.", Toast.LENGTH_SHORT).show()
            } else {
                colonyDatabase.createUserProposal(proposal)
                proposalInput.text?.clear()
                refreshApprovalCenter()
                Toast.makeText(this, "Proposal added to Approval Center.", Toast.LENGTH_SHORT).show()
            }
        }
        content.addView(proposeButton)
        approvalContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        content.addView(approvalContainer)
        refreshApprovalCenter()

        content.addView(sectionTitle("ACCESSIBILITY INTERACTION"))
        content.addView(bodyText("Enable ANTMIND in Android Accessibility settings only if you want individual approved taps. The service does nothing automatically. Android may display a persistent accessibility indicator."))
        accessibilityStatusView = bodyText("Accessibility service status: checking…")
        content.addView(accessibilityStatusView)
        val accessibilityButton = actionButton("OPEN ACCESSIBILITY SETTINGS")
        accessibilityButton.setOnClickListener {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        }
        content.addView(accessibilityButton)

        content.addView(sectionTitle("SMART SCHEDULE"))
        content.addView(bodyText("A detected countdown is only a timer candidate. Confirm its reminder title and schedule it yourself. Notifications do not control the game."))
        timerCandidateView = TextView(this).apply {
            text = "No countdown detected yet. Scan a game screen containing a visible timer."
            textSize = 13f
            setTextColor(textColor)
            setPadding(dp(14), dp(14), dp(14), dp(14))
            setBackgroundColor(panelColor)
        }
        content.addView(timerCandidateView)
        reminderTitleInput = EditText(this).apply {
            hint = "Reminder title (optional)"
            setSingleLine(true)
            setTextColor(textColor)
            setHintTextColor(mutedColor)
        }
        content.addView(reminderTitleInput)
        val scheduleButton = actionButton("SCHEDULE DETECTED TIMER")
        scheduleButton.setOnClickListener { scheduleDetectedTimer() }
        content.addView(scheduleButton)
        reminderContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        content.addView(reminderContainer)
        refreshSmartSchedule()

        content.addView(sectionTitle("FLOATING ASSISTANT"))
        content.addView(bodyText("Launch the movable ANTMIND panel over other apps. Android will ask you to grant display-over-other-apps permission."))
        val floatingButton = actionButton("ENABLE FLOATING ASSISTANT")
        floatingButton.setOnClickListener {
            if (Settings.canDrawOverlays(this)) {
                startService(Intent(this, FloatingAssistantService::class.java))
                Toast.makeText(this, "ANTMIND floating assistant started", Toast.LENGTH_SHORT).show()
            } else {
                val intent = Intent(
                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:$packageName")
                )
                startActivity(intent)
            }
        }
        content.addView(floatingButton)

        content.addView(sectionTitle("NEXT CAPABILITIES"))
        content.addView(infoCard("IMAGE RECOGNITION", "Next: identify game interface elements and icons"))
        content.addView(infoCard("TASK INTELLIGENCE", "Next: colony priorities, timers and recommendations"))
        content.addView(infoCard("ACTION APPROVAL", "Important decisions remain under your control"))

        val footer = TextView(this).apply {
            text = "ANTMIND • LOCAL-FIRST • BUILD 0.2"
            textSize = 10f
            setTextColor(mutedColor)
            gravity = Gravity.CENTER
            setPadding(0, dp(24), 0, dp(8))
        }
        content.addView(footer)

        collapseDashboardSections(content)
        root.addView(scroll, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            0,
            1f
        ))
        setContentView(root)
    }

    private fun refreshBuildingImageLibrary() {
        val container = buildingImageContainer ?: return
        container.removeAllViews()
        val images = colonyDatabase.getRecentBuildingImages(20)
        if (images.isEmpty()) {
            container.addView(bodyText("No building crops saved yet. Keep Screen Recognition active while a building name and level are visible."))
            return
        }
        images.forEach { item ->
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(10), dp(9), dp(10), dp(9))
                setBackgroundColor(panelColor)
            }
            val preview = ImageView(this).apply {
                val bitmap = BitmapFactory.decodeByteArray(item.imagePng, 0, item.imagePng.size)
                setImageBitmap(bitmap)
                scaleType = ImageView.ScaleType.CENTER_CROP
                contentDescription = "${item.building} level ${item.level} crop"
            }
            card.addView(preview, LinearLayout.LayoutParams(dp(112), dp(112)))
            val details = TextView(this).apply {
                text = "${item.building}  Lv.${item.level}\nSaved building crop\n${java.text.DateFormat.getTimeInstance().format(java.util.Date(item.lastSeen))}"
                textSize = 13f
                setTextColor(textColor)
                setPadding(dp(12), 0, 0, 0)
            }
            card.addView(details, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            val params = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
            params.bottomMargin = dp(8)
            container.addView(card, params)
        }
    }

    private fun refreshObservationHistory() {
        val history = colonyDatabase.getRecentObservations(20)
        historyResultView?.text = if (history.isEmpty()) {
            "No observations saved yet. Scan a game screen to build colony history."
        } else {
            history.joinToString("\\n") { observation ->
                val time = java.text.DateFormat.getTimeInstance(java.text.DateFormat.SHORT)
                    .format(java.util.Date(observation.observedAt))
                "• $time  ${observation.category}: ${observation.value}  [${observation.confidence}]"
            }
        }
    }

    private fun refreshProgressTracker() {
        val observations = colonyDatabase.getRecentObservations(500)
        val snapshot = ColonyProgressTracker.build(observations)
        progressTrackerView?.text = ColonyProgressTracker.format(snapshot)
    }

    private fun refreshRecommendations() {
        val observations = colonyDatabase.getRecentObservations(500)
        val recommendations = ColonyTaskIntelligence.generate(observations)
        recommendationsView?.text = ColonyTaskIntelligence.format(recommendations)
    }

    private fun refreshAccessibilityStatus() {
        val enabled = Settings.Secure.getString(
            contentResolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
        ).orEmpty()
        val component = "$packageName/${AntmindAccessibilityService::class.java.name}"
        val isEnabled = enabled.split(':').any { it.equals(component, ignoreCase = true) }
        accessibilityStatusView?.text = if (isEnabled) {
            if (AntmindAccessibilityService.instance != null) {
                "Accessibility service: ENABLED and connected."
            } else {
                "Accessibility service: ENABLED; waiting for Android to connect."
            }
        } else {
            "Accessibility service: DISABLED. Enable it in Android Settings to allow approved taps."
        }
    }

    private fun executeApprovedTap(request: ColonyDatabase.ApprovalRequest) {
        val match = Regex("center: (\\d+)% x, (\\d+)% y")
            .find(request.evidence)
        if (match == null) {
            Toast.makeText(
                this,
                "Approved. This proposal has no verified screen coordinates, so no tap was sent.",
                Toast.LENGTH_LONG
            ).show()
            return
        }

        val service = AntmindAccessibilityService.instance
        if (service == null) {
            Toast.makeText(
                this,
                "Approved, but Accessibility is not connected. Enable ANTMIND Accessibility first.",
                Toast.LENGTH_LONG
            ).show()
            return
        }

        val target = service.targetAppPackage()
        if (target.isNullOrBlank() || target == packageName ||
            target == "com.android.systemui"
        ) {
            Toast.makeText(
                this,
                "Approved, but no external game screen is identified. Return to the game and scan again.",
                Toast.LENGTH_LONG
            ).show()
            return
        }

        val x = match.groupValues[1].toInt()
        val y = match.groupValues[2].toInt()
        val sent = service.dispatchOneApprovedTap(x, y, target)
        Toast.makeText(
            this,
            if (sent) "Approved: one tap gesture sent to $target at $x%, $y%."
            else "Approved, but Android did not accept the tap gesture.",
            Toast.LENGTH_LONG
        ).show()
    }

    private fun refreshApprovalCenter() {
        val observations = colonyDatabase.getRecentObservations(500)
        val recommendations = ColonyTaskIntelligence.generate(observations)
        colonyDatabase.savePendingRequests(recommendations)

        val container = approvalContainer ?: return
        container.removeAllViews()
        val requests = colonyDatabase.getRecentApprovalRequests(30)
        if (requests.isEmpty()) {
            container.addView(bodyText("No proposals waiting. Scan a colony screen to generate reviewable tasks."))
            return
        }

        requests.forEach { request ->
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(14), dp(12), dp(14), dp(12))
                setBackgroundColor(panelColor)
            }
            val heading = TextView(this).apply {
                text = "[${request.priority}] ${request.title}"
                textSize = 14f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(accentColor)
            }
            val details = TextView(this).apply {
                text = "${request.reason}\nEvidence: ${request.evidence}\nStatus: ${request.status}"
                textSize = 12f
                setTextColor(textColor)
                setPadding(0, dp(7), 0, dp(8))
            }
            card.addView(heading)
            card.addView(details)

            if (request.status == "PENDING") {
                val actions = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.END
                }
                val approve = Button(this).apply {
                    text = "APPROVE"
                    isAllCaps = false
                    setOnClickListener {
                        colonyDatabase.decideApprovalRequest(request.id, true)
                        refreshApprovalCenter()
                        if (request.title.startsWith("Review game action:")) {
                            executeApprovedTap(request)
                        } else {
                            Toast.makeText(this@MainActivity, "Decision recorded: approved", Toast.LENGTH_SHORT).show()
                        }
                    }
                }
                val reject = Button(this).apply {
                    text = "REJECT"
                    isAllCaps = false
                    setOnClickListener {
                        colonyDatabase.decideApprovalRequest(request.id, false)
                        refreshApprovalCenter()
                        Toast.makeText(this@MainActivity, "Decision recorded: rejected", Toast.LENGTH_SHORT).show()
                    }
                }
                actions.addView(approve)
                actions.addView(reject)
                card.addView(actions)
            }
            val params = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
            params.bottomMargin = dp(9)
            container.addView(card, params)
        }
    }

    private fun refreshTaskPlanner() {
        val observations = colonyDatabase.getRecentObservations(500)
        val suggestions = ColonyActivityIntelligence.suggest(observations)
        val savedTasks = colonyDatabase.getColonyTasks(50)

        val suggestionContainer = taskSuggestionsContainer ?: return
        suggestionContainer.removeAllViews()
        val addable = suggestions.filter { suggestion ->
            savedTasks.none {
                it.title == suggestion.title && it.status != "DONE" && it.status != "DISMISSED"
            }
        }
        if (addable.isEmpty()) {
            suggestionContainer.addView(bodyText("No new task suggestions. Scan gathering, march, building, or action screens to refresh intelligence."))
        } else {
            addable.forEach { suggestion ->
                val card = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    setPadding(dp(12), dp(10), dp(12), dp(10))
                    setBackgroundColor(panelColor)
                }
                val heading = TextView(this).apply {
                    text = "[${suggestion.priority}] ${suggestion.title}"
                    textSize = 14f
                    typeface = Typeface.DEFAULT_BOLD
                    setTextColor(accentColor)
                }
                card.addView(heading)
                card.addView(bodyText("${suggestion.details}\nEvidence: ${suggestion.evidence}"))
                val add = Button(this).apply {
                    text = "ADD TO MY PLAN"
                    isAllCaps = false
                    setOnClickListener {
                        colonyDatabase.addColonyTask(
                            suggestion.title, suggestion.category,
                            suggestion.priority,
                            "${suggestion.details}\nEvidence: ${suggestion.evidence}"
                        )
                        refreshTaskPlanner()
                        Toast.makeText(this@MainActivity, "Task added to your plan", Toast.LENGTH_SHORT).show()
                    }
                }
                card.addView(add)
                val params = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                )
                params.bottomMargin = dp(8)
                suggestionContainer.addView(card, params)
            }
        }

        val planContainer = taskPlanContainer ?: return
        planContainer.removeAllViews()
        if (savedTasks.isEmpty()) {
            planContainer.addView(bodyText("Your task plan is empty. Add a suggestion above to begin."))
            return
        }
        savedTasks.forEach { task ->
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(12), dp(10), dp(12), dp(10))
                setBackgroundColor(panelColor)
            }
            val heading = TextView(this).apply {
                text = "[${task.priority}] ${task.title}"
                textSize = 14f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(accentColor)
            }
            card.addView(heading)
            card.addView(bodyText("${task.category} • ${task.status}\n${task.details}"))
            if (task.status != "DONE" && task.status != "DISMISSED") {
                val actions = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.END
                }
                val progress = Button(this).apply {
                    text = if (task.status == "IN_PROGRESS") "REOPEN" else "START"
                    isAllCaps = false
                    setOnClickListener {
                        colonyDatabase.updateColonyTaskStatus(
                            task.id,
                            if (task.status == "IN_PROGRESS") "OPEN" else "IN_PROGRESS"
                        )
                        refreshTaskPlanner()
                    }
                }
                val done = Button(this).apply {
                    text = "DONE"
                    isAllCaps = false
                    setOnClickListener {
                        colonyDatabase.updateColonyTaskStatus(task.id, "DONE")
                        refreshTaskPlanner()
                    }
                }
                val dismiss = Button(this).apply {
                    text = "DISMISS"
                    isAllCaps = false
                    setOnClickListener {
                        colonyDatabase.updateColonyTaskStatus(task.id, "DISMISSED")
                        refreshTaskPlanner()
                    }
                }
                actions.addView(progress)
                actions.addView(done)
                actions.addView(dismiss)
                card.addView(actions)
            }
            val params = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
            params.bottomMargin = dp(8)
            planContainer.addView(card, params)
        }
    }

    private fun scheduleDetectedTimer() {
        val timer = colonyDatabase.getRecentObservations(500)
            .firstOrNull { it.category == "TIMER" }?.value
        if (timer == null) {
            Toast.makeText(this, "Scan a screen with a visible countdown first", Toast.LENGTH_SHORT).show()
            return
        }
        val duration = ColonyTimerParser.durationMillis(timer)
        if (duration == null) {
            Toast.makeText(this, "Could not safely interpret timer: $timer", Toast.LENGTH_LONG).show()
            return
        }
        val triggerAt = System.currentTimeMillis() + duration
        val enteredTitle = reminderTitleInput?.text?.toString()?.trim().orEmpty()
        val title = enteredTitle.ifBlank { "Detected colony timer" }
        val id = colonyDatabase.createReminder(title, triggerAt)
        if (id <= 0L) {
            Toast.makeText(this, "Could not save reminder", Toast.LENGTH_SHORT).show()
            return
        }
        ReminderAlarmReceiver.schedule(this, id, title, triggerAt)
        reminderTitleInput?.setText("")
        refreshSmartSchedule()
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 7102)
        }
        Toast.makeText(this, "Reminder scheduled for the detected countdown", Toast.LENGTH_LONG).show()
    }

    private fun refreshSmartSchedule() {
        val observations = colonyDatabase.getRecentObservations(500)
        val timerObservation = observations.firstOrNull { it.category == "TIMER" }
        val timer = timerObservation?.value
        val duration = timer?.let { ColonyTimerParser.durationMillis(it) }
        timerCandidateView?.text = when {
            timer == null -> "No countdown detected yet. Scan a game screen containing a visible timer."
            duration == null -> "Detected text: $timer\nThis timer format could not be interpreted safely."
            else -> {
                val finish = java.text.DateFormat.getDateTimeInstance(
                    java.text.DateFormat.SHORT, java.text.DateFormat.SHORT
                ).format(java.util.Date(System.currentTimeMillis() + duration))
                "Detected countdown: $timer\nEstimated finish: $finish\nReview the screen before scheduling."
            }
        }

        val container = reminderContainer ?: return
        container.removeAllViews()
        val reminders = colonyDatabase.getScheduledReminders(30)
        if (reminders.isEmpty()) {
            container.addView(bodyText("No reminders scheduled."))
            return
        }
        reminders.forEach { reminder ->
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(12), dp(10), dp(12), dp(10))
                setBackgroundColor(panelColor)
            }
            val whenText = java.text.DateFormat.getDateTimeInstance(
                java.text.DateFormat.SHORT, java.text.DateFormat.SHORT
            ).format(java.util.Date(reminder.triggerAt))
            card.addView(bodyText("${reminder.title}\n$whenText"))
            val actions = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            val done = Button(this).apply {
                text = "DONE"
                isAllCaps = false
                setOnClickListener {
                    ReminderAlarmReceiver.cancel(this@MainActivity, reminder.id)
                    colonyDatabase.finishReminder(reminder.id, true)
                    refreshSmartSchedule()
                }
            }
            val cancel = Button(this).apply {
                text = "CANCEL"
                isAllCaps = false
                setOnClickListener {
                    ReminderAlarmReceiver.cancel(this@MainActivity, reminder.id)
                    colonyDatabase.finishReminder(reminder.id, false)
                    refreshSmartSchedule()
                }
            }
            actions.addView(done)
            actions.addView(cancel)
            card.addView(actions)
            val params = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
            params.bottomMargin = dp(8)
            container.addView(card, params)
        }
    }

    private fun requestScreenCapture() {
        val manager = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        startActivityForResult(manager.createScreenCaptureIntent(), captureRequestCode)
    }

    @Deprecated("Legacy activity result callback used for broad Android compatibility")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != captureRequestCode) return

        if (resultCode == RESULT_OK && data != null) {
            val serviceIntent = Intent(this, ScreenCaptureService::class.java).apply {
                action = ScreenCaptureService.ACTION_START
                putExtra(ScreenCaptureService.EXTRA_RESULT_CODE, resultCode)
                putExtra(ScreenCaptureService.EXTRA_RESULT_DATA, data)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                startForegroundService(serviceIntent)
            } else {
                startService(serviceIntent)
            }
            Toast.makeText(this, "Screen recognition started", Toast.LENGTH_SHORT).show()
        } else {
            Toast.makeText(this, "Screen capture permission was not granted", Toast.LENGTH_SHORT).show()
        }
    }

    private fun sectionTitle(value: String): TextView {
        return TextView(this).apply {
            text = "▸  $value"
            tag = "dashboard_section:$value"
            textSize = 12f
            typeface = Typeface.DEFAULT_BOLD
            letterSpacing = 0.08f
            setTextColor(accentColor)
            setPadding(0, dp(18), 0, dp(10))
            isClickable = true
            isFocusable = true
            setOnClickListener { toggleDashboardSection(this) }
        }
    }

    private fun collapseDashboardSections(content: LinearLayout) {
        var currentHeader = -1
        for (index in 0 until content.childCount) {
            val child = content.getChildAt(index)
            val isHeader = child.tag is String &&
                (child.tag as String).startsWith("dashboard_section:")
            if (isHeader) {
                if (currentHeader >= 0) setSectionChildrenVisible(content, currentHeader, index, false)
                currentHeader = index
                val label = (child.tag as String).removePrefix("dashboard_section:")
                val expandedByDefault = label in setOf(
                    "GEMINI AI AGENT", "COLONY OVERVIEW", "SCREEN RECOGNITION",
                    "APPROVAL CENTER", "FLOATING ASSISTANT"
                )
                (child as TextView).text = (if (expandedByDefault) "▾  " else "▸  ") + label
            }
        }
        if (currentHeader >= 0) setSectionChildrenVisible(content, currentHeader, content.childCount, false)
        for (index in 0 until content.childCount) {
            val child = content.getChildAt(index)
            val tag = child.tag as? String ?: continue
            if (!tag.startsWith("dashboard_section:")) continue
            val label = tag.removePrefix("dashboard_section:")
            val expanded = label in setOf(
                "GEMINI AI AGENT", "COLONY OVERVIEW", "SCREEN RECOGNITION",
                "APPROVAL CENTER", "FLOATING ASSISTANT"
            )
            var next = index + 1
            while (next < content.childCount && !(content.getChildAt(next).tag as? String).orEmpty().startsWith("dashboard_section:")) {
                content.getChildAt(next).visibility = if (expanded) View.VISIBLE else View.GONE
                next++
            }
        }
    }

    private fun toggleDashboardSection(header: TextView) {
        val parent = header.parent as? LinearLayout ?: return
        val index = parent.indexOfChild(header)
        val label = (header.tag as? String)?.removePrefix("dashboard_section:") ?: return
        val expanded = header.text.startsWith("▾")
        val visible = !expanded
        var next = index + 1
        while (next < parent.childCount) {
            val child = parent.getChildAt(next)
            if ((child.tag as? String).orEmpty().startsWith("dashboard_section:")) break
            child.visibility = if (visible) View.VISIBLE else View.GONE
            next++
        }
        header.text = (if (visible) "▾  " else "▸  ") + label
    }

    private fun setSectionChildrenVisible(parent: LinearLayout, start: Int, end: Int, visible: Boolean) {
        for (index in start + 1 until end) {
            parent.getChildAt(index).visibility = if (visible) View.VISIBLE else View.GONE
        }
    }

    private fun bodyText(value: String): TextView {
        return TextView(this).apply {
            text = value
            textSize = 14f
            setTextColor(mutedColor)
            setPadding(0, 0, 0, dp(12))
        }
    }

    private fun infoCard(title: String, detail: String): View {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(12), dp(14), dp(12))
            setBackgroundColor(panelColor)
        }
        val heading = TextView(this).apply {
            text = title
            textSize = 10f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(accentColor)
        }
        val value = TextView(this).apply {
            text = detail
            textSize = 14f
            setTextColor(textColor)
            setPadding(0, dp(5), 0, 0)
        }
        card.addView(heading)
        card.addView(value)
        val params = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        )
        params.bottomMargin = dp(9)
        card.layoutParams = params
        return card
    }

    private fun actionButton(label: String): Button {
        return Button(this).apply {
            text = label
            isAllCaps = false
            textSize = 14f
            setTextColor(Color.rgb(8, 24, 15))
            setBackgroundColor(accentColor)
            minHeight = dp(52)
        }
    }

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density).toInt()
}