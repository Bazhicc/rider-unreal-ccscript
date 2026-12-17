package com.bazhicc.ccscript

import java.nio.file.FileVisitResult
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.SimpleFileVisitor
import java.nio.file.attribute.BasicFileAttributes

/** Directory and module prefix are computed once by the shared server for both IDEs. */
data class CCScriptRoot(val directory: String, val prefix: String, val namespace: String = "") {
    private fun base() = Path.of(directory).toAbsolutePath().normalize()

    fun module(file: Path): String? {
        val root = base()
        val path = file.toAbsolutePath().normalize()
        if (!path.startsWith(root) || !path.toString().endsWith(CCScriptFileType.SUFFIX)) return null
        return prefix + root.relativize(path).joinToString(".").removeSuffix(CCScriptFileType.SUFFIX)
    }

    fun source(module: String): Path? {
        if (!module.startsWith(prefix)) return null
        val parts = module.removePrefix(prefix).split('.')
        if (parts.any { it.isEmpty() || '/' in it || '\\' in it || ':' in it }) return null
        val file = base().resolve(parts.joinToString("/") + CCScriptFileType.SUFFIX)
        return file.takeIf(Files::isRegularFile)
    }
}

internal object CCScriptWorkspace {
    private fun descriptor(folder: Path, extension: String): String? = try {
        Files.newDirectoryStream(folder, "*.$extension").use { files ->
            files.firstOrNull()?.fileName?.toString()?.substringBeforeLast('.')
        }
    } catch (_: java.io.IOException) { null }

    fun isProject(folder: Path) = descriptor(folder, "uproject") != null

    // Debugging may start before the language server has published the project roots.
    fun physicalRoot(file: Path): CCScriptRoot? {
        val dir = generateSequence(file.parent) { it.parent }.firstOrNull {
            it.fileName?.toString() == "Script"
        } ?: return null
        val owner = dir.parent ?: return null
        val prefix = descriptor(owner, "uplugin")?.let { "Plugin.$it." }
            ?: descriptor(owner, "uproject")?.let { "Project.$it." } ?: return null
        return CCScriptRoot(dir.toString(), prefix)
    }

    fun sourcePath(roots: List<CCScriptRoot>, frame: CallStackFrame): String {
        val source = frame.sourcePath
        if (source.startsWith("::")) return source
        val path = runCatching { Path.of(source) }.getOrNull()
        if (path != null && path.isAbsolute && Files.isRegularFile(path) && source.endsWith(CCScriptFileType.SUFFIX))
            return source.replace('\\', '/')
        return roots.firstNotNullOfOrNull { it.source(frame.moduleName) }?.toString()?.replace('\\', '/') ?: source
    }

    fun scriptRoots(base: Path): List<Path> {
        val root = base.toAbsolutePath().normalize()
        if (root.fileName?.toString() == "Script") return listOf(root)
        val roots = mutableListOf<Path>()
        root.resolve("Script").takeIf(Files::isDirectory)?.let(roots::add)
        val plugins = root.resolve("Plugins")
        if (Files.isDirectory(plugins)) {
            val ignored = setOf("Binaries", "Intermediate", "Content", "Saved", ".git", "node_modules")
            Files.walkFileTree(plugins, emptySet(), 8, object : SimpleFileVisitor<Path>() {
                override fun preVisitDirectory(dir: Path, attrs: BasicFileAttributes): FileVisitResult {
                    val name = dir.fileName.toString()
                    if (name in ignored) return FileVisitResult.SKIP_SUBTREE
                    if (name == "Script") {
                        roots.add(dir)
                        return FileVisitResult.SKIP_SUBTREE
                    }
                    return FileVisitResult.CONTINUE
                }

                override fun visitFileFailed(file: Path, error: java.io.IOException) = FileVisitResult.SKIP_SUBTREE
            })
        }
        return roots.distinct().sortedBy(Path::toString).ifEmpty { listOf(root) }
    }

    fun nodeExecutable(configured: String): String {
        val value = configured.trim().removeSurrounding("\"")
        if (value.isNotEmpty() && value != "node" && value != "node.exe") return value
        val home = System.getProperty("user.home")
        val windows = System.getProperty("os.name").startsWith("Windows")
        val executable = if (windows) "node.exe" else "node"
        val fromPath = (System.getenv("PATH") ?: System.getenv("Path") ?: "")
            .split(java.io.File.pathSeparator).filter(String::isNotBlank)
            .map { Path.of(it.removeSurrounding("\""), executable) }
            .firstOrNull(Files::isRegularFile)
        if (fromPath != null) return fromPath.toString()
        val candidates = listOfNotNull(
            System.getenv("LOCALAPPDATA")?.let { Path.of(it, "Programs", "nodejs", "node.exe") },
            System.getenv("ProgramFiles")?.let { Path.of(it, "nodejs", "node.exe") },
            home?.let { Path.of(it, ".volta", "bin", "node.exe") },
            home?.let { Path.of(it, ".volta", "bin", "node") },
            Path.of("/opt/homebrew/bin/node"),
            Path.of("/usr/local/bin/node"),
            Path.of("/usr/bin/node"),
        )
        return candidates.firstOrNull(Files::isRegularFile)?.toString() ?: "node"
    }
}
