package com.bazhicc.ccscript.formatter

import com.intellij.openapi.progress.ProgressManager

/** UTF-16 source ranges shared by formatting, structural edits and typing handlers. */
internal class CCScriptSyntax(val text: String, extraDisabled: List<FormatRange> = emptyList()) {
    enum class Kind { WORD, NUMBER, SYMBOL, STRING, COMMENT, DIRECTIVE }
    data class Token(val start: Int, val end: Int, val value: String, val kind: Kind)
    val tokens: List<Token>
    val disabled: List<FormatRange>
    val complete: Boolean
    private val disabledIndex: List<FormatRange>
    private val literalIndex: List<FormatRange>
    private val nonCodeIndex: List<FormatRange>

    init {
        val result = mutableListOf<Token>()
        val off = mutableListOf<FormatRange>()
        var disabledStart: Int? = null
        var valid = true
        var i = 0
        while (i < text.length) {
            if (result.size and 255 == 0) ProgressManager.checkCanceled()
            val start = i
            val kind: Kind
            when {
                text[i].isWhitespace() || text[i] == '\uFEFF' -> { i++; continue }
                text.startsWith("//", i) -> {
                    i = text.indexOf('\n', i + 2).let { if (it < 0) text.length else it }
                    kind = Kind.COMMENT
                }
                text.startsWith("/*", i) -> {
                    val end = text.indexOf("*/", i + 2)
                    if (end < 0) valid = false
                    i = if (end < 0) text.length else end + 2
                    kind = Kind.COMMENT
                }
                text[i] == '#' && text.substring(text.lastIndexOf('\n', i - 1) + 1, i).isBlank() -> {
                    do {
                        val end = text.indexOf('\n', i).let { if (it < 0) text.length else it }
                        val continuation = text.substring(i, end).trimEnd().endsWith('\\')
                        i = if (continuation && end < text.length) end + 1 else end
                    } while (continuation && i < text.length)
                    kind = Kind.DIRECTIVE
                }
                quoteAt(i) != null -> {
                    val end = stringEnd(i)
                    valid = valid && end.second
                    i = end.first
                    kind = Kind.STRING
                }
                text[i].isDigit() || (text[i] == '.' && text.getOrNull(i + 1)?.isDigit() == true) -> {
                    val number = NUMBER.find(text, i)!!
                    i = number.range.last + 1
                    kind = Kind.NUMBER
                }
                text[i].isLetter() || text[i] == '_' || text[i].code >= 128 -> {
                    i++
                    while (i < text.length && identifier(text[i])) i++
                    kind = Kind.WORD
                }
                else -> {
                    i += symbol(text, i).length
                    kind = Kind.SYMBOL
                }
            }
            val value = text.substring(start, i)
            result += Token(start, i, value, kind)
            if (kind == Kind.COMMENT) {
                if (OFF.containsMatchIn(value) && disabledStart == null) disabledStart = start
                if (ON.containsMatchIn(value) && disabledStart != null) {
                    off += FormatRange(disabledStart, i)
                    disabledStart = null
                }
            }
        }
        disabledStart?.let { off += FormatRange(it, text.length) }
        tokens = result
        disabled = off + extraDisabled
        complete = valid
        // Tokens are ordered and disjoint. Disabled ranges can overlap or arrive out of order.
        disabledIndex = buildList<FormatRange> {
            for (range in disabled.filter { it.start < it.end }.sortedBy { it.start }) {
                val previous = lastOrNull()
                if (previous != null && range.start <= previous.end) {
                    removeAt(lastIndex)
                    add(FormatRange(previous.start, maxOf(previous.end, range.end)))
                } else add(range)
            }
        }
        literalIndex = tokens.filter { it.kind == Kind.STRING || it.kind == Kind.DIRECTIVE }
            .map { FormatRange(it.start, it.end) }
        nonCodeIndex = tokens.filter { it.kind == Kind.STRING || it.kind == Kind.COMMENT || it.kind == Kind.DIRECTIVE }
            .map { FormatRange(it.start, it.end) }
    }

