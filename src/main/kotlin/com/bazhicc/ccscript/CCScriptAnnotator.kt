package com.bazhicc.ccscript

import com.bazhicc.ccscript.psi.CCScriptArgList
import com.bazhicc.ccscript.psi.CCScriptClassDecl
import com.bazhicc.ccscript.psi.CCScriptConstructorDecl
import com.bazhicc.ccscript.psi.CCScriptEnumDecl
import com.bazhicc.ccscript.psi.CCScriptFunctionDecl
import com.bazhicc.ccscript.psi.CCScriptParameterDecl
import com.bazhicc.ccscript.psi.CCScriptPostfixExpr
import com.bazhicc.ccscript.psi.CCScriptScopeRef
import com.bazhicc.ccscript.psi.CCScriptStructDecl
import com.bazhicc.ccscript.psi.CCScriptTypeArgument
import com.bazhicc.ccscript.psi.CCScriptTypeRef
import com.bazhicc.ccscript.psi.CCScriptVariableAccessExpr
import com.bazhicc.ccscript.psi.CCScriptVariableDecl
import com.bazhicc.ccscript.psi.CCScriptEnumVariant
import com.bazhicc.ccscript.psi.CCScriptForeachStatement
import com.bazhicc.ccscript.psi.CCScriptInterfaceDecl
import com.bazhicc.ccscript.psi.CCScriptNamespaceDecl
import com.bazhicc.ccscript.psi.CCScriptUClassDecl
import com.bazhicc.ccscript.psi.CCScriptUFunctionDecl
import com.bazhicc.ccscript.psi.CCScriptUPropertyDecl
import com.bazhicc.ccscript.psi.CCScriptUStructDecl
import com.bazhicc.ccscript.psi.CCScriptUEnumDecl
import com.bazhicc.ccscript.psi.CCScriptUInterfaceDecl
import com.bazhicc.ccscript.psi.CCScriptTypedefDecl
import com.bazhicc.ccscript.psi.CCScriptAssetDecl
import com.bazhicc.ccscript.psi.CCScriptArgument
import com.bazhicc.ccscript.psi.CCScriptDelegateDecl
import com.bazhicc.ccscript.psi.CCScriptEventDecl
import com.intellij.lang.annotation.AnnotationHolder
import com.intellij.lang.annotation.Annotator
import com.intellij.lang.annotation.HighlightSeverity
import com.intellij.openapi.editor.colors.TextAttributesKey
import com.intellij.psi.PsiElement
import com.intellij.psi.TokenType
import com.intellij.psi.PsiRecursiveElementWalkingVisitor
import com.intellij.psi.util.PsiTreeUtil

class CCScriptAnnotator : Annotator {
    override fun annotate(element: PsiElement, holder: AnnotationHolder) {
        // Metadata values have their own syntax; do not recolor their identifiers
        // as ordinary variable accesses on a later annotator visit.
        if (generateSequence(element.parent) { it.parent }.any { isMetadata(it) }) return
        when (element) {
            is CCScriptFunctionDecl       -> annotateFunctionDecl(element, holder)
            is CCScriptConstructorDecl    -> highlight(element.identifier, holder, CCScriptSyntaxHighlighter.MEMBER_FUNCTION_KEY)
            is CCScriptClassDecl          -> annotateNamedDecl(element, holder)
            is CCScriptStructDecl         -> annotateNamedDecl(element, holder)
            is CCScriptEnumDecl           -> annotateNamedDecl(element, holder)
            is CCScriptInterfaceDecl      -> annotateNamedDecl(element, holder)
            is CCScriptTypedefDecl        -> annotateNamedDecl(element, holder)
            is CCScriptAssetDecl          -> highlight(element.identifier, holder, CCScriptSyntaxHighlighter.GLOBAL_VARIABLE_KEY)
            is CCScriptArgument           -> element.identifier?.let { highlight(it, holder, CCScriptSyntaxHighlighter.PARAMETER_KEY) }
            is CCScriptEnumVariant        -> highlight(element.identifier, holder, CCScriptSyntaxHighlighter.ENUM_CONSTANT_KEY)
            is CCScriptForeachStatement   -> highlight(element.identifier, holder, CCScriptSyntaxHighlighter.LOCAL_VARIABLE_KEY)
            is CCScriptNamespaceDecl      -> element.node.getChildren(null)
                .takeWhile { it.elementType != CCScriptTypes.LBRACE }
                .filter { it.elementType == CCScriptTypes.IDENTIFIER }
                .forEach { highlight(it.psi, holder, CCScriptSyntaxHighlighter.NAMESPACE_KEY) }
            is CCScriptUClassDecl, is CCScriptUFunctionDecl, is CCScriptUPropertyDecl,
            is CCScriptUStructDecl, is CCScriptUEnumDecl, is CCScriptUInterfaceDecl -> annotateMetadata(element, holder)
            is CCScriptParameterDecl      -> element.identifier?.let { highlight(it, holder, CCScriptSyntaxHighlighter.PARAMETER_KEY) }
            is CCScriptVariableDecl       -> annotateVariableDecl(element, holder)
            is CCScriptTypeRef            -> annotateTypeRef(element, holder)
            is CCScriptScopeRef           -> annotateScopeRef(element, holder)
            is CCScriptVariableAccessExpr -> annotateVariableAccessExpr(element, holder)
            is CCScriptPostfixExpr        -> annotatePostfixExpr(element, holder)
        }
    }

