package com.example.accessibility

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Path
import android.graphics.Rect
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.AlarmClock
import android.provider.MediaStore
import android.provider.Settings
import android.util.Base64
import android.util.DisplayMetrics
import android.view.Display
import android.view.KeyEvent
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import com.example.device.ContactsAndCallHelper
import com.example.device.DeviceControlHelper
import com.example.model.ScreenNode
import com.example.model.ScreenPoint
import com.example.model.ScrollDirection
import com.example.notifications.SkyPilotNotificationListenerService
import java.io.ByteArrayOutputStream
import java.net.URLEncoder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume
import kotlin.math.max

class SkyPilotAccessibilityService : AccessibilityService() {

    private var torchCallbackRegistered: Boolean = false
    private val torchCallback = object : CameraManager.TorchCallback() {
        override fun onTorchModeChanged(cameraId: String, enabled: Boolean) {
            DeviceControlHelper.updateObservedTorchState(enabled)
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        _isConnected.value = true
        registerTorchCallbackIfPossible()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event?.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            val pkg = event.packageName?.toString()
            if (!pkg.isNullOrBlank() && pkg != packageName) {
                _foregroundPackage.value = pkg
            }
        }
    }

    override fun onInterrupt() {
    }

    override fun onUnbind(intent: Intent?): Boolean {
        unregisterTorchCallback()
        if (instance === this) {
            instance = null
        }
        _isConnected.value = false
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        unregisterTorchCallback()
        if (instance === this) {
            instance = null
        }
        _isConnected.value = false
        super.onDestroy()
    }

    private fun registerTorchCallbackIfPossible() {
        if (torchCallbackRegistered) return
        try {
            val cm = getSystemService(CameraManager::class.java) ?: return
            cm.registerTorchCallback(torchCallback, Handler(Looper.getMainLooper()))
            torchCallbackRegistered = true
        } catch (_: Exception) {
        }
    }

    private fun unregisterTorchCallback() {
        if (!torchCallbackRegistered) return
        try {
            getSystemService(CameraManager::class.java)?.unregisterTorchCallback(torchCallback)
        } catch (_: Exception) {
        }
        torchCallbackRegistered = false
    }

