package com.bazhicc.ccscript

import com.bazhicc.ccscript.CCScriptSyntaxHighlighter.Companion.TOKEN_KEYS
import com.intellij.icons.AllIcons
import com.intellij.lexer.Lexer
import com.intellij.lexer.FlexAdapter
import com.intellij.lexer.LayeredLexer
import com.intellij.lexer.LexerBase
import com.intellij.lexer.MergingLexerAdapter
import com.intellij.lexer.StringLiteralLexer
import com.intellij.psi.StringEscapesTokenTypes
import com.intellij.psi.tree.TokenSet
import com.intellij.openapi.editor.DefaultLanguageHighlighterColors
import com.intellij.openapi.editor.HighlighterColors
import com.intellij.openapi.editor.colors.TextAttributesKey
import com.intellij.openapi.editor.colors.TextAttributesKey.createTextAttributesKey
import com.intellij.openapi.fileTypes.SyntaxHighlighter
import com.intellij.openapi.fileTypes.SyntaxHighlighterBase
import com.intellij.openapi.fileTypes.SyntaxHighlighterFactory
import com.intellij.openapi.project.Project
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.psi.TokenType
import com.intellij.psi.tree.IElementType
import com.intellij.openapi.options.colors.AttributesDescriptor
import com.intellij.openapi.options.colors.ColorDescriptor
import com.intellij.openapi.options.colors.ColorSettingsPage
import com.intellij.util.containers.stream
import javax.swing.Icon


class CCScriptSyntaxHighlighter : SyntaxHighlighterBase() {
    override fun getHighlightingLexer(): Lexer {
        // These names remain identifiers in PSI for contextual parsing, but have
        // dedicated lexical colors in the editor, including while code is incomplete.
        val mapped = object : FlexAdapter(CCScriptLexer()) {
            private var documentationBlock = false
            private fun startsDocumentationBlock() = tokenStart + 2 < bufferEnd &&
                bufferSequence[tokenStart] == '/' && bufferSequence[tokenStart + 1] == '*' &&
                bufferSequence[tokenStart + 2] in "*!"
            override fun start(buffer: CharSequence, startOffset: Int, endOffset: Int, initialState: Int) {
                documentationBlock = initialState and DOC_STATE != 0
                super.start(buffer, startOffset, endOffset, initialState and DOC_STATE.inv())
            }
            override fun getState() = super.getState() or if (documentationBlock) DOC_STATE else 0
            override fun advance() {
                if (super.getTokenType() == CCScriptTypes.COMMENT) {
                    val text = bufferSequence.subSequence(tokenStart, tokenEnd).toString()
                    if (startsDocumentationBlock()) documentationBlock = true
                    if (text.endsWith("*/")) documentationBlock = false
                }
                super.advance()
            }
            override fun getTokenType(): IElementType? {
                val type = super.getTokenType()
                if (type == null) return null
                val text = bufferSequence.subSequence(tokenStart, tokenEnd).toString()
                if (type == CCScriptTypes.COMMENT) {
                    if (documentationBlock || startsDocumentationBlock() ||
                        text.startsWith("///") || text.startsWith("//!")) return DOC_COMMENT_TOKEN
                    if (text.startsWith("/*") || super.getState() == CCScriptLexer.IN_BLOCK_COMMENT)
                        return BLOCK_COMMENT_TOKEN
                }
                if (type == CCScriptTypes.STRING_LITERAL &&
                    (super.getState() == CCScriptLexer.IN_RAW_STRING || text.startsWith("\"\"\"") ||
                        text.startsWith("R\"") || text.startsWith("LR\""))) return RAW_STRING_TOKEN
                if (type == CCScriptTypes.NUMBER_LITERAL && !text.startsWith("0x", true) &&
                    ('.' in text || 'e' in text.lowercase() || text.lastOrNull()?.lowercaseChar() in listOf('f', 'd')))
                    return FLOAT_TOKEN
                if (type != CCScriptTypes.IDENTIFIER) return type
                return when (text) {
                    "this", "Super" -> CCScriptTypes.SUPER
                    "Cast" -> CCScriptTokens.KEYWORD
                    "operator", "virtual", "using", "delete", "sizeof" -> CCScriptTokens.KEYWORD
                    "char" -> CCScriptTypes.INT8_KW
                    "float32", "float64" -> CCScriptTypes.FLOAT_KW
                    "UMETA" -> CCScriptTypes.UENUM_KW
                    else -> type
                }
            }
        }
        // The PSI lexer emits string fragments. Merge them before applying the
        // platform escape lexer, so a multi-character escape is colored as one range.
        val layered = LayeredLexer(MergingLexerAdapter(mapped, TokenSet.create(
            CCScriptTypes.STRING_LITERAL, CCScriptTypes.FSTRING_TEXT, RAW_STRING_TOKEN, DOC_COMMENT_TOKEN)))
        for (type in listOf(CCScriptTypes.STRING_LITERAL, CCScriptTypes.FSTRING_TEXT))
            layered.registerSelfStoppingLayer(
                StringLiteralLexer(StringLiteralLexer.NO_QUOTE_CHAR, type, true, "av?", true, true),
                arrayOf(type), emptyArray())
        layered.registerSelfStoppingLayer(DocumentationLexer(), arrayOf(DOC_COMMENT_TOKEN), emptyArray())
        return layered
    }

