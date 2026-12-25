package com.arq0n.android.protocol

/**
 * Pure-Kotlin offline planner (zero network, zero Android deps — fully JVM-testable).
 *
 * Turns natural user requests + live UI element tables + installed app names
 * into exact ARQ0N line commands (`press #N`, `type #N "..."`, `scroll ...`,
 * `open "..."`, `press back`, `box X Y W H`, `answer "..."`, `say "..."`).
 */
object OnDevicePlanner {

    data class AppCandidate(
        val packageName: String,
        val label: String,
    )

    data class PlanResult(
        val lines: List<String>,
        val summary: String,
        val needsRescanAfter: Boolean = false,
        val suggestedRoutine: RoutinePlan? = null,
    )

    private val STEP_SPLIT_REGEX = Regex(
        """\s*(?:;|,\s*(?:then|phir|fir|aur)\s+|\s+(?:and\s+then|then|uske\s+baad|iske\s+baad|phir|fir|उसके\s+बाद|इसके\s+बाद|फिर)\s+)\s*""",
        RegexOption.IGNORE_CASE,
    )
    private val SOFT_CONJUNCTION_SPLIT = Regex("""\s+(?:and|aur|और)\s+""", RegexOption.IGNORE_CASE)
    private val STEP_ACTION_CUE = Regex(
        """\b(open|opn|launch|start|khol|kholo|kholdo|kholde|chala|chalao|nikal|nikalo|dikha|dikhao|tap|click|press|hit|type|write|enter|input|search|toggle|turn\s+on|turn\s+off|enable|disable|scroll|swipe|down|up|left|right|back|home|recents|notifications|neeche|niche|upar|piche|peeche|wapas|vapas|dabao|daba|likho|likh|band|chalu)\b|(?:खोल|खोलो|चला|चलाओ|निकालो|दिखाओ|दबाओ|दबा|लिखो|लिख|नीचे|ऊपर|पीछे|वापस|होम|बंद|चालू|सर्च|नोटिफिकेशन)""",
        RegexOption.IGNORE_CASE,
    )
    private val STOP_WORDS = setOf(
        "the", "a", "an", "to", "on", "at", "in", "into", "for", "button", "icon",
        "tab", "option", "item", "field", "box", "input", "please", "can", "you", "me",
    )

    /**
     * Splits chained English, Hinglish, and Hindi multi-step requests such as:
     * - "open settings and then tap wifi"
     * - "yt khol phir neeche kar uske baad back ja"
     * - "youtube khol aur scroll down"
     * Preserves normal chat phrases like "tell me about cats and dogs" intact.
     */
    fun splitSteps(raw: String): List<String> {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return emptyList()

        val hardParts = trimmed
            .split(STEP_SPLIT_REGEX)
            .map { it.trim() }
            .filter { it.isNotEmpty() }

        val out = mutableListOf<String>()
        for (part in hardParts) {
            // Split on "and" / "aur" / "और" only when both sides contain real action cues.
            val softParts = part.split(SOFT_CONJUNCTION_SPLIT)
            if (softParts.size > 1 && softParts.all { it.trim().isNotEmpty() && STEP_ACTION_CUE.containsMatchIn(it) }) {
                out.addAll(softParts.map { it.trim() })
            } else {
                out.add(part)
            }
        }
        return out.ifEmpty { listOf(trimmed) }
    }

