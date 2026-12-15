// Native Kotlin PSI; preserves the complete grammar and tree layout of the pre-migration parser.
package com.bazhicc.ccscript.psi.impl

import com.intellij.lang.ASTNode
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiElementVisitor
import com.intellij.psi.util.PsiTreeUtil
import com.intellij.extapi.psi.ASTWrapperPsiElement
import com.bazhicc.ccscript.*
import com.bazhicc.ccscript.psi.*

open class CCScriptAddExprImpl(node: ASTNode) : CCScriptExprImpl(node), CCScriptAddExpr {
    override fun accept(visitor: CCScriptVisitor) { visitor.visitAddExpr(this) }
    override fun accept(visitor: PsiElementVisitor) {
        if (visitor is CCScriptVisitor) accept(visitor) else super.accept(visitor)
    }
    override val exprList: List<CCScriptExpr>
        get() = PsiTreeUtil.getChildrenOfTypeAsList(this, CCScriptExpr::class.java)
}

open class CCScriptArgListImpl(node: ASTNode) : ASTWrapperPsiElement(node), CCScriptArgList {
    open fun accept(visitor: CCScriptVisitor) { visitor.visitArgList(this) }
    override fun accept(visitor: PsiElementVisitor) {
        if (visitor is CCScriptVisitor) accept(visitor) else super.accept(visitor)
    }
    override val argumentList: List<CCScriptArgument>
        get() = PsiTreeUtil.getChildrenOfTypeAsList(this, CCScriptArgument::class.java)
}

open class CCScriptArgumentImpl(node: ASTNode) : ASTWrapperPsiElement(node), CCScriptArgument {
    open fun accept(visitor: CCScriptVisitor) { visitor.visitArgument(this) }
    override fun accept(visitor: PsiElementVisitor) {
        if (visitor is CCScriptVisitor) accept(visitor) else super.accept(visitor)
    }
    override val expr: CCScriptExpr
        get() = findNotNullChildByClass(CCScriptExpr::class.java)

    override val identifier: PsiElement?
        get() = findChildByType(CCScriptTypes.IDENTIFIER)
}

open class CCScriptAssetDeclImpl(node: ASTNode) : CCScriptNamedElementImpl(node), CCScriptAssetDecl {
    open fun accept(visitor: CCScriptVisitor) { visitor.visitAssetDecl(this) }
    override fun accept(visitor: PsiElementVisitor) {
        if (visitor is CCScriptVisitor) accept(visitor) else super.accept(visitor)
    }
    override val compoundStatement: CCScriptCompoundStatement
        get() = findNotNullChildByClass(CCScriptCompoundStatement::class.java)

    override val typeRef: CCScriptTypeRef
        get() = findNotNullChildByClass(CCScriptTypeRef::class.java)

    override val identifier: PsiElement
        get() = findNotNullChildByType(CCScriptTypes.IDENTIFIER)
}

open class CCScriptAssignmentExprImpl(node: ASTNode) : CCScriptExprImpl(node), CCScriptAssignmentExpr {
    override fun accept(visitor: CCScriptVisitor) { visitor.visitAssignmentExpr(this) }
    override fun accept(visitor: PsiElementVisitor) {
        if (visitor is CCScriptVisitor) accept(visitor) else super.accept(visitor)
    }
    override val exprList: List<CCScriptExpr>
        get() = PsiTreeUtil.getChildrenOfTypeAsList(this, CCScriptExpr::class.java)
}

open class CCScriptBitwiseAndExprImpl(node: ASTNode) : CCScriptExprImpl(node), CCScriptBitwiseAndExpr {
    override fun accept(visitor: CCScriptVisitor) { visitor.visitBitwiseAndExpr(this) }
    override fun accept(visitor: PsiElementVisitor) {
        if (visitor is CCScriptVisitor) accept(visitor) else super.accept(visitor)
    }
    override val exprList: List<CCScriptExpr>
        get() = PsiTreeUtil.getChildrenOfTypeAsList(this, CCScriptExpr::class.java)
}

open class CCScriptBreakStatementImpl(node: ASTNode) : ASTWrapperPsiElement(node), CCScriptBreakStatement {
    open fun accept(visitor: CCScriptVisitor) { visitor.visitBreakStatement(this) }
    override fun accept(visitor: PsiElementVisitor) {
        if (visitor is CCScriptVisitor) accept(visitor) else super.accept(visitor)
    }
}

open class CCScriptCaseStatementImpl(node: ASTNode) : ASTWrapperPsiElement(node), CCScriptCaseStatement {
    open fun accept(visitor: CCScriptVisitor) { visitor.visitCaseStatement(this) }
    override fun accept(visitor: PsiElementVisitor) {
        if (visitor is CCScriptVisitor) accept(visitor) else super.accept(visitor)
    }
    override val breakStatementList: List<CCScriptBreakStatement>
        get() = PsiTreeUtil.getChildrenOfTypeAsList(this, CCScriptBreakStatement::class.java)

    override val compoundStatementList: List<CCScriptCompoundStatement>
        get() = PsiTreeUtil.getChildrenOfTypeAsList(this, CCScriptCompoundStatement::class.java)

    override val continueStatementList: List<CCScriptContinueStatement>
        get() = PsiTreeUtil.getChildrenOfTypeAsList(this, CCScriptContinueStatement::class.java)

    override val doStatementList: List<CCScriptDoStatement>
        get() = PsiTreeUtil.getChildrenOfTypeAsList(this, CCScriptDoStatement::class.java)

    override val expr: CCScriptExpr?
        get() = findChildByClass(CCScriptExpr::class.java)

    override val expressionStatementList: List<CCScriptExpressionStatement>
        get() = PsiTreeUtil.getChildrenOfTypeAsList(this, CCScriptExpressionStatement::class.java)

    override val forStatementList: List<CCScriptForStatement>
        get() = PsiTreeUtil.getChildrenOfTypeAsList(this, CCScriptForStatement::class.java)

    override val foreachStatementList: List<CCScriptForeachStatement>
        get() = PsiTreeUtil.getChildrenOfTypeAsList(this, CCScriptForeachStatement::class.java)

    override val ifStatementList: List<CCScriptIfStatement>
        get() = PsiTreeUtil.getChildrenOfTypeAsList(this, CCScriptIfStatement::class.java)

    override val returnStatementList: List<CCScriptReturnStatement>
        get() = PsiTreeUtil.getChildrenOfTypeAsList(this, CCScriptReturnStatement::class.java)

    override val switchStatementList: List<CCScriptSwitchStatement>
        get() = PsiTreeUtil.getChildrenOfTypeAsList(this, CCScriptSwitchStatement::class.java)

    override val variableDeclList: List<CCScriptVariableDecl>
        get() = PsiTreeUtil.getChildrenOfTypeAsList(this, CCScriptVariableDecl::class.java)

    override val whileStatementList: List<CCScriptWhileStatement>
        get() = PsiTreeUtil.getChildrenOfTypeAsList(this, CCScriptWhileStatement::class.java)
}

open class CCScriptCastExprImpl(node: ASTNode) : CCScriptExprImpl(node), CCScriptCastExpr {
    override fun accept(visitor: CCScriptVisitor) { visitor.visitCastExpr(this) }
    override fun accept(visitor: PsiElementVisitor) {
        if (visitor is CCScriptVisitor) accept(visitor) else super.accept(visitor)
    }
    override val expr: CCScriptExpr
        get() = findNotNullChildByClass(CCScriptExpr::class.java)

