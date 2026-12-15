package com.bazhicc.ccscript

import com.intellij.openapi.fileEditor.FileEditorManager
import com.intellij.openapi.fileEditor.OpenFileDescriptor
import com.intellij.openapi.ui.popup.JBPopupFactory
import com.intellij.openapi.ui.popup.IPopupChooserBuilder
import com.intellij.psi.NavigatablePsiElement
import com.intellij.psi.PsiElement
import com.intellij.psi.impl.FakePsiElement
import java.awt.Component
import javax.swing.DefaultListCellRenderer
import javax.swing.JList

internal fun declarationNavigationTargets(targets: List<PsiElement>): Array<PsiElement>? {
    val presented = presentNavigationTargets(targets)
    if (presented.isEmpty()) return null
    val sources = presented.filterIsInstance<CCScriptCppSourceTarget>()
    return if (sources.size > 1 && sources.size == presented.size)
        arrayOf(CCScriptNavigationChooserTarget(sources))
    else presented.toTypedArray()
}

/** Keep the platform's navigation entry point; only ambiguous source targets need a tooltip-aware list. */
internal class CCScriptNavigationChooserTarget(
    val targets: List<CCScriptCppSourceTarget>,
) : FakePsiElement(), NavigatablePsiElement {
    override fun getParent(): PsiElement = targets.first().parent
    override fun getName() = "Choose Declaration"
    override fun getTextOffset() = targets.first().textOffset
    override fun canNavigate() = targets.any { it.canNavigate() }
    override fun canNavigateToSource() = canNavigate()
    override fun navigate(requestFocus: Boolean) {
        val available = targets.filter { it.canNavigate() }
        if (available.isEmpty()) return
        if (available.size == 1) {
            available.single().navigate(requestFocus)
            return
        }
        val popup = createPopupBuilder(available, requestFocus).createPopup()
        val editor = FileEditorManager.getInstance(project).selectedTextEditor
        if (editor != null) popup.showInBestPositionFor(editor) else popup.showInFocusCenter()
    }

    internal fun createPopupBuilder(available: List<CCScriptCppSourceTarget>, requestFocus: Boolean): IPopupChooserBuilder<CCScriptNavigationItem> =
        JBPopupFactory.getInstance().createPopupChooserBuilder(available.map(::CCScriptNavigationItem))
            .setTitle("Choose Declaration")
            .setRenderer(CCScriptNavigationRenderer())
            .setNamerForFiltering { it.name }
            .setItemChosenCallback { it.navigate(requestFocus) }
}

/** Popup models must not contain PSI. Snapshot presentation and the exact source location. */
internal class CCScriptNavigationItem(target: CCScriptCppSourceTarget) {
    val name = target.name
    val sourceLocation = target.sourceLocation
    val file = target.containingFile.virtualFile
    val offset = target.textOffset
    private val project = target.project

    fun navigate(requestFocus: Boolean) {
        if (!project.isDisposed && file.isValid)
            OpenFileDescriptor(project, file, offset).navigate(requestFocus)
    }
}

internal class CCScriptNavigationRenderer : DefaultListCellRenderer() {
    override fun getListCellRendererComponent(list: JList<*>?, value: Any?, index: Int,
                                              isSelected: Boolean, cellHasFocus: Boolean): Component {
        super.getListCellRendererComponent(list, value, index, isSelected, cellHasFocus)
        val target = value as? CCScriptNavigationItem
        text = target?.name ?: value?.toString().orEmpty()
        toolTipText = target?.sourceLocation
        return this
    }
}
