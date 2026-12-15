package com.bazhicc.ccscript

import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.fileEditor.FileDocumentManager
import com.intellij.openapi.project.Project
import com.intellij.openapi.components.Service
import com.intellij.openapi.components.service
import com.intellij.platform.lsp.api.Lsp4jClient
import com.intellij.platform.lsp.api.LspServerDescriptor
import com.intellij.platform.lsp.api.LspServerNotificationsHandler
import org.eclipse.lsp4j.jsonrpc.services.JsonNotification

/** Bridge the official asset-edit workflow's save notification. */
class CCScriptLanguageClient(
    handler: LspServerNotificationsHandler,
    private val project: Project,
    private val descriptor: LspServerDescriptor,
) : Lsp4jClient(handler) {
    @JsonNotification("ccscript/scriptRoots")
    fun scriptRoots(params: CCScriptRoots) {
        if (!project.isDisposed) project.service<CCScriptUnrealStatusService>().roots = params.roots
    }

    @JsonNotification("ccscript/unrealStatus")
    fun unrealStatus(status: CCScriptUnrealStatus) {
        if (!project.isDisposed) project.service<CCScriptUnrealStatusService>().status = status
    }

    @JsonNotification("ccscript/wantSave")
    fun wantSave(uris: List<String>) {
        ApplicationManager.getApplication().invokeLater {
            if (project.isDisposed) return@invokeLater
            val documents = FileDocumentManager.getInstance()
            for (uri in uris) {
                val file = descriptor.findFileByUri(uri) ?: continue
                if (!descriptor.isSupportedFile(file)) continue
                val document = documents.getCachedDocument(file) ?: continue
                documents.saveDocument(document)
            }
        }
    }
}

data class CCScriptRoots(val roots: List<CCScriptRoot>)
data class CCScriptUnrealStatus(val state: String, val host: String, val port: Int)

@Service(Service.Level.PROJECT)
class CCScriptUnrealStatusService {
    @Volatile var roots: List<CCScriptRoot> = emptyList()
    @Volatile var status: CCScriptUnrealStatus? = null
}
