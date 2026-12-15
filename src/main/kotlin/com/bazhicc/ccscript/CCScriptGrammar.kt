package com.bazhicc.ccscript

import com.bazhicc.ccscript.psi.CCScriptArgList
import com.bazhicc.ccscript.psi.CCScriptClassDecl
import com.bazhicc.ccscript.psi.CCScriptCompoundStatement
import com.bazhicc.ccscript.psi.CCScriptConstructorDecl
import com.bazhicc.ccscript.psi.CCScriptDelegateDecl
import com.bazhicc.ccscript.psi.CCScriptEventDecl
import com.bazhicc.ccscript.psi.CCScriptFunctionDecl
import com.bazhicc.ccscript.psi.CCScriptInterfaceDecl
import com.bazhicc.ccscript.psi.CCScriptMixinDecl
import com.bazhicc.ccscript.psi.CCScriptNamespaceDecl
import com.bazhicc.ccscript.psi.CCScriptPostfixExpr
import com.bazhicc.ccscript.psi.CCScriptScopeRef
import com.bazhicc.ccscript.psi.CCScriptStructDecl
import com.bazhicc.ccscript.psi.CCScriptTypeArgument
import com.bazhicc.ccscript.psi.CCScriptTypeRef
import com.bazhicc.ccscript.psi.CCScriptVariableAccessExpr
import com.bazhicc.ccscript.psi.CCScriptVariableDecl
import com.intellij.extapi.psi.ASTWrapperPsiElement
import com.intellij.extapi.psi.PsiFileBase
import com.intellij.lang.ASTNode
import com.intellij.lang.ParserDefinition
import com.intellij.lang.PsiParser
import com.intellij.lexer.FlexAdapter
import com.intellij.lexer.Lexer
import com.intellij.openapi.fileTypes.FileType
import com.intellij.openapi.project.Project
import com.intellij.openapi.util.TextRange
import com.intellij.openapi.progress.ProgressManager
import com.intellij.openapi.project.DumbService
import com.intellij.psi.*
import com.intellij.psi.search.FileTypeIndex
import com.intellij.psi.search.GlobalSearchScope
import com.intellij.psi.search.SearchScope
import com.intellij.psi.tree.IElementType
import com.intellij.psi.tree.IFileElementType
import com.intellij.psi.tree.TokenSet


class CCScriptTokenType(debugName: String) : IElementType(debugName, CCScriptLanguage.INSTANCE) {
    override fun toString(): String = "CCScriptTokenType." + super.toString()
}

class CCScriptElementType(debugName: String) : IElementType(debugName, CCScriptLanguage.INSTANCE)

class CCScriptLexerAdapter : FlexAdapter(CCScriptLexer())

class CCScriptFile(viewProvider: FileViewProvider) : PsiFileBase(viewProvider, CCScriptLanguage.INSTANCE) {
    override fun getFileType(): FileType = CCScriptFileType.INSTANCE
    override fun toString(): String = "CCScript File"
}

interface CCScriptTokenSets {
    companion object {
        val IDENTIFIERS: TokenSet = TokenSet.create(CCScriptTypes.IDENTIFIER)
        val COMMENTS: TokenSet = TokenSet.create(CCScriptTypes.COMMENT)
    }
}

internal class CCScriptParserDefinition : ParserDefinition {
    override fun createLexer(project: Project?): Lexer = CCScriptLexerAdapter()
    override fun getCommentTokens(): TokenSet = CCScriptTokenSets.COMMENTS
    override fun getStringLiteralElements(): TokenSet = TokenSet.create(CCScriptTypes.STRING_LITERAL,
        CCScriptTypes.FSTRING_TEXT, CCScriptTypes.FSTRING_FORMAT_TEXT)
    override fun createParser(project: Project?): PsiParser = CCScriptParser()
    override fun getFileNodeType(): IFileElementType = FILE
    override fun createFile(viewProvider: FileViewProvider): PsiFile = CCScriptFile(viewProvider)
    public override fun createElement(node: ASTNode?): PsiElement = CCScriptTypes.Factory.createElement(node)

    companion object {
        val FILE: IFileElementType = IFileElementType(CCScriptLanguage.INSTANCE)
    }
}

// ─── Named element infrastructure ────────────────────────────────────────────

interface CCScriptNamedElement : PsiNameIdentifierOwner

