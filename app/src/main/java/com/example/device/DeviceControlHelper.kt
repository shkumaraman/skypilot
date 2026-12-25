package com.example.device

import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings

data class InstalledAppEntry(
    val label: String,
    val packageName: String
)

object DeviceControlHelper {

    @Volatile
    private var cachedApps: List<InstalledAppEntry> = emptyList()

    @Volatile
    private var cachedAtMs: Long = 0L

    private const val CACHE_TTL_MS = 3 * 60 * 1000L

    private val COMMON_ALIASES = mapOf(
        "yt" to listOf("youtube"),
        "yt studio" to listOf("studio", "youtube studio"),
        "gpay" to listOf("google pay", "tez"),
        "wa" to listOf("whatsapp"),
        "insta" to listOf("instagram"),
        "fb" to listOf("facebook"),
        "tg" to listOf("telegram"),
        "wp" to listOf("whatsapp"),
        "calc" to listOf("calculator"),
        "cam" to listOf("camera"),
        "msg" to listOf("messages"),
        "dialer" to listOf("phone")
    )

    fun canWriteSystemSettings(context: Context): Boolean {
        return try {
            Settings.System.canWrite(context)
        } catch (_: Exception) {
            false
        }
    }

    fun hasDndAccess(context: Context): Boolean {
        return try {
            context.getSystemService(NotificationManager::class.java)
                ?.isNotificationPolicyAccessGranted == true
        } catch (_: Exception) {
            false
        }
    }

