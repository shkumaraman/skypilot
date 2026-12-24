package com.example.accessibility

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Path
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.util.DisplayMetrics
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import com.example.model.ScreenNode
import com.example.model.ScreenPoint
import com.example.model.ScrollDirection
import java.net.URLEncoder
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

class SkyPilotAccessibilityService : AccessibilityService() {

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        _isConnected.value = true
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
        if (instance === this) {
            instance = null
        }
        _isConnected.value = false
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        if (instance === this) {
            instance = null
        }
        _isConnected.value = false
        super.onDestroy()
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
        if (points.size < 2) return false
        val path = Path().apply {
            moveTo(points.first().x.toFloat(), points.first().y.toFloat())
            for (i in 1 until points.size) {
                lineTo(points[i].x.toFloat(), points[i].y.toFloat())
            }
        }
        val stroke = GestureDescription.StrokeDescription(path, 0L, durationMs.coerceIn(200L, 2500L))
        return dispatchGestureAsync(GestureDescription.Builder().addStroke(stroke).build())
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
        } ?: return false
        val intent = pm.getLaunchIntentForPackage(match.activityInfo.packageName) ?: return false
        return try {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            startActivity(intent)
            true
        } catch (_: Exception) {
            false
        }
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
        @Volatile
        var instance: SkyPilotAccessibilityService? = null
            private set

        private val _isConnected = MutableStateFlow(false)
        val isConnected: StateFlow<Boolean> = _isConnected.asStateFlow()

        private val _foregroundPackage = MutableStateFlow("unknown")
        val foregroundPackage: StateFlow<String> = _foregroundPackage.asStateFlow()
    }
}
