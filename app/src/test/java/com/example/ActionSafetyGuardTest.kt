package com.example

import com.example.agent.ActionSafetyGuard
import com.example.model.AgentAction
import com.example.model.ScreenNode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ActionSafetyGuardTest {

    private fun node(
        index: Int,
        text: String,
        x: Int,
        y: Int,
        w: Int = 200,
        h: Int = 100,
        clickable: Boolean = true,
        desc: String = ""
    ) = ScreenNode(
        index = index,
        text = text,
        contentDescription = desc,
        resourceId = "",
        className = "android.widget.Button",
        clickable = clickable,
        editable = false,
        x = x,
        y = y,
        left = x - w / 2,
        top = y - h / 2,
        right = x + w / 2,
        bottom = y + h / 2
    )

    @Test
    fun verifyTapTargetBlocksWhenAppSwitchedWhileThinking() {
        val result = ActionSafetyGuard.verifyTapTarget(
            x = 200,
            y = 300,
            plannedPackage = "com.example.chat",
            plannedNodes = listOf(node(0, "Send", 200, 300)),
            livePackage = "com.example.ad",
            liveNodes = listOf(node(0, "Install", 200, 300))
        )
        assertTrue(result is ActionSafetyGuard.TapCheckResult.Block)
    }

    @Test
    fun verifyTapTargetBlocksWhenButtonLabelChangedUnderPoint() {
        val result = ActionSafetyGuard.verifyTapTarget(
            x = 200,
            y = 300,
            plannedPackage = "com.example.app",
            plannedNodes = listOf(node(0, "Next", 200, 300)),
            livePackage = "com.example.app",
            liveNodes = listOf(node(0, "Delete Account", 200, 300))
        )
        assertTrue(result is ActionSafetyGuard.TapCheckResult.Block)
    }

    @Test
    fun verifyTapTargetBlocksWhenLabelledTargetMovedAway() {
        val result = ActionSafetyGuard.verifyTapTarget(
            x = 200,
            y = 300,
            plannedPackage = "com.example.app",
            plannedNodes = listOf(node(0, "Continue", 200, 300)),
            livePackage = "com.example.app",
            liveNodes = listOf(node(0, "Continue", 200, 620))
        )
        assertTrue(result is ActionSafetyGuard.TapCheckResult.Block)
    }

    @Test
    fun verifyTapTargetAllowsUnchangedOrBlankCanvasTarget() {
        val same = ActionSafetyGuard.verifyTapTarget(
            x = 200,
            y = 300,
            plannedPackage = "com.example.app",
            plannedNodes = listOf(node(0, "Wi-Fi", 200, 300)),
            livePackage = "com.example.app",
            liveNodes = listOf(node(0, "Wi-Fi", 200, 305))
        )
        assertEquals(ActionSafetyGuard.TapCheckResult.Allow, same)

        val blank = ActionSafetyGuard.verifyTapTarget(
            x = 500,
            y = 800,
            plannedPackage = "com.example.paint",
            plannedNodes = emptyList(),
            livePackage = "com.example.paint",
            liveNodes = emptyList()
        )
        assertEquals(ActionSafetyGuard.TapCheckResult.Allow, blank)
    }

    @Test
    fun detectRiskyTapFlagsDestructiveAndFinancialButtonsOnly() {
        assertNotNull(ActionSafetyGuard.detectRiskyTapLabel(node(0, "Delete Account", 100, 100), AgentAction.Tap(100, 100)))
        assertNotNull(ActionSafetyGuard.detectRiskyTapLabel(node(0, "Pay Now", 100, 100), AgentAction.Tap(100, 100)))
        assertNotNull(ActionSafetyGuard.detectRiskyTapLabel(node(0, "Uninstall", 100, 100), AgentAction.Tap(100, 100)))
        assertNotNull(ActionSafetyGuard.detectRiskyTapLabel(node(0, "Log out", 100, 100), AgentAction.Tap(100, 100)))
        assertNotNull(ActionSafetyGuard.detectRiskyTapLabel(null, AgentAction.TapText("Factory reset")))

        assertNull(ActionSafetyGuard.detectRiskyTapLabel(node(0, "Search", 100, 100), AgentAction.Tap(100, 100)))
        assertNull(ActionSafetyGuard.detectRiskyTapLabel(node(0, "Order History", 100, 100), AgentAction.Tap(100, 100)))
        assertNull(ActionSafetyGuard.detectRiskyTapLabel(node(0, "Payment methods", 100, 100), AgentAction.Tap(100, 100)))
        assertNull(ActionSafetyGuard.detectRiskyTapLabel(node(0, "Backspace", 100, 100), AgentAction.Tap(100, 100)))
    }

    @Test
    fun autoBackTriggersOnUnexpectedAdRedirectButNotIntentionalOpen() {
        assertTrue(
            ActionSafetyGuard.shouldAutoBackOnUnexpectedApp(
                action = AgentAction.Tap(300, 400, reason = "Tap close icon"),
                beforePackage = "com.example.reader",
                afterPackage = "com.android.vending",
                goal = "Read next article in reader",
                ownPackageName = "com.ska.skypilot",
                afterAppLabel = "Play Store"
            )
        )
        // Intentional app launch from launcher should NOT auto-back
        assertFalse(
            ActionSafetyGuard.shouldAutoBackOnUnexpectedApp(
                action = AgentAction.Tap(300, 400, reason = "Tap YouTube icon"),
                beforePackage = "com.google.android.apps.nexuslauncher",
                afterPackage = "com.google.android.youtube",
                goal = "Open YouTube",
                ownPackageName = "com.ska.skypilot",
                afterAppLabel = "YouTube"
            )
        )
        // Intentional link/app mention should NOT auto-back
        assertFalse(
            ActionSafetyGuard.shouldAutoBackOnUnexpectedApp(
                action = AgentAction.Tap(300, 400, reason = "Open video in YouTube"),
                beforePackage = "com.whatsapp",
                afterPackage = "com.google.android.youtube",
                goal = "Check the YouTube video sent by Aman",
                ownPackageName = "com.ska.skypilot",
                afterAppLabel = "YouTube"
            )
        )
        // Permission dialog / system settings should NOT auto-back
        assertFalse(
            ActionSafetyGuard.shouldAutoBackOnUnexpectedApp(
                action = AgentAction.Tap(300, 400, reason = "Tap allow camera"),
                beforePackage = "com.example.app",
                afterPackage = "com.google.android.permissioncontroller",
                goal = "Take a photo",
                ownPackageName = "com.ska.skypilot"
            )
        )
        // Broad 'Open <app>' goal must NOT disable rollback for an unrelated ad redirect
        assertTrue(
            ActionSafetyGuard.shouldAutoBackOnUnexpectedApp(
                action = AgentAction.Tap(300, 400, reason = "Open menu"),
                beforePackage = "com.whatsapp",
                afterPackage = "com.android.vending",
                goal = "Open WhatsApp and message Aman",
                ownPackageName = "com.ska.skypilot",
                afterAppLabel = "Play Store"
            )
        )
        // Substring like 'display' should NOT match app label 'Play'
        assertTrue(
            ActionSafetyGuard.shouldAutoBackOnUnexpectedApp(
                action = AgentAction.Tap(300, 400, reason = "Adjust display brightness"),
                beforePackage = "com.example.video",
                afterPackage = "com.random.adapp",
                goal = "Fix display issue",
                ownPackageName = "com.ska.skypilot",
                afterAppLabel = "Play"
            )
        )
    }

    @Test
    fun riskyDeleteContainingSearchIsStillFlagged() {
        assertNotNull(
            ActionSafetyGuard.detectRiskyTapLabel(
                node(0, "Delete search history", 100, 100),
                AgentAction.Tap(100, 100)
            )
        )
        assertNull(
            ActionSafetyGuard.detectRiskyTapLabel(
                node(0, "Search", 100, 100),
                AgentAction.Tap(100, 100)
            )
        )
    }

    @Test
    fun riskyTapGuardWorksAcrossIndianLanguages() {
        val riskyLabels = listOf(
            "खाता हटाएँ",          // Hindi / Devanagari
            "भुगतान करें",          // Hindi
            "খরচ করুন / মুছে ফেলুন", // Bengali
            "ચૂકવણી કરો",          // Gujarati
            "ਲਾਗ ਆਉਟ",             // Punjabi
            "ପେମେଣ୍ଟ କରନ୍ତୁ",       // Odia
            "கணக்கை நீக்கு",        // Tamil
            "చెల్లించండి",           // Telugu
            "ಖಾತೆ ಅಳಿಸಿ",           // Kannada
            "അക്കൗണ്ട് ഇല്ലാതാക്കുക", // Malayalam
            "ادائیگی کریں",         // Urdu
            "ᱢᱮᱴᱟᱣ",                // Santali
            "ꯂꯧꯊꯣꯛ",               // Manipuri
            "paise bhejo"           // Hinglish
        )
        for (lbl in riskyLabels) {
            assertNotNull(
                "Expected risky flag for '$lbl'",
                ActionSafetyGuard.detectRiskyTapLabel(node(0, lbl, 100, 100), AgentAction.Tap(100, 100))
            )
        }
        assertNull(ActionSafetyGuard.detectRiskyTapLabel(node(0, "ऑर्डर इतिहास", 100, 100), AgentAction.Tap(100, 100)))
        assertNull(ActionSafetyGuard.detectRiskyTapLabel(node(0, "भेजें", 100, 100), AgentAction.Tap(100, 100)))

        // Non-Devanagari label shift must also be blocked in verifyTapTarget
        val tamilShift = ActionSafetyGuard.verifyTapTarget(
            x = 200,
            y = 300,
            plannedPackage = "com.example.app",
            plannedNodes = listOf(node(0, "அடுத்தது", 200, 300)),
            livePackage = "com.example.app",
            liveNodes = listOf(node(0, "கணக்கை நீக்கு", 200, 300))
        )
        assertTrue(tamilShift is ActionSafetyGuard.TapCheckResult.Block)
    }
}
