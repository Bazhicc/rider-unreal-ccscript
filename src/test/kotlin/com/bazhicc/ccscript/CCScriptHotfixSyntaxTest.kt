package com.bazhicc.ccscript

import com.bazhicc.ccscript.psi.CCScriptFunctionDecl
import com.bazhicc.ccscript.psi.CCScriptTypedefDecl
import com.intellij.psi.PsiErrorElement
import com.intellij.psi.util.PsiTreeUtil
import com.intellij.testFramework.ParsingTestCase

class CCScriptHotfixSyntaxTest : ParsingTestCase("", "ccs", CCScriptParserDefinition()) {
    override fun getTestDataPath() = ""

    private fun checked(text: String) = parseFile("Hotfix", text).also { file ->
        assertEquals(text, file.text)
        val errors = PsiTreeUtil.findChildrenOfType(file, PsiErrorElement::class.java)
        assertTrue(errors.joinToString { "${it.errorDescription} at ${it.textOffset}" } + "\n" +
            com.intellij.psi.impl.DebugUtil.psiToString(file, true), errors.isEmpty())
    }

    fun testFileStaticVariablesAndAbsoluteQualifiedTypes() {
        checked("""
            static int Calls = 0;
            namespace Nested {
                static bool Ready;
                void Test() { ::Game::Nested::FValue Value; }
            }
        """.trimIndent())
    }

    fun testStandardOperatorsConversionsAndDeletedDeclarations() {
        val file = checked("""
            struct FValue {
                int Value = 3;
                int operator+(int Other) const { return Value + Other; }
                int& operator[](int Index) { return Value; }
                int operator()(int Offset = 1) const { return Value + Offset; }
                int operator++(int) { return Value++; }
                operator int() const { return Value; }
                explicit operator bool() const { return Value != 0; }
                explicit operator double() const { return double(Value); }
                operator int&() { return Value; }
                bool operator==(const FValue& Other) const { return Value == Other.Value; }
                int operator<=>(const FValue& Other) const { return Value - Other.Value; }
                int operator+(double Other) const = delete;
            };
            int operator+(int Left, const FValue& Right) { return Left + Right.Value; }
            int Use(FValue& Value) { return Value.operator++(4) + Value.operator int&(); }
        """.trimIndent())
        val names = PsiTreeUtil.findChildrenOfType(file, CCScriptFunctionDecl::class.java).map { it.name }
        assertTrue(names.toString(), names.containsAll(listOf("operator+", "operator[]", "operator()", "operator++",
            "operator int", "operator bool", "operator double", "operator int&", "operator==", "operator<=>", "Use")))
    }

    fun testAccessInheritanceStaticFunctionsAndBaseInitializer() {
        val file = checked("""
            class UBase : public UObject {
            public:
                virtual int Read() const { return 1; }
            };
            class UDerived : public UBase {
            public:
                using Super = UBase;
                UDerived() : Super() {}
                int Read() const override { return Super::Read() + 1; }
            private:
                int Hidden = 0;
            };
            struct FBase { FBase(int Value) {} };
            struct FDerived : public FBase { FDerived() : FBase(3) {} };
            static int FileOnly() { return 1; }
            enum class EMode : uint8 { Idle, Running = 2 };
        """.trimIndent())
        assertEquals(listOf("Super"), PsiTreeUtil.findChildrenOfType(file, CCScriptTypedefDecl::class.java).map { it.name })
    }

    fun testCppLiteralsAttributesAndOperatorPrecedence() {
        checked("""
            int Use(int Left, int Right) {
                uint Bits = 0x80000000u;
                uint64 Maximum = 18446744073709551615ull;
                int64 Large = 5000000000ll;
                int Octal = 052;
                char Unit = 'A';
                uint16 WideUnit = L'A';
                FString Text = L"中文";
                FString Raw = R"tag({ "quoted"; \raw })tag";
                FString WideRaw = LR"(中文 { })";
                auto Order = Left <=> Right;
                int Size = sizeof(L"ABC");
                if (sizeof(L"") != 2 || sizeof(TEXT("A") "\0B") != 8) return 1;
                if (sizeof("A" L"B") != 6 || sizeof(TEXT("") LR"(C)") != 4) return 2;
                const int local = 7;
                const int mixin = 6;
                Size += local + mixin;
                switch (Left) { case 1: [[fallthrough]]; default: break; }
                return (Order < 0) ? Bits & Right == 0 : 0;
            }
        """.trimIndent())
    }