    override val typeRef: CCScriptTypeRef?
        get() = findChildByClass(CCScriptTypeRef::class.java)
}

open class CCScriptClassDeclImpl(node: ASTNode) : CCScriptNamedElementImpl(node), CCScriptClassDecl {
    open fun accept(visitor: CCScriptVisitor) { visitor.visitClassDecl(this) }
    override fun accept(visitor: PsiElementVisitor) {
        if (visitor is CCScriptVisitor) accept(visitor) else super.accept(visitor)
    }
    override val commentList: List<CCScriptComment>
        get() = PsiTreeUtil.getChildrenOfTypeAsList(this, CCScriptComment::class.java)

    override val constructorDeclList: List<CCScriptConstructorDecl>
        get() = PsiTreeUtil.getChildrenOfTypeAsList(this, CCScriptConstructorDecl::class.java)

    override val defaultValueDeclList: List<CCScriptDefaultValueDecl>
        get() = PsiTreeUtil.getChildrenOfTypeAsList(this, CCScriptDefaultValueDecl::class.java)

    override val functionDeclList: List<CCScriptFunctionDecl>
        get() = PsiTreeUtil.getChildrenOfTypeAsList(this, CCScriptFunctionDecl::class.java)

    override val ifDefBlockList: List<CCScriptIfDefBlock>
        get() = PsiTreeUtil.getChildrenOfTypeAsList(this, CCScriptIfDefBlock::class.java)

    override val typeRefList: List<CCScriptTypeRef>
        get() = PsiTreeUtil.getChildrenOfTypeAsList(this, CCScriptTypeRef::class.java)

    override val uClassDecl: CCScriptUClassDecl?
        get() = findChildByClass(CCScriptUClassDecl::class.java)

    override val variableDeclList: List<CCScriptVariableDecl>
        get() = PsiTreeUtil.getChildrenOfTypeAsList(this, CCScriptVariableDecl::class.java)

    override val identifier: PsiElement
        get() = findNotNullChildByType(CCScriptTypes.IDENTIFIER)
}

open class CCScriptCommaExprImpl(node: ASTNode) : CCScriptExprImpl(node), CCScriptCommaExpr {
    override fun accept(visitor: CCScriptVisitor) { visitor.visitCommaExpr(this) }
    override fun accept(visitor: PsiElementVisitor) {
        if (visitor is CCScriptVisitor) accept(visitor) else super.accept(visitor)
    }
    override val exprList: List<CCScriptExpr>
        get() = PsiTreeUtil.getChildrenOfTypeAsList(this, CCScriptExpr::class.java)
}

open class CCScriptCommentImpl(node: ASTNode) : ASTWrapperPsiElement(node), CCScriptComment {
    open fun accept(visitor: CCScriptVisitor) { visitor.visitComment(this) }
    override fun accept(visitor: PsiElementVisitor) {
        if (visitor is CCScriptVisitor) accept(visitor) else super.accept(visitor)
    }
    override val comment: PsiElement
        get() = findNotNullChildByType(CCScriptTypes.COMMENT)
}

open class CCScriptCompoundStatementImpl(node: ASTNode) : ASTWrapperPsiElement(node), CCScriptCompoundStatement {
    open fun accept(visitor: CCScriptVisitor) { visitor.visitCompoundStatement(this) }
    override fun accept(visitor: PsiElementVisitor) {
        if (visitor is CCScriptVisitor) accept(visitor) else super.accept(visitor)
    }
    override val assetDeclList: List<CCScriptAssetDecl>
        get() = PsiTreeUtil.getChildrenOfTypeAsList(this, CCScriptAssetDecl::class.java)

    override val classDeclList: List<CCScriptClassDecl>
        get() = PsiTreeUtil.getChildrenOfTypeAsList(this, CCScriptClassDecl::class.java)

    override val commentList: List<CCScriptComment>
        get() = PsiTreeUtil.getChildrenOfTypeAsList(this, CCScriptComment::class.java)

    override val defaultValueDeclList: List<CCScriptDefaultValueDecl>
        get() = PsiTreeUtil.getChildrenOfTypeAsList(this, CCScriptDefaultValueDecl::class.java)

    override val delegateDeclList: List<CCScriptDelegateDecl>
        get() = PsiTreeUtil.getChildrenOfTypeAsList(this, CCScriptDelegateDecl::class.java)

    override val enumDeclList: List<CCScriptEnumDecl>
        get() = PsiTreeUtil.getChildrenOfTypeAsList(this, CCScriptEnumDecl::class.java)

    override val eventDeclList: List<CCScriptEventDecl>
        get() = PsiTreeUtil.getChildrenOfTypeAsList(this, CCScriptEventDecl::class.java)

    override val functionDeclList: List<CCScriptFunctionDecl>
        get() = PsiTreeUtil.getChildrenOfTypeAsList(this, CCScriptFunctionDecl::class.java)

    override val ifDefBlockList: List<CCScriptIfDefBlock>
        get() = PsiTreeUtil.getChildrenOfTypeAsList(this, CCScriptIfDefBlock::class.java)

    override val interfaceDeclList: List<CCScriptInterfaceDecl>
        get() = PsiTreeUtil.getChildrenOfTypeAsList(this, CCScriptInterfaceDecl::class.java)

    override val mixinDeclList: List<CCScriptMixinDecl>
        get() = PsiTreeUtil.getChildrenOfTypeAsList(this, CCScriptMixinDecl::class.java)

    override val namespaceDeclList: List<CCScriptNamespaceDecl>
        get() = PsiTreeUtil.getChildrenOfTypeAsList(this, CCScriptNamespaceDecl::class.java)

    override val statementList: List<CCScriptStatement>
        get() = PsiTreeUtil.getChildrenOfTypeAsList(this, CCScriptStatement::class.java)

    override val structDeclList: List<CCScriptStructDecl>
        get() = PsiTreeUtil.getChildrenOfTypeAsList(this, CCScriptStructDecl::class.java)

    override val typedefDeclList: List<CCScriptTypedefDecl>
        get() = PsiTreeUtil.getChildrenOfTypeAsList(this, CCScriptTypedefDecl::class.java)

    override val variableDeclList: List<CCScriptVariableDecl>
        get() = PsiTreeUtil.getChildrenOfTypeAsList(this, CCScriptVariableDecl::class.java)
}

open class CCScriptConditionalExprImpl(node: ASTNode) : CCScriptExprImpl(node), CCScriptConditionalExpr {
    override fun accept(visitor: CCScriptVisitor) { visitor.visitConditionalExpr(this) }
    override fun accept(visitor: PsiElementVisitor) {
        if (visitor is CCScriptVisitor) accept(visitor) else super.accept(visitor)
    }
    override val exprList: List<CCScriptExpr>
        get() = PsiTreeUtil.getChildrenOfTypeAsList(this, CCScriptExpr::class.java)
}

open class CCScriptConstructorDeclImpl(node: ASTNode) : CCScriptNamedElementImpl(node), CCScriptConstructorDecl {
    open fun accept(visitor: CCScriptVisitor) { visitor.visitConstructorDecl(this) }
    override fun accept(visitor: PsiElementVisitor) {
        if (visitor is CCScriptVisitor) accept(visitor) else super.accept(visitor)
    }
    override val compoundStatement: CCScriptCompoundStatement?
        get() = findChildByClass(CCScriptCompoundStatement::class.java)

