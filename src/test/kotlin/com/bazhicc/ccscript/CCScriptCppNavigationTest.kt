package com.bazhicc.ccscript

import org.junit.Assert.*
import org.junit.Test
import org.junit.Assume.assumeNotNull
import java.nio.file.Files
import java.nio.file.Path

class CCScriptCppNavigationTest {
    @Test fun optionalServerExtensionIsNegotiated() {
        assertTrue(supportsCppSymbols(mapOf("ccscriptCppSymbol" to true)))
        assertTrue(supportsCppSymbols(com.google.gson.JsonParser.parseString("{\"ccscriptCppSymbol\":true}")))
        assertFalse(supportsCppSymbols(null))
        assertFalse(supportsCppSymbols(emptyMap<String, Any>()))
        assertTrue(org.eclipse.lsp4j.jsonrpc.services.ServiceEndpoints.getSupportedMethods(CCScriptLanguageServer::class.java)
            .containsKey("ccscript/cppSymbol"))
    }

    @Test fun functionsAndFieldsStayInsideTheirDeclaringType() {
        val source = """
            class Wrong { void GetActorLocation(); float X; };
            class ENGINE_API AActor {
                // void GetActorLocation();
                const char* Text = "void GetActorLocation();";
                FORCEINLINE FVector GetActorLocation() const { return Other.GetActorLocation(); }
                bool SetActorLocation(const FVector& Location, bool Sweep = false);
                void Nested() { float X; }
            };
            struct TVector {
                union { struct { T X; T Y; T Z; }; };
                T GetX() const { return X; }
            };
        """.trimIndent()
        fun offsets(owner: String, name: String, kind: String) =
            CCScriptCppDeclarations.offsets(source, setOf(owner), setOf(name), kind)
        assertEquals(listOf(source.indexOf("GetActorLocation() const")), offsets("AActor", "GetActorLocation", "function"))
        assertEquals(listOf(source.indexOf("SetActorLocation(const")), offsets("AActor", "SetActorLocation", "function"))
        assertEquals(listOf(source.indexOf("X; T Y")), offsets("TVector", "X", "property"))
        assertTrue(offsets("AActor", "X", "property").isEmpty())
    }

    @Test fun aliasesResolveTheActualTemplateDeclaration() {
        val source = """
            using FVector = UE::Math::TVector<double>;
            typedef UE::Math::TVector<float> FVector3f;
            // using FVector = Wrong;
        """.trimIndent()
        assertEquals(listOf("UE::Math::TVector"), CCScriptCppDeclarations.aliases(source, "FVector"))
        assertEquals(listOf("UE::Math::TVector"), CCScriptCppDeclarations.aliases(source, "FVector3f"))
    }

    @Test fun ufunctionAliasesAndOverloadsArePreserved() {
        val source = "class AActor { FVector K2_GetActorLocation() const; FVector GetActorLocation() const; };"
        assertEquals(2, CCScriptCppDeclarations.offsets(source, setOf("AActor"),
            setOf("GetActorLocation", "K2_GetActorLocation"), "function").size)
        assertEquals(listOf(source.indexOf("K2_GetActorLocation")), CCScriptCppDeclarations.offsets(source, setOf("AActor"),
            CCScriptCppSymbol("AActor", "GetActorLocation", "K2_GetActorLocation", "function", true)))
    }

    @Test fun nativeTypesAndEnumsNavigateToTheirNames() {
        val source = "class ENGINE_API AActor {}; struct TVector {}; enum class ETeleportType { None, TeleportPhysics };"
        for ((owner, kind) in listOf("AActor" to "type", "TVector" to "type", "ETeleportType" to "enum"))
            assertEquals(listOf(source.indexOf(owner)),
                CCScriptCppDeclarations.offsets(source, setOf(owner), setOf(owner), kind))
    }

    @Test fun namespacesGlobalsAndEnumValuesHaveScopedDeclarations() {
        val source = """
            int NewGlobal();
            namespace MathFixture { double Length(double Value); int Clock; }
            namespace Wrong { double Length(double Value); }
            class WrongOwner { int NewGlobal(); };
            void Caller() { NewGlobal(); }
            enum class EFixtureMode { First, Second = 2, Third };
        """.trimIndent()
        assertEquals(listOf(source.indexOf("NewGlobal()")),
            CCScriptCppDeclarations.namespaceOffsets(source, "", setOf("NewGlobal"), "function"))
        assertEquals(listOf(source.indexOf("Length(double")),
            CCScriptCppDeclarations.namespaceOffsets(source, "MathFixture", setOf("Length"), "function"))
        assertEquals(listOf(source.indexOf("Second =")),
            CCScriptCppDeclarations.offsets(source, setOf("EFixtureMode"), setOf("Second"), "enumValue"))
    }