    fun testDynamicDelegateMacrosKeepNamesAndParameters() {
        val file = checked("""
            DECLARE_DYNAMIC_DELEGATE(FOnReady);
            DECLARE_DYNAMIC_DELEGATE_OneParam(FOnValue, int, Value);
            DECLARE_DYNAMIC_DELEGATE_RetVal_OneParam(bool, FOnCheck, const FString&, Text);
            DECLARE_DYNAMIC_MULTICAST_DELEGATE_TwoParams(FChanged, int, Count, UObject, Object);
        """.trimIndent())
        val functions = PsiTreeUtil.findChildrenOfType(file, CCScriptFunctionDecl::class.java)
        assertEquals(listOf("FOnReady", "FOnValue", "FOnCheck", "FChanged"), functions.map { it.name })
        assertEquals(listOf(0, 1, 1, 2), functions.map { it.parameterList.parameterDeclList.size })
    }

    fun testBundledFormatterPreservesModernSyntaxAndRawPayloads() {
        val source = """
            struct FValue{public:int Value=0;explicit operator bool()const{return Value!=0;}int operator<=>(const FValue& Other)const{return Value-Other.Value;}};
            void Use(){auto Bits=0xFFull;auto Text=LR"tag(中文 { "quoted"; })tag";if(sizeof(TEXT("A") "B")>0){Bits+=1u;}}
        """.trimIndent()
        val executable = com.bazhicc.ccscript.formatter.FormatterRuntime.executable(
            com.bazhicc.ccscript.formatter.FormatterSettings.Options(), null)
        val xml = com.bazhicc.ccscript.formatter.FormatterProcess().run(executable,
            listOf("--output-replacements-xml", "--style=LLVM", "--assume-filename=CCScript.cpp"), source, null)
        val formatted = com.bazhicc.ccscript.formatter.FormatterEngine.apply(source, xml)
        assertFalse("Formatting must produce actual spacing edits", source == formatted)
        assertEquals(com.bazhicc.ccscript.formatter.CCScriptSyntax(source).signature(),
            com.bazhicc.ccscript.formatter.CCScriptSyntax(formatted).signature())
        checked(formatted)
    }

    fun testBundledDefaultStyleAlignsAccessLabelsAndIndentsMembersOnce() {
        val options = com.bazhicc.ccscript.formatter.FormatterSettings.Options()
        val filename = java.nio.file.Path.of(com.intellij.openapi.application.PathManager.getSystemPath(),
            "CCScriptDefaultStyleProbe", "Probe.ccs").toString()
        val style = com.bazhicc.ccscript.formatter.FormatterRuntime.style(options, filename, null)
        val bundled = javaClass.getResourceAsStream("/style/.clang-format")!!.bufferedReader().use { it.readText() }
        assertEquals("This test must use the bundled fallback style", bundled, java.nio.file.Files.readString(style))
        val source = "class UTestObject : public UObject {\n\tpublic:\n\t\tint Value;\n};\n"
        val formatted = com.bazhicc.ccscript.formatter.FormatterRuntime.format(source, filename, null, options, emptyList())
        assertEquals("class UTestObject : public UObject\n{\npublic:\n\tint Value;\n};\n", formatted)
        assertEquals(formatted, com.bazhicc.ccscript.formatter.FormatterRuntime.format(formatted,
            filename, null, options, emptyList()))
        checked(formatted)
    }

