package com.arq0n.android

import com.arq0n.android.service.WakeWordMatcher
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WakeWordMatcherTest {

    @Test
    fun matchesPhoneticEnglishAndHinglishPronunciations() {
        val phrases = listOf(
            "arkon",
            "arcon",
            "aar kon",
            "Ar Kon!",
            "Hey Arkon",
            "Oye arcon",
            "Sun aar kon",
            "r kon",
            "our con",
            "arq0n",
            "archon",
        )
        for (p in phrases) {
            val res = WakeWordMatcher.match(p)
            assertTrue("Expected wake match for '$p'", res.matched)
        }
    }

    @Test
    fun matchesDevanagariPronunciationsAndExtractsTrailingCommand() {
        val r1 = WakeWordMatcher.match("आरकोन यूट्यूब खोलो")
        assertTrue(r1.matched)
        assertEquals("यूट्यूब खोलो", r1.trailingCommand)

        val r2 = WakeWordMatcher.match("ओये आर कॉन")
        assertTrue(r2.matched)
        assertEquals("", r2.trailingCommand)

        val r3 = WakeWordMatcher.match("Hey aar kon open youtube")
        assertTrue(r3.matched)
        assertEquals("open youtube", r3.trailingCommand)
    }

    @Test
    fun ignoresUnrelatedNormalSpeech() {
        val negatives = listOf(
            "open youtube",
            "tell me a story about cats and dogs",
            "chai aur biscuit ki kahani sunao",
            "kal subah alarm lagao",
            "what is the weather today",
            "I think we should go to the park",
            "",
        )
        for (n in negatives) {
            assertFalse("Should NOT wake on '$n'", WakeWordMatcher.match(n).matched)
        }
    }
}