    /**
     * Plans a single step against the live Accessibility element table and installed apps.
     */
    fun planStep(
        request: String,
        mode: SessionMode,
        elements: List<AXElementInfo>,
        installedApps: List<AppCandidate>,
        frameWidth: Int,
        frameHeight: Int,
        targetPackage: String? = null,
    ): PlanResult {
        val text = request.trim()
        val lower = text.lowercase()

        if (text.isEmpty()) {
            return PlanResult(emptyList(), "Empty request")
        }

        // Clear drawings
        if (lower == "clear" || lower.contains("clear draw") || lower.contains("clear screen") || lower.contains("erase all")) {
            return PlanResult(listOf("clear", "say \"Cleared overlay drawings.\""), "Cleared overlays")
        }

        // Hardware / global navigation
        when {
            lower in setOf("back", "go back", "navigate back") ->
                return PlanResult(listOf("press back", "say \"Going back.\""), "Back")
            lower in setOf("home", "go home", "home screen") ->
                return PlanResult(listOf("press home", "say \"Going home.\""), "Home")
            lower in setOf("recents", "recent apps", "app switcher", "switch app") ->
                return PlanResult(listOf("press recents", "say \"Opening recent apps.\""), "Recents")
            lower in setOf("notifications", "open notifications", "notification shade", "pull down notifications") ->
                return PlanResult(listOf("press notifications", "say \"Opening notifications.\""), "Notifications")
        }

        // Scrolling / swiping
        val scrollMatch = detectScroll(lower, frameWidth, frameHeight)
        if (scrollMatch != null) return scrollMatch

        // App launching: "open X", "launch X", "start X"
        val openPrefix = listOf("open ", "launch ", "start ").firstOrNull { lower.startsWith(it) }
        if (openPrefix != null) {
            val rawTarget = text.substring(openPrefix.length).trim().removeSurrounding("\"").removeSuffix(" app").trim()
            val app = findBestApp(rawTarget, installedApps)
            if (app != null) {
                return PlanResult(
                    lines = listOf("open \"${escapeQuotes(app.label)}\"", "say \"Opening ${escapeQuotes(app.label)}.\""),
                    summary = "Open ${app.label}",
                    needsRescanAfter = true,
                )
            }
            // No matching app — maybe it's an on-screen item like "open Wi-Fi" or "open menu"
            val el = findBestElement(rawTarget, elements, preferEditable = false)
            if (el != null && el.n != null) {
                return elementPlan(el, mode, "tap", null, targetPackage, text)
            }
            return PlanResult(
                lines = listOf("say \"Couldn't find an app or button matching '${escapeQuotes(rawTarget)}'.\""),
                summary = "Not found: $rawTarget",
            )
        }

        // Inspect / list what's on screen
        if (lower.contains("what's on screen") || lower.contains("whats on screen") ||
            lower.contains("show buttons") || lower.contains("list elements") || lower == "scan"
        ) {
            return summarizeScreen(elements, mode)
        }

        // Typing / searching: "search for X", "search X", "type X into Y", "enter X"
        val typePlan = detectTypeOrSearch(text, lower, elements, mode)
        if (typePlan != null) return typePlan

        // Guide / locate: "where is X", "find X", "highlight X", "show me X", "point to X"
        val guidePrefixes = listOf("where is ", "find ", "highlight ", "show me ", "show ", "point to ", "point at ", "locate ", "circle ")
        val gPrefix = guidePrefixes.firstOrNull { lower.startsWith(it) }
        if (gPrefix != null) {
            val query = text.substring(gPrefix.length).trim().removeSurrounding("\"")
            val el = findBestElement(query, elements, preferEditable = false)
            return if (el != null) {
                highlightElement(el, "Found: ${elementDisplayName(el)}")
            } else {
                PlanResult(
                    lines = listOf("say \"Couldn't find '${escapeQuotes(query)}' on the current screen.\""),
                    summary = "Not on screen: $query",
                )
            }
        }

        // Direct tap / click / press: "tap X", "click X", "press X", "hit X", or bare label
        val tapPrefixes = listOf("tap ", "click ", "press ", "hit ", "select ", "choose ")
        val tPrefix = tapPrefixes.firstOrNull { lower.startsWith(it) }
        val query = if (tPrefix != null) text.substring(tPrefix.length).trim().removeSurrounding("\"") else text
        val el = findBestElement(query, elements, preferEditable = false)
        if (el != null && el.n != null) {
            return elementPlan(el, mode, "tap", null, targetPackage, text)
        }

        // Last resort: check if bare phrase matches an app name
        val bareApp = findBestApp(text, installedApps)
        if (bareApp != null) {
            return PlanResult(
                lines = listOf("open \"${escapeQuotes(bareApp.label)}\"", "say \"Opening ${escapeQuotes(bareApp.label)}.\""),
                summary = "Open ${bareApp.label}",
                needsRescanAfter = true,
            )
        }

        return PlanResult(
            lines = listOf(
                "answer \"Offline Brain\\nCouldn't match '${escapeQuotes(text)}' on this screen (${elements.size} elements scanned).\\nTry: 'open <app>', 'tap <button>', 'search <query>', 'scroll down', 'where is <item>', or 'what's on screen'.\"",
                "say \"Couldn't match that on screen. Try naming a visible button or app.\"",
            ),
            summary = "No match",
        )
    }

