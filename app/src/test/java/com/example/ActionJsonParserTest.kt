package com.example

import com.example.model.ActionHistoryEntry
import com.example.model.AgentAction
import com.example.model.AnnotationShape
import com.example.model.ScrollDirection
import com.example.network.ActionJsonParser
import com.example.network.ByokAiClient
import com.example.network.ParseResult
import com.example.network.PromptBuilder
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
            "https://generativelanguage.googleapis.com/v1beta/models/gemini-2.5-flash:generateContent",
            client.buildGeminiUrl("https://generativelanguage.googleapis.com/v1beta/", "gemini-2.5-flash")
        )
    }
}
