# CCScript for Rider and VS Code

CCScript 1.0.0 provides two independently installable Unreal Engine plugins. Rider and VS Code share the bundled language server. Both use the `ccscript` language ID and recognize lowercase `.ccs` sources only. File templates use `.vscode/templates/*.ccs.template` inside a script root.

See [naming and module identity](docs/CCSCRIPT_NAMING.md), [release notes](docs/releases/ccscript-1.0.0.md) and [third-party sources](THIRD_PARTY_NOTICES.md). Earlier validation reports and releases describe previous builds.

## Features

- CCScript file support, syntax and semantic highlighting, code structure, completion, hover, navigation, references, rename, code actions, folding, and Unreal compile diagnostics.
- Syntax and language services follow the modified CCScript engine: standard operators and conversions, access labels, scoped enums, base initializers, static functions, dynamic delegate macros, C++ literals, `<=>`, and typed ranges. See [dialect coverage and validation](docs/SYNTAX_COVERAGE.md).
- Native and LSP highlighting reuse Rider's C++ color settings for Unreal macros and metadata, variables, parameters, types, enum constants, namespaces, and operators. Colors follow the active theme and your **Settings | Editor | Color Scheme | C++** customizations, including before the language server is ready.
- C++ color inheritance is available before the backend registers semantic keys. Struct fields, enum types and values, raw strings, escapes, and documentation comments retain their own C++ categories; resolved overloaded operators receive semantic operator colors.
- Debugging for a running Unreal Editor or game: breakpoints, stepping, call stack, variables, and expression evaluation.
- Navigation between CCScript and indexed Unreal C++ declarations and bindings, plus C++ Find Usages results for CCScript references.
- Unreal-aware types, overloads, containers, inheritance, aliases, macros, and included declarations.
- CCScript-aware formatting through bundled Clang-Format, including protected syntax, selected ranges, Rider brace preferences, optional EditorConfig rules, and on-type formatting.
- Open a `.uproject` directory or a `Script` directory. Project and plugin `Script` roots are detected automatically.
- UE asset edits are saved only after the editor confirms that the change was applied.

The plugin uses a Kotlin lexer, parser, PSI, and debugger, Hazelight's TypeScript language server, and a small C# ReSharper backend for native C++ usage searches. It includes the adapted VS Code extension source in [`extension/`](extension/README.md).

Some features require an Unreal Editor with CCScript enabled. C++ navigation and usage search also require the UE project to be indexed, with relevant headers and binding sources in scope. Rider's LSP capabilities define the supported feature set; the VS Code API browser and data-breakpoint UI are not included.

## Build

Requirements: Node.js 22+, JDK 21+, and .NET SDK 9+ (for `net9.0`). Gradle, the Rider SDK, and npm dependencies are downloaded automatically when needed. Users run the plugin on Rider's bundled runtimes.

```powershell
$env:JAVA_HOME = 'C:\Path\To\JDK'
.\gradlew.bat buildPlugin
```

To use an installed Rider SDK instead of downloading one:

```powershell
.\gradlew.bat buildPlugin '-PlocalPlatformPath=C:\Program Files\JetBrains\JetBrains Rider'
```

The Rider ZIP is `build/distributions/CCScript-1.0.0.zip`. On Linux and macOS use `./gradlew` or `bash gradlew`. The three most recently built distinct versions are retained.

Build the VS Code package from the repository root with Node.js 22+ and npm.

```powershell
npm --prefix extension ci
npm --prefix language-server ci
npm run package:vsix
```

## Install and configure

