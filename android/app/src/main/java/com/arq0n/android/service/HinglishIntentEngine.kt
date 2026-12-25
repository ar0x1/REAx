package com.arq0n.android.service

import kotlin.math.abs
import kotlin.math.min

/**
 * Layer 1 ultra-fast (~1–5 ms) offline intent matcher supporting:
 * - Raw English, broken/typo English ("open yt", "opn youtub", "setings")
 * - Hinglish ("youtube khol do", "watsap chala de", "thoda neeche kar", "piche ja")
 * - Devanagari Hindi ("यूट्यूब खोलो", "नीचे करो", "पीछे जाओ", "होम")
 *
 * Pure Kotlin (no Android Context dependency) so it is 100% JVM unit-testable.
 */
object HinglishIntentEngine {

    data class AppEntry(val packageName: String, val label: String)

    data class DirectMatch(
        val commandLines: List<String>,
        val spokenReply: String,
        val matchedVerb: String,
    )

    private val OPEN_VERBS = setOf(
        "open", "opn", "opne", "launch", "start", "run",
        "khol", "kholo", "kholna", "kholdo", "kholde",
        "chala", "chalao", "chalado", "chalade",
        "nikal", "nikalo", "nikaal", "nikaalo",
        "dikha", "dikhao", "kolo", "khool", "khul",
        "kr", "kar", "karo", "kardo", "karde",
        "खोल", "खोलो", "चला", "चलाओ", "निकालो", "दिखाओ", "ओपन", "चालू",
    )

    private val OPEN_STRONG_VERBS = setOf(
        "open", "opn", "opne", "launch", "start",
        "khol", "kholo", "kholna", "kholdo", "kholde",
        "chala", "chalao", "chalado", "chalade",
        "nikal", "nikalo", "nikaal", "nikaalo",
        "kolo", "khool", "khul",
        "खोल", "खोलो", "चला", "चलाओ", "निकालो", "ओपन",
    )

    private val FILLER_WORDS = setOf(
        "please", "pls", "plz", "bro", "bhai", "yaar", "yar", "arre", "are", "zara", "jara",
        "thoda", "ek", "baar", "bar", "app", "application", "wala", "wali", "ko", "ka", "ki", "ke",
        "me", "mein", "mera", "mere", "meri", "the", "my", "to", "for", "do", "de", "kar", "kr",
        "karo", "kardo", "karde", "de na", "na", "abhi", "jaldi", "fast", "krdo", "krde",
        "प्लीज", "भाई", "यार", "जरा", "थोड़ा", "ऐप", "को", "करो", "कर", "दो", "दे",
    )

