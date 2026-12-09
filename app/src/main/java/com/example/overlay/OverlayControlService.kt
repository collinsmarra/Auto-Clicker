package com.example.overlay

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.view.ContextThemeWrapper
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.Toast
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import com.example.MainActivity
import com.example.R
import com.example.accessibility.AccessibilityStatusHelper
import com.example.automation.AutomationRuntime
import com.example.data.model.ActionType
import com.example.data.model.AutomationState
import com.example.data.model.StopReason
import com.example.databinding.OverlayControlBarBinding
import com.example.settings.OverlayConfigStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * Foreground service hosting the lightweight draggable/collapsible floating control bar,
 * numbered tap targets, draggable swipe start/end handles, and touch-passthrough transitions.
 */
class OverlayControlService : Service() {

    private data class AttachedMarker(
        val view: TargetMarkerView,
        val params: WindowManager.LayoutParams
    )

    private data class TargetViews(
        val targetId: String,
        val type: ActionType,
        val primary: AttachedMarker,
        val swipeEnd: AttachedMarker? = null
    )

    private lateinit var windowManager: WindowManager
    private lateinit var themedContext: Context
    private lateinit var settingsDialogController: OverlaySettingsDialogController

    private val targetManager = OverlayTargetManager()
    private val attachedTargets = linkedMapOf<String, TargetViews>()
    private val screenPointBuffer = FloatArray(2)

    private var controlBarBinding: OverlayControlBarBinding? = null
    private var controlBarParams: WindowManager.LayoutParams? = null
    private var swipeConnectorView: SwipeConnectorOverlayView? = null

    private var serviceScope: CoroutineScope? = null
    private var isCollapsed: Boolean = false
    private var isQuickMode: Boolean = false
    private var markersPassthrough: Boolean = false
    private var lastNotificationCategory: String = ""

    private var markerSizePx: Int = 0
    private var screenWidthPx: Int = 1080
    private var screenHeightPx: Int = 1920

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        themedContext = ContextThemeWrapper(this, R.style.Theme_AutoClicker)
        settingsDialogController = OverlaySettingsDialogController(themedContext, windowManager)

        val metrics = resources.displayMetrics
        screenWidthPx = metrics.widthPixels.coerceAtLeast(320)
        screenHeightPx = metrics.heightPixels.coerceAtLeast(480)
        markerSizePx = (48 * metrics.density).toInt().coerceAtLeast(96)

        createNotificationChannelIfNeeded()
        targetManager.updateGlobalConfig(OverlayConfigStore.ensureLoaded(this))
        serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // Immediately promote to foreground to satisfy Android 8+ startForegroundService contract.
        startForegroundSafely(buildNotification(AutomationRuntime.automationState.value))

        when (intent?.action) {
            ACTION_STOP_AUTOMATION -> {
                AutomationRuntime.stop(StopReason.USER_STOPPED)
                return START_NOT_STICKY
            }

            ACTION_CLOSE_OVERLAY -> {
                closeOverlayAndStopSelf()
                return START_NOT_STICKY
            }
        }

        if (!OverlayPermissionHelper.canDrawOverlays(this)) {
            Toast.makeText(this, R.string.overlay_permission_required_toast, Toast.LENGTH_SHORT).show()
            closeOverlayAndStopSelf()
            return START_NOT_STICKY
        }

        val requestedQuickMode = intent?.action == ACTION_START_QUICK_MODE
        if (controlBarBinding == null) {
            isQuickMode = requestedQuickMode
            attachControlBar()
            observeAutomationState()
            _isRunning.value = true
            // Place one starter tap target centered so user can drag and hit Play immediately.
            addNewTapTarget()
            Toast.makeText(this, R.string.toast_overlay_started, Toast.LENGTH_SHORT).show()
        } else if (isQuickMode != requestedQuickMode) {
            isQuickMode = requestedQuickMode
            applyModeControlVisibility()
            if (isQuickMode) {
                trimToSingleTapTargetForQuickMode()
            }
        }