    /**
     * Resolves a saved [RoutinePlan] step against the live element table using role + label
     * (never stale coordinates or old element numbers).
     */
    fun resolveRoutineStep(
        step: RoutineStep,
        originalRequestWords: List<String>,
        elements: List<AXElementInfo>,
    ): String? {
        if (step.action == "plan") return null
        val targetLabel = step.label ?: return null
        val roleFilter = step.role?.lowercase()
        val candidates = elements.filter { el ->
            el.role != "secure_text_field" &&
                (roleFilter == null || el.role.equals(roleFilter, ignoreCase = true) ||
                    (roleFilter == "button" && el.enabled != false))
        }
        val best = findBestElement(targetLabel, candidates, preferEditable = (step.action == "type"))
            ?: return null
        val n = best.n ?: return null
        return when (step.action) {
            "press" -> "press #$n"
            "focus" -> "focus #$n"
            "type" -> {
                val wordIdx = (step.word ?: return null) - 1
                val word = originalRequestWords.getOrNull(wordIdx) ?: return null
                "type #$n \"${escapeQuotes(word)}\""
            }
            else -> null
        }
    }

    /**
     * Formats a compact prompt-friendly screen summary for an optional loopback local LLM.
     */
    fun formatElementPrompt(elements: List<AXElementInfo>, maxItems: Int = 45): String {
        if (elements.isEmpty()) return "(no interactive elements detected)"
        return elements.take(maxItems).joinToString("\n") { el ->
            val name = if (el.role == "secure_text_field") "[PASSWORD HIDDEN]" else elementDisplayName(el)
            val state = if (el.enabled == false) " [disabled]" else ""
            "#${el.n ?: "?"} ${el.role} \"$name\"$state (${el.x},${el.y},${el.w}x${el.h})"
        }
    }

    fun findBestApp(query: String, apps: List<AppCandidate>): AppCandidate? {
        val q = query.trim().lowercase()
        if (q.isEmpty()) return null
        return apps
            .map { it to scoreText(q, it.label.lowercase()) }
            .filter { it.second >= 60 }
            .maxByOrNull { it.second }
            ?.first
    }

    fun findBestElement(
        query: String,
        elements: List<AXElementInfo>,
        preferEditable: Boolean,
    ): AXElementInfo? {
        val q = query.trim().lowercase()
        if (q.isEmpty()) return null
        val qTokens = tokenizeQuery(q)

        return elements
            .filter { it.n != null && it.role != "secure_text_field" && it.enabled != false }
            .map { el ->
                val fields = listOfNotNull(el.label, el.title, el.id, el.ancestor, el.placeholder)
                    .map { it.lowercase() }
                var bestScore = fields.maxOfOrNull { scoreText(q, it) } ?: 0
                if (bestScore < 50 && qTokens.isNotEmpty()) {
                    val joined = fields.joinToString(" ")
                    val hits = qTokens.count { it in joined }
                    if (hits > 0) bestScore = maxOf(bestScore, (hits * 70) / qTokens.size)
                }
                if (preferEditable && el.role == "text_field") bestScore += 35
                if (!preferEditable && el.role == "button") bestScore += 8
                el to bestScore
            }
            .filter { it.second >= 45 }
            .maxByOrNull { it.second }
            ?.first
    }