    // Common short aliases & Hinglish/Devanagari spellings -> normalized target search names
    private val APP_ALIASES: Map<String, List<String>> = mapOf(
        "yt" to listOf("youtube"),
        "utube" to listOf("youtube"),
        "youtub" to listOf("youtube"),
        "youtbe" to listOf("youtube"),
        "yutube" to listOf("youtube"),
        "यूट्यूब" to listOf("youtube"),
        "ytmusic" to listOf("yt music", "youtube music"),
        "ytm" to listOf("yt music", "youtube music"),
        "wa" to listOf("whatsapp"),
        "wp" to listOf("whatsapp"),
        "watsap" to listOf("whatsapp"),
        "watsapp" to listOf("whatsapp"),
        "whatsap" to listOf("whatsapp"),
        "whatsup" to listOf("whatsapp"),
        "whats app" to listOf("whatsapp"),
        "व्हाट्सएप" to listOf("whatsapp"),
        "व्हाट्सऐप" to listOf("whatsapp"),
        "ig" to listOf("instagram"),
        "insta" to listOf("instagram"),
        "instgram" to listOf("instagram"),
        "instagrm" to listOf("instagram"),
        "इंस्टा" to listOf("instagram"),
        "इंस्टाग्राम" to listOf("instagram"),
        "fb" to listOf("facebook"),
        "fbook" to listOf("facebook"),
        "facebok" to listOf("facebook"),
        "फेसबुक" to listOf("facebook"),
        "tg" to listOf("telegram"),
        "tele" to listOf("telegram"),
        "teligram" to listOf("telegram"),
        "cam" to listOf("camera"),
        "camra" to listOf("camera"),
        "foto" to listOf("camera", "photos"),
        "कैमरा" to listOf("camera"),
        "sett" to listOf("settings"),
        "seting" to listOf("settings"),
        "setings" to listOf("settings"),
        "setting" to listOf("settings"),
        "सेटिंग" to listOf("settings"),
        "सेटिंग्स" to listOf("settings"),
        "chr" to listOf("chrome"),
        "crome" to listOf("chrome"),
        "chrom" to listOf("chrome"),
        "browser" to listOf("chrome", "browser"),
        "क्रोम" to listOf("chrome"),
        "calc" to listOf("calculator"),
        "calci" to listOf("calculator"),
        "calculater" to listOf("calculator"),
        "कैलकुलेटर" to listOf("calculator"),
        "cal" to listOf("calendar"),
        "calender" to listOf("calendar"),
        "gpay" to listOf("gpay", "google pay"),
        "pay" to listOf("google pay", "paytm", "phonepe"),
        "paytm" to listOf("paytm"),
        "phonepe" to listOf("phonepe"),
        "phonepay" to listOf("phonepe"),
        "map" to listOf("maps", "google maps"),
        "gmap" to listOf("maps", "google maps"),
        "gmaps" to listOf("maps", "google maps"),
        "मैप" to listOf("maps"),
        "play" to listOf("play store"),
        "playstore" to listOf("play store"),
        "clock" to listOf("clock"),
        "alarm" to listOf("clock", "alarm"),
        "अलार्म" to listOf("clock"),
        "file" to listOf("files", "file manager"),
        "files" to listOf("files", "file manager"),
        "msg" to listOf("messages", "messaging"),
        "sms" to listOf("messages", "messaging"),
        "message" to listOf("messages", "messaging"),
        "मैसेज" to listOf("messages"),
        "call" to listOf("phone", "dialer", "contacts"),
        "dial" to listOf("phone", "dialer"),
        "phone" to listOf("phone", "dialer"),
        "dialer" to listOf("phone", "dialer"),
        "फोन" to listOf("phone"),
        "gallery" to listOf("gallery", "photos"),
        "gellery" to listOf("gallery", "photos"),
        "photo" to listOf("photos", "gallery"),
        "photos" to listOf("photos", "gallery"),
        "फोटो" to listOf("photos", "gallery"),
        "गैलरी" to listOf("gallery", "photos"),
        "spoty" to listOf("spotify"),
        "spotfy" to listOf("spotify"),
        "netflx" to listOf("netflix"),
        "gmail" to listOf("gmail", "mail"),
        "mail" to listOf("gmail", "mail"),
        "ईमेल" to listOf("gmail", "mail"),
    )

    private val ON_SCREEN_ACTION_CUE = Regex(
        """\b(tap|click|press|hit|type|write|enter|input|select|toggle|turn\s+on|turn\s+off|enable|disable|highlight|search|dabao|daba|dabade|daba\s+de|likho|likh|likhde|likh\s+do|chalu|band|बंद|चालू|दबाओ|दबा|लिखो|लिख|सर्च)\b""",
        RegexOption.IGNORE_CASE,
    )

    private val QUESTION_ENDING_WORDS = setOf(
        "kya", "kaise", "kyu", "kyon", "kaun", "kab", "kahan",
        "what", "why", "how", "who", "when", "where", "which", "explain", "meaning",
    )

    fun looksLikeOnScreenAction(text: String): Boolean {
        val t = text.trim()
        if (t.isEmpty() || t.endsWith("?")) return false
        return ON_SCREEN_ACTION_CUE.containsMatchIn(t)
    }

    /**
     * Attempts instant deterministic matching for open-app, navigation, and scroll commands
     * across English, Hinglish, Hindi (Devanagari), and typo-heavy raw voice input.
     * Returns null when the input should be handled by Qwen3 (chat/understanding) or Needle 3 (screen actions).
     */
    fun matchDirectAction(
        rawInput: String,
        installedApps: List<AppEntry>,
        frameW: Int,
        frameH: Int,
    ): DirectMatch? {
        val trimmed = rawInput.trim()
        if (trimmed.isEmpty()) return null
        val lower = trimmed.lowercase()
        val tokens = tokenize(lower)
        if (tokens.isEmpty()) return null

        // Questions like "youtube kya hai?" or "how to open settings?" must go to Qwen3 chat!
        if (trimmed.endsWith("?") || (tokens.size >= 3 && tokens.any { it in QUESTION_ENDING_WORDS } && !tokens.any { it in OPEN_STRONG_VERBS && it == tokens.first() })) {
            val isPureQuestion = tokens.any { it in setOf("kya", "kyu", "kyon", "kaise", "what", "why", "how", "who", "meaning", "explain") }
            if (isPureQuestion) return null
        }

        // 1. Navigation commands (English + Hinglish + Hindi)
        matchNavigation(tokens)?.let { return it }

        // 2. Scroll / swipe commands (English + Hinglish + Hindi)
        matchScroll(tokens, frameW, frameH)?.let { return it }

        // 3. Open app commands (word-order independent, aliases, fuzzy matching)
        matchOpenApp(lower, tokens, installedApps)?.let { return it }

        return null
    }

