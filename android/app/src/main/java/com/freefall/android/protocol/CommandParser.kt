package com.freefall.android.protocol

/**
 * Parsed Freefall line command matching `src/freefall/commands.py` and `x-draw`.
 */
sealed class ParsedCommand {
    abstract val isMutating: Boolean

    data class Click(
        val x: Double,
        val y: Double,
        val button: String = "left",
        val count: Int = 1,
    ) : ParsedCommand() {
        override val isMutating = true
    }

    data class DoubleClick(val x: Double, val y: Double) : ParsedCommand() {
        override val isMutating = true
    }

    data class Drag(val x1: Double, val y1: Double, val x2: Double, val y2: Double) : ParsedCommand() {
        override val isMutating = true
    }

    data class Scroll(val x: Double, val y: Double, val dx: Double, val dy: Double) : ParsedCommand() {
        override val isMutating = true
    }

    data class TypeText(val text: String) : ParsedCommand() {
        override val isMutating = true
    }

    data class KeyPress(val combo: String) : ParsedCommand() {
        override val isMutating = true
    }

    data class ElementPress(val elementIndex: Int) : ParsedCommand() {
        override val isMutating = true
    }

    data class ElementFocus(val elementIndex: Int) : ParsedCommand() {
        override val isMutating = true
    }

    data class ElementType(val elementIndex: Int, val text: String) : ParsedCommand() {
        override val isMutating = true
    }

    data class OpenTarget(val target: String) : ParsedCommand() {
        override val isMutating = true
    }

    data class CopyRegion(val x: Double, val y: Double, val w: Double, val h: Double) : ParsedCommand() {
        override val isMutating = true
    }

    data class Wait(val ms: Long) : ParsedCommand() {
        override val isMutating = false
    }

    data class Say(val text: String) : ParsedCommand() {
        override val isMutating = false
    }

    data class Done(val summary: String) : ParsedCommand() {
        override val isMutating = false
    }

    data class PointAt(val x: Double?, val y: Double?, val elementIndex: Int?, val label: String?) : ParsedCommand() {
        override val isMutating = false
    }

    data class Draw(
        val verb: String,
        val numbers: List<Double> = emptyList(),
        val elementIndex: Int? = null,
        val stepNumber: Int? = null,
        val text: String? = null,
        val id: String? = null,
        val color: String? = null,
        val keep: Boolean = false,
        val width: Float? = null,
        val straight: Boolean = false,
    ) : ParsedCommand() {
        override val isMutating = false
    }

    data class ClearDraw(val id: String? = null) : ParsedCommand() {
        override val isMutating = false
    }

    data class Noop(val raw: String) : ParsedCommand() {
        override val isMutating = false
    }

    data class Invalid(val reason: String, val raw: String) : ParsedCommand() {
        override val isMutating = false
    }
}

object CommandParser {
    private val DRAW_VERBS = setOf(
        "box", "highlight", "circle", "ellipse", "line", "arrow",
        "stroke", "step", "label", "card", "text", "pen", "marker", "answer",
    )

    private val ALIASES = mapOf(
        "doubleclick" to "double",
        "double_click" to "double",
        "dblclick" to "double",
        "rightclick" to "click",
        "right_click" to "click",
        "key" to "press",
        "hotkey" to "press",
        "keypress" to "press",
        "sleep" to "wait",
        "finish" to "done",
        "write" to "type",
        "hover" to "move",
        "mouse_move" to "move",
    )

    private val QUOTED_REGEX = Regex("""["“]((?:\\.|[^"”])*)["”]""")
    private val ELEMENT_REGEX = Regex("""^#(\d+)$""")
    private val ID_OPT_REGEX = Regex("""^(?:@|id=)([A-Za-z0-9_-]{1,24})$""")
    private val COLOR_OPT_REGEX = Regex("""^color=([A-Za-z0-9#]+)$""")
    private val WIDTH_OPT_REGEX = Regex("""^width=(\d+(?:\.\d+)?)$""")

    private val NAMED_COLORS = setOf(
        "red", "orange", "yellow", "green", "mint", "teal", "cyan",
        "blue", "indigo", "purple", "pink", "brown", "gray", "white", "black",
    )