        return START_NOT_STICKY
    }

    override fun onDestroy() {
        cleanupAllOverlayResources()
        super.onDestroy()
    }

    private fun attachControlBar() {
        val binding = OverlayControlBarBinding.inflate(LayoutInflater.from(themedContext))
        val initialX = (12 * resources.displayMetrics.density).toInt()
        val initialY = (screenHeightPx * 0.22f).toInt()
        val params = OverlayWindowFlags.createControlPanelParams(initialX, initialY)

        controlBarBinding = binding
        controlBarParams = params

        setupControlBarListeners(binding, params)
        applyModeControlVisibility()

        try {
            windowManager.addView(binding.root, params)
        } catch (_: Throwable) {
            controlBarBinding = null
            controlBarParams = null
            closeOverlayAndStopSelf()
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun setupControlBarListeners(
        binding: OverlayControlBarBinding,
        params: WindowManager.LayoutParams
    ) {
        var initialTouchX = 0f
        var initialTouchY = 0f
        var initialParamX = 0
        var initialParamY = 0

        binding.btnDragHandle.setOnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    initialTouchX = event.rawX
                    initialTouchY = event.rawY
                    initialParamX = params.x
                    initialParamY = params.y
                    true
                }

                MotionEvent.ACTION_MOVE -> {
                    val maxX = (screenWidthPx - binding.root.width).coerceAtLeast(0)
                    val maxY = (screenHeightPx - binding.root.height).coerceAtLeast(0)
                    params.x = (initialParamX + (event.rawX - initialTouchX).toInt()).coerceIn(0, maxX)
                    params.y = (initialParamY + (event.rawY - initialTouchY).toInt()).coerceIn(0, maxY)
                    updateViewLayoutSafely(binding.root, params)
                    true
                }

                else -> false
            }
        }

        binding.btnPlayPause.setOnClickListener { handlePlayPauseClick() }
        binding.btnStop.setOnClickListener { AutomationRuntime.stop(StopReason.USER_STOPPED) }
        binding.btnAddTap.setOnClickListener { addNewTapTarget() }
        binding.btnAddSwipe.setOnClickListener { addNewSwipeTarget() }
        binding.btnRemoveTarget.setOnClickListener { removeLastTarget() }
        binding.btnSettings.setOnClickListener { openGlobalSettingsCard() }
        binding.btnToggleCollapse.setOnClickListener { togglePanelCollapse() }
        binding.btnCloseOverlay.setOnClickListener { closeOverlayAndStopSelf() }
    }

    private fun applyModeControlVisibility() {
        val binding = controlBarBinding ?: return
        val multiVisibility = if (isQuickMode) View.GONE else View.VISIBLE
        binding.btnAddTap.visibility = multiVisibility
        binding.btnAddSwipe.visibility = multiVisibility
        binding.btnRemoveTarget.visibility = multiVisibility
    }

    private fun trimToSingleTapTargetForQuickMode() {
        if (AutomationRuntime.isSessionActive()) {
            AutomationRuntime.stop(StopReason.USER_STOPPED)
        }
        val allIds = attachedTargets.keys.toList()
        for (i in 1 until allIds.size) {
            removeTargetById(allIds[i])
        }
        if (attachedTargets.isEmpty()) {
            addNewTapTarget()
        }
    }

    private fun togglePanelCollapse() {
        val binding = controlBarBinding ?: return
        isCollapsed = !isCollapsed
        binding.expandedControlsContainer.visibility = if (isCollapsed) View.GONE else View.VISIBLE
        binding.btnToggleCollapse.setImageResource(
            if (isCollapsed) R.drawable.ic_expand else R.drawable.ic_collapse
        )
        binding.btnToggleCollapse.contentDescription = getString(
            if (isCollapsed) R.string.cd_expand_panel else R.string.cd_collapse_panel
        )
    }

    private fun handlePlayPauseClick() {
        when (AutomationRuntime.automationState.value) {
            is AutomationState.Running -> {
                AutomationRuntime.pause()
            }

            is AutomationState.Paused -> {
                setMarkersTouchPassthrough(true)
                AutomationRuntime.resume()
            }

            else -> {
                startAutomationFromOverlay()
            }
        }
    }

    private fun startAutomationFromOverlay() {
        if (!AutomationRuntime.serviceConnected.value) {
            val enabledInSettings = AccessibilityStatusHelper.isEnabledInSystemSettings(this)
            val msgRes = if (enabledInSettings) {
                R.string.toast_service_not_ready
            } else {
                R.string.accessibility_permission_required_toast
            }
            Toast.makeText(this, msgRes, Toast.LENGTH_SHORT).show()
            return
        }

        if (targetManager.targetCount() == 0) {
            Toast.makeText(this, R.string.toast_no_targets, Toast.LENGTH_SHORT).show()
            return
        }

        settingsDialogController.dismiss()
        syncAllMarkerScreenCoordinates()
        val script = targetManager.buildScript(
            scriptId = if (isQuickMode) "quick_mode_session" else "overlay_multi_session",
            scriptName = if (isQuickMode) "Quick Mode" else "Floating Overlay"
        )

        // Enable touch passthrough BEFORE dispatching the first gesture so markers never intercept taps.
        setMarkersTouchPassthrough(true)
        val started = AutomationRuntime.start(script)
        if (!started) {
            setMarkersTouchPassthrough(false)
        }
    }

    private fun addNewTapTarget() {
        if (AutomationRuntime.isSessionActive()) return

        val staggerOffset = (targetManager.targetCount() % 5) * (36 * resources.displayMetrics.density)
        val centerX = (screenWidthPx * 0.5f + staggerOffset - (72 * resources.displayMetrics.density))
            .coerceIn(markerSizePx.toFloat(), (screenWidthPx - markerSizePx).toFloat())
        val centerY = (screenHeightPx * 0.45f + staggerOffset)
            .coerceIn(markerSizePx.toFloat(), (screenHeightPx - markerSizePx).toFloat())

        val item = targetManager.addTap(centerX, centerY)
        if (item == null) {
            Toast.makeText(this, R.string.toast_max_targets_reached, Toast.LENGTH_SHORT).show()
            return
        }

        val displayNumber = targetManager.targetCount()
        val marker = createAttachedMarker(
            targetId = item.id,
            role = MarkerRole.TAP,
            label = displayNumber.toString(),
            centerX = centerX,
            centerY = centerY
        ) ?: run {
            targetManager.removeTargetById(item.id)
            return
        }

        attachedTargets[item.id] = TargetViews(
            targetId = item.id,
            type = ActionType.TAP,
            primary = marker
        )

        marker.view.post { syncTargetCoordinatesFromView(item.id) }
    }

    private fun addNewSwipeTarget() {
        if (AutomationRuntime.isSessionActive()) return

        val density = resources.displayMetrics.density
        val stagger = (targetManager.targetCount() % 4) * (28 * density)
        val startX = (screenWidthPx * 0.5f + stagger - 40 * density)
            .coerceIn(markerSizePx.toFloat(), (screenWidthPx - markerSizePx).toFloat())
        val startY = (screenHeightPx * 0.62f).coerceIn(markerSizePx.toFloat(), (screenHeightPx - markerSizePx).toFloat())
        val endX = startX
        val endY = (screenHeightPx * 0.30f).coerceIn(markerSizePx.toFloat(), (screenHeightPx - markerSizePx).toFloat())

        val item = targetManager.addSwipe(startX, startY, endX, endY)
        if (item == null) {
            Toast.makeText(this, R.string.toast_max_targets_reached, Toast.LENGTH_SHORT).show()
            return
        }

        ensureSwipeConnectorAttached()

        val displayNumber = targetManager.targetCount()
        val startMarker = createAttachedMarker(
            targetId = item.id,
            role = MarkerRole.SWIPE_START,
            label = "${displayNumber}S",
            centerX = startX,
            centerY = startY
        )
        val endMarker = createAttachedMarker(
            targetId = item.id,
            role = MarkerRole.SWIPE_END,
            label = "${displayNumber}E",
            centerX = endX,
            centerY = endY
        )

        if (startMarker == null || endMarker == null) {
            startMarker?.let { removeViewSafely(it.view) }
            endMarker?.let { removeViewSafely(it.view) }
            targetManager.removeTargetById(item.id)
            detachSwipeConnectorIfUnused()
            return
        }

        attachedTargets[item.id] = TargetViews(
            targetId = item.id,
            type = ActionType.SWIPE,
            primary = startMarker,
            swipeEnd = endMarker
        )

        startMarker.view.post {
            syncTargetCoordinatesFromView(item.id)
            refreshSwipeConnectorLines()
        }
    }

    private fun createAttachedMarker(
        targetId: String,
        role: MarkerRole,
        label: String,
        centerX: Float,
        centerY: Float
    ): AttachedMarker? {
        val view = TargetMarkerView(themedContext, targetId, role, label)
        val half = markerSizePx / 2
        val params = OverlayWindowFlags.createMarkerParams(
            sizePx = markerSizePx,
            initialX = (centerX - half).toInt().coerceIn(0, (screenWidthPx - markerSizePx).coerceAtLeast(0)),
            initialY = (centerY - half).toInt().coerceIn(0, (screenHeightPx - markerSizePx).coerceAtLeast(0)),
            touchPassthrough = markersPassthrough
        )
        view.setExecutionPassthroughStyle(markersPassthrough)

        view.onDragDelta = { dx, dy ->
            val maxX = (screenWidthPx - markerSizePx).coerceAtLeast(0)
            val maxY = (screenHeightPx - markerSizePx).coerceAtLeast(0)
            params.x = (params.x + dx.toInt()).coerceIn(0, maxX)
            params.y = (params.y + dy.toInt()).coerceIn(0, maxY)
            updateViewLayoutSafely(view, params)
            if (role != MarkerRole.TAP) {
                syncTargetCoordinatesFromView(targetId)
                refreshSwipeConnectorLines()
            }
        }

        view.onDragFinished = {
            syncTargetCoordinatesFromView(targetId)
            if (role != MarkerRole.TAP) {
                refreshSwipeConnectorLines()
            }
        }

        view.onMarkerClicked = {
            if (!AutomationRuntime.isSessionActive()) {
                openTargetConfigCard(targetId)
            }
        }

        return try {
            windowManager.addView(view, params)
            AttachedMarker(view, params)
        } catch (_: Throwable) {
            null
        }
    }

    private fun removeLastTarget() {
        if (AutomationRuntime.isSessionActive()) return
        val removed = targetManager.removeLastTarget() ?: return
        detachTargetViews(removed.id)
        renumberAllMarkers()
        detachSwipeConnectorIfUnused()
        refreshSwipeConnectorLines()
    }

    private fun removeTargetById(targetId: String) {
        if (AutomationRuntime.isSessionActive()) return
        targetManager.removeTargetById(targetId) ?: return
        detachTargetViews(targetId)
        renumberAllMarkers()
        detachSwipeConnectorIfUnused()
        refreshSwipeConnectorLines()
    }

    private fun detachTargetViews(targetId: String) {
        val views = attachedTargets.remove(targetId) ?: return
        removeViewSafely(views.primary.view)
        views.swipeEnd?.let { removeViewSafely(it.view) }
    }

    private fun renumberAllMarkers() {
        val ordered = targetManager.getTargets()
        ordered.forEachIndexed { index, item ->
            val number = index + 1
            val views = attachedTargets[item.id] ?: return@forEachIndexed
            if (item.type == ActionType.TAP) {
                views.primary.view.label = number.toString()
            } else {
                views.primary.view.label = "${number}S"
                views.swipeEnd?.view?.label = "${number}E"
            }
        }
    }

    private fun syncAllMarkerScreenCoordinates() {
        attachedTargets.keys.forEach { id ->
            syncTargetCoordinatesFromView(id)
        }
    }

    private fun syncTargetCoordinatesFromView(targetId: String) {
        val views = attachedTargets[targetId] ?: return
        if (views.primary.view.isAttachedToWindow) {
            views.primary.view.getScreenCenter(screenPointBuffer)
            targetManager.updateStartPosition(targetId, screenPointBuffer[0], screenPointBuffer[1])
        }
        val endMarker = views.swipeEnd
        if (endMarker != null && endMarker.view.isAttachedToWindow) {
            endMarker.view.getScreenCenter(screenPointBuffer)
            targetManager.updateEndPosition(targetId, screenPointBuffer[0], screenPointBuffer[1])
        }
    }

    private fun ensureSwipeConnectorAttached() {
        if (swipeConnectorView != null) return
        val connector = SwipeConnectorOverlayView(themedContext)
        try {
            windowManager.addView(connector, OverlayWindowFlags.createFullScreenConnectorParams())
            swipeConnectorView = connector
        } catch (_: Throwable) {
            swipeConnectorView = null
        }
    }

    private fun detachSwipeConnectorIfUnused() {
        val hasSwipe = attachedTargets.values.any { it.type == ActionType.SWIPE }
        if (!hasSwipe) {
            swipeConnectorView?.let { removeViewSafely(it) }
            swipeConnectorView = null
        }
    }

    private fun refreshSwipeConnectorLines() {
        val connector = swipeConnectorView ?: return
        val lines = mutableListOf<SwipeConnectorOverlayView.SwipeLine>()
        attachedTargets.values.forEach { views ->
            if (views.type == ActionType.SWIPE && views.swipeEnd != null) {
                if (views.primary.view.isAttachedToWindow && views.swipeEnd.view.isAttachedToWindow) {
                    val startPt = FloatArray(2)
                    val endPt = FloatArray(2)
                    views.primary.view.getScreenCenter(startPt)
                    views.swipeEnd.view.getScreenCenter(endPt)
                    lines.add(
                        SwipeConnectorOverlayView.SwipeLine(
                            startX = startPt[0],
                            startY = startPt[1],
                            endX = endPt[0],
                            endY = endPt[1]
                        )
                    )
                }
            }
        }
        connector.updateLines(lines)
    }

    private fun openGlobalSettingsCard() {
        if (AutomationRuntime.isSessionActive()) return
        settingsDialogController.showGlobalSettings(targetManager.globalConfig) { updated ->
            targetManager.updateGlobalConfig(updated)
            OverlayConfigStore.update(this, updated)
        }
    }

    private fun openTargetConfigCard(targetId: String) {
        val target = targetManager.findTarget(targetId) ?: return
        val displayNumber = targetManager.indexOf(targetId) + 1
        settingsDialogController.showTargetConfig(
            target = target,
            displayNumber = displayNumber,
            onSave = { durationMs, delayAfterMs, timingVarMs, coordVarPx ->
                targetManager.updateTargetTiming(
                    id = targetId,
                    durationMs = durationMs,
                    delayAfterMs = delayAfterMs,
                    timingVariationMs = timingVarMs,
                    coordinateVariationPx = coordVarPx
                )
            },
            onDelete = { removeTargetById(targetId) }
        )
    }

    /**
     * Switches all target marker windows to touch-passthrough during active execution
     * so Android delivers dispatched gestures cleanly to the underlying app, while keeping
     * the floating control bar 100% interactive for immediate Pause/Stop.
     */
    private fun setMarkersTouchPassthrough(passthrough: Boolean) {
        if (markersPassthrough == passthrough) return
        markersPassthrough = passthrough

        attachedTargets.values.forEach { targetViews ->
            applyPassthroughToMarker(targetViews.primary, passthrough)
            targetViews.swipeEnd?.let { applyPassthroughToMarker(it, passthrough) }
        }
    }

    private fun applyPassthroughToMarker(marker: AttachedMarker, passthrough: Boolean) {
        marker.params.flags = OverlayWindowFlags.applyTouchPassthrough(marker.params.flags, passthrough)
        marker.view.setExecutionPassthroughStyle(passthrough)
        updateViewLayoutSafely(marker.view, marker.params)
    }

    private fun observeAutomationState() {
        serviceScope?.launch {
            launch {
                AutomationRuntime.automationState.collect { state ->
                    updateControlBarForState(state)
                    updateNotificationIfCategoryChanged(state)
                }
            }
            launch {
                OverlayConfigStore.config.collect { latestConfig ->
                    targetManager.updateGlobalConfig(latestConfig)
                }
            }
        }
    }

    private fun updateControlBarForState(state: AutomationState) {
        val binding = controlBarBinding ?: return
        val running = state is AutomationState.Running
        val paused = state is AutomationState.Paused
        val sessionActive = running || paused

        setMarkersTouchPassthrough(running)

        if (running) {
            binding.btnPlayPause.setImageResource(R.drawable.ic_pause)
            binding.btnPlayPause.contentDescription = getString(R.string.cd_pause_automation)
        } else {
            binding.btnPlayPause.setImageResource(R.drawable.ic_play)
            binding.btnPlayPause.contentDescription = getString(R.string.cd_play_automation)
        }

        binding.btnStop.visibility = if (sessionActive) View.VISIBLE else View.GONE

        val editAlpha = if (sessionActive) 0.4f else 1.0f
        binding.btnAddTap.isEnabled = !sessionActive
        binding.btnAddTap.alpha = editAlpha
        binding.btnAddSwipe.isEnabled = !sessionActive
        binding.btnAddSwipe.alpha = editAlpha
        binding.btnRemoveTarget.isEnabled = !sessionActive
        binding.btnRemoveTarget.alpha = editAlpha
        binding.btnSettings.isEnabled = !sessionActive
        binding.btnSettings.alpha = editAlpha
    }

    private fun updateNotificationIfCategoryChanged(state: AutomationState) {
        val category = when (state) {
            is AutomationState.Running -> "running"
            is AutomationState.Paused -> "paused"
            else -> "idle"
        }
        if (category == lastNotificationCategory) return
        lastNotificationCategory = category

        val notificationManager = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        notificationManager.notify(NOTIFICATION_ID, buildNotification(state))
    }

    private fun buildNotification(state: AutomationState): Notification {
        val openAppIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val closeOverlayIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, OverlayControlService::class.java).apply { action = ACTION_CLOSE_OVERLAY },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val contentText = when (state) {
            is AutomationState.Running ->
                getString(R.string.notification_body_running, state.completedActions)
            is AutomationState.Paused ->
                getString(R.string.notification_body_paused, state.completedActions)
            else ->
                getString(R.string.notification_body_idle)
        }

        val builder = NotificationCompat.Builder(this, NOTIFICATION_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_play)
            .setContentTitle(getString(R.string.notification_title))
            .setContentText(contentText)
            .setOngoing(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setContentIntent(openAppIntent)

        if (state is AutomationState.Running || state is AutomationState.Paused) {
            val stopRunIntent = PendingIntent.getService(
                this,
                2,
                Intent(this, OverlayControlService::class.java).apply { action = ACTION_STOP_AUTOMATION },
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            builder.addAction(0, getString(R.string.notification_action_stop_run), stopRunIntent)
        }

        builder.addAction(0, getString(R.string.notification_action_close), closeOverlayIntent)
        return builder.build()
    }

    private fun startForegroundSafely(notification: Notification) {
        val serviceType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
        } else {
            0
        }
        ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, serviceType)
    }

    private fun createNotificationChannelIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                NOTIFICATION_CHANNEL_ID,
                getString(R.string.notification_channel_name),
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = getString(R.string.notification_channel_desc)
                setShowBadge(false)
            }
            val manager = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
            manager.createNotificationChannel(channel)
        }
    }

    private fun closeOverlayAndStopSelf() {
        if (AutomationRuntime.isSessionActive()) {
            AutomationRuntime.stop(StopReason.USER_STOPPED)
        }
        cleanupAllOverlayResources()
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun cleanupAllOverlayResources() {
        settingsDialogController.dismiss()

        attachedTargets.values.forEach { views ->
            removeViewSafely(views.primary.view)
            views.swipeEnd?.let { removeViewSafely(it.view) }
        }
        attachedTargets.clear()
        targetManager.clearAll()

        swipeConnectorView?.let { removeViewSafely(it) }
        swipeConnectorView = null

        controlBarBinding?.let { removeViewSafely(it.root) }
        controlBarBinding = null
        controlBarParams = null

        serviceScope?.cancel()
        serviceScope = null
        markersPassthrough = false
        _isRunning.value = false
    }

    private fun updateViewLayoutSafely(view: View, params: WindowManager.LayoutParams) {
        if (!view.isAttachedToWindow) return
        try {
            windowManager.updateViewLayout(view, params)
        } catch (_: IllegalArgumentException) {
            // View detached asynchronously.
        }
    }

    private fun removeViewSafely(view: View) {
        if (!view.isAttachedToWindow) return
        try {
            windowManager.removeViewImmediate(view)
        } catch (_: IllegalArgumentException) {
            // View already removed.
        }
    }

    companion object {
        const val ACTION_START_QUICK_MODE = "com.example.overlay.START_QUICK_MODE"
        const val ACTION_START_MULTI_MODE = "com.example.overlay.START_MULTI_MODE"
        const val ACTION_STOP_AUTOMATION = "com.example.overlay.STOP_AUTOMATION"
        const val ACTION_CLOSE_OVERLAY = "com.example.overlay.CLOSE_OVERLAY"

        private const val NOTIFICATION_CHANNEL_ID = "auto_clicker_overlay_channel"
        private const val NOTIFICATION_ID = 1001

        private val _isRunning = MutableStateFlow(false)
        val isRunning: StateFlow<Boolean> = _isRunning.asStateFlow()

        fun startOverlay(context: Context, quickMode: Boolean) {
            val intent = Intent(context, OverlayControlService::class.java).apply {
                action = if (quickMode) ACTION_START_QUICK_MODE else ACTION_START_MULTI_MODE
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun stopOverlay(context: Context) {
            val intent = Intent(context, OverlayControlService::class.java).apply {
                action = ACTION_CLOSE_OVERLAY
            }
            context.startService(intent)
        }
    }
}