abstract class CCScriptNamedElementImpl(node: ASTNode) : ASTWrapperPsiElement(node), CCScriptNamedElement {
    override fun getNameIdentifier(): PsiElement? =
        node.findChildByType(CCScriptTypes.IDENTIFIER)?.psi
            ?: (node.findChildByType(CCScriptTypes.FUNCTION_DECL)?.psi as? CCScriptNamedElement)?.nameIdentifier

    override fun getName(): String? {
        if (this is CCScriptNamespaceDecl) return CCScriptPsiImplUtil.getName(this)
        val text = nameIdentifier?.text ?: return null
        if (this !is CCScriptFunctionDecl || !text.startsWith("operator")) return text
        val suffix = text.removePrefix("operator").filterNot(Char::isWhitespace)
        return "operator" + (if (suffix.firstOrNull()?.isLetter() == true) " " else "") + suffix
    }

    override fun setName(newName: String): PsiElement {
        val nameId = nameIdentifier ?: return this
        val newId = CCScriptElementFactory.createIdentifier(project, newName)
        nameId.replace(newId)
        return this
    }

    override fun getTextOffset(): Int = nameIdentifier?.textOffset ?: super.getTextOffset()

    override fun getUseScope(): SearchScope =
        GlobalSearchScope.getScopeRestrictedByFileTypes(
            GlobalSearchScope.projectScope(project),
            CCScriptFileType.INSTANCE
        )
}

// ─── Element factory ─────────────────────────────────────────────────────────

object CCScriptElementFactory {
    /** Creates a fresh IDENTIFIER leaf with the given [name]. */
    fun createIdentifier(project: Project, name: String): PsiElement {
        val file = createFile(project, "int $name;")
        return file.firstChild          // VariableDecl
            .node.getChildren(null)
            .first { it.elementType == CCScriptTypes.IDENTIFIER }
            .psi
    }

    private fun createFile(project: Project, text: String): CCScriptFile =
        PsiFileFactory.getInstance(project)
            .createFileFromText("dummy${CCScriptFileType.SUFFIX}", CCScriptFileType.INSTANCE, text)
            as CCScriptFile
}

// ─── PsiImplUtil helpers (for rules that can't use the base class directly) ───

object CCScriptPsiImplUtil {

    @JvmStatic
    fun getName(element: CCScriptVariableAccessExpr): String? =
        element.node.findChildByType(CCScriptTypes.IDENTIFIER)?.text

    // EventDecl / DelegateDecl / MixinDecl — delegate to the inner FunctionDecl

    @JvmStatic fun getName(element: CCScriptEventDecl): String? = element.functionDecl.name
    @JvmStatic fun getNameIdentifier(element: CCScriptEventDecl): PsiElement? = element.functionDecl.nameIdentifier

    @JvmStatic fun getName(element: CCScriptDelegateDecl): String? = element.functionDecl.name
    @JvmStatic fun getNameIdentifier(element: CCScriptDelegateDecl): PsiElement? = element.functionDecl.nameIdentifier

    @JvmStatic fun getName(element: CCScriptMixinDecl): String? = element.functionDecl.name
    @JvmStatic fun getNameIdentifier(element: CCScriptMixinDecl): PsiElement? = element.functionDecl.nameIdentifier

    // NamespaceDecl — NamespacePath is a private rule; its IDENTIFIER/COLONCOLON tokens
    // are flat children of NamespaceDecl between NAMESPACE_KW and LBRACE.

    @JvmStatic
    fun getName(element: CCScriptNamespaceDecl): String? {
        val sb = StringBuilder()
        for (child in element.node.getChildren(null)) {
            when (child.elementType) {
                CCScriptTypes.IDENTIFIER -> sb.append(child.text)
                CCScriptTypes.COLONCOLON -> sb.append("::")
                CCScriptTypes.LBRACE    -> break
            }
        }
        return if (sb.isEmpty()) null else sb.toString()
    }

    @JvmStatic
    fun getNameIdentifier(element: CCScriptNamespaceDecl): PsiElement? =
        element.node.getChildren(null)
            .firstOrNull { it.elementType == CCScriptTypes.IDENTIFIER }
            ?.psi
}

// ─── Reference ───────────────────────────────────────────────────────────────