    fun parse(rawLine: String): ParsedCommand {
        val cleaned = rawLine.trim()
            .removePrefix("- ")
            .removePrefix("* ")
            .trim('`', ' ')
        if (cleaned.isEmpty()) return ParsedCommand.Noop(rawLine)

        val effective = if (cleaned.startsWith("ink ", ignoreCase = true)) {
            cleaned.substring(4).trim()
        } else {
            cleaned
        }

        // Handle func-call style `click(10, 20)` by normalizing parens/commas outside quotes.
        val tokens = tokenize(effective)
        if (tokens.isEmpty()) return ParsedCommand.Noop(rawLine)

        val rawVerb = tokens[0].lowercase()
        val verb = ALIASES[rawVerb] ?: rawVerb
        val args = tokens.drop(1)

        return when (verb) {
            "click" -> parseClick(args, rawLine, defaultButton = if (rawVerb.startsWith("right")) "right" else "left")
            "double" -> parseTwoNums(args, rawLine) { x, y -> ParsedCommand.DoubleClick(x, y) }
            "drag" -> {
                val nums = extractLeadingNumbers(args, 4)
                if (nums.size < 4) ParsedCommand.Invalid("drag expects 4 numbers", rawLine)
                else ParsedCommand.Drag(nums[0], nums[1], nums[2], nums[3])
            }
            "scroll" -> {
                val nums = extractLeadingNumbers(args, 4)
                if (nums.size < 4) ParsedCommand.Invalid("scroll expects 4 numbers", rawLine)
                else ParsedCommand.Scroll(nums[0], nums[1], nums[2], nums[3])
            }
            "type" -> parseType(args, rawLine)
            "press" -> parsePress(args, rawLine)
            "focus" -> {
                val el = args.firstOrNull()?.let { ELEMENT_REGEX.matchEntire(it)?.groupValues?.get(1)?.toIntOrNull() }
                if (el == null) ParsedCommand.Invalid("focus expects #N", rawLine)
                else ParsedCommand.ElementFocus(el)
            }
            "open" -> {
                val target = extractFirstText(args) ?: args.joinToString(" ").trim()
                if (target.isEmpty()) ParsedCommand.Invalid("open expects target name", rawLine)
                else ParsedCommand.OpenTarget(target)
            }
            "copy" -> {
                val nums = extractLeadingNumbers(args, 4)
                if (nums.size < 4) ParsedCommand.Invalid("copy expects X Y W H", rawLine)
                else ParsedCommand.CopyRegion(nums[0], nums[1], nums[2], nums[3])
            }
            "wait" -> {
                val ms = args.firstOrNull()?.toDoubleOrNull()?.toLong() ?: 250L
                ParsedCommand.Wait(ms.coerceIn(0L, 10_000L))
            }
            "say" -> ParsedCommand.Say(extractFirstText(args) ?: args.joinToString(" "))
            "done" -> ParsedCommand.Done(extractFirstText(args) ?: args.joinToString(" "))
            "move", "inspect", "hold", "release", "note", "task" -> ParsedCommand.Noop(rawLine)
            "point" -> parsePoint(args)
            "clear" -> ParsedCommand.ClearDraw(null)
            "erase" -> {
                val id = args.firstOrNull()?.let { ID_OPT_REGEX.matchEntire(it)?.groupValues?.get(1) }
                ParsedCommand.ClearDraw(id)
            }
            in DRAW_VERBS -> parseDraw(verb, args)
            else -> ParsedCommand.Noop(rawLine)
        }
    }

    private fun parseClick(args: List<String>, rawLine: String, defaultButton: String): ParsedCommand {
        val elMatch = args.firstOrNull()?.let { ELEMENT_REGEX.matchEntire(it) }
        if (elMatch != null) {
            return ParsedCommand.ElementPress(elMatch.groupValues[1].toInt())
        }
        val nums = extractLeadingNumbers(args, 2)
        if (nums.size < 2) return ParsedCommand.Invalid("click expects X Y or #N", rawLine)
        var button = defaultButton
        var count = 1
        for (a in args.drop(2)) {
            when (val low = a.lowercase()) {
                "left", "right", "middle" -> button = low
                else -> if (low.startsWith("x")) low.drop(1).toIntOrNull()?.let { count = it.coerceIn(1, 3) }
            }
        }
        return ParsedCommand.Click(nums[0], nums[1], button, count)
    }

    private fun parsePress(args: List<String>, rawLine: String): ParsedCommand {
        val first = args.firstOrNull() ?: return ParsedCommand.Invalid("press expects #N or KEY", rawLine)
        val elMatch = ELEMENT_REGEX.matchEntire(first)
        if (elMatch != null) {
            return ParsedCommand.ElementPress(elMatch.groupValues[1].toInt())
        }
        return ParsedCommand.KeyPress(first.lowercase())
    }

    private fun parseType(args: List<String>, rawLine: String): ParsedCommand {
        if (args.isEmpty()) return ParsedCommand.Invalid("type expects text", rawLine)
        val elMatch = ELEMENT_REGEX.matchEntire(args[0])
        return if (elMatch != null) {
            val text = extractFirstText(args.drop(1)) ?: args.drop(1).joinToString(" ")
            ParsedCommand.ElementType(elMatch.groupValues[1].toInt(), text)
        } else {
            val text = extractFirstText(args) ?: args.joinToString(" ")
            ParsedCommand.TypeText(text)
        }
    }

