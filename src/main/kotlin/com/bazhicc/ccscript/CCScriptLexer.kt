package com.bazhicc.ccscript

import com.intellij.lexer.FlexLexer
import com.intellij.psi.TokenType
import com.intellij.psi.tree.IElementType

/** In-memory Unicode DFA scanner implemented in Kotlin, preserving all original lexical states. */
class CCScriptLexer : FlexLexer {
    private var buffer: CharSequence = ""
    private var end = 0
    private var start = 0
    private var marked = 0
    private var lexicalState = YYINITIAL
    private var fstringBraceDepth = 0
    private var fstringParenDepth = 0
    private var fstringBracketDepth = 0
    private var fstringTernaryDepth = 0
    private var fstringIsDouble = false
    private var fstringReturnState = YYINITIAL

    override fun getTokenStart() = start
    override fun getTokenEnd() = marked
    override fun yystate() = lexicalState
    override fun yybegin(newState: Int) { lexicalState = newState }
    override fun reset(buffer: CharSequence, start: Int, end: Int, initialState: Int) {
        this.buffer = buffer
        this.end = end
        this.start = start
        this.marked = start
        if (initialState == YYINITIAL) {
            resetInterpolation()
            fstringIsDouble = false
            fstringReturnState = YYINITIAL
        }
        yybegin(initialState)
    }

    private fun resetInterpolation() {
        fstringBraceDepth = 0
        fstringParenDepth = 0
        fstringBracketDepth = 0
        fstringTernaryDepth = 0
    }

    private fun atInterpolationRoot() =
        fstringBraceDepth == 0 && fstringParenDepth == 0 && fstringBracketDepth == 0

