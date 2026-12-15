package com.bazhicc.ccscript

import com.bazhicc.ccscript.psi.CCScriptClassDecl
import com.bazhicc.ccscript.psi.CCScriptAssetDecl
import com.bazhicc.ccscript.psi.CCScriptConstructorDecl
import com.bazhicc.ccscript.psi.CCScriptDelegateDecl
import com.bazhicc.ccscript.psi.CCScriptEnumDecl
import com.bazhicc.ccscript.psi.CCScriptEnumVariant
import com.bazhicc.ccscript.psi.CCScriptEventDecl
import com.bazhicc.ccscript.psi.CCScriptFunctionDecl
import com.bazhicc.ccscript.psi.CCScriptInterfaceDecl
import com.bazhicc.ccscript.psi.CCScriptMixinDecl
import com.bazhicc.ccscript.psi.CCScriptNamespaceDecl
import com.bazhicc.ccscript.psi.CCScriptStructDecl
import com.bazhicc.ccscript.psi.CCScriptTypedefDecl
import com.bazhicc.ccscript.psi.CCScriptVariableDecl
import com.intellij.icons.AllIcons
import com.intellij.ide.structureView.StructureViewModel
import com.intellij.ide.structureView.StructureViewModelBase
import com.intellij.ide.structureView.StructureViewTreeElement
import com.intellij.ide.structureView.TreeBasedStructureViewBuilder
import com.intellij.ide.util.treeView.smartTree.TreeElement
import com.intellij.lang.PsiStructureViewFactory
import com.intellij.navigation.ItemPresentation
import com.intellij.openapi.editor.Editor
import com.intellij.pom.Navigatable
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiFile
import com.intellij.psi.util.PsiTreeUtil
import javax.swing.Icon

class CCScriptStructureViewFactory : PsiStructureViewFactory {
    override fun getStructureViewBuilder(psiFile: PsiFile) =
        object : TreeBasedStructureViewBuilder() {
            override fun createStructureViewModel(editor: Editor?) =
                CCScriptStructureViewModel(psiFile, editor)
        }
}

class CCScriptStructureViewModel(psiFile: PsiFile, editor: Editor?)
    : StructureViewModelBase(psiFile, editor, CCScriptStructureViewElement(psiFile)),
      StructureViewModel.ElementInfoProvider {

    init {
        withSuitableClasses(
            CCScriptNamespaceDecl::class.java,
            CCScriptAssetDecl::class.java,
            CCScriptClassDecl::class.java,
            CCScriptStructDecl::class.java,
            CCScriptInterfaceDecl::class.java,
            CCScriptEnumDecl::class.java,
            CCScriptEnumVariant::class.java,
            CCScriptFunctionDecl::class.java,
            CCScriptConstructorDecl::class.java,
            CCScriptEventDecl::class.java,
            CCScriptDelegateDecl::class.java,
            CCScriptMixinDecl::class.java,
            CCScriptTypedefDecl::class.java,
            CCScriptVariableDecl::class.java,
        )
    }

    override fun isAlwaysShowsPlus(element: StructureViewTreeElement) = false

    override fun isAlwaysLeaf(element: StructureViewTreeElement) = when (element.value) {
        is CCScriptFunctionDecl,
        is CCScriptAssetDecl,
        is CCScriptConstructorDecl,
        is CCScriptEventDecl,
        is CCScriptDelegateDecl,
        is CCScriptMixinDecl,
        is CCScriptTypedefDecl,
        is CCScriptVariableDecl,
        is CCScriptEnumVariant -> true
        else -> false
    }
}

class CCScriptStructureViewElement(private val psi: PsiElement) : StructureViewTreeElement {

    override fun getValue(): PsiElement = psi

    override fun navigate(requestFocus: Boolean) { (psi as? Navigatable)?.navigate(requestFocus) }
    override fun canNavigate(): Boolean = (psi as? Navigatable)?.canNavigate() ?: false
    override fun canNavigateToSource(): Boolean = (psi as? Navigatable)?.canNavigateToSource() ?: false