    private fun detectScroll(lower: String, w: Int, h: Int): PlanResult? {
        val cx = w / 2
        val cy = h / 2
        val distY = (h * 0.42).toInt().coerceAtLeast(240)
        val distX = (w * 0.55).toInt().coerceAtLeast(240)
        return when {
            "scroll down" in lower || "swipe up" in lower || "page down" in lower ->
                PlanResult(listOf("scroll $cx $cy 0 $distY", "say \"Scrolling down.\""), "Scroll down", true)
            "scroll up" in lower || "swipe down" in lower || "page up" in lower ->
                PlanResult(listOf("scroll $cx $cy 0 -$distY", "say \"Scrolling up.\""), "Scroll up", true)
            "swipe left" in lower || "scroll right" in lower ->
                PlanResult(listOf("scroll $cx $cy $distX 0", "say \"Scrolling right.\""), "Scroll right", true)
            "swipe right" in lower || "scroll left" in lower ->
                PlanResult(listOf("scroll $cx $cy -$distX 0", "say \"Scrolling left.\""), "Scroll left", true)
            else -> null
        }
    }

    private fun detectTypeOrSearch(
        text: String,
        lower: String,
        elements: List<AXElementInfo>,
        mode: SessionMode,
    ): PlanResult? {
        val searchPrefixes = listOf("search for ", "search ", "look up ")
        val sPrefix = searchPrefixes.firstOrNull { lower.startsWith(it) }
        if (sPrefix != null) {
            val query = text.substring(sPrefix.length).trim().removeSurrounding("\"")
            val field = findBestElement("search", elements, preferEditable = true)
                ?: elements.firstOrNull { it.role == "text_field" && it.n != null }
            return if (field != null && field.n != null) {
                if (mode == SessionMode.GUIDE) {
                    highlightElement(field, "Search here for: $query")
                } else {
                    PlanResult(
                        lines = listOf(
                            "type #${field.n} \"${escapeQuotes(query)}\"",
                            "say \"Typed '${escapeQuotes(query)}' into ${escapeQuotes(elementDisplayName(field))}.\"",
                        ),
                        summary = "Search: $query",
                        needsRescanAfter = true,
                    )
                }
            } else {
                PlanResult(
                    lines = listOf("say \"No text field visible to search for '${escapeQuotes(query)}'.\""),
                    summary = "No search field",
                )
            }
        }

        val typeRegex = Regex("""^(?:type|enter|write|fill)\s+["“]?(.+?)["”]?(?:\s+(?:in|into)\s+(.+))?$""", RegexOption.IGNORE_CASE)
        val match = typeRegex.matchEntire(text) ?: return null
        val value = match.groupValues[1].trim()
        val fieldHint = match.groupValues[2].trim().ifEmpty { "text" }

        // Check password field explicitly before filtering them out
        val matchedPassword = elements.firstOrNull {
            it.role == "secure_text_field" && fieldHint.lowercase().let { h -> h.contains("password") || h.contains("pin") }
        }
        if (matchedPassword != null && matchedPassword.n != null) {
            return PlanResult(
                lines = listOf("type #${matchedPassword.n} \"${escapeQuotes(value)}\""),
                summary = "Password field requires confirmation",
            )
        }

        val field = findBestElement(fieldHint, elements, preferEditable = true)
            ?: elements.firstOrNull { it.role == "text_field" && it.n != null }
            ?: return PlanResult(
                lines = listOf("say \"No editable text field found for '${escapeQuotes(fieldHint)}'.\""),
                summary = "No text field",
            )

        return if (mode == SessionMode.GUIDE) {
            highlightElement(field, "Type \"$value\" here")
        } else {
            PlanResult(
                lines = listOf(
                    "type #${field.n} \"${escapeQuotes(value)}\"",
                    "say \"Typed into ${escapeQuotes(elementDisplayName(field))}.\"",
                ),
                summary = "Type into ${elementDisplayName(field)}",
            )
        }
    }