    fun openWriteSettingsScreen(context: Context) {
        try {
            val intent = Intent(
                Settings.ACTION_MANAGE_WRITE_SETTINGS,
                Uri.parse("package:${context.packageName}")
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
        } catch (_: Exception) {
            try {
                context.startActivity(
                    Intent(Settings.ACTION_DISPLAY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
            } catch (_: Exception) {
            }
        }
    }

    fun openDndAccessScreen(context: Context) {
        try {
            val intent = Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
        } catch (_: Exception) {
        }
    }

    fun setBrightness(
        context: Context,
        levelPercent: Int?,
        delta: String,
        auto: Boolean
    ): String {
        if (!canWriteSystemSettings(context)) {
            openWriteSettingsScreen(context)
            return "Failed: Enable Modify System Settings permission to control brightness"
        }
        val resolver = context.contentResolver
        return try {
            if (auto) {
                Settings.System.putInt(
                    resolver,
                    Settings.System.SCREEN_BRIGHTNESS_MODE,
                    Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC
                )
                return "auto brightness enabled"
            }
            Settings.System.putInt(
                resolver,
                Settings.System.SCREEN_BRIGHTNESS_MODE,
                Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL
            )
            val currentRaw = try {
                Settings.System.getInt(resolver, Settings.System.SCREEN_BRIGHTNESS)
            } catch (_: Exception) {
                128
            }.coerceIn(5, 255)

            val targetRaw = when {
                levelPercent != null -> {
                    val pct = levelPercent.coerceIn(1, 100)
                    ((pct / 100f) * 255f).toInt().coerceIn(5, 255)
                }
                delta.equals("up", ignoreCase = true) || delta.equals("max", ignoreCase = true) -> {
                    if (delta.equals("max", ignoreCase = true)) 255 else (currentRaw + 52).coerceAtMost(255)
                }
                delta.equals("down", ignoreCase = true) || delta.equals("min", ignoreCase = true) -> {
                    if (delta.equals("min", ignoreCase = true)) 12 else (currentRaw - 52).coerceAtLeast(10)
                }
                else -> currentRaw
            }
            Settings.System.putInt(resolver, Settings.System.SCREEN_BRIGHTNESS, targetRaw)
            val pctShown = ((targetRaw / 255f) * 100f).toInt().coerceIn(1, 100)
            "brightness set to $pctShown%"
        } catch (_: Exception) {
            "Failed adjusting brightness"
        }
    }

    fun setDnd(context: Context, mode: String): String {
        val nm = context.getSystemService(NotificationManager::class.java)
            ?: return "Failed: NotificationManager unavailable"
        if (!nm.isNotificationPolicyAccessGranted) {
            openDndAccessScreen(context)
            return "Failed: Enable Do Not Disturb access in Setup"
        }
        return try {
            val current = nm.currentInterruptionFilter
            val target = when (mode.trim().lowercase()) {
                "off", "disable", "all" -> NotificationManager.INTERRUPTION_FILTER_ALL
                "silent", "none" -> NotificationManager.INTERRUPTION_FILTER_NONE
                "alarms" -> NotificationManager.INTERRUPTION_FILTER_ALARMS
                "on", "enable", "priority" -> NotificationManager.INTERRUPTION_FILTER_PRIORITY
                else -> {
                    if (current == NotificationManager.INTERRUPTION_FILTER_ALL) {
                        NotificationManager.INTERRUPTION_FILTER_PRIORITY
                    } else {
                        NotificationManager.INTERRUPTION_FILTER_ALL
                    }
                }
            }
            nm.setInterruptionFilter(target)
            if (target == NotificationManager.INTERRUPTION_FILTER_ALL) {
                "Do Not Disturb off"
            } else {
                "Do Not Disturb on"
            }
        } catch (_: Exception) {
            "Failed updating Do Not Disturb"
        }
    }

    @Volatile
    private var torchEnabled: Boolean = false

    @Volatile
    private var appTorchCallbackRegistered: Boolean = false

    fun ensureTorchCallbackRegistered(context: Context) {
        if (appTorchCallbackRegistered) return
        try {
            val cm = context.applicationContext.getSystemService(android.hardware.camera2.CameraManager::class.java)
                ?: return
            cm.registerTorchCallback(
                object : android.hardware.camera2.CameraManager.TorchCallback() {
                    override fun onTorchModeChanged(cameraId: String, enabled: Boolean) {
                        torchEnabled = enabled
                    }
                },
                android.os.Handler(android.os.Looper.getMainLooper())
            )
            appTorchCallbackRegistered = true
        } catch (_: Exception) {
        }
    }

    fun toggleTorch(context: Context, mode: String): String {
        val appCtx = context.applicationContext
        ensureTorchCallbackRegistered(appCtx)
        return try {
            val cm = appCtx.getSystemService(android.hardware.camera2.CameraManager::class.java)
                ?: return "Failed: CameraManager unavailable"
            val camId = cm.cameraIdList.firstOrNull { id ->
                val chars = cm.getCameraCharacteristics(id)
                val hasFlash = chars.get(android.hardware.camera2.CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
                val facing = chars.get(android.hardware.camera2.CameraCharacteristics.LENS_FACING)
                hasFlash && facing == android.hardware.camera2.CameraCharacteristics.LENS_FACING_BACK
            } ?: cm.cameraIdList.firstOrNull { id ->
                cm.getCameraCharacteristics(id)
                    .get(android.hardware.camera2.CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
            } ?: return "Failed: no flashlight hardware"

            val desired = when (mode.trim().lowercase()) {
                "on" -> true
                "off" -> false
                else -> !torchEnabled
            }
            cm.setTorchMode(camId, desired)
            torchEnabled = desired
            if (desired) "flashlight on" else "flashlight off"
        } catch (e: android.hardware.camera2.CameraAccessException) {
            when (e.reason) {
                android.hardware.camera2.CameraAccessException.CAMERA_IN_USE,
                android.hardware.camera2.CameraAccessException.MAX_CAMERAS_IN_USE ->
                    "Failed: flashlight busy while camera is in use"
                android.hardware.camera2.CameraAccessException.CAMERA_DISABLED ->
                    "Failed: camera flash disabled by device policy"
                else -> "Failed: flashlight unavailable (${e.reason})"
            }
        } catch (_: SecurityException) {
            "Failed: flashlight permission blocked by system"
        } catch (_: Exception) {
            "Failed toggling flashlight"
        }
    }

    fun updateObservedTorchState(enabled: Boolean) {
        torchEnabled = enabled
    }

    fun getInstalledApps(context: Context, forceRefresh: Boolean = false): List<InstalledAppEntry> {
        val now = System.currentTimeMillis()
        if (!forceRefresh && cachedApps.isNotEmpty() && now - cachedAtMs < CACHE_TTL_MS) {
            return cachedApps
        }
        val pm = context.packageManager
        val mainIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val launchables = try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.queryIntentActivities(mainIntent, PackageManager.ResolveInfoFlags.of(0L))
            } else {
                @Suppress("DEPRECATION")
                pm.queryIntentActivities(mainIntent, 0)
            }
        } catch (_: Exception) {
            emptyList()
        }

        val ownPkg = context.packageName
        val entries = launchables
            .mapNotNull { info ->
                val pkg = info.activityInfo?.packageName?.trim().orEmpty()
                if (pkg.isEmpty() || pkg == ownPkg) return@mapNotNull null
                val label = info.loadLabel(pm).toString().trim().ifEmpty { pkg.substringAfterLast('.') }
                InstalledAppEntry(label = label, packageName = pkg)
            }
            .distinctBy { it.packageName }
            .sortedBy { it.label.lowercase() }

        cachedApps = entries
        cachedAtMs = now
        return entries
    }

    fun findBestApp(context: Context, rawQuery: String): InstalledAppEntry? {
        val query = rawQuery.trim()
        if (query.isEmpty()) return null
        val apps = getInstalledApps(context)
        if (apps.isEmpty()) return null

        val lowerQ = query.lowercase()
        val compactQ = normalizeCompact(lowerQ)
        val expandedQueries = buildList {
            add(lowerQ)
            COMMON_ALIASES[lowerQ]?.forEach { add(it) }
        }

        var best: Pair<Int, InstalledAppEntry>? = null
        for (app in apps) {
            val labelLower = app.label.lowercase()
            val pkgLower = app.packageName.lowercase()
            val labelCompact = normalizeCompact(labelLower)
            var score = 0
            for (cand in expandedQueries) {
                val candCompact = normalizeCompact(cand)
                val s = when {
                    pkgLower == cand || labelLower == cand -> 100
                    labelCompact.isNotEmpty() && labelCompact == candCompact -> 95
                    labelLower.startsWith(cand) -> 85
                    labelLower.contains(cand) -> 75
                    pkgLower.contains(cand) -> 65
                    else -> {
                        val tokens = cand.split(Regex("\\s+")).filter { it.length >= 2 }
                        if (tokens.isNotEmpty() && tokens.all { labelLower.contains(it) }) 60 else 0
                    }
                }
                if (s > score) score = s
            }
            if (score == 0 && compactQ.length >= 3 && labelCompact.contains(compactQ)) {
                score = 55
            }
            if (score > (best?.first ?: 0)) {
                best = score to app
            }
        }
        return best?.second
    }

    fun buildPromptAppsHint(context: Context, goal: String, maxEntries: Int = 8): String {
        val apps = getInstalledApps(context)
        if (apps.isEmpty()) return ""
        return rankMatchingApps(apps, goal, maxEntries)
            .joinToString(", ") { "${it.label}=${it.packageName}" }
    }

    internal fun rankMatchingApps(
        apps: List<InstalledAppEntry>,
        goal: String,
        maxEntries: Int = 8
    ): List<InstalledAppEntry> {
        val goalLower = goal.lowercase()
        val goalWords = goalLower.split(Regex("[^a-z0-9]+")).filter { it.length >= 2 }
        if (goalWords.isEmpty()) return emptyList()

        return apps.mapNotNull { entry ->
            val l = entry.label.lowercase()
            var score = 0
            if (l.isNotEmpty() && goalLower.contains(l)) score += 100
            for (w in goalWords) {
                if (l.contains(w)) score += 30
                val aliasHits = COMMON_ALIASES[w]
                if (aliasHits != null && aliasHits.any { l.contains(it) }) score += 50
            }
            if (score > 0) entry to score else null
        }.sortedByDescending { it.second }
            .take(maxEntries)
            .map { it.first }
    }

    fun resolveAppLabelForPackage(context: Context, pkg: String): String {
        if (pkg.isBlank()) return ""
        getInstalledApps(context).firstOrNull { it.packageName == pkg }?.let { return it.label }
        return try {
            val pm = context.packageManager
            val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getApplicationInfo(pkg, PackageManager.ApplicationInfoFlags.of(0L))
            } else {
                @Suppress("DEPRECATION")
                pm.getApplicationInfo(pkg, 0)
            }
            pm.getApplicationLabel(info).toString()
        } catch (_: Exception) {
            ""
        }
    }

    private fun normalizeCompact(input: String): String {
        return input.lowercase().filter { it.isLetterOrDigit() }
    }
}