    private fun quoteAt(start: Int): Int? {
        if (text[start] == '"' || text[start] == '\'') return start
        if (text[start] !in "uULRfn") return null
        for (prefix in STRING_PREFIXES) {
            val quote = start + prefix.length
            if (text.startsWith(prefix, start) && text.getOrNull(quote) in listOf('"', '\'')) return quote
        }
        return null
    }

    private fun stringEnd(start: Int): Pair<Int, Boolean> {
        val quote = quoteAt(start) ?: return start + 1 to false
        if (text.startsWith("\"\"\"", quote)) {
            val end = text.indexOf("\"\"\"", quote + 3)
            return if (end < 0) text.length to false else end + 3 to true
        }
        if (quote > start && text[quote - 1] == 'R' && text[quote] == '"') {
            val delimiter = text.indexOf('(', quote + 1)
            if (delimiter < 0 || delimiter - quote > 17) return text.length to false
            val closing = ")" + text.substring(quote + 1, delimiter) + "\""
            val end = text.indexOf(closing, delimiter + 1)
            return if (end < 0) text.length to false else end + closing.length to true
        }
        val formatted = quote == start + 1 && text[start] == 'f'
        var depth = 0
        var i = quote + 1
        while (i < text.length) {
            if (i and 4095 == 0) ProgressManager.checkCanceled()
            when {
                text[i] == '\\' -> i = (i + 2).coerceAtMost(text.length)
                formatted && depth == 0 && (text.startsWith("{{", i) || text.startsWith("}}", i)) -> i += 2
                formatted && text[i] == '{' -> { depth++; i++ }
                formatted && depth > 0 && text[i] == '}' -> { depth--; i++ }
                formatted && depth > 0 && text.startsWith("//", i) ->
                    i = text.indexOf('\n', i + 2).let { if (it < 0) text.length else it }
                formatted && depth > 0 && text.startsWith("/*", i) ->
                    i = text.indexOf("*/", i + 2).let { if (it < 0) text.length else it + 2 }
                formatted && depth > 0 && quoteAt(i) != null -> {
                    val nested = stringEnd(i)
                    if (!nested.second) return nested
                    i = nested.first
                }
                depth == 0 && text[i] == text[quote] -> return i + 1 to true
                else -> i++
            }
        }
        return text.length to false
    }

    private fun overlaps(index: List<FormatRange>, start: Int, end: Int, includeStart: Boolean): Boolean {
        var low = 0
        var high = index.size
        // Find the first interval whose end is after the edit, without scanning the file again.
        while (low < high) {
            val middle = (low + high) ushr 1
            if (index[middle].end <= start) low = middle + 1 else high = middle
        }
        val range = index.getOrNull(low) ?: return false
        return if (start == end) (if (includeStart) range.start <= start else range.start < start) && start < range.end
            else range.start < end
    }

    fun protected(start: Int, end: Int): Boolean {
        ProgressManager.checkCanceled()
        return overlaps(disabledIndex, start, end, true) || overlaps(literalIndex, start, end, false)
    }

    fun codeAt(offset: Int): Boolean {
        ProgressManager.checkCanceled()
        return !overlaps(disabledIndex, offset, offset, true) && !overlaps(nonCodeIndex, offset, offset, false)
    }

    fun signature(): List<Pair<Kind, String>> = tokens.filter { it.kind != Kind.COMMENT }.map { it.kind to it.value }

    fun sameCode(other: CCScriptSyntax): Boolean {
        var left = 0
        var right = 0
        while (true) {
            if (left and 255 == 0) ProgressManager.checkCanceled()
            while (left < tokens.size && tokens[left].kind == Kind.COMMENT) left++
            while (right < other.tokens.size && other.tokens[right].kind == Kind.COMMENT) right++
            if (left == tokens.size || right == other.tokens.size)
                return left == tokens.size && right == other.tokens.size
            val a = tokens[left++]
            val b = other.tokens[right++]
            if (a.kind != b.kind || a.value != b.value) return false
        }
    }

