package com.bazhicc.ccscript

import com.bazhicc.ccscript.psi.*
import com.intellij.lang.annotation.AnnotationSession
import com.intellij.openapi.editor.colors.TextAttributesKey
import com.intellij.openapi.util.Key
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiFile
import com.intellij.psi.PsiRecursiveElementWalkingVisitor
import com.intellij.psi.util.PsiTreeUtil

/** File-local fallback only: highlighting must never trigger project/C++ navigation scans.
 * Build once per annotation pass so every reference does not rescan the file.
 */
internal class CCScriptHighlightingSymbols private constructor(file: PsiFile) {
    private data class Binding(val identifier: PsiElement, val key: TextAttributesKey, val ordered: Boolean)
    private val scopes = HashMap<PsiElement, MutableMap<String, MutableList<Binding>>>()
    private val qualified = HashMap<String, MutableList<Binding>>()

    init {
        file.accept(object : PsiRecursiveElementWalkingVisitor() {
            override fun visitElement(element: PsiElement) {
                when (element) {
                    is CCScriptVariableDecl -> {
                        val key = variableKey(element)
                        for (identifier in variableNames(element)) add(element, identifier, key, key == CCScriptSyntaxHighlighter.LOCAL_VARIABLE_KEY)
                    }
                    is CCScriptParameterDecl -> element.identifier?.let { add(element, it, CCScriptSyntaxHighlighter.PARAMETER_KEY) }
                    is CCScriptForeachStatement -> add(element, element.identifier, CCScriptSyntaxHighlighter.LOCAL_VARIABLE_KEY, true, element)
                    is CCScriptEnumVariant -> add(element, element.identifier, CCScriptSyntaxHighlighter.ENUM_CONSTANT_KEY)
                    is CCScriptAssetDecl -> add(element, element.identifier, CCScriptSyntaxHighlighter.GLOBAL_VARIABLE_KEY)
                    is CCScriptFunctionDecl -> if (element.parent !is CCScriptDelegateDecl && element.parent !is CCScriptEventDecl) {
                        add(element, element.identifier, if (isMemberDeclaration(element))
                            CCScriptCppColors.METHOD else CCScriptCppColors.FUNCTION)
                    }
                    is CCScriptClassDecl, is CCScriptStructDecl, is CCScriptEnumDecl,
                    is CCScriptInterfaceDecl, is CCScriptTypedefDecl,
                    is CCScriptDelegateDecl, is CCScriptEventDecl -> element.nameIdentifier?.let {
                        add(element, it, declarationTypeKey(element))
                    }
                }
                super.visitElement(element)
            }
        })
    }

    private fun add(declaration: PsiElement, identifier: PsiElement, key: TextAttributesKey,
                    ordered: Boolean = false, owner: PsiElement = scopeOf(declaration)) {
        val binding = Binding(identifier, key, ordered)
        scopes.getOrPut(owner) { HashMap() }.getOrPut(identifier.text) { ArrayList() }.add(binding)
        if (owner is PsiFile || owner is CCScriptNamespaceDecl || owner is CCScriptEnumDecl) {
            qualified.getOrPut(qualifiedName(owner, identifier.text)) { ArrayList() }.add(binding)
        }
    }

    fun keyFor(expr: CCScriptVariableAccessExpr): TextAttributesKey? = bindingFor(expr, expr.identifier.text, expr.scopeRef)?.key

    fun memberFieldKey(receiver: CCScriptVariableAccessExpr, precedingMembers: List<String>): TextAttributesKey {
        val declaration = bindingFor(receiver, receiver.identifier.text, receiver.scopeRef)?.identifier?.parent
        fun declaredType(declaration: PsiElement?): CCScriptTypeRef? = when (declaration) {
            is CCScriptVariableDecl -> declaration.typeRef
            is CCScriptParameterDecl -> declaration.typeRef
            is CCScriptFunctionDecl -> declaration.typeRef
            else -> null
        }
        fun typeDeclaration(type: CCScriptTypeRef?): PsiElement? = type?.identifier?.let {
            bindingFor(type, it.text, type.scopeRef)?.identifier?.parent
        }
        var type = declaredType(declaration)
        var owner = if (receiver.identifier.text == "this") generateSequence(receiver.parent) { it.parent }
            .firstOrNull { it is CCScriptClassDecl || it is CCScriptStructDecl } else typeDeclaration(type)
        for (name in precedingMembers) {
            val member = scopes[owner]?.get(name)?.lastOrNull()?.identifier?.parent
            type = declaredType(member)
            owner = typeDeclaration(type)
        }
        val isStruct = owner is CCScriptStructDecl || type?.let { keyFor(it) == CCScriptCppColors.STRUCT } == true
        return if (isStruct) CCScriptCppColors.STRUCT_FIELD else CCScriptCppColors.FIELD
    }