    override val parameterList: CCScriptParameterList
        get() = findNotNullChildByClass(CCScriptParameterList::class.java)

    override val identifier: PsiElement
        get() = findNotNullChildByType(CCScriptTypes.IDENTIFIER)
}

open class CCScriptContinueStatementImpl(node: ASTNode) : ASTWrapperPsiElement(node), CCScriptContinueStatement {
    open fun accept(visitor: CCScriptVisitor) { visitor.visitContinueStatement(this) }
    override fun accept(visitor: PsiElementVisitor) {
        if (visitor is CCScriptVisitor) accept(visitor) else super.accept(visitor)
    }
}

open class CCScriptDefaultValueDeclImpl(node: ASTNode) : ASTWrapperPsiElement(node), CCScriptDefaultValueDecl {
    open fun accept(visitor: CCScriptVisitor) { visitor.visitDefaultValueDecl(this) }
    override fun accept(visitor: PsiElementVisitor) {
        if (visitor is CCScriptVisitor) accept(visitor) else super.accept(visitor)
    }
    override val expr: CCScriptExpr
        get() = findNotNullChildByClass(CCScriptExpr::class.java)
}

open class CCScriptDelegateDeclImpl(node: ASTNode) : CCScriptNamedElementImpl(node), CCScriptDelegateDecl {
    open fun accept(visitor: CCScriptVisitor) { visitor.visitDelegateDecl(this) }
    override fun accept(visitor: PsiElementVisitor) {
        if (visitor is CCScriptVisitor) accept(visitor) else super.accept(visitor)
    }
    override val functionDecl: CCScriptFunctionDecl
        get() = findNotNullChildByClass(CCScriptFunctionDecl::class.java)
}

open class CCScriptDoStatementImpl(node: ASTNode) : ASTWrapperPsiElement(node), CCScriptDoStatement {
    open fun accept(visitor: CCScriptVisitor) { visitor.visitDoStatement(this) }
    override fun accept(visitor: PsiElementVisitor) {
        if (visitor is CCScriptVisitor) accept(visitor) else super.accept(visitor)
    }
    override val parenthesizedExpr: CCScriptParenthesizedExpr
        get() = findNotNullChildByClass(CCScriptParenthesizedExpr::class.java)

    override val statement: CCScriptStatement
        get() = findNotNullChildByClass(CCScriptStatement::class.java)
}

open class CCScriptElseClauseImpl(node: ASTNode) : ASTWrapperPsiElement(node), CCScriptElseClause {
    open fun accept(visitor: CCScriptVisitor) { visitor.visitElseClause(this) }
    override fun accept(visitor: PsiElementVisitor) {
        if (visitor is CCScriptVisitor) accept(visitor) else super.accept(visitor)
    }
    override val statement: CCScriptStatement
        get() = findNotNullChildByClass(CCScriptStatement::class.java)
}

open class CCScriptEnumDeclImpl(node: ASTNode) : CCScriptNamedElementImpl(node), CCScriptEnumDecl {
    open fun accept(visitor: CCScriptVisitor) { visitor.visitEnumDecl(this) }
    override fun accept(visitor: PsiElementVisitor) {
        if (visitor is CCScriptVisitor) accept(visitor) else super.accept(visitor)
    }
    override val enumVariantList: List<CCScriptEnumVariant>
        get() = PsiTreeUtil.getChildrenOfTypeAsList(this, CCScriptEnumVariant::class.java)

    override val uEnumDecl: CCScriptUEnumDecl?
        get() = findChildByClass(CCScriptUEnumDecl::class.java)

    override val identifier: PsiElement?
        get() = findChildByType(CCScriptTypes.IDENTIFIER)
}

open class CCScriptEnumVariantImpl(node: ASTNode) : CCScriptNamedElementImpl(node), CCScriptEnumVariant {
    open fun accept(visitor: CCScriptVisitor) { visitor.visitEnumVariant(this) }
    override fun accept(visitor: PsiElementVisitor) {
        if (visitor is CCScriptVisitor) accept(visitor) else super.accept(visitor)
    }
    override val expr: CCScriptExpr?
        get() = findChildByClass(CCScriptExpr::class.java)

    override val identifier: PsiElement
        get() = findNotNullChildByType(CCScriptTypes.IDENTIFIER)
}

open class CCScriptEqualityExprImpl(node: ASTNode) : CCScriptExprImpl(node), CCScriptEqualityExpr {
    override fun accept(visitor: CCScriptVisitor) { visitor.visitEqualityExpr(this) }
    override fun accept(visitor: PsiElementVisitor) {
        if (visitor is CCScriptVisitor) accept(visitor) else super.accept(visitor)
    }
    override val exprList: List<CCScriptExpr>
        get() = PsiTreeUtil.getChildrenOfTypeAsList(this, CCScriptExpr::class.java)
}

open class CCScriptEventDeclImpl(node: ASTNode) : CCScriptNamedElementImpl(node), CCScriptEventDecl {
    open fun accept(visitor: CCScriptVisitor) { visitor.visitEventDecl(this) }
    override fun accept(visitor: PsiElementVisitor) {
        if (visitor is CCScriptVisitor) accept(visitor) else super.accept(visitor)
    }
    override val functionDecl: CCScriptFunctionDecl
        get() = findNotNullChildByClass(CCScriptFunctionDecl::class.java)
}

open class CCScriptExclusiveOrExprImpl(node: ASTNode) : CCScriptExprImpl(node), CCScriptExclusiveOrExpr {
    override fun accept(visitor: CCScriptVisitor) { visitor.visitExclusiveOrExpr(this) }
    override fun accept(visitor: PsiElementVisitor) {
        if (visitor is CCScriptVisitor) accept(visitor) else super.accept(visitor)
    }
    override val exprList: List<CCScriptExpr>
        get() = PsiTreeUtil.getChildrenOfTypeAsList(this, CCScriptExpr::class.java)
}

open class CCScriptExpressionStatementImpl(node: ASTNode) : ASTWrapperPsiElement(node), CCScriptExpressionStatement {
    open fun accept(visitor: CCScriptVisitor) { visitor.visitExpressionStatement(this) }
    override fun accept(visitor: PsiElementVisitor) {
        if (visitor is CCScriptVisitor) accept(visitor) else super.accept(visitor)
    }
    override val expr: CCScriptExpr
        get() = findNotNullChildByClass(CCScriptExpr::class.java)
}

abstract class CCScriptExprImpl(node: ASTNode) : ASTWrapperPsiElement(node), CCScriptExpr {
    open fun accept(visitor: CCScriptVisitor) { visitor.visitExpr(this) }
    override fun accept(visitor: PsiElementVisitor) {
        if (visitor is CCScriptVisitor) accept(visitor) else super.accept(visitor)
    }
}

open class CCScriptForeachStatementImpl(node: ASTNode) : ASTWrapperPsiElement(node), CCScriptForeachStatement {
    open fun accept(visitor: CCScriptVisitor) { visitor.visitForeachStatement(this) }
    override fun accept(visitor: PsiElementVisitor) {
        if (visitor is CCScriptVisitor) accept(visitor) else super.accept(visitor)
    }
    override val expr: CCScriptExpr
        get() = findNotNullChildByClass(CCScriptExpr::class.java)

    override val statement: CCScriptStatement
        get() = findNotNullChildByClass(CCScriptStatement::class.java)