- **Rider**. Use **Settings | Plugins | Install Plugin from Disk** and select the ZIP. Restart Rider. Under **Settings | Tools | CCScript** select the bundled server and specify Node.js if needed. The optional VS Code discovery mode looks for `bazhicc.ccscript-*`. Use **Tools | CCScript Clang-Format** for formatting. Disable a separate formatter if it handles the same files.
- **VS Code**. Run `code --install-extension build/distributions/CCScript-1.0.0.vsix` or use **Extensions | Install from VSIX**. See the [extension guide](extension/README.md). Remove conflicting file associations. The debug configuration uses `"type": "ccscript"` and `"request": "launch"`.
- **Both**. Open the folder containing the `.uproject` or its `Script` directory. Open a `.ccs` file. Debugging and live Unreal types require a running editor or game with CCScript enabled. Match the host and port (default `127.0.0.1:27099`, UE override `-asdebugport=<port>`). Create a CCScript debug configuration and start debugging. Stopping the debugger disconnects from UE.

### Script roots

For the exact list of enabled script plugins, run the engine commandlet from the project directory after changing plugin configuration. Replace the sample paths with those for your project.

```powershell
& 'C:\UE\Engine\Binaries\Win64\UnrealEditor-Cmd.exe' "$PWD\Game.uproject" -run=CCScriptAllScriptRoots -unattended -nullrhi "-abslog=$PWD\Saved\Logs\CCScriptAllScriptRoots.log"
```

Reload the IDE project to pick up changed roots. The server reads the commandlet result when it matches the project and is newer than the project descriptor and DefaultEngine.ini. Without it, the server uses local descriptors and `AdditionalScriptPlugins` in the project and nearby source-engine layouts. For custom engine paths use the commandlet. Project and plugin scripts have distinct module names, including when their paths under `Script` are identical.

### Offline API snapshot, CLI tools, and debugging v3

- **Offline native API snapshot**: Running the `CCScriptAllScriptRoots` commandlet writes `<Project>/Saved/CCScript/NativeApiSnapshot.json` (`-ApiSnapshotPath=<path>` to override, `-NoApiSnapshot` to skip). The LSP loads it automatically on cold start for completion, hover, and unresolved-symbol diagnostics before UE connects, then refreshes when live `DebugDatabaseFinished` arrives.
- **Headless static check CLI (`check:cli`)**: `npm run check:cli -- <workspaceOrFile> [--snapshot <path>] [--json] [--no-unresolved] [--include-hints]` runs offline LSP parsing and resolution against `NativeApiSnapshot.json` and emits stable codes (`CCS1001` unresolved symbol, `CCS2001` delegate bind, `CCS2002` override/`Super`, `CCS3001` Unreal naming, `CCS3002` unused variable).
- **Headless debugger & PIE CLI (`dbg:cli`)**: `npm run dbg:cli -- <status|inspect|reload|pie start|pie stop|break> ...` connects to UE's localhost-only `CCScriptDebugServer` (`v3`) to query CCT/VM slot status, trigger immediate `.ccs` hot reload, start/stop PIE, set conditional/hit-count/logpoint breakpoints, inspect stacks/locals/expressions, and restore `CCT` execution automatically on exit.
- **DebugProtocol v3 & UE → IDE navigation**: Rider and VS Code support conditional breakpoints and non-breaking logpoints (`DebugOutput`), with `TArray`/`TMap`/`TSet` debugger expansions capped at 100 entries. On the Unreal side, **Project Settings | Plugins | CCScript | PreferredScriptEditor** (`Auto`, `SourceCodeAccessor`, `VSCode`, `Rider`) routes UE source links to Rider (`--line`) or VS Code (`--goto`).

### C++ colors and native highlighting

CCScript uses Rider's C++ color identities for both native highlighting and language-server semantic tokens. Change the active scheme or customize **Settings | Editor | Color Scheme | C++** to change CCScript colors as well. There is no separate fixed CCScript palette, and TextMate can remain disabled.

The supported categories include classes, structs, enums and enum values, functions and methods, class and struct members, local and global variables, parameters, namespaces, macros, Unreal reflection specifiers, and operators. Strings, raw strings, valid and invalid escapes, numbers, comments, and documentation commands also use the corresponding C++ categories. Resolved overloaded operators receive semantic highlighting when the language server is available.

Native highlighting works while the language server starts or is disconnected. C++ fallback relationships also resolve before Rider's backend registers its semantic keys, so functions, classes, and other symbols retain the scheme's intended colors. A C++ scheme may intentionally give variables or ordinary operators the default foreground; customizing those C++ entries changes their CCScript appearance too.