    @Test fun registrationsMapArbitraryScriptNamesToNativeImplementations() {
        val source = """
            // FCCScriptBinds::BindGlobalFunction("void Commented()", &Wrong);
            FCCScriptBinds::BindGlobalFunction("AActor SpawnActor(const TSubclassOf<AActor>& Class)", FUNC(FCCScriptActorBinds::SpawnActor));
            {
                auto Iter = FCCScriptBinds::ValueClass<FMapIterator>("TMapIterator<class K, class V>", Flags);
                Iter.Method("const K& GetKey() const", METHOD(FMapIterator, GetKey));
                Iter.Property("bool CanProceed", &FMapIterator::bCanProceed);
                Iter.Method("void LambdaCall()", [](FMapIterator& Self) { Self.Call(); });
            }
            {
                auto Iter = FCCScriptBinds::ExistingClass("OtherIterator");
                Iter.Method("void GetKey()", METHOD(FOther, Different));
            }
            {
                FCCScriptBinds::FNamespace ns("StaticFixture");
                FCCScriptBinds::BindGlobalFunction("int NewStatic(int Value)", &UStaticFixture::Call);
            }
            FCCScriptBinds::BindGlobalFunction("void RootAgain()", &Root);
        """.trimIndent()
        val bindings = CCScriptNativeBindings.parse(source)
        assertFalse(bindings.any { it.name == "Commented" })
        assertEquals("FCCScriptActorBinds", bindings.single { it.name == "SpawnActor" }.cppOwner)
        assertEquals("FMapIterator", bindings.single { it.kind == "type" && it.name == "TMapIterator" }.cppOwner)
        assertEquals("FMapIterator", bindings.single { it.owner == "TMapIterator" && it.name == "GetKey" }.cppOwner)
        assertEquals("Different", bindings.single { it.owner == "OtherIterator" && it.name == "GetKey" }.cppName)
        assertEquals("bCanProceed", bindings.single { it.name == "CanProceed" }.cppName)
        assertNull(bindings.single { it.name == "LambdaCall" }.cppName)
        assertEquals("StaticFixture", bindings.single { it.name == "NewStatic" }.owner)
        assertEquals("", bindings.single { it.name == "RootAgain" }.owner)
        for (binding in bindings) assertTrue("Offset must identify the CCScript declaration: $binding",
            source.substring(binding.offset).startsWith(binding.name))
    }

    @Test fun newlyWrittenBindingsRequireNoFunctionWhitelist() {
        for (i in 1..32) {
            val name = "NewFunction$i"
            val source = """
                auto Type = FCCScriptBinds::ExistingClass("FNewType$i");
                Type.Method("int $name(int Value)", METHOD(FImpl$i, Native$i));
            """.trimIndent()
            val binding = CCScriptNativeBindings.parse(source).single { it.kind == "function" }
            assertEquals("FNewType$i", binding.owner)
            assertEquals(name, binding.name)
            assertEquals("Native$i", binding.cppName)
        }
    }

    /** Optional local source check; portable fixtures above always run in CI. */
    @Test fun suppliedMoveOtherExampleAgainstAvailableUeHeaders() {
        val path = System.getProperty("ccscript.test.engineSource")
        assumeNotNull(path)
        val root = Path.of(path!!)
        val actor = Files.readString(root.resolve("Runtime/Engine/Classes/GameFramework/Actor.h"))
        val vector = Files.readString(root.resolve("Runtime/Core/Public/Math/Vector.h"))
        val aliases = Files.readString(root.resolve("Runtime/Core/Public/Math/MathFwd.h"))
        val owner = CCScriptCppDeclarations.aliases(aliases, "FVector").single()
        assertEquals(1, CCScriptCppDeclarations.offsets(actor, setOf("AActor"), setOf("AActor"), "type").size)
        assertEquals(1, CCScriptCppDeclarations.offsets(vector, setOf(owner), setOf("FVector"), "type").size)
        for (name in listOf("GetActorLocation", "SetActorLocation")) {
            val targets = CCScriptCppDeclarations.offsets(actor, setOf("AActor"), setOf(name), "function")
            assertFalse("AActor::$name must resolve in Actor.h", targets.isEmpty())
            assertTrue(targets.all { actor.substring(it).startsWith(name) })
        }
        val target = CCScriptCppDeclarations.offsets(vector, setOf(owner), setOf("X"), "property")
        assertEquals(1, target.size)
        assertTrue(vector.substring(target.single()).startsWith("X;"))
        val binds = root.resolve("../Plugins/CCScriptUnreal/CCScript/Source/CCScriptCode/Private/Binds")
        val map = CCScriptNativeBindings.parse(Files.readString(binds.resolve("Bind_TMap.cpp")))
        for (name in listOf("GetKey", "GetValue", "SetValue", "RemoveCurrent")) {
            val binding = map.single { it.owner == "TMapIterator" && it.name == name }
            assertEquals("FMapIterator", binding.cppOwner)
            assertEquals(name, binding.cppName)
        }
        val actorBinds = CCScriptNativeBindings.parse(Files.readString(binds.resolve("Bind_AActor.cpp")))
        assertEquals("FCCScriptActorBinds", actorBinds.single { it.owner == "" && it.name == "SpawnActor" }.cppOwner)
    }
}