    override val typeRef: CCScriptTypeRef
        get() = findNotNullChildByClass(CCScriptTypeRef::class.java)

    override val identifier: PsiElement
        get() = findNotNullChildByType(CCScriptTypes.IDENTIFIER)
}

open class CCScriptForStatementImpl(node: ASTNode) : ASTWrapperPsiElement(node), CCScriptForStatement {
    open fun accept(visitor: CCScriptVisitor) { visitor.visitForStatement(this) }
    override fun accept(visitor: PsiElementVisitor) {
        if (visitor is CCScriptVisitor) accept(visitor) else super.accept(visitor)
    }
    override val exprList: List<CCScriptExpr>
        get() = PsiTreeUtil.getChildrenOfTypeAsList(this, CCScriptExpr::class.java)

    override val statement: CCScriptStatement
        get() = findNotNullChildByClass(CCScriptStatement::class.java)

    override val variableDecl: CCScriptVariableDecl?
        get() = findChildByClass(CCScriptVariableDecl::class.java)
}

open class CCScriptFStringExprImpl(node: ASTNode) : CCScriptExprImpl(node), CCScriptFStringExpr {
    override fun accept(visitor: CCScriptVisitor) { visitor.visitFStringExpr(this) }
    override fun accept(visitor: PsiElementVisitor) {
        if (visitor is CCScriptVisitor) accept(visitor) else super.accept(visitor)
    }
    override val fStringInterpList: List<CCScriptFStringInterp>
        get() = PsiTreeUtil.getChildrenOfTypeAsList(this, CCScriptFStringInterp::class.java)

    override val fstringEnd: PsiElement?
        get() = findChildByType(CCScriptTypes.FSTRING_END)

    override val fstringStart: PsiElement
        get() = findNotNullChildByType(CCScriptTypes.FSTRING_START)
}

open class CCScriptFStringFormatSpecImpl(node: ASTNode) : ASTWrapperPsiElement(node), CCScriptFStringFormatSpec {
    open fun accept(visitor: CCScriptVisitor) { visitor.visitFStringFormatSpec(this) }
    override fun accept(visitor: PsiElementVisitor) {
        if (visitor is CCScriptVisitor) accept(visitor) else super.accept(visitor)
    }
    override val fstringColon: PsiElement
        get() = findNotNullChildByType(CCScriptTypes.FSTRING_COLON)

    override val fstringFormatText: PsiElement?
        get() = findChildByType(CCScriptTypes.FSTRING_FORMAT_TEXT)
}

open class CCScriptFStringInterpImpl(node: ASTNode) : ASTWrapperPsiElement(node), CCScriptFStringInterp {
    open fun accept(visitor: CCScriptVisitor) { visitor.visitFStringInterp(this) }
    override fun accept(visitor: PsiElementVisitor) {
        if (visitor is CCScriptVisitor) accept(visitor) else super.accept(visitor)
    }
    override val expr: CCScriptExpr?
        get() = findChildByClass(CCScriptExpr::class.java)

    override val fStringFormatSpec: CCScriptFStringFormatSpec?
        get() = findChildByClass(CCScriptFStringFormatSpec::class.java)

    override val fstringLbrace: PsiElement
        get() = findNotNullChildByType(CCScriptTypes.FSTRING_LBRACE)

    override val fstringRbrace: PsiElement?
        get() = findChildByType(CCScriptTypes.FSTRING_RBRACE)
}

open class CCScriptFunctionDeclImpl(node: ASTNode) : CCScriptNamedElementImpl(node), CCScriptFunctionDecl {
    open fun accept(visitor: CCScriptVisitor) { visitor.visitFunctionDecl(this) }
    override fun accept(visitor: PsiElementVisitor) {
        if (visitor is CCScriptVisitor) accept(visitor) else super.accept(visitor)
    }
    override val compoundStatement: CCScriptCompoundStatement?
        get() = findChildByClass(CCScriptCompoundStatement::class.java)

    override val parameterList: CCScriptParameterList
        get() = findNotNullChildByClass(CCScriptParameterList::class.java)

    override val typeRef: CCScriptTypeRef?
        get() = findChildByClass(CCScriptTypeRef::class.java)

    override val uFunctionDecl: CCScriptUFunctionDecl?
        get() = findChildByClass(CCScriptUFunctionDecl::class.java)

    override val identifier: PsiElement
        get() = findNotNullChildByType(CCScriptTypes.IDENTIFIER)
}

open class CCScriptIfDefBlockImpl(node: ASTNode) : ASTWrapperPsiElement(node), CCScriptIfDefBlock {
    open fun accept(visitor: CCScriptVisitor) { visitor.visitIfDefBlock(this) }
    override fun accept(visitor: PsiElementVisitor) {
        if (visitor is CCScriptVisitor) accept(visitor) else super.accept(visitor)
    }
    override val ifDefBranchList: List<CCScriptIfDefBranch>
        get() = PsiTreeUtil.getChildrenOfTypeAsList(this, CCScriptIfDefBranch::class.java)

    override val ppElse: PsiElement?
        get() = findChildByType(CCScriptTypes.PP_ELSE)

    override val ppEndif: PsiElement?
        get() = findChildByType(CCScriptTypes.PP_ENDIF)

    override val ppIf: PsiElement
        get() = findNotNullChildByType(CCScriptTypes.PP_IF)
}

open class CCScriptIfDefBranchImpl(node: ASTNode) : ASTWrapperPsiElement(node), CCScriptIfDefBranch {
    open fun accept(visitor: CCScriptVisitor) { visitor.visitIfDefBranch(this) }
    override fun accept(visitor: PsiElementVisitor) {
        if (visitor is CCScriptVisitor) accept(visitor) else super.accept(visitor)
    }
    override val assetDeclList: List<CCScriptAssetDecl>
        get() = PsiTreeUtil.getChildrenOfTypeAsList(this, CCScriptAssetDecl::class.java)

    override val classDeclList: List<CCScriptClassDecl>
        get() = PsiTreeUtil.getChildrenOfTypeAsList(this, CCScriptClassDecl::class.java)

    override val commentList: List<CCScriptComment>
        get() = PsiTreeUtil.getChildrenOfTypeAsList(this, CCScriptComment::class.java)

    override val defaultValueDeclList: List<CCScriptDefaultValueDecl>
        get() = PsiTreeUtil.getChildrenOfTypeAsList(this, CCScriptDefaultValueDecl::class.java)

    override val delegateDeclList: List<CCScriptDelegateDecl>
        get() = PsiTreeUtil.getChildrenOfTypeAsList(this, CCScriptDelegateDecl::class.java)

    override val enumDeclList: List<CCScriptEnumDecl>
        get() = PsiTreeUtil.getChildrenOfTypeAsList(this, CCScriptEnumDecl::class.java)

    override val eventDeclList: List<CCScriptEventDecl>
        get() = PsiTreeUtil.getChildrenOfTypeAsList(this, CCScriptEventDecl::class.java)

    override val functionDeclList: List<CCScriptFunctionDecl>
        get() = PsiTreeUtil.getChildrenOfTypeAsList(this, CCScriptFunctionDecl::class.java)

    override val ifDefBlockList: List<CCScriptIfDefBlock>
        get() = PsiTreeUtil.getChildrenOfTypeAsList(this, CCScriptIfDefBlock::class.java)

