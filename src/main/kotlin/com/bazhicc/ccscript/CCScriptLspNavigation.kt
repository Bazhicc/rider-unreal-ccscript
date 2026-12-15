package com.bazhicc.ccscript

import com.intellij.codeInsight.navigation.actions.GotoDeclarationHandler
import com.intellij.openapi.editor.Editor
import com.intellij.openapi.fileEditor.FileDocumentManager
import com.intellij.openapi.progress.ProgressManager
import com.intellij.platform.lsp.api.LspServerManager
import com.intellij.platform.lsp.api.LspServerState
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiManager
import com.intellij.psi.PsiPolyVariantReference
import com.bazhicc.ccscript.psi.*
import org.eclipse.lsp4j.DefinitionParams
import org.eclipse.lsp4j.Position

/** Native references remain available even when Rider has no running language server. */
class CCScriptLspNavigation : GotoDeclarationHandler {
    override fun getGotoDeclarationTargets(sourceElement: PsiElement?, offset: Int, editor: Editor): Array<PsiElement>? {
        val file = sourceElement?.containingFile ?: return null
        if (file.language != CCScriptLanguage.INSTANCE) return null
        // Returning a definition here preempts Rider's declaration-or-usages action.
        if (ccscriptDeclarationAt(sourceElement, offset) != null) return null
        fun fallback(): Array<PsiElement>? {
            val reference = file.findReferenceAt(offset)
            val targets = when (reference) {
                is PsiPolyVariantReference -> reference.multiResolve(false).mapNotNull { it.element }
                null -> emptyList()
                else -> listOfNotNull(reference.resolve())
            }
            return declarationNavigationTargets(targets)
        }
        val virtualFile = file.virtualFile ?: return fallback()
        val servers = LspServerManager.getInstance(file.project)
            .getServersForProvider(CCScriptLspServerSupportProvider::class.java)
            .filter { it.state == LspServerState.Running && it.descriptor.isSupportedFile(virtualFile) }
        if (servers.isEmpty()) return fallback()
        val document = editor.document
        if (offset !in 0 until document.textLength) return null
        val line = document.getLineNumber(offset)
        val position = Position(line, offset - document.getLineStartOffset(line))
        val targets = mutableListOf<PsiElement>()
        var resolvedNativeSymbol = false
        for (server in servers) {
            ProgressManager.checkCanceled()
            if (server.state != LspServerState.Running || !server.descriptor.isSupportedFile(virtualFile)) continue
            val params = DefinitionParams(server.getDocumentIdentifier(virtualFile), position)
            val combined = supportsCCScriptCapability(server.initializeResult?.capabilities?.experimental, "ccscriptNavigation")
            val navigation = if (combined) server.sendRequestSync(3000) { (it as CCScriptLanguageServer).navigation(params) } else null
            val response = if (combined) null else server.sendRequestSync(3000) { it.textDocumentService.definition(params) }
            val locations = if (combined) navigation?.definitions.orEmpty().map { it.uri to it.range.start }
                else if (response == null) emptyList() else if (response.isLeft) response.left.map { it.uri to it.range.start }
                else response.right.map { it.targetUri to it.targetSelectionRange.start }
            for ((uri, start) in locations) {
                ProgressManager.checkCanceled()
                val targetFile = server.descriptor.findFileByUri(uri) ?: continue
                val targetDocument = FileDocumentManager.getInstance().getDocument(targetFile) ?: continue
                if (start.line !in 0 until targetDocument.lineCount || start.character < 0) continue
                val targetOffset = targetDocument.getLineStartOffset(start.line) + start.character
                if (targetOffset > targetDocument.getLineEndOffset(start.line)) continue
                val psi = PsiManager.getInstance(file.project).findFile(targetFile) ?: continue
                psi.findElementAt(targetOffset)?.let(targets::add)
            }
            if (targets.isNotEmpty()) continue
            if (!supportsCppSymbols(server.initializeResult?.capabilities?.experimental)) continue
            // The official definition request only returns .ccs locations. Native UE symbols
            // need their declaring type (including inherited members and binding aliases).
            val symbol = (if (combined) navigation?.symbol else server.sendRequestSync(3000) {
                (it as CCScriptLanguageServer).cppSymbol(params)
            }) ?: continue
            resolvedNativeSymbol = true
            val headers = (listOf(symbol) + symbol.alternatives.orEmpty()).flatMap {
                CCScriptCppNavigation.resolveNativeSymbol(file.project, it)
            }
            if (headers.isNotEmpty()) targets.addAll(headers)
            else if (symbol.canNavigateViaUnreal) {
                targets.add(CCScriptUnrealTarget.create(file, symbol, server, params))
            }
        }
        // The LSP knows the receiver and overload context. A name-only PSI fallback
        // must not preempt it with an unrelated class member from another file.
        if (targets.isEmpty() && !resolvedNativeSymbol) {
            return fallback()
        }
        return declarationNavigationTargets(targets.distinctBy { Triple(it.containingFile.virtualFile, it.textOffset, (it as? CCScriptUnrealTarget)?.name) })
    }
}

/** Only the declaration's name is a declaration; its return type, arguments and body are references. */
internal fun ccscriptDeclarationAt(sourceElement: PsiElement, offset: Int): CCScriptNamedElement? =
    generateSequence(sourceElement) { it.parent }.filterIsInstance<CCScriptNamedElement>().firstOrNull {
        val name = it.nameIdentifier ?: return@firstOrNull false
        offset in name.textRange.startOffset until name.textRange.endOffset ||
            (name == sourceElement && offset == name.textRange.endOffset)
    }

/** Keep single script targets as real PSI; ambiguous function lists need the same detail as native lists. */
internal fun presentNavigationTargets(targets: List<PsiElement>): List<PsiElement> {
    if (targets.size < 2) return targets
    return targets.map { target ->
        if (target.containingFile?.language != CCScriptLanguage.INSTANCE || target is CCScriptCppSourceTarget) return@map target
        val declaration = generateSequence(target) { it.parent }.firstOrNull { it is CCScriptFunctionDecl }
            as? CCScriptFunctionDecl ?: return@map target
        val owner = generateSequence(declaration.parent) { it.parent }.filter {
            it is CCScriptClassDecl || it is CCScriptStructDecl || it is CCScriptInterfaceDecl || it is CCScriptNamespaceDecl
        }.mapNotNull { (it as? CCScriptNamedElement)?.name }.toList().asReversed().joinToString("::")
        val file = target.containingFile
        CCScriptCppSourceTarget(file, declaration.textOffset,
            CCScriptCppDeclarations.signature(file.text, declaration.textOffset, owner, "function"))
    }
}

internal fun supportsCppSymbols(experimental: Any?): Boolean = supportsCCScriptCapability(experimental, "ccscriptCppSymbol")

internal fun supportsCCScriptCapability(experimental: Any?, name: String): Boolean = when (experimental) {
    is com.google.gson.JsonObject -> experimental[name]?.let { it.isJsonPrimitive && it.asString == "true" } == true
    is Map<*, *> -> experimental[name] == true
    else -> false
}
