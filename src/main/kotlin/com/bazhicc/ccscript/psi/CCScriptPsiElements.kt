// Native Kotlin PSI; preserves the complete grammar and tree layout of the pre-migration parser.
package com.bazhicc.ccscript.psi

import com.intellij.psi.PsiElement
import com.bazhicc.ccscript.CCScriptNamedElement

interface CCScriptAddExpr : CCScriptExpr {
    val exprList: List<CCScriptExpr>
}

interface CCScriptArgList : PsiElement {
    val argumentList: List<CCScriptArgument>
}

interface CCScriptArgument : PsiElement {
    val expr: CCScriptExpr
    val identifier: PsiElement?
}

interface CCScriptAssetDecl : CCScriptNamedElement {
    val compoundStatement: CCScriptCompoundStatement
    val typeRef: CCScriptTypeRef
    val identifier: PsiElement
}

interface CCScriptAssignmentExpr : CCScriptExpr {
    val exprList: List<CCScriptExpr>
}

interface CCScriptBitwiseAndExpr : CCScriptExpr {
    val exprList: List<CCScriptExpr>
}

interface CCScriptBreakStatement : PsiElement {
}

interface CCScriptCaseStatement : PsiElement {
    val breakStatementList: List<CCScriptBreakStatement>
    val compoundStatementList: List<CCScriptCompoundStatement>
    val continueStatementList: List<CCScriptContinueStatement>
    val doStatementList: List<CCScriptDoStatement>
    val expr: CCScriptExpr?
    val expressionStatementList: List<CCScriptExpressionStatement>
    val forStatementList: List<CCScriptForStatement>
    val foreachStatementList: List<CCScriptForeachStatement>
    val ifStatementList: List<CCScriptIfStatement>
    val returnStatementList: List<CCScriptReturnStatement>
    val switchStatementList: List<CCScriptSwitchStatement>
    val variableDeclList: List<CCScriptVariableDecl>
    val whileStatementList: List<CCScriptWhileStatement>
}

interface CCScriptCastExpr : CCScriptExpr {
    val expr: CCScriptExpr
    val typeRef: CCScriptTypeRef?
}

interface CCScriptClassDecl : CCScriptNamedElement {
    val commentList: List<CCScriptComment>
    val constructorDeclList: List<CCScriptConstructorDecl>
    val defaultValueDeclList: List<CCScriptDefaultValueDecl>
    val functionDeclList: List<CCScriptFunctionDecl>
    val ifDefBlockList: List<CCScriptIfDefBlock>
    val typeRefList: List<CCScriptTypeRef>
    val uClassDecl: CCScriptUClassDecl?
    val variableDeclList: List<CCScriptVariableDecl>
    val identifier: PsiElement
}

interface CCScriptCommaExpr : CCScriptExpr {
    val exprList: List<CCScriptExpr>
}

interface CCScriptComment : PsiElement {
    val comment: PsiElement
}

interface CCScriptCompoundStatement : PsiElement {
    val assetDeclList: List<CCScriptAssetDecl>
    val classDeclList: List<CCScriptClassDecl>
    val commentList: List<CCScriptComment>
    val defaultValueDeclList: List<CCScriptDefaultValueDecl>
    val delegateDeclList: List<CCScriptDelegateDecl>
    val enumDeclList: List<CCScriptEnumDecl>
    val eventDeclList: List<CCScriptEventDecl>
    val functionDeclList: List<CCScriptFunctionDecl>
    val ifDefBlockList: List<CCScriptIfDefBlock>
    val interfaceDeclList: List<CCScriptInterfaceDecl>
    val mixinDeclList: List<CCScriptMixinDecl>
    val namespaceDeclList: List<CCScriptNamespaceDecl>
    val statementList: List<CCScriptStatement>
    val structDeclList: List<CCScriptStructDecl>
    val typedefDeclList: List<CCScriptTypedefDecl>
    val variableDeclList: List<CCScriptVariableDecl>
}