    override val interfaceDeclList: List<CCScriptInterfaceDecl>
        get() = PsiTreeUtil.getChildrenOfTypeAsList(this, CCScriptInterfaceDecl::class.java)

    override val mixinDeclList: List<CCScriptMixinDecl>
        get() = PsiTreeUtil.getChildrenOfTypeAsList(this, CCScriptMixinDecl::class.java)

    override val namespaceDeclList: List<CCScriptNamespaceDecl>
        get() = PsiTreeUtil.getChildrenOfTypeAsList(this, CCScriptNamespaceDecl::class.java)

    override val statementList: List<CCScriptStatement>
        get() = PsiTreeUtil.getChildrenOfTypeAsList(this, CCScriptStatement::class.java)

    override val structDeclList: List<CCScriptStructDecl>
        get() = PsiTreeUtil.getChildrenOfTypeAsList(this, CCScriptStructDecl::class.java)

    override val typedefDeclList: List<CCScriptTypedefDecl>
        get() = PsiTreeUtil.getChildrenOfTypeAsList(this, CCScriptTypedefDecl::class.java)

    override val variableDeclList: List<CCScriptVariableDecl>
        get() = PsiTreeUtil.getChildrenOfTypeAsList(this, CCScriptVariableDecl::class.java)
}

open class CCScriptIfStatementImpl(node: ASTNode) : ASTWrapperPsiElement(node), CCScriptIfStatement {
    open fun accept(visitor: CCScriptVisitor) { visitor.visitIfStatement(this) }
    override fun accept(visitor: PsiElementVisitor) {
        if (visitor is CCScriptVisitor) accept(visitor) else super.accept(visitor)
    }
    override val elseClause: CCScriptElseClause?
        get() = findChildByClass(CCScriptElseClause::class.java)

    override val parenthesizedExpr: CCScriptParenthesizedExpr
        get() = findNotNullChildByClass(CCScriptParenthesizedExpr::class.java)

    override val statement: CCScriptStatement
        get() = findNotNullChildByClass(CCScriptStatement::class.java)
}

open class CCScriptInclusiveOrExprImpl(node: ASTNode) : CCScriptExprImpl(node), CCScriptInclusiveOrExpr {
    override fun accept(visitor: CCScriptVisitor) { visitor.visitInclusiveOrExpr(this) }
    override fun accept(visitor: PsiElementVisitor) {
        if (visitor is CCScriptVisitor) accept(visitor) else super.accept(visitor)
    }
    override val exprList: List<CCScriptExpr>
        get() = PsiTreeUtil.getChildrenOfTypeAsList(this, CCScriptExpr::class.java)
}

open class CCScriptInitListExprImpl(node: ASTNode) : CCScriptExprImpl(node), CCScriptInitListExpr {
    override fun accept(visitor: CCScriptVisitor) { visitor.visitInitListExpr(this) }
    override fun accept(visitor: PsiElementVisitor) {
        if (visitor is CCScriptVisitor) accept(visitor) else super.accept(visitor)
    }
    override val exprList: List<CCScriptExpr>
        get() = PsiTreeUtil.getChildrenOfTypeAsList(this, CCScriptExpr::class.java)

    override val typeRef: CCScriptTypeRef?
        get() = findChildByClass(CCScriptTypeRef::class.java)
}

open class CCScriptInterfaceDeclImpl(node: ASTNode) : CCScriptNamedElementImpl(node), CCScriptInterfaceDecl {
    open fun accept(visitor: CCScriptVisitor) { visitor.visitInterfaceDecl(this) }
    override fun accept(visitor: PsiElementVisitor) {
        if (visitor is CCScriptVisitor) accept(visitor) else super.accept(visitor)
    }
    override val commentList: List<CCScriptComment>
        get() = PsiTreeUtil.getChildrenOfTypeAsList(this, CCScriptComment::class.java)

    override val constructorDeclList: List<CCScriptConstructorDecl>
        get() = PsiTreeUtil.getChildrenOfTypeAsList(this, CCScriptConstructorDecl::class.java)

    override val defaultValueDeclList: List<CCScriptDefaultValueDecl>
        get() = PsiTreeUtil.getChildrenOfTypeAsList(this, CCScriptDefaultValueDecl::class.java)

    override val functionDeclList: List<CCScriptFunctionDecl>
        get() = PsiTreeUtil.getChildrenOfTypeAsList(this, CCScriptFunctionDecl::class.java)

    override val ifDefBlockList: List<CCScriptIfDefBlock>
        get() = PsiTreeUtil.getChildrenOfTypeAsList(this, CCScriptIfDefBlock::class.java)

    override val typeRefList: List<CCScriptTypeRef>
        get() = PsiTreeUtil.getChildrenOfTypeAsList(this, CCScriptTypeRef::class.java)

    override val uInterfaceDecl: CCScriptUInterfaceDecl?
        get() = findChildByClass(CCScriptUInterfaceDecl::class.java)

    override val variableDeclList: List<CCScriptVariableDecl>
        get() = PsiTreeUtil.getChildrenOfTypeAsList(this, CCScriptVariableDecl::class.java)

    override val identifier: PsiElement
        get() = findNotNullChildByType(CCScriptTypes.IDENTIFIER)
}

open class CCScriptLogicalAndExprImpl(node: ASTNode) : CCScriptExprImpl(node), CCScriptLogicalAndExpr {
    override fun accept(visitor: CCScriptVisitor) { visitor.visitLogicalAndExpr(this) }
    override fun accept(visitor: PsiElementVisitor) {
        if (visitor is CCScriptVisitor) accept(visitor) else super.accept(visitor)
    }
    override val exprList: List<CCScriptExpr>
        get() = PsiTreeUtil.getChildrenOfTypeAsList(this, CCScriptExpr::class.java)
}

open class CCScriptLogicalOrExprImpl(node: ASTNode) : CCScriptExprImpl(node), CCScriptLogicalOrExpr {
    override fun accept(visitor: CCScriptVisitor) { visitor.visitLogicalOrExpr(this) }
    override fun accept(visitor: PsiElementVisitor) {
        if (visitor is CCScriptVisitor) accept(visitor) else super.accept(visitor)
    }
    override val exprList: List<CCScriptExpr>
        get() = PsiTreeUtil.getChildrenOfTypeAsList(this, CCScriptExpr::class.java)
}

open class CCScriptMixinDeclImpl(node: ASTNode) : CCScriptNamedElementImpl(node), CCScriptMixinDecl {
    open fun accept(visitor: CCScriptVisitor) { visitor.visitMixinDecl(this) }
    override fun accept(visitor: PsiElementVisitor) {
        if (visitor is CCScriptVisitor) accept(visitor) else super.accept(visitor)
    }
    override val functionDecl: CCScriptFunctionDecl
        get() = findNotNullChildByClass(CCScriptFunctionDecl::class.java)

    override val uFunctionDecl: CCScriptUFunctionDecl?
        get() = findChildByClass(CCScriptUFunctionDecl::class.java)
}

open class CCScriptMultiplyExprImpl(node: ASTNode) : CCScriptExprImpl(node), CCScriptMultiplyExpr {
    override fun accept(visitor: CCScriptVisitor) { visitor.visitMultiplyExpr(this) }
    override fun accept(visitor: PsiElementVisitor) {
        if (visitor is CCScriptVisitor) accept(visitor) else super.accept(visitor)
    }
    override val exprList: List<CCScriptExpr>
        get() = PsiTreeUtil.getChildrenOfTypeAsList(this, CCScriptExpr::class.java)
}