    override fun advance(): IElementType? {
        val tables = CCScriptLexerTables
        while (true) {
            start = marked
            if (start < end) {
                if (lexicalState == IN_STRING_DQ || lexicalState == IN_STRING_SQ) {
                    return quotedStringToken()
                }
                if (lexicalState == YYINITIAL && buffer[start] == '#') {
                    conditionalDirective()?.let { return it }
                }
                if (lexicalState == YYINITIAL) dialectToken()?.let { return it }
            }
            var current = start
            var state = tables.ZZ_LEXSTATE[lexicalState]
            var action = if ((tables.ZZ_ATTRIBUTE[state] and 1) == 1) state else -1
            while (current < end) {
                val codePoint = Character.codePointAt(buffer, current)
                current += Character.charCount(codePoint)
                val low = codePoint and 255
                val charClass = tables.ZZ_CMAP_BLOCKS[if (low == codePoint) low else tables.ZZ_CMAP_TOP[codePoint shr 8] or low]
                val next = tables.ZZ_TRANS[tables.ZZ_ROWMAP[state] + charClass]
                if (next == -1) break
                state = next
                val attributes = tables.ZZ_ATTRIBUTE[state]
                if ((attributes and 1) == 1) {
                    action = state
                    marked = current
                    if ((attributes and 8) == 8) break
                }
            }
            if (start == end) {
                val token = when (lexicalState) {
                    IN_BLOCK_COMMENT -> CCScriptTypes.COMMENT
                    IN_STRING_DQ, IN_STRING_SQ, IN_RAW_STRING -> CCScriptTypes.STRING_LITERAL
                    IN_FSTRING_DQ, IN_FSTRING_SQ, IN_FSTRING_FORMAT -> CCScriptTypes.FSTRING_END
                    else -> return null
                }
                yybegin(YYINITIAL)
                fstringReturnState = YYINITIAL
                return token
            }
            when (if (action < 0) action else tables.ZZ_ACTION[action]) {
                1 -> { return TokenType.BAD_CHARACTER; }
                2 -> { return TokenType.WHITE_SPACE; }
                3 -> { return CCScriptTypes.EXCL; }
                4 -> { yybegin(IN_STRING_DQ); return CCScriptTypes.STRING_LITERAL; }
                5 -> { return CCScriptTypes.SHA; }
                6 -> { return CCScriptTypes.REM; }
                7 -> { return CCScriptTypes.AND; }
                8 -> { yybegin(IN_STRING_SQ); return CCScriptTypes.STRING_LITERAL; }
                9 -> { if (lexicalState == IN_FSTRING_INTERP) fstringParenDepth++; return CCScriptTypes.LPAREN; }
                10 -> { if (lexicalState == IN_FSTRING_INTERP && fstringParenDepth > 0) fstringParenDepth--; return CCScriptTypes.RPAREN; }
                11 -> { return CCScriptTypes.MUL; }
                12 -> { return CCScriptTypes.PLUS; }
                13 -> { return CCScriptTypes.COMMA; }
                14 -> { return CCScriptTypes.MINUS; }
                15 -> { return CCScriptTypes.DOT; }
                16 -> { return CCScriptTypes.DIV; }
                17 -> { return CCScriptTypes.NUMBER_LITERAL; }
                18 -> { return CCScriptTypes.COLON; }
                19 -> { return CCScriptTypes.SEMICOLON; }
                20 -> { return CCScriptTypes.LT; }
                21 -> { return CCScriptTypes.EQ; }
                22 -> { return CCScriptTypes.GT; }
                23 -> { if (lexicalState == IN_FSTRING_INTERP && atInterpolationRoot()) fstringTernaryDepth++; return CCScriptTypes.QUEST; }
                24 -> { return CCScriptTypes.AT; }
                25 -> {
                    return if (marked - start == 5 && buffer.regionMatches(start, "local", 0, 5))
                        CCScriptTypes.LOCAL_KW else CCScriptTypes.IDENTIFIER
                }
                26 -> { if (lexicalState == IN_FSTRING_INTERP) fstringBracketDepth++; return CCScriptTypes.LBRACK; }
                27 -> { if (lexicalState == IN_FSTRING_INTERP && fstringBracketDepth > 0) fstringBracketDepth--; return CCScriptTypes.RBRACK; }
                28 -> { return CCScriptTypes.XOR; }
                29 -> { return CCScriptTypes.LBRACE; }
                30 -> { return CCScriptTypes.OR; }
                31 -> { return CCScriptTypes.RBRACE; }
                32 -> { return CCScriptTypes.TILDE; }
                33 -> { return CCScriptTypes.COMMENT; }
                34 -> { return CCScriptTypes.STRING_LITERAL; }
                35 -> { val ret = fstringReturnState; fstringReturnState=YYINITIAL; yybegin(ret); return CCScriptTypes.STRING_LITERAL; }
                36 -> { return CCScriptTypes.FSTRING_TEXT; }
                37 -> { yybegin(YYINITIAL); return CCScriptTypes.FSTRING_END; }
                38 -> { resetInterpolation(); yybegin(IN_FSTRING_INTERP); return CCScriptTypes.FSTRING_LBRACE; }
                39 -> { fstringReturnState=IN_FSTRING_INTERP; yybegin(IN_STRING_DQ); return CCScriptTypes.STRING_LITERAL; }
                40 -> { fstringReturnState=IN_FSTRING_INTERP; yybegin(IN_STRING_SQ); return CCScriptTypes.STRING_LITERAL; }
                41 -> {
                    // Colons in calls, subscripts and conditional expressions belong to CCScript.
                    // Only a colon after the complete interpolation starts a format suffix.
                    if (!atInterpolationRoot()) return CCScriptTypes.COLON
                    if (fstringTernaryDepth > 0) {
                        fstringTernaryDepth--
                        return CCScriptTypes.COLON
                    }
                    yybegin(IN_FSTRING_FORMAT)
                    return CCScriptTypes.FSTRING_COLON
                }
                42 -> { fstringBraceDepth++; return CCScriptTypes.LBRACE; }
                43 -> { if (fstringBraceDepth > 0) { fstringBraceDepth--; return CCScriptTypes.RBRACE; }
	          yybegin(if (fstringIsDouble) IN_FSTRING_DQ else IN_FSTRING_SQ);
	          return CCScriptTypes.FSTRING_RBRACE; }
                44 -> { return CCScriptTypes.FSTRING_FORMAT_TEXT; }
                45 -> { yybegin(if (fstringIsDouble) IN_FSTRING_DQ else IN_FSTRING_SQ);
	            return CCScriptTypes.FSTRING_RBRACE; }
                46 -> { return CCScriptTypes.EXCLEQ; }
                47 -> { return CCScriptTypes.REMEQ; }
                48 -> { return CCScriptTypes.ANDAND; }
                49 -> { return CCScriptTypes.ANDEQ; }
                50 -> { return CCScriptTypes.POWER; }
                51 -> { return CCScriptTypes.MULEQ; }
                52 -> { return CCScriptTypes.PLUSPLUS; }
                53 -> { return CCScriptTypes.PLUSEQ; }
                54 -> { return CCScriptTypes.MINUSMINUS; }
                55 -> { return CCScriptTypes.MINUSEQ; }
                56 -> { fstringReturnState=YYINITIAL; yybegin(IN_BLOCK_COMMENT); return CCScriptTypes.COMMENT; }
                57 -> { return CCScriptTypes.DIVEQ; }
                58 -> { return CCScriptTypes.COLONCOLON; }
                59 -> { return CCScriptTypes.LTLT; }
                60 -> { return CCScriptTypes.LTEQ; }
                61 -> { return CCScriptTypes.EQEQ; }
                62 -> { return CCScriptTypes.GTEQ; }
                63 -> { return CCScriptTypes.XOREQ; }
                64 -> { return CCScriptTypes.DO_KW; }
                65 -> { fstringIsDouble=true;  yybegin(IN_FSTRING_DQ); return CCScriptTypes.FSTRING_START; }
                66 -> { fstringIsDouble=false; yybegin(IN_FSTRING_SQ); return CCScriptTypes.FSTRING_START; }
                67 -> { return CCScriptTypes.IF; }
                68 -> { return CCScriptTypes.IN; }
                69 -> { return CCScriptTypes.IS_KW; }
                70 -> { return CCScriptTypes.OF_KW; }
                71 -> { return CCScriptTypes.OR_KW; }
                72 -> { return CCScriptTypes.OREQ; }
                73 -> { return CCScriptTypes.OROR; }
                74 -> { yybegin(fstringReturnState); fstringReturnState=YYINITIAL; return CCScriptTypes.COMMENT; }
                75 -> { fstringReturnState=IN_FSTRING_INTERP; yybegin(IN_BLOCK_COMMENT); return CCScriptTypes.COMMENT; }
                76 -> { yybegin(IN_RAW_STRING); return CCScriptTypes.STRING_LITERAL; }
                77 -> { return CCScriptTypes.POWEREQ; }
                78 -> { return CCScriptTypes.LSHIFTEQ; }
                79 -> { return CCScriptTypes.RSHIFTEQ; }
                80 -> { return CCScriptTypes.AND_KW; }
                81 -> { return CCScriptTypes.FOR; }
                82 -> { return CCScriptTypes.INT_KW; }
                83 -> { return CCScriptTypes.NOT_KW; }
                84 -> { return CCScriptTypes.OUT; }
                85 -> { return CCScriptTypes.XOR_KW; }
                86 -> { fstringReturnState=IN_FSTRING_INTERP; yybegin(IN_RAW_STRING); return CCScriptTypes.STRING_LITERAL; }
                87 -> { return CCScriptTypes.PP_IF; }
                88 -> { return CCScriptTypes.RRSHIFTEQ; }
                89 -> { return CCScriptTypes.AUTO; }
                90 -> { return CCScriptTypes.NULLPTR_KW; }
                91 -> { return CCScriptTypes.BOOL_LITERAL; }
                92 -> { return CCScriptTypes.AUTO_KW; }
                93 -> { return CCScriptTypes.BOOL_KW; }
                94 -> { return CCScriptTypes.CASE_KW; }
                95 -> { return CCScriptTypes.ELSE; }
                96 -> { return CCScriptTypes.ENUM; }
                97 -> { return CCScriptTypes.INT8_KW; }
                98 -> { return CCScriptTypes.UINT_KW; }
                99 -> { return CCScriptTypes.VOID_KW; }
                100 -> { return CCScriptTypes.PP_ELSE; }
                101 -> { return CCScriptTypes.UENUM_KW; }
                102 -> { return CCScriptTypes.ASSET_KW; }
                103 -> { return CCScriptTypes.BREAK; }
                104 -> { return CCScriptTypes.CLASS; }
                105 -> { return CCScriptTypes.CONST; }
                106 -> { return CCScriptTypes.EVENT_KW; }
                107 -> { return CCScriptTypes.FINAL_KW; }
                108 -> { return CCScriptTypes.FLOAT_KW; }
                109 -> { return CCScriptTypes.INOUT_KW; }
                110 -> { return CCScriptTypes.INT16_KW; }
                111 -> { return CCScriptTypes.INT32_KW; }
                112 -> { return CCScriptTypes.INT64_KW; }
                113 -> { return CCScriptTypes.MIXIN_KW; }
                114 -> { return CCScriptTypes.SUPER; }
                115 -> { return CCScriptTypes.UINT8_KW; }
                116 -> { return CCScriptTypes.WHILE; }
                117 -> { return CCScriptTypes.PP_ELIF; }
                118 -> { return CCScriptTypes.PP_ENDIF; }
                119 -> { return CCScriptTypes.UCLASS_KW; }
                120 -> { return CCScriptTypes.DOUBLE_KW; }
                121 -> { return CCScriptTypes.PUBLIC; }
                122 -> { return CCScriptTypes.RETURN; }
                123 -> { return CCScriptTypes.SHARED_KW; }
                124 -> { return CCScriptTypes.STATIC; }
                125 -> { return CCScriptTypes.STRUCT; }
                126 -> { return CCScriptTypes.SWITCH_KW; }
                127 -> { return CCScriptTypes.UINT16_KW; }
                128 -> { return CCScriptTypes.UINT32_KW; }
                129 -> { return CCScriptTypes.UINT64_KW; }
                130 -> { return CCScriptTypes.USTRUCT_KW; }
                131 -> { return CCScriptTypes.DEFAULT_KW; }
                132 -> { return CCScriptTypes.PRIVATE_KW; }
                133 -> { return CCScriptTypes.TYPEDEF_KW; }
                134 -> { return CCScriptTypes.PP_DEFINE; }
                135 -> { return CCScriptTypes.CONTINUE; }
                136 -> { return CCScriptTypes.DELEGATE_KW; }
                137 -> { return CCScriptTypes.EXPLICIT_KW; }
                138 -> { return CCScriptTypes.EXTERNAL_KW; }
                139 -> { return CCScriptTypes.OVERRIDE_KW; }
                140 -> { return CCScriptTypes.PROPERTY_KW; }
                141 -> { return CCScriptTypes.UFUNCTION_KW; }
                142 -> { return CCScriptTypes.UPROPERTY_KW; }
                143 -> { return CCScriptTypes.INTERFACE_KW; }
                144 -> { return CCScriptTypes.NAMESPACE_KW; }
                145 -> { return CCScriptTypes.PROTECTED_KW; }
                146 -> { return CCScriptTypes.UINTERFACE_KW; }
                else -> error("Unable to scan token at $start")
            }
        }
    }

