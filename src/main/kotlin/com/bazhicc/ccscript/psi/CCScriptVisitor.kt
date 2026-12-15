// Native Kotlin PSI; preserves the complete grammar and tree layout of the pre-migration parser.
package com.bazhicc.ccscript.psi

import com.intellij.psi.PsiElement
import com.intellij.psi.PsiElementVisitor
import com.bazhicc.ccscript.CCScriptNamedElement

open class CCScriptVisitor : PsiElementVisitor() {
    open fun visitAddExpr(o: CCScriptAddExpr) { visitExpr(o) }
    open fun visitArgList(o: CCScriptArgList) { visitPsiElement(o) }
    open fun visitArgument(o: CCScriptArgument) { visitPsiElement(o) }
    open fun visitAssetDecl(o: CCScriptAssetDecl) { visitNamedElement(o) }
    open fun visitAssignmentExpr(o: CCScriptAssignmentExpr) { visitExpr(o) }
    open fun visitBitwiseAndExpr(o: CCScriptBitwiseAndExpr) { visitExpr(o) }
    open fun visitBreakStatement(o: CCScriptBreakStatement) { visitPsiElement(o) }
    open fun visitCaseStatement(o: CCScriptCaseStatement) { visitPsiElement(o) }
    open fun visitCastExpr(o: CCScriptCastExpr) { visitExpr(o) }
    open fun visitClassDecl(o: CCScriptClassDecl) { visitNamedElement(o) }
    open fun visitCommaExpr(o: CCScriptCommaExpr) { visitExpr(o) }
    open fun visitComment(o: CCScriptComment) { visitPsiElement(o) }
    open fun visitCompoundStatement(o: CCScriptCompoundStatement) { visitPsiElement(o) }
    open fun visitConditionalExpr(o: CCScriptConditionalExpr) { visitExpr(o) }
    open fun visitConstructorDecl(o: CCScriptConstructorDecl) { visitNamedElement(o) }
    open fun visitContinueStatement(o: CCScriptContinueStatement) { visitPsiElement(o) }
    open fun visitDefaultValueDecl(o: CCScriptDefaultValueDecl) { visitPsiElement(o) }
    open fun visitDelegateDecl(o: CCScriptDelegateDecl) { visitNamedElement(o) }
    open fun visitDoStatement(o: CCScriptDoStatement) { visitPsiElement(o) }
    open fun visitElseClause(o: CCScriptElseClause) { visitPsiElement(o) }
    open fun visitEnumDecl(o: CCScriptEnumDecl) { visitNamedElement(o) }
    open fun visitEnumVariant(o: CCScriptEnumVariant) { visitNamedElement(o) }
    open fun visitEqualityExpr(o: CCScriptEqualityExpr) { visitExpr(o) }
    open fun visitEventDecl(o: CCScriptEventDecl) { visitNamedElement(o) }
    open fun visitExclusiveOrExpr(o: CCScriptExclusiveOrExpr) { visitExpr(o) }
    open fun visitExpr(o: CCScriptExpr) { visitPsiElement(o) }
    open fun visitExpressionStatement(o: CCScriptExpressionStatement) { visitPsiElement(o) }
    open fun visitFStringExpr(o: CCScriptFStringExpr) { visitExpr(o) }
    open fun visitFStringFormatSpec(o: CCScriptFStringFormatSpec) { visitPsiElement(o) }
    open fun visitFStringInterp(o: CCScriptFStringInterp) { visitPsiElement(o) }
    open fun visitForStatement(o: CCScriptForStatement) { visitPsiElement(o) }
    open fun visitForeachStatement(o: CCScriptForeachStatement) { visitPsiElement(o) }
    open fun visitFunctionDecl(o: CCScriptFunctionDecl) { visitNamedElement(o) }
    open fun visitIfDefBlock(o: CCScriptIfDefBlock) { visitPsiElement(o) }
    open fun visitIfDefBranch(o: CCScriptIfDefBranch) { visitPsiElement(o) }
    open fun visitIfStatement(o: CCScriptIfStatement) { visitPsiElement(o) }
    open fun visitInclusiveOrExpr(o: CCScriptInclusiveOrExpr) { visitExpr(o) }
    open fun visitInitListExpr(o: CCScriptInitListExpr) { visitExpr(o) }
    open fun visitInterfaceDecl(o: CCScriptInterfaceDecl) { visitNamedElement(o) }
    open fun visitLogicalAndExpr(o: CCScriptLogicalAndExpr) { visitExpr(o) }
    open fun visitLogicalOrExpr(o: CCScriptLogicalOrExpr) { visitExpr(o) }
    open fun visitMixinDecl(o: CCScriptMixinDecl) { visitNamedElement(o) }
    open fun visitMultiplyExpr(o: CCScriptMultiplyExpr) { visitExpr(o) }
    open fun visitNamespaceDecl(o: CCScriptNamespaceDecl) { visitNamedElement(o) }
    open fun visitPPDefineDirective(o: CCScriptPPDefineDirective) { visitPsiElement(o) }
    open fun visitParameterDecl(o: CCScriptParameterDecl) { visitNamedElement(o) }
    open fun visitParameterList(o: CCScriptParameterList) { visitPsiElement(o) }
    open fun visitParenthesizedExpr(o: CCScriptParenthesizedExpr) { visitExpr(o) }
    open fun visitPostfixExpr(o: CCScriptPostfixExpr) { visitExpr(o) }
    open fun visitPrimaryExpr(o: CCScriptPrimaryExpr) { visitExpr(o) }
    open fun visitRelationalExpr(o: CCScriptRelationalExpr) { visitExpr(o) }
    open fun visitReturnStatement(o: CCScriptReturnStatement) { visitPsiElement(o) }
    open fun visitScopeRef(o: CCScriptScopeRef) { visitPsiElement(o) }
    open fun visitShiftExpr(o: CCScriptShiftExpr) { visitExpr(o) }
    open fun visitStatement(o: CCScriptStatement) { visitPsiElement(o) }
    open fun visitStringConcatExpr(o: CCScriptStringConcatExpr) { visitExpr(o) }
    open fun visitStructDecl(o: CCScriptStructDecl) { visitNamedElement(o) }
    open fun visitSwitchStatement(o: CCScriptSwitchStatement) { visitPsiElement(o) }
    open fun visitTypeArgument(o: CCScriptTypeArgument) { visitPsiElement(o) }
    open fun visitTypeRef(o: CCScriptTypeRef) { visitPsiElement(o) }
    open fun visitTypedefDecl(o: CCScriptTypedefDecl) { visitNamedElement(o) }
    open fun visitUClassDecl(o: CCScriptUClassDecl) { visitPsiElement(o) }
    open fun visitUEnumDecl(o: CCScriptUEnumDecl) { visitPsiElement(o) }
    open fun visitUFunctionDecl(o: CCScriptUFunctionDecl) { visitPsiElement(o) }
    open fun visitUInterfaceDecl(o: CCScriptUInterfaceDecl) { visitPsiElement(o) }
    open fun visitUPropertyDecl(o: CCScriptUPropertyDecl) { visitPsiElement(o) }
    open fun visitUStructDecl(o: CCScriptUStructDecl) { visitPsiElement(o) }
    open fun visitUnaryExpr(o: CCScriptUnaryExpr) { visitExpr(o) }
    open fun visitVariableAccessExpr(o: CCScriptVariableAccessExpr) { visitExpr(o) }
    open fun visitVariableDecl(o: CCScriptVariableDecl) { visitNamedElement(o) }
    open fun visitWhileStatement(o: CCScriptWhileStatement) { visitPsiElement(o) }
    open fun visitNamedElement(o: CCScriptNamedElement) { visitPsiElement(o) }
    open fun visitPsiElement(o: PsiElement) { visitElement(o) }
}