open class CCScriptNamespaceDeclImpl(node: ASTNode) : CCScriptNamedElementImpl(node), CCScriptNamespaceDecl {
    open fun accept(visitor: CCScriptVisitor) { visitor.visitNamespaceDecl(this) }
    override fun accept(visitor: PsiElementVisitor) {
        if (visitor is CCScriptVisitor) accept(visitor) else super.accept(visitor)
    }
    override val assetDeclList: List<CCScriptAssetDecl>
        get() = PsiTreeUtil.getChildrenOfTypeAsList(this, CCScriptAssetDecl::class.java)

    override val classDeclList: List<CCScriptClassDecl>
        get() = PsiTreeUtil.getChildrenOfTypeAsList(this, CCScriptClassDecl::class.java)

    override val commentList: List<CCScriptComment>
        get() = PsiTreeUtil.getChildrenOfTypeAsList(this, CCScriptComment::class.java)

    override val defaultValueDeclList: List<CCScriptDefaultValueDecl>
        get() = PsiTreeUtil.getChildrenOfTypeAsList(this, CCScriptDefaultValueDecl::class.java)

    override val delegateDeclList: List<CCScriptDelegateDecl>
        get() = PsiTreeUtil.getChildrenOfTypeAsList(this, CCScriptDelegateDecl::class.java)

    override val enumDeclList: List<CCScriptEnumDecl>
        get() = PsiTreeUtil.getChildrenOfTypeAsList(this, CCScriptEnumDecl::class.java)

    override val eventDeclList: List<CCScriptEventDecl>
        get() = PsiTreeUtil.getChildrenOfTypeAsList(this, CCScriptEventDecl::class.java)

    override val functionDeclList: List<CCScriptFunctionDecl>
        get() = PsiTreeUtil.getChildrenOfTypeAsList(this, CCScriptFunctionDecl::class.java)

    override val ifDefBlockList: List<CCScriptIfDefBlock>
        get() = PsiTreeUtil.getChildrenOfTypeAsList(this, CCScriptIfDefBlock::class.java)

    override val interfaceDeclList: List<CCScriptInterfaceDecl>
        get() = PsiTreeUtil.getChildrenOfTypeAsList(this, CCScriptInterfaceDecl::class.java)

    override val mixinDeclList: List<CCScriptMixinDecl>
        get() = PsiTreeUtil.getChildrenOfTypeAsList(this, CCScriptMixinDecl::class.java)

    override val namespaceDeclList: List<CCScriptNamespaceDecl>
        get() = PsiTreeUtil.getChildrenOfTypeAsList(this, CCScriptNamespaceDecl::class.java)

    override val statementList: List<CCScriptStatement>
        get() = PsiTreeUtil.getChildrenOfTypeAsList(this, CCScriptStatement::class.java)

    override val structDeclList: List<CCScriptStructDecl>
        get() = PsiTreeUtil.getChildrenOfTypeAsList(this, CCScriptStructDecl::class.java)

    override val typedefDeclList: List<CCScriptTypedefDecl>
        get() = PsiTreeUtil.getChildrenOfTypeAsList(this, CCScriptTypedefDecl::class.java)

    override val variableDeclList: List<CCScriptVariableDecl>
        get() = PsiTreeUtil.getChildrenOfTypeAsList(this, CCScriptVariableDecl::class.java)
}

open class CCScriptParameterDeclImpl(node: ASTNode) : CCScriptNamedElementImpl(node), CCScriptParameterDecl {
    open fun accept(visitor: CCScriptVisitor) { visitor.visitParameterDecl(this) }
    override fun accept(visitor: PsiElementVisitor) {
        if (visitor is CCScriptVisitor) accept(visitor) else super.accept(visitor)
    }
    override val expr: CCScriptExpr?
        get() = findChildByClass(CCScriptExpr::class.java)

    override val typeRef: CCScriptTypeRef
        get() = findNotNullChildByClass(CCScriptTypeRef::class.java)

    override val identifier: PsiElement?
        get() = findChildByType(CCScriptTypes.IDENTIFIER)
}

open class CCScriptParameterListImpl(node: ASTNode) : ASTWrapperPsiElement(node), CCScriptParameterList {
    open fun accept(visitor: CCScriptVisitor) { visitor.visitParameterList(this) }
    override fun accept(visitor: PsiElementVisitor) {
        if (visitor is CCScriptVisitor) accept(visitor) else super.accept(visitor)
    }
    override val parameterDeclList: List<CCScriptParameterDecl>
        get() = PsiTreeUtil.getChildrenOfTypeAsList(this, CCScriptParameterDecl::class.java)
}

open class CCScriptParenthesizedExprImpl(node: ASTNode) : CCScriptExprImpl(node), CCScriptParenthesizedExpr {
    override fun accept(visitor: CCScriptVisitor) { visitor.visitParenthesizedExpr(this) }
    override fun accept(visitor: PsiElementVisitor) {
        if (visitor is CCScriptVisitor) accept(visitor) else super.accept(visitor)
    }
    override val expr: CCScriptExpr
        get() = findNotNullChildByClass(CCScriptExpr::class.java)
}

open class CCScriptPostfixExprImpl(node: ASTNode) : CCScriptExprImpl(node), CCScriptPostfixExpr {
    override fun accept(visitor: CCScriptVisitor) { visitor.visitPostfixExpr(this) }
    override fun accept(visitor: PsiElementVisitor) {
        if (visitor is CCScriptVisitor) accept(visitor) else super.accept(visitor)
    }
    override val argListList: List<CCScriptArgList>
        get() = PsiTreeUtil.getChildrenOfTypeAsList(this, CCScriptArgList::class.java)

    override val exprList: List<CCScriptExpr>
        get() = PsiTreeUtil.getChildrenOfTypeAsList(this, CCScriptExpr::class.java)

    override val typeArgumentList: List<CCScriptTypeArgument>
        get() = PsiTreeUtil.getChildrenOfTypeAsList(this, CCScriptTypeArgument::class.java)
}

open class CCScriptPPDefineDirectiveImpl(node: ASTNode) : ASTWrapperPsiElement(node), CCScriptPPDefineDirective {
    open fun accept(visitor: CCScriptVisitor) { visitor.visitPPDefineDirective(this) }
    override fun accept(visitor: PsiElementVisitor) {
        if (visitor is CCScriptVisitor) accept(visitor) else super.accept(visitor)
    }
    override val ppDefine: PsiElement
        get() = findNotNullChildByType(CCScriptTypes.PP_DEFINE)
}

open class CCScriptPrimaryExprImpl(node: ASTNode) : CCScriptExprImpl(node), CCScriptPrimaryExpr {
    override fun accept(visitor: CCScriptVisitor) { visitor.visitPrimaryExpr(this) }
    override fun accept(visitor: PsiElementVisitor) {
        if (visitor is CCScriptVisitor) accept(visitor) else super.accept(visitor)
    }
    override val boolLiteral: PsiElement?
        get() = findChildByType(CCScriptTypes.BOOL_LITERAL)

    override val numberLiteral: PsiElement?
        get() = findChildByType(CCScriptTypes.NUMBER_LITERAL)

    override val stringLiteral: PsiElement?
        get() = findChildByType(CCScriptTypes.STRING_LITERAL)
}