    private fun matchNavigation(tokens: List<String>): DirectMatch? {
        // Keep tight so long sentences like "back in 2020 what happened" don't misfire.
        val meaningful = tokens.filterNot { it in FILLER_WORDS }
        if (meaningful.isEmpty() || meaningful.size > 3) return null
        val joined = meaningful.joinToString(" ")

        return when {
            meaningful.any { it in setOf("back", "piche", "peeche", "wapas", "vapas", "पीछे", "वापस") } &&
                meaningful.all { it in setOf("go", "back", "piche", "peeche", "wapas", "vapas", "ja", "jao", "jaye", "chalo", "आ", "जा", "जाओ", "पीछे", "वापस") } ->
                DirectMatch(listOf("press back"), "Went back", "nav_back")

            meaningful.any { it in setOf("home", "ghar", "होम") } &&
                meaningful.all { it in setOf("go", "home", "ghar", "screen", "ja", "jao", "chalo", "pe", "par", "होम") } ->
                DirectMatch(listOf("press home"), "Went home", "nav_home")

            joined in setOf("recents", "recent", "recent apps", "all apps", "recent app") ->
                DirectMatch(listOf("press recents"), "Opened recents", "nav_recents")

            meaningful.any { it in setOf("notification", "notifications", "notif", "नोटिफिकेशन") } &&
                meaningful.size <= 2 ->
                DirectMatch(listOf("press notifications"), "Opened notifications", "nav_notifications")

            else -> null
        }
    }

    private fun matchScroll(tokens: List<String>, frameW: Int, frameH: Int): DirectMatch? {
        val meaningful = tokens.filterNot { it in FILLER_WORDS }
        if (meaningful.isEmpty() || meaningful.size > 3) return null
        val allowedExtras = setOf("scroll", "swipe", "slide", "move", "page", "screen", "जा", "जाओ", "करो")

        val cx = (frameW / 2).coerceAtLeast(1)
        val cy = (frameH / 2).coerceAtLeast(1)
        val dy = (frameH * 0.42).toInt().coerceAtLeast(240)
        val dx = (frameW * 0.55).toInt().coerceAtLeast(240)

        val downWords = setOf("down", "neeche", "niche", "nichhe", "neche", "नीचे")
        val upWords = setOf("up", "upar", "oopar", "uper", "ऊपर")
        val leftWords = setOf("left", "baaye", "baye", "bayen", "बाएं")
        val rightWords = setOf("right", "daaye", "daye", "dayen", "दाएं")

        return when {
            meaningful.any { it in downWords } && meaningful.all { it in downWords || it in allowedExtras } ->
                DirectMatch(listOf("scroll $cx $cy 0 $dy"), "Scrolled down", "scroll_down")
            meaningful.any { it in upWords } && meaningful.all { it in upWords || it in allowedExtras } ->
                DirectMatch(listOf("scroll $cx $cy 0 -$dy"), "Scrolled up", "scroll_up")
            meaningful.any { it in leftWords } && meaningful.all { it in leftWords || it in allowedExtras } ->
                DirectMatch(listOf("scroll $cx $cy -$dx 0"), "Scrolled left", "scroll_left")
            meaningful.any { it in rightWords } && meaningful.all { it in rightWords || it in allowedExtras } ->
                DirectMatch(listOf("scroll $cx $cy $dx 0"), "Scrolled right", "scroll_right")
            else -> null
        }
    }

