package com.bazhicc.ccscript

import com.intellij.icons.AllIcons
import com.intellij.openapi.editor.DefaultLanguageHighlighterColors as Colors
import com.intellij.openapi.editor.colors.TextAttributesKey
import com.intellij.openapi.editor.colors.EditorColorsScheme
import com.intellij.openapi.fileTypes.SyntaxHighlighterFactory
import com.intellij.openapi.options.colors.AttributesDescriptor
import com.intellij.openapi.options.colors.ColorDescriptor
import com.intellij.openapi.options.colors.EditorHighlightingProvidingColorSettingsPage
import com.intellij.openapi.project.Project
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.openapi.editor.ex.util.LexerEditorHighlighter

internal object CCScriptColors {
    // Names/order match the official semantic_highlighting.ts legend. Custom
    // ccscript_* tokens otherwise have no useful default mapping in Rider.
    val semantic = mapOf(
        "namespace" to CCScriptSyntaxHighlighter.NAMESPACE_KEY,
        "template_base_type" to CCScriptSyntaxHighlighter.TYPE_REF_KEY,
        "parameter" to CCScriptSyntaxHighlighter.PARAMETER_KEY,
        "local_variable" to CCScriptSyntaxHighlighter.LOCAL_VARIABLE_KEY,
        "member_variable" to CCScriptSyntaxHighlighter.INSTANCE_FIELD_KEY,
        "member_accessor" to CCScriptSyntaxHighlighter.INSTANCE_FIELD_KEY,
        "global_variable" to CCScriptSyntaxHighlighter.GLOBAL_VARIABLE_KEY,
        "global_accessor" to CCScriptSyntaxHighlighter.GLOBAL_VARIABLE_KEY,
        "member_function" to CCScriptSyntaxHighlighter.MEMBER_FUNCTION_KEY,
        "global_function" to CCScriptSyntaxHighlighter.FUNCTION_CALL_KEY,
        "unknown_error" to Colors.IDENTIFIER,
        "typename" to CCScriptSyntaxHighlighter.CLASS_NAME_KEY,
        "typename_actor" to CCScriptSyntaxHighlighter.UNREAL_TYPE_KEY,
        "typename_component" to CCScriptSyntaxHighlighter.UNREAL_TYPE_KEY,
        "typename_struct" to CCScriptCppColors.STRUCT,
        "typename_event" to CCScriptCppColors.TYPEDEF,
        "typename_delegate" to CCScriptCppColors.TYPEDEF,
        "typename_primitive" to CCScriptCppColors.BUILTIN_TYPE,
        "access_specifier" to CCScriptCppColors.KEYWORD,
        "typename_enum" to CCScriptCppColors.ENUM,
        "enum_constant" to CCScriptCppColors.ENUM_CONSTANT,
        "struct_member_variable" to CCScriptCppColors.STRUCT_FIELD,
        "struct_member_accessor" to CCScriptCppColors.STRUCT_FIELD,
        "overloaded_operator" to CCScriptCppColors.OVERLOADED_OPERATOR,
    ).mapKeys { "ccscript_${it.key}" }

    // The editor and preview share the native PSI lexer and Rider's C++ color keys.
    fun highlighter() = CCScriptSyntaxHighlighter()
}

internal class CCScriptSyntaxHighlighterFactory : SyntaxHighlighterFactory() {
    override fun getSyntaxHighlighter(project: Project?, virtualFile: VirtualFile?) = CCScriptColors.highlighter()
}

internal class CCScriptColorSettingsPage : EditorHighlightingProvidingColorSettingsPage {
    override fun getDisplayName() = "CCScript"
    override fun getIcon() = AllIcons.FileTypes.AS
    override fun getHighlighter() = CCScriptColors.highlighter()
    override fun createEditorHighlighter(scheme: EditorColorsScheme) = LexerEditorHighlighter(highlighter, scheme)
    override fun getDemoText() = """
        // Native syntax and LSP semantic colors follow Rider's C++ color scheme
        namespace <namespace>Gameplay</namespace> {
        int <global>GlobalCount</global> = 0;
        UCLASS(<metadata>Abstract</metadata>, <metadata>Meta</metadata> = (<metadata>DisplayName</metadata> = "Example"))
        class <ccscript_typename_actor>ATestActor</ccscript_typename_actor> : <type>AActor</type>
        {
            int <ccscript_member_variable>Count</ccscript_member_variable> = 0;
            UPROPERTY(<metadata>EditAnywhere</metadata>, <metadata>Category</metadata> = "Example")
            float <ccscript_member_variable>Speed</ccscript_member_variable> = 1.0f;
            UFUNCTION(<metadata>BlueprintOverride</metadata>)
            void <ccscript_member_function>Tick</ccscript_member_function>(float <ccscript_parameter>DeltaTime</ccscript_parameter>)
            {
                int <local>LocalCount</local> = <ccscript_member_variable>Count</ccscript_member_variable> + 1;
                <global>GlobalCount</global> += <local>LocalCount</local>;
                <ccscript_member_variable>Count</ccscript_member_variable>++;
                <ccscript_global_function>Print</ccscript_global_function>(f"Count: {<local>LocalCount</local>:04d}");
            }
        }
        enum <ccscript_typename_enum>EMode</ccscript_typename_enum> { <enum>Idle</enum>, <enum>Running</enum> }
        }
    """.trimIndent()
    override fun getAdditionalHighlightingTagToDescriptorMap() = CCScriptColors.semantic + mapOf(
        "local" to CCScriptSyntaxHighlighter.LOCAL_VARIABLE_KEY,
        "global" to CCScriptSyntaxHighlighter.GLOBAL_VARIABLE_KEY,
        "namespace" to CCScriptSyntaxHighlighter.NAMESPACE_KEY,
        "type" to CCScriptSyntaxHighlighter.UNREAL_TYPE_KEY,
        "metadata" to CCScriptSyntaxHighlighter.METADATA_SPECIFIER_KEY,
        "enum" to CCScriptSyntaxHighlighter.ENUM_CONSTANT_KEY)
    override fun getAttributeDescriptors(): Array<AttributesDescriptor> =
        (CCScriptSyntaxHighlighter.TOKEN_KEYS.values.flatMap { it.toList() }.map { it.externalName to it } +
            CCScriptSyntaxHighlighter.SEMANTIC_KEYS.toList() + CCScriptColors.semantic.toList())
            .distinctBy { it.second.externalName }
            .map { (name, key) -> AttributesDescriptor(name.removePrefix("ReSharper.CPP_").removePrefix("ccscript_"), key) }
            .toTypedArray()
    override fun getColorDescriptors(): Array<ColorDescriptor> = emptyArray()
}
