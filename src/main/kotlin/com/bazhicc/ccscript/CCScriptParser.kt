// Native Kotlin PSI; preserves the complete grammar and tree layout of the pre-migration parser.
package com.bazhicc.ccscript

import com.intellij.lang.ASTNode
import com.intellij.lang.PsiBuilder
import com.intellij.lang.PsiParser
import com.intellij.lang.LightPsiParser
import com.intellij.lang.parser.GeneratedParserUtilBase.*
import com.intellij.psi.tree.IElementType

/** Recursive descent parser with full precedence, pinned sections and recovery rules. */
class CCScriptParser : PsiParser, LightPsiParser {
    override fun parse(root: IElementType, builder: PsiBuilder): ASTNode {
        parseLight(root, builder)
        return builder.treeBuilt
    }

    override fun parseLight(root: IElementType, originalBuilder: PsiBuilder) {
        val builder = adapt_builder_(root, originalBuilder, this, EXTENDS_SETS)
        val marker = enter_section_(builder, 0, _COLLAPSE_, null)
        val result = Script(builder, 1)
        exit_section_(builder, 0, marker, root, result, true, TRUE_CONDITION)
    }

    companion object {
        // Keep individual '>' tokens for nested template closers; combine only adjacent operators in expressions.
        private fun repeatedToken(builder: PsiBuilder, token: IElementType, count: Int): Boolean {
            if ((0 until count).any { builder.rawLookup(it) != token }) return false
            repeat(count) { builder.advanceLexer() }
            return true
        }

        private fun AccessLabel(builder: PsiBuilder): Boolean {
            if (builder.tokenType !in setOf(CCScriptTypes.PUBLIC, CCScriptTypes.PRIVATE_KW, CCScriptTypes.PROTECTED_KW) ||
                builder.lookAhead(1) != CCScriptTypes.COLON) return false
            builder.advanceLexer()
            builder.advanceLexer()
            return true
        }

        /** Preserve an operator-function-id as the declaration/reference name, including conversion types. */
        private fun FunctionName(builder: PsiBuilder, level: Int): Boolean {
            if (builder.tokenText != "operator") return identifier(builder, level)
            val name = builder.mark()
            builder.advanceLexer()
            val token = builder.tokenType
            val success = when {
                token == CCScriptTypes.LPAREN && builder.lookAhead(1) == CCScriptTypes.RPAREN ||
                    token == CCScriptTypes.LBRACK && builder.lookAhead(1) == CCScriptTypes.RBRACK -> {
                    builder.advanceLexer(); builder.advanceLexer(); true
                }
                token in OPERATOR_TOKENS -> {
                    builder.advanceLexer()
                    if (token == CCScriptTypes.GT && builder.tokenType == CCScriptTypes.GT) builder.advanceLexer()
                    true
                }
                else -> TypeRef(builder, level + 1).also { if (it) TypeMod(builder, level + 1) }
            }
            if (!success) { name.rollbackTo(); return false }
            name.collapse(CCScriptTypes.IDENTIFIER)
            return true
        }

        private val OPERATOR_TOKENS = setOf(CCScriptTypes.PLUS, CCScriptTypes.MINUS, CCScriptTypes.MUL,
            CCScriptTypes.DIV, CCScriptTypes.REM, CCScriptTypes.AND, CCScriptTypes.OR, CCScriptTypes.XOR,
            CCScriptTypes.TILDE, CCScriptTypes.EXCL, CCScriptTypes.PLUSPLUS, CCScriptTypes.MINUSMINUS,
            CCScriptTypes.EQ, CCScriptTypes.PLUSEQ, CCScriptTypes.MINUSEQ, CCScriptTypes.MULEQ,
            CCScriptTypes.DIVEQ, CCScriptTypes.REMEQ, CCScriptTypes.ANDEQ, CCScriptTypes.OREQ,
            CCScriptTypes.XOREQ, CCScriptTypes.LSHIFTEQ, CCScriptTypes.RSHIFTEQ,
            CCScriptTypes.EQEQ, CCScriptTypes.EXCLEQ, CCScriptTypes.LT, CCScriptTypes.GT,
            CCScriptTypes.LTEQ, CCScriptTypes.GTEQ, CCScriptTypes.THREE_WAY, CCScriptTypes.LTLT,
            CCScriptTypes.ANDAND, CCScriptTypes.OROR, CCScriptTypes.COMMA)

        private fun UsingDecl(builder: PsiBuilder, level: Int): Boolean {
            if (builder.tokenText != "using") return false
            val marker = builder.mark()
            builder.remapCurrentToken(CCScriptTypes.TYPEDEF_KW)
            builder.advanceLexer()
            if (builder.tokenType == CCScriptTypes.SUPER) builder.remapCurrentToken(CCScriptTypes.IDENTIFIER)
            val result = identifier(builder, level + 1) && consumeToken(builder, CCScriptTypes.EQ) &&
                TypeRef(builder, level + 1) && consumeToken(builder, CCScriptTypes.SEMICOLON)
            if (result) marker.done(CCScriptTypes.TYPEDEF_DECL) else marker.rollbackTo()
            return result
        }

        private fun DelegateMacro(builder: PsiBuilder, level: Int): Boolean {
            val spelling = builder.tokenText ?: return false
            if (!DELEGATE_MACRO.matches(spelling)) return false
            val declaration = builder.mark()
            val event = spelling.contains("MULTICAST")
            builder.remapCurrentToken(if (event) CCScriptTypes.EVENT_KW else CCScriptTypes.DELEGATE_KW)
            builder.advanceLexer()
            var success = consumeToken(builder, CCScriptTypes.LPAREN)
            val function = builder.mark()
            if (spelling.contains("RetVal")) success = success && TypeRef(builder, level + 1) &&
                consumeToken(builder, CCScriptTypes.COMMA)
            success = success && identifier(builder, level + 1)
            val parameters = builder.mark()
            while (success && builder.tokenType == CCScriptTypes.COMMA) {
                builder.advanceLexer()
                val parameter = builder.mark()
                success = DeclarationSpecifier(builder, level + 1) && consumeToken(builder, CCScriptTypes.COMMA) &&
                    identifier(builder, level + 1)
                if (success) parameter.done(CCScriptTypes.PARAMETER_DECL) else parameter.drop()
            }
            parameters.done(CCScriptTypes.PARAMETER_LIST)
            function.done(CCScriptTypes.FUNCTION_DECL)
            success = success && consumeToken(builder, CCScriptTypes.RPAREN) && consumeToken(builder, CCScriptTypes.SEMICOLON)
            if (success) declaration.done(if (event) CCScriptTypes.EVENT_DECL else CCScriptTypes.DELEGATE_DECL)
            else declaration.rollbackTo()
            return success
        }

        private val DELEGATE_MACRO = Regex("DECLARE_DYNAMIC_(?:MULTICAST_)?DELEGATE(?:_RetVal)?(?:_(?:OneParam|TwoParams|ThreeParams|FourParams|FiveParams|SixParams|SevenParams|EightParams|NineParams))?")

        private fun FallthroughAttribute(builder: PsiBuilder): Boolean {
            if (builder.tokenType != CCScriptTypes.LBRACK || builder.lookAhead(1) != CCScriptTypes.LBRACK) return false
            val marker = builder.mark()
            builder.advanceLexer(); builder.advanceLexer()
            val result = builder.tokenText == "fallthrough"
            if (result) builder.advanceLexer()
            val complete = result && consumeToken(builder, CCScriptTypes.RBRACK) && consumeToken(builder, CCScriptTypes.RBRACK) &&
                consumeToken(builder, CCScriptTypes.SEMICOLON)
            if (complete) marker.done(CCScriptTypes.STATEMENT) else marker.rollbackTo()
            return complete
        }

        private fun ThreeWayExpr(builder: PsiBuilder, level: Int): Boolean {
            val marker = builder.mark()
            if (!ShiftExpr(builder, level + 1)) { marker.rollbackTo(); return false }
            var comparison = false
            while (builder.tokenType == CCScriptTypes.THREE_WAY) {
                comparison = true
                builder.advanceLexer()
                if (!report_error_(builder, ShiftExpr(builder, level + 1))) break
            }
            if (comparison) marker.done(CCScriptTypes.RELATIONAL_EXPR) else marker.drop()
            return true
        }

        private val EXTENDS_SETS = arrayOf(
    create_token_set_(CCScriptTypes.ADD_EXPR, CCScriptTypes.ASSIGNMENT_EXPR, CCScriptTypes.BITWISE_AND_EXPR, CCScriptTypes.CAST_EXPR,
      CCScriptTypes.COMMA_EXPR, CCScriptTypes.CONDITIONAL_EXPR, CCScriptTypes.EQUALITY_EXPR, CCScriptTypes.EXCLUSIVE_OR_EXPR,
      CCScriptTypes.EXPR, CCScriptTypes.F_STRING_EXPR, CCScriptTypes.INCLUSIVE_OR_EXPR, CCScriptTypes.INIT_LIST_EXPR,
      CCScriptTypes.LOGICAL_AND_EXPR, CCScriptTypes.LOGICAL_OR_EXPR, CCScriptTypes.MULTIPLY_EXPR, CCScriptTypes.PARENTHESIZED_EXPR,
      CCScriptTypes.POSTFIX_EXPR, CCScriptTypes.PRIMARY_EXPR, CCScriptTypes.RELATIONAL_EXPR, CCScriptTypes.SHIFT_EXPR,
      CCScriptTypes.STRING_CONCAT_EXPR, CCScriptTypes.UNARY_EXPR, CCScriptTypes.VARIABLE_ACCESS_EXPR),
        )
      /* ********************************************************** */
      // CCScriptTypes.PRIVATE_KW | CCScriptTypes.PROTECTED_KW
      private fun AccessSpecifier(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "AccessSpecifier")) return false
        if (builder_.tokenType == CCScriptTypes.IDENTIFIER && builder_.tokenText == "access") {
          val marker_ = builder_.mark()
          builder_.advanceLexer()
          if (builder_.tokenType == CCScriptTypes.COLON) {
            builder_.advanceLexer()
            val result_ = identifier(builder_, level_ + 1)
            marker_.drop()
            return result_
          }
          marker_.rollbackTo()
        }
        if (!nextTokenIs(builder_, "", CCScriptTypes.PRIVATE_KW, CCScriptTypes.PROTECTED_KW)) return false
        var result_: Boolean
        result_ = consumeToken(builder_, CCScriptTypes.PRIVATE_KW)
        if (!result_) result_ = consumeToken(builder_, CCScriptTypes.PROTECTED_KW)
        return result_
      }

      /* ********************************************************** */
      // MultiplyExpr ((CCScriptTypes.PLUS | CCScriptTypes.MINUS) MultiplyExpr)*
      private fun AddExpr(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "AddExpr")) return false
        var result_: Boolean
        val marker_ = enter_section_(builder_, level_, _COLLAPSE_, CCScriptTypes.ADD_EXPR, "<add expr>")
        result_ = MultiplyExpr(builder_, level_ + 1)
        result_ = result_ && AddExpr_1(builder_, level_ + 1)
        exit_section_(builder_, level_, marker_, result_, false, null)
        return result_
      }

      // ((CCScriptTypes.PLUS | CCScriptTypes.MINUS) MultiplyExpr)*
      private fun AddExpr_1(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "AddExpr_1")) return false
        while (true) {
          val pos_ = current_position_(builder_)
          if (!AddExpr_1_0(builder_, level_ + 1)) break
          if (!empty_element_parsed_guard_(builder_, "AddExpr_1", pos_)) break
        }
        return true
      }

      // (CCScriptTypes.PLUS | CCScriptTypes.MINUS) MultiplyExpr
      private fun AddExpr_1_0(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "AddExpr_1_0")) return false
        var result_: Boolean
        val marker_ = enter_section_(builder_)
        result_ = AddExpr_1_0_0(builder_, level_ + 1)
        result_ = result_ && MultiplyExpr(builder_, level_ + 1)
        exit_section_(builder_, marker_, null, result_)
        return result_
      }

      // CCScriptTypes.PLUS | CCScriptTypes.MINUS
      private fun AddExpr_1_0_0(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "AddExpr_1_0_0")) return false
        var result_: Boolean
        result_ = consumeToken(builder_, CCScriptTypes.PLUS)
        if (!result_) result_ = consumeToken(builder_, CCScriptTypes.MINUS)
        return result_
      }

      /* ********************************************************** */
      // CCScriptTypes.LPAREN [ Argument (CCScriptTypes.COMMA Argument)* ] CCScriptTypes.RPAREN
      private fun ArgList(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "ArgList")) return false
        if (!nextTokenIs(builder_, CCScriptTypes.LPAREN)) return false
        var result_: Boolean
        val marker_ = enter_section_(builder_)
        result_ = consumeToken(builder_, CCScriptTypes.LPAREN)
        result_ = result_ && ArgList_1(builder_, level_ + 1)
        result_ = result_ && consumeToken(builder_, CCScriptTypes.RPAREN)
        exit_section_(builder_, marker_, CCScriptTypes.ARG_LIST, result_)
        return result_
      }

      // [ Argument (CCScriptTypes.COMMA Argument)* ]
      private fun ArgList_1(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "ArgList_1")) return false
        ArgList_1_0(builder_, level_ + 1)
        return true
      }

      // Argument (CCScriptTypes.COMMA Argument)*
      private fun ArgList_1_0(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "ArgList_1_0")) return false
        var result_: Boolean
        val marker_ = enter_section_(builder_)
        result_ = Argument(builder_, level_ + 1)
        result_ = result_ && ArgList_1_0_1(builder_, level_ + 1)
        exit_section_(builder_, marker_, null, result_)
        return result_
      }

      // (CCScriptTypes.COMMA Argument)*
      private fun ArgList_1_0_1(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "ArgList_1_0_1")) return false
        while (true) {
          val pos_ = current_position_(builder_)
          if (!ArgList_1_0_1_0(builder_, level_ + 1)) break
          if (!empty_element_parsed_guard_(builder_, "ArgList_1_0_1", pos_)) break
        }
        return true
      }

      // CCScriptTypes.COMMA Argument
      private fun ArgList_1_0_1_0(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "ArgList_1_0_1_0")) return false
        var result_: Boolean
        val marker_ = enter_section_(builder_)
        result_ = consumeToken(builder_, CCScriptTypes.COMMA)
        result_ = result_ && Argument(builder_, level_ + 1)
        exit_section_(builder_, marker_, null, result_)
        return result_
      }

      /* ********************************************************** */
      // [ identifier CCScriptTypes.COLON ] AssignmentExpr
      private fun Argument(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "Argument")) return false
        var result_: Boolean
        val marker_ = enter_section_(builder_, level_, _NONE_, CCScriptTypes.ARGUMENT, "<argument>")
        result_ = Argument_0(builder_, level_ + 1)
        result_ = result_ && AssignmentExpr(builder_, level_ + 1)
        exit_section_(builder_, level_, marker_, result_, false, null)
        return result_
      }

      // [ identifier CCScriptTypes.COLON ]
      private fun Argument_0(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "Argument_0")) return false
        Argument_0_0(builder_, level_ + 1)
        return true
      }

      // identifier CCScriptTypes.COLON
      private fun Argument_0_0(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "Argument_0_0")) return false
        var result_: Boolean
        val marker_ = enter_section_(builder_)
        result_ = identifier(builder_, level_ + 1)
        result_ = result_ && consumeToken(builder_, CCScriptTypes.COLON)
        exit_section_(builder_, marker_, null, result_)
        return result_
      }

      /* ********************************************************** */
      // CCScriptTypes.ASSET_KW identifier CCScriptTypes.OF_KW TypeRef CompoundStatement CCScriptTypes.SEMICOLON?
      private fun AssetDecl(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "AssetDecl")) return false
        if (!nextTokenIs(builder_, CCScriptTypes.ASSET_KW)) return false
        var result_: Boolean
        val marker_ = enter_section_(builder_)
        result_ = consumeToken(builder_, CCScriptTypes.ASSET_KW)
        result_ = result_ && identifier(builder_, level_ + 1)
        result_ = result_ && consumeToken(builder_, CCScriptTypes.OF_KW)
        result_ = result_ && TypeRef(builder_, level_ + 1)
        result_ = result_ && CompoundStatement(builder_, level_ + 1)
        result_ = result_ && AssetDecl_5(builder_, level_ + 1)
        exit_section_(builder_, marker_, CCScriptTypes.ASSET_DECL, result_)
        return result_
      }

      // CCScriptTypes.SEMICOLON?
      private fun AssetDecl_5(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "AssetDecl_5")) return false
        consumeToken(builder_, CCScriptTypes.SEMICOLON)
        return true
      }

      /* ********************************************************** */
      // ConditionalExpr (AssignmentOp AssignmentExpr)?
      private fun AssignmentExpr(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "AssignmentExpr")) return false
        var result_: Boolean
        val marker_ = enter_section_(builder_, level_, _COLLAPSE_, CCScriptTypes.ASSIGNMENT_EXPR, "<assignment expr>")
        result_ = ConditionalExpr(builder_, level_ + 1)
        result_ = result_ && AssignmentExpr_1(builder_, level_ + 1)
        exit_section_(builder_, level_, marker_, result_, false, null)
        return result_
      }

      // (AssignmentOp AssignmentExpr)?
      private fun AssignmentExpr_1(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "AssignmentExpr_1")) return false
        AssignmentExpr_1_0(builder_, level_ + 1)
        return true
      }

      // AssignmentOp AssignmentExpr
      private fun AssignmentExpr_1_0(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "AssignmentExpr_1_0")) return false
        var result_: Boolean
        val marker_ = enter_section_(builder_)
        result_ = AssignmentOp(builder_, level_ + 1)
        result_ = result_ && AssignmentExpr(builder_, level_ + 1)
        exit_section_(builder_, marker_, null, result_)
        return result_
      }

      /* ********************************************************** */
      // CCScriptTypes.EQ | CCScriptTypes.MULEQ | CCScriptTypes.POWEREQ | CCScriptTypes.DIVEQ | CCScriptTypes.REMEQ | CCScriptTypes.PLUSEQ | CCScriptTypes.MINUSEQ

      //                        | CCScriptTypes.LSHIFTEQ | CCScriptTypes.RSHIFTEQ | CCScriptTypes.RRSHIFTEQ | CCScriptTypes.ANDEQ | CCScriptTypes.XOREQ | CCScriptTypes.OREQ
      private fun AssignmentOp(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "AssignmentOp")) return false
        var result_: Boolean
        result_ = consumeToken(builder_, CCScriptTypes.EQ)
        if (!result_) result_ = consumeToken(builder_, CCScriptTypes.MULEQ)
        if (!result_) result_ = consumeToken(builder_, CCScriptTypes.POWEREQ)
        if (!result_) result_ = consumeToken(builder_, CCScriptTypes.DIVEQ)
        if (!result_) result_ = consumeToken(builder_, CCScriptTypes.REMEQ)
        if (!result_) result_ = consumeToken(builder_, CCScriptTypes.PLUSEQ)
        if (!result_) result_ = consumeToken(builder_, CCScriptTypes.MINUSEQ)
        if (!result_) result_ = consumeToken(builder_, CCScriptTypes.LSHIFTEQ)
        if (!result_) result_ = consumeToken(builder_, CCScriptTypes.RSHIFTEQ)
        if (!result_) result_ = consumeToken(builder_, CCScriptTypes.RRSHIFTEQ)
        if (!result_) result_ = consumeToken(builder_, CCScriptTypes.ANDEQ)
        if (!result_) result_ = consumeToken(builder_, CCScriptTypes.XOREQ)
        if (!result_) result_ = consumeToken(builder_, CCScriptTypes.OREQ)
        return result_
      }

      /* ********************************************************** */
      // EqualityExpr (CCScriptTypes.AND EqualityExpr)*
      private fun BitwiseAndExpr(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "BitwiseAndExpr")) return false
        var result_: Boolean
        val marker_ = enter_section_(builder_, level_, _COLLAPSE_, CCScriptTypes.BITWISE_AND_EXPR, "<bitwise and expr>")
        result_ = EqualityExpr(builder_, level_ + 1)
        result_ = result_ && BitwiseAndExpr_1(builder_, level_ + 1)
        exit_section_(builder_, level_, marker_, result_, false, null)
        return result_
      }

      // (CCScriptTypes.AND EqualityExpr)*
      private fun BitwiseAndExpr_1(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "BitwiseAndExpr_1")) return false
        while (true) {
          val pos_ = current_position_(builder_)
          if (!BitwiseAndExpr_1_0(builder_, level_ + 1)) break
          if (!empty_element_parsed_guard_(builder_, "BitwiseAndExpr_1", pos_)) break
        }
        return true
      }

      // CCScriptTypes.AND EqualityExpr
      private fun BitwiseAndExpr_1_0(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "BitwiseAndExpr_1_0")) return false
        var result_: Boolean
        val marker_ = enter_section_(builder_)
        result_ = consumeToken(builder_, CCScriptTypes.AND)
        result_ = result_ && EqualityExpr(builder_, level_ + 1)
        exit_section_(builder_, marker_, null, result_)
        return result_
      }

      /* ********************************************************** */
      // IfDefBlock | Declaration | Statement | Comment
      private fun BlockItem(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "BlockItem")) return false
        var result_: Boolean
        result_ = IfDefBlock(builder_, level_ + 1)
        if (!result_) result_ = Declaration(builder_, level_ + 1, allowLocal = false)
        if (!result_) result_ = Statement(builder_, level_ + 1)
        if (!result_) result_ = Comment(builder_, level_ + 1)
        return result_
      }

      /* ********************************************************** */
      // !(CCScriptTypes.RBRACE | CCScriptTypes.IF | CCScriptTypes.WHILE | CCScriptTypes.FOR | CCScriptTypes.RETURN | CCScriptTypes.BREAK | CCScriptTypes.CONTINUE

      //                                | CCScriptTypes.SWITCH_KW | CCScriptTypes.DO_KW | CCScriptTypes.CASE_KW | CCScriptTypes.DEFAULT_KW | CCScriptTypes.LBRACE

      //                                | CCScriptTypes.CONST | CCScriptTypes.VOID_KW

      //                                | CCScriptTypes.INT_KW | CCScriptTypes.INT8_KW | CCScriptTypes.INT16_KW | CCScriptTypes.INT32_KW | CCScriptTypes.INT64_KW

      //                                | CCScriptTypes.UINT_KW | CCScriptTypes.UINT8_KW | CCScriptTypes.UINT16_KW | CCScriptTypes.UINT32_KW | CCScriptTypes.UINT64_KW

      //                                | CCScriptTypes.FLOAT_KW | CCScriptTypes.DOUBLE_KW | CCScriptTypes.BOOL_KW | CCScriptTypes.AUTO_KW | CCScriptTypes.AUTO

      //                                | CCScriptTypes.PLUSPLUS | CCScriptTypes.MINUSMINUS | CCScriptTypes.MINUS | CCScriptTypes.EXCL | CCScriptTypes.AT | CCScriptTypes.TILDE | CCScriptTypes.LPAREN

      //                                | CCScriptTypes.NUMBER_LITERAL | CCScriptTypes.STRING_LITERAL | CCScriptTypes.FSTRING_START | CCScriptTypes.BOOL_LITERAL | CCScriptTypes.NULLPTR_KW

      //                                | CCScriptTypes.IDENTIFIER | CCScriptTypes.COMMENT

      //                                | CCScriptTypes.PP_IF | CCScriptTypes.PP_ELIF | CCScriptTypes.PP_ELSE | CCScriptTypes.PP_ENDIF | CCScriptTypes.PP_DEFINE | <<eof>>)
      private fun BlockItem_recover(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "BlockItem_recover")) return false
        var result_: Boolean
        val marker_ = enter_section_(builder_, level_, _NOT_)
        result_ = !BlockItem_recover_0(builder_, level_ + 1)
        exit_section_(builder_, level_, marker_, result_, false, null)
        return result_
      }

      // CCScriptTypes.RBRACE | CCScriptTypes.IF | CCScriptTypes.WHILE | CCScriptTypes.FOR | CCScriptTypes.RETURN | CCScriptTypes.BREAK | CCScriptTypes.CONTINUE

      //                                | CCScriptTypes.SWITCH_KW | CCScriptTypes.DO_KW | CCScriptTypes.CASE_KW | CCScriptTypes.DEFAULT_KW | CCScriptTypes.LBRACE

      //                                | CCScriptTypes.CONST | CCScriptTypes.VOID_KW

      //                                | CCScriptTypes.INT_KW | CCScriptTypes.INT8_KW | CCScriptTypes.INT16_KW | CCScriptTypes.INT32_KW | CCScriptTypes.INT64_KW

      //                                | CCScriptTypes.UINT_KW | CCScriptTypes.UINT8_KW | CCScriptTypes.UINT16_KW | CCScriptTypes.UINT32_KW | CCScriptTypes.UINT64_KW

      //                                | CCScriptTypes.FLOAT_KW | CCScriptTypes.DOUBLE_KW | CCScriptTypes.BOOL_KW | CCScriptTypes.AUTO_KW | CCScriptTypes.AUTO

      //                                | CCScriptTypes.PLUSPLUS | CCScriptTypes.MINUSMINUS | CCScriptTypes.MINUS | CCScriptTypes.EXCL | CCScriptTypes.AT | CCScriptTypes.TILDE | CCScriptTypes.LPAREN

      //                                | CCScriptTypes.NUMBER_LITERAL | CCScriptTypes.STRING_LITERAL | CCScriptTypes.FSTRING_START | CCScriptTypes.BOOL_LITERAL | CCScriptTypes.NULLPTR_KW

      //                                | CCScriptTypes.IDENTIFIER | CCScriptTypes.COMMENT

      //                                | CCScriptTypes.PP_IF | CCScriptTypes.PP_ELIF | CCScriptTypes.PP_ELSE | CCScriptTypes.PP_ENDIF | CCScriptTypes.PP_DEFINE | <<eof>>
      private fun BlockItem_recover_0(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "BlockItem_recover_0")) return false
        if (builder_.tokenType in setOf(CCScriptTypes.STATIC, CCScriptTypes.EXPLICIT_KW, CCScriptTypes.PUBLIC, CCScriptTypes.AND, CCScriptTypes.MUL, CCScriptTypes.LBRACE, CCScriptTypes.COLONCOLON)) return true
        var result_: Boolean
        val marker_ = enter_section_(builder_)
        result_ = consumeToken(builder_, CCScriptTypes.RBRACE)
        if (!result_) result_ = consumeToken(builder_, CCScriptTypes.IF)
        if (!result_) result_ = consumeToken(builder_, CCScriptTypes.WHILE)
        if (!result_) result_ = consumeToken(builder_, CCScriptTypes.FOR)
        if (!result_) result_ = consumeToken(builder_, CCScriptTypes.RETURN)
        if (!result_) result_ = consumeToken(builder_, CCScriptTypes.BREAK)
        if (!result_) result_ = consumeToken(builder_, CCScriptTypes.CONTINUE)
        if (!result_) result_ = consumeToken(builder_, CCScriptTypes.SWITCH_KW)
        if (!result_) result_ = consumeToken(builder_, CCScriptTypes.DO_KW)
        if (!result_) result_ = consumeToken(builder_, CCScriptTypes.CASE_KW)
        if (!result_) result_ = consumeToken(builder_, CCScriptTypes.DEFAULT_KW)
        if (!result_) result_ = consumeToken(builder_, CCScriptTypes.LBRACE)
        if (!result_) result_ = consumeToken(builder_, CCScriptTypes.CONST)
        if (!result_) result_ = consumeToken(builder_, CCScriptTypes.VOID_KW)
        if (!result_) result_ = consumeToken(builder_, CCScriptTypes.INT_KW)
        if (!result_) result_ = consumeToken(builder_, CCScriptTypes.INT8_KW)
        if (!result_) result_ = consumeToken(builder_, CCScriptTypes.INT16_KW)
        if (!result_) result_ = consumeToken(builder_, CCScriptTypes.INT32_KW)
        if (!result_) result_ = consumeToken(builder_, CCScriptTypes.INT64_KW)
        if (!result_) result_ = consumeToken(builder_, CCScriptTypes.UINT_KW)
        if (!result_) result_ = consumeToken(builder_, CCScriptTypes.UINT8_KW)
        if (!result_) result_ = consumeToken(builder_, CCScriptTypes.UINT16_KW)
        if (!result_) result_ = consumeToken(builder_, CCScriptTypes.UINT32_KW)
        if (!result_) result_ = consumeToken(builder_, CCScriptTypes.UINT64_KW)
        if (!result_) result_ = consumeToken(builder_, CCScriptTypes.FLOAT_KW)
        if (!result_) result_ = consumeToken(builder_, CCScriptTypes.DOUBLE_KW)
        if (!result_) result_ = consumeToken(builder_, CCScriptTypes.BOOL_KW)
        if (!result_) result_ = consumeToken(builder_, CCScriptTypes.AUTO_KW)
        if (!result_) result_ = consumeToken(builder_, CCScriptTypes.AUTO)
        if (!result_) result_ = consumeToken(builder_, CCScriptTypes.PLUSPLUS)
        if (!result_) result_ = consumeToken(builder_, CCScriptTypes.MINUSMINUS)
        if (!result_) result_ = consumeToken(builder_, CCScriptTypes.MINUS)
        if (!result_) result_ = consumeToken(builder_, CCScriptTypes.EXCL)
        if (!result_) result_ = consumeToken(builder_, CCScriptTypes.AT)
        if (!result_) result_ = consumeToken(builder_, CCScriptTypes.TILDE)
        if (!result_) result_ = consumeToken(builder_, CCScriptTypes.LPAREN)
        if (!result_) result_ = consumeToken(builder_, CCScriptTypes.NUMBER_LITERAL)
        if (!result_) result_ = consumeToken(builder_, CCScriptTypes.STRING_LITERAL)
        if (!result_) result_ = consumeToken(builder_, CCScriptTypes.FSTRING_START)
        if (!result_) result_ = consumeToken(builder_, CCScriptTypes.BOOL_LITERAL)
        if (!result_) result_ = consumeToken(builder_, CCScriptTypes.NULLPTR_KW)
        if (!result_) result_ = consumeToken(builder_, CCScriptTypes.IDENTIFIER)
        if (!result_) result_ = consumeToken(builder_, CCScriptTypes.COMMENT)
        if (!result_) result_ = consumeToken(builder_, CCScriptTypes.PP_IF)
        if (!result_) result_ = consumeToken(builder_, CCScriptTypes.PP_ELIF)
        if (!result_) result_ = consumeToken(builder_, CCScriptTypes.PP_ELSE)
        if (!result_) result_ = consumeToken(builder_, CCScriptTypes.PP_ENDIF)
        if (!result_) result_ = consumeToken(builder_, CCScriptTypes.PP_DEFINE)
        if (!result_) result_ = eof(builder_, level_ + 1)
        exit_section_(builder_, marker_, null, result_)
        return result_
      }

      /* ********************************************************** */
      // !(CCScriptTypes.RBRACE | <<eof>>) BlockItem
      private fun BlockItem_with_recover(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "BlockItem_with_recover")) return false
        var result_: Boolean
        var pinned_: Boolean
        val marker_ = enter_section_(builder_, level_, _NONE_)
        result_ = BlockItem_with_recover_0(builder_, level_ + 1)
        pinned_ = result_ // pin = 1
        result_ = result_ && BlockItem(builder_, level_ + 1)
        exit_section_(builder_, level_, marker_, result_, pinned_, Parser { b, l -> BlockItem_recover(b, l) })
        return result_ || pinned_
      }

      // !(CCScriptTypes.RBRACE | <<eof>>)
      private fun BlockItem_with_recover_0(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "BlockItem_with_recover_0")) return false
        var result_: Boolean
        val marker_ = enter_section_(builder_, level_, _NOT_)
        result_ = !BlockItem_with_recover_0_0(builder_, level_ + 1)
        exit_section_(builder_, level_, marker_, result_, false, null)
        return result_
      }

      // CCScriptTypes.RBRACE | <<eof>>
      private fun BlockItem_with_recover_0_0(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "BlockItem_with_recover_0_0")) return false
        var result_: Boolean
        val marker_ = enter_section_(builder_)
        result_ = consumeToken(builder_, CCScriptTypes.RBRACE)
        if (!result_) result_ = eof(builder_, level_ + 1)
        exit_section_(builder_, marker_, null, result_)
        return result_
      }

      /* ********************************************************** */
      // CCScriptTypes.BREAK    CCScriptTypes.SEMICOLON
      private fun BreakStatement(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "BreakStatement")) return false
        if (!nextTokenIs(builder_, CCScriptTypes.BREAK)) return false
        var result_: Boolean
        val marker_ = enter_section_(builder_)
        result_ = consumeTokens(builder_, 0, CCScriptTypes.BREAK, CCScriptTypes.SEMICOLON)
        exit_section_(builder_, marker_, CCScriptTypes.BREAK_STATEMENT, result_)
        return result_
      }

      /* ********************************************************** */
      // TypeArgument? ArgList
      private fun CallSuffix(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "CallSuffix")) return false
        if (!nextTokenIs(builder_, "", CCScriptTypes.LPAREN, CCScriptTypes.LT)) return false
        var result_: Boolean
        val marker_ = enter_section_(builder_)
        result_ = CallSuffix_0(builder_, level_ + 1)
        result_ = result_ && ArgList(builder_, level_ + 1)
        exit_section_(builder_, marker_, null, result_)
        return result_
      }

      // TypeArgument?
      private fun CallSuffix_0(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "CallSuffix_0")) return false
        TypeArgument(builder_, level_ + 1)
        return true
      }

      /* ********************************************************** */
      // ( CCScriptTypes.CASE_KW Expr | CCScriptTypes.DEFAULT_KW ) CCScriptTypes.COLON (NonCaseStatement | VariableDecl)*
      private fun CaseStatement(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "CaseStatement")) return false
        if (!nextTokenIs(builder_, "<case statement>", CCScriptTypes.CASE_KW, CCScriptTypes.DEFAULT_KW)) return false
        var result_: Boolean
        val marker_ = enter_section_(builder_, level_, _NONE_, CCScriptTypes.CASE_STATEMENT, "<case statement>")
        result_ = CaseStatement_0(builder_, level_ + 1)
        result_ = result_ && consumeToken(builder_, CCScriptTypes.COLON)
        result_ = result_ && CaseStatement_2(builder_, level_ + 1)
        exit_section_(builder_, level_, marker_, result_, false, null)
        return result_
      }

      // CCScriptTypes.CASE_KW Expr | CCScriptTypes.DEFAULT_KW
      private fun CaseStatement_0(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "CaseStatement_0")) return false
        var result_: Boolean
        val marker_ = enter_section_(builder_)
        result_ = CaseStatement_0_0(builder_, level_ + 1)
        if (!result_) result_ = consumeToken(builder_, CCScriptTypes.DEFAULT_KW)
        exit_section_(builder_, marker_, null, result_)
        return result_
      }

      // CCScriptTypes.CASE_KW Expr
      private fun CaseStatement_0_0(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "CaseStatement_0_0")) return false
        var result_: Boolean
        val marker_ = enter_section_(builder_)
        result_ = consumeToken(builder_, CCScriptTypes.CASE_KW)
        result_ = result_ && Expr(builder_, level_ + 1)
        exit_section_(builder_, marker_, null, result_)
        return result_
      }

      // (NonCaseStatement | VariableDecl)*
      private fun CaseStatement_2(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "CaseStatement_2")) return false
        while (true) {
          val pos_ = current_position_(builder_)
          if (!CaseStatement_2_0(builder_, level_ + 1)) break
          if (!empty_element_parsed_guard_(builder_, "CaseStatement_2", pos_)) break
        }
        return true
      }

      // NonCaseStatement | VariableDecl
      private fun CaseStatement_2_0(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "CaseStatement_2_0")) return false
        var result_: Boolean
        result_ = NonCaseStatement(builder_, level_ + 1)
        if (!result_) result_ = VariableDecl(builder_, level_ + 1)
        return result_
      }

      /* ********************************************************** */
      // CCScriptTypes.LPAREN TypeRef CCScriptTypes.RPAREN UnaryExpr

      //            | PrimitiveType CCScriptTypes.LPAREN Expr CCScriptTypes.RPAREN
      private fun CastExpr(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "CastExpr")) return false
        var result_: Boolean
        val marker_ = enter_section_(builder_, level_, _NONE_, CCScriptTypes.CAST_EXPR, "<cast expr>")
        result_ = CastExpr_0(builder_, level_ + 1)
        if (!result_) result_ = CastExpr_1(builder_, level_ + 1)
        exit_section_(builder_, level_, marker_, result_, false, null)
        return result_
      }

      // CCScriptTypes.LPAREN TypeRef CCScriptTypes.RPAREN UnaryExpr
      private fun CastExpr_0(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "CastExpr_0")) return false
        var result_: Boolean
        val marker_ = enter_section_(builder_)
        result_ = consumeToken(builder_, CCScriptTypes.LPAREN)
        result_ = result_ && TypeRef(builder_, level_ + 1)
        result_ = result_ && consumeToken(builder_, CCScriptTypes.RPAREN)
        result_ = result_ && UnaryExpr(builder_, level_ + 1)
        exit_section_(builder_, marker_, null, result_)
        return result_
      }

      // PrimitiveType CCScriptTypes.LPAREN Expr CCScriptTypes.RPAREN
      private fun CastExpr_1(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "CastExpr_1")) return false
        var result_: Boolean
        val marker_ = enter_section_(builder_)
        result_ = PrimitiveType(builder_, level_ + 1)
        result_ = result_ && consumeToken(builder_, CCScriptTypes.LPAREN)
        result_ = result_ && Expr(builder_, level_ + 1)
        result_ = result_ && consumeToken(builder_, CCScriptTypes.RPAREN)
        exit_section_(builder_, marker_, null, result_)
        return result_
      }

      /* ********************************************************** */
      // UClassDecl? CCScriptTypes.CLASS identifier InheritanceList? CCScriptTypes.LBRACE ClassMember_with_recover* CCScriptTypes.RBRACE CCScriptTypes.SEMICOLON?
      private fun ClassDecl(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "ClassDecl")) return false
        if (!nextTokenIs(builder_, "<class decl>", CCScriptTypes.CLASS, CCScriptTypes.UCLASS_KW)) return false
        var result_: Boolean
        val marker_ = enter_section_(builder_, level_, _NONE_, CCScriptTypes.CLASS_DECL, "<class decl>")
        result_ = ClassDecl_0(builder_, level_ + 1)
        result_ = result_ && consumeToken(builder_, CCScriptTypes.CLASS)
        result_ = result_ && identifier(builder_, level_ + 1)
        result_ = result_ && ClassDecl_3(builder_, level_ + 1)
        result_ = result_ && consumeToken(builder_, CCScriptTypes.LBRACE)
        result_ = result_ && ClassDecl_5(builder_, level_ + 1)
        result_ = result_ && consumeToken(builder_, CCScriptTypes.RBRACE)
        result_ = result_ && ClassDecl_7(builder_, level_ + 1)
        exit_section_(builder_, level_, marker_, result_, false, null)
        return result_
      }

      // UClassDecl?
      private fun ClassDecl_0(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "ClassDecl_0")) return false
        UClassDecl(builder_, level_ + 1)
        return true
      }

      // InheritanceList?
      private fun ClassDecl_3(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "ClassDecl_3")) return false
        InheritanceList(builder_, level_ + 1)
        return true
      }

      // ClassMember_with_recover*
      private fun ClassDecl_5(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "ClassDecl_5")) return false
        while (true) {
          val pos_ = current_position_(builder_)
          if (!ClassMember_with_recover(builder_, level_ + 1)) break
          if (!empty_element_parsed_guard_(builder_, "ClassDecl_5", pos_)) break
        }
        return true
      }

      // CCScriptTypes.SEMICOLON?
      private fun ClassDecl_7(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "ClassDecl_7")) return false
        consumeToken(builder_, CCScriptTypes.SEMICOLON)
        return true
      }

      /* ********************************************************** */
      // IfDefBlock | ConstructorDecl | FunctionDecl | DefaultValueDecl | VariableDecl | Comment
      private fun ClassMember(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "ClassMember")) return false
        if (AccessLabel(builder_) || UsingDecl(builder_, level_ + 1) || DelegateMacro(builder_, level_ + 1)) return true
        var result_: Boolean
        result_ = IfDefBlock(builder_, level_ + 1)
        if (!result_) result_ = AccessMaskDecl(builder_, level_ + 1)
        if (!result_) result_ = ConstructorDecl(builder_, level_ + 1)
        if (!result_) result_ = FunctionDecl(builder_, level_ + 1)
        if (!result_) result_ = DefaultValueDecl(builder_, level_ + 1)
        if (!result_) result_ = VariableDecl(builder_, level_ + 1)
        if (!result_) result_ = Comment(builder_, level_ + 1)
        return result_
      }

      /* ********************************************************** */
      // !(CCScriptTypes.RBRACE | CCScriptTypes.UFUNCTION_KW | CCScriptTypes.UPROPERTY_KW | CCScriptTypes.PRIVATE_KW | CCScriptTypes.PROTECTED_KW

      //                                 | CCScriptTypes.STATIC | CCScriptTypes.CONST | CCScriptTypes.SHARED_KW | CCScriptTypes.EXTERNAL_KW | CCScriptTypes.DEFAULT_KW | CCScriptTypes.VOID_KW

      //                                 | CCScriptTypes.INT_KW | CCScriptTypes.INT8_KW | CCScriptTypes.INT16_KW | CCScriptTypes.INT32_KW | CCScriptTypes.INT64_KW

      //                                 | CCScriptTypes.UINT_KW | CCScriptTypes.UINT8_KW | CCScriptTypes.UINT16_KW | CCScriptTypes.UINT32_KW | CCScriptTypes.UINT64_KW

      //                                 | CCScriptTypes.FLOAT_KW | CCScriptTypes.DOUBLE_KW | CCScriptTypes.BOOL_KW | CCScriptTypes.AUTO_KW | CCScriptTypes.AUTO

      //                                 | CCScriptTypes.TILDE | CCScriptTypes.IDENTIFIER | CCScriptTypes.COMMENT

      //                                 | CCScriptTypes.PP_IF | CCScriptTypes.PP_ELIF | CCScriptTypes.PP_ELSE | CCScriptTypes.PP_ENDIF | CCScriptTypes.PP_DEFINE | <<eof>>)
      private fun ClassMember_recover(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "ClassMember_recover")) return false
        var result_: Boolean
        val marker_ = enter_section_(builder_, level_, _NOT_)
        result_ = !ClassMember_recover_0(builder_, level_ + 1)
        exit_section_(builder_, level_, marker_, result_, false, null)
        return result_
      }

      // CCScriptTypes.RBRACE | CCScriptTypes.UFUNCTION_KW | CCScriptTypes.UPROPERTY_KW | CCScriptTypes.PRIVATE_KW | CCScriptTypes.PROTECTED_KW

      //                                 | CCScriptTypes.STATIC | CCScriptTypes.CONST | CCScriptTypes.SHARED_KW | CCScriptTypes.EXTERNAL_KW | CCScriptTypes.DEFAULT_KW | CCScriptTypes.VOID_KW

      //                                 | CCScriptTypes.INT_KW | CCScriptTypes.INT8_KW | CCScriptTypes.INT16_KW | CCScriptTypes.INT32_KW | CCScriptTypes.INT64_KW

      //                                 | CCScriptTypes.UINT_KW | CCScriptTypes.UINT8_KW | CCScriptTypes.UINT16_KW | CCScriptTypes.UINT32_KW | CCScriptTypes.UINT64_KW

      //                                 | CCScriptTypes.FLOAT_KW | CCScriptTypes.DOUBLE_KW | CCScriptTypes.BOOL_KW | CCScriptTypes.AUTO_KW | CCScriptTypes.AUTO

      //                                 | CCScriptTypes.TILDE | CCScriptTypes.IDENTIFIER | CCScriptTypes.COMMENT

      //                                 | CCScriptTypes.PP_IF | CCScriptTypes.PP_ELIF | CCScriptTypes.PP_ELSE | CCScriptTypes.PP_ENDIF | CCScriptTypes.PP_DEFINE | <<eof>>
      private fun ClassMember_recover_0(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "ClassMember_recover_0")) return false
        if (builder_.tokenType in setOf(CCScriptTypes.STATIC, CCScriptTypes.EXPLICIT_KW, CCScriptTypes.PUBLIC, CCScriptTypes.AND, CCScriptTypes.MUL, CCScriptTypes.LBRACE, CCScriptTypes.COLONCOLON)) return true
        var result_: Boolean
        val marker_ = enter_section_(builder_)
        result_ = consumeToken(builder_, CCScriptTypes.RBRACE)
        if (!result_) result_ = consumeToken(builder_, CCScriptTypes.UFUNCTION_KW)
        if (!result_) result_ = consumeToken(builder_, CCScriptTypes.UPROPERTY_KW)
        if (!result_) result_ = consumeToken(builder_, CCScriptTypes.PRIVATE_KW)
        if (!result_) result_ = consumeToken(builder_, CCScriptTypes.PROTECTED_KW)
        if (!result_) result_ = consumeToken(builder_, CCScriptTypes.STATIC)
        if (!result_) result_ = consumeToken(builder_, CCScriptTypes.CONST)
        if (!result_) result_ = consumeToken(builder_, CCScriptTypes.SHARED_KW)
        if (!result_) result_ = consumeToken(builder_, CCScriptTypes.EXTERNAL_KW)
        if (!result_) result_ = consumeToken(builder_, CCScriptTypes.DEFAULT_KW)
        if (!result_) result_ = consumeToken(builder_, CCScriptTypes.VOID_KW)
        if (!result_) result_ = consumeToken(builder_, CCScriptTypes.INT_KW)
        if (!result_) result_ = consumeToken(builder_, CCScriptTypes.INT8_KW)
        if (!result_) result_ = consumeToken(builder_, CCScriptTypes.INT16_KW)
        if (!result_) result_ = consumeToken(builder_, CCScriptTypes.INT32_KW)
        if (!result_) result_ = consumeToken(builder_, CCScriptTypes.INT64_KW)
        if (!result_) result_ = consumeToken(builder_, CCScriptTypes.UINT_KW)
        if (!result_) result_ = consumeToken(builder_, CCScriptTypes.UINT8_KW)
        if (!result_) result_ = consumeToken(builder_, CCScriptTypes.UINT16_KW)
        if (!result_) result_ = consumeToken(builder_, CCScriptTypes.UINT32_KW)
        if (!result_) result_ = consumeToken(builder_, CCScriptTypes.UINT64_KW)
        if (!result_) result_ = consumeToken(builder_, CCScriptTypes.FLOAT_KW)
        if (!result_) result_ = consumeToken(builder_, CCScriptTypes.DOUBLE_KW)
        if (!result_) result_ = consumeToken(builder_, CCScriptTypes.BOOL_KW)
        if (!result_) result_ = consumeToken(builder_, CCScriptTypes.AUTO_KW)
        if (!result_) result_ = consumeToken(builder_, CCScriptTypes.AUTO)
        if (!result_) result_ = consumeToken(builder_, CCScriptTypes.TILDE)
        if (!result_) result_ = consumeToken(builder_, CCScriptTypes.IDENTIFIER)
        if (!result_) result_ = consumeToken(builder_, CCScriptTypes.COMMENT)
        if (!result_) result_ = consumeToken(builder_, CCScriptTypes.PP_IF)
        if (!result_) result_ = consumeToken(builder_, CCScriptTypes.PP_ELIF)
        if (!result_) result_ = consumeToken(builder_, CCScriptTypes.PP_ELSE)
        if (!result_) result_ = consumeToken(builder_, CCScriptTypes.PP_ENDIF)
        if (!result_) result_ = consumeToken(builder_, CCScriptTypes.PP_DEFINE)
        if (!result_) result_ = eof(builder_, level_ + 1)
        exit_section_(builder_, marker_, null, result_)
        return result_
      }

      /* ********************************************************** */
      // !(CCScriptTypes.RBRACE | <<eof>>) ClassMember
      private fun ClassMember_with_recover(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "ClassMember_with_recover")) return false
        var result_: Boolean
        var pinned_: Boolean
        val marker_ = enter_section_(builder_, level_, _NONE_)
        result_ = ClassMember_with_recover_0(builder_, level_ + 1)
        pinned_ = result_ // pin = 1
        result_ = result_ && ClassMember(builder_, level_ + 1)
        exit_section_(builder_, level_, marker_, result_, pinned_, Parser { b, l -> ClassMember_recover(b, l) })
        return result_ || pinned_
      }

      // !(CCScriptTypes.RBRACE | <<eof>>)
      private fun ClassMember_with_recover_0(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "ClassMember_with_recover_0")) return false
        var result_: Boolean
        val marker_ = enter_section_(builder_, level_, _NOT_)
        result_ = !ClassMember_with_recover_0_0(builder_, level_ + 1)
        exit_section_(builder_, level_, marker_, result_, false, null)
        return result_
      }

      // CCScriptTypes.RBRACE | <<eof>>
      private fun ClassMember_with_recover_0_0(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "ClassMember_with_recover_0_0")) return false
        var result_: Boolean
        val marker_ = enter_section_(builder_)
        result_ = consumeToken(builder_, CCScriptTypes.RBRACE)
        if (!result_) result_ = eof(builder_, level_ + 1)
        exit_section_(builder_, marker_, null, result_)
        return result_
      }

      /* ********************************************************** */
      // AssignmentExpr (CCScriptTypes.COMMA AssignmentExpr)*
      private fun CommaExpr(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "CommaExpr")) return false
        var result_: Boolean
        val marker_ = enter_section_(builder_, level_, _COLLAPSE_, CCScriptTypes.COMMA_EXPR, "<comma expr>")
        result_ = AssignmentExpr(builder_, level_ + 1)
        result_ = result_ && CommaExpr_1(builder_, level_ + 1)
        exit_section_(builder_, level_, marker_, result_, false, null)
        return result_
      }

      // (CCScriptTypes.COMMA AssignmentExpr)*
      private fun CommaExpr_1(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "CommaExpr_1")) return false
        while (true) {
          val pos_ = current_position_(builder_)
          if (!CommaExpr_1_0(builder_, level_ + 1)) break
          if (!empty_element_parsed_guard_(builder_, "CommaExpr_1", pos_)) break
        }
        return true
      }

      // CCScriptTypes.COMMA AssignmentExpr
      private fun CommaExpr_1_0(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "CommaExpr_1_0")) return false
        var result_: Boolean
        val marker_ = enter_section_(builder_)
        result_ = consumeToken(builder_, CCScriptTypes.COMMA)
        result_ = result_ && AssignmentExpr(builder_, level_ + 1)
        exit_section_(builder_, marker_, null, result_)
        return result_
      }

      /* ********************************************************** */
      // CCScriptTypes.COMMENT
      private fun Comment(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "Comment")) return false
        if (!nextTokenIs(builder_, CCScriptTypes.COMMENT)) return false
        var result_: Boolean
        val marker_ = enter_section_(builder_)
        result_ = consumeToken(builder_, CCScriptTypes.COMMENT)
        exit_section_(builder_, marker_, CCScriptTypes.COMMENT_NODE, result_)
        return result_
      }

      /* ********************************************************** */
      // CCScriptTypes.LBRACE BlockItem_with_recover* CCScriptTypes.RBRACE
      private fun CompoundStatement(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "CompoundStatement")) return false
        if (!nextTokenIs(builder_, CCScriptTypes.LBRACE)) return false
        var result_: Boolean
        val marker_ = enter_section_(builder_)
        result_ = consumeToken(builder_, CCScriptTypes.LBRACE)
        result_ = result_ && CompoundStatement_1(builder_, level_ + 1)
        result_ = result_ && consumeToken(builder_, CCScriptTypes.RBRACE)
        exit_section_(builder_, marker_, CCScriptTypes.COMPOUND_STATEMENT, result_)
        return result_
      }

      // BlockItem_with_recover*
      private fun CompoundStatement_1(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "CompoundStatement_1")) return false
        while (true) {
          val pos_ = current_position_(builder_)
          if (!BlockItem_with_recover(builder_, level_ + 1)) break
          if (!empty_element_parsed_guard_(builder_, "CompoundStatement_1", pos_)) break
        }
        return true
      }

      /* ********************************************************** */
      // LogicalOrExpr (CCScriptTypes.QUEST Expr? CCScriptTypes.COLON AssignmentExpr)?
      private fun ConditionalExpr(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "ConditionalExpr")) return false
        var result_: Boolean
        val marker_ = enter_section_(builder_, level_, _COLLAPSE_, CCScriptTypes.CONDITIONAL_EXPR, "<conditional expr>")
        result_ = LogicalOrExpr(builder_, level_ + 1)
        result_ = result_ && ConditionalExpr_1(builder_, level_ + 1)
        exit_section_(builder_, level_, marker_, result_, false, null)
        return result_
      }

      // (CCScriptTypes.QUEST Expr? CCScriptTypes.COLON AssignmentExpr)?
      private fun ConditionalExpr_1(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "ConditionalExpr_1")) return false
        ConditionalExpr_1_0(builder_, level_ + 1)
        return true
      }

      // CCScriptTypes.QUEST Expr? CCScriptTypes.COLON AssignmentExpr
      private fun ConditionalExpr_1_0(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "ConditionalExpr_1_0")) return false
        var result_: Boolean
        val marker_ = enter_section_(builder_)
        result_ = consumeToken(builder_, CCScriptTypes.QUEST)
        result_ = result_ && ConditionalExpr_1_0_1(builder_, level_ + 1)
        result_ = result_ && consumeToken(builder_, CCScriptTypes.COLON)
        result_ = result_ && AssignmentExpr(builder_, level_ + 1)
        exit_section_(builder_, marker_, null, result_)
        return result_
      }

      // Expr?
      private fun ConditionalExpr_1_0_1(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "ConditionalExpr_1_0_1")) return false
        Expr(builder_, level_ + 1)
        return true
      }

      /* ********************************************************** */
      // AccessSpecifier?

      //                     identifier

      //                     ParameterList

      //                     (CCScriptTypes.SEMICOLON | CompoundStatement CCScriptTypes.SEMICOLON?)
      private fun ConstructorDecl(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "ConstructorDecl")) return false
        var result_: Boolean
        val marker_ = enter_section_(builder_, level_, _NONE_, CCScriptTypes.CONSTRUCTOR_DECL, "<constructor decl>")
        result_ = ConstructorDecl_0(builder_, level_ + 1)
        result_ = result_ && identifier(builder_, level_ + 1)
        result_ = result_ && ParameterList(builder_, level_ + 1)
        if (result_ && builder_.tokenType == CCScriptTypes.COLON) {
          builder_.advanceLexer()
          if (builder_.tokenType == CCScriptTypes.SUPER) builder_.remapCurrentToken(CCScriptTypes.IDENTIFIER)
          result_ = TypeRef(builder_, level_ + 1) && CallSuffix(builder_, level_ + 1)
        }
        result_ = result_ && ConstructorDecl_3(builder_, level_ + 1)
        exit_section_(builder_, level_, marker_, result_, false, null)
        return result_
      }

      // AccessSpecifier?
      private fun ConstructorDecl_0(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "ConstructorDecl_0")) return false
        AccessSpecifier(builder_, level_ + 1)
        return true
      }

      // CCScriptTypes.SEMICOLON | CompoundStatement CCScriptTypes.SEMICOLON?
      private fun ConstructorDecl_3(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "ConstructorDecl_3")) return false
        var result_: Boolean
        val marker_ = enter_section_(builder_)
        result_ = consumeToken(builder_, CCScriptTypes.SEMICOLON)
        if (!result_) result_ = ConstructorDecl_3_1(builder_, level_ + 1)
        exit_section_(builder_, marker_, null, result_)
        return result_
      }

      // CompoundStatement CCScriptTypes.SEMICOLON?
      private fun ConstructorDecl_3_1(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "ConstructorDecl_3_1")) return false
        var result_: Boolean
        val marker_ = enter_section_(builder_)
        result_ = CompoundStatement(builder_, level_ + 1)
        result_ = result_ && ConstructorDecl_3_1_1(builder_, level_ + 1)
        exit_section_(builder_, marker_, null, result_)
        return result_
      }

      // CCScriptTypes.SEMICOLON?
      private fun ConstructorDecl_3_1_1(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "ConstructorDecl_3_1_1")) return false
        consumeToken(builder_, CCScriptTypes.SEMICOLON)
        return true
      }

      /* ********************************************************** */
      // CCScriptTypes.CONTINUE CCScriptTypes.SEMICOLON
      private fun ContinueStatement(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "ContinueStatement")) return false
        if (!nextTokenIs(builder_, CCScriptTypes.CONTINUE)) return false
        var result_: Boolean
        val marker_ = enter_section_(builder_)
        result_ = consumeTokens(builder_, 0, CCScriptTypes.CONTINUE, CCScriptTypes.SEMICOLON)
        exit_section_(builder_, marker_, CCScriptTypes.CONTINUE_STATEMENT, result_)
        return result_
      }

      /* ********************************************************** */
      // PrimitiveType | CCScriptTypes.QUEST | CCScriptTypes.AUTO_KW | CCScriptTypes.AUTO | identifier
      private fun DataType(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "DataType")) return false
        var result_: Boolean
        result_ = PrimitiveType(builder_, level_ + 1)
        if (!result_) result_ = consumeToken(builder_, CCScriptTypes.QUEST)
        if (!result_) result_ = consumeToken(builder_, CCScriptTypes.AUTO_KW)
        if (!result_) result_ = consumeToken(builder_, CCScriptTypes.AUTO)
        if (!result_) result_ = identifier(builder_, level_ + 1)
        return result_
      }

      /* ********************************************************** */
      // NamespaceDecl

      //                       | AssetDecl

      //                       | EnumDecl

      //                       | TypedefDecl

      //                       | ClassDecl

      //                       | StructDecl

      //                       | InterfaceDecl

      //                       | EventDecl

      //                       | DelegateDecl

      //                       | MixinDecl

      //                       | FunctionDecl

      //                       | DefaultValueDecl

      //                       | VariableDecl

      //                       | Comment
      private fun Declaration(builder_: PsiBuilder, level_: Int, allowLocal: Boolean = true): Boolean {
        if (!recursion_guard_(builder_, level_, "Declaration")) return false
        var result_: Boolean
        result_ = AccessMaskDecl(builder_, level_ + 1)
        if (!result_) result_ = NamespaceDecl(builder_, level_ + 1)
        if (!result_) result_ = AssetDecl(builder_, level_ + 1)
        if (!result_) result_ = EnumDecl(builder_, level_ + 1)
        if (!result_) result_ = TypedefDecl(builder_, level_ + 1)
        if (!result_) result_ = ClassDecl(builder_, level_ + 1)
        if (!result_) result_ = StructDecl(builder_, level_ + 1)
        if (!result_) result_ = InterfaceDecl(builder_, level_ + 1)
        if (!result_) result_ = EventDecl(builder_, level_ + 1)
        if (!result_) result_ = DelegateDecl(builder_, level_ + 1)
        if (!result_) result_ = MixinDecl(builder_, level_ + 1)
        if (!result_) result_ = FunctionDecl(builder_, level_ + 1, allowLocal)
        if (!result_) result_ = DefaultValueDecl(builder_, level_ + 1)
        if (!result_) result_ = VariableDecl(builder_, level_ + 1, allowLocal)
        if (!result_) result_ = Comment(builder_, level_ + 1)
        return result_
      }

      /* ********************************************************** */
      // 'access' identifier '=' ('private' | 'protected' | 'public') ';'
      private fun AccessMaskDecl(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "AccessMaskDecl")) return false
        if (builder_.tokenType != CCScriptTypes.IDENTIFIER || builder_.tokenText != "access") return false
        val marker_ = builder_.mark()
        builder_.advanceLexer()
        var result_ = identifier(builder_, level_ + 1)
        result_ = result_ && consumeToken(builder_, CCScriptTypes.EQ)
        result_ = result_ && (consumeToken(builder_, CCScriptTypes.PRIVATE_KW) ||
            consumeToken(builder_, CCScriptTypes.PROTECTED_KW) ||
            consumeToken(builder_, CCScriptTypes.PUBLIC))
        result_ = result_ && consumeToken(builder_, CCScriptTypes.SEMICOLON)
        if (result_) marker_.drop() else marker_.rollbackTo()
        return result_
      }

      /* ********************************************************** */
      // TypeRef TypeMod?
      private fun DeclarationSpecifier(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "DeclarationSpecifier")) return false
        var result_: Boolean
        val marker_ = enter_section_(builder_)
        result_ = TypeRef(builder_, level_ + 1)
        result_ = result_ && DeclarationSpecifier_1(builder_, level_ + 1)
        exit_section_(builder_, marker_, null, result_)
        return result_
      }

      // TypeMod?
      private fun DeclarationSpecifier_1(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "DeclarationSpecifier_1")) return false
        TypeMod(builder_, level_ + 1)
        return true
      }

      /* ********************************************************** */
      // CCScriptTypes.DEFAULT_KW Expr CCScriptTypes.SEMICOLON
      private fun DefaultValueDecl(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "DefaultValueDecl")) return false
        if (!nextTokenIs(builder_, CCScriptTypes.DEFAULT_KW)) return false
        var result_: Boolean
        val marker_ = enter_section_(builder_)
        result_ = consumeToken(builder_, CCScriptTypes.DEFAULT_KW)
        result_ = result_ && Expr(builder_, level_ + 1)
        result_ = result_ && consumeToken(builder_, CCScriptTypes.SEMICOLON)
        exit_section_(builder_, marker_, CCScriptTypes.DEFAULT_VALUE_DECL, result_)
        return result_
      }

      /* ********************************************************** */
      // CCScriptTypes.DELEGATE_KW FunctionDecl
      private fun DelegateDecl(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "DelegateDecl")) return false
        if (!nextTokenIs(builder_, CCScriptTypes.DELEGATE_KW)) return false
        var result_: Boolean
        val marker_ = enter_section_(builder_)
        result_ = consumeToken(builder_, CCScriptTypes.DELEGATE_KW)
        result_ = result_ && FunctionDecl(builder_, level_ + 1)
        exit_section_(builder_, marker_, CCScriptTypes.DELEGATE_DECL, result_)
        return result_
      }

      /* ********************************************************** */
      // CCScriptTypes.DO_KW Statement CCScriptTypes.WHILE ParenthesizedExpr CCScriptTypes.SEMICOLON
      private fun DoStatement(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "DoStatement")) return false
        if (!nextTokenIs(builder_, CCScriptTypes.DO_KW)) return false
        var result_: Boolean
        val marker_ = enter_section_(builder_)
        result_ = consumeToken(builder_, CCScriptTypes.DO_KW)
        result_ = result_ && Statement(builder_, level_ + 1)
        result_ = result_ && consumeToken(builder_, CCScriptTypes.WHILE)
        result_ = result_ && ParenthesizedExpr(builder_, level_ + 1)
        result_ = result_ && consumeToken(builder_, CCScriptTypes.SEMICOLON)
        exit_section_(builder_, marker_, CCScriptTypes.DO_STATEMENT, result_)
        return result_
      }

      /* ********************************************************** */
      // CCScriptTypes.ELSE Statement
      private fun ElseClause(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "ElseClause")) return false
        if (!nextTokenIs(builder_, CCScriptTypes.ELSE)) return false
        var result_: Boolean
        val marker_ = enter_section_(builder_)
        result_ = consumeToken(builder_, CCScriptTypes.ELSE)
        result_ = result_ && Statement(builder_, level_ + 1)
        exit_section_(builder_, marker_, CCScriptTypes.ELSE_CLAUSE, result_)
        return result_
      }

      /* ********************************************************** */
      // UEnumDecl? CCScriptTypes.ENUM identifier CCScriptTypes.LBRACE EnumVariant_with_recover* CCScriptTypes.RBRACE CCScriptTypes.SEMICOLON?
      private fun EnumDecl(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "EnumDecl")) return false
        if (!nextTokenIs(builder_, "<enum decl>", CCScriptTypes.ENUM, CCScriptTypes.UENUM_KW)) return false
        var result_: Boolean
        var pinned_: Boolean
        val marker_ = enter_section_(builder_, level_, _NONE_, CCScriptTypes.ENUM_DECL, "<enum decl>")
        result_ = EnumDecl_0(builder_, level_ + 1)
        result_ = result_ && consumeToken(builder_, CCScriptTypes.ENUM)
        pinned_ = result_ // pin = 2
        if (result_) consumeToken(builder_, CCScriptTypes.CLASS)
        result_ = result_ && report_error_(builder_, identifier(builder_, level_ + 1))
        if (result_ && consumeToken(builder_, CCScriptTypes.COLON)) result_ = TypeRef(builder_, level_ + 1)
        result_ = pinned_ && report_error_(builder_, consumeToken(builder_, CCScriptTypes.LBRACE)) && result_
        result_ = pinned_ && report_error_(builder_, EnumDecl_4(builder_, level_ + 1)) && result_
        result_ = pinned_ && report_error_(builder_, consumeToken(builder_, CCScriptTypes.RBRACE)) && result_
        result_ = pinned_ && EnumDecl_6(builder_, level_ + 1) && result_
        exit_section_(builder_, level_, marker_, result_, pinned_, null)
        return result_ || pinned_
      }

      // UEnumDecl?
      private fun EnumDecl_0(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "EnumDecl_0")) return false
        UEnumDecl(builder_, level_ + 1)
        return true
      }

      // EnumVariant_with_recover*
      private fun EnumDecl_4(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "EnumDecl_4")) return false
        while (true) {
          val pos_ = current_position_(builder_)
          if (!EnumVariant_with_recover(builder_, level_ + 1)) break
          if (!empty_element_parsed_guard_(builder_, "EnumDecl_4", pos_)) break
        }
        return true
      }

      // CCScriptTypes.SEMICOLON?
      private fun EnumDecl_6(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "EnumDecl_6")) return false
        consumeToken(builder_, CCScriptTypes.SEMICOLON)
        return true
      }

      /* ********************************************************** */
      // identifier (CCScriptTypes.EQ Expr)? CCScriptTypes.COMMA?
      private fun EnumVariant(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "EnumVariant")) return false
        if (!nextTokenIs(builder_, CCScriptTypes.IDENTIFIER)) return false
        var result_: Boolean
        val marker_ = enter_section_(builder_)
        result_ = identifier(builder_, level_ + 1)
        result_ = result_ && EnumVariant_1(builder_, level_ + 1)
        result_ = result_ && EnumVariant_2(builder_, level_ + 1)
        exit_section_(builder_, marker_, CCScriptTypes.ENUM_VARIANT, result_)
        return result_
      }

      // (CCScriptTypes.EQ Expr)?
      private fun EnumVariant_1(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "EnumVariant_1")) return false
        EnumVariant_1_0(builder_, level_ + 1)
        return true
      }

      // CCScriptTypes.EQ Expr
      private fun EnumVariant_1_0(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "EnumVariant_1_0")) return false
        var result_: Boolean
        val marker_ = enter_section_(builder_)
        result_ = consumeToken(builder_, CCScriptTypes.EQ)
        result_ = result_ && Expr(builder_, level_ + 1)
        exit_section_(builder_, marker_, null, result_)
        return result_
      }

      // CCScriptTypes.COMMA?
      private fun EnumVariant_2(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "EnumVariant_2")) return false
        consumeToken(builder_, CCScriptTypes.COMMA)
        return true
      }

      /* ********************************************************** */
      // !(CCScriptTypes.RBRACE | CCScriptTypes.IDENTIFIER | <<eof>>)
      private fun EnumVariant_recover(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "EnumVariant_recover")) return false
        var result_: Boolean
        val marker_ = enter_section_(builder_, level_, _NOT_)
        result_ = !EnumVariant_recover_0(builder_, level_ + 1)
        exit_section_(builder_, level_, marker_, result_, false, null)
        return result_
      }

      // CCScriptTypes.RBRACE | CCScriptTypes.IDENTIFIER | <<eof>>
      private fun EnumVariant_recover_0(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "EnumVariant_recover_0")) return false
        var result_: Boolean
        val marker_ = enter_section_(builder_)
        result_ = consumeToken(builder_, CCScriptTypes.RBRACE)
        if (!result_) result_ = consumeToken(builder_, CCScriptTypes.IDENTIFIER)
        if (!result_) result_ = eof(builder_, level_ + 1)
        exit_section_(builder_, marker_, null, result_)
        return result_
      }

      /* ********************************************************** */
      // !(CCScriptTypes.RBRACE | <<eof>>) EnumVariant
      private fun EnumVariant_with_recover(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "EnumVariant_with_recover")) return false
        var result_: Boolean
        var pinned_: Boolean
        val marker_ = enter_section_(builder_, level_, _NONE_)
        result_ = EnumVariant_with_recover_0(builder_, level_ + 1)
        pinned_ = result_ // pin = 1
        result_ = result_ && EnumVariant(builder_, level_ + 1)
        exit_section_(builder_, level_, marker_, result_, pinned_, Parser { b, l -> EnumVariant_recover(b, l) })
        return result_ || pinned_
      }

      // !(CCScriptTypes.RBRACE | <<eof>>)
      private fun EnumVariant_with_recover_0(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "EnumVariant_with_recover_0")) return false
        var result_: Boolean
        val marker_ = enter_section_(builder_, level_, _NOT_)
        result_ = !EnumVariant_with_recover_0_0(builder_, level_ + 1)
        exit_section_(builder_, level_, marker_, result_, false, null)
        return result_
      }

      // CCScriptTypes.RBRACE | <<eof>>
      private fun EnumVariant_with_recover_0_0(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "EnumVariant_with_recover_0_0")) return false
        var result_: Boolean
        val marker_ = enter_section_(builder_)
        result_ = consumeToken(builder_, CCScriptTypes.RBRACE)
        if (!result_) result_ = eof(builder_, level_ + 1)
        exit_section_(builder_, marker_, null, result_)
        return result_
      }

      /* ********************************************************** */
      // RelationalExpr ((CCScriptTypes.EQEQ | CCScriptTypes.EXCLEQ) RelationalExpr)*
      private fun EqualityExpr(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "EqualityExpr")) return false
        var result_: Boolean
        val marker_ = enter_section_(builder_, level_, _COLLAPSE_, CCScriptTypes.EQUALITY_EXPR, "<equality expr>")
        result_ = RelationalExpr(builder_, level_ + 1)
        result_ = result_ && EqualityExpr_1(builder_, level_ + 1)
        exit_section_(builder_, level_, marker_, result_, false, null)
        return result_
      }

      // ((CCScriptTypes.EQEQ | CCScriptTypes.EXCLEQ) RelationalExpr)*
      private fun EqualityExpr_1(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "EqualityExpr_1")) return false
        while (true) {
          val pos_ = current_position_(builder_)
          if (!EqualityExpr_1_0(builder_, level_ + 1)) break
          if (!empty_element_parsed_guard_(builder_, "EqualityExpr_1", pos_)) break
        }
        return true
      }

      // (CCScriptTypes.EQEQ | CCScriptTypes.EXCLEQ) RelationalExpr
      private fun EqualityExpr_1_0(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "EqualityExpr_1_0")) return false
        var result_: Boolean
        val marker_ = enter_section_(builder_)
        result_ = EqualityExpr_1_0_0(builder_, level_ + 1)
        result_ = result_ && RelationalExpr(builder_, level_ + 1)
        exit_section_(builder_, marker_, null, result_)
        return result_
      }

      // CCScriptTypes.EQEQ | CCScriptTypes.EXCLEQ
      private fun EqualityExpr_1_0_0(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "EqualityExpr_1_0_0")) return false
        var result_: Boolean
        result_ = consumeToken(builder_, CCScriptTypes.EQEQ)
        if (!result_) result_ = consumeToken(builder_, CCScriptTypes.EXCLEQ)
        if (!result_) result_ = repeatedToken(builder_, CCScriptTypes.XOR, 2)
        return result_
      }

      /* ********************************************************** */
      // CCScriptTypes.EVENT_KW FunctionDecl
      private fun EventDecl(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "EventDecl")) return false
        if (!nextTokenIs(builder_, CCScriptTypes.EVENT_KW)) return false
        var result_: Boolean
        val marker_ = enter_section_(builder_)
        result_ = consumeToken(builder_, CCScriptTypes.EVENT_KW)
        result_ = result_ && FunctionDecl(builder_, level_ + 1)
        exit_section_(builder_, marker_, CCScriptTypes.EVENT_DECL, result_)
        return result_
      }

      /* ********************************************************** */
      // BitwiseAndExpr ((CCScriptTypes.XOR | CCScriptTypes.XOR_KW) BitwiseAndExpr)*
      private fun ExclusiveOrExpr(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "ExclusiveOrExpr")) return false
        var result_: Boolean
        val marker_ = enter_section_(builder_, level_, _COLLAPSE_, CCScriptTypes.EXCLUSIVE_OR_EXPR, "<exclusive or expr>")
        result_ = BitwiseAndExpr(builder_, level_ + 1)
        result_ = result_ && ExclusiveOrExpr_1(builder_, level_ + 1)
        exit_section_(builder_, level_, marker_, result_, false, null)
        return result_
      }

      // ((CCScriptTypes.XOR | CCScriptTypes.XOR_KW) BitwiseAndExpr)*
      private fun ExclusiveOrExpr_1(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "ExclusiveOrExpr_1")) return false
        while (true) {
          val pos_ = current_position_(builder_)
          if (!ExclusiveOrExpr_1_0(builder_, level_ + 1)) break
          if (!empty_element_parsed_guard_(builder_, "ExclusiveOrExpr_1", pos_)) break
        }
        return true
      }

      // (CCScriptTypes.XOR | CCScriptTypes.XOR_KW) BitwiseAndExpr
      private fun ExclusiveOrExpr_1_0(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "ExclusiveOrExpr_1_0")) return false
        var result_: Boolean
        val marker_ = enter_section_(builder_)
        result_ = ExclusiveOrExpr_1_0_0(builder_, level_ + 1)
        result_ = result_ && BitwiseAndExpr(builder_, level_ + 1)
        exit_section_(builder_, marker_, null, result_)
        return result_
      }

      // CCScriptTypes.XOR | CCScriptTypes.XOR_KW
      private fun ExclusiveOrExpr_1_0_0(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "ExclusiveOrExpr_1_0_0")) return false
        var result_: Boolean
        result_ = consumeToken(builder_, CCScriptTypes.XOR)
        if (!result_) result_ = consumeToken(builder_, CCScriptTypes.XOR_KW)
        return result_
      }

      /* ********************************************************** */
      // CommaExpr
      private fun Expr(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "Expr")) return false
        var result_: Boolean
        val marker_ = enter_section_(builder_, level_, _COLLAPSE_, CCScriptTypes.EXPR, "<expr>")
        result_ = CommaExpr(builder_, level_ + 1)
        exit_section_(builder_, level_, marker_, result_, false, null)
        return result_
      }

      /* ********************************************************** */
      // Expr CCScriptTypes.SEMICOLON
      private fun ExpressionStatement(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "ExpressionStatement")) return false
        var result_: Boolean
        val marker_ = enter_section_(builder_, level_, _NONE_, CCScriptTypes.EXPRESSION_STATEMENT, "<expression statement>")
        result_ = Expr(builder_, level_ + 1)
        result_ = result_ && consumeToken(builder_, CCScriptTypes.SEMICOLON)
        exit_section_(builder_, level_, marker_, result_, false, null)
        return result_
      }

      /* ********************************************************** */
      // CCScriptTypes.FSTRING_START fstring_content* CCScriptTypes.FSTRING_END
      private fun FStringExpr(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "FStringExpr")) return false
        if (!nextTokenIs(builder_, CCScriptTypes.FSTRING_START)) return false
        var result_: Boolean
        var pinned_: Boolean
        val marker_ = enter_section_(builder_, level_, _NONE_, CCScriptTypes.F_STRING_EXPR, null)
        result_ = consumeToken(builder_, CCScriptTypes.FSTRING_START)
        pinned_ = result_ // pin = 1
        result_ = result_ && report_error_(builder_, FStringExpr_1(builder_, level_ + 1))
        result_ = pinned_ && consumeToken(builder_, CCScriptTypes.FSTRING_END) && result_
        exit_section_(builder_, level_, marker_, result_, pinned_, null)
        return result_ || pinned_
      }

      // fstring_content*
      private fun FStringExpr_1(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "FStringExpr_1")) return false
        while (true) {
          val pos_ = current_position_(builder_)
          if (!fstring_content(builder_, level_ + 1)) break
          if (!empty_element_parsed_guard_(builder_, "FStringExpr_1", pos_)) break
        }
        return true
      }

      /* ********************************************************** */
      // CCScriptTypes.FSTRING_COLON CCScriptTypes.FSTRING_FORMAT_TEXT?
      private fun FStringFormatSpec(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "FStringFormatSpec")) return false
        if (!nextTokenIs(builder_, CCScriptTypes.FSTRING_COLON)) return false
        var result_: Boolean
        var pinned_: Boolean
        val marker_ = enter_section_(builder_, level_, _NONE_, CCScriptTypes.F_STRING_FORMAT_SPEC, null)
        result_ = consumeToken(builder_, CCScriptTypes.FSTRING_COLON)
        pinned_ = result_ // pin = 1
        result_ = result_ && FStringFormatSpec_1(builder_, level_ + 1)
        exit_section_(builder_, level_, marker_, result_, pinned_, null)
        return result_ || pinned_
      }

      // CCScriptTypes.FSTRING_FORMAT_TEXT?
      private fun FStringFormatSpec_1(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "FStringFormatSpec_1")) return false
        consumeToken(builder_, CCScriptTypes.FSTRING_FORMAT_TEXT)
        return true
      }

      /* ********************************************************** */
      // CCScriptTypes.FSTRING_LBRACE Expr CCScriptTypes.EQ? FStringFormatSpec? CCScriptTypes.FSTRING_RBRACE
      private fun FStringInterp(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "FStringInterp")) return false
        if (!nextTokenIs(builder_, CCScriptTypes.FSTRING_LBRACE)) return false
        var result_: Boolean
        var pinned_: Boolean
        val marker_ = enter_section_(builder_, level_, _NONE_, CCScriptTypes.F_STRING_INTERP, null)
        result_ = consumeToken(builder_, CCScriptTypes.FSTRING_LBRACE)
        pinned_ = result_ // pin = 1
        result_ = result_ && report_error_(builder_, Expr(builder_, level_ + 1))
        result_ = pinned_ && report_error_(builder_, FStringInterp_2(builder_, level_ + 1)) && result_
        result_ = pinned_ && report_error_(builder_, FStringInterp_3(builder_, level_ + 1)) && result_
        result_ = pinned_ && consumeToken(builder_, CCScriptTypes.FSTRING_RBRACE) && result_
        exit_section_(builder_, level_, marker_, result_, pinned_, null)
        return result_ || pinned_
      }

      // CCScriptTypes.EQ?
      private fun FStringInterp_2(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "FStringInterp_2")) return false
        consumeToken(builder_, CCScriptTypes.EQ)
        return true
      }

      // FStringFormatSpec?
      private fun FStringInterp_3(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "FStringInterp_3")) return false
        FStringFormatSpec(builder_, level_ + 1)
        return true
      }

      /* ********************************************************** */
      // CCScriptTypes.DOT identifier
      private fun FieldSuffix(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "FieldSuffix")) return false
        if (!nextTokenIs(builder_, CCScriptTypes.DOT)) return false
        var result_: Boolean
        val marker_ = enter_section_(builder_)
        result_ = consumeToken(builder_, CCScriptTypes.DOT)
        result_ = result_ && FunctionName(builder_, level_ + 1)
        exit_section_(builder_, marker_, null, result_)
        return result_
      }

      /* ********************************************************** */
      // ( VariableDecl | Expr? CCScriptTypes.SEMICOLON ) Expr? CCScriptTypes.SEMICOLON Expr?
      private fun ForHeader(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "ForHeader")) return false
        var result_: Boolean
        val marker_ = enter_section_(builder_)
        result_ = ForHeader_0(builder_, level_ + 1)
        result_ = result_ && ForHeader_1(builder_, level_ + 1)
        result_ = result_ && consumeToken(builder_, CCScriptTypes.SEMICOLON)
        result_ = result_ && ForHeader_3(builder_, level_ + 1)
        exit_section_(builder_, marker_, null, result_)
        return result_
      }

      // VariableDecl | Expr? CCScriptTypes.SEMICOLON
      private fun ForHeader_0(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "ForHeader_0")) return false
        var result_: Boolean
        val marker_ = enter_section_(builder_)
        result_ = VariableDecl(builder_, level_ + 1)
        if (!result_) result_ = ForHeader_0_1(builder_, level_ + 1)
        exit_section_(builder_, marker_, null, result_)
        return result_
      }

      // Expr? CCScriptTypes.SEMICOLON
      private fun ForHeader_0_1(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "ForHeader_0_1")) return false
        var result_: Boolean
        val marker_ = enter_section_(builder_)
        result_ = ForHeader_0_1_0(builder_, level_ + 1)
        result_ = result_ && consumeToken(builder_, CCScriptTypes.SEMICOLON)
        exit_section_(builder_, marker_, null, result_)
        return result_
      }

      // Expr?
      private fun ForHeader_0_1_0(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "ForHeader_0_1_0")) return false
        Expr(builder_, level_ + 1)
        return true
      }

      // Expr?
      private fun ForHeader_1(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "ForHeader_1")) return false
        Expr(builder_, level_ + 1)
        return true
      }

      // Expr?
      private fun ForHeader_3(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "ForHeader_3")) return false
        Expr(builder_, level_ + 1)
        return true
      }

      /* ********************************************************** */
      // CCScriptTypes.FOR CCScriptTypes.LPAREN ForHeader CCScriptTypes.RPAREN Statement
      private fun ForStatement(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "ForStatement")) return false
        if (!nextTokenIs(builder_, CCScriptTypes.FOR)) return false
        var result_: Boolean
        val marker_ = enter_section_(builder_)
        result_ = consumeTokens(builder_, 0, CCScriptTypes.FOR, CCScriptTypes.LPAREN)
        result_ = result_ && ForHeader(builder_, level_ + 1)
        result_ = result_ && consumeToken(builder_, CCScriptTypes.RPAREN)
        result_ = result_ && Statement(builder_, level_ + 1)
        exit_section_(builder_, marker_, CCScriptTypes.FOR_STATEMENT, result_)
        return result_
      }

      /* ********************************************************** */
      // CCScriptTypes.FOR CCScriptTypes.LPAREN ForeachVarDecl CCScriptTypes.COLON Expr CCScriptTypes.RPAREN Statement
      private fun ForeachStatement(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "ForeachStatement")) return false
        if (!nextTokenIs(builder_, CCScriptTypes.FOR)) return false
        var result_: Boolean
        val marker_ = enter_section_(builder_)
        result_ = consumeTokens(builder_, 0, CCScriptTypes.FOR, CCScriptTypes.LPAREN)
        result_ = result_ && ForeachVarDecl(builder_, level_ + 1)
        result_ = result_ && consumeToken(builder_, CCScriptTypes.COLON)
        result_ = result_ && Expr(builder_, level_ + 1)
        result_ = result_ && consumeToken(builder_, CCScriptTypes.RPAREN)
        result_ = result_ && Statement(builder_, level_ + 1)
        exit_section_(builder_, marker_, CCScriptTypes.FOREACH_STATEMENT, result_)
        return result_
      }

      /* ********************************************************** */
      // DeclarationSpecifier identifier
      private fun ForeachVarDecl(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "ForeachVarDecl")) return false
        var result_: Boolean
        val marker_ = enter_section_(builder_)
        result_ = DeclarationSpecifier(builder_, level_ + 1)
        result_ = result_ && identifier(builder_, level_ + 1)
        exit_section_(builder_, marker_, null, result_)
        return result_
      }

      /* ********************************************************** */
      // CCScriptTypes.OVERRIDE_KW | CCScriptTypes.FINAL_KW | CCScriptTypes.EXPLICIT_KW | CCScriptTypes.PROPERTY_KW
      private fun FuncAttr(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "FuncAttr")) return false
        var result_: Boolean
        result_ = consumeToken(builder_, CCScriptTypes.OVERRIDE_KW)
        if (!result_) result_ = consumeToken(builder_, CCScriptTypes.FINAL_KW)
        if (!result_) result_ = consumeToken(builder_, CCScriptTypes.EXPLICIT_KW)
        if (!result_) result_ = consumeToken(builder_, CCScriptTypes.PROPERTY_KW)
        return result_
      }

      /* ********************************************************** */
      // AccessSpecifier?

      //                  UFunctionDecl?

      //                  'local'? (global/namespace declarations only)

      //                  AccessSpecifier?

      //                  FunctionLocation?

      //                  AccessSpecifier?

      //                  (TypeRef CCScriptTypes.AND? | CCScriptTypes.TILDE)?

      //                  identifier

      //                  ParameterList

      //                  CCScriptTypes.CONST?

      //                  FuncAttr?

      //                  (CCScriptTypes.SEMICOLON | CompoundStatement CCScriptTypes.SEMICOLON?)
      private fun FunctionDecl(builder_: PsiBuilder, level_: Int, allowLocal: Boolean = false): Boolean {
        if (!recursion_guard_(builder_, level_, "FunctionDecl")) return false
        var result_: Boolean
        val marker_ = enter_section_(builder_, level_, _NONE_, CCScriptTypes.FUNCTION_DECL, "<function decl>")
        result_ = FunctionDecl_0(builder_, level_ + 1)
        result_ = result_ && FunctionDecl_1(builder_, level_ + 1)
        // The modified engine spells file-local functions 'static'.
        if (result_ && allowLocal && !consumeToken(builder_, CCScriptTypes.STATIC)) consumeToken(builder_, CCScriptTypes.LOCAL_KW)
        result_ = result_ && FunctionDecl_2(builder_, level_ + 1)
        result_ = result_ && FunctionDecl_3(builder_, level_ + 1)
        result_ = result_ && FunctionDecl_4(builder_, level_ + 1)
        if (result_ && builder_.tokenText == "virtual") builder_.advanceLexer()
        if (result_) consumeToken(builder_, CCScriptTypes.EXPLICIT_KW)
        if (builder_.tokenText != "operator") result_ = result_ && FunctionDecl_5(builder_, level_ + 1)
        result_ = result_ && FunctionName(builder_, level_ + 1)
        result_ = result_ && ParameterList(builder_, level_ + 1)
        result_ = result_ && FunctionDecl_8(builder_, level_ + 1)
        result_ = result_ && FunctionDecl_9(builder_, level_ + 1)
        result_ = result_ && FunctionDecl_10(builder_, level_ + 1)
        exit_section_(builder_, level_, marker_, result_, false, null)
        return result_
      }

      // AccessSpecifier?
      private fun FunctionDecl_0(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "FunctionDecl_0")) return false
        AccessSpecifier(builder_, level_ + 1)
        return true
      }

      // UFunctionDecl?
      private fun FunctionDecl_1(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "FunctionDecl_1")) return false
        UFunctionDecl(builder_, level_ + 1)
        return true
      }

      // AccessSpecifier?
      private fun FunctionDecl_2(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "FunctionDecl_2")) return false
        AccessSpecifier(builder_, level_ + 1)
        return true
      }

      // FunctionLocation?
      private fun FunctionDecl_3(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "FunctionDecl_3")) return false
        FunctionLocation(builder_, level_ + 1)
        return true
      }

      // AccessSpecifier?
      private fun FunctionDecl_4(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "FunctionDecl_4")) return false
        AccessSpecifier(builder_, level_ + 1)
        return true
      }

      // (TypeRef CCScriptTypes.AND? | CCScriptTypes.TILDE)?
      private fun FunctionDecl_5(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "FunctionDecl_5")) return false
        FunctionDecl_5_0(builder_, level_ + 1)
        return true
      }

      // TypeRef CCScriptTypes.AND? | CCScriptTypes.TILDE
      private fun FunctionDecl_5_0(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "FunctionDecl_5_0")) return false
        var result_: Boolean
        val marker_ = enter_section_(builder_)
        result_ = FunctionDecl_5_0_0(builder_, level_ + 1)
        if (!result_) result_ = consumeToken(builder_, CCScriptTypes.TILDE)
        exit_section_(builder_, marker_, null, result_)
        return result_
      }

      // TypeRef CCScriptTypes.AND?
      private fun FunctionDecl_5_0_0(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "FunctionDecl_5_0_0")) return false
        var result_: Boolean
        val marker_ = enter_section_(builder_)
        result_ = TypeRef(builder_, level_ + 1)
        result_ = result_ && FunctionDecl_5_0_0_1(builder_, level_ + 1)
        exit_section_(builder_, marker_, null, result_)
        return result_
      }

      // CCScriptTypes.AND?
      private fun FunctionDecl_5_0_0_1(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "FunctionDecl_5_0_0_1")) return false
        consumeToken(builder_, CCScriptTypes.AND)
        return true
      }

      // CCScriptTypes.CONST?
      private fun FunctionDecl_8(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "FunctionDecl_8")) return false
        consumeToken(builder_, CCScriptTypes.CONST)
        return true
      }

      // FuncAttr*
      private fun FunctionDecl_9(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "FunctionDecl_9")) return false
        while (builder_.tokenType == CCScriptTypes.OVERRIDE_KW ||
            builder_.tokenType == CCScriptTypes.FINAL_KW ||
            builder_.tokenType == CCScriptTypes.EXPLICIT_KW ||
            builder_.tokenType == CCScriptTypes.PROPERTY_KW) {
          if (!FuncAttr(builder_, level_ + 1)) break
        }
        return true
      }

      // CCScriptTypes.SEMICOLON | CompoundStatement CCScriptTypes.SEMICOLON?
      private fun FunctionDecl_10(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "FunctionDecl_10")) return false
        if (builder_.tokenType in setOf(CCScriptTypes.PP_ELIF, CCScriptTypes.PP_ELSE, CCScriptTypes.PP_ENDIF)) return true
        if (builder_.tokenType == CCScriptTypes.EQ) {
          val deleted = builder_.mark()
          builder_.advanceLexer()
          val result = builder_.tokenText == "delete"
          if (result) builder_.advanceLexer()
          if (result && consumeToken(builder_, CCScriptTypes.SEMICOLON)) { deleted.drop(); return true }
          deleted.rollbackTo()
          return false
        }
        var result_: Boolean
        val marker_ = enter_section_(builder_)
        result_ = consumeToken(builder_, CCScriptTypes.SEMICOLON)
        if (!result_) result_ = FunctionDecl_10_1(builder_, level_ + 1)
        exit_section_(builder_, marker_, null, result_)
        return result_
      }

      // CompoundStatement CCScriptTypes.SEMICOLON?
      private fun FunctionDecl_10_1(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "FunctionDecl_10_1")) return false
        var result_: Boolean
        val marker_ = enter_section_(builder_)
        result_ = CompoundStatement(builder_, level_ + 1)
        result_ = result_ && FunctionDecl_10_1_1(builder_, level_ + 1)
        exit_section_(builder_, marker_, null, result_)
        return result_
      }

      // CCScriptTypes.SEMICOLON?
      private fun FunctionDecl_10_1_1(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "FunctionDecl_10_1_1")) return false
        consumeToken(builder_, CCScriptTypes.SEMICOLON)
        return true
      }

      /* ********************************************************** */
      // (CCScriptTypes.SHARED_KW | CCScriptTypes.EXTERNAL_KW)+
      private fun FunctionLocation(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "FunctionLocation")) return false
        if (!nextTokenIs(builder_, "", CCScriptTypes.EXTERNAL_KW, CCScriptTypes.SHARED_KW)) return false
        var result_: Boolean
        val marker_ = enter_section_(builder_)
        result_ = FunctionLocation_0(builder_, level_ + 1)
        while (result_) {
          val pos_ = current_position_(builder_)
          if (!FunctionLocation_0(builder_, level_ + 1)) break
          if (!empty_element_parsed_guard_(builder_, "FunctionLocation", pos_)) break
        }
        exit_section_(builder_, marker_, null, result_)
        return result_
      }

      // CCScriptTypes.SHARED_KW | CCScriptTypes.EXTERNAL_KW
      private fun FunctionLocation_0(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "FunctionLocation_0")) return false
        var result_: Boolean
        result_ = consumeToken(builder_, CCScriptTypes.SHARED_KW)
        if (!result_) result_ = consumeToken(builder_, CCScriptTypes.EXTERNAL_KW)
        return result_
      }

      /* ********************************************************** */
      // CCScriptTypes.PP_IF IfDefBranch (CCScriptTypes.PP_ELIF IfDefBranch)* (CCScriptTypes.PP_ELSE IfDefBranch)? CCScriptTypes.PP_ENDIF
      private fun IfDefBlock(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "IfDefBlock")) return false
        if (!nextTokenIs(builder_, CCScriptTypes.PP_IF)) return false
        var result_: Boolean
        var pinned_: Boolean
        val marker_ = enter_section_(builder_, level_, _NONE_, CCScriptTypes.IF_DEF_BLOCK, null)
        result_ = consumeToken(builder_, CCScriptTypes.PP_IF)
        pinned_ = result_ // pin = 1
        result_ = result_ && report_error_(builder_, IfDefBranch(builder_, level_ + 1))
        result_ = pinned_ && report_error_(builder_, IfDefBlock_2(builder_, level_ + 1)) && result_
        result_ = pinned_ && report_error_(builder_, IfDefBlock_3(builder_, level_ + 1)) && result_
        result_ = pinned_ && consumeToken(builder_, CCScriptTypes.PP_ENDIF) && result_
        exit_section_(builder_, level_, marker_, result_, pinned_, null)
        return result_ || pinned_
      }

      // (CCScriptTypes.PP_ELIF IfDefBranch)*
      private fun IfDefBlock_2(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "IfDefBlock_2")) return false
        while (true) {
          val pos_ = current_position_(builder_)
          if (!IfDefBlock_2_0(builder_, level_ + 1)) break
          if (!empty_element_parsed_guard_(builder_, "IfDefBlock_2", pos_)) break
        }
        return true
      }

      // CCScriptTypes.PP_ELIF IfDefBranch
      private fun IfDefBlock_2_0(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "IfDefBlock_2_0")) return false
        var result_: Boolean
        val marker_ = enter_section_(builder_)
        result_ = consumeToken(builder_, CCScriptTypes.PP_ELIF)
        result_ = result_ && IfDefBranch(builder_, level_ + 1)
        exit_section_(builder_, marker_, null, result_)
        return result_
      }

      // (CCScriptTypes.PP_ELSE IfDefBranch)?
      private fun IfDefBlock_3(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "IfDefBlock_3")) return false
        IfDefBlock_3_0(builder_, level_ + 1)
        return true
      }

      // CCScriptTypes.PP_ELSE IfDefBranch
      private fun IfDefBlock_3_0(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "IfDefBlock_3_0")) return false
        var result_: Boolean
        val marker_ = enter_section_(builder_)
        result_ = consumeToken(builder_, CCScriptTypes.PP_ELSE)
        result_ = result_ && IfDefBranch(builder_, level_ + 1)
        exit_section_(builder_, marker_, null, result_)
        return result_
      }

      /* ********************************************************** */
      // Item*
      private fun IfDefBranch(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "IfDefBranch")) return false
        val marker_ = enter_section_(builder_, level_, _NONE_, CCScriptTypes.IF_DEF_BRANCH, "<if def branch>")
        while (true) {
          val pos_ = current_position_(builder_)
          if (!Item(builder_, level_ + 1)) break
          if (!empty_element_parsed_guard_(builder_, "IfDefBranch", pos_)) break
        }
        exit_section_(builder_, level_, marker_, true, false, null)
        return true
      }

      /* ********************************************************** */
      // CCScriptTypes.IF ParenthesizedExpr Statement ElseClause?
      private fun IfStatement(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "IfStatement")) return false
        if (!nextTokenIs(builder_, CCScriptTypes.IF)) return false
        var result_: Boolean
        val marker_ = enter_section_(builder_)
        result_ = consumeToken(builder_, CCScriptTypes.IF)
        result_ = result_ && ParenthesizedExpr(builder_, level_ + 1)
        result_ = result_ && Statement(builder_, level_ + 1)
        result_ = result_ && IfStatement_3(builder_, level_ + 1)
        exit_section_(builder_, marker_, CCScriptTypes.IF_STATEMENT, result_)
        return result_
      }

      // ElseClause?
      private fun IfStatement_3(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "IfStatement_3")) return false
        ElseClause(builder_, level_ + 1)
        return true
      }

      /* ********************************************************** */
      // ExclusiveOrExpr (CCScriptTypes.OR ExclusiveOrExpr)*
      private fun InclusiveOrExpr(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "InclusiveOrExpr")) return false
        var result_: Boolean
        val marker_ = enter_section_(builder_, level_, _COLLAPSE_, CCScriptTypes.INCLUSIVE_OR_EXPR, "<inclusive or expr>")
        result_ = ExclusiveOrExpr(builder_, level_ + 1)
        result_ = result_ && InclusiveOrExpr_1(builder_, level_ + 1)
        exit_section_(builder_, level_, marker_, result_, false, null)
        return result_
      }

      // (CCScriptTypes.OR ExclusiveOrExpr)*
      private fun InclusiveOrExpr_1(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "InclusiveOrExpr_1")) return false
        while (true) {
          val pos_ = current_position_(builder_)
          if (!InclusiveOrExpr_1_0(builder_, level_ + 1)) break
          if (!empty_element_parsed_guard_(builder_, "InclusiveOrExpr_1", pos_)) break
        }
        return true
      }

      // CCScriptTypes.OR ExclusiveOrExpr
      private fun InclusiveOrExpr_1_0(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "InclusiveOrExpr_1_0")) return false
        var result_: Boolean
        val marker_ = enter_section_(builder_)
        result_ = consumeToken(builder_, CCScriptTypes.OR)
        result_ = result_ && ExclusiveOrExpr(builder_, level_ + 1)
        exit_section_(builder_, marker_, null, result_)
        return result_
      }

      /* ********************************************************** */
      // CCScriptTypes.COLON TypeRef (CCScriptTypes.COMMA TypeRef)*
      private fun InheritanceList(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "InheritanceList")) return false
        if (!nextTokenIs(builder_, CCScriptTypes.COLON)) return false
        var result_: Boolean
        val marker_ = enter_section_(builder_)
        result_ = consumeToken(builder_, CCScriptTypes.COLON)
        if (builder_.tokenType in setOf(CCScriptTypes.PUBLIC, CCScriptTypes.PRIVATE_KW, CCScriptTypes.PROTECTED_KW)) builder_.advanceLexer()
        result_ = result_ && TypeRef(builder_, level_ + 1)
        result_ = result_ && InheritanceList_2(builder_, level_ + 1)
        exit_section_(builder_, marker_, null, result_)
        return result_
      }

      // (CCScriptTypes.COMMA TypeRef)*
      private fun InheritanceList_2(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "InheritanceList_2")) return false
        while (true) {
          val pos_ = current_position_(builder_)
          if (!InheritanceList_2_0(builder_, level_ + 1)) break
          if (!empty_element_parsed_guard_(builder_, "InheritanceList_2", pos_)) break
        }
        return true
      }

      // CCScriptTypes.COMMA TypeRef
      private fun InheritanceList_2_0(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "InheritanceList_2_0")) return false
        var result_: Boolean
        val marker_ = enter_section_(builder_)
        result_ = consumeToken(builder_, CCScriptTypes.COMMA)
        if (result_ && builder_.tokenType in setOf(CCScriptTypes.PUBLIC, CCScriptTypes.PRIVATE_KW, CCScriptTypes.PROTECTED_KW)) builder_.advanceLexer()
        result_ = result_ && TypeRef(builder_, level_ + 1)
        exit_section_(builder_, marker_, null, result_)
        return result_
      }

      /* ********************************************************** */
      // [TypeRef CCScriptTypes.EQ] CCScriptTypes.LBRACE [ Expr (CCScriptTypes.COMMA Expr)* ] CCScriptTypes.RBRACE
      private fun InitListExpr(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "InitListExpr")) return false
        var result_: Boolean
        val marker_ = enter_section_(builder_, level_, _NONE_, CCScriptTypes.INIT_LIST_EXPR, "<init list expr>")
        result_ = InitListExpr_0(builder_, level_ + 1)
        result_ = result_ && consumeToken(builder_, CCScriptTypes.LBRACE)
        result_ = result_ && InitListExpr_2(builder_, level_ + 1)
        result_ = result_ && consumeToken(builder_, CCScriptTypes.RBRACE)
        exit_section_(builder_, level_, marker_, result_, false, null)
        return result_
      }

      // [TypeRef CCScriptTypes.EQ]
      private fun InitListExpr_0(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "InitListExpr_0")) return false
        InitListExpr_0_0(builder_, level_ + 1)
        return true
      }

      // TypeRef CCScriptTypes.EQ
      private fun InitListExpr_0_0(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "InitListExpr_0_0")) return false
        var result_: Boolean
        val marker_ = enter_section_(builder_)
        result_ = TypeRef(builder_, level_ + 1)
        result_ = result_ && consumeToken(builder_, CCScriptTypes.EQ)
        exit_section_(builder_, marker_, null, result_)
        return result_
      }

      // [ Expr (CCScriptTypes.COMMA Expr)* ]
      private fun InitListExpr_2(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "InitListExpr_2")) return false
        InitListExpr_2_0(builder_, level_ + 1)
        return true
      }

      // Expr (CCScriptTypes.COMMA Expr)*
      private fun InitListExpr_2_0(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "InitListExpr_2_0")) return false
        var result_: Boolean
        val marker_ = enter_section_(builder_)
        result_ = Expr(builder_, level_ + 1)
        result_ = result_ && InitListExpr_2_0_1(builder_, level_ + 1)
        exit_section_(builder_, marker_, null, result_)
        return result_
      }

      // (CCScriptTypes.COMMA Expr)*
      private fun InitListExpr_2_0_1(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "InitListExpr_2_0_1")) return false
        while (true) {
          val pos_ = current_position_(builder_)
          if (!InitListExpr_2_0_1_0(builder_, level_ + 1)) break
          if (!empty_element_parsed_guard_(builder_, "InitListExpr_2_0_1", pos_)) break
        }
        return true
      }

      // CCScriptTypes.COMMA Expr
      private fun InitListExpr_2_0_1_0(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "InitListExpr_2_0_1_0")) return false
        var result_: Boolean
        val marker_ = enter_section_(builder_)
        result_ = consumeToken(builder_, CCScriptTypes.COMMA)
        result_ = result_ && Expr(builder_, level_ + 1)
        exit_section_(builder_, marker_, null, result_)
        return result_
      }

      /* ********************************************************** */
      // UInterfaceDecl? CCScriptTypes.INTERFACE_KW identifier InheritanceList? CCScriptTypes.LBRACE ClassMember_with_recover* CCScriptTypes.RBRACE CCScriptTypes.SEMICOLON?
      private fun InterfaceDecl(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "InterfaceDecl")) return false
        if (!nextTokenIs(builder_, "<interface decl>", CCScriptTypes.INTERFACE_KW, CCScriptTypes.UINTERFACE_KW)) return false
        var result_: Boolean
        val marker_ = enter_section_(builder_, level_, _NONE_, CCScriptTypes.INTERFACE_DECL, "<interface decl>")
        result_ = InterfaceDecl_0(builder_, level_ + 1)
        result_ = result_ && consumeToken(builder_, CCScriptTypes.INTERFACE_KW)
        result_ = result_ && identifier(builder_, level_ + 1)
        result_ = result_ && InterfaceDecl_3(builder_, level_ + 1)
        result_ = result_ && consumeToken(builder_, CCScriptTypes.LBRACE)
        result_ = result_ && InterfaceDecl_5(builder_, level_ + 1)
        result_ = result_ && consumeToken(builder_, CCScriptTypes.RBRACE)
        result_ = result_ && InterfaceDecl_7(builder_, level_ + 1)
        exit_section_(builder_, level_, marker_, result_, false, null)
        return result_
      }

      // UInterfaceDecl?
      private fun InterfaceDecl_0(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "InterfaceDecl_0")) return false
        UInterfaceDecl(builder_, level_ + 1)
        return true
      }

      // InheritanceList?
      private fun InterfaceDecl_3(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "InterfaceDecl_3")) return false
        InheritanceList(builder_, level_ + 1)
        return true
      }

      // ClassMember_with_recover*
      private fun InterfaceDecl_5(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "InterfaceDecl_5")) return false
        while (true) {
          val pos_ = current_position_(builder_)
          if (!ClassMember_with_recover(builder_, level_ + 1)) break
          if (!empty_element_parsed_guard_(builder_, "InterfaceDecl_5", pos_)) break
        }
        return true
      }

      // CCScriptTypes.SEMICOLON?
      private fun InterfaceDecl_7(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "InterfaceDecl_7")) return false
        consumeToken(builder_, CCScriptTypes.SEMICOLON)
        return true
      }

      /* ********************************************************** */
      // IfDefBlock

      //                | Declaration

      //                | Statement

      //                | Comment

      //                | CCScriptTypes.SEMICOLON
      private fun Item(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "Item")) return false
        if (DelegateMacro(builder_, level_ + 1)) return true
        var result_: Boolean
        result_ = IfDefBlock(builder_, level_ + 1)
        if (!result_) result_ = Declaration(builder_, level_ + 1)
        if (!result_) result_ = Statement(builder_, level_ + 1)
        if (!result_) result_ = Comment(builder_, level_ + 1)
        if (!result_) result_ = consumeToken(builder_, CCScriptTypes.SEMICOLON)
        return result_
      }

      /* ********************************************************** */
      // InclusiveOrExpr ((CCScriptTypes.ANDAND | CCScriptTypes.AND_KW) InclusiveOrExpr)*
      private fun LogicalAndExpr(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "LogicalAndExpr")) return false
        var result_: Boolean
        val marker_ = enter_section_(builder_, level_, _COLLAPSE_, CCScriptTypes.LOGICAL_AND_EXPR, "<logical and expr>")
        result_ = InclusiveOrExpr(builder_, level_ + 1)
        result_ = result_ && LogicalAndExpr_1(builder_, level_ + 1)
        exit_section_(builder_, level_, marker_, result_, false, null)
        return result_
      }

      // ((CCScriptTypes.ANDAND | CCScriptTypes.AND_KW) InclusiveOrExpr)*
      private fun LogicalAndExpr_1(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "LogicalAndExpr_1")) return false
        while (true) {
          val pos_ = current_position_(builder_)
          if (!LogicalAndExpr_1_0(builder_, level_ + 1)) break
          if (!empty_element_parsed_guard_(builder_, "LogicalAndExpr_1", pos_)) break
        }
        return true
      }

      // (CCScriptTypes.ANDAND | CCScriptTypes.AND_KW) InclusiveOrExpr
      private fun LogicalAndExpr_1_0(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "LogicalAndExpr_1_0")) return false
        var result_: Boolean
        val marker_ = enter_section_(builder_)
        result_ = LogicalAndExpr_1_0_0(builder_, level_ + 1)
        result_ = result_ && InclusiveOrExpr(builder_, level_ + 1)
        exit_section_(builder_, marker_, null, result_)
        return result_
      }

      // CCScriptTypes.ANDAND | CCScriptTypes.AND_KW
      private fun LogicalAndExpr_1_0_0(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "LogicalAndExpr_1_0_0")) return false
        var result_: Boolean
        result_ = consumeToken(builder_, CCScriptTypes.ANDAND)
        if (!result_) result_ = consumeToken(builder_, CCScriptTypes.AND_KW)
        return result_
      }

      /* ********************************************************** */
      // LogicalAndExpr ((CCScriptTypes.OROR | CCScriptTypes.OR_KW) LogicalAndExpr)*
      private fun LogicalOrExpr(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "LogicalOrExpr")) return false
        var result_: Boolean
        val marker_ = enter_section_(builder_, level_, _COLLAPSE_, CCScriptTypes.LOGICAL_OR_EXPR, "<logical or expr>")
        result_ = LogicalAndExpr(builder_, level_ + 1)
        result_ = result_ && LogicalOrExpr_1(builder_, level_ + 1)
        exit_section_(builder_, level_, marker_, result_, false, null)
        return result_
      }

      // ((CCScriptTypes.OROR | CCScriptTypes.OR_KW) LogicalAndExpr)*
      private fun LogicalOrExpr_1(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "LogicalOrExpr_1")) return false
        while (true) {
          val pos_ = current_position_(builder_)
          if (!LogicalOrExpr_1_0(builder_, level_ + 1)) break
          if (!empty_element_parsed_guard_(builder_, "LogicalOrExpr_1", pos_)) break
        }
        return true
      }

      // (CCScriptTypes.OROR | CCScriptTypes.OR_KW) LogicalAndExpr
      private fun LogicalOrExpr_1_0(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "LogicalOrExpr_1_0")) return false
        var result_: Boolean
        val marker_ = enter_section_(builder_)
        result_ = LogicalOrExpr_1_0_0(builder_, level_ + 1)
        result_ = result_ && LogicalAndExpr(builder_, level_ + 1)
        exit_section_(builder_, marker_, null, result_)
        return result_
      }

      // CCScriptTypes.OROR | CCScriptTypes.OR_KW
      private fun LogicalOrExpr_1_0_0(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "LogicalOrExpr_1_0_0")) return false
        var result_: Boolean
        result_ = consumeToken(builder_, CCScriptTypes.OROR)
        if (!result_) result_ = consumeToken(builder_, CCScriptTypes.OR_KW)
        return result_
      }

      /* ********************************************************** */
      // identifier (CCScriptTypes.EQ MetaArgValue)?
      private fun MetaArg(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "MetaArg")) return false
        if (!nextTokenIs(builder_, CCScriptTypes.IDENTIFIER)) return false
        var result_: Boolean
        val marker_ = enter_section_(builder_)
        result_ = identifier(builder_, level_ + 1)
        result_ = result_ && MetaArg_1(builder_, level_ + 1)
        exit_section_(builder_, marker_, null, result_)
        return result_
      }

      // (CCScriptTypes.EQ MetaArgValue)?
      private fun MetaArg_1(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "MetaArg_1")) return false
        MetaArg_1_0(builder_, level_ + 1)
        return true
      }

      // CCScriptTypes.EQ MetaArgValue
      private fun MetaArg_1_0(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "MetaArg_1_0")) return false
        var result_: Boolean
        val marker_ = enter_section_(builder_)
        result_ = consumeToken(builder_, CCScriptTypes.EQ)
        result_ = result_ && MetaArgValue(builder_, level_ + 1)
        exit_section_(builder_, marker_, null, result_)
        return result_
      }

      /* ********************************************************** */
      // CCScriptTypes.LPAREN [ MetaArg (CCScriptTypes.COMMA MetaArg)* CCScriptTypes.COMMA? ] CCScriptTypes.RPAREN
      private fun MetaArgList(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "MetaArgList")) return false
        if (!nextTokenIs(builder_, CCScriptTypes.LPAREN)) return false
        var result_: Boolean
        val marker_ = enter_section_(builder_)
        result_ = consumeToken(builder_, CCScriptTypes.LPAREN)
        result_ = result_ && MetaArgList_1(builder_, level_ + 1)
        result_ = result_ && consumeToken(builder_, CCScriptTypes.RPAREN)
        exit_section_(builder_, marker_, null, result_)
        return result_
      }

      // [ MetaArg (CCScriptTypes.COMMA MetaArg)* CCScriptTypes.COMMA? ]
      private fun MetaArgList_1(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "MetaArgList_1")) return false
        MetaArgList_1_0(builder_, level_ + 1)
        return true
      }

      // MetaArg (CCScriptTypes.COMMA MetaArg)* CCScriptTypes.COMMA?
      private fun MetaArgList_1_0(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "MetaArgList_1_0")) return false
        var result_: Boolean
        val marker_ = enter_section_(builder_)
        result_ = MetaArg(builder_, level_ + 1)
        result_ = result_ && MetaArgList_1_0_1(builder_, level_ + 1)
        result_ = result_ && MetaArgList_1_0_2(builder_, level_ + 1)
        exit_section_(builder_, marker_, null, result_)
        return result_
      }

      // (CCScriptTypes.COMMA MetaArg)*
      private fun MetaArgList_1_0_1(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "MetaArgList_1_0_1")) return false
        while (true) {
          val pos_ = current_position_(builder_)
          if (!MetaArgList_1_0_1_0(builder_, level_ + 1)) break
          if (!empty_element_parsed_guard_(builder_, "MetaArgList_1_0_1", pos_)) break
        }
        return true
      }

      // CCScriptTypes.COMMA MetaArg
      private fun MetaArgList_1_0_1_0(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "MetaArgList_1_0_1_0")) return false
        var result_: Boolean
        val marker_ = enter_section_(builder_)
        result_ = consumeToken(builder_, CCScriptTypes.COMMA)
        result_ = result_ && MetaArg(builder_, level_ + 1)
        exit_section_(builder_, marker_, null, result_)
        return result_
      }

      // CCScriptTypes.COMMA?
      private fun MetaArgList_1_0_2(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "MetaArgList_1_0_2")) return false
        consumeToken(builder_, CCScriptTypes.COMMA)
        return true
      }

      /* ********************************************************** */
      // CCScriptTypes.LPAREN [ MetaArg (CCScriptTypes.COMMA MetaArg)* CCScriptTypes.COMMA? ] CCScriptTypes.RPAREN

      //                        | Expr
      private fun MetaArgValue(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "MetaArgValue")) return false
        var result_: Boolean
        val marker_ = enter_section_(builder_)
        result_ = MetaArgValue_0(builder_, level_ + 1)
        if (!result_) result_ = Expr(builder_, level_ + 1)
        exit_section_(builder_, marker_, null, result_)
        return result_
      }

      // CCScriptTypes.LPAREN [ MetaArg (CCScriptTypes.COMMA MetaArg)* CCScriptTypes.COMMA? ] CCScriptTypes.RPAREN
      private fun MetaArgValue_0(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "MetaArgValue_0")) return false
        var result_: Boolean
        val marker_ = enter_section_(builder_)
        result_ = consumeToken(builder_, CCScriptTypes.LPAREN)
        result_ = result_ && MetaArgValue_0_1(builder_, level_ + 1)
        result_ = result_ && consumeToken(builder_, CCScriptTypes.RPAREN)
        exit_section_(builder_, marker_, null, result_)
        return result_
      }

      // [ MetaArg (CCScriptTypes.COMMA MetaArg)* CCScriptTypes.COMMA? ]
      private fun MetaArgValue_0_1(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "MetaArgValue_0_1")) return false
        MetaArgValue_0_1_0(builder_, level_ + 1)
        return true
      }

      // MetaArg (CCScriptTypes.COMMA MetaArg)* CCScriptTypes.COMMA?
      private fun MetaArgValue_0_1_0(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "MetaArgValue_0_1_0")) return false
        var result_: Boolean
        val marker_ = enter_section_(builder_)
        result_ = MetaArg(builder_, level_ + 1)
        result_ = result_ && MetaArgValue_0_1_0_1(builder_, level_ + 1)
        result_ = result_ && MetaArgValue_0_1_0_2(builder_, level_ + 1)
        exit_section_(builder_, marker_, null, result_)
        return result_
      }

      // (CCScriptTypes.COMMA MetaArg)*
      private fun MetaArgValue_0_1_0_1(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "MetaArgValue_0_1_0_1")) return false
        while (true) {
          val pos_ = current_position_(builder_)
          if (!MetaArgValue_0_1_0_1_0(builder_, level_ + 1)) break
          if (!empty_element_parsed_guard_(builder_, "MetaArgValue_0_1_0_1", pos_)) break
        }
        return true
      }

      // CCScriptTypes.COMMA MetaArg
      private fun MetaArgValue_0_1_0_1_0(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "MetaArgValue_0_1_0_1_0")) return false
        var result_: Boolean
        val marker_ = enter_section_(builder_)
        result_ = consumeToken(builder_, CCScriptTypes.COMMA)
        result_ = result_ && MetaArg(builder_, level_ + 1)
        exit_section_(builder_, marker_, null, result_)
        return result_
      }

      // CCScriptTypes.COMMA?
      private fun MetaArgValue_0_1_0_2(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "MetaArgValue_0_1_0_2")) return false
        consumeToken(builder_, CCScriptTypes.COMMA)
        return true
      }

      /* ********************************************************** */
      // UFunctionDecl? CCScriptTypes.MIXIN_KW FunctionDecl
      private fun MixinDecl(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "MixinDecl")) return false
        if (!nextTokenIs(builder_, "<mixin decl>", CCScriptTypes.MIXIN_KW, CCScriptTypes.UFUNCTION_KW)) return false
        var result_: Boolean
        val marker_ = enter_section_(builder_, level_, _NONE_, CCScriptTypes.MIXIN_DECL, "<mixin decl>")
        result_ = MixinDecl_0(builder_, level_ + 1)
        result_ = result_ && consumeToken(builder_, CCScriptTypes.MIXIN_KW)
        result_ = result_ && FunctionDecl(builder_, level_ + 1)
        exit_section_(builder_, level_, marker_, result_, false, null)
        return result_
      }

      // UFunctionDecl?
      private fun MixinDecl_0(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "MixinDecl_0")) return false
        UFunctionDecl(builder_, level_ + 1)
        return true
      }

      /* ********************************************************** */
      // UnaryExpr ((CCScriptTypes.MUL | CCScriptTypes.POWER | CCScriptTypes.DIV | CCScriptTypes.REM) UnaryExpr)*
      private fun MultiplyExpr(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "MultiplyExpr")) return false
        var result_: Boolean
        val marker_ = enter_section_(builder_, level_, _COLLAPSE_, CCScriptTypes.MULTIPLY_EXPR, "<multiply expr>")
        result_ = UnaryExpr(builder_, level_ + 1)
        result_ = result_ && MultiplyExpr_1(builder_, level_ + 1)
        exit_section_(builder_, level_, marker_, result_, false, null)
        return result_
      }

      // ((CCScriptTypes.MUL | CCScriptTypes.POWER | CCScriptTypes.DIV | CCScriptTypes.REM) UnaryExpr)*
      private fun MultiplyExpr_1(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "MultiplyExpr_1")) return false
        while (true) {
          val pos_ = current_position_(builder_)
          if (!MultiplyExpr_1_0(builder_, level_ + 1)) break
          if (!empty_element_parsed_guard_(builder_, "MultiplyExpr_1", pos_)) break
        }
        return true
      }

      // (CCScriptTypes.MUL | CCScriptTypes.POWER | CCScriptTypes.DIV | CCScriptTypes.REM) UnaryExpr
      private fun MultiplyExpr_1_0(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "MultiplyExpr_1_0")) return false
        var result_: Boolean
        val marker_ = enter_section_(builder_)
        result_ = MultiplyExpr_1_0_0(builder_, level_ + 1)
        result_ = result_ && UnaryExpr(builder_, level_ + 1)
        exit_section_(builder_, marker_, null, result_)
        return result_
      }

      // CCScriptTypes.MUL | CCScriptTypes.POWER | CCScriptTypes.DIV | CCScriptTypes.REM
      private fun MultiplyExpr_1_0_0(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "MultiplyExpr_1_0_0")) return false
        var result_: Boolean
        result_ = consumeToken(builder_, CCScriptTypes.MUL)
        if (!result_) result_ = consumeToken(builder_, CCScriptTypes.POWER)
        if (!result_) result_ = consumeToken(builder_, CCScriptTypes.DIV)
        if (!result_) result_ = consumeToken(builder_, CCScriptTypes.REM)
        return result_
      }

      /* ********************************************************** */
      // CCScriptTypes.NAMESPACE_KW NamespacePath CCScriptTypes.LBRACE NamespaceItem_with_recover* CCScriptTypes.RBRACE CCScriptTypes.SEMICOLON?
      private fun NamespaceDecl(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "NamespaceDecl")) return false
        if (!nextTokenIs(builder_, CCScriptTypes.NAMESPACE_KW)) return false
        var result_: Boolean
        var pinned_: Boolean
        val marker_ = enter_section_(builder_, level_, _NONE_, CCScriptTypes.NAMESPACE_DECL, null)
        result_ = consumeToken(builder_, CCScriptTypes.NAMESPACE_KW)
        pinned_ = result_ // pin = 1
        result_ = result_ && report_error_(builder_, NamespacePath(builder_, level_ + 1))
        result_ = pinned_ && report_error_(builder_, consumeToken(builder_, CCScriptTypes.LBRACE)) && result_
        result_ = pinned_ && report_error_(builder_, NamespaceDecl_3(builder_, level_ + 1)) && result_
        result_ = pinned_ && report_error_(builder_, consumeToken(builder_, CCScriptTypes.RBRACE)) && result_
        result_ = pinned_ && NamespaceDecl_5(builder_, level_ + 1) && result_
        exit_section_(builder_, level_, marker_, result_, pinned_, null)
        return result_ || pinned_
      }

      // NamespaceItem_with_recover*
      private fun NamespaceDecl_3(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "NamespaceDecl_3")) return false
        while (true) {
          val pos_ = current_position_(builder_)
          if (!NamespaceItem_with_recover(builder_, level_ + 1)) break
          if (!empty_element_parsed_guard_(builder_, "NamespaceDecl_3", pos_)) break
        }
        return true
      }

      // CCScriptTypes.SEMICOLON?
      private fun NamespaceDecl_5(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "NamespaceDecl_5")) return false
        consumeToken(builder_, CCScriptTypes.SEMICOLON)
        return true
      }

      /* ********************************************************** */
      // !(CCScriptTypes.RBRACE | CCScriptTypes.CLASS | CCScriptTypes.STRUCT | CCScriptTypes.ENUM | CCScriptTypes.INTERFACE_KW | CCScriptTypes.EVENT_KW | CCScriptTypes.DELEGATE_KW | CCScriptTypes.MIXIN_KW | CCScriptTypes.LOCAL_KW | CCScriptTypes.ASSET_KW

      //                                   | CCScriptTypes.TYPEDEF_KW | CCScriptTypes.NAMESPACE_KW | CCScriptTypes.UCLASS_KW | CCScriptTypes.USTRUCT_KW | CCScriptTypes.UENUM_KW | CCScriptTypes.UINTERFACE_KW | CCScriptTypes.UFUNCTION_KW | CCScriptTypes.UPROPERTY_KW

      //                                   | CCScriptTypes.DEFAULT_KW | CCScriptTypes.IDENTIFIER | CCScriptTypes.CONST | CCScriptTypes.VOID_KW

      //                                   | CCScriptTypes.INT_KW | CCScriptTypes.INT8_KW | CCScriptTypes.INT16_KW | CCScriptTypes.INT32_KW | CCScriptTypes.INT64_KW

      //                                   | CCScriptTypes.UINT_KW | CCScriptTypes.UINT8_KW | CCScriptTypes.UINT16_KW | CCScriptTypes.UINT32_KW | CCScriptTypes.UINT64_KW

      //                                   | CCScriptTypes.FLOAT_KW | CCScriptTypes.DOUBLE_KW | CCScriptTypes.BOOL_KW | CCScriptTypes.AUTO_KW | CCScriptTypes.AUTO

      //                                   | CCScriptTypes.PP_IF | CCScriptTypes.PP_ELIF | CCScriptTypes.PP_ELSE | CCScriptTypes.PP_ENDIF | CCScriptTypes.PP_DEFINE | <<eof>>)
      private fun NamespaceItem_recover(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "NamespaceItem_recover")) return false
        var result_: Boolean
        val marker_ = enter_section_(builder_, level_, _NOT_)
        result_ = !NamespaceItem_recover_0(builder_, level_ + 1)
        exit_section_(builder_, level_, marker_, result_, false, null)
        return result_
      }

      // CCScriptTypes.RBRACE | CCScriptTypes.CLASS | CCScriptTypes.STRUCT | CCScriptTypes.ENUM | CCScriptTypes.INTERFACE_KW | CCScriptTypes.EVENT_KW | CCScriptTypes.DELEGATE_KW | CCScriptTypes.MIXIN_KW | CCScriptTypes.LOCAL_KW | CCScriptTypes.ASSET_KW

      //                                   | CCScriptTypes.TYPEDEF_KW | CCScriptTypes.NAMESPACE_KW | CCScriptTypes.UCLASS_KW | CCScriptTypes.USTRUCT_KW | CCScriptTypes.UENUM_KW | CCScriptTypes.UINTERFACE_KW | CCScriptTypes.UFUNCTION_KW | CCScriptTypes.UPROPERTY_KW

      //                                   | CCScriptTypes.DEFAULT_KW | CCScriptTypes.IDENTIFIER | CCScriptTypes.CONST | CCScriptTypes.VOID_KW

      //                                   | CCScriptTypes.INT_KW | CCScriptTypes.INT8_KW | CCScriptTypes.INT16_KW | CCScriptTypes.INT32_KW | CCScriptTypes.INT64_KW

      //                                   | CCScriptTypes.UINT_KW | CCScriptTypes.UINT8_KW | CCScriptTypes.UINT16_KW | CCScriptTypes.UINT32_KW | CCScriptTypes.UINT64_KW

      //                                   | CCScriptTypes.FLOAT_KW | CCScriptTypes.DOUBLE_KW | CCScriptTypes.BOOL_KW | CCScriptTypes.AUTO_KW | CCScriptTypes.AUTO

      //                                   | CCScriptTypes.PP_IF | CCScriptTypes.PP_ELIF | CCScriptTypes.PP_ELSE | CCScriptTypes.PP_ENDIF | CCScriptTypes.PP_DEFINE | <<eof>>
      private fun NamespaceItem_recover_0(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "NamespaceItem_recover_0")) return false
        if (builder_.tokenType in setOf(CCScriptTypes.STATIC, CCScriptTypes.EXPLICIT_KW, CCScriptTypes.PUBLIC, CCScriptTypes.AND, CCScriptTypes.MUL, CCScriptTypes.LBRACE, CCScriptTypes.COLONCOLON)) return true
        var result_: Boolean
        val marker_ = enter_section_(builder_)
        result_ = consumeToken(builder_, CCScriptTypes.RBRACE)
        if (!result_) result_ = consumeToken(builder_, CCScriptTypes.CLASS)
        if (!result_) result_ = consumeToken(builder_, CCScriptTypes.STRUCT)
        if (!result_) result_ = consumeToken(builder_, CCScriptTypes.ENUM)
        if (!result_) result_ = consumeToken(builder_, CCScriptTypes.INTERFACE_KW)
        if (!result_) result_ = consumeToken(builder_, CCScriptTypes.EVENT_KW)
        if (!result_) result_ = consumeToken(builder_, CCScriptTypes.DELEGATE_KW)
        if (!result_) result_ = consumeToken(builder_, CCScriptTypes.MIXIN_KW)
        if (!result_) result_ = consumeToken(builder_, CCScriptTypes.LOCAL_KW)
        if (!result_) result_ = consumeToken(builder_, CCScriptTypes.ASSET_KW)
        if (!result_) result_ = consumeToken(builder_, CCScriptTypes.TYPEDEF_KW)
        if (!result_) result_ = consumeToken(builder_, CCScriptTypes.NAMESPACE_KW)
        if (!result_) result_ = consumeToken(builder_, CCScriptTypes.UCLASS_KW)
        if (!result_) result_ = consumeToken(builder_, CCScriptTypes.USTRUCT_KW)
        if (!result_) result_ = consumeToken(builder_, CCScriptTypes.UENUM_KW)
        if (!result_) result_ = consumeToken(builder_, CCScriptTypes.UINTERFACE_KW)
        if (!result_) result_ = consumeToken(builder_, CCScriptTypes.UFUNCTION_KW)
        if (!result_) result_ = consumeToken(builder_, CCScriptTypes.UPROPERTY_KW)
        if (!result_) result_ = consumeToken(builder_, CCScriptTypes.DEFAULT_KW)
        if (!result_) result_ = consumeToken(builder_, CCScriptTypes.IDENTIFIER)
        if (!result_) result_ = consumeToken(builder_, CCScriptTypes.CONST)
        if (!result_) result_ = consumeToken(builder_, CCScriptTypes.VOID_KW)
        if (!result_) result_ = consumeToken(builder_, CCScriptTypes.INT_KW)
        if (!result_) result_ = consumeToken(builder_, CCScriptTypes.INT8_KW)
        if (!result_) result_ = consumeToken(builder_, CCScriptTypes.INT16_KW)
        if (!result_) result_ = consumeToken(builder_, CCScriptTypes.INT32_KW)
        if (!result_) result_ = consumeToken(builder_, CCScriptTypes.INT64_KW)
        if (!result_) result_ = consumeToken(builder_, CCScriptTypes.UINT_KW)
        if (!result_) result_ = consumeToken(builder_, CCScriptTypes.UINT8_KW)
        if (!result_) result_ = consumeToken(builder_, CCScriptTypes.UINT16_KW)
        if (!result_) result_ = consumeToken(builder_, CCScriptTypes.UINT32_KW)
        if (!result_) result_ = consumeToken(builder_, CCScriptTypes.UINT64_KW)
        if (!result_) result_ = consumeToken(builder_, CCScriptTypes.FLOAT_KW)
        if (!result_) result_ = consumeToken(builder_, CCScriptTypes.DOUBLE_KW)
        if (!result_) result_ = consumeToken(builder_, CCScriptTypes.BOOL_KW)
        if (!result_) result_ = consumeToken(builder_, CCScriptTypes.AUTO_KW)
        if (!result_) result_ = consumeToken(builder_, CCScriptTypes.AUTO)
        if (!result_) result_ = consumeToken(builder_, CCScriptTypes.PP_IF)
        if (!result_) result_ = consumeToken(builder_, CCScriptTypes.PP_ELIF)
        if (!result_) result_ = consumeToken(builder_, CCScriptTypes.PP_ELSE)
        if (!result_) result_ = consumeToken(builder_, CCScriptTypes.PP_ENDIF)
        if (!result_) result_ = consumeToken(builder_, CCScriptTypes.PP_DEFINE)
        if (!result_) result_ = eof(builder_, level_ + 1)
        exit_section_(builder_, marker_, null, result_)
        return result_
      }

      /* ********************************************************** */
      // !(CCScriptTypes.RBRACE | <<eof>>) Item
      private fun NamespaceItem_with_recover(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "NamespaceItem_with_recover")) return false
        var result_: Boolean
        var pinned_: Boolean
        val marker_ = enter_section_(builder_, level_, _NONE_)
        result_ = NamespaceItem_with_recover_0(builder_, level_ + 1)
        pinned_ = result_ // pin = 1
        result_ = result_ && Item(builder_, level_ + 1)
        exit_section_(builder_, level_, marker_, result_, pinned_, Parser { b, l -> NamespaceItem_recover(b, l) })
        return result_ || pinned_
      }

      // !(CCScriptTypes.RBRACE | <<eof>>)
      private fun NamespaceItem_with_recover_0(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "NamespaceItem_with_recover_0")) return false
        var result_: Boolean
        val marker_ = enter_section_(builder_, level_, _NOT_)
        result_ = !NamespaceItem_with_recover_0_0(builder_, level_ + 1)
        exit_section_(builder_, level_, marker_, result_, false, null)
        return result_
      }

      // CCScriptTypes.RBRACE | <<eof>>
      private fun NamespaceItem_with_recover_0_0(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "NamespaceItem_with_recover_0_0")) return false
        var result_: Boolean
        val marker_ = enter_section_(builder_)
        result_ = consumeToken(builder_, CCScriptTypes.RBRACE)
        if (!result_) result_ = eof(builder_, level_ + 1)
        exit_section_(builder_, marker_, null, result_)
        return result_
      }

      /* ********************************************************** */
      // identifier (CCScriptTypes.COLONCOLON identifier)*
      private fun NamespacePath(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "NamespacePath")) return false
        if (!nextTokenIs(builder_, CCScriptTypes.IDENTIFIER)) return false
        var result_: Boolean
        val marker_ = enter_section_(builder_)
        result_ = identifier(builder_, level_ + 1)
        result_ = result_ && NamespacePath_1(builder_, level_ + 1)
        exit_section_(builder_, marker_, null, result_)
        return result_
      }

      // (CCScriptTypes.COLONCOLON identifier)*
      private fun NamespacePath_1(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "NamespacePath_1")) return false
        while (true) {
          val pos_ = current_position_(builder_)
          if (!NamespacePath_1_0(builder_, level_ + 1)) break
          if (!empty_element_parsed_guard_(builder_, "NamespacePath_1", pos_)) break
        }
        return true
      }

      // CCScriptTypes.COLONCOLON identifier
      private fun NamespacePath_1_0(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "NamespacePath_1_0")) return false
        var result_: Boolean
        val marker_ = enter_section_(builder_)
        result_ = consumeToken(builder_, CCScriptTypes.COLONCOLON)
        result_ = result_ && identifier(builder_, level_ + 1)
        exit_section_(builder_, marker_, null, result_)
        return result_
      }

      /* ********************************************************** */
      // CompoundStatement

      //                            | ExpressionStatement

      //                            | IfStatement

      //                            | SwitchStatement

      //                            | DoStatement

      //                            | WhileStatement

      //                            | ForStatement

      //                            | ForeachStatement

      //                            | ReturnStatement

      //                            | BreakStatement

      //                            | ContinueStatement

      //                            | VariableDecl
      private fun NonCaseStatement(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "NonCaseStatement")) return false
        if (FallthroughAttribute(builder_)) return true
        var result_: Boolean
        result_ = CompoundStatement(builder_, level_ + 1)
        if (!result_) result_ = ExpressionStatement(builder_, level_ + 1)
        if (!result_) result_ = IfStatement(builder_, level_ + 1)
        if (!result_) result_ = SwitchStatement(builder_, level_ + 1)
        if (!result_) result_ = DoStatement(builder_, level_ + 1)
        if (!result_) result_ = WhileStatement(builder_, level_ + 1)
        if (!result_) result_ = ForStatement(builder_, level_ + 1)
        if (!result_) result_ = ForeachStatement(builder_, level_ + 1)
        if (!result_) result_ = ReturnStatement(builder_, level_ + 1)
        if (!result_) result_ = BreakStatement(builder_, level_ + 1)
        if (!result_) result_ = ContinueStatement(builder_, level_ + 1)
        if (!result_) result_ = VariableDecl(builder_, level_ + 1)
        return result_
      }

      /* ********************************************************** */
      // CCScriptTypes.PP_DEFINE
      private fun PP_DefineDirective(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "PP_DefineDirective")) return false
        if (!nextTokenIs(builder_, CCScriptTypes.PP_DEFINE)) return false
        var result_: Boolean
        val marker_ = enter_section_(builder_)
        result_ = consumeToken(builder_, CCScriptTypes.PP_DEFINE)
        exit_section_(builder_, marker_, CCScriptTypes.PP_DEFINE_DIRECTIVE, result_)
        return result_
      }

      /* ********************************************************** */
      // DeclarationSpecifier identifier [ CCScriptTypes.EQ ConditionalExpr ]
      private fun ParameterDecl(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "ParameterDecl")) return false
        var result_: Boolean
        val marker_ = enter_section_(builder_, level_, _NONE_, CCScriptTypes.PARAMETER_DECL, "<parameter decl>")
        result_ = DeclarationSpecifier(builder_, level_ + 1)
        if (builder_.tokenType !in setOf(CCScriptTypes.COMMA, CCScriptTypes.RPAREN))
            result_ = result_ && identifier(builder_, level_ + 1)
        result_ = result_ && ParameterDecl_2(builder_, level_ + 1)
        exit_section_(builder_, level_, marker_, result_, false, null)
        return result_
      }

      // [ CCScriptTypes.EQ ConditionalExpr ]
      private fun ParameterDecl_2(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "ParameterDecl_2")) return false
        ParameterDecl_2_0(builder_, level_ + 1)
        return true
      }

      // CCScriptTypes.EQ ConditionalExpr
      private fun ParameterDecl_2_0(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "ParameterDecl_2_0")) return false
        var result_: Boolean
        val marker_ = enter_section_(builder_)
        result_ = consumeToken(builder_, CCScriptTypes.EQ)
        result_ = result_ && ConditionalExpr(builder_, level_ + 1)
        exit_section_(builder_, marker_, null, result_)
        return result_
      }

      /* ********************************************************** */
      // CCScriptTypes.LPAREN [ CCScriptTypes.VOID_KW | ParameterDecl (CCScriptTypes.COMMA ParameterDecl)* CCScriptTypes.COMMA? ] CCScriptTypes.RPAREN
      private fun ParameterList(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "ParameterList")) return false
        if (!nextTokenIs(builder_, CCScriptTypes.LPAREN)) return false
        var result_: Boolean
        val marker_ = enter_section_(builder_)
        result_ = consumeToken(builder_, CCScriptTypes.LPAREN)
        result_ = result_ && ParameterList_1(builder_, level_ + 1)
        result_ = result_ && consumeToken(builder_, CCScriptTypes.RPAREN)
        exit_section_(builder_, marker_, CCScriptTypes.PARAMETER_LIST, result_)
        return result_
      }

      // [ CCScriptTypes.VOID_KW | ParameterDecl (CCScriptTypes.COMMA ParameterDecl)* CCScriptTypes.COMMA? ]
      private fun ParameterList_1(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "ParameterList_1")) return false
        ParameterList_1_0(builder_, level_ + 1)
        return true
      }

      // CCScriptTypes.VOID_KW | ParameterDecl (CCScriptTypes.COMMA ParameterDecl)* CCScriptTypes.COMMA?
      private fun ParameterList_1_0(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "ParameterList_1_0")) return false
        var result_: Boolean
        val marker_ = enter_section_(builder_)
        result_ = consumeToken(builder_, CCScriptTypes.VOID_KW)
        if (!result_) result_ = ParameterList_1_0_1(builder_, level_ + 1)
        exit_section_(builder_, marker_, null, result_)
        return result_
      }

      // ParameterDecl (CCScriptTypes.COMMA ParameterDecl)* CCScriptTypes.COMMA?
      private fun ParameterList_1_0_1(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "ParameterList_1_0_1")) return false
        var result_: Boolean
        val marker_ = enter_section_(builder_)
        result_ = ParameterDecl(builder_, level_ + 1)
        result_ = result_ && ParameterList_1_0_1_1(builder_, level_ + 1)
        result_ = result_ && ParameterList_1_0_1_2(builder_, level_ + 1)
        exit_section_(builder_, marker_, null, result_)
        return result_
      }

      // (CCScriptTypes.COMMA ParameterDecl)*
      private fun ParameterList_1_0_1_1(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "ParameterList_1_0_1_1")) return false
        while (true) {
          val pos_ = current_position_(builder_)
          if (!ParameterList_1_0_1_1_0(builder_, level_ + 1)) break
          if (!empty_element_parsed_guard_(builder_, "ParameterList_1_0_1_1", pos_)) break
        }
        return true
      }

      // CCScriptTypes.COMMA ParameterDecl
      private fun ParameterList_1_0_1_1_0(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "ParameterList_1_0_1_1_0")) return false
        var result_: Boolean
        val marker_ = enter_section_(builder_)
        result_ = consumeToken(builder_, CCScriptTypes.COMMA)
        result_ = result_ && ParameterDecl(builder_, level_ + 1)
        exit_section_(builder_, marker_, null, result_)
        return result_
      }

      // CCScriptTypes.COMMA?
      private fun ParameterList_1_0_1_2(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "ParameterList_1_0_1_2")) return false
        consumeToken(builder_, CCScriptTypes.COMMA)
        return true
      }

      /* ********************************************************** */
      // CCScriptTypes.LPAREN Expr CCScriptTypes.RPAREN
      private fun ParenthesizedExpr(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "ParenthesizedExpr")) return false
        if (!nextTokenIs(builder_, CCScriptTypes.LPAREN)) return false
        var result_: Boolean
        val marker_ = enter_section_(builder_)
        result_ = consumeToken(builder_, CCScriptTypes.LPAREN)
        result_ = result_ && Expr(builder_, level_ + 1)
        result_ = result_ && consumeToken(builder_, CCScriptTypes.RPAREN)
        exit_section_(builder_, marker_, CCScriptTypes.PARENTHESIZED_EXPR, result_)
        return result_
      }

      /* ********************************************************** */
      // PrimaryExpr PostfixPart* PostfixUpdate?
      private fun PostfixExpr(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "PostfixExpr")) return false
        var result_: Boolean
        val marker_ = enter_section_(builder_, level_, _COLLAPSE_, CCScriptTypes.POSTFIX_EXPR, "<postfix expr>")
        result_ = PrimaryExpr(builder_, level_ + 1)
        result_ = result_ && PostfixExpr_1(builder_, level_ + 1)
        result_ = result_ && PostfixExpr_2(builder_, level_ + 1)
        exit_section_(builder_, level_, marker_, result_, false, null)
        return result_
      }

      // PostfixPart*
      private fun PostfixExpr_1(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "PostfixExpr_1")) return false
        while (true) {
          val pos_ = current_position_(builder_)
          if (!PostfixPart(builder_, level_ + 1)) break
          if (!empty_element_parsed_guard_(builder_, "PostfixExpr_1", pos_)) break
        }
        return true
      }

      // PostfixUpdate?
      private fun PostfixExpr_2(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "PostfixExpr_2")) return false
        PostfixUpdate(builder_, level_ + 1)
        return true
      }

      /* ********************************************************** */
      // ScopeSuffix

      //                       | FieldSuffix

      //                       | SubscriptSuffix

      //                       | CallSuffix
      private fun PostfixPart(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "PostfixPart")) return false
        var result_: Boolean
        result_ = ScopeSuffix(builder_, level_ + 1)
        if (!result_) result_ = FieldSuffix(builder_, level_ + 1)
        if (!result_) result_ = SubscriptSuffix(builder_, level_ + 1)
        if (!result_) result_ = CallSuffix(builder_, level_ + 1)
        return result_
      }

      /* ********************************************************** */
      // CCScriptTypes.MINUSMINUS | CCScriptTypes.PLUSPLUS
      private fun PostfixUpdate(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "PostfixUpdate")) return false
        if (!nextTokenIs(builder_, "", CCScriptTypes.MINUSMINUS, CCScriptTypes.PLUSPLUS)) return false
        var result_: Boolean
        result_ = consumeToken(builder_, CCScriptTypes.MINUSMINUS)
        if (!result_) result_ = consumeToken(builder_, CCScriptTypes.PLUSPLUS)
        return result_
      }

      /* ********************************************************** */
      // CCScriptTypes.AT | CCScriptTypes.NOT_KW | CCScriptTypes.EXCL | CCScriptTypes.TILDE | CCScriptTypes.MINUS | CCScriptTypes.PLUS
      private fun PrefixOp(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "PrefixOp")) return false
        var result_: Boolean
        result_ = consumeToken(builder_, CCScriptTypes.AT)
        if (!result_) result_ = consumeToken(builder_, CCScriptTypes.NOT_KW)
        if (!result_) result_ = consumeToken(builder_, CCScriptTypes.EXCL)
        if (!result_) result_ = consumeToken(builder_, CCScriptTypes.TILDE)
        if (!result_) result_ = consumeToken(builder_, CCScriptTypes.MINUS)
        if (!result_) result_ = consumeToken(builder_, CCScriptTypes.PLUS)
        if (!result_) result_ = consumeToken(builder_, CCScriptTypes.MUL)
        if (!result_) result_ = consumeToken(builder_, CCScriptTypes.AND)
        return result_
      }

      /* ********************************************************** */
      // (CCScriptTypes.MINUSMINUS | CCScriptTypes.PLUSPLUS) UnaryExpr
      private fun PrefixUpdateExpr(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "PrefixUpdateExpr")) return false
        if (!nextTokenIs(builder_, "", CCScriptTypes.MINUSMINUS, CCScriptTypes.PLUSPLUS)) return false
        var result_: Boolean
        val marker_ = enter_section_(builder_)
        result_ = PrefixUpdateExpr_0(builder_, level_ + 1)
        result_ = result_ && UnaryExpr(builder_, level_ + 1)
        exit_section_(builder_, marker_, null, result_)
        return result_
      }

      // CCScriptTypes.MINUSMINUS | CCScriptTypes.PLUSPLUS
      private fun PrefixUpdateExpr_0(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "PrefixUpdateExpr_0")) return false
        var result_: Boolean
        result_ = consumeToken(builder_, CCScriptTypes.MINUSMINUS)
        if (!result_) result_ = consumeToken(builder_, CCScriptTypes.PLUSPLUS)
        return result_
      }

      /* ********************************************************** */
      // VariableAccessExpr

      //               | InitListExpr

      //               | StringConcatExpr

      //               | FStringExpr

      //               | number_literal

      //               | string_literal

      //               | bool_literal

      //               | null_literal

      //               | ParenthesizedExpr
      private fun PrimaryExpr(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "PrimaryExpr")) return false
        var result_: Boolean
        val marker_ = enter_section_(builder_, level_, _COLLAPSE_, CCScriptTypes.PRIMARY_EXPR, "<primary expr>")
        result_ = StringConcatExpr(builder_, level_ + 1)
        if (!result_) result_ = VariableAccessExpr(builder_, level_ + 1)
        if (!result_) result_ = InitListExpr(builder_, level_ + 1)
        if (!result_) result_ = FStringExpr(builder_, level_ + 1)
        if (!result_) result_ = number_literal(builder_, level_ + 1)
        if (!result_) result_ = string_literal(builder_, level_ + 1)
        if (!result_) result_ = bool_literal(builder_, level_ + 1)
        if (!result_) result_ = null_literal(builder_, level_ + 1)
        if (!result_) result_ = ParenthesizedExpr(builder_, level_ + 1)
        exit_section_(builder_, level_, marker_, result_, false, null)
        return result_
      }

      /* ********************************************************** */
      // CCScriptTypes.VOID_KW

      //                         | CCScriptTypes.INT_KW | CCScriptTypes.INT8_KW | CCScriptTypes.INT16_KW | CCScriptTypes.INT32_KW | CCScriptTypes.INT64_KW

      //                         | CCScriptTypes.UINT_KW | CCScriptTypes.UINT8_KW | CCScriptTypes.UINT16_KW | CCScriptTypes.UINT32_KW | CCScriptTypes.UINT64_KW

      //                         | CCScriptTypes.FLOAT_KW | CCScriptTypes.DOUBLE_KW | CCScriptTypes.BOOL_KW
      private fun PrimitiveType(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "PrimitiveType")) return false
        var result_: Boolean
        result_ = consumeToken(builder_, CCScriptTypes.VOID_KW)
        if (!result_) result_ = consumeToken(builder_, CCScriptTypes.INT_KW)
        if (!result_) result_ = consumeToken(builder_, CCScriptTypes.INT8_KW)
        if (!result_) result_ = consumeToken(builder_, CCScriptTypes.INT16_KW)
        if (!result_) result_ = consumeToken(builder_, CCScriptTypes.INT32_KW)
        if (!result_) result_ = consumeToken(builder_, CCScriptTypes.INT64_KW)
        if (!result_) result_ = consumeToken(builder_, CCScriptTypes.UINT_KW)
        if (!result_) result_ = consumeToken(builder_, CCScriptTypes.UINT8_KW)
        if (!result_) result_ = consumeToken(builder_, CCScriptTypes.UINT16_KW)
        if (!result_) result_ = consumeToken(builder_, CCScriptTypes.UINT32_KW)
        if (!result_) result_ = consumeToken(builder_, CCScriptTypes.UINT64_KW)
        if (!result_) result_ = consumeToken(builder_, CCScriptTypes.FLOAT_KW)
        if (!result_) result_ = consumeToken(builder_, CCScriptTypes.DOUBLE_KW)
        if (!result_) result_ = consumeToken(builder_, CCScriptTypes.BOOL_KW)
        return result_
      }

      /* ********************************************************** */
      // ShiftExpr ((CCScriptTypes.GT | CCScriptTypes.GTEQ | CCScriptTypes.LTEQ | CCScriptTypes.LT | CCScriptTypes.IS_KW | CCScriptTypes.EXCL CCScriptTypes.IS_KW) ShiftExpr)*
      private fun RelationalExpr(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "RelationalExpr")) return false
        var result_: Boolean
        val marker_ = enter_section_(builder_, level_, _COLLAPSE_, CCScriptTypes.RELATIONAL_EXPR, "<relational expr>")
        result_ = ThreeWayExpr(builder_, level_ + 1)
        result_ = result_ && RelationalExpr_1(builder_, level_ + 1)
        exit_section_(builder_, level_, marker_, result_, false, null)
        return result_
      }

      // ((CCScriptTypes.GT | CCScriptTypes.GTEQ | CCScriptTypes.LTEQ | CCScriptTypes.LT | CCScriptTypes.IS_KW | CCScriptTypes.EXCL CCScriptTypes.IS_KW) ShiftExpr)*
      private fun RelationalExpr_1(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "RelationalExpr_1")) return false
        while (true) {
          val pos_ = current_position_(builder_)
          if (!RelationalExpr_1_0(builder_, level_ + 1)) break
          if (!empty_element_parsed_guard_(builder_, "RelationalExpr_1", pos_)) break
        }
        return true
      }

      // (CCScriptTypes.GT | CCScriptTypes.GTEQ | CCScriptTypes.LTEQ | CCScriptTypes.LT | CCScriptTypes.IS_KW | CCScriptTypes.EXCL CCScriptTypes.IS_KW) ShiftExpr
      private fun RelationalExpr_1_0(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "RelationalExpr_1_0")) return false
        var result_: Boolean
        val marker_ = enter_section_(builder_)
        result_ = RelationalExpr_1_0_0(builder_, level_ + 1)
        result_ = result_ && ThreeWayExpr(builder_, level_ + 1)
        exit_section_(builder_, marker_, null, result_)
        return result_
      }

      // CCScriptTypes.GT | CCScriptTypes.GTEQ | CCScriptTypes.LTEQ | CCScriptTypes.LT | CCScriptTypes.IS_KW | CCScriptTypes.EXCL CCScriptTypes.IS_KW
      private fun RelationalExpr_1_0_0(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "RelationalExpr_1_0_0")) return false
        var result_: Boolean
        val marker_ = enter_section_(builder_)
        result_ = consumeToken(builder_, CCScriptTypes.GT)
        if (!result_) result_ = consumeToken(builder_, CCScriptTypes.GTEQ)
        if (!result_) result_ = consumeToken(builder_, CCScriptTypes.LTEQ)
        if (!result_) result_ = consumeToken(builder_, CCScriptTypes.LT)
        if (!result_) result_ = consumeToken(builder_, CCScriptTypes.IS_KW)
        if (!result_) result_ = parseTokens(builder_, 0, CCScriptTypes.EXCL, CCScriptTypes.IS_KW)
        exit_section_(builder_, marker_, null, result_)
        return result_
      }

      /* ********************************************************** */
      // CCScriptTypes.RETURN Expr? CCScriptTypes.SEMICOLON
      private fun ReturnStatement(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "ReturnStatement")) return false
        if (!nextTokenIs(builder_, CCScriptTypes.RETURN)) return false
        var result_: Boolean
        val marker_ = enter_section_(builder_)
        result_ = consumeToken(builder_, CCScriptTypes.RETURN)
        result_ = result_ && ReturnStatement_1(builder_, level_ + 1)
        result_ = result_ && consumeToken(builder_, CCScriptTypes.SEMICOLON)
        exit_section_(builder_, marker_, CCScriptTypes.RETURN_STATEMENT, result_)
        return result_
      }

      // Expr?
      private fun ReturnStatement_1(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "ReturnStatement_1")) return false
        Expr(builder_, level_ + 1)
        return true
      }

      /* ********************************************************** */
      // An absolute scope may also contain qualified names, e.g. ::Owner::Domain::Type.
      private fun ScopeRef(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "ScopeRef")) return false
        if (!nextTokenIs(builder_, "<scope ref>", CCScriptTypes.COLONCOLON, CCScriptTypes.IDENTIFIER)) return false
        var result_: Boolean
        val marker_ = enter_section_(builder_, level_, _NONE_, CCScriptTypes.SCOPE_REF, "<scope ref>")
        result_ = ScopeRef_0(builder_, level_ + 1)
        if (!result_) {
          result_ = consumeToken(builder_, CCScriptTypes.COLONCOLON)
          if (result_) ScopeRef_0(builder_, level_ + 1)
        }
        exit_section_(builder_, level_, marker_, result_, false, null)
        return result_
      }

      // (identifier TypeArgument? CCScriptTypes.COLONCOLON)+
      private fun ScopeRef_0(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "ScopeRef_0")) return false
        var result_: Boolean
        val marker_ = enter_section_(builder_)
        result_ = ScopeRef_0_0(builder_, level_ + 1)
        while (result_) {
          val pos_ = current_position_(builder_)
          if (!ScopeRef_0_0(builder_, level_ + 1)) break
          if (!empty_element_parsed_guard_(builder_, "ScopeRef_0", pos_)) break
        }
        exit_section_(builder_, marker_, null, result_)
        return result_
      }

      // identifier TypeArgument? CCScriptTypes.COLONCOLON
      private fun ScopeRef_0_0(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "ScopeRef_0_0")) return false
        var result_: Boolean
        val marker_ = enter_section_(builder_)
        result_ = identifier(builder_, level_ + 1)
        result_ = result_ && ScopeRef_0_0_1(builder_, level_ + 1)
        result_ = result_ && consumeToken(builder_, CCScriptTypes.COLONCOLON)
        exit_section_(builder_, marker_, null, result_)
        return result_
      }

      // TypeArgument?
      private fun ScopeRef_0_0_1(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "ScopeRef_0_0_1")) return false
        TypeArgument(builder_, level_ + 1)
        return true
      }

      /* ********************************************************** */
      // CCScriptTypes.COLONCOLON identifier
      private fun ScopeSuffix(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "ScopeSuffix")) return false
        if (!nextTokenIs(builder_, CCScriptTypes.COLONCOLON)) return false
        var result_: Boolean
        val marker_ = enter_section_(builder_)
        result_ = consumeToken(builder_, CCScriptTypes.COLONCOLON)
        result_ = result_ && identifier(builder_, level_ + 1)
        exit_section_(builder_, marker_, null, result_)
        return result_
      }

      /* ********************************************************** */
      // ScriptItem*
      private fun Script(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "Script")) return false
        while (true) {
          val pos_ = current_position_(builder_)
          if (!ScriptItem(builder_, level_ + 1)) break
          if (!empty_element_parsed_guard_(builder_, "Script", pos_)) break
        }
        return true
      }

      /* ********************************************************** */
      // !(<<eof>>) Item
      private fun ScriptItem(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "ScriptItem")) return false
        var result_: Boolean
        var pinned_: Boolean
        val marker_ = enter_section_(builder_, level_, _NONE_)
        result_ = ScriptItem_0(builder_, level_ + 1)
        pinned_ = result_ // pin = 1
        result_ = result_ && Item(builder_, level_ + 1)
        exit_section_(builder_, level_, marker_, result_, pinned_, Parser { b, l -> ScriptItem_recover(b, l) })
        return result_ || pinned_
      }

      // !(<<eof>>)
      private fun ScriptItem_0(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "ScriptItem_0")) return false
        var result_: Boolean
        val marker_ = enter_section_(builder_, level_, _NOT_)
        result_ = !ScriptItem_0_0(builder_, level_ + 1)
        exit_section_(builder_, level_, marker_, result_, false, null)
        return result_
      }

      // <<eof>>
      private fun ScriptItem_0_0(builder_: PsiBuilder, level_: Int): Boolean {
        return eof(builder_, level_ + 1)
      }

      /* ********************************************************** */
      // !(CCScriptTypes.CLASS | CCScriptTypes.STRUCT | CCScriptTypes.ENUM | CCScriptTypes.INTERFACE_KW | CCScriptTypes.EVENT_KW | CCScriptTypes.DELEGATE_KW | CCScriptTypes.MIXIN_KW | CCScriptTypes.LOCAL_KW | CCScriptTypes.ASSET_KW

      //                                | CCScriptTypes.TYPEDEF_KW | CCScriptTypes.NAMESPACE_KW | CCScriptTypes.UCLASS_KW | CCScriptTypes.USTRUCT_KW | CCScriptTypes.UENUM_KW | CCScriptTypes.UINTERFACE_KW | CCScriptTypes.UFUNCTION_KW | CCScriptTypes.UPROPERTY_KW

      //                                | CCScriptTypes.DEFAULT_KW | CCScriptTypes.IDENTIFIER | CCScriptTypes.CONST | CCScriptTypes.VOID_KW

      //                                | CCScriptTypes.INT_KW | CCScriptTypes.INT8_KW | CCScriptTypes.INT16_KW | CCScriptTypes.INT32_KW | CCScriptTypes.INT64_KW

      //                                | CCScriptTypes.UINT_KW | CCScriptTypes.UINT8_KW | CCScriptTypes.UINT16_KW | CCScriptTypes.UINT32_KW | CCScriptTypes.UINT64_KW

      //                                | CCScriptTypes.FLOAT_KW | CCScriptTypes.DOUBLE_KW | CCScriptTypes.BOOL_KW | CCScriptTypes.AUTO_KW | CCScriptTypes.AUTO

      //                                | CCScriptTypes.PP_IF | CCScriptTypes.PP_ELIF | CCScriptTypes.PP_ELSE | CCScriptTypes.PP_ENDIF | CCScriptTypes.PP_DEFINE | <<eof>>)
      private fun ScriptItem_recover(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "ScriptItem_recover")) return false
        var result_: Boolean
        val marker_ = enter_section_(builder_, level_, _NOT_)
        result_ = !ScriptItem_recover_0(builder_, level_ + 1)
        exit_section_(builder_, level_, marker_, result_, false, null)
        return result_
      }

      // CCScriptTypes.CLASS | CCScriptTypes.STRUCT | CCScriptTypes.ENUM | CCScriptTypes.INTERFACE_KW | CCScriptTypes.EVENT_KW | CCScriptTypes.DELEGATE_KW | CCScriptTypes.MIXIN_KW | CCScriptTypes.LOCAL_KW | CCScriptTypes.ASSET_KW

      //                                | CCScriptTypes.TYPEDEF_KW | CCScriptTypes.NAMESPACE_KW | CCScriptTypes.UCLASS_KW | CCScriptTypes.USTRUCT_KW | CCScriptTypes.UENUM_KW | CCScriptTypes.UINTERFACE_KW | CCScriptTypes.UFUNCTION_KW | CCScriptTypes.UPROPERTY_KW

      //                                | CCScriptTypes.DEFAULT_KW | CCScriptTypes.IDENTIFIER | CCScriptTypes.CONST | CCScriptTypes.VOID_KW

      //                                | CCScriptTypes.INT_KW | CCScriptTypes.INT8_KW | CCScriptTypes.INT16_KW | CCScriptTypes.INT32_KW | CCScriptTypes.INT64_KW

      //                                | CCScriptTypes.UINT_KW | CCScriptTypes.UINT8_KW | CCScriptTypes.UINT16_KW | CCScriptTypes.UINT32_KW | CCScriptTypes.UINT64_KW

      //                                | CCScriptTypes.FLOAT_KW | CCScriptTypes.DOUBLE_KW | CCScriptTypes.BOOL_KW | CCScriptTypes.AUTO_KW | CCScriptTypes.AUTO

      //                                | CCScriptTypes.PP_IF | CCScriptTypes.PP_ELIF | CCScriptTypes.PP_ELSE | CCScriptTypes.PP_ENDIF | CCScriptTypes.PP_DEFINE | <<eof>>
      private fun ScriptItem_recover_0(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "ScriptItem_recover_0")) return false
        if (builder_.tokenType in setOf(CCScriptTypes.STATIC, CCScriptTypes.EXPLICIT_KW, CCScriptTypes.PUBLIC, CCScriptTypes.AND, CCScriptTypes.MUL, CCScriptTypes.LBRACE, CCScriptTypes.COLONCOLON)) return true
        var result_: Boolean
        val marker_ = enter_section_(builder_)
        result_ = consumeToken(builder_, CCScriptTypes.CLASS)
        if (!result_) result_ = consumeToken(builder_, CCScriptTypes.STRUCT)
        if (!result_) result_ = consumeToken(builder_, CCScriptTypes.ENUM)
        if (!result_) result_ = consumeToken(builder_, CCScriptTypes.INTERFACE_KW)
        if (!result_) result_ = consumeToken(builder_, CCScriptTypes.EVENT_KW)
        if (!result_) result_ = consumeToken(builder_, CCScriptTypes.DELEGATE_KW)
        if (!result_) result_ = consumeToken(builder_, CCScriptTypes.MIXIN_KW)
        if (!result_) result_ = consumeToken(builder_, CCScriptTypes.LOCAL_KW)
        if (!result_) result_ = consumeToken(builder_, CCScriptTypes.ASSET_KW)
        if (!result_) result_ = consumeToken(builder_, CCScriptTypes.TYPEDEF_KW)
        if (!result_) result_ = consumeToken(builder_, CCScriptTypes.NAMESPACE_KW)
        if (!result_) result_ = consumeToken(builder_, CCScriptTypes.UCLASS_KW)
        if (!result_) result_ = consumeToken(builder_, CCScriptTypes.USTRUCT_KW)
        if (!result_) result_ = consumeToken(builder_, CCScriptTypes.UENUM_KW)
        if (!result_) result_ = consumeToken(builder_, CCScriptTypes.UINTERFACE_KW)
        if (!result_) result_ = consumeToken(builder_, CCScriptTypes.UFUNCTION_KW)
        if (!result_) result_ = consumeToken(builder_, CCScriptTypes.UPROPERTY_KW)
        if (!result_) result_ = consumeToken(builder_, CCScriptTypes.DEFAULT_KW)
        if (!result_) result_ = consumeToken(builder_, CCScriptTypes.IDENTIFIER)
        if (!result_) result_ = consumeToken(builder_, CCScriptTypes.CONST)
        if (!result_) result_ = consumeToken(builder_, CCScriptTypes.VOID_KW)
        if (!result_) result_ = consumeToken(builder_, CCScriptTypes.INT_KW)
        if (!result_) result_ = consumeToken(builder_, CCScriptTypes.INT8_KW)
        if (!result_) result_ = consumeToken(builder_, CCScriptTypes.INT16_KW)
        if (!result_) result_ = consumeToken(builder_, CCScriptTypes.INT32_KW)
        if (!result_) result_ = consumeToken(builder_, CCScriptTypes.INT64_KW)
        if (!result_) result_ = consumeToken(builder_, CCScriptTypes.UINT_KW)
        if (!result_) result_ = consumeToken(builder_, CCScriptTypes.UINT8_KW)
        if (!result_) result_ = consumeToken(builder_, CCScriptTypes.UINT16_KW)
        if (!result_) result_ = consumeToken(builder_, CCScriptTypes.UINT32_KW)
        if (!result_) result_ = consumeToken(builder_, CCScriptTypes.UINT64_KW)
        if (!result_) result_ = consumeToken(builder_, CCScriptTypes.FLOAT_KW)
        if (!result_) result_ = consumeToken(builder_, CCScriptTypes.DOUBLE_KW)
        if (!result_) result_ = consumeToken(builder_, CCScriptTypes.BOOL_KW)
        if (!result_) result_ = consumeToken(builder_, CCScriptTypes.AUTO_KW)
        if (!result_) result_ = consumeToken(builder_, CCScriptTypes.AUTO)
        if (!result_) result_ = consumeToken(builder_, CCScriptTypes.PP_IF)
        if (!result_) result_ = consumeToken(builder_, CCScriptTypes.PP_ELIF)
        if (!result_) result_ = consumeToken(builder_, CCScriptTypes.PP_ELSE)
        if (!result_) result_ = consumeToken(builder_, CCScriptTypes.PP_ENDIF)
        if (!result_) result_ = consumeToken(builder_, CCScriptTypes.PP_DEFINE)
        if (!result_) result_ = eof(builder_, level_ + 1)
        exit_section_(builder_, marker_, null, result_)
        return result_
      }

      /* ********************************************************** */
      // AddExpr ((CCScriptTypes.LTLT | CCScriptTypes.GT CCScriptTypes.GT) AddExpr)*
      private fun ShiftExpr(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "ShiftExpr")) return false
        var result_: Boolean
        val marker_ = enter_section_(builder_, level_, _COLLAPSE_, CCScriptTypes.SHIFT_EXPR, "<shift expr>")
        result_ = AddExpr(builder_, level_ + 1)
        result_ = result_ && ShiftExpr_1(builder_, level_ + 1)
        exit_section_(builder_, level_, marker_, result_, false, null)
        return result_
      }

      // ((CCScriptTypes.LTLT | CCScriptTypes.GT CCScriptTypes.GT) AddExpr)*
      private fun ShiftExpr_1(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "ShiftExpr_1")) return false
        while (true) {
          val pos_ = current_position_(builder_)
          if (!ShiftExpr_1_0(builder_, level_ + 1)) break
          if (!empty_element_parsed_guard_(builder_, "ShiftExpr_1", pos_)) break
        }
        return true
      }

      // (CCScriptTypes.LTLT | CCScriptTypes.GT CCScriptTypes.GT) AddExpr
      private fun ShiftExpr_1_0(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "ShiftExpr_1_0")) return false
        var result_: Boolean
        val marker_ = enter_section_(builder_)
        result_ = ShiftExpr_1_0_0(builder_, level_ + 1)
        result_ = result_ && AddExpr(builder_, level_ + 1)
        exit_section_(builder_, marker_, null, result_)
        return result_
      }

      // << | >>> | >> (longest first, with adjacent tokens)
      private fun ShiftExpr_1_0_0(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "ShiftExpr_1_0_0")) return false
        var result_: Boolean
        val marker_ = enter_section_(builder_)
        result_ = consumeToken(builder_, CCScriptTypes.LTLT)
        if (!result_) result_ = repeatedToken(builder_, CCScriptTypes.GT, 3)
        if (!result_) result_ = repeatedToken(builder_, CCScriptTypes.GT, 2)
        exit_section_(builder_, marker_, null, result_)
        return result_
      }

      /* ********************************************************** */
      // CaseStatement | NonCaseStatement
      private fun Statement(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "Statement")) return false
        var result_: Boolean
        val marker_ = enter_section_(builder_, level_, _NONE_, CCScriptTypes.STATEMENT, "<statement>")
        result_ = CaseStatement(builder_, level_ + 1)
        if (!result_) result_ = NonCaseStatement(builder_, level_ + 1)
        exit_section_(builder_, level_, marker_, result_, false, null)
        return result_
      }

      /* ********************************************************** */
      // string_literal string_literal+
      private fun StringConcatExpr(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "StringConcatExpr")) return false
        val textMacro = builder_.tokenText == "TEXT"
        if (!textMacro && builder_.tokenType != CCScriptTypes.STRING_LITERAL) return false
        val marker = builder_.mark()
        if (!StringPart(builder_, level_ + 1)) { marker.rollbackTo(); return false }
        var joined = textMacro
        while (StringPart(builder_, level_ + 1)) joined = true
        if (joined) marker.done(CCScriptTypes.STRING_CONCAT_EXPR) else marker.rollbackTo()
        return joined
      }

      private fun StringPart(builder: PsiBuilder, level: Int): Boolean {
        if (builder.tokenType == CCScriptTypes.STRING_LITERAL) { builder.advanceLexer(); return true }
        if (builder.tokenText != "TEXT" || builder.lookAhead(1) != CCScriptTypes.LPAREN) return false
        val marker = builder.mark()
        builder.advanceLexer(); builder.advanceLexer()
        var literal = false
        while (builder.tokenType == CCScriptTypes.STRING_LITERAL) { literal = true; builder.advanceLexer() }
        if (literal && consumeToken(builder, CCScriptTypes.RPAREN)) { marker.drop(); return true }
        marker.rollbackTo()
        return false
      }

      private fun StringConcatExpr_1(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "StringConcatExpr_1")) return false
        var result_: Boolean
        val marker_ = enter_section_(builder_)
        result_ = string_literal(builder_, level_ + 1)
        while (result_) {
          val pos_ = current_position_(builder_)
          if (!string_literal(builder_, level_ + 1)) break
          if (!empty_element_parsed_guard_(builder_, "StringConcatExpr_1", pos_)) break
        }
        exit_section_(builder_, marker_, null, result_)
        return result_
      }

      /* ********************************************************** */
      // UStructDecl? CCScriptTypes.STRUCT identifier CCScriptTypes.LBRACE StructMember_with_recover* CCScriptTypes.RBRACE CCScriptTypes.SEMICOLON?
      private fun StructDecl(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "StructDecl")) return false
        if (!nextTokenIs(builder_, "<struct decl>", CCScriptTypes.STRUCT, CCScriptTypes.USTRUCT_KW)) return false
        var result_: Boolean
        val marker_ = enter_section_(builder_, level_, _NONE_, CCScriptTypes.STRUCT_DECL, "<struct decl>")
        result_ = StructDecl_0(builder_, level_ + 1)
        result_ = result_ && consumeToken(builder_, CCScriptTypes.STRUCT)
        result_ = result_ && identifier(builder_, level_ + 1)
        if (result_) InheritanceList(builder_, level_ + 1)
        result_ = result_ && consumeToken(builder_, CCScriptTypes.LBRACE)
        result_ = result_ && StructDecl_4(builder_, level_ + 1)
        result_ = result_ && consumeToken(builder_, CCScriptTypes.RBRACE)
        result_ = result_ && StructDecl_6(builder_, level_ + 1)
        exit_section_(builder_, level_, marker_, result_, false, null)
        return result_
      }

      // UStructDecl?
      private fun StructDecl_0(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "StructDecl_0")) return false
        UStructDecl(builder_, level_ + 1)
        return true
      }

      // StructMember_with_recover*
      private fun StructDecl_4(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "StructDecl_4")) return false
        while (true) {
          val pos_ = current_position_(builder_)
          if (!StructMember_with_recover(builder_, level_ + 1)) break
          if (!empty_element_parsed_guard_(builder_, "StructDecl_4", pos_)) break
        }
        return true
      }

      // CCScriptTypes.SEMICOLON?
      private fun StructDecl_6(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "StructDecl_6")) return false
        consumeToken(builder_, CCScriptTypes.SEMICOLON)
        return true
      }

      /* ********************************************************** */
      // IfDefBlock | ConstructorDecl | FunctionDecl | DefaultValueDecl | VariableDecl | Comment
      private fun StructMember(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "StructMember")) return false
        if (AccessLabel(builder_) || UsingDecl(builder_, level_ + 1) || DelegateMacro(builder_, level_ + 1)) return true
        var result_: Boolean
        result_ = IfDefBlock(builder_, level_ + 1)
        if (!result_) result_ = AccessMaskDecl(builder_, level_ + 1)
        if (!result_) result_ = ConstructorDecl(builder_, level_ + 1)
        if (!result_) result_ = FunctionDecl(builder_, level_ + 1)
        if (!result_) result_ = DefaultValueDecl(builder_, level_ + 1)
        if (!result_) result_ = VariableDecl(builder_, level_ + 1)
        if (!result_) result_ = Comment(builder_, level_ + 1)
        return result_
      }

      /* ********************************************************** */
      // !(CCScriptTypes.RBRACE | <<eof>>) StructMember
      private fun StructMember_with_recover(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "StructMember_with_recover")) return false
        var result_: Boolean
        var pinned_: Boolean
        val marker_ = enter_section_(builder_, level_, _NONE_)
        result_ = StructMember_with_recover_0(builder_, level_ + 1)
        pinned_ = result_ // pin = 1
        result_ = result_ && StructMember(builder_, level_ + 1)
        exit_section_(builder_, level_, marker_, result_, pinned_, Parser { b, l -> ClassMember_recover(b, l) })
        return result_ || pinned_
      }

      // !(CCScriptTypes.RBRACE | <<eof>>)
      private fun StructMember_with_recover_0(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "StructMember_with_recover_0")) return false
        var result_: Boolean
        val marker_ = enter_section_(builder_, level_, _NOT_)
        result_ = !StructMember_with_recover_0_0(builder_, level_ + 1)
        exit_section_(builder_, level_, marker_, result_, false, null)
        return result_
      }

      // CCScriptTypes.RBRACE | <<eof>>
      private fun StructMember_with_recover_0_0(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "StructMember_with_recover_0_0")) return false
        var result_: Boolean
        val marker_ = enter_section_(builder_)
        result_ = consumeToken(builder_, CCScriptTypes.RBRACE)
        if (!result_) result_ = eof(builder_, level_ + 1)
        exit_section_(builder_, marker_, null, result_)
        return result_
      }

      /* ********************************************************** */
      // CCScriptTypes.LBRACK Expr CCScriptTypes.RBRACK
      private fun SubscriptSuffix(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "SubscriptSuffix")) return false
        if (!nextTokenIs(builder_, CCScriptTypes.LBRACK)) return false
        var result_: Boolean
        val marker_ = enter_section_(builder_)
        result_ = consumeToken(builder_, CCScriptTypes.LBRACK)
        result_ = result_ && Expr(builder_, level_ + 1)
        result_ = result_ && consumeToken(builder_, CCScriptTypes.RBRACK)
        exit_section_(builder_, marker_, null, result_)
        return result_
      }

      /* ********************************************************** */
      // CCScriptTypes.SWITCH_KW ParenthesizedExpr CompoundStatement
      private fun SwitchStatement(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "SwitchStatement")) return false
        if (!nextTokenIs(builder_, CCScriptTypes.SWITCH_KW)) return false
        var result_: Boolean
        val marker_ = enter_section_(builder_)
        result_ = consumeToken(builder_, CCScriptTypes.SWITCH_KW)
        result_ = result_ && ParenthesizedExpr(builder_, level_ + 1)
        result_ = result_ && CompoundStatement(builder_, level_ + 1)
        exit_section_(builder_, marker_, CCScriptTypes.SWITCH_STATEMENT, result_)
        return result_
      }

      /* ********************************************************** */
      // CCScriptTypes.LT TypeRef (CCScriptTypes.COMMA TypeRef)* CCScriptTypes.GT
      private fun TypeArgument(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "TypeArgument")) return false
        if (!nextTokenIs(builder_, CCScriptTypes.LT)) return false
        var result_: Boolean
        val marker_ = enter_section_(builder_)
        result_ = consumeToken(builder_, CCScriptTypes.LT)
        result_ = result_ && TypeRef(builder_, level_ + 1)
        result_ = result_ && TypeArgument_2(builder_, level_ + 1)
        result_ = result_ && consumeToken(builder_, CCScriptTypes.GT)
        exit_section_(builder_, marker_, CCScriptTypes.TYPE_ARGUMENT, result_)
        return result_
      }

      // (CCScriptTypes.COMMA TypeRef)*
      private fun TypeArgument_2(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "TypeArgument_2")) return false
        while (true) {
          val pos_ = current_position_(builder_)
          if (!TypeArgument_2_0(builder_, level_ + 1)) break
          if (!empty_element_parsed_guard_(builder_, "TypeArgument_2", pos_)) break
        }
        return true
      }

      // CCScriptTypes.COMMA TypeRef
      private fun TypeArgument_2_0(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "TypeArgument_2_0")) return false
        var result_: Boolean
        val marker_ = enter_section_(builder_)
        result_ = consumeToken(builder_, CCScriptTypes.COMMA)
        result_ = result_ && TypeRef(builder_, level_ + 1)
        exit_section_(builder_, marker_, null, result_)
        return result_
      }

      /* ********************************************************** */
      // CCScriptTypes.AND (CCScriptTypes.IN | CCScriptTypes.OUT | CCScriptTypes.INOUT_KW)?
      private fun TypeMod(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "TypeMod")) return false
        if (!nextTokenIs(builder_, CCScriptTypes.AND)) return false
        var result_: Boolean
        val marker_ = enter_section_(builder_)
        result_ = consumeToken(builder_, CCScriptTypes.AND)
        result_ = result_ && TypeMod_1(builder_, level_ + 1)
        exit_section_(builder_, marker_, null, result_)
        return result_
      }

      // (CCScriptTypes.IN | CCScriptTypes.OUT | CCScriptTypes.INOUT_KW)?
      private fun TypeMod_1(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "TypeMod_1")) return false
        TypeMod_1_0(builder_, level_ + 1)
        return true
      }

      // CCScriptTypes.IN | CCScriptTypes.OUT | CCScriptTypes.INOUT_KW
      private fun TypeMod_1_0(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "TypeMod_1_0")) return false
        var result_: Boolean
        result_ = consumeToken(builder_, CCScriptTypes.IN)
        if (!result_) result_ = consumeToken(builder_, CCScriptTypes.OUT)
        if (!result_) result_ = consumeToken(builder_, CCScriptTypes.INOUT_KW)
        return result_
      }

      /* ********************************************************** */
      // CCScriptTypes.CONST?

      //             ScopeRef?

      //             DataType

      //             TypeArgument*

      //             ( CCScriptTypes.LBRACK CCScriptTypes.RBRACK | CCScriptTypes.AT CCScriptTypes.CONST? )*
      private fun TypeRef(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "TypeRef")) return false
        var result_: Boolean
        val marker_ = enter_section_(builder_, level_, _NONE_, CCScriptTypes.TYPE_REF, "<type ref>")
        result_ = TypeRef_0(builder_, level_ + 1)
        result_ = result_ && TypeRef_1(builder_, level_ + 1)
        result_ = result_ && DataType(builder_, level_ + 1)
        result_ = result_ && TypeRef_3(builder_, level_ + 1)
        result_ = result_ && TypeRef_4(builder_, level_ + 1)
        exit_section_(builder_, level_, marker_, result_, false, null)
        return result_
      }

      // CCScriptTypes.CONST?
      private fun TypeRef_0(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "TypeRef_0")) return false
        consumeToken(builder_, CCScriptTypes.CONST)
        return true
      }

      // ScopeRef?
      private fun TypeRef_1(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "TypeRef_1")) return false
        ScopeRef(builder_, level_ + 1)
        return true
      }

      // TypeArgument*
      private fun TypeRef_3(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "TypeRef_3")) return false
        while (true) {
          val pos_ = current_position_(builder_)
          if (!TypeArgument(builder_, level_ + 1)) break
          if (!empty_element_parsed_guard_(builder_, "TypeRef_3", pos_)) break
        }
        return true
      }

      // ( CCScriptTypes.LBRACK CCScriptTypes.RBRACK | CCScriptTypes.AT CCScriptTypes.CONST? )*
      private fun TypeRef_4(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "TypeRef_4")) return false
        while (true) {
          val pos_ = current_position_(builder_)
          if (!TypeRef_4_0(builder_, level_ + 1)) break
          if (!empty_element_parsed_guard_(builder_, "TypeRef_4", pos_)) break
        }
        return true
      }

      // CCScriptTypes.LBRACK CCScriptTypes.RBRACK | CCScriptTypes.AT CCScriptTypes.CONST?
      private fun TypeRef_4_0(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "TypeRef_4_0")) return false
        var result_: Boolean
        val marker_ = enter_section_(builder_)
        result_ = parseTokens(builder_, 0, CCScriptTypes.LBRACK, CCScriptTypes.RBRACK)
        if (!result_) result_ = TypeRef_4_0_1(builder_, level_ + 1)
        exit_section_(builder_, marker_, null, result_)
        return result_
      }

      // CCScriptTypes.AT CCScriptTypes.CONST?
      private fun TypeRef_4_0_1(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "TypeRef_4_0_1")) return false
        var result_: Boolean
        val marker_ = enter_section_(builder_)
        result_ = consumeToken(builder_, CCScriptTypes.AT)
        result_ = result_ && TypeRef_4_0_1_1(builder_, level_ + 1)
        exit_section_(builder_, marker_, null, result_)
        return result_
      }

      // CCScriptTypes.CONST?
      private fun TypeRef_4_0_1_1(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "TypeRef_4_0_1_1")) return false
        consumeToken(builder_, CCScriptTypes.CONST)
        return true
      }

      /* ********************************************************** */
      // CCScriptTypes.TYPEDEF_KW PrimitiveType identifier CCScriptTypes.SEMICOLON
      private fun TypedefDecl(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "TypedefDecl")) return false
        if (!nextTokenIs(builder_, CCScriptTypes.TYPEDEF_KW)) return false
        var result_: Boolean
        val marker_ = enter_section_(builder_)
        result_ = consumeToken(builder_, CCScriptTypes.TYPEDEF_KW)
        result_ = result_ && PrimitiveType(builder_, level_ + 1)
        result_ = result_ && identifier(builder_, level_ + 1)
        result_ = result_ && consumeToken(builder_, CCScriptTypes.SEMICOLON)
        exit_section_(builder_, marker_, CCScriptTypes.TYPEDEF_DECL, result_)
        return result_
      }

      /* ********************************************************** */
      // CCScriptTypes.UCLASS_KW    MetaArgList
      private fun UClassDecl(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "UClassDecl")) return false
        if (!nextTokenIs(builder_, CCScriptTypes.UCLASS_KW)) return false
        var result_: Boolean
        val marker_ = enter_section_(builder_)
        result_ = consumeToken(builder_, CCScriptTypes.UCLASS_KW)
        result_ = result_ && MetaArgList(builder_, level_ + 1)
        exit_section_(builder_, marker_, CCScriptTypes.U_CLASS_DECL, result_)
        return result_
      }

      /* ********************************************************** */
      // CCScriptTypes.UENUM_KW     MetaArgList
      private fun UEnumDecl(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "UEnumDecl")) return false
        if (!nextTokenIs(builder_, CCScriptTypes.UENUM_KW)) return false
        var result_: Boolean
        val marker_ = enter_section_(builder_)
        result_ = consumeToken(builder_, CCScriptTypes.UENUM_KW)
        result_ = result_ && MetaArgList(builder_, level_ + 1)
        exit_section_(builder_, marker_, CCScriptTypes.U_ENUM_DECL, result_)
        return result_
      }

      /* ********************************************************** */
      // CCScriptTypes.UFUNCTION_KW MetaArgList
      private fun UFunctionDecl(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "UFunctionDecl")) return false
        if (!nextTokenIs(builder_, CCScriptTypes.UFUNCTION_KW)) return false
        var result_: Boolean
        val marker_ = enter_section_(builder_)
        result_ = consumeToken(builder_, CCScriptTypes.UFUNCTION_KW)
        result_ = result_ && MetaArgList(builder_, level_ + 1)
        exit_section_(builder_, marker_, CCScriptTypes.U_FUNCTION_DECL, result_)
        return result_
      }

      /* ********************************************************** */
      // CCScriptTypes.UINTERFACE_KW MetaArgList
      private fun UInterfaceDecl(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "UInterfaceDecl")) return false
        if (!nextTokenIs(builder_, CCScriptTypes.UINTERFACE_KW)) return false
        var result_: Boolean
        val marker_ = enter_section_(builder_)
        result_ = consumeToken(builder_, CCScriptTypes.UINTERFACE_KW)
        result_ = result_ && MetaArgList(builder_, level_ + 1)
        exit_section_(builder_, marker_, CCScriptTypes.U_INTERFACE_DECL, result_)
        return result_
      }

      /* ********************************************************** */
      // CCScriptTypes.UPROPERTY_KW MetaArgList
      private fun UPropertyDecl(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "UPropertyDecl")) return false
        if (!nextTokenIs(builder_, CCScriptTypes.UPROPERTY_KW)) return false
        var result_: Boolean
        val marker_ = enter_section_(builder_)
        result_ = consumeToken(builder_, CCScriptTypes.UPROPERTY_KW)
        result_ = result_ && MetaArgList(builder_, level_ + 1)
        exit_section_(builder_, marker_, CCScriptTypes.U_PROPERTY_DECL, result_)
        return result_
      }

      /* ********************************************************** */
      // CCScriptTypes.USTRUCT_KW   MetaArgList
      private fun UStructDecl(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "UStructDecl")) return false
        if (!nextTokenIs(builder_, CCScriptTypes.USTRUCT_KW)) return false
        var result_: Boolean
        val marker_ = enter_section_(builder_)
        result_ = consumeToken(builder_, CCScriptTypes.USTRUCT_KW)
        result_ = result_ && MetaArgList(builder_, level_ + 1)
        exit_section_(builder_, marker_, CCScriptTypes.U_STRUCT_DECL, result_)
        return result_
      }

      /* ********************************************************** */
      // PrefixOp UnaryExpr

      //             | PrefixUpdateExpr

      //             | CastExpr

      //             | PostfixExpr
      private fun UnaryExpr(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "UnaryExpr")) return false
        var result_: Boolean
        val marker_ = enter_section_(builder_, level_, _COLLAPSE_, CCScriptTypes.UNARY_EXPR, "<unary expr>")
        result_ = UnaryExpr_0(builder_, level_ + 1)
        if (!result_) result_ = PrefixUpdateExpr(builder_, level_ + 1)
        if (!result_) result_ = CastExpr(builder_, level_ + 1)
        if (!result_) result_ = PostfixExpr(builder_, level_ + 1)
        exit_section_(builder_, level_, marker_, result_, false, null)
        return result_
      }

      // PrefixOp UnaryExpr
      private fun UnaryExpr_0(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "UnaryExpr_0")) return false
        var result_: Boolean
        val marker_ = enter_section_(builder_)
        result_ = PrefixOp(builder_, level_ + 1)
        result_ = result_ && UnaryExpr(builder_, level_ + 1)
        exit_section_(builder_, marker_, null, result_)
        return result_
      }

      /* ********************************************************** */
      // ScopeRef? identifier
      private fun VariableAccessExpr(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "VariableAccessExpr")) return false
        if (builder_.tokenType in setOf(CCScriptTypes.LOCAL_KW, CCScriptTypes.MIXIN_KW, CCScriptTypes.SUPER))
            builder_.remapCurrentToken(CCScriptTypes.IDENTIFIER)
        if (!nextTokenIs(builder_, "<variable access expr>", CCScriptTypes.COLONCOLON, CCScriptTypes.IDENTIFIER)) return false
        var result_: Boolean
        val marker_ = enter_section_(builder_, level_, _NONE_, CCScriptTypes.VARIABLE_ACCESS_EXPR, "<variable access expr>")
        result_ = VariableAccessExpr_0(builder_, level_ + 1)
        result_ = result_ && FunctionName(builder_, level_ + 1)
        exit_section_(builder_, level_, marker_, result_, false, null)
        return result_
      }

      // ScopeRef?
      private fun VariableAccessExpr_0(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "VariableAccessExpr_0")) return false
        ScopeRef(builder_, level_ + 1)
        return true
      }

      /* ********************************************************** */
      // AccessSpecifier?

      //                  UPropertyDecl?

      //                  AccessSpecifier?

      //                  TypeRef

      //                  TypeMod?

      //                  VariableItem (CCScriptTypes.COMMA VariableItem)*

      //                  (CCScriptTypes.SEMICOLON | InlinePropertyAccessorBlock)
      private fun VariableDecl(builder_: PsiBuilder, level_: Int, allowStatic: Boolean = false): Boolean {
        if (!recursion_guard_(builder_, level_, "VariableDecl")) return false
        var result_: Boolean
        val marker_ = enter_section_(builder_, level_, _NONE_, CCScriptTypes.VARIABLE_DECL, "<variable decl>")
        result_ = VariableDecl_0(builder_, level_ + 1)
        result_ = result_ && VariableDecl_1(builder_, level_ + 1)
        result_ = result_ && VariableDecl_2(builder_, level_ + 1)
        if (result_ && allowStatic && builder_.tokenType == CCScriptTypes.STATIC) builder_.advanceLexer()
        result_ = result_ && TypeRef(builder_, level_ + 1)
        result_ = result_ && VariableDecl_4(builder_, level_ + 1)
        result_ = result_ && VariableItem(builder_, level_ + 1)
        result_ = result_ && VariableDecl_6(builder_, level_ + 1)
        result_ = result_ && VariableDecl_7(builder_, level_ + 1)
        exit_section_(builder_, level_, marker_, result_, false, null)
        return result_
      }

      // CCScriptTypes.SEMICOLON | InlinePropertyAccessorBlock
      private fun VariableDecl_7(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "VariableDecl_7")) return false
        var result_: Boolean
        val marker_ = enter_section_(builder_, level_, _NONE_)
        result_ = consumeToken(builder_, CCScriptTypes.SEMICOLON)
        if (!result_) result_ = InlinePropertyAccessorBlock(builder_, level_ + 1)
        exit_section_(builder_, level_, marker_, result_, false, null)
        return result_
      }

      /* ********************************************************** */
      // '{' (('get' 'const'? CompoundStatement) | ('set' CompoundStatement))+ '}'
      private fun InlinePropertyAccessorBlock(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "InlinePropertyAccessorBlock")) return false
        if (!nextTokenIs(builder_, CCScriptTypes.LBRACE)) return false
        var result_: Boolean
        val marker_ = enter_section_(builder_, level_, _NONE_)
        result_ = consumeToken(builder_, CCScriptTypes.LBRACE)
        var accessorCount = 0
        while (result_ && builder_.tokenType == CCScriptTypes.IDENTIFIER &&
            (builder_.tokenText == "get" || builder_.tokenText == "set")) {
          val isGetter = builder_.tokenText == "get"
          result_ = identifier(builder_, level_ + 1)
          if (result_ && isGetter) consumeToken(builder_, CCScriptTypes.CONST)
          if (result_) result_ = CompoundStatement(builder_, level_ + 1)
          if (result_) accessorCount++
        }
        result_ = result_ && accessorCount > 0
        result_ = result_ && consumeToken(builder_, CCScriptTypes.RBRACE)
        exit_section_(builder_, level_, marker_, result_, false, null)
        return result_
      }

      // AccessSpecifier?
      private fun VariableDecl_0(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "VariableDecl_0")) return false
        AccessSpecifier(builder_, level_ + 1)
        return true
      }

      // UPropertyDecl?
      private fun VariableDecl_1(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "VariableDecl_1")) return false
        UPropertyDecl(builder_, level_ + 1)
        return true
      }

      // AccessSpecifier?
      private fun VariableDecl_2(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "VariableDecl_2")) return false
        AccessSpecifier(builder_, level_ + 1)
        return true
      }

      // TypeMod?
      private fun VariableDecl_4(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "VariableDecl_4")) return false
        TypeMod(builder_, level_ + 1)
        return true
      }

      // (CCScriptTypes.COMMA VariableItem)*
      private fun VariableDecl_6(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "VariableDecl_6")) return false
        while (true) {
          val pos_ = current_position_(builder_)
          if (!VariableDecl_6_0(builder_, level_ + 1)) break
          if (!empty_element_parsed_guard_(builder_, "VariableDecl_6", pos_)) break
        }
        return true
      }

      // CCScriptTypes.COMMA VariableItem
      private fun VariableDecl_6_0(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "VariableDecl_6_0")) return false
        var result_: Boolean
        val marker_ = enter_section_(builder_)
        result_ = consumeToken(builder_, CCScriptTypes.COMMA)
        result_ = result_ && VariableItem(builder_, level_ + 1)
        exit_section_(builder_, marker_, null, result_)
        return result_
      }

      /* ********************************************************** */
      // identifier ( CCScriptTypes.EQ Expr | ArgList )?
      private fun VariableItem(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "VariableItem")) return false
        if (!nextTokenIs(builder_, CCScriptTypes.IDENTIFIER)) return false
        var result_: Boolean
        val marker_ = enter_section_(builder_)
        result_ = identifier(builder_, level_ + 1)
        result_ = result_ && VariableItem_1(builder_, level_ + 1)
        exit_section_(builder_, marker_, null, result_)
        return result_
      }

      // ( CCScriptTypes.EQ AssignmentExpr | ArgList )?
      private fun VariableItem_1(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "VariableItem_1")) return false
        VariableItem_1_0(builder_, level_ + 1)
        return true
      }

      // CCScriptTypes.EQ AssignmentExpr | ArgList
      private fun VariableItem_1_0(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "VariableItem_1_0")) return false
        var result_: Boolean
        val marker_ = enter_section_(builder_)
        result_ = VariableItem_1_0_0(builder_, level_ + 1)
        if (!result_) result_ = ArgList(builder_, level_ + 1)
        exit_section_(builder_, marker_, null, result_)
        return result_
      }

      // CCScriptTypes.EQ AssignmentExpr
      private fun VariableItem_1_0_0(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "VariableItem_1_0_0")) return false
        var result_: Boolean
        val marker_ = enter_section_(builder_)
        result_ = consumeToken(builder_, CCScriptTypes.EQ)
        // A top-level comma separates declarators. Parenthesized comma expressions
        // and commas inside function/constructor arguments still belong to the value.
        result_ = result_ && AssignmentExpr(builder_, level_ + 1)
        exit_section_(builder_, marker_, null, result_)
        return result_
      }

      /* ********************************************************** */
      // CCScriptTypes.WHILE ParenthesizedExpr Statement
      private fun WhileStatement(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "WhileStatement")) return false
        if (!nextTokenIs(builder_, CCScriptTypes.WHILE)) return false
        var result_: Boolean
        val marker_ = enter_section_(builder_)
        result_ = consumeToken(builder_, CCScriptTypes.WHILE)
        result_ = result_ && ParenthesizedExpr(builder_, level_ + 1)
        result_ = result_ && Statement(builder_, level_ + 1)
        exit_section_(builder_, marker_, CCScriptTypes.WHILE_STATEMENT, result_)
        return result_
      }

      /* ********************************************************** */
      // CCScriptTypes.BOOL_LITERAL
      private fun bool_literal(builder_: PsiBuilder, level_: Int): Boolean {
        return consumeToken(builder_, CCScriptTypes.BOOL_LITERAL)
      }

      /* ********************************************************** */
      // CCScriptTypes.FSTRING_TEXT | FStringInterp
      private fun fstring_content(builder_: PsiBuilder, level_: Int): Boolean {
        if (!recursion_guard_(builder_, level_, "fstring_content")) return false
        if (!nextTokenIs(builder_, "", CCScriptTypes.FSTRING_LBRACE, CCScriptTypes.FSTRING_TEXT)) return false
        var result_: Boolean
        result_ = consumeToken(builder_, CCScriptTypes.FSTRING_TEXT)
        if (!result_) result_ = FStringInterp(builder_, level_ + 1)
        return result_
      }

      /* ********************************************************** */
      // CCScriptTypes.IDENTIFIER
      private fun identifier(builder_: PsiBuilder, level_: Int): Boolean {
        if (builder_.tokenType in setOf(CCScriptTypes.LOCAL_KW, CCScriptTypes.MIXIN_KW, CCScriptTypes.SUPER))
            builder_.remapCurrentToken(CCScriptTypes.IDENTIFIER)
        return consumeToken(builder_, CCScriptTypes.IDENTIFIER)
      }

      /* ********************************************************** */
      // CCScriptTypes.NULLPTR_KW
      private fun null_literal(builder_: PsiBuilder, level_: Int): Boolean {
        return consumeToken(builder_, CCScriptTypes.NULLPTR_KW)
      }

      /* ********************************************************** */
      // CCScriptTypes.NUMBER_LITERAL
      private fun number_literal(builder_: PsiBuilder, level_: Int): Boolean {
        return consumeToken(builder_, CCScriptTypes.NUMBER_LITERAL)
      }

      /* ********************************************************** */
      // CCScriptTypes.STRING_LITERAL
      private fun string_literal(builder_: PsiBuilder, level_: Int): Boolean {
        return consumeToken(builder_, CCScriptTypes.STRING_LITERAL)
      }

    }
}
