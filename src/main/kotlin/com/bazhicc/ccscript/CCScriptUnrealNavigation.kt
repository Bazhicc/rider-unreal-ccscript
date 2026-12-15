package com.bazhicc.ccscript

import com.intellij.openapi.application.ApplicationManager
import com.intellij.platform.lsp.api.LspServer
import com.intellij.platform.lsp.api.LspServerState
import com.intellij.psi.PsiElement
import com.intellij.psi.NavigatablePsiElement
import com.intellij.psi.impl.FakePsiElement
import org.eclipse.lsp4j.ImplementationParams
import org.eclipse.lsp4j.TextDocumentPositionParams
import org.eclipse.lsp4j.jsonrpc.services.JsonRequest
import org.eclipse.lsp4j.services.LanguageServer
import java.util.concurrent.CompletableFuture

/** Resolve native ownership without asking UE to open an editor during Ctrl+hover. */
interface CCScriptLanguageServer : LanguageServer {
    @JsonRequest("ccscript/cppSymbol")
    fun cppSymbol(params: TextDocumentPositionParams): CompletableFuture<CCScriptCppSymbol?>
    @JsonRequest("ccscript/navigation")
    fun navigation(params: TextDocumentPositionParams): CompletableFuture<CCScriptNavigationResponse?>
    @JsonRequest("ccscript/nativeReferences")
    fun nativeReferences(params: CCScriptNativeReferencesParams): CompletableFuture<List<CCScriptNativeReference>?>
}

data class CCScriptNavigationResponse(val definitions: List<org.eclipse.lsp4j.Location>, val symbol: CCScriptCppSymbol?)
data class CCScriptNativeReferencesParams(val names: List<String>, val cppName: String)
data class CCScriptNativeReference(val location: org.eclipse.lsp4j.Location, val symbol: CCScriptCppSymbol, val text: String)

data class CCScriptCppSymbol(
    val typeName: String,
    val symbolName: String,
    val cppName: String,
    val kind: String,
    val canNavigateViaUnreal: Boolean,
    val alternatives: List<CCScriptCppSymbol>? = null,
    val sourceOnly: Boolean = false,
    val receiver: CCScriptNativeReceiver? = null,
    val parameterTypes: List<String>? = null,
)

/** Source-derived receiver operations whose return types are supplied by native binding signatures. */
data class CCScriptNativeReceiver(val typeName: String, val steps: List<CCScriptReceiverStep>)
data class CCScriptReceiverStep(val kind: String, val name: String = "")

/** UE owns the binding-to-UFunction mapping and invokes its configured source-code accessor. */
internal class CCScriptUnrealTarget(
    private val source: PsiElement,
    private val symbol: CCScriptCppSymbol,
    private val open: () -> Unit,
) : FakePsiElement(), NavigatablePsiElement {
    override fun getParent(): PsiElement = source
    override fun getName(): String = "${symbol.typeName}::${symbol.symbolName}"
    override fun canNavigate() = source.isValid
    override fun canNavigateToSource() = canNavigate()
    override fun navigate(requestFocus: Boolean) = open()

    companion object {
        fun create(source: PsiElement, symbol: CCScriptCppSymbol, server: LspServer,
                   params: TextDocumentPositionParams): CCScriptUnrealTarget =
            CCScriptUnrealTarget(source, symbol) {
                ApplicationManager.getApplication().executeOnPooledThread {
                    if (!source.project.isDisposed && server.state == LspServerState.Running) {
                        server.sendRequestSync(3000) {
                            it.textDocumentService.implementation(ImplementationParams(params.textDocument, params.position))
                        }
                    }
                }
            }
    }
}
