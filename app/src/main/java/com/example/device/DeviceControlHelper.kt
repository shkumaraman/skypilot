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

    private val COMMON_ALIASES = buildMap<String, List<String>> {
        val ytTargets = listOf("youtube", "com.google.android.youtube")
        listOf(
            "yt", "youtube", "you tube",
            "यूट्यूब", "युट्यूब", "यू ट्यूब", "यूटुब", "युटुब",
            "ইউটিউব", "ইউ টিউব",
            "યૂટ્યુબ", "યુટ્યુબ", "યુ ટ્યુબ",
            "ਯੂਟਿਊਬ", "ਯੂ ਟਿਊਬ",
            "யூடியூப்", "யூ டியூப்",
            "యూట్యూబ్", "యూ ట్యూబ్",
            "ಯೂಟ್ಯೂಬ್", "ಯೂ ಟ್ಯೂಬ್",
            "യൂട്യൂബ്", "യൂ ട്യൂബ്",
            "ୟୁଟ୍ୟୁବ୍", "ୟୁଟ୍ୟୁବ",
            "یوٹیوب", "یو ٹیوب", "يوٽيوب", "يو ٽيوب", "یوٹیوب ایپ",
            "ꯌꯨꯇ꯭ꯌꯨꯕ", "ᱤᱭᱩᱴᱤᱭᱩᱵ"
        ).forEach { put(it, ytTargets) }

        val playTargets = listOf("play store", "google play store", "google play", "com.android.vending")
        listOf(
            "play store", "playstore", "google play", "google play store", "play",
            "प्ले स्टोर", "प्लेस्टोर", "पले स्टोर", "गूगल प्ले", "गूगल प्ले स्टोर",
            "প্লে স্টোর", "প্লেস্টোর", "প্লে ষ্টোর", "গুগল প্লে", "গুগল প্লে স্টোর",
            "પ્લે સ્ટોર", "પ્લેસ્ટોર", "ગૂગલ પ્લે", "ગૂગલ પ્લે સ્ટોર",
            "ਪਲੇ ਸਟੋਰ", "ਪਲੇਸਟੋਰ", "ਗੂਗਲ ਪਲੇ", "ਗੂਗਲ ਪਲੇ ਸਟੋਰ",
            "பிளே ஸ்டோர்", "பிளேஸ்டோர்", "கூகுள் பிளே", "கூகுள் பிளே ஸ்டோர்",
            "ప్లే స్టోర్", "ప్లేస్టోర్", "గూగుల్ ప్లే", "గూగుల్ ప్లే స్టోర్",
            "ಪ್ಲೇ ಸ್ಟೋರ್", "ಪ್ಲೇಸ್ಟೋರ್", "ಗೂಗಲ್ ಪ್ಲೇ",
            "പ്ലേ സ്റ്റോർ", "പ്ലേസ്റ്റോർ", "ഗൂഗിൾ പ্লে",
            "ପ୍ଲେ ଷ୍ଟୋର", "ପ୍ଲେ ଷ୍ଟୋର୍", "ଗୁଗଲ୍ ପ୍ଲେ",
            "پلے اسٹور", "پلے سٹور", "گوگل پلے", "پلي اسٽور", "گوگل پلي",
            "ꯄ꯭ꯂꯦ ꯁ꯭ꯇꯣꯔ", "ᱯᱞᱮ ᱥᱴᱳᱨ"
        ).forEach { put(it, playTargets) }

        val gmailTargets = listOf("gmail", "com.google.android.gm", "google mail", "email", "mail")
        listOf(
            "gmail", "g mail", "g-mail", "google mail",
            "जीमेल", "जी मेल", "जी-मेल", "जिमेल",
            "জিমেইল", "জি মেইল", "জিমেল",
            "જીમેલ", "જી મેલ", "જીમેઇલ",
            "ਜੀਮੇਲ", "ਜੀ ਮੇਲ",
            "ஜிமெயில்", "ஜி மெயில்",
            "జీమెయిల్", "జీ మెయిల్",
            "ಜಿಮೇಲ್", "ಜಿ ಮೇಲ್",
            "ജിമെയിൽ", "ജി മെയിൽ",
            "ଜିମେଲ୍", "ଜିମେଲ", "ଜି ମେଲ୍",
            "جی میل", "جي ميل",
            "ꯖꯤꯃꯦꯜ", "ᱡᱤᱢᱮᱞ"
        ).forEach { put(it, gmailTargets) }

        val emailTargets = listOf("gmail", "com.google.android.gm", "email", "mail", "outlook", "yahoo mail", "samsung email")
        listOf(
            "email", "e mail", "e-mail", "mail",
            "ईमेल", "ई मेल", "ई-मेल", "इमेल", "मेल",
            "ইমেইল", "ইমেল", "ই-মেইল", "মেইল",
            "ઈમેલ", "ઇમેલ", "ઈમેઈલ", "મેલ",
            "ਈਮੇਲ", "ਈ-ਮੇਲ", "ਮੇਲ",
            "இமெயில்", "மின்னஞ்சல்", "மெயில்",
            "ఈమెయిల్", "మెయిల్",
            "ಇಮೇಲ್", "ಮೇಲ್",
            "ഇമെയിൽ", "മെയിൽ",
            "ଇମେଲ୍", "ଇମେଲ", "ମେଲ୍",
            "ای میل", "میل", "اي ميل",
            "ꯏꯃꯦꯜ", "ᱤᱢᱮᱞ"
        ).forEach { put(it, emailTargets) }

        put("yt studio", listOf("studio", "youtube studio"))
        put("gpay", listOf("google pay", "tez"))
        put("wa", listOf("whatsapp"))
        put("insta", listOf("instagram"))
        put("fb", listOf("facebook"))
        put("tg", listOf("telegram"))
        put("wp", listOf("whatsapp"))
        put("calc", listOf("calculator"))
        listOf(
            "calculator", "कैलकुलेटर", "कैल्कुलेटर", "कॅल्क्युलेटर",
            "ক্যালকুলেটর", "கால்குலேட்டர்", "కాలిక్యులేటర్",
            "કેલ્ક્યુલેટર", "ਕੈਲਕੁਲੇਟਰ", "کیلکولیٹر"
        ).forEach { put(it, listOf("calculator")) }
        put("cam", listOf("camera"))
        put("msg", listOf("messages"))
        put("dialer", listOf("phone"))
    }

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
    private var primaryTorchCameraId: String? = null

    @Volatile
    private var appTorchCallbackRegistered: Boolean = false

    private fun findTorchCameraId(cm: android.hardware.camera2.CameraManager): String? {
        return cm.cameraIdList.firstOrNull { id ->
            val chars = cm.getCameraCharacteristics(id)
            val hasFlash = chars.get(android.hardware.camera2.CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
            val facing = chars.get(android.hardware.camera2.CameraCharacteristics.LENS_FACING)
            hasFlash && facing == android.hardware.camera2.CameraCharacteristics.LENS_FACING_BACK
        } ?: cm.cameraIdList.firstOrNull { id ->
            cm.getCameraCharacteristics(id)
                .get(android.hardware.camera2.CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
        }
    }

    fun ensureTorchCallbackRegistered(context: Context) {
        if (appTorchCallbackRegistered) return
        try {
            val cm = context.applicationContext.getSystemService(android.hardware.camera2.CameraManager::class.java)
                ?: return
            primaryTorchCameraId = runCatching { findTorchCameraId(cm) }.getOrNull()
            cm.registerTorchCallback(
                object : android.hardware.camera2.CameraManager.TorchCallback() {
                    override fun onTorchModeChanged(cameraId: String, enabled: Boolean) {
                        val trackedId = primaryTorchCameraId ?: runCatching {
                            findTorchCameraId(cm)?.also { primaryTorchCameraId = it }
                        }.getOrNull()
                        if (trackedId == null || cameraId == trackedId) {
                            torchEnabled = enabled
                        }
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
            val camId = findTorchCameraId(cm) ?: return "Failed: no flashlight hardware"
            primaryTorchCameraId = camId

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
                    cand.length >= 2 && labelLower.startsWith(cand) -> 85
                    cand.length >= 3 && labelLower.contains(cand) -> 75
                    cand.length >= 4 && pkgLower.contains(cand) -> 65
                    else -> {
                        val tokens = cand.split(Regex("\\s+")).filter { it.length >= 2 }
                        if (tokens.size >= 2 && tokens.all { labelLower.contains(it) }) 65 else 0
                    }
                }
                if (s > score) score = s
            }
            if (score == 0 && compactQ.length >= 4 && labelCompact.contains(compactQ)) {
                score = 65
            }
            if (score >= MIN_APP_MATCH_SCORE && score > (best?.first ?: 0)) {
                best = score to app
            }
        }
        return best?.second
    }

    fun openEmailAppDirect(context: Context): Boolean {
        return try {
            val intent = Intent(Intent.ACTION_MAIN).apply {
                addCategory(Intent.CATEGORY_APP_EMAIL)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            true
        } catch (_: Exception) {
            false
        }
    }

    fun launchKnownAppFallback(context: Context, rawTarget: String): String? {
        val key = rawTarget.trim().lowercase()
        val pm = context.packageManager
        val candidatePackages = when (key) {
            "youtube" -> listOf("com.google.android.youtube")
            "play store", "playstore" -> listOf("com.android.vending")
            "gmail" -> listOf("com.google.android.gm")
            "email", "mail" -> listOf("com.google.android.gm", "com.microsoft.office.outlook", "com.samsung.android.email.provider")
            else -> emptyList()
        }
        for (pkg in candidatePackages) {
            try {
                val intent = pm.getLaunchIntentForPackage(pkg)
                if (intent != null) {
                    intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    context.startActivity(intent)
                    return when (pkg) {
                        "com.google.android.youtube" -> "YouTube"
                        "com.android.vending" -> "Play Store"
                        "com.google.android.gm" -> "Gmail"
                        "com.microsoft.office.outlook" -> "Outlook"
                        "com.samsung.android.email.provider" -> "Samsung Email"
                        else -> resolveAppLabelForPackage(context, pkg).ifBlank { pkg }
                    }
                }
            } catch (_: Exception) {
            }
        }
        if (key == "email" || key == "mail" || key == "gmail") {
            if (openEmailAppDirect(context)) return "Email"
        }
        return null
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
        val goalWords = goalLower.split(Regex("[\\s,.;:!?()\\[\\]{}\"'/\\\\-]+")).filter { it.length >= 2 }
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

    private const val MIN_APP_MATCH_SCORE = 65

    fun adjustVolume(context: Context, direction: String): Boolean {
        return try {
            val audio = context.getSystemService(android.media.AudioManager::class.java) ?: return false
            val flag = when (direction.trim().lowercase()) {
                "up" -> android.media.AudioManager.ADJUST_RAISE
                "down" -> android.media.AudioManager.ADJUST_LOWER
                "mute" -> android.media.AudioManager.ADJUST_MUTE
                "unmute" -> android.media.AudioManager.ADJUST_UNMUTE
                else -> return false
            }
            audio.adjustStreamVolume(
                android.media.AudioManager.STREAM_MUSIC,
                flag,
                android.media.AudioManager.FLAG_SHOW_UI
            )
            true
        } catch (_: Exception) {
            false
        }
    }

    fun dispatchMediaKey(context: Context, command: String): String {
        val keyCode = when (command.trim().lowercase()) {
            "play_pause" -> android.view.KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE
            "next" -> android.view.KeyEvent.KEYCODE_MEDIA_NEXT
            "previous" -> android.view.KeyEvent.KEYCODE_MEDIA_PREVIOUS
            "stop" -> android.view.KeyEvent.KEYCODE_MEDIA_STOP
            else -> return "Failed: unknown media command"
        }
        return try {
            val audio = context.getSystemService(android.media.AudioManager::class.java)
                ?: return "Failed: AudioManager unavailable"
            audio.dispatchMediaKeyEvent(android.view.KeyEvent(android.view.KeyEvent.ACTION_DOWN, keyCode))
            audio.dispatchMediaKeyEvent(android.view.KeyEvent(android.view.KeyEvent.ACTION_UP, keyCode))
            "media $command"
        } catch (_: Exception) {
            "Failed media control"
        }
    }

    fun openCamera(context: Context, mode: String): String {
        return try {
            val action = if (mode.equals("video", ignoreCase = true)) {
                android.provider.MediaStore.INTENT_ACTION_VIDEO_CAMERA
            } else {
                android.provider.MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA
            }
            val intent = Intent(action).apply {
                if (mode.equals("selfie", ignoreCase = true)) {
                    putExtra("android.intent.extras.CAMERA_FACING", 1)
                    putExtra("android.intent.extras.LENS_FACING_FRONT", 1)
                }
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            "opened camera ($mode)"
        } catch (_: Exception) {
            "Failed: Camera app unavailable"
        }
    }

    fun openSettings(context: Context, section: String): Boolean {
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
            context.startActivity(Intent(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            true
        } catch (_: Exception) {
            false
        }
    }

    fun launchPackage(context: Context, packageName: String): Boolean {
        return try {
            val intent = context.packageManager.getLaunchIntentForPackage(packageName) ?: return false
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
            true
        } catch (_: Exception) {
            false
        }
    }

    fun openUninstallDialog(context: Context, packageName: String): Boolean {
        val pkg = packageName.trim()
        if (pkg.isEmpty() || pkg == context.packageName) return false
        return try {
            val intent = Intent(Intent.ACTION_DELETE, Uri.parse("package:$pkg")).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            true
        } catch (_: Exception) {
            false
        }
    }

    private fun normalizeCompact(input: String): String {
        return input.lowercase().filter { it.isLetterOrDigit() }
    }
}