    fun getScreenSize(): Pair<Int, Int> {
        val wm = getSystemService(WindowManager::class.java)
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val bounds = wm.currentWindowMetrics.bounds
            bounds.width().coerceAtLeast(1) to bounds.height().coerceAtLeast(1)
        } else {
            @Suppress("DEPRECATION")
            val metrics = DisplayMetrics()
            @Suppress("DEPRECATION")
            wm.defaultDisplay.getRealMetrics(metrics)
            metrics.widthPixels.coerceAtLeast(1) to metrics.heightPixels.coerceAtLeast(1)
        }
    }

    fun extractUiTree(): List<ScreenNode> {
        return captureScreenState().second
    }

    fun captureScreenState(): Pair<String, List<ScreenNode>> {
        val (w, h) = getScreenSize()
        val root = rootInActiveWindow
        return try {
            val activePkg = root?.packageName?.toString()?.takeIf { it.isNotBlank() }
            if (activePkg != null && activePkg != packageName) {
                _foregroundPackage.value = activePkg
            }
            val effectivePkg = activePkg ?: _foregroundPackage.value
            val nodes = UiTreeExtractor.extract(
                root = root,
                screenWidth = w,
                screenHeight = h,
                skipPackageName = packageName
            )
            effectivePkg to nodes
        } finally {
            root?.safeRecycle()
        }
    }

    suspend fun tap(x: Int, y: Int): Boolean {
        val path = Path().apply { moveTo(x.toFloat(), y.toFloat()) }
        val stroke = GestureDescription.StrokeDescription(path, 0L, 65L)
        return dispatchGestureAsync(GestureDescription.Builder().addStroke(stroke).build())
    }

    suspend fun doubleTap(x: Int, y: Int): Boolean {
        val firstPath = Path().apply { moveTo(x.toFloat(), y.toFloat()) }
        val secondPath = Path().apply { moveTo(x.toFloat(), y.toFloat()) }
        val first = GestureDescription.StrokeDescription(firstPath, 0L, 60L)
        val second = GestureDescription.StrokeDescription(secondPath, 130L, 60L)
        return dispatchGestureAsync(
            GestureDescription.Builder()
                .addStroke(first)
                .addStroke(second)
                .build()
        )
    }

    suspend fun longPress(x: Int, y: Int): Boolean {
        val path = Path().apply { moveTo(x.toFloat(), y.toFloat()) }
        val stroke = GestureDescription.StrokeDescription(path, 0L, 650L)
        return dispatchGestureAsync(GestureDescription.Builder().addStroke(stroke).build())
    }

    suspend fun swipe(x1: Int, y1: Int, x2: Int, y2: Int, durationMs: Long = 320L): Boolean {
        val path = Path().apply {
            moveTo(x1.toFloat(), y1.toFloat())
            lineTo(x2.toFloat(), y2.toFloat())
        }
        val stroke = GestureDescription.StrokeDescription(path, 0L, durationMs.coerceIn(120L, 1200L))
        return dispatchGestureAsync(GestureDescription.Builder().addStroke(stroke).build())
    }

    suspend fun drag(x1: Int, y1: Int, x2: Int, y2: Int, holdMs: Long = 350L): Boolean {
        val clampedHold = holdMs.coerceIn(80L, 1200L)
        val moveMs = 420L
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val holdPath = Path().apply { moveTo(x1.toFloat(), y1.toFloat()) }
            val holdStroke = GestureDescription.StrokeDescription(holdPath, 0L, clampedHold, true)
            val holdOk = dispatchGestureAsync(GestureDescription.Builder().addStroke(holdStroke).build())
            if (!holdOk) return false
            val movePath = Path().apply {
                moveTo(x1.toFloat(), y1.toFloat())
                lineTo(x2.toFloat(), y2.toFloat())
            }
            val moveStroke = holdStroke.continueStroke(movePath, 0L, moveMs, false)
            dispatchGestureAsync(GestureDescription.Builder().addStroke(moveStroke).build())
        } else {
            swipe(x1, y1, x2, y2, clampedHold + moveMs)
        }
    }

    suspend fun pinchZoom(cx: Int, cy: Int, zoomIn: Boolean, spanPx: Int = 360): Boolean {
        val (w, h) = getScreenSize()
        val half = (spanPx / 2f).coerceIn(70f, minOf(w, h) * 0.42f)
        val near = 48f
        val d1 = if (zoomIn) near else half
        val d2 = if (zoomIn) half else near

        val f1x1 = (cx - d1 * 0.707f).coerceIn(10f, (w - 10).toFloat())
        val f1y1 = (cy + d1 * 0.707f).coerceIn(10f, (h - 10).toFloat())
        val f1x2 = (cx - d2 * 0.707f).coerceIn(10f, (w - 10).toFloat())
        val f1y2 = (cy + d2 * 0.707f).coerceIn(10f, (h - 10).toFloat())

        val f2x1 = (cx + d1 * 0.707f).coerceIn(10f, (w - 10).toFloat())
        val f2y1 = (cy - d1 * 0.707f).coerceIn(10f, (h - 10).toFloat())
        val f2x2 = (cx + d2 * 0.707f).coerceIn(10f, (w - 10).toFloat())
        val f2y2 = (cy - d2 * 0.707f).coerceIn(10f, (h - 10).toFloat())

        val path1 = Path().apply {
            moveTo(f1x1, f1y1)
            lineTo(f1x2, f1y2)
        }
        val path2 = Path().apply {
            moveTo(f2x1, f2y1)
            lineTo(f2x2, f2y2)
        }
        val s1 = GestureDescription.StrokeDescription(path1, 0L, 420L)
        val s2 = GestureDescription.StrokeDescription(path2, 0L, 420L)
        return dispatchGestureAsync(
            GestureDescription.Builder()
                .addStroke(s1)
                .addStroke(s2)
                .build()
        )
    }

    suspend fun drawPath(points: List<ScreenPoint>, durationMs: Long = 700L): Boolean {
        return drawStrokes(listOf(points), durationMs)
    }

    suspend fun drawStrokes(
        strokes: List<List<ScreenPoint>>,
        strokeDurationMs: Long = 0L
    ): Boolean {
        val cleanStrokes = com.example.device.CanvasDrawingHelper.normalizeStrokeList(strokes)
        if (cleanStrokes.isEmpty()) return false

        var succeededCount = 0
        val useExplicitSingleDuration = cleanStrokes.size == 1 && strokeDurationMs > 0L
        val isDenseText = cleanStrokes.size > 30
        val liftDelayMs = if (isDenseText) 35L else 70L

        for ((idx, pts) in cleanStrokes.withIndex()) {
            var totalLenPx = 0.0
            val path = Path().apply {
                moveTo(pts.first().x.toFloat(), pts.first().y.toFloat())
                for (i in 1 until pts.size) {
                    val prev = pts[i - 1]
                    val cur = pts[i]
                    totalLenPx += kotlin.math.hypot(
                        (cur.x - prev.x).toDouble(),
                        (cur.y - prev.y).toDouble()
                    )
                    lineTo(cur.x.toFloat(), cur.y.toFloat())
                }
            }
            val duration = when {
                useExplicitSingleDuration -> strokeDurationMs.coerceIn(180L, 2500L)
                isDenseText -> (65L + (totalLenPx * 0.45).toLong()).coerceIn(90L, 1200L)
                else -> (140L + (totalLenPx * 0.65).toLong()).coerceIn(160L, 1800L)
            }
            val stroke = GestureDescription.StrokeDescription(path, 0L, duration)
            if (dispatchGestureAsync(GestureDescription.Builder().addStroke(stroke).build())) {
                succeededCount += 1
            }
            if (idx < cleanStrokes.lastIndex) {
                delay(liftDelayMs)
            }
        }
        return succeededCount > 0
    }

    suspend fun scroll(direction: ScrollDirection): Boolean {
        val (w, h) = getScreenSize()
        return when (direction) {
            ScrollDirection.DOWN -> swipe(w / 2, (h * 0.74f).toInt(), w / 2, (h * 0.28f).toInt(), 360L)
            ScrollDirection.UP -> swipe(w / 2, (h * 0.28f).toInt(), w / 2, (h * 0.74f).toInt(), 360L)
            ScrollDirection.RIGHT -> swipe((w * 0.80f).toInt(), h / 2, (w * 0.20f).toInt(), h / 2, 320L)
            ScrollDirection.LEFT -> swipe((w * 0.20f).toInt(), h / 2, (w * 0.80f).toInt(), h / 2, 320L)
        }
    }

    fun typeText(text: String): Boolean {
        val root = rootInActiveWindow ?: return false
        return try {
            val focused = findEditableNode(root) ?: return false
            focused.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
            focused.performAction(AccessibilityNodeInfo.ACTION_CLICK)
            val args = Bundle().apply {
                putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
            }
            val result = focused.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
            if (focused !== root) {
                focused.safeRecycle()
            }
            result
        } finally {
            root.safeRecycle()
        }
    }

    suspend fun tapText(query: String): Pair<Boolean, ScreenPoint?> {
        val needle = query.trim()
        if (needle.isEmpty()) return false to null
        val root = rootInActiveWindow ?: return false to null
        val match = try {
            findBestMatchingNode(root, needle)
        } finally {
            root.safeRecycle()
        } ?: return false to null

        val ok = tap(match.x, match.y)
        return ok to ScreenPoint(match.x, match.y)
    }

    suspend fun scrollFind(
        query: String,
        direction: ScrollDirection,
        maxScrolls: Int
    ): String {
        val needle = query.trim()
        if (needle.isEmpty()) return "Failed: empty query"

        val initialNodes = extractUiTree()
        findMatchInNodes(initialNodes, needle)?.let { hit ->
            val label = hit.text.ifBlank { hit.contentDescription.ifBlank { needle } }
            return "found '$label' at (${hit.x},${hit.y})"
        }

        fun viewportSig(nodes: List<ScreenNode>): String {
            return nodes.take(24).joinToString("|") {
                "${it.text.take(24)}:${it.contentDescription.take(20)}:${it.x},${it.y}"
            }
        }

        var prevSig = viewportSig(initialNodes)
        val limit = maxScrolls.coerceIn(2, 10)
        var totalScrolls = 0
        var primaryMoved = false
        var hitBoundary = false

        for (i in 1..limit) {
            if (!scroll(direction)) {
                return "Failed scroll on step $i"
            }
            totalScrolls += 1
            delay(430L)
            val afterNodes = extractUiTree()
            findMatchInNodes(afterNodes, needle)?.let { hit ->
                val label = hit.text.ifBlank { hit.contentDescription.ifBlank { needle } }
                return "found '$label' at (${hit.x},${hit.y}) after $totalScrolls scroll(s)"
            }
            val nextSig = viewportSig(afterNodes)
            if (nextSig == prevSig) {
                hitBoundary = true
                break
            }
            primaryMoved = true
            prevSig = nextSig
        }

        // Human-like fallback: if scrolling down didn't find it (e.g. list started mid-page or at bottom), check upward too.
        val reverseDir = when (direction) {
            ScrollDirection.DOWN -> ScrollDirection.UP
            ScrollDirection.UP -> ScrollDirection.DOWN
            else -> null
        }
        if (reverseDir != null && (hitBoundary || primaryMoved)) {
            val reverseChecks = if (primaryMoved) 4 else 3
            for (r in 1..reverseChecks) {
                if (!scroll(reverseDir)) break
                totalScrolls += 1
                delay(430L)
                val revNodes = extractUiTree()
                findMatchInNodes(revNodes, needle)?.let { hit ->
                    val label = hit.text.ifBlank { hit.contentDescription.ifBlank { needle } }
                    return "found '$label' at (${hit.x},${hit.y}) after scanning ${reverseDir.wireName} ($totalScrolls total scrolls)"
                }
                val revSig = viewportSig(revNodes)
                if (revSig == prevSig) break
                prevSig = revSig
            }
        }

        return if (!primaryMoved && hitBoundary) {
            "Failed: screen could not scroll for '$needle' — try Search bar/icon, switch tabs, or go Back"
        } else {
            "Failed: '$needle' not visible after $totalScrolls scroll(s) — try Search bar/icon, switch tabs, or go Back"
        }
    }

    suspend fun closeCurrent(mode: String = "auto"): String {
        val normalizedMode = mode.trim().lowercase()
        val (fgPkg, nodes) = captureScreenState()

        if (normalizedMode == "all") {
            if (!isRecentsPackage(fgPkg)) {
                if (!pressRecents()) return "Failed opening Recents"
                delay(550L)
            }
            val recentsNodes = extractUiTree()
            val clearAllNode = findRecentsClearAllNode(recentsNodes)
            if (clearAllNode != null && tap(clearAllNode.x, clearAllNode.y)) {
                delay(420L)
                pressHome()
                return "cleared all recent apps"
            }
            pressHome()
            return "Failed: Clear all button not found in Recents"
        }

        if (normalizedMode != "app") {
            val popupDismiss = findPopupDismissNode(nodes)
            if (popupDismiss != null) {
                if (tap(popupDismiss.x, popupDismiss.y)) {
                    val label = popupDismiss.text.ifBlank { popupDismiss.contentDescription.ifBlank { "popup" } }
                    return "closed popup ($label)"
                }
            }
            if (normalizedMode == "popup") {
                return if (pressBack()) "closed popup via back" else "Failed close popup"
            }
        }

        if (fgPkg == packageName) {
            pressHome()
            return "minimized SkyPilot"
        }
        if (isLauncherPackage(fgPkg)) {
            return "already on home screen"
        }

        val fgLabel = DeviceControlHelper.resolveAppLabelForPackage(this, fgPkg)
        if (!pressRecents()) {
            return if (pressHome()) "minimized $fgPkg" else "Failed close app"
        }
        delay(540L)

        val (w, h) = getScreenSize()
        val recentsRoot = rootInActiveWindow
        val swiped = try {
            performOemSmartRecentsDismiss(recentsRoot, fgLabel, w, h)
        } finally {
            recentsRoot?.safeRecycle()
        }
        delay(380L)

        val afterPkg = rootInActiveWindow?.let { root ->
            try {
                root.packageName?.toString().orEmpty()
            } finally {
                root.safeRecycle()
            }
        }.orEmpty()
        if (afterPkg.isBlank() || afterPkg.contains("systemui", ignoreCase = true) || afterPkg == fgPkg || isRecentsPackage(afterPkg)) {
            pressHome()
        }

        val closedName = fgLabel.ifBlank { fgPkg }
        return if (swiped) "closed $closedName" else "minimized $closedName"
    }

    fun pressBack(): Boolean = performGlobalAction(GLOBAL_ACTION_BACK)

    fun pressHome(): Boolean = performGlobalAction(GLOBAL_ACTION_HOME)

    fun pressRecents(): Boolean = performGlobalAction(GLOBAL_ACTION_RECENTS)

    fun openNotifications(): Boolean = performGlobalAction(GLOBAL_ACTION_NOTIFICATIONS)

    fun openQuickSettings(): Boolean = performGlobalAction(GLOBAL_ACTION_QUICK_SETTINGS)

    fun takeScreenshotAction(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            performGlobalAction(GLOBAL_ACTION_TAKE_SCREENSHOT)
        } else {
            false
        }
    }

    @Volatile
    private var lastOnDemandScreenshotMs: Long = 0L

    suspend fun captureOnDemandScreenshotBase64(): String? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return null
        val elapsed = System.currentTimeMillis() - lastOnDemandScreenshotMs
        if (elapsed in 0 until 1050L) {
            delay((1050L - elapsed).coerceAtMost(550L))
        }
        val softwareBitmap = withTimeoutOrNull(1800L) {
            suspendCancellableCoroutine<Bitmap?> { continuation ->
                try {
                    takeScreenshot(
                        Display.DEFAULT_DISPLAY,
                        mainExecutor,
                        object : TakeScreenshotCallback {
                            override fun onSuccess(screenshot: ScreenshotResult) {
                                lastOnDemandScreenshotMs = System.currentTimeMillis()
                                val hwBuffer = screenshot.hardwareBuffer
                                var hwBitmap: Bitmap? = null
                                val copy = try {
                                    hwBitmap = Bitmap.wrapHardwareBuffer(hwBuffer, screenshot.colorSpace)
                                    hwBitmap?.copy(Bitmap.Config.ARGB_8888, false)
                                } catch (_: Exception) {
                                    null
                                } finally {
                                    hwBitmap?.recycle()
                                    try {
                                        hwBuffer.close()
                                    } catch (_: Exception) {
                                    }
                                }
                                if (continuation.isActive) continuation.resume(copy) else copy?.recycle()
                            }

                            override fun onFailure(errorCode: Int) {
                                if (continuation.isActive) continuation.resume(null)
                            }
                        }
                    )
                } catch (_: Exception) {
                    if (continuation.isActive) continuation.resume(null)
                }
            }
        } ?: return null

        return withContext(Dispatchers.Default) {
            var scaled: Bitmap? = null
            try {
                val maxEdge = max(softwareBitmap.width, softwareBitmap.height)
                val toCompress = if (maxEdge > ON_DEMAND_MAX_EDGE) {
                    val scale = ON_DEMAND_MAX_EDGE.toFloat() / maxEdge.toFloat()
                    val w = (softwareBitmap.width * scale).toInt().coerceAtLeast(160)
                    val h = (softwareBitmap.height * scale).toInt().coerceAtLeast(160)
                    Bitmap.createScaledBitmap(softwareBitmap, w, h, true).also { scaled = it }
                } else {
                    softwareBitmap
                }
                val out = ByteArrayOutputStream()
                toCompress.compress(Bitmap.CompressFormat.JPEG, ON_DEMAND_JPEG_QUALITY, out)
                Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
            } catch (_: Exception) {
                null
            } finally {
                scaled?.let { if (it !== softwareBitmap) it.recycle() }
                softwareBitmap.recycle()
            }
        }
    }

    fun lockScreen(): String {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            if (performGlobalAction(GLOBAL_ACTION_LOCK_SCREEN)) "screen locked" else "Failed locking screen"
        } else {
            "Failed: screen lock requires Android 9+"
        }
    }

    fun toggleSpeakerphone(mode: String): String = ContactsAndCallHelper.toggleSpeakerphone(this, mode)

    fun setBrightness(level: Int?, delta: String, auto: Boolean): String =
        DeviceControlHelper.setBrightness(this, level, delta, auto)

    fun setDnd(mode: String): String = DeviceControlHelper.setDnd(this, mode)

    fun readNotifications(query: String): String =
        SkyPilotNotificationListenerService.readNotificationsSummary(this, query)

    fun dismissNotifications(target: String): String =
        SkyPilotNotificationListenerService.dismissNotifications(this, target)

    fun pressEnter(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return false
        val root = rootInActiveWindow ?: return false
        return try {
            val focused = findEditableNode(root) ?: return false
            val ok = focused.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER.id)
            if (focused !== root) focused.safeRecycle()
            ok
        } finally {
            root.safeRecycle()
        }
    }

    fun setClipboard(text: String): Boolean {
        return try {
            val manager = getSystemService(ClipboardManager::class.java) ?: return false
            manager.setPrimaryClip(ClipData.newPlainText("SkyPilot", text))
            true
        } catch (_: Exception) {
            false
        }
    }

    fun copySelection(): Boolean {
        val root = rootInActiveWindow ?: return false
        return try {
            val focused = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
                ?: root.findFocus(AccessibilityNodeInfo.FOCUS_ACCESSIBILITY)
                ?: findFirstEditable(root)
                ?: return false
            val ok = focused.performAction(AccessibilityNodeInfo.ACTION_COPY)
            if (!ok) {
                val text = focused.text?.toString().orEmpty()
                if (text.isNotEmpty()) {
                    setClipboard(text)
                } else {
                    false
                }
            } else {
                true
            }.also {
                if (focused !== root) focused.safeRecycle()
            }
        } finally {
            root.safeRecycle()
        }
    }

    fun pasteText(): Boolean {
        val root = rootInActiveWindow ?: return false
        return try {
            val focused = findEditableNode(root) ?: return false
            focused.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
            val pasted = focused.performAction(AccessibilityNodeInfo.ACTION_PASTE)
            val ok = if (pasted) {
                true
            } else {
                val clip = getSystemService(ClipboardManager::class.java)
                    ?.primaryClip
                    ?.takeIf { it.itemCount > 0 }
                    ?.getItemAt(0)
                    ?.coerceToText(this)
                    ?.toString()
                    .orEmpty()
                if (clip.isEmpty()) {
                    false
                } else {
                    val args = Bundle().apply {
                        putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, clip)
                    }
                    focused.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
                }
            }
            if (focused !== root) focused.safeRecycle()
            ok
        } finally {
            root.safeRecycle()
        }
    }

    fun clearText(): Boolean {
        val root = rootInActiveWindow ?: return false
        return try {
            val focused = findEditableNode(root) ?: return false
            focused.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
            val args = Bundle().apply {
                putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, "")
            }
            val ok = focused.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
            if (focused !== root) focused.safeRecycle()
            ok
        } finally {
            root.safeRecycle()
        }
    }

    fun deleteChars(count: Int = 1): Boolean {
        val root = rootInActiveWindow ?: return false
        return try {
            val focused = findEditableNode(root) ?: return false
            focused.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
            val current = focused.text?.toString().orEmpty()
            if (current.isEmpty()) {
                if (focused !== root) focused.safeRecycle()
                return false
            }
            val selStart = focused.textSelectionStart
            val selEnd = focused.textSelectionEnd
            val endPos = if (selEnd in 0..current.length) selEnd else current.length
            val startPos = if (selStart in 0..endPos) selStart else endPos
            val newText: String
            val newCursor: Int
            if (startPos < endPos) {
                val extra = (count - 1).coerceAtLeast(0)
                val cutFrom = (startPos - extra).coerceAtLeast(0)
                newText = current.removeRange(cutFrom, endPos)
                newCursor = cutFrom
            } else {
                val cutFrom = (endPos - count.coerceAtLeast(1)).coerceAtLeast(0)
                newText = current.removeRange(cutFrom, endPos)
                newCursor = cutFrom
            }
            val args = Bundle().apply {
                putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, newText)
            }
            val ok = focused.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
            if (ok) {
                val selArgs = Bundle().apply {
                    putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_START_INT, newCursor)
                    putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_END_INT, newCursor)
                }
                focused.performAction(AccessibilityNodeInfo.ACTION_SET_SELECTION, selArgs)
            }
            if (focused !== root) focused.safeRecycle()
            ok
        } finally {
            root.safeRecycle()
        }
    }

    fun selectAll(): Boolean {
        val root = rootInActiveWindow ?: return false
        return try {
            val focused = findEditableNode(root) ?: return false
            focused.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
            val len = focused.text?.length ?: 0
            val args = Bundle().apply {
                putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_START_INT, 0)
                putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_END_INT, len)
            }
            val ok = focused.performAction(AccessibilityNodeInfo.ACTION_SET_SELECTION, args)
            if (focused !== root) focused.safeRecycle()
            ok
        } finally {
            root.safeRecycle()
        }
    }

    fun shareText(text: String): Boolean {
        val cleaned = text.trim()
        if (cleaned.isEmpty()) return false
        return try {
            val send = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_TEXT, cleaned)
            }
            val chooser = Intent.createChooser(send, "Share via").apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            startActivity(chooser)
            true
        } catch (_: Exception) {
            false
        }
    }

    fun adjustVolume(direction: String): Boolean {
        return try {
            val audio = getSystemService(AudioManager::class.java) ?: return false
            val flag = when (direction.trim().lowercase()) {
                "up" -> AudioManager.ADJUST_RAISE
                "down" -> AudioManager.ADJUST_LOWER
                "mute" -> AudioManager.ADJUST_MUTE
                "unmute" -> AudioManager.ADJUST_UNMUTE
                else -> return false
            }
            audio.adjustStreamVolume(AudioManager.STREAM_MUSIC, flag, AudioManager.FLAG_SHOW_UI)
            true
        } catch (_: Exception) {
            false
        }
    }

    fun openUrl(url: String): Boolean {
        val cleaned = url.trim()
        if (cleaned.isEmpty()) return false
        return try {
            val uri = Uri.parse(cleaned)
            val scheme = uri.scheme?.lowercase()
            if (scheme != "http" && scheme != "https") return false
            val intent = Intent(Intent.ACTION_VIEW, uri).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            startActivity(intent)
            true
        } catch (_: Exception) {
            false
        }
    }

    fun webSearch(query: String): Boolean {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return false
        val encoded = URLEncoder.encode(trimmed, "UTF-8")
        return openUrl("https://www.google.com/search?q=$encoded")
    }

    fun openSettings(section: String): Boolean {
        val action = when (section.trim().lowercase()) {
            "wifi", "wi-fi" -> Settings.ACTION_WIFI_SETTINGS
            "bluetooth", "bt" -> Settings.ACTION_BLUETOOTH_SETTINGS
            "display", "brightness" -> Settings.ACTION_DISPLAY_SETTINGS
            "sound", "volume" -> Settings.ACTION_SOUND_SETTINGS
            "battery" -> Settings.ACTION_BATTERY_SAVER_SETTINGS
            "apps", "applications" -> Settings.ACTION_APPLICATION_SETTINGS
            "storage" -> Settings.ACTION_INTERNAL_STORAGE_SETTINGS
            "accessibility" -> Settings.ACTION_ACCESSIBILITY_SETTINGS
            else -> Settings.ACTION_SETTINGS
        }
        return try {
            val intent = Intent(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            startActivity(intent)
            true
        } catch (_: Exception) {
            false
        }
    }

    fun openApp(nameOrPackage: String): Boolean {
        val query = nameOrPackage.trim()
        if (query.isEmpty()) return false
        val pm = packageManager
        val directIntent = pm.getLaunchIntentForPackage(query)
        if (directIntent != null) {
            return try {
                directIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                startActivity(directIntent)
                true
            } catch (_: Exception) {
                false
            }
        }
        val bestMatch = DeviceControlHelper.findBestApp(this, query)
        if (bestMatch != null) {
            val intent = pm.getLaunchIntentForPackage(bestMatch.packageName)
            if (intent != null) {
                return try {
                    intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    startActivity(intent)
                    true
                } catch (_: Exception) {
                    false
                }
            }
        }
        val mainIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val launchables = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.queryIntentActivities(mainIntent, PackageManager.ResolveInfoFlags.of(0L))
        } else {
            @Suppress("DEPRECATION")
            pm.queryIntentActivities(mainIntent, 0)
        }
        val match = launchables.firstOrNull { info ->
            val label = info.loadLabel(pm).toString()
            label.equals(query, ignoreCase = true) ||
                info.activityInfo.packageName.equals(query, ignoreCase = true)
        } ?: launchables.firstOrNull { info ->
            val label = info.loadLabel(pm).toString()
            label.contains(query, ignoreCase = true) ||
                info.activityInfo.packageName.contains(query, ignoreCase = true)
        }
        if (match == null) {
            return DeviceControlHelper.launchKnownAppFallback(this, query) != null
        }
        val intent = pm.getLaunchIntentForPackage(match.activityInfo.packageName) ?: return false
        return try {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            startActivity(intent)
            true
        } catch (_: Exception) {
            false
        }
    }

    fun dialNumber(target: String): String {
        val cleaned = target.trim()
        if (cleaned.isEmpty()) return "Failed: empty phone target"
        val resolved = ContactsAndCallHelper.resolveCallTarget(this, cleaned)
        if (resolved.isNotEmpty()) {
            val first = resolved.first()
            return ContactsAndCallHelper.openDialer(this, first.phoneNumber, fallbackNote = false) +
                if (first.displayName != first.phoneNumber) " (${first.displayName})" else ""
        }
        val opened = openApp("Phone") || openApp("Contacts") || openApp("com.google.android.dialer")
        return if (opened) {
            "opened phone/contacts to search '$cleaned'"
        } else {
            "Failed: Phone app not found"
        }
    }

    fun sendSms(phoneOrContact: String, message: String): String {
        val trimmedTarget = phoneOrContact.trim()
        val resolvedPhone = when {
            ContactsAndCallHelper.looksLikePhoneNumber(trimmedTarget) ->
                ContactsAndCallHelper.cleanPhoneNumber(trimmedTarget)
            trimmedTarget.isNotEmpty() ->
                ContactsAndCallHelper.findMatchingContacts(this, trimmedTarget, 1)
                    .firstOrNull()
                    ?.phoneNumber
                    .orEmpty()
            else -> ""
        }
        val cleanMsg = message.trim()
        return try {
            val uri = if (resolvedPhone.isNotEmpty()) {
                Uri.parse("smsto:${Uri.encode(resolvedPhone)}")
            } else {
                Uri.parse("smsto:")
            }
            val intent = Intent(Intent.ACTION_SENDTO, uri).apply {
                if (cleanMsg.isNotEmpty()) {
                    putExtra("sms_body", cleanMsg)
                }
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            startActivity(intent)
            if (resolvedPhone.isNotEmpty()) {
                "opened SMS composer for $resolvedPhone"
            } else {
                "opened SMS composer"
            }
        } catch (_: Exception) {
            "Failed: SMS app not available"
        }
    }

    fun openWhatsApp(target: String, message: String): String {
        val cleanTarget = target.trim()
        val resolvedNumber = when {
            ContactsAndCallHelper.looksLikePhoneNumber(cleanTarget) ->
                ContactsAndCallHelper.cleanPhoneNumber(cleanTarget)
            cleanTarget.isNotEmpty() ->
                ContactsAndCallHelper.findMatchingContacts(this, cleanTarget, 1)
                    .firstOrNull()
                    ?.phoneNumber
                    .orEmpty()
            else -> ""
        }
        val digits = resolvedNumber.filter { it.isDigit() }
        if (digits.length >= 7) {
            return try {
                val url = buildString {
                    append("https://wa.me/")
                    append(digits)
                    if (message.isNotBlank()) {
                        append("?text=")
                        append(URLEncoder.encode(message.trim(), "UTF-8"))
                    }
                }
                val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
                    setPackage("com.whatsapp")
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                try {
                    startActivity(intent)
                } catch (_: Exception) {
                    val fallback = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    startActivity(fallback)
                }
                "opened WhatsApp chat ($digits)"
            } catch (_: Exception) {
                "Failed opening WhatsApp chat"
            }
        }
        val opened = openApp("com.whatsapp") || openApp("WhatsApp") || openApp("WhatsApp Business")
        return if (opened) {
            if (cleanTarget.isNotEmpty()) {
                "opened WhatsApp to find '$cleanTarget'"
            } else {
                "opened WhatsApp"
            }
        } else {
            "Failed: WhatsApp not installed"
        }
    }

    fun setAlarm(hour: Int, minute: Int, label: String): String {
        return try {
            val intent = Intent(AlarmClock.ACTION_SET_ALARM).apply {
                putExtra(AlarmClock.EXTRA_HOUR, hour.coerceIn(0, 23))
                putExtra(AlarmClock.EXTRA_MINUTES, minute.coerceIn(0, 59))
                if (label.isNotBlank()) {
                    putExtra(AlarmClock.EXTRA_MESSAGE, label.take(80))
                }
                putExtra(AlarmClock.EXTRA_SKIP_UI, true)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            startActivity(intent)
            String.format(java.util.Locale.US, "alarm set for %02d:%02d", hour.coerceIn(0, 23), minute.coerceIn(0, 59))
        } catch (_: Exception) {
            "Failed: Clock app unavailable"
        }
    }

    fun setTimer(seconds: Int, label: String): String {
        return try {
            val intent = Intent(AlarmClock.ACTION_SET_TIMER).apply {
                putExtra(AlarmClock.EXTRA_LENGTH, seconds.coerceIn(1, 86400))
                if (label.isNotBlank()) {
                    putExtra(AlarmClock.EXTRA_MESSAGE, label.take(80))
                }
                putExtra(AlarmClock.EXTRA_SKIP_UI, true)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            startActivity(intent)
            "timer set for ${seconds}s"
        } catch (_: Exception) {
            "Failed: Clock timer unavailable"
        }
    }

    fun toggleTorch(mode: String): String {
        registerTorchCallbackIfPossible()
        return DeviceControlHelper.toggleTorch(this, mode)
    }

    fun mediaControl(command: String): String {
        val keyCode = when (command.trim().lowercase()) {
            "play_pause" -> KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE
            "next" -> KeyEvent.KEYCODE_MEDIA_NEXT
            "previous" -> KeyEvent.KEYCODE_MEDIA_PREVIOUS
            "stop" -> KeyEvent.KEYCODE_MEDIA_STOP
            else -> return "Failed: unknown media command"
        }
        return try {
            val audio = getSystemService(AudioManager::class.java) ?: return "Failed: AudioManager unavailable"
            audio.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, keyCode))
            audio.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, keyCode))
            "media $command"
        } catch (_: Exception) {
            "Failed media control"
        }
    }

    fun openCamera(mode: String): String {
        return try {
            val action = if (mode.equals("video", ignoreCase = true)) {
                MediaStore.INTENT_ACTION_VIDEO_CAMERA
            } else {
                MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA
            }
            val intent = Intent(action).apply {
                if (mode.equals("selfie", ignoreCase = true)) {
                    putExtra("android.intent.extras.CAMERA_FACING", 1)
                    putExtra("android.intent.extras.LENS_FACING_FRONT", 1)
                }
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            startActivity(intent)
            "opened camera ($mode)"
        } catch (_: Exception) {
            "Failed: Camera app unavailable"
        }
    }

    private fun findMatchInNodes(nodes: List<ScreenNode>, needle: String): ScreenNode? {
        val q = needle.trim().lowercase()
        if (q.isEmpty()) return null
        val qTokens = q.split(Regex("\\s+")).filter { it.length >= 2 }
        fun score(node: ScreenNode): Int {
            val fields = listOf(node.text, node.contentDescription, node.hint)
            var best = 0
            for (raw in fields) {
                val f = raw.trim().lowercase()
                if (f.isEmpty()) continue
                val s = when {
                    f == q -> 100
                    f.startsWith(q) -> 80
                    f.contains(q) -> 60
                    qTokens.size >= 2 && qTokens.all { tok -> f.contains(tok) } -> 50
                    else -> 0
                }
                if (s > best) best = s
            }
            if (best > 0 && node.clickable) best += 15
            if (best > 0 && node.enabled) best += 5
            return best
        }
        return nodes.map { it to score(it) }
            .filter { it.second > 0 }
            .maxByOrNull { it.second }
            ?.first
    }

    private fun findBestMatchingNode(root: AccessibilityNodeInfo, needle: String): ScreenNode? {
        val (w, h) = getScreenSize()
        val nodes = UiTreeExtractor.extract(root, w, h, skipPackageName = packageName)
        return findMatchInNodes(nodes, needle)
    }

    private fun findPopupDismissNode(nodes: List<ScreenNode>): ScreenNode? {
        val hasModalHint = nodes.any { n ->
            val res = n.resourceId.lowercase()
            val cls = n.className.lowercase()
            res.contains("dialog") || res.contains("popup") || res.contains("modal") ||
                res.contains("bottom_sheet") || cls.contains("dialog")
        }
        return nodes.firstOrNull { n ->
            if (!n.clickable && n.text.isBlank() && n.contentDescription.isBlank()) return@firstOrNull false
            val t = n.text.trim().lowercase()
            val d = n.contentDescription.trim().lowercase()
            val r = n.resourceId.substringAfterLast('/').lowercase()
            val explicitLabel = t in POPUP_CLOSE_LABELS || d in POPUP_CLOSE_LABELS
            val explicitRes = r in POPUP_CLOSE_RES_IDS
            explicitLabel || (hasModalHint && (explicitRes || t == "cancel" || d == "cancel"))
        }
    }

    private suspend fun performOemSmartRecentsDismiss(
        root: AccessibilityNodeInfo?,
        fgAppLabel: String,
        screenWidth: Int,
        screenHeight: Int
    ): Boolean {
        val recentsPkg = root?.packageName?.toString()?.lowercase().orEmpty()
        val isMiuiGrid = recentsPkg.contains("miui") || recentsPkg.contains("globallauncher")
        val nodes = if (root != null) {
            UiTreeExtractor.extract(root, screenWidth, screenHeight, skipPackageName = packageName)
        } else {
            emptyList()
        }

        val matchedHeader = if (fgAppLabel.isNotBlank()) {
            val needle = fgAppLabel.lowercase()
            nodes.firstOrNull { n ->
                n.text.lowercase() == needle ||
                    n.contentDescription.lowercase().contains(needle) ||
                    n.text.lowercase().contains(needle)
            }
        } else {
            null
        }

        val cardX = (matchedHeader?.x ?: (screenWidth / 2)).coerceIn(screenWidth / 6, screenWidth * 5 / 6)
        val cardY = if (matchedHeader != null) {
            (matchedHeader.y + (screenHeight * 0.14f).toInt()).coerceIn(screenHeight / 4, (screenHeight * 0.72f).toInt())
        } else {
            (screenHeight * 0.54f).toInt()
        }

        return if (isMiuiGrid) {
            val targetX = if (cardX < screenWidth / 2) {
                (cardX - (screenWidth * 0.44f).toInt()).coerceAtLeast(12)
            } else {
                (cardX + (screenWidth * 0.44f).toInt()).coerceAtMost(screenWidth - 12)
            }
            swipe(x1 = cardX, y1 = cardY, x2 = targetX, y2 = cardY, durationMs = 240L)
        } else {
            swipe(
                x1 = cardX,
                y1 = cardY,
                x2 = cardX,
                y2 = (screenHeight * 0.08f).toInt(),
                durationMs = 240L
            )
        }
    }

    private fun findRecentsClearAllNode(nodes: List<ScreenNode>): ScreenNode? {
        return nodes.firstOrNull { n ->
            val t = n.text.trim().lowercase()
            val d = n.contentDescription.trim().lowercase()
            val r = n.resourceId.substringAfterLast('/').lowercase()
            t in CLEAR_ALL_LABELS || d in CLEAR_ALL_LABELS || r in CLEAR_ALL_RES_IDS
        }
    }

    private fun isRecentsPackage(pkg: String): Boolean {
        val p = pkg.lowercase()
        return p.contains("systemui") || p.contains("launcher") || p.contains("miui.home")
    }

    private fun isLauncherPackage(pkg: String): Boolean {
        val p = pkg.lowercase()
        return p.contains("launcher") ||
            p == "com.miui.home" ||
            p == "com.mi.android.globallauncher" ||
            p == "com.oppo.launcher" ||
            p == "com.bbk.launcher2" ||
            p == "com.huawei.android.launcher" ||
            p == "com.android.systemui"
    }

    private fun findEditableNode(root: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        val focused = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
        if (focused != null) {
            if (focused.isEditable) return focused
            if (focused !== root) focused.safeRecycle()
        }
        return findFirstEditable(root)
    }

    private fun findFirstEditable(node: AccessibilityNodeInfo?): AccessibilityNodeInfo? {
        if (node == null) return null
        if (node.isVisibleToUser && node.isEditable) return node
        for (i in 0 until node.childCount) {
            val child = node.getChild(i) ?: continue
            val found = findFirstEditable(child)
            if (found != null) {
                if (child !== found) child.safeRecycle()
                return found
            }
            child.safeRecycle()
        }
        return null
    }

    private suspend fun dispatchGestureAsync(gesture: GestureDescription): Boolean {
        return suspendCancellableCoroutine { continuation ->
            val started = try {
                dispatchGesture(
                    gesture,
                    object : GestureResultCallback() {
                        override fun onCompleted(gestureDescription: GestureDescription?) {
                            if (continuation.isActive) continuation.resume(true)
                        }

                        override fun onCancelled(gestureDescription: GestureDescription?) {
                            if (continuation.isActive) continuation.resume(false)
                        }
                    },
                    null
                )
            } catch (_: Exception) {
                false
            }
            if (!started && continuation.isActive) {
                continuation.resume(false)
            }
        }
    }

    companion object {
        private const val ON_DEMAND_MAX_EDGE = 720
        private const val ON_DEMAND_JPEG_QUALITY = 78

        private val POPUP_CLOSE_LABELS = setOf(
            "close",
            "dismiss",
            "not now",
            "no thanks",
            "skip",
            "×",
            "✕",
            "close dialog",
            "close ad",
            "close popup",
            "band karein",
            "band karo"
        )

        private val POPUP_CLOSE_RES_IDS = setOf(
            "close",
            "close_btn",
            "close_button",
            "btn_close",
            "iv_close",
            "dismiss",
            "dismiss_button",
            "cancel_button"
        )

        private val CLEAR_ALL_LABELS = setOf(
            "clear all",
            "close all",
            "dismiss all",
            "clear",
            "sabhi hatayein",
            "sab hatayein"
        )

        private val CLEAR_ALL_RES_IDS = setOf(
            "clear_all",
            "clear_all_button",
            "dismiss_all",
            "recents_clear_all",
            "btn_clear_all"
        )

        @Volatile
        var instance: SkyPilotAccessibilityService? = null
            private set

        private val _isConnected = MutableStateFlow(false)
        val isConnected: StateFlow<Boolean> = _isConnected.asStateFlow()

        private val _foregroundPackage = MutableStateFlow("unknown")
        val foregroundPackage: StateFlow<String> = _foregroundPackage.asStateFlow()
    }
}
