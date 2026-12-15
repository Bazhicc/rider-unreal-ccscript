package com.bazhicc.ccscript.formatter

import com.intellij.openapi.progress.ProgressManager
import org.xml.sax.Attributes
import org.xml.sax.helpers.DefaultHandler
import java.io.ByteArrayInputStream
import javax.xml.parsers.SAXParserFactory

data class FormatRange(val start: Int, val end: Int) {
    init { require(start >= 0 && end >= start) }
    fun contains(start: Int, end: Int) = start >= this.start && end <= this.end
}

data class Replacement(val start: Int, val end: Int, val text: String)

object FormatterEngine {
    private val referenceQualifier = Regex("^&(in|out|inout)\\b")
    private val functionHeader = Regex("^\\s*[A-Za-z_]\\w*\\s+\\w+\\s*\\(")
    private val splitFunctionHeader = Regex("^\\s*[A-Za-z_]\\w*\\r?\\n\\s*\\w+\\s*\\(")
    private val splitDeclarations = listOf("private", "protected", "delegate", "event").map { keyword ->
        Regex("^\\s*$keyword\\s+\\w+") to Regex("^\\s*$keyword(?:\\s+\\w+)?\\r?\\n")
    }
    /** Render ordered edits once; repeated insertion into a large StringBuilder copies its suffix for every edit. */
    fun applyReplacements(text: String, edits: List<Replacement>): String {
        val result = StringBuilder(text.length)
        var cursor = 0
        for ((index, edit) in edits.withIndex()) {
            if (index and 255 == 0) ProgressManager.checkCanceled()
            require(edit.start >= cursor && edit.end >= edit.start && edit.end <= text.length) { "Overlapping or invalid formatting edits" }
            result.append(text, cursor, edit.start).append(edit.text)
            cursor = edit.end
        }
        return result.append(text, cursor, text.length).toString()
    }

    fun byteRange(text: String, range: FormatRange): Pair<Int, Int> {
        require(range.end <= text.length)
        return text.substring(0, range.start).toByteArray(Charsets.UTF_8).size to
            text.substring(range.start, range.end).toByteArray(Charsets.UTF_8).size
    }

    fun replacements(text: String, xml: String): List<Replacement> {
        val bytes = text.toByteArray(Charsets.UTF_8)
        val result = mutableListOf<Replacement>()
        var byteCursor = 0
        var charCursor = 0
        val factory = SAXParserFactory.newInstance().apply {
            setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
            setFeature("http://xml.org/sax/features/external-general-entities", false)
            setFeature("http://xml.org/sax/features/external-parameter-entities", false)
        }
        factory.newSAXParser().parse(ByteArrayInputStream(xml.toByteArray(Charsets.UTF_8)), object : DefaultHandler() {
            var start = -1
            var end = -1
            val replacement = StringBuilder()
            override fun startElement(uri: String?, localName: String?, name: String, attributes: Attributes) {
                when (name) {
                    "replacements" -> Unit
                    "replacement" -> {
                        require(start == -1) { "Nested clang-format replacement" }
                        val offset = attributes.getValue("offset").toInt()
                        val length = attributes.getValue("length").toInt()
                        require(offset >= 0 && length >= 0 && offset.toLong() + length <= bytes.size)
                        fun utf16(index: Int): Int {
                            require(index == bytes.size || bytes[index].toInt() and 0xc0 != 0x80) {
                                "clang-format returned an offset inside a UTF-8 character"
                            }
                            if (index < byteCursor) { byteCursor = 0; charCursor = 0 }
                            while (byteCursor < index) {
                                val first = bytes[byteCursor].toInt() and 0xff
                                byteCursor += when {
                                    first < 0x80 -> 1
                                    first < 0xe0 -> 2
                                    first < 0xf0 -> 3
                                    else -> 4
                                }
                                charCursor += if (first >= 0xf0) 2 else 1
                            }
                            return charCursor
                        }
                        start = utf16(offset); end = utf16(offset + length)
                        replacement.setLength(0)
                    }
                    else -> error("Unexpected clang-format element: $name")
                }
            }
            override fun characters(chars: CharArray, offset: Int, length: Int) {
                if (start >= 0) replacement.append(chars, offset, length)
            }
            override fun endElement(uri: String?, localName: String?, name: String) {
                if (name == "replacement") {
                    result += Replacement(start, end, replacement.toString())
                    start = -1
                }
            }
        })
        val sorted = result.sortedBy { it.start }
        sorted.zipWithNext().forEach { (left, right) -> require(left.end <= right.start) { "Overlapping replacements" } }
        return sorted
    }