    public override fun getTokenHighlights(tokenType: IElementType): Array<TextAttributesKey> {
        if (tokenType == TokenType.BAD_CHARACTER) return BAD_CHAR_KEYS
        return TOKEN_KEYS[tokenType] ?: EMPTY_KEYS
    }

    companion object {
        private const val DOC_STATE = 256
        private val BLOCK_COMMENT_TOKEN = CCScriptTokenType("BLOCK_COMMENT_HIGHLIGHT")
        private val RAW_STRING_TOKEN = CCScriptTokenType("RAW_STRING_HIGHLIGHT")
        private val DOC_COMMENT_TOKEN = CCScriptTokenType("DOC_COMMENT_HIGHLIGHT")
        private val DOC_COMMAND_TOKEN = CCScriptTokenType("DOC_COMMAND_HIGHLIGHT")
        private val FLOAT_TOKEN = CCScriptTokenType("FLOAT_HIGHLIGHT")
        private val BAD_CHARACTER: TextAttributesKey =
            createTextAttributesKey("CCSCRIPT_BAD_CHARACTER", HighlighterColors.BAD_CHARACTER)

        private val COMMENT: TextAttributesKey =
            CCScriptCppColors.LINE_COMMENT

        private fun uniqueKey(typeName: String, fallback: TextAttributesKey): Array<TextAttributesKey> {
            return arrayOf(when (typeName) {
                "IF", "ELSE", "FOR", "WHILE", "SWITCH_KW", "CASE_KW", "DEFAULT_KW", "DO_KW" -> CCScriptCppColors.CONTROL_FLOW
                "BREAK", "CONTINUE", "RETURN" -> CCScriptCppColors.CONTROL_TRANSFER
                "VOID_KW", "INT_KW", "INT8_KW", "INT16_KW", "INT32_KW", "INT64_KW",
                "UINT_KW", "UINT8_KW", "UINT16_KW", "UINT32_KW", "UINT64_KW", "FLOAT_KW", "DOUBLE_KW", "BOOL_KW" -> CCScriptCppColors.BUILTIN_TYPE
                "SUPER" -> CCScriptCppColors.THIS
                else -> fallback
            })
        }

        private val PREPROCESSOR: TextAttributesKey =
            CCScriptCppColors.DIRECTIVE

        val OPERATION_SIGN_KEY: TextAttributesKey =
            CCScriptCppColors.OPERATOR
        val METADATA_KEY: TextAttributesKey =
            CCScriptCppColors.MACRO
        val METADATA_SPECIFIER_KEY: TextAttributesKey = CCScriptCppColors.REFLECTION_SPECIFIER
        val MEMBER_FUNCTION_KEY: TextAttributesKey = CCScriptCppColors.METHOD

        private val BAD_CHAR_KEYS = arrayOf<TextAttributesKey>(BAD_CHARACTER)
        private val COMMENT_KEYS = arrayOf<TextAttributesKey>(COMMENT)
        private val PREPROCESSOR_KEYS = arrayOf<TextAttributesKey>(PREPROCESSOR)
        private val EMPTY_KEYS = emptyArray<TextAttributesKey>()

        // Lexer-level token highlighting (token types only — no PSI node types here)
        public val TOKEN_KEYS: Map<IElementType, Array<TextAttributesKey>> = mapOf(
            RAW_STRING_TOKEN to arrayOf(CCScriptCppColors.RAW_STRING),
            DOC_COMMENT_TOKEN to arrayOf(CCScriptCppColors.DOC_COMMENT),
            DOC_COMMAND_TOKEN to arrayOf(CCScriptCppColors.DOC_COMMAND),
            StringEscapesTokenTypes.VALID_STRING_ESCAPE_TOKEN to arrayOf(CCScriptCppColors.VALID_ESCAPE),
            StringEscapesTokenTypes.INVALID_CHARACTER_ESCAPE_TOKEN to arrayOf(CCScriptCppColors.INVALID_ESCAPE),
            StringEscapesTokenTypes.INVALID_UNICODE_ESCAPE_TOKEN to arrayOf(CCScriptCppColors.INVALID_ESCAPE),
            BLOCK_COMMENT_TOKEN to arrayOf(CCScriptCppColors.BLOCK_COMMENT),
            FLOAT_TOKEN to arrayOf(CCScriptCppColors.FLOAT),
            CCScriptTokens.KEYWORD to arrayOf(CCScriptCppColors.KEYWORD),
            CCScriptTypes.IDENTIFIER to uniqueKey("IDENTIFIER", DefaultLanguageHighlighterColors.IDENTIFIER),
            CCScriptTypes.NUMBER_LITERAL to uniqueKey("NUMBER_LITERAL", CCScriptCppColors.INTEGER),
            CCScriptTypes.STRING_LITERAL to uniqueKey("STRING_LITERAL", CCScriptCppColors.STRING),
            CCScriptTypes.FSTRING_START to uniqueKey("FSTRING_START", CCScriptCppColors.STRING),
            CCScriptTypes.FSTRING_END to uniqueKey("FSTRING_END", CCScriptCppColors.STRING),
            CCScriptTypes.FSTRING_TEXT to uniqueKey("FSTRING_TEXT", CCScriptCppColors.STRING),
            CCScriptTypes.FSTRING_LBRACE to uniqueKey("FSTRING_LBRACE", CCScriptCppColors.BRACES),
            CCScriptTypes.FSTRING_RBRACE to uniqueKey("FSTRING_RBRACE", CCScriptCppColors.BRACES),
            CCScriptTypes.FSTRING_COLON to uniqueKey("FSTRING_COLON", CCScriptCppColors.STRING),
            CCScriptTypes.FSTRING_FORMAT_TEXT to uniqueKey("FSTRING_FORMAT_TEXT", CCScriptCppColors.STRING),
            CCScriptTypes.BOOL_LITERAL to uniqueKey("BOOL_LITERAL", CCScriptCppColors.KEYWORD),
            CCScriptTypes.NULLPTR_KW to uniqueKey("NULLPTR_KW", CCScriptCppColors.KEYWORD),
            CCScriptTypes.COMMENT to COMMENT_KEYS,
            // Control flow
            CCScriptTypes.BREAK to uniqueKey("BREAK", CCScriptCppColors.KEYWORD),
            CCScriptTypes.CONTINUE to uniqueKey("CONTINUE", CCScriptCppColors.KEYWORD),
            CCScriptTypes.ELSE to uniqueKey("ELSE", CCScriptCppColors.KEYWORD),
            CCScriptTypes.FOR to uniqueKey("FOR", CCScriptCppColors.KEYWORD),
            CCScriptTypes.IF to uniqueKey("IF", CCScriptCppColors.KEYWORD),
            CCScriptTypes.RETURN to uniqueKey("RETURN", CCScriptCppColors.KEYWORD),
            CCScriptTypes.WHILE to uniqueKey("WHILE", CCScriptCppColors.KEYWORD),
            CCScriptTypes.SWITCH_KW to uniqueKey("SWITCH_KW", CCScriptCppColors.KEYWORD),
            CCScriptTypes.CASE_KW to uniqueKey("CASE_KW", CCScriptCppColors.KEYWORD),
            CCScriptTypes.DEFAULT_KW to uniqueKey("DEFAULT_KW", CCScriptCppColors.KEYWORD),
            CCScriptTypes.DO_KW to uniqueKey("DO_KW", CCScriptCppColors.KEYWORD),
            // Declaration keywords
            CCScriptTypes.CONST to uniqueKey("CONST", CCScriptCppColors.KEYWORD),
            CCScriptTypes.ENUM to uniqueKey("ENUM", CCScriptCppColors.KEYWORD),
            CCScriptTypes.PUBLIC to uniqueKey("PUBLIC", CCScriptCppColors.KEYWORD),
            CCScriptTypes.STATIC to uniqueKey("STATIC", CCScriptCppColors.KEYWORD),
            CCScriptTypes.STRUCT to uniqueKey("STRUCT", CCScriptCppColors.KEYWORD),
            CCScriptTypes.CLASS to uniqueKey("CLASS", CCScriptCppColors.KEYWORD),
            CCScriptTypes.SUPER to uniqueKey("SUPER", CCScriptCppColors.KEYWORD),
            CCScriptTypes.TYPEDEF_KW to uniqueKey("TYPEDEF_KW", CCScriptCppColors.KEYWORD),
            CCScriptTypes.NAMESPACE_KW to uniqueKey("NAMESPACE_KW", CCScriptCppColors.KEYWORD),
            CCScriptTypes.EVENT_KW to uniqueKey("EVENT_KW", CCScriptCppColors.KEYWORD),
            CCScriptTypes.DELEGATE_KW to uniqueKey("DELEGATE_KW", CCScriptCppColors.KEYWORD),
            CCScriptTypes.MIXIN_KW to uniqueKey("MIXIN_KW", CCScriptCppColors.KEYWORD),
            CCScriptTypes.LOCAL_KW to uniqueKey("LOCAL_KW", CCScriptCppColors.KEYWORD),
            CCScriptTypes.ASSET_KW to uniqueKey("ASSET_KW", CCScriptCppColors.KEYWORD),
            CCScriptTypes.OF_KW to uniqueKey("OF_KW", CCScriptCppColors.KEYWORD),
            CCScriptTypes.SHARED_KW to uniqueKey("SHARED_KW", CCScriptCppColors.KEYWORD),
            CCScriptTypes.EXTERNAL_KW to uniqueKey("EXTERNAL_KW", CCScriptCppColors.KEYWORD),
            CCScriptTypes.PRIVATE_KW to uniqueKey("PRIVATE_KW", CCScriptCppColors.KEYWORD),
            CCScriptTypes.PROTECTED_KW to uniqueKey("PROTECTED_KW", CCScriptCppColors.KEYWORD),
            CCScriptTypes.OVERRIDE_KW to uniqueKey("OVERRIDE_KW", CCScriptCppColors.KEYWORD),
            CCScriptTypes.FINAL_KW to uniqueKey("FINAL_KW", CCScriptCppColors.KEYWORD),
            CCScriptTypes.EXPLICIT_KW to uniqueKey("EXPLICIT_KW", CCScriptCppColors.KEYWORD),
            CCScriptTypes.PROPERTY_KW to uniqueKey("PROPERTY_KW", CCScriptCppColors.KEYWORD),
            // Type modifier keywords
            CCScriptTypes.IN to uniqueKey("IN", CCScriptCppColors.KEYWORD),
            CCScriptTypes.OUT to uniqueKey("OUT", CCScriptCppColors.KEYWORD),
            CCScriptTypes.INOUT_KW to uniqueKey("INOUT_KW", CCScriptCppColors.KEYWORD),
            CCScriptTypes.AUTO to uniqueKey("AUTO", CCScriptCppColors.KEYWORD),
            CCScriptTypes.AUTO_KW to uniqueKey("AUTO_KW", CCScriptCppColors.KEYWORD),
            // Primitive type keywords
            CCScriptTypes.VOID_KW to uniqueKey("VOID_KW", CCScriptCppColors.KEYWORD),
            CCScriptTypes.INT_KW to uniqueKey("INT_KW", CCScriptCppColors.KEYWORD),
            CCScriptTypes.INT8_KW to uniqueKey("INT8_KW", CCScriptCppColors.KEYWORD),
            CCScriptTypes.INT16_KW to uniqueKey("INT16_KW", CCScriptCppColors.KEYWORD),
            CCScriptTypes.INT32_KW to uniqueKey("INT32_KW", CCScriptCppColors.KEYWORD),
            CCScriptTypes.INT64_KW to uniqueKey("INT64_KW", CCScriptCppColors.KEYWORD),
            CCScriptTypes.UINT_KW to uniqueKey("UINT_KW", CCScriptCppColors.KEYWORD),
            CCScriptTypes.UINT8_KW to uniqueKey("UINT8_KW", CCScriptCppColors.KEYWORD),
            CCScriptTypes.UINT16_KW to uniqueKey("UINT16_KW", CCScriptCppColors.KEYWORD),
            CCScriptTypes.UINT32_KW to uniqueKey("UINT32_KW", CCScriptCppColors.KEYWORD),
            CCScriptTypes.UINT64_KW to uniqueKey("UINT64_KW", CCScriptCppColors.KEYWORD),
            CCScriptTypes.FLOAT_KW to uniqueKey("FLOAT_KW", CCScriptCppColors.KEYWORD),
            CCScriptTypes.DOUBLE_KW to uniqueKey("DOUBLE_KW", CCScriptCppColors.KEYWORD),
            CCScriptTypes.BOOL_KW to uniqueKey("BOOL_KW", CCScriptCppColors.KEYWORD),
            // Word operators
            CCScriptTypes.NOT_KW to uniqueKey("NOT_KW", CCScriptCppColors.KEYWORD),
            CCScriptTypes.AND_KW to uniqueKey("AND_KW", CCScriptCppColors.KEYWORD),
            CCScriptTypes.OR_KW to uniqueKey("OR_KW", CCScriptCppColors.KEYWORD),
            CCScriptTypes.XOR_KW to uniqueKey("XOR_KW", CCScriptCppColors.KEYWORD),
            CCScriptTypes.IS_KW to uniqueKey("IS_KW", CCScriptCppColors.KEYWORD),
            // Unreal metadata
            CCScriptTypes.UFUNCTION_KW to uniqueKey("UFUNCTION_KW", METADATA_KEY),
            CCScriptTypes.UPROPERTY_KW to uniqueKey("UPROPERTY_KW", METADATA_KEY),
            CCScriptTypes.UCLASS_KW to uniqueKey("UCLASS_KW", METADATA_KEY),
            CCScriptTypes.USTRUCT_KW to uniqueKey("USTRUCT_KW", METADATA_KEY),
            CCScriptTypes.UENUM_KW to uniqueKey("UENUM_KW", METADATA_KEY),
            CCScriptTypes.UINTERFACE_KW to uniqueKey("UINTERFACE_KW", METADATA_KEY),
            CCScriptTypes.INTERFACE_KW to uniqueKey("INTERFACE_KW", CCScriptCppColors.KEYWORD),
            CCScriptTypes.PLUSPLUS to uniqueKey("PLUSPLUS", OPERATION_SIGN_KEY),
            CCScriptTypes.MINUSMINUS to uniqueKey("MINUSMINUS", OPERATION_SIGN_KEY),
            CCScriptTypes.QUEST to uniqueKey("QUEST", OPERATION_SIGN_KEY),
            CCScriptTypes.TILDE to uniqueKey("TILDE", OPERATION_SIGN_KEY),
            CCScriptTypes.AT to uniqueKey("AT", OPERATION_SIGN_KEY),
            CCScriptTypes.SHA to PREPROCESSOR_KEYS,
            CCScriptTypes.EQ to uniqueKey("EQ", OPERATION_SIGN_KEY),
            CCScriptTypes.EQEQ to uniqueKey("EQEQ", OPERATION_SIGN_KEY),
            CCScriptTypes.THREE_WAY to uniqueKey("THREE_WAY", OPERATION_SIGN_KEY),
            CCScriptTypes.EXCLEQ to uniqueKey("EXCLEQ", OPERATION_SIGN_KEY),
            CCScriptTypes.EXCL to uniqueKey("EXCL", OPERATION_SIGN_KEY),
            CCScriptTypes.PLUS to uniqueKey("PLUS", OPERATION_SIGN_KEY),
            CCScriptTypes.MINUS to uniqueKey("MINUS", OPERATION_SIGN_KEY),
            CCScriptTypes.MUL to uniqueKey("MUL", OPERATION_SIGN_KEY),
            CCScriptTypes.DIV to uniqueKey("DIV", OPERATION_SIGN_KEY),
            CCScriptTypes.REM to uniqueKey("REM", OPERATION_SIGN_KEY),
            CCScriptTypes.AND to uniqueKey("AND", OPERATION_SIGN_KEY),
            CCScriptTypes.OR to uniqueKey("OR", OPERATION_SIGN_KEY),
            CCScriptTypes.XOR to uniqueKey("XOR", OPERATION_SIGN_KEY),
            CCScriptTypes.LT to uniqueKey("LT", OPERATION_SIGN_KEY),
            CCScriptTypes.GT to uniqueKey("GT", OPERATION_SIGN_KEY),
            CCScriptTypes.GTEQ to uniqueKey("GTEQ", OPERATION_SIGN_KEY),
            CCScriptTypes.LTEQ to uniqueKey("LTEQ", OPERATION_SIGN_KEY),
            CCScriptTypes.LTLT to uniqueKey("LTLT", OPERATION_SIGN_KEY),
            CCScriptTypes.POWER to uniqueKey("POWER", OPERATION_SIGN_KEY),
            CCScriptTypes.ANDAND to uniqueKey("ANDAND", OPERATION_SIGN_KEY),
            CCScriptTypes.OROR to uniqueKey("OROR", OPERATION_SIGN_KEY),
            CCScriptTypes.PLUSEQ to uniqueKey("PLUSEQ", OPERATION_SIGN_KEY),
            CCScriptTypes.MINUSEQ to uniqueKey("MINUSEQ", OPERATION_SIGN_KEY),
            CCScriptTypes.MULEQ to uniqueKey("MULEQ", OPERATION_SIGN_KEY),
            CCScriptTypes.POWEREQ to uniqueKey("POWEREQ", OPERATION_SIGN_KEY),
            CCScriptTypes.DIVEQ to uniqueKey("DIVEQ", OPERATION_SIGN_KEY),
            CCScriptTypes.REMEQ to uniqueKey("REMEQ", OPERATION_SIGN_KEY),
            CCScriptTypes.ANDEQ to uniqueKey("ANDEQ", OPERATION_SIGN_KEY),
            CCScriptTypes.OREQ to uniqueKey("OREQ", OPERATION_SIGN_KEY),
            CCScriptTypes.XOREQ to uniqueKey("XOREQ", OPERATION_SIGN_KEY),
            CCScriptTypes.LSHIFTEQ to uniqueKey("LSHIFTEQ", OPERATION_SIGN_KEY),
            CCScriptTypes.RSHIFTEQ to uniqueKey("RSHIFTEQ", OPERATION_SIGN_KEY),
            CCScriptTypes.RRSHIFTEQ to uniqueKey("RRSHIFTEQ", OPERATION_SIGN_KEY),
            CCScriptTypes.COLON to uniqueKey("COLON", OPERATION_SIGN_KEY),
            CCScriptTypes.COLONCOLON to uniqueKey("COLONCOLON", OPERATION_SIGN_KEY),
            CCScriptTypes.DOT to uniqueKey("DOT", CCScriptCppColors.DOT),
            CCScriptTypes.COMMA to uniqueKey("COMMA", CCScriptCppColors.COMMA),
            CCScriptTypes.SEMICOLON to uniqueKey("SEMICOLON", CCScriptCppColors.SEMICOLON),
            CCScriptTypes.LBRACE to uniqueKey("LBRACE", CCScriptCppColors.BRACES),
            CCScriptTypes.RBRACE to uniqueKey("RBRACE", CCScriptCppColors.BRACES),
            CCScriptTypes.LPAREN to uniqueKey("LPAREN", CCScriptCppColors.PARENTHESES),
            CCScriptTypes.RPAREN to uniqueKey("RPAREN", CCScriptCppColors.PARENTHESES),
            CCScriptTypes.LBRACK to uniqueKey("LBRACK", CCScriptCppColors.BRACKETS),
            CCScriptTypes.RBRACK to uniqueKey("RBRACK", CCScriptCppColors.BRACKETS),
            // Preprocessor directives
            CCScriptTypes.PP_IF to PREPROCESSOR_KEYS,
            CCScriptTypes.PP_ELIF to PREPROCESSOR_KEYS,
            CCScriptTypes.PP_ELSE to PREPROCESSOR_KEYS,
            CCScriptTypes.PP_ENDIF to PREPROCESSOR_KEYS,
            CCScriptTypes.PP_DEFINE to PREPROCESSOR_KEYS,
        )

        // Semantic color keys — used by CCScriptAnnotator, not by the lexer highlighter
        val CLASS_NAME_KEY: TextAttributesKey =
            CCScriptCppColors.CLASS
        val FUNCTION_DECLARATION_KEY: TextAttributesKey =
            CCScriptCppColors.FUNCTION
        val FUNCTION_CALL_KEY: TextAttributesKey =
            CCScriptCppColors.FUNCTION
        val PARAMETER_KEY: TextAttributesKey =
            CCScriptCppColors.PARAMETER
        val INSTANCE_FIELD_KEY: TextAttributesKey =
            CCScriptCppColors.FIELD
        val TYPE_REF_KEY: TextAttributesKey =
            CCScriptCppColors.CLASS
        val UNREAL_TYPE_KEY: TextAttributesKey =
            CCScriptCppColors.CLASS
        val LOCAL_VARIABLE_KEY: TextAttributesKey =
            CCScriptCppColors.LOCAL
        val GLOBAL_VARIABLE_KEY: TextAttributesKey =
            CCScriptCppColors.GLOBAL
        val NAMESPACE_KEY: TextAttributesKey =
            CCScriptCppColors.NAMESPACE
        val ENUM_CONSTANT_KEY: TextAttributesKey =
            CCScriptCppColors.ENUM_CONSTANT

        val SEMANTIC_KEYS: Map<String, TextAttributesKey> = mapOf(
            "Struct field" to CCScriptCppColors.STRUCT_FIELD,
            "Overloaded operator" to CCScriptCppColors.OVERLOADED_OPERATOR,
            "Class/struct name"       to CLASS_NAME_KEY,
            "Function declaration"    to FUNCTION_DECLARATION_KEY,
            "Function call"           to FUNCTION_CALL_KEY,
            "Member function"         to MEMBER_FUNCTION_KEY,
            "Struct type"             to CCScriptCppColors.STRUCT,
            "Enum type"               to CCScriptCppColors.ENUM,
            "Type alias"              to CCScriptCppColors.TYPEDEF,
            "Parameter"               to PARAMETER_KEY,
            "Instance field"          to INSTANCE_FIELD_KEY,
            "Type reference"          to TYPE_REF_KEY,
            "Unreal type (U/A/F/E/T)" to UNREAL_TYPE_KEY,
            "Local variable"          to LOCAL_VARIABLE_KEY,
            "Global variable"         to GLOBAL_VARIABLE_KEY,
            "Namespace"               to NAMESPACE_KEY,
            "Enum constant"           to ENUM_CONSTANT_KEY,
            "Unreal macro"            to METADATA_KEY,
            "Unreal reflection specifier" to METADATA_SPECIFIER_KEY,
            "Operator"                to OPERATION_SIGN_KEY,
        )
    }

    private class DocumentationLexer : LexerBase() {
        private var buffer: CharSequence = ""
        private var end = 0
        private var offset = 0
        private var tokenEnd = 0
        private var command = false
        private val pattern = Regex("[\\\\@][A-Za-z]+")
        override fun start(buffer: CharSequence, startOffset: Int, endOffset: Int, initialState: Int) {
            this.buffer = buffer
            end = endOffset
            offset = startOffset
            locate()
        }
        private fun locate() {
            val match = pattern.find(buffer, offset)?.takeIf { it.range.last < end }
            command = match?.range?.first == offset
            tokenEnd = if (command) match!!.range.last + 1 else match?.range?.first ?: end
        }
        override fun getState() = 0
        override fun getTokenType(): IElementType? = if (offset >= end) null else if (command) DOC_COMMAND_TOKEN else DOC_COMMENT_TOKEN
        override fun getTokenStart() = offset
        override fun getTokenEnd() = tokenEnd
        override fun getBufferSequence() = buffer
        override fun getBufferEnd() = end
        override fun advance() { offset = tokenEnd; locate() }
    }
}