interface CCScriptConditionalExpr : CCScriptExpr {
    val exprList: List<CCScriptExpr>
}

interface CCScriptConstructorDecl : CCScriptNamedElement {
    val compoundStatement: CCScriptCompoundStatement?
    val parameterList: CCScriptParameterList
    val identifier: PsiElement
}

interface CCScriptContinueStatement : PsiElement {
}

interface CCScriptDefaultValueDecl : PsiElement {
    val expr: CCScriptExpr
}

interface CCScriptDelegateDecl : CCScriptNamedElement {
    val functionDecl: CCScriptFunctionDecl
}

interface CCScriptDoStatement : PsiElement {
    val parenthesizedExpr: CCScriptParenthesizedExpr
    val statement: CCScriptStatement
}

interface CCScriptElseClause : PsiElement {
    val statement: CCScriptStatement
}

interface CCScriptEnumDecl : CCScriptNamedElement {
    val enumVariantList: List<CCScriptEnumVariant>
    val uEnumDecl: CCScriptUEnumDecl?
    val identifier: PsiElement?
}

interface CCScriptEnumVariant : CCScriptNamedElement {
    val expr: CCScriptExpr?
    val identifier: PsiElement
}

interface CCScriptEqualityExpr : CCScriptExpr {
    val exprList: List<CCScriptExpr>
}

interface CCScriptEventDecl : CCScriptNamedElement {
    val functionDecl: CCScriptFunctionDecl
}

interface CCScriptExclusiveOrExpr : CCScriptExpr {
    val exprList: List<CCScriptExpr>
}

interface CCScriptExpr : PsiElement {
}

interface CCScriptExpressionStatement : PsiElement {
    val expr: CCScriptExpr
}

interface CCScriptForeachStatement : PsiElement {
    val expr: CCScriptExpr
    val statement: CCScriptStatement
    val typeRef: CCScriptTypeRef
    val identifier: PsiElement
}

interface CCScriptForStatement : PsiElement {
    val exprList: List<CCScriptExpr>
    val statement: CCScriptStatement
    val variableDecl: CCScriptVariableDecl?
}

interface CCScriptFStringExpr : CCScriptExpr {
    val fStringInterpList: List<CCScriptFStringInterp>
    val fstringEnd: PsiElement?
    val fstringStart: PsiElement
}

interface CCScriptFStringFormatSpec : PsiElement {
    val fstringColon: PsiElement
    val fstringFormatText: PsiElement?
}

interface CCScriptFStringInterp : PsiElement {
    val expr: CCScriptExpr?
    val fStringFormatSpec: CCScriptFStringFormatSpec?
    val fstringLbrace: PsiElement
    val fstringRbrace: PsiElement?
}

interface CCScriptFunctionDecl : CCScriptNamedElement {
    val compoundStatement: CCScriptCompoundStatement?
    val parameterList: CCScriptParameterList
    val typeRef: CCScriptTypeRef?
    val uFunctionDecl: CCScriptUFunctionDecl?
    val identifier: PsiElement
}

interface CCScriptIfDefBlock : PsiElement {
    val ifDefBranchList: List<CCScriptIfDefBranch>
    val ppElse: PsiElement?
    val ppEndif: PsiElement?
    val ppIf: PsiElement
}

interface CCScriptIfDefBranch : PsiElement {
    val assetDeclList: List<CCScriptAssetDecl>
    val classDeclList: List<CCScriptClassDecl>
    val commentList: List<CCScriptComment>
    val defaultValueDeclList: List<CCScriptDefaultValueDecl>
    val delegateDeclList: List<CCScriptDelegateDecl>
    val enumDeclList: List<CCScriptEnumDecl>
    val eventDeclList: List<CCScriptEventDecl>
    val functionDeclList: List<CCScriptFunctionDecl>
    val ifDefBlockList: List<CCScriptIfDefBlock>
    val interfaceDeclList: List<CCScriptInterfaceDecl>
    val mixinDeclList: List<CCScriptMixinDecl>
    val namespaceDeclList: List<CCScriptNamespaceDecl>
    val statementList: List<CCScriptStatement>
    val structDeclList: List<CCScriptStructDecl>
    val typedefDeclList: List<CCScriptTypedefDecl>
    val variableDeclList: List<CCScriptVariableDecl>
}