    /** Scan C++ literal spellings before the retained DFA, without changing source offsets. */
    private fun dialectToken(): IElementType? {
        if (buffer.startsWith("<=>", start)) {
            marked = start + 3
            return CCScriptTypes.THREE_WAY
        }
        val rawPrefix = when {
            buffer.startsWith("LR\"", start) -> 3
            buffer.startsWith("R\"", start) -> 2
            else -> 0
        }
        if (rawPrefix != 0) {
            var open = start + rawPrefix
            while (open < end && open - start - rawPrefix <= 16 && buffer[open] !in "(\r\n \\)\t") open++
            if (open < end && buffer[open] == '(') {
                val delimiter = buffer.subSequence(start + rawPrefix, open).toString()
                val closing = ")$delimiter\""
                val close = buffer.indexOf(closing, open + 1)
                marked = if (close < 0 || close + closing.length > end) end else close + closing.length
                return CCScriptTypes.STRING_LITERAL
            }
        }
        if (buffer[start] == 'L' && start + 1 < end && buffer[start + 1] in "\"'") {
            val quote = buffer[start + 1]
            var i = start + 2
            while (i < end) {
                if (buffer[i] == '\\') i = (i + 2).coerceAtMost(end)
                else if (buffer[i++] == quote) break
            }
            marked = i
            return CCScriptTypes.STRING_LITERAL
        }
        if (buffer[start].isDigit() || buffer[start] == '.' && start + 1 < end && buffer[start + 1].isDigit()) {
            val number = CPP_NUMBER.find(buffer, start)
            if (number != null && number.range.first == start) {
                marked = (number.range.last + 1).coerceAtMost(end)
                return CCScriptTypes.NUMBER_LITERAL
            }
        }
        return null
    }