    override fun getPresentation(): ItemPresentation = object : ItemPresentation {
        override fun getPresentableText(): String? = when (psi) {
            is PsiFile                 -> psi.name
            is CCScriptNamedElement -> psi.name
            else                       -> null
        }
        override fun getLocationString(): String? = null
        override fun getIcon(unused: Boolean): Icon? = iconFor(psi)
    }

    override fun getChildren(): Array<TreeElement> = when (psi) {
        is PsiFile -> PsiTreeUtil.getChildrenOfAnyType(
            psi,
            CCScriptNamespaceDecl::class.java,
            CCScriptAssetDecl::class.java,
            CCScriptClassDecl::class.java,
            CCScriptStructDecl::class.java,
            CCScriptInterfaceDecl::class.java,
            CCScriptEnumDecl::class.java,
            CCScriptFunctionDecl::class.java,
            CCScriptEventDecl::class.java,
            CCScriptDelegateDecl::class.java,
            CCScriptMixinDecl::class.java,
            CCScriptTypedefDecl::class.java,
            CCScriptVariableDecl::class.java,
        ).map { CCScriptStructureViewElement(it) }.toTypedArray()

        is CCScriptNamespaceDecl -> namespaceChildren(psi)
        is CCScriptClassDecl     -> typeMembers(psi.constructorDeclList, psi.functionDeclList, psi.variableDeclList)
        is CCScriptStructDecl    -> typeMembers(psi.constructorDeclList, psi.functionDeclList, psi.variableDeclList)
        is CCScriptInterfaceDecl -> typeMembers(psi.constructorDeclList, psi.functionDeclList, psi.variableDeclList)
        is CCScriptEnumDecl      -> psi.enumVariantList.map { CCScriptStructureViewElement(it) }.toTypedArray()
        else -> emptyArray()
    }

    private fun namespaceChildren(psi: CCScriptNamespaceDecl): Array<TreeElement> =
        (psi.namespaceDeclList +
         psi.assetDeclList +
         psi.classDeclList +
         psi.structDeclList +
         psi.interfaceDeclList +
         psi.enumDeclList +
         psi.functionDeclList +
         psi.eventDeclList +
         psi.delegateDeclList +
         psi.mixinDeclList +
         psi.typedefDeclList +
         psi.variableDeclList)
            .sortedBy { it.textOffset }
            .map { CCScriptStructureViewElement(it) }
            .toTypedArray()

    private fun typeMembers(
        constructors: List<CCScriptConstructorDecl>,
        functions: List<CCScriptFunctionDecl>,
        variables: List<CCScriptVariableDecl>,
    ): Array<TreeElement> = (constructors + functions + variables)
        .sortedBy { it.textOffset }
        .map { CCScriptStructureViewElement(it) }
        .toTypedArray()

    companion object {
        fun iconFor(psi: PsiElement): Icon? = when (psi) {
            is CCScriptNamespaceDecl             -> AllIcons.Nodes.Package
            is CCScriptAssetDecl                 -> AllIcons.Nodes.Variable
            is CCScriptClassDecl                 -> AllIcons.Nodes.Class
            is CCScriptInterfaceDecl             -> AllIcons.Nodes.Interface
            is CCScriptStructDecl                -> AllIcons.Nodes.Record
            is CCScriptEnumDecl                  -> AllIcons.Nodes.Enum
            is CCScriptEnumVariant               -> AllIcons.Nodes.Constant
            is CCScriptFunctionDecl,
            is CCScriptConstructorDecl           -> AllIcons.Nodes.Function
            is CCScriptEventDecl,
            is CCScriptDelegateDecl,
            is CCScriptMixinDecl                 -> AllIcons.Nodes.Function
            is CCScriptTypedefDecl               -> AllIcons.Nodes.Alias
            is CCScriptVariableDecl              -> {
                val p = psi.parent
                if (p is CCScriptClassDecl || p is CCScriptStructDecl || p is CCScriptInterfaceDecl)
                    AllIcons.Nodes.Field else AllIcons.Nodes.Variable
            }
            else -> null
        }
    }
}