### Bundled Clang-Format

CCScript integrates the formatter into the main plugin and bundles Clang-Format 21.1.8. Use Rider's **Reformat Code** action for a file or selection, or enable on-type formatting in **Settings | Tools | CCScript Clang-Format**. The formatter protects CCScript-specific syntax and strings, handles Unicode offsets, and supports saved Rider C++ brace preferences and optional EditorConfig rules.

The nearest project `.clang-format` takes precedence over the bundled style unless you select an explicit style file. To attach references and pointers to the type, set these options in the project's style file:

```yaml
DerivePointerAlignment: false
PointerAlignment: Left
ReferenceAlignment: Left
```

For example, this produces `TMap<FOverloadValue, FNonPOD>& Target`. Commit the project's `.clang-format` if the whole team should share these rules.

## Release

Keep `pluginVersion` in `gradle.properties` and the npm package versions in sync. The release workflow uses `ccscript-v<version>` tags to distinguish CCScript from older releases in this repository. It publishes the Windows ZIP and VSIX after Windows and Linux checks and Linux Plugin Verifier. Ordinary branch builds only validate and archive the outputs.

## Development and verification

```powershell
# Build and run the project checks
.\gradlew.bat check '-PlocalPlatformPath=C:\Program Files\JetBrains\JetBrains Rider'

# Include optional, read-only UE source regression checks
.\gradlew.bat test '-PlocalPlatformPath=C:\Program Files\JetBrains\JetBrains Rider' '-PtestEngineSource=C:\UE\Engine\Source'

# Audit accepted source in the modified engine project (expected-failure probes are reported separately)
.\gradlew.bat test '-PlocalPlatformPath=C:\Program Files\JetBrains\JetBrains Rider' '-PhotfixScriptRoot=C:\UE\Engine\Plugins\CCScriptUnreal\CCScriptTestFunc\Script'

# Check Rider API compatibility
.\gradlew.bat verifyPlugin '-PlocalPlatformPath=C:\Program Files\JetBrains\JetBrains Rider'

# Run the plugin in a Rider sandbox
.\gradlew.bat runIde '-PlocalPlatformPath=C:\Program Files\JetBrains\JetBrains Rider'

# Test the language server
npm --prefix language-server ci
npm --prefix language-server test

# Type-check both TypeScript projects without emitting files
npm run typecheck

# Build the VS Code extension and language server, including their type checks
npm run compile
```

The `check` task covers the Kotlin plugin and language-server integration. Both TypeScript projects pin TypeScript 5.9.3 and Node.js 22 type declarations; each npm build runs `tsc --noEmit` first, including the server build invoked by Gradle. CI also builds and type-checks the VS Code extension. `testNativeBackend` runs the focused C++ usage-search tests. After changing the shared PEG grammar, regenerate the TypeScript parser with `npm --prefix language-server run generate:grammar`.

The declared Rider compatibility range is `261.25134` through `261.*`; CI uses Rider 2026.1.3. A passing automated check does not replace hands-on validation in Rider and Unreal. In particular, debugging behavior and navigation results in a real UE project still need in-editor verification.

## Project layout

| Path | Contents |
| --- | --- |
| `src/main/kotlin/` | Kotlin lexer, parser, PSI, Rider integration, LSP, debugger, and formatter |
| `src/main/resources/` | Plugin registration and formatter styles |
| `src/test/` | Kotlin tests and parser migration baselines |
| `language-server/` | Hazelight TypeScript language server and integration tests |
| `backend/` | C# ReSharper C++ usage-search extension |
| `extension/` | Adapted VS Code extension |
| `docs/` | Implementation notes, validation records, and release notes |
| `build/distributions/` | Installable Rider plugin ZIPs |

Third-party sources and licenses are listed in [`THIRD_PARTY_NOTICES.md`](THIRD_PARTY_NOTICES.md). The original Hazelight MIT license is preserved in [`LICENSE`](LICENSE).