    private fun quotedStringToken(): IElementType {
        val quote = if (lexicalState == IN_STRING_DQ) '"' else '\''
        if (buffer[marked] == quote) {
            marked++
            yybegin(fstringReturnState)
            fstringReturnState = YYINITIAL
        } else {
            // Consume escape pairs together: an odd run of backslashes escapes the
            // quote, while an even run leaves it as the closing delimiter.
            while (marked < end && buffer[marked] != quote) {
                marked += if (buffer[marked] == '\\' && marked + 1 < end) 2 else 1
            }
        }
        return CCScriptTypes.STRING_LITERAL
    }

    private fun conditionalDirective(): IElementType? {
        // The retained DFA handles #if, but lacks the engine's #ifdef/#ifndef forms.
        val directive = when {
            buffer.regionMatches(start, "#ifdef", 0, 6) -> "#ifdef"
            buffer.regionMatches(start, "#ifndef", 0, 7) -> "#ifndef"
            else -> return null
        }
        val after = start + directive.length
        if (after > end || (after < end && !buffer[after].isWhitespace())) return null
        marked = after
        while (marked < end && buffer[marked] != '\r' && buffer[marked] != '\n') marked++
        return CCScriptTypes.PP_IF
    }

    companion object {
        private val CPP_NUMBER = Regex("""(?:0[xX](?:[0-9a-fA-F]+(?:\.[0-9a-fA-F]*)?|\.[0-9a-fA-F]+)[pP][+-]?[0-9]+[fFlL]?|(?:[0-9]+\.[0-9]*|\.[0-9]+)(?:[eE][+-]?[0-9]+)?[fF]?|[0-9]+[eE][+-]?[0-9]+[fF]?|0[xX][0-9a-fA-F]+[uUlL]*|0[bB][01]+[uUlL]*|[0-9]+[uUlL]*)""")
        const val YYINITIAL = 0
        const val IN_BLOCK_COMMENT = 2
        const val IN_STRING_DQ = 4
        const val IN_STRING_SQ = 6
        const val IN_RAW_STRING = 8
        const val IN_FSTRING_DQ = 10
        const val IN_FSTRING_SQ = 12
        const val IN_FSTRING_INTERP = 14
        const val IN_FSTRING_FORMAT = 16
    }
}
