# CCScript 命名说明

仓库自有实现、注释、界面和说明统一使用 **CCScript**。机器标识按所属平台的惯例使用 `CCScript`、`ccscript` 或 `CCSCRIPT`。

| 范围 | 统一标识 |
| --- | --- |
| Rider 插件、设置页和调试配置 | `CCScript` |
| 插件 ID | `com.bazhicc.unreal.ccscript` |
| Kotlin 包及目录 | `com.bazhicc.ccscript`、`com.bazhicc.ccscript.formatter`，以及其 `psi` 子包 |
| Kotlin 类和同名文件 | `CCScriptLanguage`、`CCScriptLexer`、`CCScriptParser`、`CCScriptLspServerSupportProvider` 等 |
| TypeScript 脚本类型及调试器 | `CCScriptModule`、`CCScriptScope`、`CCScriptDebugSession` 等 |
| TypeScript 解析入口 | `language-server/src/ccscript_parser.ts` |
| PEG 语法及生成文件 | `language-server/pegjs/ccscript.pegjs`、`ccscript.js` |
| VS Code 语言 ID 和语法作用域 | `ccscript`、`ccscript_snippet`、`source.ccscript` |
| LSP 扩展请求、通知和命令 | `ccscript/...`、`ccscript.*` |
| LSP 初始化配置和能力 | `unrealCCScript`、`ccscriptCppSymbol`、`ccscriptNavigation`、`ccscriptNativeReferences` |
| VS Code 设置节 | `CCScript` |
| VS Code 扩展自动发现 | `bazhicc.ccscript-*` |
| C# 命名空间和后端程序集 | `ReSharperPlugin.CCScript`、`ReSharperPlugin.CCScript.dll` |
| 后端工程及测试程序集 | `backend/CCScript.Rider.csproj`、`CCScript.Backend.Tests.dll` |
| Rider 安装包 | `build/distributions/CCScript-<version>.zip` |
| VS Code 安装包 | `build/distributions/CCScript-<version>.vsix` |
| VS Code 扩展 | `Bazhicc.ccscript` |
| 语义标识 | `ccscript_*` |
| 语言服务器根目录通知 | `ccscript/scriptRoots` |

脚本文件只识别小写 `.ccs`。文件模板使用 `.ccs.template`。Rider 和 VS Code 使用同一份语言服务器和模块路径规则，调试配置类型分别为 `CCSCRIPT_DEBUGGER` 和 `ccscript`。本版本独立安装，不读取旧版设置。

## 模块归属

项目脚本使用 `Project.<工程名>.<相对模块路径>`，插件脚本使用 `Plugin.<插件名>.<相对模块路径>`。工程名和插件名取自描述文件。脚本根目录下的路径只去掉最后的 `.ccs`，目录分隔符转为点。模块名与脚本命名空间分别处理。

本仓库跟随 UE 插件的 `FCCScriptBinds` 和 `/Script/CCScriptAssets`。引擎调试参数 `-asdebugport`、第三方项目名、外部地址、许可证与历史发布记录保留原名。打包和获取 UE 脚本根目录的步骤见 [README](../README.md)。