open class CCScriptRelationalExprImpl(node: ASTNode) : CCScriptExprImpl(node), CCScriptRelationalExpr {
    override fun accept(visitor: CCScriptVisitor) { visitor.visitRelationalExpr(this) }
    override fun accept(visitor: PsiElementVisitor) {
        if (visitor is CCScriptVisitor) accept(visitor) else super.accept(visitor)
    }
    override val exprList: List<CCScriptExpr>
        get() = PsiTreeUtil.getChildrenOfTypeAsList(this, CCScriptExpr::class.java)
}

open class CCScriptReturnStatementImpl(node: ASTNode) : ASTWrapperPsiElement(node), CCScriptReturnStatement {
    open fun accept(visitor: CCScriptVisitor) { visitor.visitReturnStatement(this) }
    override fun accept(visitor: PsiElementVisitor) {
        if (visitor is CCScriptVisitor) accept(visitor) else super.accept(visitor)
    }
    override val expr: CCScriptExpr?
        get() = findChildByClass(CCScriptExpr::class.java)
}

open class CCScriptScopeRefImpl(node: ASTNode) : ASTWrapperPsiElement(node), CCScriptScopeRef {
    open fun accept(visitor: CCScriptVisitor) { visitor.visitScopeRef(this) }
    override fun accept(visitor: PsiElementVisitor) {
        if (visitor is CCScriptVisitor) accept(visitor) else super.accept(visitor)
    }
    override val typeArgumentList: List<CCScriptTypeArgument>
        get() = PsiTreeUtil.getChildrenOfTypeAsList(this, CCScriptTypeArgument::class.java)
}

open class CCScriptShiftExprImpl(node: ASTNode) : CCScriptExprImpl(node), CCScriptShiftExpr {
    override fun accept(visitor: CCScriptVisitor) { visitor.visitShiftExpr(this) }
    override fun accept(visitor: PsiElementVisitor) {
        if (visitor is CCScriptVisitor) accept(visitor) else super.accept(visitor)
    }
    override val exprList: List<CCScriptExpr>
        get() = PsiTreeUtil.getChildrenOfTypeAsList(this, CCScriptExpr::class.java)
}

open class CCScriptStatementImpl(node: ASTNode) : ASTWrapperPsiElement(node), CCScriptStatement {
    open fun accept(visitor: CCScriptVisitor) { visitor.visitStatement(this) }
    override fun accept(visitor: PsiElementVisitor) {
        if (visitor is CCScriptVisitor) accept(visitor) else super.accept(visitor)
    }
    override val breakStatement: CCScriptBreakStatement?
        get() = findChildByClass(CCScriptBreakStatement::class.java)

    override val caseStatement: CCScriptCaseStatement?
        get() = findChildByClass(CCScriptCaseStatement::class.java)

    override val compoundStatement: CCScriptCompoundStatement?
        get() = findChildByClass(CCScriptCompoundStatement::class.java)

    override val continueStatement: CCScriptContinueStatement?
        get() = findChildByClass(CCScriptContinueStatement::class.java)

    override val doStatement: CCScriptDoStatement?
        get() = findChildByClass(CCScriptDoStatement::class.java)

    override val expressionStatement: CCScriptExpressionStatement?
        get() = findChildByClass(CCScriptExpressionStatement::class.java)

    override val forStatement: CCScriptForStatement?
        get() = findChildByClass(CCScriptForStatement::class.java)

    override val foreachStatement: CCScriptForeachStatement?
        get() = findChildByClass(CCScriptForeachStatement::class.java)

    override val ifStatement: CCScriptIfStatement?
        get() = findChildByClass(CCScriptIfStatement::class.java)

    override val returnStatement: CCScriptReturnStatement?
        get() = findChildByClass(CCScriptReturnStatement::class.java)

    override val switchStatement: CCScriptSwitchStatement?
        get() = findChildByClass(CCScriptSwitchStatement::class.java)

    override val variableDecl: CCScriptVariableDecl?
        get() = findChildByClass(CCScriptVariableDecl::class.java)

    override val whileStatement: CCScriptWhileStatement?
        get() = findChildByClass(CCScriptWhileStatement::class.java)
}

open class CCScriptStringConcatExprImpl(node: ASTNode) : CCScriptExprImpl(node), CCScriptStringConcatExpr {
    override fun accept(visitor: CCScriptVisitor) { visitor.visitStringConcatExpr(this) }
    override fun accept(visitor: PsiElementVisitor) {
        if (visitor is CCScriptVisitor) accept(visitor) else super.accept(visitor)
    }
}

open class CCScriptStructDeclImpl(node: ASTNode) : CCScriptNamedElementImpl(node), CCScriptStructDecl {
    open fun accept(visitor: CCScriptVisitor) { visitor.visitStructDecl(this) }
    override fun accept(visitor: PsiElementVisitor) {
        if (visitor is CCScriptVisitor) accept(visitor) else super.accept(visitor)
    }
    override val commentList: List<CCScriptComment>
        get() = PsiTreeUtil.getChildrenOfTypeAsList(this, CCScriptComment::class.java)

    override val constructorDeclList: List<CCScriptConstructorDecl>
        get() = PsiTreeUtil.getChildrenOfTypeAsList(this, CCScriptConstructorDecl::class.java)

    override val defaultValueDeclList: List<CCScriptDefaultValueDecl>
        get() = PsiTreeUtil.getChildrenOfTypeAsList(this, CCScriptDefaultValueDecl::class.java)

    override val functionDeclList: List<CCScriptFunctionDecl>
        get() = PsiTreeUtil.getChildrenOfTypeAsList(this, CCScriptFunctionDecl::class.java)

    override val ifDefBlockList: List<CCScriptIfDefBlock>
        get() = PsiTreeUtil.getChildrenOfTypeAsList(this, CCScriptIfDefBlock::class.java)

    override val uStructDecl: CCScriptUStructDecl?
        get() = findChildByClass(CCScriptUStructDecl::class.java)

    override val variableDeclList: List<CCScriptVariableDecl>
        get() = PsiTreeUtil.getChildrenOfTypeAsList(this, CCScriptVariableDecl::class.java)

    override val identifier: PsiElement
        get() = findNotNullChildByType(CCScriptTypes.IDENTIFIER)
}

open class CCScriptSwitchStatementImpl(node: ASTNode) : ASTWrapperPsiElement(node), CCScriptSwitchStatement {
    open fun accept(visitor: CCScriptVisitor) { visitor.visitSwitchStatement(this) }
    override fun accept(visitor: PsiElementVisitor) {
        if (visitor is CCScriptVisitor) accept(visitor) else super.accept(visitor)
    }
    override val compoundStatement: CCScriptCompoundStatement
        get() = findNotNullChildByClass(CCScriptCompoundStatement::class.java)

    override val parenthesizedExpr: CCScriptParenthesizedExpr
        get() = findNotNullChildByClass(CCScriptParenthesizedExpr::class.java)
}

open class CCScriptTypeArgumentImpl(node: ASTNode) : ASTWrapperPsiElement(node), CCScriptTypeArgument {
    open fun accept(visitor: CCScriptVisitor) { visitor.visitTypeArgument(this) }
    override fun accept(visitor: PsiElementVisitor) {
        if (visitor is CCScriptVisitor) accept(visitor) else super.accept(visitor)
    }
    override val typeRefList: List<CCScriptTypeRef>
        get() = PsiTreeUtil.getChildrenOfTypeAsList(this, CCScriptTypeRef::class.java)
}