    fun testOptionalLargeHotfixScriptFormatsWithinInteractiveBudget() {
        val root = System.getProperty("ccscript.test.hotfixScriptRoot") ?: return
        val path = java.nio.file.Path.of(root, "Tests", "TestATCCompiler.ccs")
        val source = java.nio.file.Files.readString(path).replace("\r\n", "\n")
        val riderConfig = System.getProperty("ccscript.test.riderConfig")
        val braces = if (riderConfig == null) com.bazhicc.ccscript.formatter.BracePolicy()
            else com.bazhicc.ccscript.formatter.RiderBraceSettings.load(java.nio.file.Path.of(root).parent,
                java.nio.file.Path.of(riderConfig), "XGame")
        val samples = mutableListOf<Long>()
        var edits = emptyList<com.bazhicc.ccscript.formatter.Replacement>()
        repeat(5) { sample ->
            val started = System.nanoTime()
            val current = com.bazhicc.ccscript.formatter.FormatterRuntime.formatEdits(source, path.toString(),
                java.nio.file.Path.of(root).parent.toString(), com.bazhicc.ccscript.formatter.FormatterSettings.Options(),
                listOf(com.bazhicc.ccscript.formatter.FormatRange(0, source.length)), bracePolicy = braces)
            val elapsed = (System.nanoTime() - started) / 1_000_000
            samples += elapsed
            assertTrue("Formatting ${source.length} characters took ${elapsed}ms", elapsed < 15_000)
            if (sample == 0) edits = current else assertEquals("Repeated computation changed edits", edits, current)
        }
        val millis = samples.first()
        val rendered = com.bazhicc.ccscript.formatter.FormatterEngine.applyReplacements(source, edits)
        fun content(text: String) = com.bazhicc.ccscript.formatter.CCScriptSyntax(text).tokens
            .filterNot { it.kind == com.bazhicc.ccscript.formatter.CCScriptSyntax.Kind.COMMENT ||
                it.kind == com.bazhicc.ccscript.formatter.CCScriptSyntax.Kind.SYMBOL && it.value in setOf("{", "}") }
            .map { it.kind to it.value }
        // The configured control-flow policy may add braces; every other token and literal must remain intact.
        assertEquals(content(source), content(rendered))
        assertTrue("Formatting ${source.length} characters and ${edits.size} edits took ${millis}ms", millis < 15_000)
        java.nio.file.Files.createDirectories(java.nio.file.Path.of("build/formatter-audit"))
        java.nio.file.Files.writeString(java.nio.file.Path.of("build/formatter-audit/large-file-formatting.txt"),
            "Source: $path\nCharacters: ${source.length}\nEdits: ${edits.size}\nElapsed ms: $millis\nSamples ms: $samples\nBrace policy: $braces\nToken preservation excluding configured braces: passed\n")
        java.nio.file.Files.writeString(java.nio.file.Path.of("build/formatter-audit/large-file-formatted.ccs"), rendered)
    }

    fun testBracePassOptimizationMatchesPreliminaryFormattingForEveryPolicy() {
        val folder = java.nio.file.Path.of("build/formatter-audit/brace-policies").toAbsolutePath()
        java.nio.file.Files.createDirectories(folder)
        val style = folder.resolve(".clang-format")
        java.nio.file.Files.writeString(style, "BasedOnStyle: LLVM\nColumnLimit: 35\nAllowShortIfStatementsOnASingleLine: AllIfsAndElse\n")
        val options = com.bazhicc.ccscript.formatter.FormatterSettings.Options(style = style.toString())
        val filename = folder.resolve("Probe.ccs").toString()
        val source = "void Use(){if(Ready) VeryLongFunctionName(FirstArgument,SecondArgument);else {Work();} for(int i=0;i<10;i++) Step();}\n"
        val ranges = listOf(com.bazhicc.ccscript.formatter.FormatRange(0, source.length))
        val preliminary = com.bazhicc.ccscript.formatter.FormatterRuntime.formatEdits(source, filename, null, options, ranges)
        for (mode in com.bazhicc.ccscript.formatter.BraceMode.entries) {
            val policy = com.bazhicc.ccscript.formatter.BracePolicy(mode, mode, mode, mode, removeRedundant = true)
            val structural = com.bazhicc.ccscript.formatter.ControlFlowParser(com.bazhicc.ccscript.formatter.CCScriptSyntax(source))
                .edits(ranges, policy, preliminary)
            val intermediate = com.bazhicc.ccscript.formatter.FormatterEngine.applyReplacements(source, structural)
            val expected = com.bazhicc.ccscript.formatter.FormatterRuntime.format(intermediate, filename, null, options,
                com.bazhicc.ccscript.formatter.ControlFlowBraces.shiftedRanges(ranges, structural))
            val actual = com.bazhicc.ccscript.formatter.FormatterRuntime.format(source, filename, null, options, ranges, bracePolicy = policy)
            assertEquals("Policy $mode changed output", expected, actual)
        }
    }

    fun testFormattingProtectionHonorsPlatformCancellation() {
        val syntax = com.bazhicc.ccscript.formatter.CCScriptSyntax("int Value = 1;")
        val indicator = com.intellij.openapi.progress.EmptyProgressIndicator()
        com.intellij.openapi.progress.ProgressManager.getInstance().runProcess(Runnable {
            indicator.cancel()
            org.junit.Assert.assertThrows(com.intellij.openapi.progress.ProcessCanceledException::class.java) {
                syntax.protected(0, 0)
            }
            org.junit.Assert.assertThrows(com.intellij.openapi.progress.ProcessCanceledException::class.java) {
                com.bazhicc.ccscript.formatter.CCScriptSyntax(syntax.text)
            }
        }, indicator)
    }
}
