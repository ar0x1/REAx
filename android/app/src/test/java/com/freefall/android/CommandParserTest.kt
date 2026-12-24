package com.freefall.android

import com.freefall.android.protocol.CommandParser
import com.freefall.android.protocol.ParsedCommand
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CommandParserTest {
    @Test
    fun parsesClickElementAndCoordinates() {
        assertEquals(ParsedCommand.ElementPress(2), CommandParser.parse("press #2"))
        assertEquals(ParsedCommand.ElementPress(7), CommandParser.parse("click #7"))
        assertEquals(ParsedCommand.Click(100.0, 250.0, "left", 1), CommandParser.parse("click(100, 250)"))
    }

    @Test
    fun parsesDrawCommandsWithOptions() {
        val cmd = CommandParser.parse("""box 10 20 300 120 "Target" @b1 color=cyan keep width=4""") as ParsedCommand.Draw
        assertEquals("box", cmd.verb)
        assertEquals(listOf(10.0, 20.0, 300.0, 120.0), cmd.numbers)
        assertEquals("Target", cmd.text)
        assertEquals("b1", cmd.id)
        assertEquals("cyan", cmd.color)
        assertTrue(cmd.keep)
        assertEquals(4f, cmd.width)
        assertFalse(cmd.isMutating)
    }

    @Test
    fun parsesElementTypeWithQuotedEscapes() {
        val cmd = CommandParser.parse("type #3 \"hello\\nworld\"") as ParsedCommand.ElementType
        assertEquals(3, cmd.elementIndex)
        assertEquals("hello\nworld", cmd.text)
        assertTrue(cmd.isMutating)
    }

    @Test
    fun parsesAliasesAndProse() {
        assertEquals(ParsedCommand.DoubleClick(40.0, 50.0), CommandParser.parse("double_click 40 50"))
        assertTrue(CommandParser.parse("I am thinking about the next step") is ParsedCommand.Noop)
    }
}
