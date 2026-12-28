package com.example

import com.example.model.ActionHistoryEntry
import com.example.model.AgentAction
import com.example.model.AnnotationShape
import com.example.model.ScrollDirection
import com.example.network.ActionJsonParser
import com.example.network.ByokAiClient
import com.example.network.ParseResult
import com.example.network.PromptBuilder
import com.example.network.PromptRagEngine
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ActionJsonParserTest {

    @Test
    fun parsesTapAndClampsCoordinates() {
        val result = ActionJsonParser.parse(
            """{"action":"tap","x":2500,"y":-40,"reason":"Tap send"}""",
            screenWidth = 1080,
            screenHeight = 2400
        )
        assertTrue(result is ParseResult.Success)
        val action = (result as ParseResult.Success).action as AgentAction.Tap
        assertEquals(1080, action.x)
        assertEquals(0, action.y)
        assertEquals("Tap send", action.reason)
    }

    @Test
    fun parsesMarkdownFencedSwipe() {
        val raw = """
            Sure, here is the next step:
            ```json
            {"action":"swipe","x1":540,"y1":1800,"x2":540,"y2":400,"reason":"Scroll feed"}
            ```
        """.trimIndent()
        val result = ActionJsonParser.parse(raw, 1080, 2400)
        assertTrue(result is ParseResult.Success)
        val action = (result as ParseResult.Success).action as AgentAction.Swipe
        assertEquals(540, action.x1)
        assertEquals(1800, action.y1)
        assertEquals(400, action.y2)
    }

    @Test
    fun parsesAllSupportedActions() {
        val longPress = (ActionJsonParser.parse("""{"action":"long_press","x":120,"y":300}""", 1080, 2400) as ParseResult.Success).action
        assertTrue(longPress is AgentAction.LongPress)

        val type = (ActionJsonParser.parse("""{"action":"type","text":"hello world"}""", 1080, 2400) as ParseResult.Success).action as AgentAction.TypeText
        assertEquals("hello world", type.text)

        val scroll = (ActionJsonParser.parse("""{"action":"scroll","direction":"DOWN"}""", 1080, 2400) as ParseResult.Success).action as AgentAction.Scroll
        assertEquals(ScrollDirection.DOWN, scroll.direction)

        assertTrue((ActionJsonParser.parse("""{"action":"back"}""", 1080, 2400) as ParseResult.Success).action is AgentAction.Back)
        assertTrue((ActionJsonParser.parse("""{"action":"home"}""", 1080, 2400) as ParseResult.Success).action is AgentAction.Home)
        assertTrue((ActionJsonParser.parse("""{"action":"recents"}""", 1080, 2400) as ParseResult.Success).action is AgentAction.Recents)

        val openApp = (ActionJsonParser.parse("""{"action":"open_app","name_or_package":"Settings"}""", 1080, 2400) as ParseResult.Success).action as AgentAction.OpenApp
        assertEquals("Settings", openApp.target)

        val annotate = (ActionJsonParser.parse("""{"action":"annotate","x":300,"y":500,"label":"Click here","shape":"arrow"}""", 1080, 2400) as ParseResult.Success).action as AgentAction.Annotate
        assertEquals(AnnotationShape.ARROW, annotate.shape)
        assertEquals("Click here", annotate.label)

        val confirm = (ActionJsonParser.parse("""{"action":"ask_confirm","reason":"Send payment?"}""", 1080, 2400) as ParseResult.Success).action as AgentAction.AskConfirm
        assertEquals("Send payment?", confirm.reason)

        val done = (ActionJsonParser.parse("""{"action":"done","summary":"All set"}""", 1080, 2400) as ParseResult.Success).action as AgentAction.Done
        assertEquals("All set", done.summary)

        val doubleTap = (ActionJsonParser.parse("""{"action":"double_tap","x":540,"y":1200,"reason":"Like reel"}""", 1080, 2400) as ParseResult.Success).action as AgentAction.DoubleTap
        assertEquals(540, doubleTap.x)

        val drag = (ActionJsonParser.parse("""{"action":"drag","x1":200,"y1":1400,"x2":800,"y2":1400,"hold_ms":400}""", 1080, 2400) as ParseResult.Success).action as AgentAction.Drag
        assertEquals(400L, drag.holdMs)

        val pinch = (ActionJsonParser.parse("""{"action":"pinch_zoom","x":540,"y":1000,"direction":"in","span":420}""", 1080, 2400) as ParseResult.Success).action as AgentAction.PinchZoom
        assertTrue(pinch.zoomIn)
        assertEquals(420, pinch.spanPx)

        val draw = (ActionJsonParser.parse("""{"action":"draw_path","points":[{"x":100,"y":200},{"x":400,"y":200},{"x":250,"y":500}]}""", 1080, 2400) as ParseResult.Success).action as AgentAction.DrawPath
        assertEquals(3, draw.points.size)

        val openUrl = (ActionJsonParser.parse("""{"action":"open_url","url":"google.com"}""", 1080, 2400) as ParseResult.Success).action as AgentAction.OpenUrl
        assertEquals("https://google.com", openUrl.url)

        val search = (ActionJsonParser.parse("""{"action":"web_search","query":"skypilot android"}""", 1080, 2400) as ParseResult.Success).action as AgentAction.WebSearch
        assertEquals("skypilot android", search.query)

        assertTrue((ActionJsonParser.parse("""{"action":"press_enter"}""", 1080, 2400) as ParseResult.Success).action is AgentAction.PressEnter)
        assertTrue((ActionJsonParser.parse("""{"action":"notifications"}""", 1080, 2400) as ParseResult.Success).action is AgentAction.OpenNotifications)
        assertTrue((ActionJsonParser.parse("""{"action":"quick_settings"}""", 1080, 2400) as ParseResult.Success).action is AgentAction.OpenQuickSettings)
        assertTrue((ActionJsonParser.parse("""{"action":"take_screenshot"}""", 1080, 2400) as ParseResult.Success).action is AgentAction.TakeScreenshot)

        val clip = (ActionJsonParser.parse("""{"action":"clipboard_set","text":"hi"}""", 1080, 2400) as ParseResult.Success).action as AgentAction.SetClipboard
        assertEquals("hi", clip.text)

        val settings = (ActionJsonParser.parse("""{"action":"open_settings","section":"WIFI"}""", 1080, 2400) as ParseResult.Success).action as AgentAction.OpenSettings
        assertEquals("wifi", settings.section)

        val wait = (ActionJsonParser.parse("""{"action":"wait","ms":900}""", 1080, 2400) as ParseResult.Success).action as AgentAction.Wait
        assertEquals(900L, wait.ms)

        assertTrue((ActionJsonParser.parse("""{"action":"copy_selection"}""", 1080, 2400) as ParseResult.Success).action is AgentAction.CopySelection)
        assertTrue((ActionJsonParser.parse("""{"action":"paste"}""", 1080, 2400) as ParseResult.Success).action is AgentAction.PasteText)
        assertTrue((ActionJsonParser.parse("""{"action":"clear_text"}""", 1080, 2400) as ParseResult.Success).action is AgentAction.ClearText)
        assertTrue((ActionJsonParser.parse("""{"action":"select_all"}""", 1080, 2400) as ParseResult.Success).action is AgentAction.SelectAll)

        val share = (ActionJsonParser.parse("""{"action":"share_text","text":"Check this"}""", 1080, 2400) as ParseResult.Success).action as AgentAction.ShareText
        assertEquals("Check this", share.text)

        val vol = (ActionJsonParser.parse("""{"action":"volume","direction":"UP"}""", 1080, 2400) as ParseResult.Success).action as AgentAction.AdjustVolume
        assertEquals("up", vol.direction)
    }

    @Test
    fun rejectsMalformedOrUnsupportedAction() {
        assertTrue(ActionJsonParser.parse("no json here", 1080, 2400) is ParseResult.Failure)
        assertTrue(ActionJsonParser.parse("""{"action":"fly"}""", 1080, 2400) is ParseResult.Failure)
        assertTrue(ActionJsonParser.parse("""{"action":"scroll","direction":"sideways"}""", 1080, 2400) is ParseResult.Failure)
    }

    @Test
    fun detectsLoopingHistory() {
        val noLoop = listOf(
            ActionHistoryEntry(1, "tap(10,20)", "ok"),
            ActionHistoryEntry(2, "scroll(down)", "ok")
        )
        assertNull(PromptBuilder.detectLoopWarning(noLoop))

        val loop = listOf(
            ActionHistoryEntry(1, "tap(10,20)", "ok"),
            ActionHistoryEntry(2, "tap(10,20)", "ok")
        )
        assertNotNull(PromptBuilder.detectLoopWarning(loop))
    }

    @Test
    fun normalizesOpenAiAndGeminiUrls() {
        val client = ByokAiClient()
        assertEquals(
            "https://api.openai.com/v1/chat/completions",
            client.buildOpenAiUrl("https://api.openai.com/v1/")
        )
        assertEquals(
            "https://generativelanguage.googleapis.com/v1beta/models/gemini-3.5-flash-lite:generateContent",
            client.buildGeminiUrl("https://generativelanguage.googleapis.com/v1beta/", "gemini-3.5-flash-lite")
        )
    }

    @Test
    fun rejectsUnsafeOpenUrlSchemes() {
        assertTrue(ActionJsonParser.parse("""{"action":"open_url","url":"javascript:alert(1)"}""", 1080, 2400) is ParseResult.Failure)
        assertTrue(ActionJsonParser.parse("""{"action":"open_url","url":"file:///etc/passwd"}""", 1080, 2400) is ParseResult.Failure)
        assertTrue(ActionJsonParser.parse("""{"action":"open_url","url":"content://settings/secure"}""", 1080, 2400) is ParseResult.Failure)
        assertTrue(ActionJsonParser.parse("""{"action":"open_url","url":"https://example.com"}""", 1080, 2400) is ParseResult.Success)
    }

    @Test
    fun verifiesCredentialSignatureAndContinuousMicDefault() {
        val a = com.example.model.AgentConfig(apiKey = "key-one", isVerified = true)
        val b = com.example.model.AgentConfig(apiKey = "key-two", isVerified = true)
        assertTrue(a.credentialSignature() != b.credentialSignature())
        assertEquals(a.credentialSignature(), a.copy(handsFreeMic = false).credentialSignature())
        assertTrue(a.handsFreeMic)
    }

    @Test
    fun nvidiaPresetUsesQwen4AndNearTapLoopDetected() {
        val nvidia = com.example.model.EndpointPreset.ALL.first { it.id == "nvidia" }
        assertEquals("qwen/qwen4-35b-a3b", nvidia.modelName)

        val nearTaps = listOf(
            ActionHistoryEntry(1, "tap(540,960)", "ok"),
            ActionHistoryEntry(2, "tap(542,965)", "ok")
        )
        assertNotNull(PromptBuilder.detectLoopWarning(nearTaps))
    }

    @Test
    fun indicConformerLanguageVadAndMediaYieldHelpers() {
        // Every non-AUTO VoiceLanguageMode maps to a supported IndicConformer / English NeMo-CTC model
        val nonAutoModes = com.example.model.VoiceLanguageMode.entries.filter {
            it != com.example.model.VoiceLanguageMode.AUTO
        }
        assertEquals(23, nonAutoModes.size)
        val tags = nonAutoModes.map { it.languageTag }
        assertEquals(tags.size, tags.toSet().size)
        nonAutoModes.forEach { mode ->
            val code = com.example.voice.IndicModelManager.resolveModelCode(mode)
            assertTrue("${mode.name} code $code should be supported", code in com.example.voice.IndicModelManager.SUPPORTED_CODES)
            val modelUrl = com.example.voice.IndicModelManager.modelUrlFor(code)
            assertTrue(modelUrl.endsWith("/$code/model.int8.onnx"))
        }

        // AUTO resolves to device locale when supported, otherwise defaults to English ("en")
        assertEquals(
            "bn",
            com.example.voice.IndicModelManager.resolveModelCode(
                com.example.model.VoiceLanguageMode.AUTO,
                java.util.Locale.forLanguageTag("bn-IN")
            )
        )
        assertEquals(
            "en",
            com.example.voice.IndicModelManager.resolveModelCode(
                com.example.model.VoiceLanguageMode.AUTO,
                java.util.Locale.forLanguageTag("en-US")
            )
        )
        assertEquals(
            "en",
            com.example.voice.IndicModelManager.resolveModelCode(
                com.example.model.VoiceLanguageMode.AUTO,
                java.util.Locale.forLanguageTag("es-ES")
            )
        )

        // English uses en/tokens.txt while all 22 Indian languages share root tokens.txt
        assertTrue(com.example.voice.IndicModelManager.tokensUrlFor("en").endsWith("/en/tokens.txt"))
        assertTrue(com.example.voice.IndicModelManager.tokensUrlFor("hi").endsWith("/resolve/main/tokens.txt"))
        assertTrue(com.example.voice.IndicModelManager.tokensUrlFor("ta").endsWith("/resolve/main/tokens.txt"))
        assertEquals(167, com.example.voice.IndicModelManager.approxSizeMb("en"))
        assertEquals(188, com.example.voice.IndicModelManager.approxSizeMb("hi"))

        // IndicConformer CTC transcript cleanup
        assertEquals("", com.example.voice.IndicConformerEngine.sanitizeTranscript("..."))
        assertEquals("", com.example.voice.IndicConformerEngine.sanitizeTranscript("a"))
        assertEquals("5", com.example.voice.IndicConformerEngine.sanitizeTranscript("5"))
        assertEquals("ok", com.example.voice.IndicConformerEngine.sanitizeTranscript("▁ok  "))
        assertEquals("टॉर्च चालू करो", com.example.voice.IndicConformerEngine.sanitizeTranscript("टॉर्च▁चालू▁करो"))

        // Adaptive RMS VAD threshold and noise floor clamping (near-field noise rejection)
        val quietThreshold = com.example.voice.SpeechInputController.computeVadThreshold(0.008f)
        val noisyThreshold = com.example.voice.SpeechInputController.computeVadThreshold(0.03f)
        val maxThreshold = com.example.voice.SpeechInputController.computeVadThreshold(0.2f)
        assertEquals(0.032f, quietThreshold, 0.0001f)
        assertTrue(noisyThreshold > quietThreshold)
        assertEquals(0.18f, maxThreshold, 0.0001f)

        val roseFloor = com.example.voice.SpeechInputController.updateNoiseFloor(0.012f, 0.04f)
        assertTrue(roseFloor > 0.012f)
        val clampedHigh = com.example.voice.SpeechInputController.updateNoiseFloor(0.08f, 0.5f)
        val clampedLow = com.example.voice.SpeechInputController.updateNoiseFloor(0.008f, 0.0f)
        assertEquals(0.08f, clampedHigh, 0.0001f)
        assertEquals(0.008f, clampedLow, 0.0001f)

        // AudioRecord only yields during active phone/VoIP calls
        assertTrue(!com.example.voice.SpeechInputController.shouldYieldMicForCall(isInCallMode = false))
        assertTrue(com.example.voice.SpeechInputController.shouldYieldMicForCall(isInCallMode = true))
        assertEquals(
            900L,
            com.example.voice.SpeechInputController.computeMediaResumeWaitMs(
                nowMs = 2600L,
                lastMediaActiveAtMs = 2000L,
                settleMs = 1500L
            )
        )
        assertEquals(
            0L,
            com.example.voice.SpeechInputController.computeMediaResumeWaitMs(
                nowMs = 4000L,
                lastMediaActiveAtMs = 2000L,
                settleMs = 1500L
            )
        )
        // Default resume settle window (3.5s) skips short buffering while resuming promptly after media ends
        assertTrue(
            com.example.voice.SpeechInputController.computeMediaResumeWaitMs(
                nowMs = 4000L,
                lastMediaActiveAtMs = 2000L
            ) > 0L
        )
        assertEquals(
            0L,
            com.example.voice.SpeechInputController.computeMediaResumeWaitMs(
                nowMs = 6000L,
                lastMediaActiveAtMs = 2000L
            )
        )

        val cfg = com.example.model.AgentConfig(apiKey = "k-voice", isVerified = true)
        assertEquals(
            cfg.credentialSignature(),
            cfg.copy(voiceLanguage = com.example.model.VoiceLanguageMode.HINDI).credentialSignature()
        )
    }

    @Test
    fun parsesMemoryActionsAndPromptInjection() {
        val rememberResult = ActionJsonParser.parse(
            """{"action":"remember","fact":"Office is in Noida Sector 62","reason":"Save office"}""",
            1080,
            2400
        )
        assertTrue(rememberResult is ParseResult.Success)
        val remember = (rememberResult as ParseResult.Success).action as AgentAction.RememberFact
        assertEquals("Office is in Noida Sector 62", remember.fact)

        val forgetResult = ActionJsonParser.parse(
            """{"action":"forget","query":"Noida","reason":"Remove old address"}""",
            1080,
            2400
        )
        assertTrue(forgetResult is ParseResult.Success)
        val forget = (forgetResult as ParseResult.Success).action as AgentAction.ForgetFact
        assertEquals("Noida", forget.query)

        assertTrue(ActionJsonParser.parse("""{"action":"remember","fact":"   "}""", 1080, 2400) is ParseResult.Failure)
        assertTrue(ActionJsonParser.parse("""{"action":"forget","query":""}""", 1080, 2400) is ParseResult.Failure)

        val profile = com.example.model.UserMemoryProfile(
            customInstructions = "Name: Aman Kumar, Email: aman@example.com. Ask before payments",
            rememberedFacts = listOf("Prefers dark mode")
        )
        val prompt = PromptBuilder.buildUserPrompt(
            goal = "Fill signup form",
            latestBargeIn = null,
            stepNumber = 1,
            maxSteps = 20,
            foregroundPackage = "com.android.chrome",
            history = emptyList(),
            nodes = emptyList(),
            hasImageFrame = false,
            screenChanged = null,
            memoryProfile = profile
        )
        assertTrue(prompt.contains("Aman Kumar"))
        assertTrue(prompt.contains("aman@example.com"))
        assertTrue(prompt.contains("Ask before payments"))
        assertTrue(prompt.contains("Prefers dark mode"))

        val base = com.example.model.AgentConfig(apiKey = "secret-key", isVerified = true)
        assertEquals(base.credentialSignature(), base.copy(memoryProfile = profile).credentialSignature())
    }

    @Test
    fun speechSanitizationAndSpokenRepliesConfig() {
        val rawTts = "Done · opened https://example.com/very/long/url with **Markdown**"
        val spoken = com.example.voice.VoiceSpeaker.sanitizeForSpeech(rawTts)
        assertTrue(!spoken.contains("https://"))
        assertTrue(!spoken.contains("**"))
        assertTrue(spoken.length <= 180)

        val longText = "a".repeat(250)
        assertEquals(180, com.example.voice.VoiceSpeaker.sanitizeForSpeech(longText).length)

        val cfg = com.example.model.AgentConfig(apiKey = "k1", isVerified = true)
        assertTrue(cfg.spokenRepliesEnabled)
        assertEquals(
            cfg.credentialSignature(),
            cfg.copy(spokenRepliesEnabled = false).credentialSignature()
        )
    }

    @Test
    fun autoDetectsReplyLanguageAndTtsLocale() {
        assertEquals("hi-IN", com.example.voice.VoiceSpeaker.detectSpeechLanguageTag("यूट्यूब खोल दिया"))
        assertEquals("bn-IN", com.example.voice.VoiceSpeaker.detectSpeechLanguageTag("ইউটিউব খোলা হয়েছে"))
        assertEquals("ta-IN", com.example.voice.VoiceSpeaker.detectSpeechLanguageTag("யூடியூப் திறக்கப்பட்டது"))
        assertEquals("te-IN", com.example.voice.VoiceSpeaker.detectSpeechLanguageTag("యూట్యూబ్ తెరవబడింది"))
        assertEquals("gu-IN", com.example.voice.VoiceSpeaker.detectSpeechLanguageTag("યુટ્યુબ ખોલી દીધું"))
        assertEquals("en-IN", com.example.voice.VoiceSpeaker.detectSpeechLanguageTag("YouTube khol diya"))
        assertEquals("en-IN", com.example.voice.VoiceSpeaker.detectSpeechLanguageTag("Opened YouTube"))

        val sysPrompt = PromptBuilder.buildSystemPrompt(1080, 2400)
        assertTrue(sysPrompt.contains("Reply in user's language"))
        assertTrue(sysPrompt.contains("close_current"))
        assertTrue(sysPrompt.contains("this app/popup"))
    }

    @Test
    fun parsesSmartCloseAndDailyDriverActions() {
        val closeAuto = (ActionJsonParser.parse("""{"action":"close_current","mode":"auto","reason":"Close current"}""", 1080, 2400) as ParseResult.Success).action as AgentAction.CloseCurrent
        assertEquals("auto", closeAuto.mode)

        val closeApp = (ActionJsonParser.parse("""{"action":"close_app"}""", 1080, 2400) as ParseResult.Success).action as AgentAction.CloseCurrent
        assertEquals("app", closeApp.mode)

        val tapText = (ActionJsonParser.parse("""{"action":"tap_text","query":"Allow"}""", 1080, 2400) as ParseResult.Success).action as AgentAction.TapText
        assertEquals("Allow", tapText.query)

        val scrollFind = (ActionJsonParser.parse("""{"action":"scroll_find","query":"Bluetooth","direction":"down","max_scrolls":6}""", 1080, 2400) as ParseResult.Success).action as AgentAction.ScrollFind
        assertEquals("Bluetooth", scrollFind.query)
        assertEquals(ScrollDirection.DOWN, scrollFind.direction)
        assertEquals(6, scrollFind.maxScrolls)

        val dial = (ActionJsonParser.parse("""{"action":"dial_number","target":"+919876543210"}""", 1080, 2400) as ParseResult.Success).action as AgentAction.DialNumber
        assertEquals("+919876543210", dial.target)

        val sms = (ActionJsonParser.parse("""{"action":"send_sms","phone":"9876543210","message":"On my way"}""", 1080, 2400) as ParseResult.Success).action as AgentAction.SendSms
        assertEquals("9876543210", sms.phone)
        assertEquals("On my way", sms.message)

        val wa = (ActionJsonParser.parse("""{"action":"open_whatsapp","target":"Aman","message":"Hey"}""", 1080, 2400) as ParseResult.Success).action as AgentAction.OpenWhatsApp
        assertEquals("Aman", wa.target)
        assertEquals("Hey", wa.message)

        val alarm = (ActionJsonParser.parse("""{"action":"set_alarm","hour":7,"minute":30,"label":"Gym"}""", 1080, 2400) as ParseResult.Success).action as AgentAction.SetAlarm
        assertEquals(7, alarm.hour)
        assertEquals(30, alarm.minute)
        assertEquals("Gym", alarm.label)

        val timer = (ActionJsonParser.parse("""{"action":"set_timer","minutes":5,"label":"Tea"}""", 1080, 2400) as ParseResult.Success).action as AgentAction.SetTimer
        assertEquals(300, timer.seconds)
        assertEquals("Tea", timer.label)

        val torch = (ActionJsonParser.parse("""{"action":"toggle_torch","mode":"on"}""", 1080, 2400) as ParseResult.Success).action as AgentAction.ToggleTorch
        assertEquals("on", torch.mode)

        val media = (ActionJsonParser.parse("""{"action":"media_control","command":"next"}""", 1080, 2400) as ParseResult.Success).action as AgentAction.MediaControl
        assertEquals("next", media.command)

        val cam = (ActionJsonParser.parse("""{"action":"open_camera","mode":"selfie"}""", 1080, 2400) as ParseResult.Success).action as AgentAction.OpenCamera
        assertEquals("selfie", cam.mode)
    }

    @Test
    fun parsesCallingNotificationsAndDeviceControlActions() {
        val call = (ActionJsonParser.parse("""{"action":"call_contact","target":"Aman"}""", 1080, 2400) as ParseResult.Success).action as AgentAction.CallContact
        assertEquals("Aman", call.target)

        val callAlias = (ActionJsonParser.parse("""{"action":"call","phone":"+919876543210"}""", 1080, 2400) as ParseResult.Success).action as AgentAction.CallContact
        assertEquals("+919876543210", callAlias.target)

        val speaker = (ActionJsonParser.parse("""{"action":"toggle_speaker","mode":"on"}""", 1080, 2400) as ParseResult.Success).action as AgentAction.ToggleSpeaker
        assertEquals("on", speaker.mode)

        val readNotif = (ActionJsonParser.parse("""{"action":"read_notifications","app":"WhatsApp"}""", 1080, 2400) as ParseResult.Success).action as AgentAction.ReadNotifications
        assertEquals("WhatsApp", readNotif.query)

        val replyNotif = (ActionJsonParser.parse("""{"action":"reply_notification","target":"Aman","message":"Aa raha hu"}""", 1080, 2400) as ParseResult.Success).action as AgentAction.ReplyNotification
        assertEquals("Aman", replyNotif.target)
        assertEquals("Aa raha hu", replyNotif.message)

        val dismissNotif = (ActionJsonParser.parse("""{"action":"dismiss_notification","target":"all"}""", 1080, 2400) as ParseResult.Success).action as AgentAction.DismissNotification
        assertEquals("all", dismissNotif.target)

        assertTrue((ActionJsonParser.parse("""{"action":"lock_screen"}""", 1080, 2400) as ParseResult.Success).action is AgentAction.LockScreen)

        val brightPct = (ActionJsonParser.parse("""{"action":"set_brightness","level":80}""", 1080, 2400) as ParseResult.Success).action as AgentAction.SetBrightness
        assertEquals(80, brightPct.level)

        val brightAuto = (ActionJsonParser.parse("""{"action":"brightness","auto":true}""", 1080, 2400) as ParseResult.Success).action as AgentAction.SetBrightness
        assertTrue(brightAuto.auto)

        val dnd = (ActionJsonParser.parse("""{"action":"set_dnd","mode":"on"}""", 1080, 2400) as ParseResult.Success).action as AgentAction.SetDnd
        assertEquals("on", dnd.mode)

        val closeAll = (ActionJsonParser.parse("""{"action":"close_current","mode":"all"}""", 1080, 2400) as ParseResult.Success).action as AgentAction.CloseCurrent
        assertEquals("all", closeAll.mode)

        // Contact scoring sanity check
        val exactScore = com.example.device.ContactsAndCallHelper.scoreContactName("aman sharma", "aman sharma", listOf("aman", "sharma"))
        val wordScore = com.example.device.ContactsAndCallHelper.scoreContactName("aman sharma", "aman", listOf("aman"))
        val noScore = com.example.device.ContactsAndCallHelper.scoreContactName("rohit verma", "aman", listOf("aman"))
        assertTrue(exactScore > wordScore)
        assertTrue(wordScore > 0)
        assertEquals(0, noScore)

        val userPrompt = PromptBuilder.buildUserPrompt(
            goal = "GPay kholo",
            latestBargeIn = null,
            stepNumber = 1,
            maxSteps = 20,
            foregroundPackage = "com.android.launcher",
            history = emptyList(),
            nodes = emptyList(),
            hasImageFrame = false,
            installedAppsHint = "Google Pay=com.google.android.apps.nbu.paisa.user"
        )
        assertTrue(userPrompt.contains("Google Pay=com.google.android.apps.nbu.paisa.user"))

        assertEquals(true, SkyPilotApp.matchesConfirmDecision("haan"))
        assertEquals(true, SkyPilotApp.matchesConfirmDecision("yes please"))
        assertEquals(true, SkyPilotApp.matchesConfirmDecision("haan bhai call karo"))
        assertEquals(false, SkyPilotApp.matchesConfirmDecision("nahi"))
        assertEquals(false, SkyPilotApp.matchesConfirmDecision("no cancel karo"))
        assertNull(SkyPilotApp.matchesConfirmDecision("youtube kholo"))
    }

    @Test
    fun retriesTransient503ResponseAndSucceeds() = kotlinx.coroutines.test.runTest {
        var attempts = 0
        val interceptor = okhttp3.Interceptor { chain ->
            attempts += 1
            val req = chain.request()
            if (attempts == 1) {
                okhttp3.Response.Builder()
                    .request(req)
                    .protocol(okhttp3.Protocol.HTTP_1_1)
                    .code(503)
                    .message("Service Unavailable")
                    .body(
                        """{"error":{"message":"Model temporarily overloaded"}}""".toResponseBody()
                    )
                    .build()
            } else {
                okhttp3.Response.Builder()
                    .request(req)
                    .protocol(okhttp3.Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body(
                        """{"choices":[{"message":{"content":"{\"action\":\"done\",\"summary\":\"Recovered\"}"}}]}""".toResponseBody()
                    )
                    .build()
            }
        }
        val mockHttp = okhttp3.OkHttpClient.Builder().addInterceptor(interceptor).build()
        val client = ByokAiClient(mockHttp)
        val cfg = com.example.model.AgentConfig(
            providerFormat = com.example.model.ProviderFormat.OPENAI_COMPATIBLE,
            baseUrl = "https://integrate.api.nvidia.com/v1",
            apiKey = "test-key",
            modelName = "minimaxai/minimax-m3.1-flash"
        )
        val res = client.requestAction(cfg, "sys", "usr", null)
        assertTrue(res is com.example.network.AiResponse.Success)
        assertEquals(2, attempts)
    }

    @Test
    fun updatesGeminiPresetModels() {
        val gemini = com.example.model.EndpointPreset.ALL.first { it.id == "gemini" }
        val openRouter = com.example.model.EndpointPreset.ALL.first { it.id == "openrouter" }
        assertEquals("gemini-3.5-flash-lite", gemini.modelName)
        assertEquals("google/gemini-3.5-flash-lite", openRouter.modelName)
    }

    @Test
    fun delegatesDrawingToAiDrawPathWithoutPresetsAndPreservesMultiStepUniqueness() {
        val bounds = com.example.model.CanvasBounds(left = 80, top = 260, right = 1000, bottom = 1900, detectedBy = "canvas_view")

        // draw_shape presets are disabled so the AI always draws directly via draw_path
        val presetRes = ActionJsonParser.parse(
            """{"action":"draw_shape","shape":"house","reason":"Draw house"}""",
            1080,
            2400,
            bounds
        )
        assertTrue(presetRes is ParseResult.Failure)
        assertTrue((presetRes as ParseResult.Failure).error.contains("draw_path"))

        val textRes = (ActionJsonParser.parse(
            """{"action":"draw_text","text":"1 2 3 4 5\n6 7 8 9 10","reason":"Write numbers"}""",
            1080,
            2400,
            bounds
        ) as ParseResult.Success).action as AgentAction.DrawText
        assertEquals("1 2 3 4 5\n6 7 8 9 10", textRes.text)

        val normMulti = (ActionJsonParser.parse(
            """{"action":"draw_path","strokes":[[{"x":0,"y":0},{"x":1000,"y":1000}],[{"x":500,"y":0},{"x":500,"y":1000}]],"coord_space":"normalized"}""",
            1080,
            2400,
            bounds
        ) as ParseResult.Success).action as AgentAction.DrawPath
        assertEquals(2, normMulti.strokes.size)
        assertEquals(80, normMulti.strokes[0][0].x)
        assertEquals(260, normMulti.strokes[0][0].y)
        assertEquals(1000, normMulti.strokes[0][1].x)
        assertEquals(1900, normMulti.strokes[0][1].y)

        // Two distinct multi-stroke draw_path calls with the same stroke count must NOT collide
        val body = (ActionJsonParser.parse(
            """{"action":"draw_path","strokes":[[{"x":100,"y":200},{"x":500,"y":200}],[{"x":100,"y":200},{"x":100,"y":600}]],"coord_space":"normalized"}""",
            1080,
            2400,
            bounds
        ) as ParseResult.Success).action as AgentAction.DrawPath
        val legs = (ActionJsonParser.parse(
            """{"action":"draw_path","strokes":[[{"x":150,"y":600},{"x":150,"y":900}],[{"x":450,"y":600},{"x":450,"y":900}]],"coord_space":"normalized"}""",
            1080,
            2400,
            bounds
        ) as ParseResult.Success).action as AgentAction.DrawPath
        assertTrue(body.compactSignature() != legs.compactSignature())

        // High stroke capacity supports complex AI freehand art (e.g., 60 strokes)
        val manyStrokesJson = (1..60).joinToString(",") { i ->
            val y = 100 + i * 12
            """[{"x":150,"y":$y},{"x":850,"y":$y}]"""
        }
        val complexArt = (ActionJsonParser.parse(
            """{"action":"draw_path","strokes":[$manyStrokesJson],"coord_space":"normalized"}""",
            1080,
            2400,
            bounds
        ) as ParseResult.Success).action as AgentAction.DrawPath
        assertEquals(60, complexArt.strokes.size)

        // draw_text renders exact characters cleanly inside safe draw box
        val textStrokes = com.example.device.CanvasDrawingHelper.buildTextStrokes("HELLO AMAN!\n1 2 3 4 5", bounds)
        assertTrue(textStrokes.size >= 14)
        textStrokes.flatten().forEach { pt ->
            assertTrue(pt.x in bounds.left..bounds.right)
            assertTrue(pt.y in bounds.top..bounds.bottom)
        }

        val hindiTextStrokes = com.example.device.CanvasDrawingHelper.buildTextStrokes("राम Café!", bounds)
        assertTrue(hindiTextStrokes.size >= 8)
        hindiTextStrokes.flatten().forEach { pt ->
            assertTrue(pt.x in bounds.left..bounds.right)
            assertTrue(pt.y in bounds.top..bounds.bottom)
        }

        val uiNodes = listOf(
            com.example.model.ScreenNode(
                index = 0,
                text = "Brush",
                contentDescription = "Brush",
                resourceId = "com.paint:id/toolbar_brush",
                className = "android.widget.ImageButton",
                clickable = true,
                editable = false,
                x = 180,
                y = 140,
                left = 120,
                top = 90,
                right = 240,
                bottom = 200
            ),
            com.example.model.ScreenNode(
                index = 1,
                text = "",
                contentDescription = "",
                resourceId = "com.paint:id/drawing_canvas",
                className = "android.view.SurfaceView",
                clickable = false,
                editable = false,
                x = 540,
                y = 1150,
                hint = "canvas_surface",
                left = 0,
                top = 180,
                right = 1080,
                bottom = 2100
            ),
            com.example.model.ScreenNode(
                index = 2,
                text = "Color",
                contentDescription = "Palette",
                resourceId = "com.paint:id/bottom_palette",
                className = "android.widget.LinearLayout",
                clickable = true,
                editable = false,
                x = 540,
                y = 2150,
                left = 80,
                top = 2020,
                right = 1000,
                bottom = 2280
            )
        )
        val inferred = com.example.accessibility.UiTreeExtractor.inferCanvasBounds(uiNodes, 1080, 2400)
        assertEquals("canvas_view", inferred.detectedBy)
        assertTrue(inferred.top >= 220)
        assertTrue(inferred.bottom <= 2000)
        assertTrue(inferred.left >= 48)
        assertTrue(inferred.right <= 1032)

        val prompt = PromptBuilder.buildUserPrompt(
            goal = "Draw a horse",
            latestBargeIn = null,
            stepNumber = 2,
            maxSteps = 20,
            foregroundPackage = "com.sketch.app",
            history = listOf(ActionHistoryEntry(1, "draw_path(2s,4p,#abc123)", "drew 2 stroke(s)", "Drew horse body")),
            nodes = uiNodes,
            hasImageFrame = false,
            canvasBounds = inferred
        )
        assertTrue(prompt.contains("Safe draw box"))
        assertTrue(prompt.contains("[Drew horse body]"))
        assertTrue(prompt.contains("\"b\":[120,90,240,200]"))
        assertTrue(!PromptBuilder.buildSystemPrompt(1080, 2400).contains("draw_shape"))
    }

    @Test
    fun passesMemoryBudgetAndHigherMaxTokensToModel() {
        val facts = (1..12).map { "Saved user note $it" }
        val built = PromptBuilder.buildUserPrompt(
            goal = "Open photo and edit crop and brightness",
            latestBargeIn = null,
            stepNumber = 1,
            maxSteps = 20,
            foregroundPackage = "com.google.android.apps.photos",
            history = emptyList(),
            nodes = emptyList(),
            hasImageFrame = true,
            memoryProfile = com.example.model.UserMemoryProfile(rememberedFacts = facts)
        )
        assertTrue(built.contains("Saved memory (12/12):"))
        assertTrue(built.contains("Saved user note 1"))
        assertTrue(built.contains("Saved user note 12"))

        val capped = PromptBuilder.selectFactsWithinBudget(
            facts = (1..50).map { "Fact #$it " + "x".repeat(120) },
            maxChars = 1000
        )
        assertTrue(capped.size < 50)
        assertTrue(capped.last().startsWith("Fact #50"))

        val client = ByokAiClient()
        val body = client.buildOpenAiBody("gpt-4o", "sys", "usr", null, ByokAiClient.DEFAULT_ACTION_MAX_TOKENS, true)
        assertTrue(body.contains("\"max_tokens\":4096"))
    }

    @Test
    fun parsesAskUserAndIncludesLatestAnswerInPrompt() {
        val ask1 = (ActionJsonParser.parse(
            """{"action":"ask_user","question":"Kaunsi photo edit karni hai?","reason":"Multiple photos found"}""",
            1080,
            2400
        ) as ParseResult.Success).action as AgentAction.AskUser
        assertEquals("Kaunsi photo edit karni hai?", ask1.question)
        assertEquals("Multiple photos found", ask1.reason)
        assertTrue(ask1.compactSignature().startsWith("ask_user("))

        val ask2 = (ActionJsonParser.parse(
            """{"action":"ask_question","message":"Should I send it to Aman Sharma?"}""",
            1080,
            2400
        ) as ParseResult.Success).action as AgentAction.AskUser
        assertEquals("Should I send it to Aman Sharma?", ask2.question)

        val missingQ = ActionJsonParser.parse("""{"action":"ask_user"}""", 1080, 2400)
        assertTrue(missingQ is ParseResult.Failure)

        val sysPrompt = PromptBuilder.buildSystemPrompt(1080, 2400)
        assertTrue(sysPrompt.contains("ask_user{question}"))
        assertTrue(sysPrompt.contains("ask_user.question"))

        val userPrompt = PromptBuilder.buildUserPrompt(
            goal = "Edit my photo",
            latestBargeIn = null,
            stepNumber = 3,
            maxSteps = 25,
            foregroundPackage = "com.google.android.apps.photos",
            history = listOf(
                com.example.model.ActionHistoryEntry(2, ask1.compactSignature(), "user answered: Pehli selfie", ask1.question)
            ),
            nodes = emptyList(),
            hasImageFrame = false,
            latestUserAnswer = "Pehli selfie"
        )
        assertTrue(userPrompt.contains("USER ANSWER TO YOUR PREVIOUS QUESTION: Pehli selfie"))
        assertTrue(userPrompt.contains("user answered: Pehli selfie"))
    }

    @Test
    fun injectsCurrentDateTimeAndAppliesGeminiFastThinkingConfig() = kotlinx.coroutines.test.runTest {
        val tz = java.util.TimeZone.getTimeZone("Asia/Kolkata")
        val cal = java.util.Calendar.getInstance(tz).apply {
            set(2026, java.util.Calendar.DECEMBER, 25, 17, 30, 0)
            set(java.util.Calendar.MILLISECOND, 0)
        }
        val formatted = PromptBuilder.formatCurrentDateTime(cal.timeInMillis, tz)
        assertTrue(formatted.contains("Friday"))
        assertTrue(formatted.contains("25 December 2026"))
        assertTrue(formatted.contains("05:30:00 PM"))
        assertTrue(formatted.contains("GMT+05:30"))

        val userPrompt = PromptBuilder.buildUserPrompt(
            goal = "Aaj ki date kya hai?",
            latestBargeIn = null,
            stepNumber = 1,
            maxSteps = 25,
            foregroundPackage = "com.android.launcher",
            history = emptyList(),
            nodes = emptyList(),
            hasImageFrame = false,
            currentDateTime = formatted
        )
        assertTrue(userPrompt.contains("Current local time: $formatted"))
        assertTrue(PromptBuilder.buildSystemPrompt(1080, 2400).contains("Current local time"))

        val client = ByokAiClient()
        assertEquals(mapOf("thinkingLevel" to "low"), client.buildGeminiThinkingConfig("gemini-3.5-flash-lite"))
        assertNull(client.buildGeminiThinkingConfig("gemini-1.5-flash"))

        val bodyFast = client.buildGeminiBody("sys", "usr", null, 4096, "gemini-3.5-flash-lite", includeThinkingConfig = true)
        assertTrue(bodyFast.contains("\"thinkingLevel\":\"low\""))

        // Verify graceful fallback when a Gemini model rejects thinkingConfig with HTTP 400
        var calls = 0
        val interceptor = okhttp3.Interceptor { chain ->
            calls += 1
            val req = chain.request()
            if (calls == 1) {
                okhttp3.Response.Builder()
                    .request(req)
                    .protocol(okhttp3.Protocol.HTTP_1_1)
                    .code(400)
                    .message("Bad Request")
                    .body("""{"error":{"message":"Invalid JSON payload received. Unknown name \"thinkingConfig\""}}""".toResponseBody())
                    .build()
            } else {
                okhttp3.Response.Builder()
                    .request(req)
                    .protocol(okhttp3.Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body("""{"candidates":[{"content":{"parts":[{"text":"{\"action\":\"done\",\"summary\":\"Today is Friday\"}"}]}}]}""".toResponseBody())
                    .build()
            }
        }
        val fallbackClient = ByokAiClient(okhttp3.OkHttpClient.Builder().addInterceptor(interceptor).build())
        val cfg = com.example.model.AgentConfig(
            providerFormat = com.example.model.ProviderFormat.GEMINI_NATIVE,
            baseUrl = "https://generativelanguage.googleapis.com/v1beta",
            apiKey = "test-key",
            modelName = "gemini-3.5-flash-lite",
            fastThinkingEnabled = true
        )
        val res = fallbackClient.requestAction(cfg, "sys", "usr", null)
        assertTrue(res is com.example.network.AiResponse.Success)
        assertEquals(2, calls)

        // OpenRouter uses unified reasoning.effort
        assertEquals(
            mapOf("reasoning" to mapOf("effort" to "low")),
            client.buildOpenAiReasoningParams("https://openrouter.ai/api/v1", "google/gemini-3.5-flash-lite")
        )
        val openRouterBody = client.buildOpenAiBody(
            modelName = "qwen/qwen3-vl-235b",
            systemPrompt = "sys",
            userPrompt = "usr",
            imageBase64Jpeg = null,
            maxTokens = 4096,
            includeJsonMode = true,
            baseUrl = "https://openrouter.ai/api/v1",
            includeFastReasoning = true
        )
        assertTrue(openRouterBody.contains("\"reasoning\":{\"effort\":\"low\"}"))

        // OpenAI-compatible reasoning models use reasoning_effort
        assertEquals(
            mapOf("reasoning_effort" to "low"),
            client.buildOpenAiReasoningParams("https://api.openai.com/v1", "o3-mini")
        )
        assertEquals(
            mapOf("reasoning_effort" to "low"),
            client.buildOpenAiReasoningParams("https://integrate.api.nvidia.com/v1", "qwen/qwen4-35b-a3b")
        )
        assertNull(client.buildOpenAiReasoningParams("https://api.openai.com/v1", "gpt-4o"))

        // Verify graceful fallback when an OpenAI-compatible model rejects reasoning_effort with HTTP 400
        var openAiCalls = 0
        val openAiFallbackInterceptor = okhttp3.Interceptor { chain ->
            openAiCalls += 1
            val req = chain.request()
            if (openAiCalls == 1) {
                okhttp3.Response.Builder()
                    .request(req)
                    .protocol(okhttp3.Protocol.HTTP_1_1)
                    .code(400)
                    .message("Bad Request")
                    .body("""{"error":{"message":"Unsupported parameter: reasoning_effort"}}""".toResponseBody())
                    .build()
            } else {
                okhttp3.Response.Builder()
                    .request(req)
                    .protocol(okhttp3.Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body("""{"choices":[{"message":{"content":"{\"action\":\"done\",\"summary\":\"OK\"}"}}]}""".toResponseBody())
                    .build()
            }
        }
        val openAiFallbackClient = ByokAiClient(okhttp3.OkHttpClient.Builder().addInterceptor(openAiFallbackInterceptor).build())
        val openAiCfg = com.example.model.AgentConfig(
            providerFormat = com.example.model.ProviderFormat.OPENAI_COMPATIBLE,
            baseUrl = "https://integrate.api.nvidia.com/v1",
            apiKey = "test-key",
            modelName = "qwen/qwen4-35b-a3b",
            fastThinkingEnabled = true
        )
        val openAiRes = openAiFallbackClient.requestAction(openAiCfg, "sys", "usr", null)
        assertTrue(openAiRes is com.example.network.AiResponse.Success)
        assertEquals(2, openAiCalls)
    }

    @Test
    fun smartOptimizationCutsTokensWithoutLosingQuality() {
        val richTextNodes = (0..12).map { i ->
            com.example.model.ScreenNode(
                index = i,
                text = "Item $i",
                contentDescription = "",
                resourceId = "",
                className = if (i == 0) "android.widget.EditText" else "android.widget.TextView",
                clickable = i % 2 == 0,
                editable = i == 0,
                x = 200,
                y = 100 + i * 80
            )
        }

        // Routine text/settings screen with rich UI tree skips screenshot
        assertTrue(
            !PromptBuilder.shouldAttachScreenshot(
                goal = "Turn on Wi-Fi",
                foregroundPackage = "com.android.settings",
                nodes = richTextNodes,
                canvasBounds = null,
                screenChanged = true,
                lastActionName = "open_settings"
            )
        )

        // Vision-heavy Hinglish/English goals, sparse UI trees, canvas, stuck screen, visual apps, or explicit request attach screenshot
        assertTrue(
            PromptBuilder.shouldAttachScreenshot(
                goal = "Is photo me kya hai dekho",
                foregroundPackage = "com.android.settings",
                nodes = richTextNodes,
                canvasBounds = null,
                screenChanged = true,
                lastActionName = null
            )
        )
        assertTrue(
            PromptBuilder.shouldAttachScreenshot(
                goal = "Open chat",
                foregroundPackage = "com.whatsapp",
                nodes = richTextNodes.take(3),
                canvasBounds = null,
                screenChanged = true,
                lastActionName = null
            )
        )
        assertTrue(
            PromptBuilder.shouldAttachScreenshot(
                goal = "Click next",
                foregroundPackage = "com.android.settings",
                nodes = richTextNodes,
                canvasBounds = null,
                screenChanged = false,
                lastActionName = "tap"
            )
        )
        assertTrue(
            PromptBuilder.shouldAttachScreenshot(
                goal = "Next step",
                foregroundPackage = "com.google.android.apps.photos",
                nodes = richTextNodes,
                canvasBounds = null,
                screenChanged = true,
                lastActionName = null
            )
        )
        assertTrue(
            PromptBuilder.shouldAttachScreenshot(
                goal = "Turn on Wi-Fi",
                foregroundPackage = "com.android.settings",
                nodes = richTextNodes,
                canvasBounds = null,
                screenChanged = true,
                lastActionName = "take_screenshot",
                requestedVisual = true
            )
        )

        // System prompt stays compact while preserving core actions
        val sysPrompt = PromptBuilder.buildSystemPrompt(1080, 2400)
        assertTrue("Expected compact system prompt, got ${sysPrompt.length} chars", sysPrompt.length < 2200)
        assertTrue(sysPrompt.contains("take_screenshot"))
        assertTrue(sysPrompt.contains("Prefer 1-step tools"))
        assertTrue(sysPrompt.contains("delete_char{count?}"))
        assertTrue(sysPrompt.contains("volume{direction:up|down|mute|unmute}"))

        val delRes = ActionJsonParser.parse("""{"action":"delete_char","count":3}""", 1080, 2400)
        assertTrue(delRes is ParseResult.Success)
        assertEquals(3, ((delRes as ParseResult.Success).action as AgentAction.DeleteChar).count)

        val unmuteRes = ActionJsonParser.parse("""{"action":"volume","direction":"unmute"}""", 1080, 2400)
        assertTrue(unmuteRes is ParseResult.Success)
        assertEquals("unmute", ((unmuteRes as ParseResult.Success).action as AgentAction.AdjustVolume).direction)

        // encodeNodes keeps useful EditText class and strips generic TextView noise
        val encoded = PromptBuilder.encodeNodes(richTextNodes)
        assertTrue(encoded.contains("\"c\":\"EditText\""))
        assertTrue(!encoded.contains("\"c\":\"TextView\""))

        // OpenAI-compatible image body keeps consistent standard quality (no detail:low downgrade)
        val client = ByokAiClient()
        val imgBody = client.buildOpenAiBody("gpt-4o", "sys", "usr", "YWJj", 1024, true)
        assertTrue(imgBody.contains("data:image/jpeg;base64,YWJj"))
        assertTrue(!imgBody.contains("\"detail\":\"low\""))

        // rankMatchingApps only includes real matches
        val apps = listOf(
            com.example.device.InstalledAppEntry("Settings", "com.android.settings"),
            com.example.device.InstalledAppEntry("YouTube", "com.google.android.youtube"),
            com.example.device.InstalledAppEntry("Calculator", "com.android.calculator2")
        )
        val matched = com.example.device.DeviceControlHelper.rankMatchingApps(apps, "YouTube kholo")
        assertEquals(1, matched.size)
        assertEquals("com.google.android.youtube", matched.first().packageName)
        assertTrue(com.example.device.DeviceControlHelper.rankMatchingApps(apps, "Turn on torch").isEmpty())
    }

    @Test
    fun localCommandRouterHandlesIndianLanguagesAndSafetyGuards() {
        val router = com.example.agent.LocalCommandRouter

        // Torch / Flashlight across languages
        assertEquals(com.example.agent.LocalCommandRouter.LocalCommand.Torch("on"), router.match("torch on"))
        assertEquals(com.example.agent.LocalCommandRouter.LocalCommand.Torch("on"), router.match("flash light chalu karo"))
        assertEquals(com.example.agent.LocalCommandRouter.LocalCommand.Torch("off"), router.match("टॉर्च बंद करो"))
        assertEquals(com.example.agent.LocalCommandRouter.LocalCommand.Torch("on"), router.match("ফ্ল্যাশ জ্বালাও"))
        assertEquals(com.example.agent.LocalCommandRouter.LocalCommand.Torch("off"), router.match("టార్చ్ ఆఫ్"))
        assertEquals(com.example.agent.LocalCommandRouter.LocalCommand.Torch("on"), router.match("ٹارچ آن"))

        // Volume across languages
        assertEquals(com.example.agent.LocalCommandRouter.LocalCommand.Volume("up"), router.match("volume up"))
        assertEquals(com.example.agent.LocalCommandRouter.LocalCommand.Volume("up"), router.match("awaz badhao"))
        assertEquals(com.example.agent.LocalCommandRouter.LocalCommand.Volume("down"), router.match("आवाज कम करो"))
        assertEquals(com.example.agent.LocalCommandRouter.LocalCommand.Volume("mute"), router.match("म्यूट"))
        assertEquals(com.example.agent.LocalCommandRouter.LocalCommand.Volume("up"), router.match("ভলিউম বাড়াও"))

        // Brightness, DND, Speaker
        assertEquals(com.example.agent.LocalCommandRouter.LocalCommand.Brightness(level = 70), router.match("brightness 70%"))
        assertEquals(com.example.agent.LocalCommandRouter.LocalCommand.Brightness(auto = true), router.match("auto brightness"))
        assertEquals(com.example.agent.LocalCommandRouter.LocalCommand.Brightness(delta = "down"), router.match("ब्राइटनेस कम"))
        assertEquals(com.example.agent.LocalCommandRouter.LocalCommand.Dnd("on"), router.match("dnd on"))
        assertEquals(com.example.agent.LocalCommandRouter.LocalCommand.Speaker("on"), router.match("स्पीकर ऑन"))

        // Time / Date / Navigation / Media / Camera / Settings / OpenApp
        assertEquals(com.example.agent.LocalCommandRouter.LocalCommand.CurrentTime, router.match("abhi kitne baje hain?"))
        assertEquals(com.example.agent.LocalCommandRouter.LocalCommand.CurrentDate, router.match("aaj ki date kya hai"))
        assertEquals(com.example.agent.LocalCommandRouter.LocalCommand.Screenshot, router.match("स्क्रीनशॉट लो"))
        assertEquals(com.example.agent.LocalCommandRouter.LocalCommand.Home, router.match("होम स्क्रीन"))
        assertEquals(com.example.agent.LocalCommandRouter.LocalCommand.Media("next"), router.match("agla gaana"))
        assertEquals(com.example.agent.LocalCommandRouter.LocalCommand.Camera("selfie"), router.match("selfie camera"))
        assertEquals(com.example.agent.LocalCommandRouter.LocalCommand.SettingsSection("wifi"), router.match("wifi settings"))
        assertEquals(com.example.agent.LocalCommandRouter.LocalCommand.OpenApp("youtube"), router.match("YouTube kholo"))

        // Safety guards: multi-step, negated, and explanatory questions MUST fall back to AI
        assertNull(router.match("torch on karo aur camera kholo"))
        assertNull(router.match("torch mat jalao"))
        assertNull(router.match("torch kaise on karte hain?"))
        assertNull(router.match("open whatsapp and send hi to Rahul"))

        // Multilingual stop (confirm-cancel) / pause / resume / confirm
        assertTrue("रुको" in router.PAUSE_PHRASES)
        assertTrue("বন্ধ করো" in router.STOP_PHRASES)
        assertTrue("நிறுத்து" in router.STOP_PHRASES)
        assertTrue("ఆపు" in router.STOP_PHRASES)
        assertTrue("थांबा" in router.PAUSE_PHRASES)
        assertTrue("رکو" in router.PAUSE_PHRASES)
        assertTrue("पॉज़" in router.PAUSE_PHRASES)
        assertTrue("जारी रखो" in router.RESUME_PHRASES)
        assertEquals(true, router.matchesConfirmDecision("হ্যাঁ"))
        assertEquals(true, router.matchesConfirmDecision("ஆம்"))
        assertEquals(true, router.matchesConfirmDecision("అవును"))
        assertEquals(true, router.matchesConfirmDecision("ਹਾਂ"))
        assertEquals(false, router.matchesConfirmDecision("వద్దు"))
        assertEquals(false, router.matchesConfirmDecision("نہیں"))
        assertEquals(false, router.matchesConfirmDecision("வேண்டாம்"))

        // Local uninstall app command (opens OS confirmation dialog)
        assertEquals(
            com.example.agent.LocalCommandRouter.LocalCommand.UninstallApp("telegram"),
            router.match("uninstall Telegram")
        )
        assertEquals(
            com.example.agent.LocalCommandRouter.LocalCommand.UninstallApp("whatsapp"),
            router.match("WhatsApp uninstall karo")
        )
        assertEquals(
            com.example.agent.LocalCommandRouter.LocalCommand.UninstallApp("instagram"),
            router.match("Instagram को अनइंस्टॉल कर दो")
        )
        assertNull(router.match("uninstall this app"))
    }

    @Test
    fun localShortcutsCoverAllScriptsAndVisionModesAreDistinct() {
        val router = com.example.agent.LocalCommandRouter

        // YouTube across scripts (bare + open verbs)
        assertEquals(com.example.agent.LocalCommandRouter.LocalCommand.OpenApp("youtube"), router.match("open youtube"))
        assertEquals(com.example.agent.LocalCommandRouter.LocalCommand.OpenApp("youtube"), router.match("youtube"))
        assertEquals(com.example.agent.LocalCommandRouter.LocalCommand.OpenApp("youtube"), router.match("यूट्यूब खोलो"))
        assertEquals(com.example.agent.LocalCommandRouter.LocalCommand.OpenApp("youtube"), router.match("ইউটিউব খোলো"))
        assertEquals(com.example.agent.LocalCommandRouter.LocalCommand.OpenApp("youtube"), router.match("யூடியூப் திற"))
        assertEquals(com.example.agent.LocalCommandRouter.LocalCommand.OpenApp("youtube"), router.match("యూట్యూబ్ తెరువు"))
        assertEquals(com.example.agent.LocalCommandRouter.LocalCommand.OpenApp("youtube"), router.match("ಯೂಟ್ಯೂಬ್ ತೆರೆ"))
        assertEquals(com.example.agent.LocalCommandRouter.LocalCommand.OpenApp("youtube"), router.match("യൂട്യൂബ് തുറക്കൂ"))
        assertEquals(com.example.agent.LocalCommandRouter.LocalCommand.OpenApp("youtube"), router.match("ਯੂਟਿਊਬ ਖੋਲ੍ਹੋ"))
        assertEquals(com.example.agent.LocalCommandRouter.LocalCommand.OpenApp("youtube"), router.match("યુટ્યુબ ખોલો"))
        assertEquals(com.example.agent.LocalCommandRouter.LocalCommand.OpenApp("youtube"), router.match("ୟୁଟ୍ୟୁବ୍ ଖୋଲ"))
        assertEquals(com.example.agent.LocalCommandRouter.LocalCommand.OpenApp("youtube"), router.match("یوٹیوب کھولو"))
        assertEquals(com.example.agent.LocalCommandRouter.LocalCommand.OpenApp("youtube"), router.match("ꯌꯨꯇ꯭ꯌꯨꯕ"))
        assertEquals(com.example.agent.LocalCommandRouter.LocalCommand.OpenApp("youtube"), router.match("ᱤᱭᱩᱴᱤᱭᱩᱵ"))

        // Play Store across scripts
        assertEquals(com.example.agent.LocalCommandRouter.LocalCommand.OpenApp("play store"), router.match("playstore"))
        assertEquals(com.example.agent.LocalCommandRouter.LocalCommand.OpenApp("play store"), router.match("open play store"))
        assertEquals(com.example.agent.LocalCommandRouter.LocalCommand.OpenApp("play store"), router.match("प्ले स्टोर खोलो"))
        assertEquals(com.example.agent.LocalCommandRouter.LocalCommand.OpenApp("play store"), router.match("প্লে স্টোর খোলো"))
        assertEquals(com.example.agent.LocalCommandRouter.LocalCommand.OpenApp("play store"), router.match("பிளே ஸ்டோர் திற"))
        assertEquals(com.example.agent.LocalCommandRouter.LocalCommand.OpenApp("play store"), router.match("پلے اسٹور کھولو"))

        // Gmail & Email across scripts
        assertEquals(com.example.agent.LocalCommandRouter.LocalCommand.OpenApp("gmail"), router.match("gmail"))
        assertEquals(com.example.agent.LocalCommandRouter.LocalCommand.OpenApp("gmail"), router.match("जीमेल खोलो"))
        assertEquals(com.example.agent.LocalCommandRouter.LocalCommand.OpenApp("gmail"), router.match("জিমেইল খোলো"))
        assertEquals(com.example.agent.LocalCommandRouter.LocalCommand.OpenApp("gmail"), router.match("ஜிமெயில் திற"))
        assertEquals(com.example.agent.LocalCommandRouter.LocalCommand.OpenApp("email"), router.match("open email"))
        assertEquals(com.example.agent.LocalCommandRouter.LocalCommand.OpenApp("email"), router.match("ईमेल खोलो"))
        assertEquals(com.example.agent.LocalCommandRouter.LocalCommand.OpenApp("email"), router.match("ای میل کھولو"))

        // Camera across scripts (photo / selfie / video)
        assertEquals(com.example.agent.LocalCommandRouter.LocalCommand.Camera("photo"), router.match("ক্যামেরা খোলো"))
        assertEquals(com.example.agent.LocalCommandRouter.LocalCommand.Camera("photo"), router.match("ক্যামেরা খুলে দাও"))
        assertEquals(com.example.agent.LocalCommandRouter.LocalCommand.Camera("photo"), router.match("ক্যামেরা ওপেন করো"))
        assertEquals(com.example.agent.LocalCommandRouter.LocalCommand.Camera("photo"), router.match("கேமரா திற"))
        assertEquals(com.example.agent.LocalCommandRouter.LocalCommand.Camera("photo"), router.match("کیمرہ کھولو"))
        assertEquals(com.example.agent.LocalCommandRouter.LocalCommand.Camera("photo"), router.match("ਕੈਮਰਾ ਖੋਲ੍ਹੋ"))
        assertEquals(com.example.agent.LocalCommandRouter.LocalCommand.Camera("selfie"), router.match("सेल्फी कैमरा खोलो"))
        assertEquals(com.example.agent.LocalCommandRouter.LocalCommand.Camera("video"), router.match("वीडियो कैमरा खोलो"))

        // Complex multi-step utterances stay routed to AI
        assertNull(router.match("open gmail and send email to Rahul"))
        assertNull(router.match("youtube par song play karo aur volume badhao"))

        // Live Frame vs UI Tree vision capture plan distinction
        assertEquals(
            PromptBuilder.VisionCaptureSource.SCREEN_CAST_LIVE,
            PromptBuilder.resolveVisionCaptureSource(
                perceptionMode = com.example.model.PerceptionMode.LIVE_FRAME,
                isScreenCasting = true,
                needVision = false
            )
        )
        assertEquals(
            PromptBuilder.VisionCaptureSource.ON_DEMAND_ACCESSIBILITY,
            PromptBuilder.resolveVisionCaptureSource(
                perceptionMode = com.example.model.PerceptionMode.LIVE_FRAME,
                isScreenCasting = false,
                needVision = true
            )
        )
        assertEquals(
            PromptBuilder.VisionCaptureSource.NONE,
            PromptBuilder.resolveVisionCaptureSource(
                perceptionMode = com.example.model.PerceptionMode.UI_TREE,
                isScreenCasting = true,
                needVision = false
            )
        )
        assertEquals(
            PromptBuilder.VisionCaptureSource.ON_DEMAND_CAST,
            PromptBuilder.resolveVisionCaptureSource(
                perceptionMode = com.example.model.PerceptionMode.UI_TREE,
                isScreenCasting = true,
                needVision = true
            )
        )
        assertEquals(
            PromptBuilder.VisionCaptureSource.ON_DEMAND_ACCESSIBILITY,
            PromptBuilder.resolveVisionCaptureSource(
                perceptionMode = com.example.model.PerceptionMode.UI_TREE,
                isScreenCasting = false,
                needVision = true
            )
        )
    }

    @Test
    fun allLocalControlsWorkAcross22LanguagesAndRespectGuards() {
        val router = com.example.agent.LocalCommandRouter
        val cmd = com.example.agent.LocalCommandRouter.LocalCommand::class

        // Navigation & System controls across scripts
        assertEquals(com.example.agent.LocalCommandRouter.LocalCommand.Back, router.match("पीछे जाओ"))
        assertEquals(com.example.agent.LocalCommandRouter.LocalCommand.Back, router.match("পিছনে যাও"))
        assertEquals(com.example.agent.LocalCommandRouter.LocalCommand.Back, router.match("பின்னால் போ"))
        assertEquals(com.example.agent.LocalCommandRouter.LocalCommand.Back, router.match("వెనక్కి వెళ్ళు"))
        assertEquals(com.example.agent.LocalCommandRouter.LocalCommand.Back, router.match("मागे जा"))
        assertEquals(com.example.agent.LocalCommandRouter.LocalCommand.Back, router.match("પાછા જાઓ"))
        assertEquals(com.example.agent.LocalCommandRouter.LocalCommand.Back, router.match("ਪਿੱਛੇ ਜਾਓ"))
        assertEquals(com.example.agent.LocalCommandRouter.LocalCommand.Back, router.match("ಹಿಂದಕ್ಕೆ ಹೋಗು"))
        assertEquals(com.example.agent.LocalCommandRouter.LocalCommand.Back, router.match("തിരികെ പോകൂ"))
        assertEquals(com.example.agent.LocalCommandRouter.LocalCommand.Back, router.match("ପଛକୁ ଯାଅ"))
        assertEquals(com.example.agent.LocalCommandRouter.LocalCommand.Back, router.match("پیچھے جاؤ"))
        assertEquals(com.example.agent.LocalCommandRouter.LocalCommand.Back, router.match("पछाडि जाउ"))

        assertEquals(com.example.agent.LocalCommandRouter.LocalCommand.Home, router.match("হোম স্ক্রিন"))
        assertEquals(com.example.agent.LocalCommandRouter.LocalCommand.Home, router.match("ஹோம் ஸ்கிரீன்"))
        assertEquals(com.example.agent.LocalCommandRouter.LocalCommand.Home, router.match("హోమ్ స్క్రీన్"))
        assertEquals(com.example.agent.LocalCommandRouter.LocalCommand.Home, router.match("ہوم اسکرین"))

        assertEquals(com.example.agent.LocalCommandRouter.LocalCommand.Recents, router.match("रीसेंट ऐप्स"))
        assertEquals(com.example.agent.LocalCommandRouter.LocalCommand.Recents, router.match("রিসেন্ট অ্যাপস"))
        assertEquals(com.example.agent.LocalCommandRouter.LocalCommand.Recents, router.match("రీసెంట్ యాప్స్"))

        assertEquals(com.example.agent.LocalCommandRouter.LocalCommand.Screenshot, router.match("স্ক্রিনশট নাও"))
        assertEquals(com.example.agent.LocalCommandRouter.LocalCommand.Screenshot, router.match("ஸ்கிரீன்ஷாட்"))
        assertEquals(com.example.agent.LocalCommandRouter.LocalCommand.Screenshot, router.match("സ്ക്രീൻഷോട്ട്"))
        assertEquals(com.example.agent.LocalCommandRouter.LocalCommand.Screenshot, router.match("اسکرین شاٹ"))

        assertEquals(com.example.agent.LocalCommandRouter.LocalCommand.LockScreen, router.match("ফোন লক"))
        assertEquals(com.example.agent.LocalCommandRouter.LocalCommand.LockScreen, router.match("ஸ்கிரீன் லாக்"))
        assertEquals(com.example.agent.LocalCommandRouter.LocalCommand.LockScreen, router.match("ഫോൺ ലോക്ക്"))
        assertEquals(com.example.agent.LocalCommandRouter.LocalCommand.LockScreen, router.match("فون لاک"))

        assertEquals(com.example.agent.LocalCommandRouter.LocalCommand.Notifications, router.match("নোটিফিকেশন দেখাও"))
        assertEquals(com.example.agent.LocalCommandRouter.LocalCommand.Notifications, router.match("நோட்டிபிகேஷன்"))
        assertEquals(com.example.agent.LocalCommandRouter.LocalCommand.QuickSettings, router.match("কুইক সেটিংস"))
        assertEquals(com.example.agent.LocalCommandRouter.LocalCommand.QuickSettings, router.match("क्विक सेटिंग्स"))

        // Time & Date across languages
        assertEquals(com.example.agent.LocalCommandRouter.LocalCommand.CurrentTime, router.match("এখন কটা বাজে?"))
        assertEquals(com.example.agent.LocalCommandRouter.LocalCommand.CurrentTime, router.match("மணி என்ன"))
        assertEquals(com.example.agent.LocalCommandRouter.LocalCommand.CurrentTime, router.match("సమయం ఎంత"))
        assertEquals(com.example.agent.LocalCommandRouter.LocalCommand.CurrentTime, router.match("કેટલા વાગ્યા"))
        assertEquals(com.example.agent.LocalCommandRouter.LocalCommand.CurrentTime, router.match("کتنے بجے ہیں"))
        assertEquals(com.example.agent.LocalCommandRouter.LocalCommand.CurrentDate, router.match("আজকের তারিখ"))
        assertEquals(com.example.agent.LocalCommandRouter.LocalCommand.CurrentDate, router.match("આજની તારીખ"))
        assertEquals(com.example.agent.LocalCommandRouter.LocalCommand.CurrentDate, router.match("ഇന്നത്തെ തീയതി"))
        assertEquals(com.example.agent.LocalCommandRouter.LocalCommand.CurrentDate, router.match("آج کی تاریخ"))

        // Media controls across languages (including fixed Assamese prev song)
        assertEquals(com.example.agent.LocalCommandRouter.LocalCommand.Media("next"), router.match("পরের গান"))
        assertEquals(com.example.agent.LocalCommandRouter.LocalCommand.Media("next"), router.match("அடுத்த பாடல்"))
        assertEquals(com.example.agent.LocalCommandRouter.LocalCommand.Media("previous"), router.match("আগৰ গান"))
        assertEquals(com.example.agent.LocalCommandRouter.LocalCommand.Media("previous"), router.match("മുൻപത്തെ പാട്ട്"))
        assertEquals(com.example.agent.LocalCommandRouter.LocalCommand.Media("stop"), router.match("গান থামাও"))
        assertEquals(com.example.agent.LocalCommandRouter.LocalCommand.Media("stop"), router.match("పాట ఆపు"))
        assertEquals(com.example.agent.LocalCommandRouter.LocalCommand.Media("play_pause"), router.match("গান চালাও"))
        assertEquals(com.example.agent.LocalCommandRouter.LocalCommand.Media("play_pause"), router.match("ગાણું ચલાવો"))

        // DND, Speaker, Brightness, Volume, Torch across scripts (and no false 'का' collision)
        assertEquals(com.example.agent.LocalCommandRouter.LocalCommand.Dnd("on"), router.match("সাইলেন্ট মোড অন"))
        assertEquals(com.example.agent.LocalCommandRouter.LocalCommand.Dnd("off"), router.match("ಡಿಎನ್‌ಡಿ ಆಫ್"))
        assertEquals(com.example.agent.LocalCommandRouter.LocalCommand.Speaker("on"), router.match("ஸ்பீக்கர் ஆன்"))
        assertEquals(com.example.agent.LocalCommandRouter.LocalCommand.Speaker("off"), router.match("স্পিকার বন্ধ"))
        assertEquals(com.example.agent.LocalCommandRouter.LocalCommand.Brightness(delta = "up"), router.match("प्रकाश वाढवा"))
        assertEquals(com.example.agent.LocalCommandRouter.LocalCommand.Brightness(delta = "down"), router.match("வெளிச்சம் குறை"))
        assertEquals(com.example.agent.LocalCommandRouter.LocalCommand.Brightness(auto = true), router.match("অটো ব্রাইটনেস"))
        assertEquals(com.example.agent.LocalCommandRouter.LocalCommand.Volume("up"), router.match("फोन का वॉल्यूम बढ़ाओ"))
        assertEquals(com.example.agent.LocalCommandRouter.LocalCommand.Volume("down"), router.match("వాల్యూమ్ తగ్గించు"))
        assertEquals(com.example.agent.LocalCommandRouter.LocalCommand.Torch("on"), router.match("ਟਾਰਚ ਚਾਲੂ"))
        assertEquals(com.example.agent.LocalCommandRouter.LocalCommand.Torch("off"), router.match("ടോർച്ച് ഓഫാക്കൂ"))

        // Settings subsections across languages
        assertEquals(com.example.agent.LocalCommandRouter.LocalCommand.SettingsSection("main"), router.match("সেটিংস খোলো"))
        assertEquals(com.example.agent.LocalCommandRouter.LocalCommand.SettingsSection("wifi"), router.match("वाईफाई खोलो"))
        assertEquals(com.example.agent.LocalCommandRouter.LocalCommand.SettingsSection("bluetooth"), router.match("ব্লুটুথ সেটিং"))
        assertEquals(com.example.agent.LocalCommandRouter.LocalCommand.SettingsSection("battery"), router.match("बैटरी सेटिंग"))
        assertEquals(com.example.agent.LocalCommandRouter.LocalCommand.SettingsSection("storage"), router.match("સ્ટોરેજ સેટિંગ્સ"))
        assertEquals(com.example.agent.LocalCommandRouter.LocalCommand.SettingsSection("accessibility"), router.match("অ্যাক্সেসিবিলিটি সেটিংস"))

        // Multilingual safety guards must still delegate to AI
        assertNull(router.match("টর্চ জ্বালাও না"))
        assertNull(router.match("ஃபிளாஷ் வேண்டாம்"))
        assertNull(router.match("torch on তারপর ক্যামেরা খোলো"))
        assertNull(router.match("వైఫై ఎలా ఆన్ చేయాలి"))
        assertNull(router.match("प्रकाश कसे वाढवायचे"))
        assertTrue(cmd.sealedSubclasses.isNotEmpty())
    }

    @Test
    fun overlayTapRingSizeAndScreenOriginOffsetCompensation() {
        val (tapBase, tapMax) = com.example.overlay.OverlayAnnotationView.tapRingRadiiPx(false, density = 3f)
        assertEquals(24f, tapBase, 0.01f)
        assertEquals(72f, tapMax, 0.01f)

        val (longBase, longMax) = com.example.overlay.OverlayAnnotationView.tapRingRadiiPx(true, density = 3f)
        assertTrue(longBase > tapBase && longMax > tapMax)

        // If OEM window manager shifts overlay down by 96px status bar/cutout height, view draws at y - 96
        val (vx, vy) = com.example.overlay.OverlayAnnotationView.mapScreenToViewPoint(
            screenX = 540f,
            screenY = 600f,
            windowOriginX = 0,
            windowOriginY = 96
        )
        assertEquals(540f, vx, 0.01f)
        assertEquals(504f, vy, 0.01f)
    }

    @Test
    fun smartRagDeltaUiSkillCacheAndContextFallback() = kotlinx.coroutines.test.runTest {
        val calcGoal = "कैलकुलेटर खॉलो और उसमें दो और दो प्लस करो"

        // 1. Tool RAG shrinks system prompt by omitting irrelevant tools (draw_path, set_alarm, send_sms, toggle_torch)
        val smartSys = PromptBuilder.buildSmartSystemPrompt(
            screenWidth = 1080,
            screenHeight = 2400,
            goal = calcGoal,
            foregroundPackage = "com.google.android.calculator",
            nodes = emptyList(),
            hasCanvas = false,
            stepNumber = 1,
            recoveryHint = null,
            ownPackageName = "com.ska.skypilot"
        )
        assertTrue("Expected Tool-RAG system prompt < 1300 chars, got ${smartSys.length}", smartSys.length < 1300)
        assertTrue(smartSys.contains("open_app"))
        assertTrue(smartSys.contains("tap_text"))
        assertTrue(!smartSys.contains("draw_path"))
        assertTrue(!smartSys.contains("set_alarm"))
        assertTrue(!smartSys.contains("send_sms"))
        assertTrue(!smartSys.contains("toggle_torch"))

        // 2. Memory RAG includes only goal-relevant facts and skips irrelevant personal notes
        val memory = com.example.model.UserMemoryProfile(
            customInstructions = "Speak clearly.",
            rememberedFacts = listOf(
                "Mummy phone number is 9876543210",
                "Office WiFi password is secret99",
                "Always use Google Calculator for math"
            )
        )
        val ragPrompt = PromptBuilder.buildUserPrompt(
            goal = calcGoal,
            latestBargeIn = null,
            stepNumber = 2,
            maxSteps = 25,
            foregroundPackage = "com.google.android.calculator",
            history = emptyList(),
            nodes = emptyList(),
            hasImageFrame = false,
            memoryProfile = memory,
            enableRagMemory = true,
            enableUiDelta = true
        )
        assertTrue(ragPrompt.contains("Always use Google Calculator"))
        assertTrue(!ragPrompt.contains("9876543210"))
        assertTrue(!ragPrompt.contains("secret99"))
        assertTrue(!ragPrompt.contains("- (none)"))

        // 3. UI Delta caching omits unchanged keypad buttons when only display text changes
        val step1Nodes = (0..20).map { i ->
            com.example.model.ScreenNode(
                index = i,
                text = if (i == 0) "2+2" else "Btn$i",
                contentDescription = if (i == 0) "2+2" else "Btn$i",
                resourceId = "com.google.android.calculator:id/b_$i",
                className = if (i == 0) "android.widget.TextView" else "android.widget.Button",
                clickable = i != 0,
                editable = false,
                x = 100 + (i % 4) * 200,
                y = 400 + (i / 4) * 150,
                left = 40,
                top = 350,
                right = 180,
                bottom = 450
            )
        }
        val step2Nodes = step1Nodes.mapIndexed { idx, node ->
            if (idx == 0) node.copy(text = "4", contentDescription = "4") else node
        }
        val deltaPrompt = PromptBuilder.buildUserPrompt(
            goal = calcGoal,
            latestBargeIn = null,
            stepNumber = 3,
            maxSteps = 25,
            foregroundPackage = "com.google.android.calculator",
            history = emptyList(),
            nodes = step2Nodes,
            hasImageFrame = false,
            screenChanged = true,
            previousPackage = "com.google.android.calculator",
            previousNodes = step1Nodes,
            enableRagMemory = true,
            enableUiDelta = true
        )
        assertTrue(deltaPrompt.contains("UI DELTA (1/21 changed"))
        assertTrue(deltaPrompt.contains("\"t\":\"4\""))
        assertTrue(!deltaPrompt.contains("Btn5"))

        // 4. Local AppSkillCache records safe repeatable flows, blocks sensitive ones, and emits hints
        val cache = com.example.agent.AppSkillCache()
        val calcFlow = listOf(
            AgentAction.OpenApp("Calculator"),
            AgentAction.TapText("2"),
            AgentAction.TapText("+"),
            AgentAction.TapText("2"),
            AgentAction.TapText("=")
        )
        cache.recordSuccessfulFlow(calcGoal, "com.google.android.calculator", calcFlow, "4 aa gaya")
        val exactHit = cache.findExactReplayableSkill("  $calcGoal ")
        assertNotNull(exactHit)
        assertEquals(5, exactHit?.replayJsonSteps?.size)
        val simHint = cache.findSimilarFlowHint(
            "कैलकुलेटर खॉलो और उसमें पांच और पांच प्लस करो",
            "com.google.android.calculator"
        )
        assertTrue(simHint != null && simHint.contains("open_app(Calculator)"))

        // Sensitive SMS flow must never be saved for zero-token replay
        cache.recordSuccessfulFlow(
            "Send hi to Rahul",
            "com.google.android.apps.messaging",
            listOf(AgentAction.SendSms("9999999999", "hi")),
            "Sent"
        )
        assertNull(cache.findExactReplayableSkill("Send hi to Rahul"))

        // 5. Own-package Step-1 screenshot skip + Hindi Calculator app match
        assertTrue(
            !PromptBuilder.shouldAttachScreenshot(
                goal = calcGoal,
                foregroundPackage = "com.ska.skypilot",
                nodes = emptyList(),
                canvasBounds = null,
                screenChanged = null,
                lastActionName = null,
                ownPackageName = "com.ska.skypilot"
            )
        )
        val apps = listOf(
            com.example.device.InstalledAppEntry("Settings", "com.android.settings"),
            com.example.device.InstalledAppEntry("Calculator", "com.google.android.calculator")
        )
        val matched = com.example.device.DeviceControlHelper.rankMatchingApps(apps, calcGoal)
        assertEquals(listOf("com.google.android.calculator"), matched.map { it.packageName })

        // 6. ByokAiClient recovers automatically from HTTP 400 context-limit + HTTP 413 payload error
        val bigNodes = (0..50).map { i ->
            com.example.model.ScreenNode(
                index = i,
                text = "Very long UI item description #$i for overflow test",
                contentDescription = "",
                resourceId = "com.app:id/item_$i",
                className = "android.widget.Button",
                clickable = true,
                editable = false,
                x = 100,
                y = 100 + i * 20
            )
        }
        val bigUserPrompt = PromptBuilder.buildUserPrompt(
            goal = calcGoal,
            latestBargeIn = null,
            stepNumber = 1,
            maxSteps = 25,
            foregroundPackage = "com.google.android.calculator",
            history = emptyList(),
            nodes = bigNodes,
            hasImageFrame = true
        )
        val bodies = mutableListOf<String>()
        var attempts = 0
        val interceptor = okhttp3.Interceptor { chain ->
            attempts += 1
            val req = chain.request()
            val buf = okio.Buffer()
            req.body?.writeTo(buf)
            bodies.add(buf.readUtf8())
            when (attempts) {
                1 -> okhttp3.Response.Builder()
                    .request(req)
                    .protocol(okhttp3.Protocol.HTTP_1_1)
                    .code(400)
                    .message("Bad Request")
                    .body("""{"error":{"message":"This model's maximum context length is 8192 tokens."}}""".toResponseBody())
                    .build()
                2 -> okhttp3.Response.Builder()
                    .request(req)
                    .protocol(okhttp3.Protocol.HTTP_1_1)
                    .code(413)
                    .message("Payload Too Large")
                    .body("""{"error":{"message":"Request entity too large"}}""".toResponseBody())
                    .build()
                else -> okhttp3.Response.Builder()
                    .request(req)
                    .protocol(okhttp3.Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body("""{"choices":[{"message":{"content":"{\"action\":\"open_app\",\"name\":\"Calculator\"}"}}]}""".toResponseBody())
                    .build()
            }
        }
        val client = ByokAiClient(okhttp3.OkHttpClient.Builder().addInterceptor(interceptor).build())
        val cfg = com.example.model.AgentConfig(
            providerFormat = com.example.model.ProviderFormat.OPENAI_COMPATIBLE,
            baseUrl = "https://api.openai.com/v1",
            apiKey = "test-key",
            modelName = "gpt-4o",
            fastThinkingEnabled = false
        )
        val res = client.requestAction(cfg, smartSys, bigUserPrompt, "ZmFrZS1pbWFnZQ==")
        assertTrue(res is com.example.network.AiResponse.Success)
        assertEquals(3, attempts)
        assertTrue(bodies[0].contains("\"max_tokens\":4096"))
        assertTrue(bodies[1].contains("\"max_tokens\":1024"))
        assertTrue(bodies[2].length < bodies[1].length)
    }

    @Test
    fun testAuditFixesRegressions() {
        // 1. AnnotationShape.BOX parses cleanly from box/rect/rectangle
        assertEquals(com.example.model.AnnotationShape.BOX, com.example.model.AnnotationShape.fromRaw("box"))
        assertEquals(com.example.model.AnnotationShape.BOX, com.example.model.AnnotationShape.fromRaw("rect"))
        assertEquals(com.example.model.AnnotationShape.BOX, com.example.model.AnnotationShape.fromRaw("rectangle"))

        // 2. LocalCommandRouter priority & word-boundary toggle matching
        assertTrue(
            com.example.agent.LocalCommandRouter.match("screen light up") is
                com.example.agent.LocalCommandRouter.LocalCommand.Brightness
        )
        assertTrue(
            com.example.agent.LocalCommandRouter.match("speaker volume up") is
                com.example.agent.LocalCommandRouter.LocalCommand.Volume
        )
        val broadbandMatch = com.example.agent.LocalCommandRouter.match("torch broadband")
        assertTrue(broadbandMatch !is com.example.agent.LocalCommandRouter.LocalCommand.Torch ||
            broadbandMatch.mode != "off")

        // 3. VoiceSpeaker detects Urdu, Meitei, Ol Chiki, and honors preferred Devanagari locale
        assertEquals("ur-IN", com.example.voice.VoiceSpeaker.detectSpeechLanguageTag("السلام علیکم"))
        assertEquals("mni-IN", com.example.voice.VoiceSpeaker.detectSpeechLanguageTag("ꯈꯨꯔꯨꯝꯖꯔꯤ"))
        assertEquals("sat-IN", com.example.voice.VoiceSpeaker.detectSpeechLanguageTag("ᱡᱚᱦᱟᱨ"))
        assertEquals("mr-IN", com.example.voice.VoiceSpeaker.detectSpeechLanguageTag("काम पूर्ण झाले", "mr-IN"))

        // 4. OpenRouter non-reasoning model does not get blanket reasoning params
        val client = ByokAiClient()
        assertNull(client.buildOpenAiReasoningParams("https://openrouter.ai/api/v1", "openai/gpt-4o"))

        // 5. Screen-dependent cached skill requires matching foreground package when provided
        val cache = com.example.agent.AppSkillCache()
        cache.recordSuccessfulFlow(
            "Tap save button",
            "com.example.editor",
            listOf(AgentAction.TapText("Save")),
            "Saved"
        )
        assertNull(cache.findExactReplayableSkill("Tap save button", foregroundPackage = "com.other.app"))
        assertNotNull(cache.findExactReplayableSkill("Tap save button", foregroundPackage = "com.example.editor"))
    }

    @Test
    fun testWebSearchAndReadUrl() {
        // 1. ActionJsonParser parses search_web and read_url safely
        val searchParsed = ActionJsonParser.parse("""{"action":"search_web","query":"weather delhi"}""", 1080, 2400)
        assertTrue(searchParsed is ParseResult.Success)
        val searchAction = (searchParsed as ParseResult.Success).action as AgentAction.SearchWeb
        assertEquals("weather delhi", searchAction.query)

        val readParsed = ActionJsonParser.parse("""{"action":"read_url","url":"example.com/news"}""", 1080, 2400)
        assertTrue(readParsed is ParseResult.Success)
        val readAction = (readParsed as ParseResult.Success).action as AgentAction.ReadUrl
        assertEquals("https://example.com/news", readAction.url)

        val blockedScheme = ActionJsonParser.parse("""{"action":"read_url","url":"file:///etc/passwd"}""", 1080, 2400)
        assertTrue(blockedScheme is ParseResult.Failure)

        // 2. DuckDuckGo Lite HTML parser + uddg unwrapping
        val sampleHtml = """
            <table>
              <tr><td><a rel="nofollow" href="//duckduckgo.com/l/?uddg=https%3A%2F%2Fexample.org%2Fpage&amp;rut=123" class="result-link">Example &amp; Docs</a></td></tr>
              <tr><td class="result-snippet">Fast <b>Kotlin</b> guide &amp; examples.</td></tr>
            </table>
        """.trimIndent()
        val ddgResults = com.example.network.WebSearchClient.parseDuckDuckGoLiteHtml(sampleHtml, 5)
        assertEquals(1, ddgResults.size)
        assertEquals("Example & Docs", ddgResults[0].title)
        assertEquals("https://example.org/page", ddgResults[0].url)
        assertEquals("Fast Kotlin guide & examples.", ddgResults[0].snippet)

        // 3. Wikipedia JSON fallback parser
        val wikiJson = """{"query":{"search":[{"title":"Kotlin (programming language)","snippet":"A <span>cross-platform</span> language."}]}}"""
        val wikiResults = com.example.network.WebSearchClient.parseWikipediaJson(wikiJson, 5)
        assertEquals(1, wikiResults.size)
        assertEquals("Kotlin (programming language)", wikiResults[0].title)
        assertEquals("A cross-platform language.", wikiResults[0].snippet)
        assertTrue(wikiResults[0].url.startsWith("https://en.wikipedia.org/wiki/"))

        // 4. HTML text extraction strips scripts/styles
        val pageHtml = "<html><head><title>Hello</title><style>.a{color:red}</style></head><body><script>alert(1)</script><p>Main content here.</p></body></html>"
        val extracted = com.example.network.WebSearchClient.extractReadableText(pageHtml, 500)
        assertTrue(extracted.contains("Hello"))
        assertTrue(extracted.contains("Main content here."))
        assertTrue(!extracted.contains("alert(1)"))
        assertTrue(!extracted.contains("color:red"))

        // 5. SSRF protection blocks localhost & private IPs
        assertNotNull(com.example.network.WebSearchClient.validatePublicHttpUrl("http://localhost:8080/api"))
        assertNotNull(com.example.network.WebSearchClient.validatePublicHttpUrl("http://127.0.0.1/secret"))
        assertNotNull(com.example.network.WebSearchClient.validatePublicHttpUrl("http://192.168.1.1/admin"))
        assertNotNull(com.example.network.WebSearchClient.validatePublicHttpUrl("http://169.254.169.254/latest/meta-data"))
        assertNull(com.example.network.WebSearchClient.validatePublicHttpUrl("https://example.com/article"))
    }

    @Test
    fun testPersistentRagTaskInstructions() {
        val rawInstructions = listOf(
            "Use dark mode inside Settings app",
            "Keep replies short and polite",
            "Complete the signup form with placeholder values",
            "Prefer English labels when choosing options",
            "Use dark mode inside Settings app",
            "Proceed automatically without asking per field",
            "Unrelated music preference: lo-fi beats for study time"
        )
        val selected = com.example.network.PromptRagEngine.selectTaskInstructions(
            goal = "Fill the signup form in browser",
            foregroundPackage = "com.android.chrome",
            instructions = rawInstructions,
            maxItems = 4,
            maxChars = 240
        )
        assertTrue(selected.size <= 4)
        assertTrue(selected.sumOf { it.length + 2 } <= 240)
        // Always retains the most recent instruction.
        assertEquals("Unrelated music preference: lo-fi beats for study time", selected.last())
        // Retrieves relevant older instruction within budget.
        assertTrue(selected.any { it.contains("signup form") })
        // Deduplicates exact entries.
        assertEquals(selected.distinct().size, selected.size)

        // Immediate step omits duplicate of latestUserAnswer and short Q=>A echo.
        val immediatePrompt = PromptBuilder.buildUserPrompt(
            goal = "Fill form",
            latestBargeIn = "Stop asking each field",
            stepNumber = 3,
            maxSteps = 20,
            foregroundPackage = "com.android.chrome",
            history = emptyList(),
            nodes = emptyList(),
            hasImageFrame = false,
            latestUserAnswer = "haan",
            taskInstructions = listOf(
                "Submit after filling",
                "Stop asking each field",
                "Should I continue? => haan"
            )
        )
        assertTrue(immediatePrompt.contains("User guidance (follow for this task):"))
        assertTrue(immediatePrompt.contains("- Submit after filling"))
        assertTrue(!immediatePrompt.contains("- Stop asking each field"))
        assertTrue(!immediatePrompt.contains("- Should I continue? => haan"))

        // Later step preserves all guidance cleanly without re-sending immediate tags.
        val laterPrompt = PromptBuilder.buildUserPrompt(
            goal = "Fill form",
            latestBargeIn = null,
            stepNumber = 4,
            maxSteps = 20,
            foregroundPackage = "com.android.chrome",
            history = emptyList(),
            nodes = emptyList(),
            hasImageFrame = false,
            latestUserAnswer = null,
            enableRagMemory = true,
            taskInstructions = listOf(
                "Submit after filling",
                "Stop asking each field"
            )
        )
        assertTrue(laterPrompt.contains("- Submit after filling"))
        assertTrue(laterPrompt.contains("- Stop asking each field"))

        val smartSys = PromptBuilder.buildSmartSystemPrompt(
            screenWidth = 1080,
            screenHeight = 2400,
            goal = "Fill form",
            foregroundPackage = "com.android.chrome",
            nodes = emptyList(),
            hasCanvas = false,
            stepNumber = 2
        )
        assertTrue(smartSys.contains("User guidance"))
        assertTrue(!smartSys.lowercase().contains("dummy"))
    }

    @Test
    fun testAllIndicScriptsMappedForRagAndVision() {
        val sampleQueries = listOf(
            "यूट्यूब खोलो" to "youtube",
            "व्हॉट्सॲप उघडा" to "whatsapp",
            "ইউটিউব খোলো" to "youtube",
            "কেমেৰা খোলক" to "camera",
            "વોટ્સએપ ખોલો" to "whatsapp",
            "ਯੂਟਿਊਬ ਖੋਲ੍ਹੋ" to "youtube",
            "କ୍ୟାମେରା ଖୋଲନ୍ତୁ" to "camera",
            "வாட்ஸ்அப் திற" to "whatsapp",
            "యూట్యూబ్ తెరువు" to "youtube",
            "ಕ್ಯಾಮೆರಾ ತೆರೆ" to "camera",
            "വാട്സ്ആപ്പ് തുറക്കുക" to "whatsapp",
            "یوٹیوب کھولو" to "youtube",
            "ڪئميرا کھولو" to "camera",
            "ᱯᱷᱳᱱ ᱡᱷᱤᱡ" to "call",
            "ꯐꯣꯟ ꯍꯥꯡꯗꯣꯛ" to "call"
        )
        for ((query, expectedCanonical) in sampleQueries) {
            val tokens = com.example.network.PromptRagEngine.tokenizeExpanded(query)
            assertTrue("Expected '$expectedCanonical' for query '$query' but got $tokens", expectedCanonical in tokens)
        }

        // Vision trigger across Indic scripts
        val visionQueries = listOf(
            "स्क्रीन देखो", "স্ক্রিন দেখ", "સ્ક્રીન જુઓ", "ਸਕ੍ਰੀਨ ਦੇਖੋ",
            "ସ୍କ୍ରିନ୍ ଦେଖ", "திரை பார்", "స్క్రీన్ చూడు", "ಸ್ಕ್ರೀನ್ ನೋಡು",
            "സ്ക്രീൻ കാണുക", "اسکرین دیکھ", "ᱪᱤᱛᱟᱹᱨ ᱧᱮᱞ", "ꯃꯃꯤ ꯌꯦꯡ"
        )
        for (q in visionQueries) {
            assertTrue("Expected vision trigger for '$q'", PromptBuilder.goalNeedsVision(q))
        }
    }

    @Test
    fun testTaskPlanParsingAndPromptBlock() {
        val parsed = ActionJsonParser.parse(
            """
            {
              "action": "open_app",
              "name_or_package": "Chrome",
              "plan": ["Open Chrome", "Fill form", "Review details", "Submit", "Extra 5", "Extra 6", "Overflow 7"],
              "plan_step": 1,
              "reason": "Launch browser"
            }
            """.trimIndent(),
            1080,
            2400
        ) as ParseResult.Success

        assertEquals(6, parsed.plan?.size)
        assertEquals("Open Chrome", parsed.plan?.first())
        assertEquals(1, parsed.planStep)

        val stepUpdate = ActionJsonParser.parse(
            """{"action":"type","text":"Alex","active_step":2,"reason":"Type name"}""",
            1080,
            2400
        ) as ParseResult.Success
        assertNull(stepUpdate.plan)
        assertEquals(2, stepUpdate.planStep)

        val prompt = PromptBuilder.buildUserPrompt(
            goal = "Fill form in Chrome",
            latestBargeIn = null,
            stepNumber = 3,
            maxSteps = 20,
            foregroundPackage = "com.android.chrome",
            history = emptyList(),
            nodes = emptyList(),
            hasImageFrame = false,
            taskPlan = listOf(
                com.example.model.TaskPlanItem("Open Chrome", com.example.model.TaskPlanStatus.DONE),
                com.example.model.TaskPlanItem("Fill form", com.example.model.TaskPlanStatus.ACTIVE),
                com.example.model.TaskPlanItem("Review details", com.example.model.TaskPlanStatus.PENDING)
            )
        )
        assertTrue(prompt.contains("Plan:"))
        assertTrue(prompt.contains("1. [done] Open Chrome"))
        assertTrue(prompt.contains("2. [active] Fill form"))
        assertTrue(prompt.contains("3. [pending] Review details"))
    }

    @Test
    fun recentTaskMemoryRagAndHybridScoring() {
        val now = 10_000_000L
        val tasks = listOf(
            com.example.model.RecentTaskSummary(
                goal = "Find Rahul phone number",
                outcomeSummary = "Found Rahul number 9876500000",
                targetPackage = "com.google.android.contacts",
                timestampMs = now - 60_000L
            ),
            com.example.model.RecentTaskSummary(
                goal = "Check Delhi weather today",
                outcomeSummary = "Delhi is 29C sunny",
                targetPackage = "com.android.chrome",
                timestampMs = now - 30_000L
            ),
            com.example.model.RecentTaskSummary(
                goal = "Old expired note",
                outcomeSummary = "Old summary",
                targetPackage = "com.google.android.keep",
                timestampMs = now - PromptRagEngine.DEFAULT_RECENT_TASK_TTL_MS - 10_000L
            )
        )

        // Unrelated command gets 0 recent tasks (0 extra tokens)
        val unrelated = PromptRagEngine.selectRecentTasks(
            goal = "Open calculator",
            foregroundPackage = "com.google.android.launcher",
            recentTasks = tasks,
            nowMs = now
        )
        assertTrue(unrelated.isEmpty())

        // Follow-up phrase pulls the latest fresh task
        val followUp = PromptRagEngine.selectRecentTasks(
            goal = "Wahi dubara batao",
            foregroundPackage = "com.google.android.launcher",
            recentTasks = tasks,
            nowMs = now
        )
        assertEquals(1, followUp.size)
        assertEquals("Check Delhi weather today", followUp.first().goal)

        // Topic match pulls the older relevant task and ignores expired ones
        val matched = PromptRagEngine.selectRecentTasks(
            goal = "Message Rahul hello",
            foregroundPackage = "com.whatsapp",
            recentTasks = tasks,
            nowMs = now
        )
        assertTrue(matched.any { it.goal.contains("Rahul") })
        assertTrue(matched.none { it.goal.contains("expired") })

        // PromptBuilder omits "Recent tasks:" on unrelated commands and includes it on follow-ups
        val zeroTokenPrompt = PromptBuilder.buildUserPrompt(
            goal = "Open calculator",
            latestBargeIn = null,
            stepNumber = 1,
            maxSteps = 20,
            foregroundPackage = "com.google.android.launcher",
            history = emptyList(),
            nodes = emptyList(),
            hasImageFrame = false,
            recentTasks = tasks.map { it.copy(timestampMs = System.currentTimeMillis() - 10_000L) }
        )
        assertTrue(!zeroTokenPrompt.contains("Recent tasks:"))

        val followUpPrompt = PromptBuilder.buildUserPrompt(
            goal = "Send that again",
            latestBargeIn = null,
            stepNumber = 1,
            maxSteps = 20,
            foregroundPackage = "com.whatsapp",
            history = emptyList(),
            nodes = emptyList(),
            hasImageFrame = false,
            recentTasks = tasks.map { it.copy(timestampMs = System.currentTimeMillis() - 10_000L) }
        )
        assertTrue(followUpPrompt.contains("Recent tasks:"))

        // Hybrid IDF + stopword scoring prefers rare topic match over common Hindi/English fillers
        val facts = listOf(
            "Ye mere ghar ka normal note hai jo roz ka hai",
            "Office wifi password is blue_sky_42"
        )
        val factHits = PromptRagEngine.selectRelevantFacts(
            goal = "Office wifi password kya hai",
            foregroundPackage = "com.android.settings",
            facts = facts
        )
        assertEquals(listOf("Office wifi password is blue_sky_42"), factHits)
    }

    @Test
    fun semanticRagEmbeddingHelpersAndFusion() {
        val client = ByokAiClient()

        // 1. Embedding URL builders
        assertEquals(
            "https://api.openai.com/v1/embeddings",
            client.buildOpenAiEmbeddingsUrl("https://api.openai.com/v1/")
        )
        assertEquals(
            "https://openrouter.ai/api/v1/embeddings",
            client.buildOpenAiEmbeddingsUrl("https://openrouter.ai/api/v1/chat/completions")
        )
        assertEquals(
            "https://example.com/v1/embeddings",
            client.buildOpenAiEmbeddingsUrl("https://example.com/v1/embeddings")
        )
        assertEquals(
            "https://generativelanguage.googleapis.com/v1beta/models/gemini-embedding-001:embedContent",
            client.buildGeminiEmbeddingUrl(
                "https://generativelanguage.googleapis.com/v1beta",
                "models/gemini-embedding-001"
            )
        )
        assertEquals(
            "https://generativelanguage.googleapis.com/v1beta/models/text-embedding-004:embedContent",
            client.buildGeminiEmbeddingUrl(
                "https://generativelanguage.googleapis.com/v1beta/models/gemini-2.5-flash:generateContent",
                "text-embedding-004"
            )
        )

        // 2. Embedding JSON extractors
        val openAiVec = client.extractOpenAiEmbedding("""{"data":[{"embedding":[0.25,0.5,-0.75]}]}""")
        assertNotNull(openAiVec)
        assertEquals(3, openAiVec!!.size)
        assertEquals(0.25f, openAiVec[0], 1e-5f)
        assertEquals(-0.75f, openAiVec[2], 1e-5f)
        assertNull(client.extractOpenAiEmbedding("""{"data":[]}"""))
        assertNull(client.extractOpenAiEmbedding("""not-json"""))

        val geminiVec = client.extractGeminiEmbedding("""{"embedding":{"values":[1.0,0.0,0.5]}}""")
        assertNotNull(geminiVec)
        assertEquals(3, geminiVec!!.size)
        assertEquals(0.5f, geminiVec[2], 1e-5f)
        assertNull(client.extractGeminiEmbedding("""{"embedding":{}}"""))

        // 3. Cosine similarity + provider key isolation
        assertEquals(
            1.0,
            com.example.network.SemanticMemoryIndex.cosineSimilarity(
                floatArrayOf(1f, 2f, 3f),
                floatArrayOf(2f, 4f, 6f)
            ),
            1e-6
        )
        assertEquals(
            0.0,
            com.example.network.SemanticMemoryIndex.cosineSimilarity(
                floatArrayOf(1f, 0f),
                floatArrayOf(0f, 1f)
            ),
            1e-6
        )
        assertEquals(
            -1.0,
            com.example.network.SemanticMemoryIndex.cosineSimilarity(
                floatArrayOf(1f, 0f),
                floatArrayOf(-1f, 0f)
            ),
            1e-6
        )
        assertEquals(
            0.0,
            com.example.network.SemanticMemoryIndex.cosineSimilarity(
                floatArrayOf(1f, 2f),
                floatArrayOf(1f, 2f, 3f)
            ),
            1e-6
        )
        assertEquals(
            0.0,
            com.example.network.SemanticMemoryIndex.cosineSimilarity(
                floatArrayOf(0f, 0f),
                floatArrayOf(1f, 2f)
            ),
            1e-6
        )

        val openAiCfg = com.example.model.AgentConfig(
            providerFormat = com.example.model.ProviderFormat.OPENAI_COMPATIBLE,
            baseUrl = "https://api.openai.com/v1",
            apiKey = "k",
            modelName = "gpt-4o-mini"
        )
        val geminiCfg = openAiCfg.copy(
            providerFormat = com.example.model.ProviderFormat.GEMINI_NATIVE,
            baseUrl = "https://generativelanguage.googleapis.com/v1beta",
            modelName = "gemini-2.5-flash"
        )
        val keyA = com.example.network.SemanticMemoryIndex.buildProviderKey(openAiCfg)!!
        val keyB = com.example.network.SemanticMemoryIndex.buildProviderKey(geminiCfg)!!
        assertTrue(keyA != keyB)
        val entry1 = com.example.network.SemanticMemoryIndex.buildEntryKey(keyA, "  Hello World ")
        val entry2 = com.example.network.SemanticMemoryIndex.buildEntryKey(keyA, "hello world")
        assertEquals(entry1, entry2)
        assertTrue(!entry1.contains("hello"))

        // 4. Semantic fusion: zero exact lexical overlap still matches when cosine >= 0.42
        val facts = listOf(
            "User avoids lactose and dairy products",
            "Favorite football club is Barcelona"
        )
        val semanticFactHits = PromptRagEngine.selectRelevantFacts(
            goal = "Order a latte for morning",
            foregroundPackage = "com.example.cafe",
            facts = facts,
            semanticScores = mapOf(
                "User avoids lactose and dairy products" to 0.78,
                "Favorite football club is Barcelona" to 0.38
            )
        )
        assertEquals(listOf("User avoids lactose and dairy products"), semanticFactHits)

        val now = 2_000_000_000L
        val recentTasks = listOf(
            com.example.model.RecentTaskSummary(
                goal = "Book cab to airport",
                outcomeSummary = "Confirmed pickup at 6 AM",
                targetPackage = "com.ubercab",
                timestampMs = now - 5 * 60_000L
            ),
            com.example.model.RecentTaskSummary(
                goal = "Play workout playlist",
                outcomeSummary = "Started music",
                targetPackage = "com.spotify.music",
                timestampMs = now - 2 * 60_000L
            )
        )
        val semanticTaskHits = PromptRagEngine.selectRecentTasks(
            goal = "Check my flight ride status",
            foregroundPackage = "com.google.android.launcher",
            recentTasks = recentTasks,
            nowMs = now,
            semanticScores = mapOf(
                "Book cab to airport — Confirmed pickup at 6 AM" to 0.74,
                "Play workout playlist — Started music" to 0.31
            )
        )
        assertEquals(1, semanticTaskHits.size)
        assertEquals("Book cab to airport", semanticTaskHits.first().goal)
    }
}
