package com.antmind.tauk

import android.app.Service
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.graphics.Typeface
import android.os.IBinder
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast

class FloatingAssistantService : Service() {

    private lateinit var windowManager: WindowManager
    private var bubbleView: View? = null
    private var panelView: View? = null
    private var bubbleParams: WindowManager.LayoutParams? = null
    private var panelParams: WindowManager.LayoutParams? = null
    private var approvedTapDetails: TextView? = null
    private var confirmTapButton: Button? = null
    private var reviewedTapRequest: ColonyDatabase.ApprovalRequest? = null
    private var reviewedTargetPackage: String? = null
    private var targetMarkerView: View? = null
    private var actionCenterCounts: TextView? = null
    private var actionCenterLatest: TextView? = null
    private var floatingAiBriefing: TextView? = null
    private var verificationSummary: TextView? = null
    private var verificationActions: LinearLayout? = null
    private var upgradeControllerStatus: TextView? = null
    private var upgradeControllerButton: Button? = null
    private var buildingInventorySummary: TextView? = null
    private var panelBorderDrawable: GradientDrawable? = null
    private var bubbleBorderDrawable: GradientDrawable? = null
    private var panelBorderPulse = false
    private var lastUpgradeActionMessage: String? = null
    @Volatile private var upgradeControllerRunning = false
    private val actionCenterRefreshHandler = Handler(Looper.getMainLooper())
    private val panelGlowHandler = Handler(Looper.getMainLooper())
    private val panelGlowRunnable = object : Runnable {
        override fun run() {
            if (panelView == null && bubbleView == null) return
            updatePanelActivityIndicator()
            panelGlowHandler.postDelayed(this, 450)
        }
    }
    private val actionCenterRefreshRunnable = object : Runnable {
        override fun run() {
            if (panelView == null) return
            refreshActionCenterSummary()
            refreshActionVerification()
            refreshUpgradeController()
            refreshBuildingInventory()
            actionCenterRefreshHandler.postDelayed(this, 3000)
        }
    }

    private val dark = Color.rgb(15, 27, 22)
    private val panel = Color.rgb(28, 47, 38)
    private val green = Color.rgb(116, 220, 151)
    private val white = Color.rgb(239, 248, 241)

    override fun onCreate() {
        super.onCreate()
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        showBubble()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        return START_NOT_STICKY
    }

    private fun overlayParams(width: Int, height: Int): WindowManager.LayoutParams {
        return WindowManager.LayoutParams(
            width,
            height,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = dp(18)
            y = dp(150)
        }
    }