internal class CCScriptReference(
    element: PsiElement,
    textRange: TextRange,
    private val name: String,
) : PsiPolyVariantReferenceBase<PsiElement>(element, textRange) {

    override fun multiResolve(incompleteCode: Boolean): Array<ResolveResult> {
        // Local/field resolution first — innermost scope wins, no project scan needed
        val local = if (myElement.node.findChildByType(CCScriptTypes.SCOPE_REF) == null) resolveLocally() else emptyList()
        if (local.isNotEmpty()) return local.toTypedArray()

        val project = myElement.project

        // CCScript-wide global scan
        val results = mutableListOf<ResolveResult>()
        collectMatchingDeclarations(myElement.containingFile, results)
        if (results.isNotEmpty()) return results.toTypedArray()
        if (DumbService.isDumb(project)) return emptyArray()
        val scope = GlobalSearchScope.projectScope(project)
        val allFiles = FileTypeIndex.getFiles(CCScriptFileType.INSTANCE, scope)
        for (vFile in allFiles) {
            ProgressManager.checkCanceled()
            if (vFile.extension != CCScriptFileType.EXTENSION || vFile == myElement.containingFile.virtualFile) continue
            val psiFile = PsiManager.getInstance(project).findFile(vFile) ?: continue
            collectMatchingDeclarations(psiFile, results)
        }
        if (results.isNotEmpty()) return results.toTypedArray()

        // Fall back to C++ header search (only if enabled in settings)
        val settings = CCScriptSettings.getInstance()
        if (settings.cppHeaderResolutionEnabled) {
            val kind = cppSearchKind()
            if (kind != CppSearchKind.NONE) return CCScriptCppNavigation.resolveDeclarations(project, name, kind)
                .map { PsiElementResolveResult(it) }.toTypedArray()
        }
        return emptyArray()
    }

    private fun collectMatchingDeclarations(file: PsiFile, results: MutableList<ResolveResult>) {
        val candidates = mutableListOf<ResolveResult>()
        collectDeclarations(file, name, candidates)
        val scopeRef = myElement.node.findChildByType(CCScriptTypes.SCOPE_REF)?.text
            ?.replace(Regex("\\s+"), "")?.removeSuffix("::")
        if (scopeRef == null) {
            results.addAll(candidates)
            return
        }
        results.addAll(candidates.filter { result ->
            val containers = generateSequence(result.element?.parent) { it.parent }
                .filter { it is CCScriptNamespaceDecl || it is CCScriptClassDecl || it is CCScriptStructDecl || it is CCScriptInterfaceDecl }
                .mapNotNull { (it as? CCScriptNamedElement)?.name }.toList().asReversed().joinToString("::")
            val expected = scopeRef.removePrefix("::")
            containers == expected || (!scopeRef.startsWith("::") && containers.endsWith("::$expected"))
        })
    }

    private fun cppSearchKind(): CppSearchKind = when (myElement) {
        is CCScriptTypeRef -> {
            if (CCScriptPsiUtil.isUnrealEnumName(name)) CppSearchKind.ENUM
            else if (CCScriptPsiUtil.isUnrealTypeName(name)) CppSearchKind.CLASS
            else CppSearchKind.NONE
        }
        is CCScriptVariableAccessExpr -> {
            if (CCScriptPsiUtil.isCallPosition(myElement as CCScriptVariableAccessExpr)) CppSearchKind.FUNCTION
            else if (CCScriptPsiUtil.isUnrealEnumName(name)) CppSearchKind.ENUM
            else if (CCScriptPsiUtil.isUnrealTypeName(name)) CppSearchKind.CLASS
            else CppSearchKind.NONE
        }
        else -> CppSearchKind.NONE
    }

    private fun resolveLocally(): List<ResolveResult> {
        val results = mutableListOf<ResolveResult>()
        val refOffset = myElement.textOffset
        var node: PsiElement? = myElement.parent
        while (node != null && node !is PsiFile) {
            when (node) {
                is CCScriptCompoundStatement -> {
                    // Only locals declared textually before the reference are visible
                    node.variableDeclList
                        .filter { it.name == name && it.textOffset < refOffset }
                        .forEach { results.add(PsiElementResolveResult(it)) }
                }
                is CCScriptFunctionDecl -> {
                    node.parameterList.parameterDeclList
                        .filter { it.name == name }
                        .forEach { results.add(PsiElementResolveResult(it)) }
                }
                is CCScriptConstructorDecl -> {
                    node.parameterList.parameterDeclList
                        .filter { it.name == name }
                        .forEach { results.add(PsiElementResolveResult(it)) }
                }
                is CCScriptClassDecl -> {
                    node.variableDeclList
                        .filter { it.name == name }
                        .forEach { results.add(PsiElementResolveResult(it)) }
                }
                is CCScriptStructDecl -> {
                    node.variableDeclList
                        .filter { it.name == name }
                        .forEach { results.add(PsiElementResolveResult(it)) }
                }
                is CCScriptInterfaceDecl -> {
                    node.variableDeclList
                        .filter { it.name == name }
                        .forEach { results.add(PsiElementResolveResult(it)) }
                }
            }
            if (results.isNotEmpty()) return results
            node = node.parent
        }
        return results
    }

    override fun getVariants(): Array<Any> = emptyArray()

    override fun handleElementRename(newName: String): PsiElement {
        val nameLeaf = myElement.node.findChildByType(CCScriptTypes.IDENTIFIER)?.psi
            ?: return myElement
        val newId = CCScriptElementFactory.createIdentifier(myElement.project, newName)
        nameLeaf.replace(newId)
        return myElement
    }

    companion object {
        fun collectDeclarations(scope: PsiElement, name: String, results: MutableList<ResolveResult>) {
            for (child in scope.children) {
                if (child is CCScriptNamedElement && child.name == name) {
                    results.add(PsiElementResolveResult(child))
                }
                // Recurse into containers
                if (child is CCScriptNamespaceDecl ||
                    child is CCScriptClassDecl ||
                    child is CCScriptStructDecl ||
                    child is CCScriptInterfaceDecl) {
                    collectDeclarations(child, name, results)
                }
            }
        }
    }
}