    private fun matchOpenApp(lower: String, tokens: List<String>, installedApps: List<AppEntry>): DirectMatch? {
        val hasOpenVerb = tokens.any { it in OPEN_STRONG_VERBS } ||
            (tokens.any { it in OPEN_VERBS } && tokens.size <= 4)
        if (!hasOpenVerb) return null

        // Strip open verbs & Hinglish filler words to isolate the app name (word-order independent!).
        val candidateTokens = tokens.filterNot { it in OPEN_VERBS || it in FILLER_WORDS }
        if (candidateTokens.isEmpty()) return null

        val rawCandidate = candidateTokens.joinToString(" ").trim()
        val compactCandidate = candidateTokens.joinToString("").trim()

        // Expand known aliases (e.g. "yt" -> ["youtube"], "watsap" -> ["whatsapp"], "यूट्यूब" -> ["youtube"])
        val searchQueries = linkedSetOf<String>()
        APP_ALIASES[rawCandidate]?.let { searchQueries.addAll(it) }
        APP_ALIASES[compactCandidate]?.let { searchQueries.addAll(it) }
        for (tok in candidateTokens) {
            APP_ALIASES[tok]?.let { searchQueries.addAll(it) }
        }
        searchQueries.add(rawCandidate)
        if (compactCandidate != rawCandidate) searchQueries.add(compactCandidate)

        val resolved = findBestAppMatch(searchQueries, installedApps)
        if (resolved != null) {
            val safeLabel = resolved.label.replace("\\", "\\\\").replace("\"", "\\\"")
            return DirectMatch(
                commandLines = listOf("open \"$safeLabel\""),
                spokenReply = "Opened ${resolved.label}",
                matchedVerb = "open_app",
            )
        }

        // If user used an explicit strong open verb + short target, still return open command with best alias
        // so Arq0nSessionClient can report an honest "app not installed" instead of silently falling to chat!
        if (tokens.any { it in OPEN_STRONG_VERBS } && candidateTokens.size <= 3) {
            val targetName = searchQueries.first().replaceFirstChar { it.uppercaseChar() }
            val safeTarget = targetName.replace("\\", "\\\\").replace("\"", "\\\"")
            return DirectMatch(
                commandLines = listOf("open \"$safeTarget\""),
                spokenReply = "Opened $targetName",
                matchedVerb = "open_app_raw",
            )
        }
        return null
    }

    fun findBestAppMatch(candidates: Iterable<String>, installedApps: List<AppEntry>): AppEntry? {
        if (installedApps.isEmpty()) return null

        // 1. Exact normalized match
        for (q in candidates) {
            val nq = normalizeAlphaNum(q)
            if (nq.isEmpty()) continue
            installedApps.firstOrNull { normalizeAlphaNum(it.label) == nq }?.let { return it }
        }

        // 2. Contains / startsWith match (prefer shorter exact-ish label like "YouTube" over "YouTube Music")
        for (q in candidates) {
            val nq = normalizeAlphaNum(q)
            if (nq.length < 2) continue
            val hits = installedApps.filter { normalizeAlphaNum(it.label).contains(nq) }
            if (hits.isNotEmpty()) {
                return hits.minByOrNull { abs(normalizeAlphaNum(it.label).length - nq.length) }
            }
        }

        // 3. Fuzzy Levenshtein match for typos ("youtbe", "watsap", "instgram", "setings")
        var best: AppEntry? = null
        var bestDist = Int.MAX_VALUE
        for (q in candidates) {
            val nq = normalizeAlphaNum(q)
            if (nq.length < 4) continue
            val maxAllowed = if (nq.length >= 7) 2 else 1
            for (app in installedApps) {
                val nl = normalizeAlphaNum(app.label)
                if (nl.isEmpty() || abs(nl.length - nq.length) > maxAllowed) continue
                val d = levenshtein(nq, nl)
                if (d <= maxAllowed && d < bestDist) {
                    bestDist = d
                    best = app
                }
            }
        }
        return best
    }

    private fun tokenize(text: String): List<String> =
        text.split(Regex("""[\s,.!?;:'"`\-_/()]+"""))
            .map { it.trim() }
            .filter { it.isNotEmpty() }

    private fun normalizeAlphaNum(text: String): String =
        text.lowercase().filter { it.isLetterOrDigit() }

    private fun levenshtein(a: String, b: String): Int {
        if (a == b) return 0
        if (a.isEmpty()) return b.length
        if (b.isEmpty()) return a.length
        val prev = IntArray(b.length + 1) { it }
        val curr = IntArray(b.length + 1)
        for (i in a.indices) {
            curr[0] = i + 1
            for (j in b.indices) {
                val cost = if (a[i] == b[j]) 0 else 1
                curr[j + 1] = min(min(curr[j] + 1, prev[j + 1] + 1), prev[j] + cost)
            }
            for (j in prev.indices) prev[j] = curr[j]
        }
        return prev[b.length]
    }
}