    private fun elementPlan(
        el: AXElementInfo,
        mode: SessionMode,
        verb: String,
        text: String?,
        targetPackage: String?,
        rawRequest: String,
    ): PlanResult {
        val label = elementDisplayName(el)
        if (mode == SessionMode.GUIDE) {
            return highlightElement(el, "Tap: $label")
        }
        val cmd = if (verb == "type" && text != null) "type #${el.n} \"${escapeQuotes(text)}\"" else "press #${el.n}"
        val candidate = if (!targetPackage.isNullOrBlank()) {
            RoutinePlan(
                request = rawRequest.take(120),
                target = targetPackage,
                steps = listOf(RoutineStep(action = "press", role = el.role, label = label.take(100))),
            )
        } else {
            null
        }
        return PlanResult(
            lines = listOf(cmd, "say \"${if (verb == "type") "Typed in" else "Tapped"} ${escapeQuotes(label)}.\""),
            summary = "Tap $label",
            needsRescanAfter = true,
            suggestedRoutine = candidate,
        )
    }

    private fun highlightElement(el: AXElementInfo, caption: String): PlanResult {
        val safeCaption = escapeQuotes(caption.take(48))
        return PlanResult(
            lines = listOf(
                "box ${el.x} ${el.y} ${el.w.coerceAtLeast(36)} ${el.h.coerceAtLeast(36)} \"$safeCaption\" @guide-${el.n ?: 0} color=cyan keep",
                "step 1 ${el.x} ${el.y} \"$safeCaption\" @guide-step color=orange keep",
                "say \"$safeCaption\"",
            ),
            summary = caption,
        )
    }

    private fun summarizeScreen(elements: List<AXElementInfo>, mode: SessionMode): PlanResult {
        if (elements.isEmpty()) {
            return PlanResult(
                lines = listOf("say \"No accessible elements visible. Make sure ARQ0N Accessibility is enabled in Setup.\""),
                summary = "0 elements",
            )
        }
        val visible = elements.filter { it.role != "secure_text_field" }.take(8)
        val hiddenCount = elements.count { it.role == "secure_text_field" }
        val lines = mutableListOf<String>()
        if (mode == SessionMode.GUIDE) {
            visible.take(5).forEachIndexed { idx, el ->
                lines.add("step ${idx + 1} ${el.x} ${el.y} \"${escapeQuotes(elementDisplayName(el).take(22))}\" @s$idx color=cyan keep")
            }
        }
        val bulletList = visible.joinToString("\\n") { "• ${elementDisplayName(it).take(32)} (${it.role})" }
        val suffix = if (hiddenCount > 0) "\\n($hiddenCount password field(s) hidden)" else ""
        lines.add("answer \"On screen (${elements.size} items):\\n$bulletList$suffix\"")
        lines.add("say \"Found ${elements.size} elements on screen.\"")
        return PlanResult(lines = lines, summary = "${elements.size} elements")
    }

    private fun elementDisplayName(el: AXElementInfo): String =
        el.label?.takeIf { it.isNotBlank() }
            ?: el.title?.takeIf { it.isNotBlank() }
            ?: el.id?.takeIf { it.isNotBlank() }
            ?: el.ancestor?.takeIf { it.isNotBlank() }
            ?: el.role

    private fun scoreText(query: String, candidate: String): Int {
        if (candidate.isBlank()) return 0
        if (candidate == query) return 100
        if (candidate.startsWith(query)) return 90
        if (query in candidate) return 78
        if (candidate in query && candidate.length >= 3) return 65
        val qTokens = tokenizeQuery(query)
        if (qTokens.isEmpty()) return 0
        val cTokens = tokenizeQuery(candidate).toSet()
        val overlap = qTokens.count { it in cTokens || cTokens.any { c -> c.startsWith(it) || it.startsWith(c) } }
        return if (overlap == 0) 0 else (overlap * 68) / qTokens.size
    }

    private fun tokenizeQuery(raw: String): List<String> =
        raw.lowercase()
            .split(Regex("""[^a-z0-9]+"""))
            .filter { it.length >= 2 && it !in STOP_WORDS }

    private fun escapeQuotes(s: String): String =
        s.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n")
}