    fun allowEdit(text: String, edit: Replacement): Boolean {
        if ('\n' !in edit.text) {
            if (edit.start == edit.end && edit.text == " " && edit.start > 0) {
                val before = text[edit.start - 1]
                if ((before in 'A'..'Z' || before in 'a'..'z' || before == '_') &&
                    text.getOrNull(edit.start) in listOf('\'', '"')) return false
                if (before == '&') {
                    val end = text.indexOf('\n', edit.start).let { if (it < 0) text.length else it }
                    if (referenceQualifier.containsMatchIn(text.substring(edit.start - 1, end))) return false
                }
            }
            return true
        }
        val lineStart = if (edit.start == 0) 0 else text.lastIndexOf('\n', edit.start - 1) + 1
        val lineEnd = text.indexOf('\n', edit.start).let { if (it < 0) text.length else it }
        val line = text.substring(lineStart, lineEnd)
        if (edit.end > lineEnd) return true
        val column = edit.start - lineStart
        val changed = line.substring(0, column) + edit.text + line.substring(edit.end - lineStart)
        if (functionHeader.containsMatchIn(line) && splitFunctionHeader.containsMatchIn(changed)) return false
        for ((declaration, splitDeclaration) in splitDeclarations) {
            if (declaration.containsMatchIn(line) && splitDeclaration.containsMatchIn(changed)) return false
        }
        return true
    }

    fun allowedReplacements(text: String, xml: String, ranges: List<FormatRange> = emptyList(),
                            preserveNewlines: Boolean = false, whitespaceOnly: Boolean = false,
                            spaceBeforeAssignment: Boolean = true, disabled: List<FormatRange> = emptyList()): List<Replacement> {
        return allowedReplacements(CCScriptSyntax(text, disabled), xml, ranges, preserveNewlines, whitespaceOnly,
            spaceBeforeAssignment)
    }

    internal fun allowedReplacements(syntax: CCScriptSyntax, xml: String, ranges: List<FormatRange>,
                                    preserveNewlines: Boolean, whitespaceOnly: Boolean,
                                    spaceBeforeAssignment: Boolean): List<Replacement> {
        val text = syntax.text
        val operators = OperatorProtection(text, syntax)
        val raw = replacements(text, xml)
        val access = buildList {
            for (index in 0 until syntax.tokens.size - 2) {
                val a = syntax.tokens[index]
                val colon = syntax.tokens[index + 1]
                val name = syntax.tokens[index + 2]
                if (a.value == "access" && colon.value == ":" && name.kind == CCScriptSyntax.Kind.WORD)
                    add(listOf(a, colon, name))
            }
        }
        val edits = operators.spacing(raw.mapNotNull(operators::adjust), spaceBeforeAssignment).mapNotNull { edit ->
            if (access.any { (a, _, name) -> edit.start >= a.end && edit.start < name.end }) null
            else edit
        }.toMutableList()
        // C++ treats access:Name as an ordinary label and can join it to the next declaration.
        // Preserve the CCScript qualifier line, but format the following member at the qualifier's indent.
        for ((a, _, name) in access) {
            val next = syntax.tokens.firstOrNull { it.start >= name.end } ?: continue
            if (text.substring(name.end, next.start).all(Char::isWhitespace) && '\n' in text.substring(name.end, next.start)) {
                val leading = raw.lastOrNull { it.end == a.start && it.text.all(Char::isWhitespace) }?.text?.substringAfterLast('\n')
                    ?: text.substring(text.lastIndexOf('\n', a.start - 1) + 1, a.start)
                if (leading.all(Char::isWhitespace)) {
                    edits.removeAll { it.start >= name.end && it.end <= next.start }
                    edits += Replacement(name.end, next.start, "\n$leading")
                }
            }
        }
        val whitespace = edits.sortedBy { it.start }.filter { edit ->
            !syntax.protected(edit.start, edit.end) && allowEdit(text, edit) && (ranges.isEmpty() || ranges.any { it.contains(edit.start, edit.end) }) &&
                (!preserveNewlines || edit.text.count { it == '\n' } >= text.substring(edit.start, edit.end).count { it == '\n' }) &&
                // Structural code changes are performed only by the CCScript statement parser.
                text.substring(edit.start, edit.end).all(Char::isWhitespace) && edit.text.all(Char::isWhitespace) &&
                text.substring(edit.start, edit.end) != edit.text
        }
        // Compact only complete simple CCScript accessors, including when Rider preserves other line breaks.
        val allowed = PropertyAccessorFormatting.adjust(syntax, whitespace, ranges)
        val rendered = applyReplacements(text, allowed)
        // This invariant also catches unanticipated C++ rewrites, not just listed CCScript exceptions.
        return if (syntax.sameCode(CCScriptSyntax(rendered))) allowed else emptyList()
    }

    fun apply(text: String, xml: String, ranges: List<FormatRange> = emptyList(),
              preserveNewlines: Boolean = false, whitespaceOnly: Boolean = false): String {
        return applyReplacements(text, allowedReplacements(text, xml, ranges, preserveNewlines, whitespaceOnly))
    }
}