interface CCScriptIfStatement : PsiElement {
    val elseClause: CCScriptElseClause?
    val parenthesizedExpr: CCScriptParenthesizedExpr
    val statement: CCScriptStatement
}

interface CCScriptInclusiveOrExpr : CCScriptExpr {
    val exprList: List<CCScriptExpr>
}

interface CCScriptInitListExpr : CCScriptExpr {
    val exprList: List<CCScriptExpr>
    val typeRef: CCScriptTypeRef?
}

interface CCScriptInterfaceDecl : CCScriptNamedElement {
    val commentList: List<CCScriptComment>
    val constructorDeclList: List<CCScriptConstructorDecl>
    val defaultValueDeclList: List<CCScriptDefaultValueDecl>
    val functionDeclList: List<CCScriptFunctionDecl>
    val ifDefBlockList: List<CCScriptIfDefBlock>
    val typeRefList: List<CCScriptTypeRef>
    val uInterfaceDecl: CCScriptUInterfaceDecl?
    val variableDeclList: List<CCScriptVariableDecl>
    val identifier: PsiElement
}

interface CCScriptLogicalAndExpr : CCScriptExpr {
    val exprList: List<CCScriptExpr>
}

interface CCScriptLogicalOrExpr : CCScriptExpr {
    val exprList: List<CCScriptExpr>
}

interface CCScriptMixinDecl : CCScriptNamedElement {
    val functionDecl: CCScriptFunctionDecl
    val uFunctionDecl: CCScriptUFunctionDecl?
}

interface CCScriptMultiplyExpr : CCScriptExpr {
    val exprList: List<CCScriptExpr>
}

interface CCScriptNamespaceDecl : CCScriptNamedElement {
    val assetDeclList: List<CCScriptAssetDecl>
    val classDeclList: List<CCScriptClassDecl>
    val commentList: List<CCScriptComment>
    val defaultValueDeclList: List<CCScriptDefaultValueDecl>
    val delegateDeclList: List<CCScriptDelegateDecl>
    val enumDeclList: List<CCScriptEnumDecl>
    val eventDeclList: List<CCScriptEventDecl>
    val functionDeclList: List<CCScriptFunctionDecl>
    val ifDefBlockList: List<CCScriptIfDefBlock>
    val interfaceDeclList: List<CCScriptInterfaceDecl>
    val mixinDeclList: List<CCScriptMixinDecl>
    val namespaceDeclList: List<CCScriptNamespaceDecl>
    val statementList: List<CCScriptStatement>
    val structDeclList: List<CCScriptStructDecl>
    val typedefDeclList: List<CCScriptTypedefDecl>
    val variableDeclList: List<CCScriptVariableDecl>
}

interface CCScriptParameterDecl : CCScriptNamedElement {
    val expr: CCScriptExpr?
    val typeRef: CCScriptTypeRef
    val identifier: PsiElement?
}

interface CCScriptParameterList : PsiElement {
    val parameterDeclList: List<CCScriptParameterDecl>
}

interface CCScriptParenthesizedExpr : CCScriptExpr {
    val expr: CCScriptExpr
}

interface CCScriptPostfixExpr : CCScriptExpr {
    val argListList: List<CCScriptArgList>
    val exprList: List<CCScriptExpr>
    val typeArgumentList: List<CCScriptTypeArgument>
}

interface CCScriptPPDefineDirective : PsiElement {
    val ppDefine: PsiElement
}

