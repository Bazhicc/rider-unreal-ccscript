package com.bazhicc.ccscript

import com.intellij.execution.ExecutionException
import com.intellij.execution.configurations.*
import java.nio.file.FileSystems
import java.nio.file.Files
import java.nio.file.Path
import java.security.MessageDigest
import com.intellij.openapi.application.PathManager
import com.intellij.openapi.diagnostic.logger
import com.intellij.openapi.project.Project
import com.intellij.openapi.project.ProjectManager
import com.intellij.openapi.components.service
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.notification.NotificationGroupManager
import com.intellij.notification.NotificationType
import com.intellij.platform.lsp.api.LspServerManager
import com.intellij.platform.lsp.api.LspServer
import com.intellij.platform.lsp.api.LspServerState
import com.intellij.platform.lsp.api.lsWidget.LspServerWidgetItem
import com.intellij.platform.lsp.api.LspServerSupportProvider
import com.intellij.platform.lsp.api.ProjectWideLspServerDescriptor
import com.intellij.platform.lsp.api.Lsp4jClient
import com.intellij.platform.lsp.api.LspServerNotificationsHandler
import com.intellij.platform.lsp.api.customization.LspCustomization
import com.intellij.platform.lsp.api.customization.LspSemanticTokensSupport
import com.intellij.platform.lsp.api.customization.LspDocumentSymbolSupport
import com.intellij.platform.lsp.api.customization.LspCommandsSupport
import com.intellij.platform.lsp.api.customization.LspRenameSupport
import com.intellij.platform.lsp.api.customization.LspGoToDefinitionDisabled
import com.intellij.platform.lsp.api.customization.LspFindReferencesDisabled
import com.intellij.psi.PsiFile
import com.intellij.openapi.editor.colors.TextAttributesKey
import org.eclipse.lsp4j.InitializeParams
import org.eclipse.lsp4j.WorkspaceFolder

private val LOG = logger<CCScriptLspServerSupportProvider>()

internal class CCScriptLspServerSupportProvider : LspServerSupportProvider {
    companion object {
        fun ensureStarted(project: Project) = LspServerManager.getInstance(project)
            .ensureServerStarted(CCScriptLspServerSupportProvider::class.java, CCScriptLspServerDescriptor(project))
    }
    private class CCScriptLspServerDescriptor(project: Project) : ProjectWideLspServerDescriptor(project, "CCScript") {
        override val lspCustomization: LspCustomization = CCScriptLspCustomization()

        override val lsp4jServerClass = CCScriptLanguageServer::class.java

        override fun createLsp4jClient(handler: LspServerNotificationsHandler): Lsp4jClient =
            CCScriptLanguageClient(handler, project, this)

        override fun getLanguageId(file: VirtualFile) = "ccscript"

        override fun createInitializeParams(): InitializeParams = super.createInitializeParams().also { params ->
            project.basePath?.let { base ->
                val folder = Path.of(base)
                val roots = if (CCScriptWorkspace.isProject(folder)) listOf(folder) else CCScriptWorkspace.scriptRoots(folder)
                params.workspaceFolders = roots.map { WorkspaceFolder(it.toUri().toString(), it.fileName.toString()) }
                params.rootUri = roots.first().toUri().toString()
                params.rootPath = roots.first().toString()
            }
        }

        override fun createInitializationOptions(): Any {
            val settings = CCScriptSettings.getInstance()
            return mapOf("watchScripts" to true, "unrealCCScript" to mapOf(
                "unrealConnectionHost" to settings.debugHost,
                "unrealConnectionPort" to settings.debugPort,
            ))
        }

        override fun isSupportedFile(file: VirtualFile) =
            file.extension == CCScriptFileType.EXTENSION