    private fun isMetadata(element: PsiElement) = element is CCScriptUClassDecl ||
        element is CCScriptUFunctionDecl || element is CCScriptUPropertyDecl ||
        element is CCScriptUStructDecl || element is CCScriptUEnumDecl || element is CCScriptUInterfaceDecl

    private fun highlight(element: PsiElement, holder: AnnotationHolder, key: TextAttributesKey) {
        holder.newSilentAnnotation(HighlightSeverity.INFORMATION)
            .range(element.textRange)
            .textAttributes(key)
            .create()
    }

    private fun annotateFunctionDecl(decl: CCScriptFunctionDecl, holder: AnnotationHolder) {
        val key = if (decl.parent is CCScriptDelegateDecl || decl.parent is CCScriptEventDecl)
            CCScriptCppColors.TYPEDEF
        else if (CCScriptHighlightingSymbols.isMemberDeclaration(decl)) CCScriptSyntaxHighlighter.MEMBER_FUNCTION_KEY
        else CCScriptSyntaxHighlighter.FUNCTION_DECLARATION_KEY
        highlight(decl.identifier, holder, key)
    }

    // ClassDecl / StructDecl: highlight the class/struct name token
    private fun annotateNamedDecl(element: PsiElement, holder: AnnotationHolder) {
        val nameNode = element.node.findChildByType(CCScriptTypes.IDENTIFIER) ?: return
        highlight(nameNode.psi, holder, CCScriptHighlightingSymbols.declarationTypeKey(element))
    }

    private fun annotateVariableDecl(decl: CCScriptVariableDecl, holder: AnnotationHolder) {
        val key = CCScriptHighlightingSymbols.variableKey(decl)
        CCScriptHighlightingSymbols.variableNames(decl).forEach { highlight(it, holder, key) }
        for (child in decl.node.getChildren(null).dropWhile { it.elementType != CCScriptTypes.LBRACE }) {
            if (child.elementType == CCScriptTypes.IDENTIFIER && child.text in setOf("get", "set"))
                highlight(child.psi, holder, CCScriptSyntaxHighlighter.TOKEN_KEYS.getValue(CCScriptTypes.PROPERTY_KW).single())
        }
    }

    private fun annotateMetadata(element: PsiElement, holder: AnnotationHolder) {
        element.accept(object : PsiRecursiveElementWalkingVisitor() {
            override fun visitElement(element: PsiElement) {
                if (element.node.elementType == CCScriptTypes.IDENTIFIER)
                    highlight(element, holder, CCScriptSyntaxHighlighter.METADATA_SPECIFIER_KEY)
                super.visitElement(element)
            }
        })
    }

    private fun annotateTypeRef(typeRef: CCScriptTypeRef, holder: AnnotationHolder) {
        // DataType is a private rule — its content is inlined as flat ASTNode children of TypeRef.
        // Must use node.getChildren() to see leaf tokens; .children only returns composite PSI nodes
        // and would miss the IDENTIFIER leaf entirely.
        // Walk past any leading CONST token and ScopeRef composite, then check the DataType slot.
        for (child in typeRef.node.getChildren(null)) {
            val type = child.elementType
            if (type == CCScriptTypes.CONST || type == TokenType.WHITE_SPACE) continue
            if (child.psi is CCScriptScopeRef) continue
            if (type == CCScriptTypes.IDENTIFIER) {
                val key = CCScriptHighlightingSymbols.forSession(holder.currentAnnotationSession).keyFor(typeRef)
                    ?: typeKeyFor(child.text)
                highlight(child.psi, holder, key)
            }
            // PrimitiveType keyword, '?', 'auto', or TypeArgument — stop either way
            break
        }
    }