    private fun parsePoint(args: List<String>): ParsedCommand {
        val elMatch = args.firstOrNull()?.let { ELEMENT_REGEX.matchEntire(it) }
        if (elMatch != null) {
            return ParsedCommand.PointAt(null, null, elMatch.groupValues[1].toInt(), extractFirstText(args.drop(1)))
        }
        val nums = extractLeadingNumbers(args, 2)
        if (nums.size == 2) {
            return ParsedCommand.PointAt(nums[0], nums[1], null, extractFirstText(args.drop(2)))
        }
        return ParsedCommand.PointAt(null, null, null, extractFirstText(args) ?: args.joinToString(" "))
    }

    private fun parseDraw(verb: String, args: List<String>): ParsedCommand.Draw {
        val nums = mutableListOf<Double>()
        var elementIndex: Int? = null
        var stepNumber: Int? = null
        var text: String? = null
        var id: String? = null
        var color: String? = null
        var keep = false
        var width: Float? = null
        var straight = false

        var idx = 0
        if (verb == "step" && idx < args.size) {
            args[idx].toIntOrNull()?.let {
                stepNumber = it.coerceIn(1, 99)
                idx++
            }
        }

        while (idx < args.size) {
            val tok = args[idx]
            when {
                tok.startsWith("\u0000Q:") -> text = tok.removePrefix("\u0000Q:")
                tok.equals("keep", ignoreCase = true) -> keep = true
                tok.equals("straight", ignoreCase = true) -> straight = true
                ID_OPT_REGEX.matches(tok) -> id = ID_OPT_REGEX.matchEntire(tok)!!.groupValues[1]
                COLOR_OPT_REGEX.matches(tok) -> color = COLOR_OPT_REGEX.matchEntire(tok)!!.groupValues[1]
                WIDTH_OPT_REGEX.matches(tok) -> width = WIDTH_OPT_REGEX.matchEntire(tok)!!.groupValues[1].toFloatOrNull()?.coerceIn(1f, 24f)
                tok.lowercase() in NAMED_COLORS -> color = tok.lowercase()
                ELEMENT_REGEX.matches(tok) && elementIndex == null -> elementIndex = ELEMENT_REGEX.matchEntire(tok)!!.groupValues[1].toInt()
                else -> tok.toDoubleOrNull()?.let { nums.add(it) }
            }
            idx++
        }

        return ParsedCommand.Draw(
            verb = verb,
            numbers = nums,
            elementIndex = elementIndex,
            stepNumber = stepNumber,
            text = text,
            id = id,
            color = color,
            keep = keep,
            width = width,
            straight = straight,
        )
    }

    private fun parseTwoNums(
        args: List<String>,
        rawLine: String,
        factory: (Double, Double) -> ParsedCommand,
    ): ParsedCommand {
        val nums = extractLeadingNumbers(args, 2)
        return if (nums.size < 2) ParsedCommand.Invalid("expects 2 numbers", rawLine)
        else factory(nums[0], nums[1])
    }

    private fun extractLeadingNumbers(args: List<String>, maxCount: Int): List<Double> {
        val result = mutableListOf<Double>()
        for (a in args) {
            val n = a.toDoubleOrNull() ?: break
            result.add(n)
            if (result.size == maxCount) break
        }
        return result
    }

    private fun extractFirstText(args: List<String>): String? =
        args.firstOrNull { it.startsWith("\u0000Q:") }?.removePrefix("\u0000Q:")

    private fun tokenize(input: String): List<String> {
        val tokens = mutableListOf<String>()
        var i = 0
        while (i < input.length) {
            val c = input[i]
            when {
                c.isWhitespace() || c == ',' || c == '(' || c == ')' -> i++
                c == '"' || c == '“' -> {
                    val match = QUOTED_REGEX.find(input, i)
                    if (match != null && match.range.first == i) {
                        val unescaped = match.groupValues[1]
                            .replace("\\n", "\n")
                            .replace("\\\"", "\"")
                            .replace("\\\\", "\\")
                        tokens.add("\u0000Q:$unescaped")
                        i = match.range.last + 1
                    } else {
                        val rest = input.substring(i + 1)
                        tokens.add("\u0000Q:$rest")
                        i = input.length
                    }
                }
                else -> {
                    val start = i
                    while (i < input.length && !input[i].isWhitespace() && input[i] !in ",()") i++
                    tokens.add(input.substring(start, i))
                }
            }
        }
        return tokens
    }
}
