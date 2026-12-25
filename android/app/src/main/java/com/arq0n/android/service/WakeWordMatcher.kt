package com.arq0n.android.service

/**
 * Phonetic wake-word matcher for ARQ0N (pronounced **"aar kon"**).
 *
 * Speech recognizers rarely transcribe the stylized brand spelling `ARQ0N`; they emit
 * phonetic spellings like `arkon`, `arcon`, `aar kon`, `r con`, `our con`, or Devanagari
 * `आरकोन` / `आर कॉन`. This matcher checks both single-token and adjacent two-token forms,
 * allows optional greetings (`hey`, `oye`, `sun`), and returns any trailing command spoken
 * in the same breath (e.g. `"aar kon youtube khol"` -> `"youtube khol"`).
 */
object WakeWordMatcher {

    data class WakeMatch(
        val matched: Boolean,
        val matchedPhrase: String = "",
        val trailingCommand: String = "",
    )

    private val GREETINGS = setOf(
        "hey", "hi", "hello", "oye", "oy", "oi", "ok", "okay", "sun", "suno", "are", "arre",
        "हे", "ओये", "ओय", "सुन", "सुनो", "हेलो", "हाय",
    )

    private val EXACT_SINGLE_TOKENS = setOf(
        "arq0n", "arqon", "arkon", "arcon", "aarkon", "aarcon",
        "arkone", "arkown", "arcan", "arkan", "arcone", "archon",
        "rkon", "rcon", "orkon", "orcon", "ourcon", "aurkon",
        "arkhon", "arkoon", "arcoon", "arcoin",
        "आरकोन", "आरकॉन", "अर्कोन", "आरकन", "आर्कॉन", "अरकोन",
    )

    private val EXACT_BIGRAMS = setOf(
        "aar kon", "ar kon", "aar con", "ar con", "r kon", "r con",
        "our con", "our kon", "are con", "are kon", "air con", "or con",
        "aar korn", "ar korn", "r q0n", "ar qon",
        "आर कोन", "आर कॉन", "आर कन", "अर् कोन", "आर् कॉन",
    )

    // Canonical ASCII targets for Levenshtein <= 1 fuzzy match on tokens length 5..7
    private val FUZZY_TARGETS = listOf("arkon", "arcon", "arqon")

    private val PUNCT_REGEX = Regex("[.,!?;:\"'`~()\\[\\]{}।]+")
    private val SPACE_REGEX = Regex("\\s+")

    fun match(rawTranscript: String): WakeMatch {
        val cleaned = rawTranscript
            .trim()
            .lowercase()
            .replace(PUNCT_REGEX, " ")
            .replace(SPACE_REGEX, " ")
            .trim()
        if (cleaned.isEmpty()) return WakeMatch(false)

        val tokens = cleaned.split(" ")
        // Only scan the opening window so normal mid-sentence chatter never triggers the avatar
        val maxStart = (tokens.size - 1).coerceAtMost(3)
        var i = 0
        while (i <= maxStart) {
            val tok = tokens[i]
            if (tok in GREETINGS && i < maxStart) {
                i++
                continue
            }

            // 1. Two-token exact phonetic check ("aar kon", "r con", "आर कॉन")
            if (i + 1 < tokens.size) {
                val bigram = "$tok ${tokens[i + 1]}"
                if (bigram in EXACT_BIGRAMS) {
                    val trailing = tokens.drop(i + 2).joinToString(" ").trim()
                    return WakeMatch(true, bigram, trailing)
                }
            }

            // 2. Single-token exact phonetic check ("arkon", "arcon", "आरकोन")
            if (tok in EXACT_SINGLE_TOKENS) {
                val trailing = tokens.drop(i + 1).joinToString(" ").trim()
                return WakeMatch(true, tok, trailing)
            }

            // 3. Tight fuzzy match (edit distance 1) for slightly misheard single tokens
            if (tok.length in 5..7 && tok.all { it in 'a'..'z' }) {
                if (FUZZY_TARGETS.any { levenshtein(tok, it) <= 1 }) {
                    val trailing = tokens.drop(i + 1).joinToString(" ").trim()
                    return WakeMatch(true, tok, trailing)
                }
            }

            // Allow one filler word after greeting? Otherwise stop scanning deep into sentences.
            if (i >= 1) break
            i++
        }

        return WakeMatch(false)
    }

    internal fun levenshtein(a: String, b: String): Int {
        if (a == b) return 0
        if (a.isEmpty()) return b.length
        if (b.isEmpty()) return a.length
        var prev = IntArray(b.length + 1) { it }
        var curr = IntArray(b.length + 1)
        for (i in 1..a.length) {
            curr[0] = i
            for (j in 1..b.length) {
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                curr[j] = minOf(
                    curr[j - 1] + 1,
                    prev[j] + 1,
                    prev[j - 1] + cost,
                )
            }
            val tmp = prev
            prev = curr
            curr = tmp
        }
        return prev[b.length]
    }
}