    private fun typeKeyFor(name: String): TextAttributesKey =
        if (CCScriptPsiUtil.isUnrealEnumName(name)) CCScriptCppColors.ENUM
        else if (name.length > 1 && name[0] == 'F' && name[1].isUpperCase()) CCScriptCppColors.STRUCT
        else CCScriptSyntaxHighlighter.TYPE_REF_KEY

    private fun annotateScopeRef(scopeRef: CCScriptScopeRef, holder: AnnotationHolder) {
        for (child in scopeRef.node.getChildren(null)) {
            if (child.elementType == CCScriptTypes.IDENTIFIER) {
                val key = if (CCScriptPsiUtil.isUnrealTypeName(child.text)) typeKeyFor(child.text)
                    else CCScriptSyntaxHighlighter.NAMESPACE_KEY
                highlight(child.psi, holder, key)
            }
        }
    }

    private fun annotateVariableAccessExpr(expr: CCScriptVariableAccessExpr, holder: AnnotationHolder) {
        if (expr.identifier.text in setOf("this", "Super", "Cast")) return // lexical keyword color
        val parent = expr.parent
        val resolved = CCScriptHighlightingSymbols.forSession(holder.currentAnnotationSession).keyFor(expr)
        val key = if (resolved != null) resolved
        else if (parent is CCScriptPostfixExpr && CCScriptPsiUtil.isCallPosition(expr)) {
            CCScriptSyntaxHighlighter.FUNCTION_CALL_KEY
        } else {
            val name = expr.identifier.text
            val typeKey = typeKeyFor(name)
            if (CCScriptPsiUtil.isUnrealTypeName(name)) typeKey
            else CCScriptSyntaxHighlighter.LOCAL_VARIABLE_KEY
        }
        highlight(expr.identifier, holder, key)
    }

    // PostfixExpr: annotate DOT+IDENTIFIER pairs as field access or method calls,
    // and COLONCOLON+IDENTIFIER pairs as namespace/scope references.
    private fun annotatePostfixExpr(expr: CCScriptPostfixExpr, holder: AnnotationHolder) {
        val children = expr.node.getChildren(null)
        val precedingMembers = ArrayList<String>()
        var i = 0
        while (i < children.size) {
            val child = children[i]
            when (child.elementType) {
                CCScriptTypes.DOT -> {
                    // Peek at the next non-whitespace sibling: should be IDENTIFIER
                    var j = i + 1
                    while (j < children.size && children[j].elementType == TokenType.WHITE_SPACE) j++
                    if (j >= children.size || children[j].elementType != CCScriptTypes.IDENTIFIER) {
                        i = j
                        continue
                    }
                    val ident = children[j]
                    // Determine if followed by a call suffix (TypeArgument or ArgList)
                    var k = j + 1
                    while (k < children.size && children[k].elementType == TokenType.WHITE_SPACE) k++
                    val afterIdent = if (k < children.size) children[k] else null
                    val isCall = afterIdent?.psi is CCScriptTypeArgument
                              || afterIdent?.psi is CCScriptArgList
                    highlight(
                        ident.psi,
                        holder,
                        if (isCall) CCScriptSyntaxHighlighter.MEMBER_FUNCTION_KEY
                        else PsiTreeUtil.findChildOfType(expr, CCScriptVariableAccessExpr::class.java)?.let {
                            CCScriptHighlightingSymbols.forSession(holder.currentAnnotationSession).memberFieldKey(it, precedingMembers)
                        } ?: CCScriptSyntaxHighlighter.INSTANCE_FIELD_KEY
                    )
                    precedingMembers.add(ident.text)
                    i = j + 1
                    continue
                }
                CCScriptTypes.COLONCOLON -> {
                    // ScopeSuffix: ::IDENTIFIER — highlight as a type/namespace reference
                    var j = i + 1
                    while (j < children.size && children[j].elementType == TokenType.WHITE_SPACE) j++
                    if (j < children.size && children[j].elementType == CCScriptTypes.IDENTIFIER) {
                        highlight(children[j].psi, holder, CCScriptSyntaxHighlighter.TYPE_REF_KEY)
                        i = j + 1
                        continue
                    }
                }
            }
            i++
        }
    }
}