// ─── Reference mixins ────────────────────────────────────────────────────────

abstract class CCScriptVariableAccessExprMixin(node: ASTNode)
    : ASTWrapperPsiElement(node), CCScriptVariableAccessExpr {

    override fun getReference(): PsiReference? {
        val identNode = node.findChildByType(CCScriptTypes.IDENTIFIER) ?: return null
        val name = identNode.text
        val range = TextRange.from(identNode.startOffsetInParent, identNode.textLength)
        return CCScriptReference(this, range, name)
    }
}

abstract class CCScriptTypeRefMixin(node: ASTNode)
    : ASTWrapperPsiElement(node), CCScriptTypeRef {

    override fun getReference(): PsiReference? {
        // Walk past CONST token and ScopeRef child to reach the DataType IDENTIFIER
        val identNode = node.getChildren(null).firstOrNull { child ->
            child.elementType != CCScriptTypes.CONST &&
            child.elementType != TokenType.WHITE_SPACE &&
            child.psi !is CCScriptScopeRef &&
            child.elementType == CCScriptTypes.IDENTIFIER
        } ?: return null
        val name = identNode.text
        val range = TextRange.from(identNode.startOffsetInParent, identNode.textLength)
        return CCScriptReference(this, range, name)
    }
}

// ─── PSI Utilities ────────────────────────────────────────────────────────────

object CCScriptPsiUtil {

    /** Returns true if [name] matches the Unreal Engine type naming convention
     *  (one of U/A/F/E/T followed by an uppercase letter). */
    fun isUnrealTypeName(name: String): Boolean =
        name.length >= 2 && name[1].isUpperCase() && name[0] in "UAFETI"

    /** Returns true if [name] matches the Unreal Engine enum naming convention (E + uppercase). */
    fun isUnrealEnumName(name: String): Boolean =
        name.length >= 2 && name[0] == 'E' && name[1].isUpperCase()

    /** Returns true if [expr] is in function-call position, i.e. the immediately
     *  following PostfixPart is a CallSuffix (ArgList or TypeArgument + ArgList). */
    fun isCallPosition(expr: CCScriptVariableAccessExpr): Boolean {
        val postfix = expr.parent as? CCScriptPostfixExpr ?: return false
        var seenPrimary = false
        for (child in postfix.node.getChildren(null)) {
            if (!seenPrimary) {
                if (child.psi === expr) seenPrimary = true
                continue
            }
            if (child.elementType == TokenType.WHITE_SPACE) continue
            if (child.psi is CCScriptTypeArgument) return true
            if (child.psi is CCScriptArgList) return true
            return false
        }
        return false
    }
}
