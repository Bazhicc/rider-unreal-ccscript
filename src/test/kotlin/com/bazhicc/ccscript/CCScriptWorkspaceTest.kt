package com.bazhicc.ccscript

import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.nio.file.Files

class CCScriptWorkspaceTest {
    @get:Rule val temporary = TemporaryFolder()

    @Test fun findsProjectAndNestedPluginScriptRoots() {
        val project = temporary.newFolder("Game with spaces").toPath()
        val main = Files.createDirectories(project.resolve("Script"))
        val plugin = Files.createDirectories(project.resolve("Plugins/Gameplay/Inventory/Script"))
        Files.createDirectories(project.resolve("Plugins/Inventory/Intermediate/Script"))
        assertEquals(setOf(main, plugin), CCScriptWorkspace.scriptRoots(project).toSet())
    }

    @Test fun supportsOpeningScriptFolderDirectly() {
        val script = temporary.newFolder("Script").toPath()
        assertEquals(listOf(script), CCScriptWorkspace.scriptRoots(script))
    }

    @Test fun supportsStandaloneScriptWorkspace() {
        val folder = temporary.newFolder("Scripts").toPath()
        assertEquals(listOf(folder), CCScriptWorkspace.scriptRoots(folder))
    }

    @Test fun mapsOwnedModulesAndStackFramesWithoutCrossingRoots() {
        val project = temporary.newFolder("Game 中文 #").toPath()
        Files.createFile(project.resolve("XGame.uproject"))
        val plugin = Files.createDirectories(project.resolve("Plugins/Combat"))
        Files.createFile(plugin.resolve("Combat.uplugin"))
        val files = listOf(project, plugin).map {
            Files.createFile(Files.createDirectories(it.resolve("Script/UI")).resolve("Widget.ccs"))
        }
        val roots = files.map { CCScriptWorkspace.physicalRoot(it)!! }
        assertEquals("Project.XGame.UI.Widget", roots[0].module(files[0]))
        assertEquals("Plugin.Combat.UI.Widget", roots[1].module(files[1]))
        assertNull(roots[0].module(files[1]))
        for (name in listOf("Widget.as", "Widget.CCS", "Widget.ccs.v2"))
            assertNull(roots[0].module(files[0].resolveSibling(name)))
        val frame = CallStackFrame("Tick", "missing.ccs", 3, "Plugin.Combat.UI.Widget")
        assertEquals(files[1].toString().replace('\\', '/'), CCScriptWorkspace.sourcePath(roots, frame))
        assertEquals("::Native", CCScriptWorkspace.sourcePath(roots, frame.copy(sourcePath = "::Native")))
    }

    @Test fun preservesExplicitNodePathIncludingSpaces() {
        assertEquals("C:/Tools/Node JS/node.exe", CCScriptWorkspace.nodeExecutable("\"C:/Tools/Node JS/node.exe\""))
    }
}