        override fun createCommandLine(): GeneralCommandLine {
            project.service<CCScriptUnrealStatusService>().apply {
                status = null
                roots = emptyList()
            }
            val settings = CCScriptSettings.getInstance()

            if (settings.lspPathKind == LspPathKind.CommandLine) {
                val cmd = settings.customCommandLine
                if (cmd.isBlank()) {
                    val msg = "CCScript LSP: custom command line is empty — cannot start server"
                    LOG.warn(msg)
                    notifyError("Language server not configured", msg)
                    throw ExecutionException(msg)
                }
                val tokens = ParametersList.parse(cmd)
                LOG.info("CCScript LSP starting (CommandLine mode): $cmd")
                return GeneralCommandLine(tokens.toList())
            }

            val node = CCScriptWorkspace.nodeExecutable(settings.nodePath)
            val lsp = when (settings.lspPathKind) {
                LspPathKind.Bundled -> {
                    val path = extractBundledLspServer()
                    if (path == null) {
                        val msg = "CCScript LSP: bundled server.js not found in plugin resources — server cannot start"
                        LOG.error(msg)
                        notifyError("Bundled language server not found", msg)
                        throw ExecutionException(msg)
                    }
                    path
                }
                LspPathKind.VsCode -> {
                    val path = findDefaultLspPath()
                    if (path == null) {
                        val vsExt = Path.of(System.getProperty("user.home") ?: "~", ".vscode", "extensions").toString()
                        val msg = "CCScript LSP: VS Code extension 'bazhicc.ccscript-*' not found under $vsExt"
                        LOG.warn(msg)
                        notifyError("VS Code extension not found", msg)
                        throw ExecutionException(msg)
                    }
                    path
                }
                LspPathKind.Custom -> {
                    val path = settings.lspPath
                    if (path.isBlank()) {
                        val msg = "CCScript LSP: custom server path is empty — cannot start server"
                        LOG.warn(msg)
                        notifyError("Language server path not configured", msg)
                        throw ExecutionException(msg)
                    }
                    if (!Files.exists(Path.of(path))) {
                        val msg = "CCScript LSP: custom server path does not exist: $path"
                        LOG.warn(msg)
                        notifyError("Language server not found", msg)
                        throw ExecutionException(msg)
                    }
                    path
                }
                LspPathKind.CommandLine -> "" // handled above
            }

            // Verify node is resolvable (best-effort: check absolute path exists)
            if (node != "node" && !Files.exists(Path.of(node))) {
                val msg = "CCScript LSP: node binary not found at '$node' — server may fail to start"
                LOG.warn(msg)
                notifyWarning("Node not found", msg)
            }

            LOG.info("CCScript LSP starting (${settings.lspPathKind}): node='$node' server='$lsp'")
            return GeneralCommandLine(node, lsp, "--stdio")
        }

        // Each bundled version gets immutable storage; simultaneous projects never rewrite a running server.
        private fun extractBundledLspServer(): String? {
            val stream = CCScriptLspServerSupportProvider::class.java.getResourceAsStream("/lsp/server.js")
            if (stream == null) {
                LOG.error("CCScript LSP: /lsp/server.js not found in plugin JAR resources")
                return null
            }
            val bytes = stream.use { it.readBytes() }
            val hash = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
            val target = Path.of(PathManager.getSystemPath(), "ccscript", "lsp", hash, "server.js")
            synchronized(CCScriptLspServerSupportProvider::class.java) {
                Files.createDirectories(target.parent)
                if (!Files.exists(target)) Files.write(target, bytes)
            }
            return target.toString()
        }

        private fun findDefaultLspPath(): String? {
            val home = System.getProperty("user.home") ?: return null
            val pattern = "bazhicc.ccscript-*"
            val matcher = FileSystems.getDefault().getPathMatcher("glob:$pattern")
            val base = Path.of(home, ".vscode", "extensions")
            LOG.info("CCScript LSP: searching for VS Code extension under $base")
            if (!Files.isDirectory(base)) {
                LOG.warn("CCScript LSP: VS Code extensions directory not found: $base")
                return null
            }
            return Files.list(base).use { candidates ->
                candidates.filter { matcher.matches(it.fileName) }
                    .map { it.resolve("language-server/dist/server.js") }
                    .filter { Files.isRegularFile(it) }
                    .max(Comparator.comparingLong { Files.getLastModifiedTime(it).toMillis() })
                    .map(Path::toString).orElse(null)
            }
        }