open class CCScriptTypedefDeclImpl(node: ASTNode) : CCScriptNamedElementImpl(node), CCScriptTypedefDecl {
    open fun accept(visitor: CCScriptVisitor) { visitor.visitTypedefDecl(this) }
    override fun accept(visitor: PsiElementVisitor) {
        if (visitor is CCScriptVisitor) accept(visitor) else super.accept(visitor)
    }
    override val identifier: PsiElement
        get() = findNotNullChildByType(CCScriptTypes.IDENTIFIER)
}

open class CCScriptTypeRefImpl(node: ASTNode) : CCScriptTypeRefMixin(node), CCScriptTypeRef {
    open fun accept(visitor: CCScriptVisitor) { visitor.visitTypeRef(this) }
    override fun accept(visitor: PsiElementVisitor) {
        if (visitor is CCScriptVisitor) accept(visitor) else super.accept(visitor)
    }
    override val scopeRef: CCScriptScopeRef?
        get() = findChildByClass(CCScriptScopeRef::class.java)

    override val typeArgumentList: List<CCScriptTypeArgument>
        get() = PsiTreeUtil.getChildrenOfTypeAsList(this, CCScriptTypeArgument::class.java)

    override val identifier: PsiElement?
        get() = findChildByType(CCScriptTypes.IDENTIFIER)
}

open class CCScriptUClassDeclImpl(node: ASTNode) : ASTWrapperPsiElement(node), CCScriptUClassDecl {
    open fun accept(visitor: CCScriptVisitor) { visitor.visitUClassDecl(this) }
    override fun accept(visitor: PsiElementVisitor) {
        if (visitor is CCScriptVisitor) accept(visitor) else super.accept(visitor)
    }
    override val exprList: List<CCScriptExpr>
        get() = PsiTreeUtil.getChildrenOfTypeAsList(this, CCScriptExpr::class.java)
}

open class CCScriptUEnumDeclImpl(node: ASTNode) : ASTWrapperPsiElement(node), CCScriptUEnumDecl {
    open fun accept(visitor: CCScriptVisitor) { visitor.visitUEnumDecl(this) }
    override fun accept(visitor: PsiElementVisitor) {
        if (visitor is CCScriptVisitor) accept(visitor) else super.accept(visitor)
    }
    override val exprList: List<CCScriptExpr>
        get() = PsiTreeUtil.getChildrenOfTypeAsList(this, CCScriptExpr::class.java)
}

open class CCScriptUFunctionDeclImpl(node: ASTNode) : ASTWrapperPsiElement(node), CCScriptUFunctionDecl {
    open fun accept(visitor: CCScriptVisitor) { visitor.visitUFunctionDecl(this) }
    override fun accept(visitor: PsiElementVisitor) {
        if (visitor is CCScriptVisitor) accept(visitor) else super.accept(visitor)
    }
    override val exprList: List<CCScriptExpr>
        get() = PsiTreeUtil.getChildrenOfTypeAsList(this, CCScriptExpr::class.java)
}

open class CCScriptUInterfaceDeclImpl(node: ASTNode) : ASTWrapperPsiElement(node), CCScriptUInterfaceDecl {
    open fun accept(visitor: CCScriptVisitor) { visitor.visitUInterfaceDecl(this) }
    override fun accept(visitor: PsiElementVisitor) {
        if (visitor is CCScriptVisitor) accept(visitor) else super.accept(visitor)
    }
    override val exprList: List<CCScriptExpr>
        get() = PsiTreeUtil.getChildrenOfTypeAsList(this, CCScriptExpr::class.java)
}

open class CCScriptUnaryExprImpl(node: ASTNode) : CCScriptExprImpl(node), CCScriptUnaryExpr {
    override fun accept(visitor: CCScriptVisitor) { visitor.visitUnaryExpr(this) }
    override fun accept(visitor: PsiElementVisitor) {
        if (visitor is CCScriptVisitor) accept(visitor) else super.accept(visitor)
    }
    override val expr: CCScriptExpr?
        get() = findChildByClass(CCScriptExpr::class.java)
}

open class CCScriptUPropertyDeclImpl(node: ASTNode) : ASTWrapperPsiElement(node), CCScriptUPropertyDecl {
    open fun accept(visitor: CCScriptVisitor) { visitor.visitUPropertyDecl(this) }
    override fun accept(visitor: PsiElementVisitor) {
        if (visitor is CCScriptVisitor) accept(visitor) else super.accept(visitor)
    }
    override val exprList: List<CCScriptExpr>
        get() = PsiTreeUtil.getChildrenOfTypeAsList(this, CCScriptExpr::class.java)
}

open class CCScriptUStructDeclImpl(node: ASTNode) : ASTWrapperPsiElement(node), CCScriptUStructDecl {
    open fun accept(visitor: CCScriptVisitor) { visitor.visitUStructDecl(this) }
    override fun accept(visitor: PsiElementVisitor) {
        if (visitor is CCScriptVisitor) accept(visitor) else super.accept(visitor)
    }
    override val exprList: List<CCScriptExpr>
        get() = PsiTreeUtil.getChildrenOfTypeAsList(this, CCScriptExpr::class.java)
}

open class CCScriptVariableAccessExprImpl(node: ASTNode) : CCScriptVariableAccessExprMixin(node), CCScriptVariableAccessExpr {
    open fun accept(visitor: CCScriptVisitor) { visitor.visitVariableAccessExpr(this) }
    override fun accept(visitor: PsiElementVisitor) {
        if (visitor is CCScriptVisitor) accept(visitor) else super.accept(visitor)
    }
    override val scopeRef: CCScriptScopeRef?
        get() = findChildByClass(CCScriptScopeRef::class.java)

    override val identifier: PsiElement
        get() = findNotNullChildByType(CCScriptTypes.IDENTIFIER)
}

open class CCScriptVariableDeclImpl(node: ASTNode) : CCScriptNamedElementImpl(node), CCScriptVariableDecl {
    open fun accept(visitor: CCScriptVisitor) { visitor.visitVariableDecl(this) }
    override fun accept(visitor: PsiElementVisitor) {
        if (visitor is CCScriptVisitor) accept(visitor) else super.accept(visitor)
    }
    override val argListList: List<CCScriptArgList>
        get() = PsiTreeUtil.getChildrenOfTypeAsList(this, CCScriptArgList::class.java)

    override val exprList: List<CCScriptExpr>
        get() = PsiTreeUtil.getChildrenOfTypeAsList(this, CCScriptExpr::class.java)

    override val typeRef: CCScriptTypeRef
        get() = findNotNullChildByClass(CCScriptTypeRef::class.java)

    override val uPropertyDecl: CCScriptUPropertyDecl?
        get() = findChildByClass(CCScriptUPropertyDecl::class.java)
}

open class CCScriptWhileStatementImpl(node: ASTNode) : ASTWrapperPsiElement(node), CCScriptWhileStatement {
    open fun accept(visitor: CCScriptVisitor) { visitor.visitWhileStatement(this) }
    override fun accept(visitor: PsiElementVisitor) {
        if (visitor is CCScriptVisitor) accept(visitor) else super.accept(visitor)
    }
    override val parenthesizedExpr: CCScriptParenthesizedExpr
        get() = findNotNullChildByClass(CCScriptParenthesizedExpr::class.java)

    override val statement: CCScriptStatement
        get() = findNotNullChildByClass(CCScriptStatement::class.java)
}
