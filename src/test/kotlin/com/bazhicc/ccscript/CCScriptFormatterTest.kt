package com.bazhicc.ccscript

import com.bazhicc.ccscript.formatter.FormatterEngine
import com.bazhicc.ccscript.formatter.CCScriptSyntax
import com.bazhicc.ccscript.formatter.FormatRange
import com.bazhicc.ccscript.formatter.ControlFlowBraces
import com.bazhicc.ccscript.formatter.ControlFlowParser
import com.bazhicc.ccscript.formatter.BracePolicy
import com.bazhicc.ccscript.formatter.Replacement
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CCScriptFormatterTest {
    @Test fun codeComparisonPreservesTokenKindsAndIgnoresCommentsOnly() {
        val original = CCScriptSyntax("int Value = 1; // comment\nf\"{Value}\"; LR\"(raw)\"; A ** B; #if FLAG\n")
        assertTrue(original.sameCode(CCScriptSyntax(original.text.replace("// comment", "/* changed */"))))
        assertFalse(original.sameCode(CCScriptSyntax(original.text.replace("Value = 1", "Value = 2"))))
        assertFalse(original.sameCode(CCScriptSyntax(original.text.replace("A ** B", "A * * B"))))
        assertFalse(original.sameCode(CCScriptSyntax(original.text.replace("(raw)", "(changed)"))))
        assertFalse(original.sameCode(CCScriptSyntax(original.text + "Extra;")))
        assertFalse(CCScriptSyntax(original.text + "Extra;").sameCode(original))
    }

    @Test fun braceClosuresIncludeOnlyAdjacentTrailingComments() {
        for (marked in listOf(
            "if (Ready) Work(); // keep|\nAfter();",
            "if (Ready) Work(); /* one */ /* two */|\nAfter();",
            "if (Ready) Work(); /* one\n two */ // tail|\nAfter();",
            "if (Ready) Work();|\n// next\nAfter();",
            "if (Ready) Work();| After(); // not attached\n"
        )) {
            val expected = marked.indexOf('|')
            val source = marked.replace("|", "")
            val edits = ControlFlowParser(CCScriptSyntax(source)).edits(emptyList(),
                BracePolicy(true, false, false, false), emptyList())
            assertEquals(marked, listOf(Replacement(expected, expected, "\n}")), edits.filter { it.text == "\n}" })
        }
    }

    @Test(timeout = 15_000) fun attachesTrailingCommentsWithoutRescanningEarlierBranches() {
        val source = "if (Ready) Work(); // keep\n".repeat(50_000)
        val edits = ControlFlowParser(CCScriptSyntax(source)).edits(emptyList(),
            BracePolicy(true, false, false, false), emptyList())
        assertEquals(100_000, edits.size)
        assertEquals(Replacement(source.length - 1, source.length - 1, "\n}"), edits.last())
    }

    @Test fun composedEditsMatchSequentialApplicationAtInsertionAndDeletionBoundaries() {
        val source = "ABCDE"
        for (structural in listOf(
            emptyList(), listOf(Replacement(0, 0, "{{"), Replacement(2, 2, "}")),
            listOf(Replacement(1, 2, ""), Replacement(2, 3, "")),
            listOf(Replacement(1, 2, "xy"), Replacement(3, 5, "z")),
            listOf(Replacement(1, 1, "{"), Replacement(1, 1, "}"))
        )) {
            val intermediate = FormatterEngine.applyReplacements(source, structural)
            for (start in 0..intermediate.length) for (end in start..intermediate.length) {
                val edits = listOf(Replacement(start, end, " "))
                val composed = ControlFlowBraces.compose(source, structural, edits)
                assertEquals("$structural; $start:$end", FormatterEngine.applyReplacements(intermediate, edits),
                    FormatterEngine.applyReplacements(source, composed))
            }
        }
        val structural = listOf(Replacement(1, 1, "{"), Replacement(4, 4, "}"))
        assertEquals(listOf(FormatRange(1, 6)), ControlFlowBraces.shiftedRanges(listOf(FormatRange(1, 4)), structural))
    }

    @Test(timeout = 15_000) fun composesManyIndependentBraceAndWhitespaceEditsWithoutQuadraticScans() {
        val source = StringBuilder()
        val structural = mutableListOf<Replacement>()
        repeat(10_000) { index ->
            structural += Replacement(source.length, source.length, "{ ")
            source.append("Value$index=0;")
            structural += Replacement(source.length, source.length, " }")
            source.append('\n')
        }
        val intermediate = FormatterEngine.applyReplacements(source.toString(), structural)
        val whitespace = mutableListOf<Replacement>()
        var from = 0
        while (true) {
            val equals = intermediate.indexOf('=', from)
            if (equals < 0) break
            whitespace += Replacement(equals, equals, " ")
            whitespace += Replacement(equals + 1, equals + 1, " ")
            from = equals + 1
        }
        val edits = ControlFlowBraces.compose(source.toString(), structural, whitespace)
        assertEquals(intermediate.replace("=0;", " = 0;"), FormatterEngine.applyReplacements(source.toString(), edits))
    }

    @Test fun protectsLiteralAndDisabledBoundariesWithoutExtendingThem() {
        val text = "A\"text\"\"next\" B // comment\n#if FLAG\nC\n#endif\nD"
        val stringStart = text.indexOf('"')
        val stringEnd = text.indexOf('"', stringStart + 1) + 1
        val commentStart = text.indexOf("//")
        val directiveStart = text.indexOf('#')
        val directiveEnd = text.indexOf('\n', directiveStart)
        val syntax = CCScriptSyntax(text)
        assertFalse(syntax.protected(stringStart, stringStart))
        assertTrue(syntax.protected(stringStart + 1, stringStart + 1))
        assertFalse(syntax.protected(stringEnd, stringEnd)) // Adjacent literals retain separate boundaries.
        assertTrue(syntax.protected(stringStart, stringEnd))
        assertFalse(syntax.protected(0, stringStart))
        assertFalse(syntax.codeAt(commentStart + 1))
        assertTrue(syntax.codeAt(commentStart))
        assertFalse(syntax.protected(commentStart + 1, commentStart + 1))
        assertFalse(syntax.protected(directiveStart, directiveStart))
        assertTrue(syntax.protected(directiveStart + 1, directiveStart + 1))
        assertFalse(syntax.protected(directiveEnd, directiveEnd))

        val disabled = CCScriptSyntax("0123456789", listOf(FormatRange(5, 8), FormatRange(1, 4), FormatRange(3, 6)))
        assertTrue(disabled.protected(1, 1))
        assertTrue(disabled.protected(7, 7))
        assertFalse(disabled.protected(8, 8))
        assertFalse(disabled.protected(0, 1))
        assertTrue(disabled.protected(0, 2))
        assertFalse(disabled.codeAt(5))
        assertTrue(disabled.codeAt(8))
    }

    @Test(timeout = 15_000) fun formatsManyEditsAndLiteralsWithoutRescanningEveryToken() {
        val source = StringBuilder()
        val expected = StringBuilder()
        val xml = StringBuilder("<replacements>")
        repeat(25_000) { index ->
            val prefix = "int Value$index"
            val suffix = "; const FString Text$index=LR\"tag({ payload = 0; })tag\";\n"
            val offset = source.length + prefix.length // This fixture is ASCII, so UTF-8 and UTF-16 offsets match.
            source.append(prefix).append("=0").append(suffix)
            expected.append(prefix).append(" = 0").append(suffix)
            xml.append("<replacement offset=\"").append(offset).append("\" length=\"0\"> </replacement>")
            xml.append("<replacement offset=\"").append(offset + 1).append("\" length=\"0\"> </replacement>")
        }
        xml.append("</replacements>")
        assertEquals(expected.toString(), FormatterEngine.apply(source.toString(), xml.toString()))
    }

    @Test fun preservesChineseAndSupplementaryUnicodeBeforeEdits() {
        val original = "// 角色😀\nint Count=1;\n"
        val byteOffset = original.substringBefore("=").toByteArray(Charsets.UTF_8).size
        val replacements = FormatterEngine.replacements(original,
            """<replacements><replacement offset="$byteOffset" length="1"> = </replacement></replacements>""")
        val result = StringBuilder(original)
        for ((start, end, replacement) in replacements.asReversed()) {
            result.replace(start, end, replacement)
        }
        assertEquals("// 角色😀\nint Count = 1;\n", result.toString())
    }

    @Test fun convertsMultipleEditsIncludingWhitespaceAfterUnicode() {
        val original = "// 角色😀\nint A=1; int B=2;"
        val offsets = original.indices.filter { original[it] == '=' }
        for (order in listOf(offsets, offsets.asReversed())) {
            val xml = order.joinToString("", "<replacements>", "</replacements>") {
                val byteOffset = original.substring(0, it).toByteArray(Charsets.UTF_8).size
                """<replacement offset="$byteOffset" length="1"> = </replacement>"""
            }
            val result = StringBuilder(original)
            for ((start, end, replacement) in FormatterEngine.replacements(original, xml).asReversed()) {
                result.replace(start, end, replacement)
            }
            assertEquals("// 角色😀\nint A = 1; int B = 2;", result.toString())
        }
    }
}