        private fun notifyWarning(title: String, content: String) =
            NotificationGroupManager.getInstance()
                .getNotificationGroup("CCScript LSP")
                .createNotification(title, content, NotificationType.WARNING)
                .notify(project)

        private fun notifyError(title: String, content: String) =
            NotificationGroupManager.getInstance()
                .getNotificationGroup("CCScript LSP")
                .createNotification(title, content, NotificationType.ERROR)
                .notify(project)
    }

    override fun fileOpened(project: Project, file: VirtualFile, serverStarter: LspServerSupportProvider.LspServerStarter) {
        if (file.extension == CCScriptFileType.EXTENSION) {
            serverStarter.ensureServerStarted(CCScriptLspServerDescriptor(project))
        }
    }

    override fun createLspServerWidgetItem(lspServer: LspServer, currentFile: VirtualFile?): LspServerWidgetItem =
        object : LspServerWidgetItem(lspServer, currentFile, CCScriptFileType.INSTANCE.icon, CCScriptSettingsConfigurable::class.java) {
            override val statusBarTooltip: String
                get() {
                    if (lspServer.state != LspServerState.Running) return super.statusBarTooltip
                    val status = lspServer.project.service<CCScriptUnrealStatusService>().status
                    val detail = when (status?.state) {
                        "ready" -> "UE types loaded"
                        "loading" -> "Loading UE types"
                        "disconnected" -> "UE disconnected; retrying"
                        else -> "UE connection status unavailable"
                    }
                    val endpoint = status?.let { " (${it.host}:${it.port})" } ?: ""
                    return "${super.statusBarTooltip} — $detail$endpoint"
                }
        }
}

/** Restart the server after settings used by its command line change. */
internal fun restartCCScriptLspServers() {
    for (project in ProjectManager.getInstance().openProjects) {
        if (project.isDisposed) continue
        LspServerManager.getInstance(project)
            .stopAndRestartIfNeeded(CCScriptLspServerSupportProvider::class.java)
    }
}

class CCScriptLspCustomization : LspCustomization() {
    // CCScriptLspNavigation owns definition requests, including native targets.
    // A second implicit LSP reference would turn declarations back into self-navigation.
    override val goToDefinitionCustomizer = LspGoToDefinitionDisabled
    // The native Find Usages handler requests semantic LSP references itself.
    // Advertising another LSP search target makes Rider ask which copy to search.
    override val findReferencesCustomizer = LspFindReferencesDisabled
    // Our public RenameHandler applies the complete workspace edit as one global undo command.
    // Rider's inline LSP rename otherwise leaves the initiating file changed after cross-file undo.
    override val renameCustomizer = object : LspRenameSupport() {
        override fun shouldRunRename(psiFile: PsiFile) =
            psiFile.language != CCScriptLanguage.INSTANCE && super.shouldRunRename(psiFile)
    }
    override val semanticTokensCustomizer = object : LspSemanticTokensSupport() {
        override val tokenTypes: List<String> = CCScriptColors.semantic.keys.toList()
        override fun getTextAttributesKey(tokenType: String, modifiers: List<String>): TextAttributesKey? =
            // A missing/partial UE database must not paint over the local syntax colors.
            if (tokenType == "ccscript_unknown_error") null
            else CCScriptColors.semantic[tokenType] ?: super.getTextAttributesKey(tokenType, modifiers)
    }
    override val documentSymbolCustomizer = LspDocumentSymbolSupport()
    override val commandsCustomizer = LspCommandsSupport()
}
