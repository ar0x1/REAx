package com.arq0n.android

import com.arq0n.android.service.HinglishIntentEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HinglishIntentEngineTest {
    private val sampleApps = listOf(
        HinglishIntentEngine.AppEntry("com.google.android.youtube", "YouTube"),
        HinglishIntentEngine.AppEntry("com.whatsapp", "WhatsApp"),
        HinglishIntentEngine.AppEntry("com.instagram.android", "Instagram"),
        HinglishIntentEngine.AppEntry("com.android.settings", "Settings"),
        HinglishIntentEngine.AppEntry("com.android.chrome", "Chrome"),
        HinglishIntentEngine.AppEntry("com.google.android.apps.youtube.music", "YT Music"),
    )

    @Test
    fun matchesEnglishBrokenEnglishHinglishAndHindiOpenCommands() {
        val cases = listOf(
            "open youtube" to "open \"YouTube\"",
            "yt khol" to "open \"YouTube\"",
            "bhai youtube chala de" to "open \"YouTube\"",
            "opn youtub please" to "open \"YouTube\"",
            "यूट्यूब खोलो" to "open \"YouTube\"",
            "watsap open kr" to "open \"WhatsApp\"",
            "व्हाट्सएप चलाओ" to "open \"WhatsApp\"",
            "insta nikal de" to "open \"Instagram\"",
            "setings dikha" to "open \"Settings\"",
            "chrome kholo" to "open \"Chrome\"",
        )
        for ((input, expected) in cases) {
            val match = HinglishIntentEngine.matchDirectAction(input, sampleApps, 1080, 2400)
            assertNotNull("Expected match for: $input", match)
            assertEquals("Input: $input", listOf(expected), match!!.commandLines)
        }
    }

    @Test
    fun matchesNavigationAndScrollInHinglishAndHindi() {
        assertEquals(
            listOf("press back"),
            HinglishIntentEngine.matchDirectAction("piche ja", sampleApps, 1080, 2400)?.commandLines,
        )
        assertEquals(
            listOf("press back"),
            HinglishIntentEngine.matchDirectAction("वापस जाओ", sampleApps, 1080, 2400)?.commandLines,
        )
        assertEquals(
            listOf("press home"),
            HinglishIntentEngine.matchDirectAction("home", sampleApps, 1080, 2400)?.commandLines,
        )
        assertEquals(
            listOf("press notifications"),
            HinglishIntentEngine.matchDirectAction("notifications dikha", sampleApps, 1080, 2400)?.commandLines,
        )
        val down = HinglishIntentEngine.matchDirectAction("thoda neeche kar", sampleApps, 1080, 2400)
        assertNotNull(down)
        assertTrue(down!!.commandLines.first().startsWith("scroll "))
        assertTrue(down.commandLines.first().endsWith(" 1008"))
        val up = HinglishIntentEngine.matchDirectAction("ऊपर करो", sampleApps, 1080, 2400)
        assertNotNull(up)
        assertTrue(up!!.commandLines.first().contains("-1008"))
    }

    @Test
    fun sendsQuestionsAndNormalChatToQwen3InsteadOfTriggeringActions() {
        assertNull(HinglishIntentEngine.matchDirectAction("hi kaise ho", sampleApps, 1080, 2400))
        assertNull(HinglishIntentEngine.matchDirectAction("tell me a story", sampleApps, 1080, 2400))
        assertNull(HinglishIntentEngine.matchDirectAction("youtube kya hai?", sampleApps, 1080, 2400))
        assertNull(HinglishIntentEngine.matchDirectAction("how to open settings?", sampleApps, 1080, 2400))
    }

    @Test
    fun detectsOnScreenActionCues() {
        assertTrue(HinglishIntentEngine.looksLikeOnScreenAction("send button dabao"))
        assertTrue(HinglishIntentEngine.looksLikeOnScreenAction("hello likho"))
        assertTrue(HinglishIntentEngine.looksLikeOnScreenAction("tap Search"))
    }
}