    fun keyFor(type: CCScriptTypeRef): TextAttributesKey? = type.identifier?.let {
        bindingFor(type, it.text, type.scopeRef)?.key?.takeIf { key -> key in setOf(
            CCScriptCppColors.CLASS, CCScriptCppColors.STRUCT, CCScriptCppColors.ENUM, CCScriptCppColors.TYPEDEF) }
    }

    private fun bindingFor(expr: PsiElement, name: String, scopeRef: CCScriptScopeRef?): Binding? {
        val qualifier = scopeRef?.text?.replace(Regex("\\s+"), "")
        if (qualifier != null) {
            val suffix = qualifier.removeSuffix("::").removePrefix("::")
            if (qualifier.startsWith("::")) return qualified[(if (suffix.isEmpty()) "" else "$suffix::") + name]?.singleOrNull()
            // Try the enclosing namespace before the absolute name (relative qualification).
            for (scope in generateSequence(expr.parent) { it.parent }) {
                if (scope is CCScriptNamespaceDecl || scope is PsiFile) {
                    val prefix = qualifiedName(scope, "")
                    qualified["$prefix$suffix::$name"]?.singleOrNull()?.let { return it }
                }
            }
            return null
        }
        for (scope in generateSequence(expr.parent) { it.parent }) {
            val bindings = scopes[scope]?.get(name)
                ?: (if (scope is CCScriptNamespaceDecl) qualified[qualifiedName(scope, name)] else null)
                ?: continue
            // A foreach variable is visible in the body, not in its collection expression.
            if (scope is CCScriptForeachStatement && !PsiTreeUtil.isAncestor(scope.statement, expr, false)) continue
            val binding = bindings.lastOrNull { !it.ordered || it.identifier.textOffset < expr.textOffset }
            if (binding != null) return binding
        }
        return null
    }

    private fun qualifiedName(scope: PsiElement, name: String): String {
        val prefix = generateSequence(scope) { it.parent }
            .filter { it is CCScriptNamespaceDecl || it is CCScriptEnumDecl }
            .mapNotNull { (it as CCScriptNamedElement).name }.toList().asReversed().joinToString("::")
        return if (prefix.isEmpty()) name else "$prefix::$name"
    }

    companion object {
        fun declarationTypeKey(element: PsiElement): TextAttributesKey = when (element) {
            is CCScriptStructDecl -> CCScriptCppColors.STRUCT
            is CCScriptEnumDecl -> CCScriptCppColors.ENUM
            is CCScriptTypedefDecl, is CCScriptDelegateDecl, is CCScriptEventDecl -> CCScriptCppColors.TYPEDEF
            else -> CCScriptCppColors.CLASS
        }

        fun isMemberDeclaration(element: PsiElement) = scopeOf(element).let {
            it is CCScriptClassDecl || it is CCScriptStructDecl || it is CCScriptInterfaceDecl
        }
        private val SESSION_KEY = Key.create<CCScriptHighlightingSymbols>("ccscript.highlighting.symbols")

        fun forSession(session: AnnotationSession): CCScriptHighlightingSymbols =
            session.getUserData(SESSION_KEY) ?: CCScriptHighlightingSymbols(session.file).also {
                session.putUserData(SESSION_KEY, it)
            }

        fun variableNames(decl: CCScriptVariableDecl): List<PsiElement> =
            decl.node.getChildren(null).dropWhile { it.psi !is CCScriptTypeRef }.drop(1)
                .takeWhile { it.elementType != CCScriptTypes.LBRACE } // inline property get/set are not variable names
                .filter { it.elementType == CCScriptTypes.IDENTIFIER }.map { it.psi }

        fun variableKey(decl: CCScriptVariableDecl): TextAttributesKey = when (scopeOf(decl)) {
            is CCScriptStructDecl -> CCScriptCppColors.STRUCT_FIELD
            is CCScriptClassDecl, is CCScriptInterfaceDecl -> CCScriptSyntaxHighlighter.INSTANCE_FIELD_KEY
            is CCScriptNamespaceDecl, is PsiFile -> CCScriptSyntaxHighlighter.GLOBAL_VARIABLE_KEY
            else -> CCScriptSyntaxHighlighter.LOCAL_VARIABLE_KEY
        }

        private fun scopeOf(declaration: PsiElement): PsiElement = generateSequence(declaration.parent) { it.parent }
            .first { it is CCScriptCompoundStatement || it is CCScriptFunctionDecl ||
                it is CCScriptConstructorDecl || it is CCScriptForStatement || it is CCScriptForeachStatement ||
                it is CCScriptClassDecl || it is CCScriptStructDecl || it is CCScriptInterfaceDecl ||
                it is CCScriptNamespaceDecl || it is CCScriptEnumDecl || it is PsiFile }
    }
}