    private fun showBubble() {
        if (bubbleView != null) return

        val bubble = ImageView(this).apply {
            setImageBitmap(AntmindMascot.bitmap())
            scaleType = ImageView.ScaleType.CENTER_CROP
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(green)
            }
            // Draw the animated ring above the mascot image, not behind it.
            foreground = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.TRANSPARENT)
                setStroke(dp(2), white)
            }.also { bubbleBorderDrawable = it }
            clipToOutline = true
            elevation = dp(8).toFloat()
            contentDescription = "Open ANTMIND mascot assistant"
        }

        val params = overlayParams(dp(58), dp(58))
        params.flags = params.flags or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
        bubble.setOnClickListener { togglePanel() }

        bubble.setOnTouchListener(object : View.OnTouchListener {
            private var startX = 0
            private var startY = 0
            private var touchX = 0f
            private var touchY = 0f
            private var moved = false

            override fun onTouch(view: View, event: MotionEvent): Boolean {
                when (event.action) {
                    MotionEvent.ACTION_DOWN -> {
                        startX = params.x
                        startY = params.y
                        touchX = event.rawX
                        touchY = event.rawY
                        moved = false
                        return true
                    }
                    MotionEvent.ACTION_MOVE -> {
                        val dx = (event.rawX - touchX).toInt()
                        val dy = (event.rawY - touchY).toInt()
                        if (kotlin.math.abs(dx) + kotlin.math.abs(dy) > dp(5)) moved = true
                        params.x = startX + dx
                        params.y = startY + dy
                        windowManager.updateViewLayout(bubble, params)
                        return true
                    }
                    MotionEvent.ACTION_UP -> {
                        if (!moved) togglePanel()
                        return true
                    }
                }
                return false
            }
        })

        bubbleView = bubble
        bubbleParams = params
        windowManager.addView(bubble, params)
        panelGlowHandler.removeCallbacks(panelGlowRunnable)
        panelGlowHandler.postDelayed(panelGlowRunnable, 450)
    }

    private fun togglePanel() {
        if (panelView == null) showPanel() else hidePanel()
    }

    private fun showPanel() {
        if (panelView != null) return

        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(14), dp(16), dp(14))
            setBackgroundColor(dark)
            elevation = dp(12).toFloat()
        }

        val headerRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, dp(8))
        }
        val header = TextView(this).apply {
            text = "ANTMIND  •  ASSISTANT"
            textSize = 14f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(green)
        }
        headerRow.addView(header, LinearLayout.LayoutParams(0, dp(44), 1f))
        headerRow.addView(Button(this).apply {
            text = "×"
            textSize = 20f
            isAllCaps = false
            minWidth = dp(48)
            setOnClickListener { hidePanel() }
        }, LinearLayout.LayoutParams(dp(52), dp(44)))
        container.addView(headerRow)
        container.addView(createCompactColonyStatus())
        container.addView(createUpgradeControllerCard())
        container.addView(actionRow("SCAN NEXT AREA", "Works only while The Ants is foreground") {
            val accessibility = AntmindAccessibilityService.instance
            val expectedPackage = accessibility?.targetAppPackage()
            if (accessibility == null || expectedPackage.isNullOrBlank()) {
                Toast.makeText(this, "Open the game and enable ANTMIND accessibility first.", Toast.LENGTH_LONG).show()
            } else {
                hideOverlayForTap()
                val sent = accessibility.dispatchOneScroll(expectedPackage)
                Handler(Looper.getMainLooper()).postDelayed({ showBubble() }, 900)
                if (!sent) Toast.makeText(this, "Scroll gesture was not dispatched.", Toast.LENGTH_SHORT).show()
            }
        })
        container.addView(actionRow("CLOSE", "Return to the floating icon") { hidePanel() })

        val borderDrawable = GradientDrawable().apply {
            setColor(dark)
            cornerRadius = dp(16).toFloat()
            setStroke(dp(2), Color.rgb(67, 115, 83))
        }
        panelBorderDrawable = borderDrawable
        val scrollView = ScrollView(this).apply {
            isFillViewport = true
            overScrollMode = View.OVER_SCROLL_IF_CONTENT_SCROLLS
            background = borderDrawable
            clipToOutline = true
            addView(container, FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT
            ))
        }
        val screenHeight = resources.displayMetrics.heightPixels
        val maxPanelHeight = (screenHeight * 0.42f).toInt().coerceAtLeast(dp(190))
        val params = overlayParams(dp(280), maxPanelHeight)
        val bubble = bubbleParams
        if (bubble != null) {
            params.x = bubble.x.coerceIn(0, (resources.displayMetrics.widthPixels - dp(280)).coerceAtLeast(0))
            params.y = (bubble.y + dp(64)).coerceIn(dp(8), (screenHeight - maxPanelHeight - dp(8)).coerceAtLeast(dp(8)))
        }
        panelView = scrollView
        panelParams = params
        windowManager.addView(scrollView, params)
        updatePanelActivityIndicator()
        panelGlowHandler.removeCallbacks(panelGlowRunnable)
        panelGlowHandler.postDelayed(panelGlowRunnable, 700)
        actionCenterRefreshHandler.removeCallbacks(actionCenterRefreshRunnable)
        actionCenterRefreshHandler.postDelayed(actionCenterRefreshRunnable, 3000)
    }

    private fun createCompactColonyStatus(): View {
        val database = ColonyDatabase(this)
        val inventory = try {
            database.getBuildingInventory()
        } finally {
            database.close()
        }
        val types = inventory.map { it.building }.distinct().size
        val instances = inventory.sumOf { it.count }
        val lowest = inventory.minByOrNull { it.level }
        val gameVisible = AntmindAccessibilityService.instance?.isTheAntsForeground() == true
        return TextView(this).apply {
            text = if (!gameVisible) {
                "Paused • open The Ants to scan or manage buildings"
            } else if (inventory.isEmpty()) {
                "Inventory: waiting for game scans"
            } else {
                "Inventory: ${types} types • ${instances} observed" +
                    (lowest?.let { " • Lowest ${it.building} Lv.${it.level}" } ?: "")
            }
            textSize = 12f
            setTextColor(white)
            setPadding(dp(10), dp(10), dp(10), dp(10))
            background = GradientDrawable().apply {
                setColor(panel)
                cornerRadius = dp(9).toFloat()
            }
            maxLines = 2
            ellipsize = android.text.TextUtils.TruncateAt.END
        }
    }

    private fun createColonyBriefing(): View {
        val database = ColonyDatabase(this)
        val pending: Int
        val openTasks: Int
        val latestObservation: ColonyDatabase.Observation?
        val latestWorkerObservation: ColonyDatabase.Observation?
        val latestUpgradePanelObservation: ColonyDatabase.Observation?
        val buildingCandidates: List<BuildingUpgradeScout.Candidate>
        try {
            pending = database.getRecentApprovalRequests(200).count { it.status == "PENDING" }
            openTasks = database.getColonyTasks(100).count {
                it.status == "OPEN" || it.status == "IN_PROGRESS"
            }
            latestObservation = database.getRecentObservations(1).firstOrNull()
            val recentObservations = database.getRecentObservations(500)
            latestWorkerObservation = recentObservations.firstOrNull {
                it.category == "WORKERS_AVAILABLE"
            }
            latestUpgradePanelObservation = recentObservations.firstOrNull {
                it.category == "UPGRADE_PANEL"
            }
            buildingCandidates = recentObservations
                .filter { it.category == "BUILDING_INSTANCE" }
                .mapNotNull { BuildingUpgradeScout.fromPayload(it.value) }
                .distinctBy { it.toPayload() }
                .take(8)
        } finally {
            database.close()
        }
        val scanStatus = latestObservation?.let {
            val ageMinutes = ((System.currentTimeMillis() - it.observedAt).coerceAtLeast(0L) / 60000L)
            if (ageMinutes == 0L) "Just now" else "${ageMinutes}m ago"
        } ?: "No scan yet"
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(10), dp(12), dp(10))
            background = GradientDrawable().apply {
                setColor(panel)
                cornerRadius = dp(10).toFloat()
            }
            addView(TextView(this@FloatingAssistantService).apply {
                text = "COLONY BRIEFING"
                textSize = 11f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(green)
            })
            addView(TextView(this@FloatingAssistantService).apply {
                val buildingSummary = if (buildingCandidates.isEmpty()) {
                    "Upgrade scout: scan building screens"
                } else {
                    "Visible building instances:\n" + buildingCandidates.joinToString("\n") {
                        "• ${it.building} Lv.${it.level}"
                    }
                }
                val workerSummary = latestWorkerObservation?.value?.let { "Workers: $it" }
                    ?: "Workers: scan crossed-tools panel"
                val upgradeSummary = latestUpgradePanelObservation?.let { observation ->
                    val age = System.currentTimeMillis() - observation.observedAt
                    val detection = UpgradePanelAnalyzer.fromPayload(observation.value)
                    if (age > 30_000L || detection == null) "Upgrade panel: rescan details"
                    else when (detection.status) {
                        "NORMAL_UPGRADE_CANDIDATE" -> "Upgrade panel: normal Upgrade option detected — verify"
                        "UPGRADE_COMMAND_ONLY" -> "Upgrade panel: open Upgrade details"
                        "PAID_OPTION_ONLY" -> "Upgrade panel: Diamond option seen; normal option not found"
                        else -> "Upgrade panel: choices unclear; do not tap"
                    }
                } ?: "Upgrade panel: open a building and inspect Upgrade"
                text = "Tasks: $openTasks  •  Waiting: $pending\nLast scan: $scanStatus\n$buildingSummary\n$workerSummary\n$upgradeSummary"
                textSize = 12f
                setTextColor(white)
                maxLines = 7
                setPadding(0, dp(4), 0, 0)
            })
        }
    }

    private fun createActionCenterSummary(): View {
        val summary = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(10), dp(12), dp(10))
            background = GradientDrawable().apply {
                setColor(panel)
                cornerRadius = dp(10).toFloat()
                setStroke(dp(1), Color.rgb(65, 104, 79))
            }
            addView(TextView(this@FloatingAssistantService).apply {
                text = "ACTION CENTER SUMMARY"
                textSize = 11f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(green)
            })
        }
        actionCenterCounts = TextView(this).apply {
            textSize = 11f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(white)
            setPadding(0, dp(6), 0, dp(5))
        }
        summary.addView(actionCenterCounts)
        actionCenterLatest = TextView(this).apply {
            textSize = 11f
            setTextColor(Color.LTGRAY)
            maxLines = 2
            ellipsize = android.text.TextUtils.TruncateAt.END
            setPadding(0, dp(2), 0, 0)
        }
        summary.addView(actionCenterLatest)
        summary.addView(Button(this).apply {
            text = "OPEN ACTION CENTER"
            isAllCaps = false
            textSize = 11f
            setOnClickListener {
                val launch = packageManager.getLaunchIntentForPackage(packageName)
                launch?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                if (launch != null) startActivity(launch)
            }
        })
        refreshActionCenterSummary()
        return summary
    }

    private fun refreshActionCenterSummary() {
        val database = ColonyDatabase(this)
        val requests = try {
            database.getRecentApprovalRequests(200)
        } finally {
            database.close()
        }
        val pending = requests.count { it.status == "PENDING" }
        val approved = requests.count { it.status == "APPROVED" }
        val rejected = requests.count { it.status == "REJECTED" }
        val latestPending = requests.filter { it.status == "PENDING" }.take(2)

        actionCenterCounts?.text =
            "Waiting $pending  •  Approved $approved  •  Rejected $rejected"
        actionCenterLatest?.text = if (latestPending.isEmpty()) {
            "Nothing needs review."
        } else {
            "Next: ${latestPending.first().title.removePrefix("Review game action:").removePrefix("AI recommendation:").trim()}"
        }
    }

    private fun createBuildingInventoryCard(): View {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(10), dp(12), dp(10))
            background = GradientDrawable().apply {
                setColor(panel)
                cornerRadius = dp(10).toFloat()
            }
        }
        card.addView(TextView(this).apply {
            text = "BUILDING INVENTORY • DATABASE"
            textSize = 11f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(green)
        })
        buildingInventorySummary = TextView(this).apply {
            textSize = 11f
            setTextColor(white)
            setPadding(0, dp(6), 0, dp(4))
        }
        card.addView(buildingInventorySummary)
        refreshBuildingInventory()
        return card
    }

    private fun refreshBuildingInventory() {
        val output = buildingInventorySummary ?: return
        val database = ColonyDatabase(this)
        val inventory = try {
            database.getBuildingInventory()
        } finally {
            database.close()
        }
        if (inventory.isEmpty()) {
            output.text = "No building records yet. Scan visible building names and levels."
            return
        }
        val total = inventory.sumOf { it.count }
        val lowest = inventory.minByOrNull { it.level }
        val lines = inventory.take(12).map {
            "• ${it.building} Lv.${it.level} ×${it.count}"
        }
        output.text = "Observed instances: $total\n" +
            lines.joinToString("\n") +
            (if (inventory.size > 12) "\n…and ${inventory.size - 12} more entries" else "") +
            (lowest?.let { "\nLowest recorded: ${it.building} Lv.${it.level}" } ?: "") +
            "\nCounts are observed locations, not confirmed colony totals."
    }

    private fun createUpgradeControllerCard(): View {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(10), dp(12), dp(10))
            background = GradientDrawable().apply {
                setColor(panel)
                cornerRadius = dp(10).toFloat()
                setStroke(dp(1), Color.rgb(91, 133, 94))
            }
        }
        card.addView(TextView(this).apply {
            text = "BUILDING UPGRADE CONTROLLER"
            textSize = 11f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(green)
        })
        upgradeControllerStatus = TextView(this).apply {
            text = lastUpgradeActionMessage ?: "Ready"
            textSize = 11f
            maxLines = 2
            ellipsize = android.text.TextUtils.TruncateAt.END
            setTextColor(white)
            setPadding(0, dp(4), 0, dp(4))
        }
        card.addView(upgradeControllerStatus)
        upgradeControllerButton = Button(this).apply {
            text = if (upgradeControllerRunning) "STOP" else "UPGRADE BUILDINGS"
            isAllCaps = false
            setOnClickListener {
                if (upgradeControllerRunning) {
                    upgradeControllerRunning = false
                    refreshUpgradeController()
                } else {
                    runOneVerifiedBuildingUpgrade()
                }
            }
        }
        card.addView(upgradeControllerButton)
        refreshUpgradeController()
        return card
    }

    /**
     * Phase 25: one automatic, guarded tap of the normal Upgrade option.
     * The player starts each cycle; the controller never chooses "Upgrade now".
     */
    private fun runOneVerifiedBuildingUpgrade() {
        val foreground = AntmindAccessibilityService.instance
        if (foreground?.isTheAntsForeground() != true) {
            upgradeControllerStatus?.text = "Paused • The Ants is not on screen"
            Toast.makeText(this, "Open The Ants first. ANTMIND only works inside that game.", Toast.LENGTH_LONG).show()
            return
        }
        val database = ColonyDatabase(this)
        val observations = try {
            database.getRecentObservations(200)
        } finally {
            database.close()
        }
        val now = System.currentTimeMillis()
        val worker = observations.firstOrNull { it.category == "WORKERS_AVAILABLE" }
        val workerAge = worker?.let { now - it.observedAt } ?: Long.MAX_VALUE
        val workerMatch = worker?.value?.let {
            Regex("(?i)busy\\s*:\\s*(\\d+)\\s*/\\s*total\\s*:\\s*(\\d+)").find(it)
        }
        val busy = workerMatch?.groupValues?.getOrNull(1)?.toIntOrNull()
        val total = workerMatch?.groupValues?.getOrNull(2)?.toIntOrNull()
        if (busy == null || total == null || total <= 0 || busy >= total || busy > total || workerAge !in 0..15_000L) {
            upgradeControllerStatus?.text =
                "BLOCKED • Worker count missing, stale, or no workers available. Rescan the crossed-tools counter."
            Toast.makeText(this, "Upgrade blocked: verify available workers first.", Toast.LENGTH_LONG).show()
            return
        }

        // Prefer selecting the lowest-level visible building instance first.
        // Every candidate must come from a recent OCR frame with its own coordinates.
        val lowestBuilding = observations
            .asSequence()
            .filter { it.category == "BUILDING_INSTANCE" && now - it.observedAt in 0..8_000L }
            .mapNotNull { observation ->
                BuildingUpgradeScout.fromPayload(observation.value)?.let { candidate ->
                    Triple(candidate, observation.observedAt, observation.confidence)
                }
            }
            .minWithOrNull(
                compareBy<Triple<BuildingUpgradeScout.Candidate, Long, String>> { it.first.level }
                    .thenByDescending { it.second }
            )?.first

        val panelObservation = observations.firstOrNull { it.category == "UPGRADE_PANEL" }
        val panelAge = panelObservation?.let { now - it.observedAt } ?: Long.MAX_VALUE
        val detection = panelObservation?.let { UpgradePanelAnalyzer.fromPayload(it.value) }
        val targetX: Int
        val targetY: Int
        val actionDescription: String
        if (lowestBuilding != null) {
            targetX = lowestBuilding.xPercent
            targetY = lowestBuilding.yPercent
            actionDescription = "SELECT LOWEST • ${lowestBuilding.building} Lv.${lowestBuilding.level}"
            // OCR supplies the label center, not the clickable building body.
            // Preview it rather than sending a misleading tap to the label.
            lastUpgradeActionMessage =
                "TARGET PREVIEW • ${lowestBuilding.building} Lv.${lowestBuilding.level}. Yellow marker shows the OCR label position; tap paused until target is calibrated."
            upgradeControllerStatus?.text = lastUpgradeActionMessage
            showTargetMarker(targetX, targetY)
            hidePanelForTargetPreview()
            Handler(Looper.getMainLooper()).postDelayed({ showBubble() }, 2600)
            Toast.makeText(this, lastUpgradeActionMessage, Toast.LENGTH_LONG).show()
            return
        } else if (
            detection?.status == "NORMAL_UPGRADE_CANDIDATE" &&
            detection.safeUpgradeX != null && detection.safeUpgradeY != null &&
            panelAge in 0..8_000L
        ) {
            targetX = detection.safeUpgradeX
            targetY = detection.safeUpgradeY
            actionDescription = "NORMAL UPGRADE • verified paired option"
        } else {
            upgradeControllerStatus?.text =
                "BLOCKED • No fresh building name + level, or verified normal Upgrade option. Scan the game again."
            Toast.makeText(this, "No fresh lowest-level building found. Scan the game screen.", Toast.LENGTH_LONG).show()
            return
        }

        val accessibility = AntmindAccessibilityService.instance
        val targetPackage = accessibility?.targetAppPackage()
        if (accessibility == null || targetPackage.isNullOrBlank() || targetPackage == packageName) {
            upgradeControllerStatus?.text = "BLOCKED • Game target is not confirmed. Return to the game and retry."
            Toast.makeText(this, "Open the game and enable ANTMIND accessibility.", Toast.LENGTH_LONG).show()
            return
        }

        upgradeControllerRunning = true
        upgradeControllerStatus?.text = "SENDING ONE TAP • $actionDescription • Workers ${busy}/${total} busy."
        hideOverlayForTap()
        val sent = accessibility.dispatchOneApprovedTap(targetX, targetY, targetPackage)
        upgradeControllerRunning = false
        lastUpgradeActionMessage = if (sent) {
            "$actionDescription • Android sent the tap. Check the game to confirm it selected the building."
        } else {
            "TAP NOT SENT • Reopen the game and scan again."
        }
        Handler(Looper.getMainLooper()).postDelayed({
            showBubble()
        }, 1800)
        Toast.makeText(
            this,
            lastUpgradeActionMessage,
            Toast.LENGTH_LONG
        ).show()
    }

    // The game HUD ratio is busy workers / total workers: 4/4 means none free.
    private fun refreshUpgradeController() {
        val statusView = upgradeControllerStatus ?: return
        val button = upgradeControllerButton
        val database = ColonyDatabase(this)
        val observation = try {
            database.getRecentObservations(100).firstOrNull { it.category == "WORKERS_AVAILABLE" }
        } finally {
            database.close()
        }
        val ageMs = observation?.let { (System.currentTimeMillis() - it.observedAt).coerceAtLeast(0L) } ?: Long.MAX_VALUE
        val match = observation?.value?.let {
            Regex("(?i)busy\\s*:\\s*(\\d+)\\s*/\\s*total\\s*:\\s*(\\d+)").find(it)
        }
        val busy = match?.groupValues?.getOrNull(1)?.toIntOrNull()
        val total = match?.groupValues?.getOrNull(2)?.toIntOrNull()
        val gameVisible = AntmindAccessibilityService.instance?.isTheAntsForeground() == true
        val valid = busy != null && total != null && total > 0 && busy <= total && ageMs <= 15_000L
        if (!gameVisible || (upgradeControllerRunning && (!valid || busy == total))) upgradeControllerRunning = false
        statusView.text = when {
            !gameVisible -> "Paused • Open The Ants"
            lastUpgradeActionMessage?.startsWith("TARGET PREVIEW") == true -> "Target preview shown"
            !valid -> "Waiting for worker scan"
            busy == total -> "Paused • No workers"
            upgradeControllerRunning -> "Working • ${total!! - busy!!} workers free"
            else -> "Ready • ${total!! - busy!!} workers free"
        }
        button?.text = if (upgradeControllerRunning) "STOP" else "UPGRADE BUILDINGS"
        button?.isEnabled = gameVisible || upgradeControllerRunning
    }

    private fun createActionVerificationCard(): View {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(10), dp(8), dp(10), dp(8))
            background = GradientDrawable().apply {
                setColor(panel)
                cornerRadius = dp(10).toFloat()
            }
        }
        card.addView(TextView(this).apply {
            text = "VERIFY LAST ACTION"
            textSize = 11f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(green)
        })
        verificationSummary = TextView(this).apply {
            textSize = 11f
            setTextColor(white)
            maxLines = 2
            ellipsize = android.text.TextUtils.TruncateAt.END
            setPadding(0, dp(5), 0, dp(5))
        }
        card.addView(verificationSummary)
        verificationActions = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        card.addView(verificationActions)
        refreshActionVerification()
        return card
    }

    private fun refreshActionVerification() {
        val summary = verificationSummary ?: return
        val actions = verificationActions ?: return
        val database = ColonyDatabase(this)
        val awaiting = try {
            database.getLatestAwaitingVerification()
        } finally {
            database.close()
        }
        actions.removeAllViews()
        if (awaiting == null) {
            summary.text = "No action awaiting verification."
            return
        }
        summary.text = awaiting.title.removePrefix("Review game action:").trim()
        listOf("SUCCESS", "FAILED", "UNCERTAIN").forEach { outcome ->
            actions.addView(Button(this).apply {
                text = when (outcome) {
                    "SUCCESS" -> "YES"
                    "FAILED" -> "NO"
                    else -> "UNSURE"
                }
                isAllCaps = false
                textSize = 10f
                minWidth = dp(68)
                setOnClickListener { submitActionOutcome(awaiting.requestId, outcome) }
            }, LinearLayout.LayoutParams(0, dp(42), 1f).apply {
                marginEnd = dp(4)
            })
        }
    }

    private fun submitActionOutcome(requestId: Long, outcome: String) {
        val database = ColonyDatabase(this)
        val saved = try {
            database.recordTapOutcome(requestId, outcome)
        } finally {
            database.close()
        }
        Toast.makeText(
            this,
            if (saved) "Action outcome saved: $outcome" else "This action was already verified.",
            Toast.LENGTH_SHORT
        ).show()
        refreshActionVerification()
        refreshActionCenterSummary()
    }

    private fun createFloatingAiCommander(): View {
        val section = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(10), dp(8), dp(10), dp(8))
            background = GradientDrawable().apply {
                setColor(panel)
                cornerRadius = dp(10).toFloat()
            }
        }
        section.addView(TextView(this).apply {
            text = "AI COLONY COMMANDER"
            textSize = 11f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(green)
        })
        floatingAiBriefing = TextView(this).apply {
            text = "No AI briefing yet."
            textSize = 11f
            setTextColor(white)
            maxLines = 3
            ellipsize = android.text.TextUtils.TruncateAt.END
            setPadding(0, dp(4), 0, dp(4))
        }
        section.addView(floatingAiBriefing)
        section.addView(Button(this).apply {
            text = "ASK GEMINI NOW"
            isAllCaps = false
            textSize = 11f
            setOnClickListener { requestFloatingAiBriefing() }
        })
        return section
    }

    private fun requestFloatingAiBriefing() {
        val output = floatingAiBriefing ?: return
        output.text = "Gemini is reviewing your latest saved colony evidence…"
        Thread {
            val result = try {
                val apiKey = GeminiKeyStore(this).read()
                    ?: throw IllegalStateException("Save your Gemini API key in the ANTMIND dashboard first.")
                val database = ColonyDatabase(this)
                val observations: List<ColonyDatabase.Observation>
                val tasks: List<ColonyDatabase.ColonyTask>
                try {
                    observations = database.getRecentObservations(100)
                    tasks = database.getColonyTasks(50)
                } finally {
                    database.close()
                }
                GeminiAgent.generateColonyBriefing(apiKey, observations, tasks)
            } catch (error: Exception) {
                "Gemini briefing unavailable: ${error.localizedMessage ?: "Unknown error"}"
            }
            Handler(Looper.getMainLooper()).post {
                val current = floatingAiBriefing
                if (panelView != null && current != null) {
                    current.text = summarizeBriefing(result)
                }
            }
        }.start()
    }

    private fun summarizeBriefing(raw: String): String {
        val points = raw
            .replace("**", "")
            .lines()
            .map { it.trim().removePrefix("-").removePrefix("•").trim() }
            .filter { it.isNotBlank() && !it.startsWith("#") }
            .take(3)
        return if (points.isEmpty()) "No clear priorities found." else points.joinToString("\\n")
    }

    private fun findLatestApprovedTap(): ColonyDatabase.ApprovalRequest? {
        val database = ColonyDatabase(this)
        return try {
            database.getRecentApprovalRequests(100).firstOrNull {
                it.status == "APPROVED" && it.title.startsWith("Review game action:")
            }
        } finally {
            database.close()
        }
    }

    private fun refreshApprovedTapSummary() {
        val request = findLatestApprovedTap()
        reviewedTapRequest = null
        confirmTapButton?.visibility = View.GONE
        approvedTapDetails?.text = if (request == null) {
            "No approved game-control proposal yet. Scan a game screen, then approve a detected action in ANTMIND."
        } else {
            "${request.title}\n${request.evidence}\nOpen REVIEW to verify the target before tapping."
        }
    }

    private fun reviewLatestApprovedAction() {
        val request = findLatestApprovedTap()
        if (request == null) {
            Toast.makeText(this, "No approved game action found. Approve one in ANTMIND first.", Toast.LENGTH_LONG).show()
            refreshApprovedTapSummary()
            return
        }

        val match = Regex("center: (\\d+)% x, (\\d+)% y").find(request.evidence)
        val x = match?.groupValues?.getOrNull(1)?.toIntOrNull()
        val y = match?.groupValues?.getOrNull(2)?.toIntOrNull()
        if (x == null || y == null) {
            Toast.makeText(this, "This proposal has invalid coordinates. Scan the game again.", Toast.LENGTH_LONG).show()
            return
        }

        reviewedTapRequest = request

        val accessibility = AntmindAccessibilityService.instance
        val targetPackage = accessibility?.targetAppPackage()
        val targetRefreshed = !targetPackage.isNullOrBlank() &&
            accessibility?.markTargetReviewed(targetPackage) == true
        reviewedTargetPackage = if (targetRefreshed) targetPackage else null
        showTargetMarker(x, y)
        val serviceStatus = when {
            accessibility == null -> "ACCESSIBILITY SERVICE NOT CONNECTED"
            !targetRefreshed -> "TARGET APP NOT RECENTLY CONFIRMED"
            else -> "TARGET APP: $targetPackage (reviewed)"
        }
        approvedTapDetails?.text =
            "ACTION: ${request.title}\nPOSITION: ${x}% / ${y}%\n$serviceStatus\n\nYellow marker is only a coordinate preview. Confirm only after verifying the position and game screen."
        confirmTapButton?.visibility = if (accessibility != null && targetRefreshed) View.VISIBLE else View.GONE
        if (accessibility == null || !targetRefreshed) {
            Toast.makeText(this, "$serviceStatus. Preview is still shown; enable accessibility before tapping.", Toast.LENGTH_LONG).show()
        }
    }

    private fun showTargetMarker(xPercent: Int, yPercent: Int) {
        removeTargetMarker()
        val metrics = android.util.DisplayMetrics()
        @Suppress("DEPRECATION")
        windowManager.defaultDisplay.getRealMetrics(metrics)

        val marker = TextView(this).apply {
            text = "＋"
            textSize = 30f
            gravity = Gravity.CENTER
            setTextColor(Color.YELLOW)
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.TRANSPARENT)
                setStroke(dp(3), Color.YELLOW)
            }
            elevation = dp(20).toFloat()
            contentDescription = "ANTMIND estimated tap target preview"
        }
        val size = dp(46)
        val params = WindowManager.LayoutParams(
            size,
            size,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = (metrics.widthPixels * xPercent.coerceIn(0, 100) / 100f).toInt() - size / 2
            y = (metrics.heightPixels * yPercent.coerceIn(0, 100) / 100f).toInt() - size / 2
        }
        targetMarkerView = marker
        windowManager.addView(marker, params)
        Handler(Looper.getMainLooper()).postDelayed({ removeTargetMarker() }, 2500)
    }

    private fun removeTargetMarker() {
        val marker = targetMarkerView ?: return
        try {
            windowManager.removeView(marker)
        } catch (_: Exception) {
        }
        targetMarkerView = null
    }

    private fun confirmReviewedTap() {
        val request = reviewedTapRequest ?: return
        val stillApproved = findLatestApprovedTap()?.id == request.id
        if (!stillApproved) {
            Toast.makeText(this, "Approval is no longer current. Review the latest approved action again.", Toast.LENGTH_LONG).show()
            refreshApprovedTapSummary()
            return
        }

        val match = Regex("center: (\\d+)% x, (\\d+)% y").find(request.evidence)
        val x = match?.groupValues?.getOrNull(1)?.toIntOrNull()
        val y = match?.groupValues?.getOrNull(2)?.toIntOrNull()
        val service = AntmindAccessibilityService.instance
        if (x == null || y == null || service == null) {
            Toast.makeText(this, "Accessibility service or screen coordinates unavailable", Toast.LENGTH_LONG).show()
            return
        }
        val expectedPackage = reviewedTargetPackage
        if (expectedPackage.isNullOrBlank() || service.targetAppPackage() != expectedPackage) {
            reviewedTapRequest = null
            reviewedTargetPackage = null
            confirmTapButton?.visibility = View.GONE
            Toast.makeText(this, "Active app changed since review. Review the action again on the game screen.", Toast.LENGTH_LONG).show()
            return
        }

        hideOverlayForTap()
        val dispatched = service.dispatchOneApprovedTap(x, y, expectedPackage)
        if (dispatched) {
            val database = ColonyDatabase(this)
            try {
                database.markTapAwaitingVerification(request.id)
            } finally {
                database.close()
            }
        }
        reviewedTapRequest = null
        reviewedTargetPackage = null
        Handler(Looper.getMainLooper()).postDelayed({ showBubble() }, 800)
        Toast.makeText(
            this,
            if (dispatched) "One tap gesture sent. Check the game result." else "Tap was not dispatched.",
            Toast.LENGTH_LONG
        ).show()
    }

    private fun actionRow(title: String, subtitle: String, action: () -> Unit): View {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(10), dp(10), dp(10), dp(10))
            setBackgroundColor(panel)
            isClickable = true
            isFocusable = true
            setOnClickListener { action() }
        }
        val heading = TextView(this).apply {
            text = title
            textSize = 13f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(white)
        }
        val detail = TextView(this).apply {
            text = subtitle
            textSize = 10f
            setTextColor(Color.LTGRAY)
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
            setPadding(0, dp(2), 0, 0)
        }
        row.addView(heading)
        row.addView(detail)
        val params = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        )
        params.bottomMargin = dp(7)
        row.layoutParams = params
        return row
    }

    private fun hidePanelForTargetPreview() {
        hidePanel()
        val bubble = bubbleView
        if (bubble != null) {
            try {
                windowManager.removeView(bubble)
            } catch (_: Exception) {
            }
        }
        bubbleView = null
        bubbleParams = null
    }

    private fun updatePanelActivityIndicator() {
        val captureActive = getSharedPreferences("antmind_capture_state", MODE_PRIVATE)
            .getBoolean("active", false)
        val gameVisible = AntmindAccessibilityService.instance?.isTheAntsForeground() == true
        // Keep the indicator game-scoped: no green activity glow while another app is open.
        val working = gameVisible && (captureActive || upgradeControllerRunning)
        val bubbleDrawable = bubbleBorderDrawable

        // Only the floating circle glows. The expanded panel stays unchanged.
        if (working) {
            panelBorderPulse = !panelBorderPulse
            val glow = if (panelBorderPulse) Color.rgb(190, 255, 202) else Color.rgb(92, 255, 143)
            bubbleDrawable?.setStroke(dp(if (panelBorderPulse) 5 else 3), glow)
            bubbleView?.elevation = dp(if (panelBorderPulse) 18 else 14).toFloat()
        } else {
            bubbleDrawable?.setStroke(dp(2), Color.rgb(116, 220, 151))
            bubbleView?.elevation = dp(8).toFloat()
        }

        bubbleDrawable?.invalidateSelf()
        bubbleView?.postInvalidateOnAnimation()
    }

    private fun hideOverlayForTap() {
        removeTargetMarker()
        hidePanel()
        val bubble = bubbleView
        if (bubble != null) {
            try {
                windowManager.removeView(bubble)
            } catch (_: Exception) {
            }
        }
        bubbleView = null
        bubbleParams = null
    }

    private fun hidePanel() {
        actionCenterRefreshHandler.removeCallbacks(actionCenterRefreshRunnable)
        panelGlowHandler.removeCallbacks(panelGlowRunnable)
        if (bubbleView != null) {
            panelGlowHandler.postDelayed(panelGlowRunnable, 450)
        }
        actionCenterCounts = null
        actionCenterLatest = null
        verificationSummary = null
        verificationActions = null
        floatingAiBriefing = null
        upgradeControllerRunning = false
        upgradeControllerStatus = null
        upgradeControllerButton = null
        buildingInventorySummary = null
        panelBorderDrawable = null
        panelBorderPulse = false
        val view = panelView ?: return
        try {
            windowManager.removeView(view)
        } catch (_: Exception) {
        }
        panelView = null
        panelParams = null
    }

    override fun onDestroy() {
        removeTargetMarker()
        hidePanel()
        val bubble = bubbleView
        if (bubble != null) {
            try {
                windowManager.removeView(bubble)
            } catch (_: Exception) {
            }
        }
        bubbleView = null
        bubbleParams = null
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density).toInt()
}