interface CCScriptPrimaryExpr : CCScriptExpr {
    val boolLiteral: PsiElement?
    val numberLiteral: PsiElement?
    val stringLiteral: PsiElement?
}

interface CCScriptRelationalExpr : CCScriptExpr {
    val exprList: List<CCScriptExpr>
}

interface CCScriptReturnStatement : PsiElement {
    val expr: CCScriptExpr?
}

interface CCScriptScopeRef : PsiElement {
    val typeArgumentList: List<CCScriptTypeArgument>
}

interface CCScriptShiftExpr : CCScriptExpr {
    val exprList: List<CCScriptExpr>
}

interface CCScriptStatement : PsiElement {
    val breakStatement: CCScriptBreakStatement?
    val caseStatement: CCScriptCaseStatement?
    val compoundStatement: CCScriptCompoundStatement?
    val continueStatement: CCScriptContinueStatement?
    val doStatement: CCScriptDoStatement?
    val expressionStatement: CCScriptExpressionStatement?
    val forStatement: CCScriptForStatement?
    val foreachStatement: CCScriptForeachStatement?
    val ifStatement: CCScriptIfStatement?
    val returnStatement: CCScriptReturnStatement?
    val switchStatement: CCScriptSwitchStatement?
    val variableDecl: CCScriptVariableDecl?
    val whileStatement: CCScriptWhileStatement?
}

interface CCScriptStringConcatExpr : CCScriptExpr {
}

interface CCScriptStructDecl : CCScriptNamedElement {
    val commentList: List<CCScriptComment>
    val constructorDeclList: List<CCScriptConstructorDecl>
    val defaultValueDeclList: List<CCScriptDefaultValueDecl>
    val functionDeclList: List<CCScriptFunctionDecl>
    val ifDefBlockList: List<CCScriptIfDefBlock>
    val uStructDecl: CCScriptUStructDecl?
    val variableDeclList: List<CCScriptVariableDecl>
    val identifier: PsiElement
}

interface CCScriptSwitchStatement : PsiElement {
    val compoundStatement: CCScriptCompoundStatement
    val parenthesizedExpr: CCScriptParenthesizedExpr
}

interface CCScriptTypeArgument : PsiElement {
    val typeRefList: List<CCScriptTypeRef>
}

interface CCScriptTypedefDecl : CCScriptNamedElement {
    val identifier: PsiElement
}

interface CCScriptTypeRef : PsiElement {
    val scopeRef: CCScriptScopeRef?
    val typeArgumentList: List<CCScriptTypeArgument>
    val identifier: PsiElement?
}

interface CCScriptUClassDecl : PsiElement {
    val exprList: List<CCScriptExpr>
}

interface CCScriptUEnumDecl : PsiElement {
    val exprList: List<CCScriptExpr>
}

interface CCScriptUFunctionDecl : PsiElement {
    val exprList: List<CCScriptExpr>
}

interface CCScriptUInterfaceDecl : PsiElement {
    val exprList: List<CCScriptExpr>
}

interface CCScriptUnaryExpr : CCScriptExpr {
    val expr: CCScriptExpr?
}

interface CCScriptUPropertyDecl : PsiElement {
    val exprList: List<CCScriptExpr>
}

interface CCScriptUStructDecl : PsiElement {
    val exprList: List<CCScriptExpr>
}

interface CCScriptVariableAccessExpr : CCScriptExpr {
    val scopeRef: CCScriptScopeRef?
    val identifier: PsiElement
}

interface CCScriptVariableDecl : CCScriptNamedElement {
    val argListList: List<CCScriptArgList>
    val exprList: List<CCScriptExpr>
    val typeRef: CCScriptTypeRef
    val uPropertyDecl: CCScriptUPropertyDecl?
}

interface CCScriptWhileStatement : PsiElement {
    val parenthesizedExpr: CCScriptParenthesizedExpr
    val statement: CCScriptStatement
}
