package com.bazhicc.ccscript

import com.intellij.icons.AllIcons
import com.intellij.lang.Language
import com.intellij.openapi.fileTypes.LanguageFileType
import com.intellij.openapi.util.NlsContexts
import com.intellij.openapi.util.NlsSafe
import org.jetbrains.annotations.NonNls
import javax.swing.Icon

class CCScriptLanguage : Language("ccscript") {
    override fun getDisplayName() = "CCScript"

    companion object {
        val INSTANCE: CCScriptLanguage = CCScriptLanguage()
    }
}

// Keep file recognition, highlighting and language services on native CCScript PSI.
class CCScriptFileType : LanguageFileType(CCScriptLanguage.INSTANCE) {
    override fun getName(): @NonNls String {
        return "CCScript"
    }

    override fun getDescription(): @NlsContexts.Label String {
        return "CCScript file"
    }

    override fun getDefaultExtension(): @NlsSafe String {
        return EXTENSION
    }

    override fun getIcon(): Icon {
        return AllIcons.FileTypes.AS
    }

    companion object {
        const val EXTENSION = "ccs"
        const val SUFFIX = ".$EXTENSION"

        val INSTANCE: CCScriptFileType = CCScriptFileType()
    }
}