    fun disabledLines(pattern: String): List<FormatRange> {
        if (pattern.isEmpty()) return emptyList()
        val expression = try { Regex(pattern) } catch (_: java.util.regex.PatternSyntaxException) {
            // An unsupported regex dialect must not permit structural changes in excluded code.
            return listOf(FormatRange(0, text.length))
        }
        return tokens.filter { expression.containsMatchIn(it.value) }.map { token ->
            val start = text.lastIndexOf('\n', token.start - 1) + 1
            var end = text.indexOf('\n', token.end).let { if (it < 0) text.length else it + 1 }
            if (token.kind == Kind.COMMENT && text.substring(start, token.start).isBlank() &&
                text.substring(token.end, end).isBlank())
                end = text.indexOf('\n', end).let { if (it < 0) text.length else it + 1 }
            FormatRange(start, end)
        }
    }

    /** Hide CCScript literals from C++ parsing while preserving every UTF-8 and UTF-16 offset. */
    fun clangText(): String {
        val result = text.toCharArray()
        for (token in tokens.filter { it.kind == Kind.STRING }) {
            val raw = token.value.contains('\n') && token.value.length >= 5 &&
                token.value.take(3).all { it.code < 128 && it !in "\r\n" } &&
                token.value.takeLast(2).all { it.code < 128 && it !in "\r\n" }
            for (index in token.start until token.end) {
                if (result[index].code < 128 && !(raw && result[index] in "\r\n")) result[index] = 'x'
            }
            if (raw) {
                "R\"(".forEachIndexed { index, c -> result[token.start + index] = c }
                result[token.end - 2] = ')'
            }
            result[token.start] = if (raw) 'R' else '"'
            result[token.end - 1] = '"'
        }
        for (token in tokens.filter { it.kind == Kind.SYMBOL }) {
            val cpp = when (token.value) {
                "**" -> "<<"
                "**=" -> "<<="
                "^^" -> "||"
                ">>>" -> ">>="
                ">>>=" -> ">>= "
                "!is" -> "!= "
                else -> continue
            }
            cpp.forEachIndexed { index, c -> result[token.start + index] = c }
        }
        return result.concatToString()
    }

    companion object {
        private val NUMBER = Regex("""(?:0[xX][0-9a-fA-F]+[uUlL]*|0[bB][01]+[uUlL]*|(?:[0-9]+(?:\.[0-9]*)?|\.[0-9]+)(?:[eE][+-]?[0-9]+)?(?:[fF]|[uUlL]+)?)""")
        private val OFF = Regex("(?:clang-format\\s+off|@formatter\\s*:\\s*off)")
        private val ON = Regex("(?:clang-format\\s+on|@formatter\\s*:\\s*on)")
        private val STRING_PREFIXES = listOf("u8R", "uR", "UR", "LR", "u8", "f", "n", "R", "L", "u", "U")
        private val SYMBOLS = listOf("<=>", ">>>=", "**=", "<<=", ">>=", "...", "!is", ">>>", "**", "^^", "++", "--",
            "+=", "-=", "*=", "/=", "%=", "&=", "|=", "^=", "<<", ">>", "==", "!=", "<=", ">=", "&&", "||", "::", "//", "/*", "*/")
        private val SYMBOLS_BY_START = SYMBOLS.groupBy { it[0] }
        fun identifier(c: Char) = c.isLetterOrDigit() || c == '_' || c.code >= 128
        fun symbol(text: String, offset: Int): String = SYMBOLS_BY_START[text[offset]]?.firstOrNull {
            text.startsWith(it, offset) && (it != "!is" || text.getOrNull(offset + 3)?.let(::identifier) != true)
        } ?: text[offset].toString()
    }
}
