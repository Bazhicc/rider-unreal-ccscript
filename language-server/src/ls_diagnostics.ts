import { Diagnostic, DiagnosticSeverity, DiagnosticTag, Position } from 'vscode-languageserver/node';
import * as typedb from './database';
import * as scriptfiles from './ccscript_parser';

let node_types = require("../grammar/node_types.js");

export interface DiagnosticSettings
{
    namingConventionDiagnostics : boolean,
    markUnreadVariablesAsUnused : boolean,
};

let DiagnosticSettings : DiagnosticSettings = {
    namingConventionDiagnostics: true,
    markUnreadVariablesAsUnused: false,
};

// Diagnostics sent over to us by the unreal editor
let CompileDiagnostics = new Map<string, Array<Diagnostic>>();
// Diagnostics we have determined from within the language server
let ParseDiagnostics = new Map<string, Array<Diagnostic>>();

// Functions that should be notified when diagnostics change
let NotifyFunctions = new Array<any>();

export function ClearDiagnostics(uri: string) {
    const key = scriptfiles.NormalizeUri(uri);
    CompileDiagnostics.delete(key);
    ParseDiagnostics.delete(key);
    NotifyDiagnostics(uri);
}

export function UpdateCompileDiagnostics(uri : string, diagnostics : Array<Diagnostic>)
{
    CompileDiagnostics.set(scriptfiles.NormalizeUri(uri), diagnostics);
    NotifyDiagnostics(uri);
}

export function GetDiagnosticSettings() : DiagnosticSettings
{
    return DiagnosticSettings;
}

function NotifyDiagnostics(uri : string, notifyEmpty = true)
{
    let allDiagnostics : Array<Diagnostic> = [];
    let fromCompile = CompileDiagnostics.get(scriptfiles.NormalizeUri(uri));
    if (fromCompile)
    {
        let scriptModule = scriptfiles.GetModuleByUri(uri);
        if (!scriptModule || scriptModule.exists)
            allDiagnostics = allDiagnostics.concat(fromCompile);
        if (scriptModule && scriptModule.loaded)
            TrimDiagnosticPositions(scriptModule, allDiagnostics);
    }

    let fromParse = ParseDiagnostics.get(scriptfiles.NormalizeUri(uri));
    if (fromParse)
        allDiagnostics = allDiagnostics.concat(fromParse);

    if (notifyEmpty || allDiagnostics.length != 0)
    {
        for (let func of NotifyFunctions)
            func(uri, allDiagnostics);
    }
}

function HasCompileDiagnostics(scriptModule : scriptfiles.CCScriptModule)
{
    let fromCompile = CompileDiagnostics.get(scriptModule.uri);
    return fromCompile && fromCompile.length != 0;
}

export function OnDiagnosticsChanged(bindFunction : any)
{
    NotifyFunctions.push(bindFunction);
}

export function CollectScriptModuleDiagnostics(scriptModule : scriptfiles.CCScriptModule, includeUnresolved = false) : Array<Diagnostic>
{
    let diagnostics = new Array<Diagnostic>();
    if (!scriptModule.rootscope)
        return diagnostics;

    AddScopeDiagnostics(scriptModule.rootscope, diagnostics);
    VerifyDelegateBinds(scriptModule, diagnostics);
    AddNamingConventionDiagnostics(scriptModule, diagnostics);
    AddCompilerParityDiagnostics(scriptModule, diagnostics);

    for (let diag of diagnostics)
    {
        if (diag.code !== undefined) continue;
        if (diag.message.endsWith('is unused.')) diag.code = 'CCS3002';
        else if (diag.message.includes('naming convention')) diag.code = 'CCS3001';
        else if (diag.message.startsWith('Overriding ')) diag.code = 'CCS2002';
        else diag.code = 'CCS2001';
    }

    if (includeUnresolved && scriptModule.semanticSymbols)
    {
        for (let sym of scriptModule.semanticSymbols)
        {
            if (sym.type != scriptfiles.CCScriptSymbolType.UnknownError)
                continue;
            let token = (scriptModule.content && sym.end > sym.start)
                ? scriptModule.content.slice(sym.start, sym.end) : '';
            diagnostics.push(<Diagnostic> {
                severity: DiagnosticSeverity.Error,
                code: 'CCS1001',
                range: scriptModule.getRange(sym.start, sym.end),
                message: token ? `Unresolved symbol '${token}'` : 'Unresolved symbol',
                source: 'ccscript',
            });
        }
    }

    return diagnostics;
}

export function UpdateScriptModuleDiagnostics(scriptModule : scriptfiles.CCScriptModule, initialResolve = false, alwaysSend = false)
{
    // Native members and delegate types are unknown until UE supplies its database.
    // Keep navigation available offline without publishing speculative errors.
    if (!typedb.HasTypesFromUnreal()) return;
    let diagnostics = new Array<Diagnostic>();
    if (!scriptModule.rootscope)
        return;

    // Go through all the parsed scopes and add diagnostics
    AddScopeDiagnostics(scriptModule.rootscope, diagnostics);

    // Add diagnostics for delegate function bind verification
    VerifyDelegateBinds(scriptModule, diagnostics);

    // Add diagnostics for variables that don't confirm to the naming convention
    AddNamingConventionDiagnostics(scriptModule, diagnostics);

    // Mirror engine compile errors and precision/truncation warnings offline
    AddCompilerParityDiagnostics(scriptModule, diagnostics);

    // Update stored diagnostics
    let oldDiagnostics = ParseDiagnostics.get(scriptModule.uri);
    ParseDiagnostics.set(scriptModule.uri, diagnostics);

    if (initialResolve && diagnostics.length == 0)
        return;

    // If no diagnostics have changed, and we don't have any compiletime ones, don't send
    if (oldDiagnostics && AreDiagnosticsEqual(oldDiagnostics, diagnostics))
    {
        if (!HasCompileDiagnostics(scriptModule))
            return;
    }

    // Notify diagnostics if we have any, or if we had any prior to this
    let notifyEmpty = false;
    if (oldDiagnostics && oldDiagnostics.length != 0)
        notifyEmpty = true;

    NotifyDiagnostics(scriptModule.displayUri, notifyEmpty || alwaysSend);
}

function AddScopeDiagnostics(scope : scriptfiles.CCScriptScope, diagnostics : Array<Diagnostic>)
{
    // Function code scopes can emit diagnostics for unused parameters and local variables
    // We only send these diagnostics if the file is open
    if (scope.isInFunctionBody() && scope.module.isOpened)
    {
        for (let asvar of scope.variables)
        {
            if (!asvar.isUnused)
                continue;
            if (!DiagnosticSettings.markUnreadVariablesAsUnused && asvar.hasAnyUsages)
                continue;

            diagnostics.push(<Diagnostic> {
                severity: DiagnosticSeverity.Hint,
                tags: [DiagnosticTag.Unnecessary],
                range: scope.module.getRange(asvar.start_offset_name, asvar.end_offset_name),
                message: (asvar.isArgument ? "Parameter" : "Variable")+" "+asvar.name+" is unused.",
                source: "ccscript"
            });

            if (asvar.usages)
            {
                for (let usage of asvar.usages)
                {
                    diagnostics.push(<Diagnostic> {
                        severity: DiagnosticSeverity.Hint,
                        tags: [DiagnosticTag.Unnecessary],
                        range: scope.module.getRange(usage.start, usage.end),
                        message: (asvar.isArgument ? "Parameter" : "Variable")+" "+asvar.name+" is unused.",
                        source: "ccscript"
                    });
                }
            }
        }
    }

    // If this is a function scope allow diagnostics for that
    if (scope.dbfunc)
        AddFunctionDiagnostics(scope, scope.dbfunc, diagnostics);

    // Allow subscopes to emit diagnostics
    for (let subscope of scope.scopes)
        AddScopeDiagnostics(subscope, diagnostics);
}

function VerifyDelegateBinds(scriptModule : scriptfiles.CCScriptModule, diagnostics : Array<Diagnostic>)
{
    for (let delegateBind of scriptModule.delegateBinds)
    {
        if (!delegateBind.node_name)
            continue;
        if (!delegateBind.node_object)
            continue;
        if (scriptModule.isEditingNode(delegateBind.statement, delegateBind.node_object))
            continue;

        if (delegateBind.node_name.type != node_types.ConstName
            && delegateBind.node_name.type != node_types.ConstString)
            continue;

        let funcName = delegateBind.node_name.value;
        if (!funcName)
            continue;

        // Chop off the n"" part from the function name
        if (delegateBind.node_name.type == node_types.ConstName)
            funcName = funcName.substring(2, funcName.length-1);
        else
            funcName = funcName.substring(1, funcName.length-1);

        let objType = scriptfiles.ResolveTypeFromExpression(delegateBind.scope, delegateBind.node_object);
        if (!objType)
            continue;

        let foundFunc = objType.findFirstSymbol(funcName, typedb.DBAllowSymbol.Functions);
        if (!foundFunc)
            foundFunc = objType.findMethodByUnrealName(funcName);

        if (!foundFunc || !(foundFunc instanceof typedb.DBMethod))
        {
            // We didn't find the function at all
            let classType = delegateBind.scope.getParentType();
            let delegateType = typedb.GetTypeByName(delegateBind.delegateType);
            let data : any = null;

            if (delegateType && classType && classType.name == objType.name)
            {
                data = {
                    type: "delegateBind",
                    delegate: delegateType.name,
                    name: funcName,
                };

                if (delegateBind.node_wildcard && delegateBind.wildcard_name)
                {
                    let providedWildcardType = scriptfiles.ResolveTypeFromExpression(delegateBind.scope, delegateBind.node_wildcard);
                    if (providedWildcardType)
                    {
                        data["wildcardType"] = providedWildcardType.name;
                        data["wildcardName"] = delegateBind.wildcard_name;
                    }
                }
            }

            diagnostics.push(<Diagnostic> {
                severity: DiagnosticSeverity.Error,
                range: scriptModule.getRange(
                    delegateBind.statement.start_offset + delegateBind.node_expression.start,
                    delegateBind.statement.start_offset + delegateBind.node_expression.end),
                message: "Function "+funcName+" does not exist in type "+objType.name,
                source: "ccscript",
                data: data,
            });
            continue;
        }

        if (!foundFunc.isUFunction)
        {
            let baseFunc = objType.getBaseMethod(funcName);
            if (!baseFunc || !baseFunc.isUFunction)
            {
                // Function exists but isn't UFUNCTION
                diagnostics.push(<Diagnostic> {
                    severity: DiagnosticSeverity.Error,
                    range: scriptModule.getRange(
                        delegateBind.statement.start_offset + delegateBind.node_expression.start,
                        delegateBind.statement.start_offset + delegateBind.node_expression.end),
                    message: "Function "+foundFunc.name+" in "+foundFunc.containingType.name+" is not declared UFUNCTION() and cannot be bound as a delegate",
                    source: "ccscript"
                });
                continue;
            }
        }
        else if (foundFunc.getUnrealName() != funcName)
        {
            // Function is called something else in C++ so can't be bound using its script-name
            diagnostics.push(<Diagnostic> {
                severity: DiagnosticSeverity.Error,
                range: scriptModule.getRange(
                    delegateBind.statement.start_offset + delegateBind.node_expression.start,
                    delegateBind.statement.start_offset + delegateBind.node_expression.end),
                message: "Function "+foundFunc.name+" in "+foundFunc.containingType.name+" is called "+foundFunc.getUnrealName()+" in C++ and must be bound using that name",
                source: "ccscript"
            });
            continue;
        }

        let delegateType = typedb.GetTypeByName(delegateBind.delegateType);
        if (!delegateType || !delegateType.delegateArgs)
            continue;

        let providedWildcardType : typedb.DBType = null;
        let wildcardParameterName : string = null;
        if (delegateBind.node_wildcard && delegateBind.wildcard_name)
        {
            providedWildcardType = scriptfiles.ResolveTypeFromExpression(delegateBind.scope, delegateBind.node_wildcard);
            wildcardParameterName = delegateBind.wildcard_name;
        }

        // Check that the signature matches
        let signatureMatches = true;
        if (delegateType.delegateReturn != foundFunc.returnType)
            signatureMatches = false;

        if (delegateType.delegateArgs.length != foundFunc.args.length)
        {
            signatureMatches = false;
        }
        else
        {
            for (let i = 0; i < delegateType.delegateArgs.length; ++i)
            {
                let signatureArg = delegateType.delegateArgs[i].typename;
                let boundArg = foundFunc.args[i].typename;

                // If this was the wildcard parameter, make sure the types match now
                let isWildcard = wildcardParameterName && providedWildcardType && delegateType.delegateArgs[i].name == wildcardParameterName;
                if (isWildcard)
                    signatureArg = typedb.TransferTypeQualifiers(signatureArg, providedWildcardType.name);

                let leftTypename = typedb.CleanTypeName(signatureArg);
                let rightTypename = typedb.CleanTypeName(boundArg);
                if (leftTypename != rightTypename)
                {
                    if (!typedb.ArePrimitiveTypesEquivalent(leftTypename, rightTypename))
                    {
                        if (isWildcard)
                        {
                            // Wildcard object parameters are allowed to bind to objects of child classes
                            let argumentType = typedb.GetTypeByName(leftTypename);
                            let boundType = typedb.GetTypeByName(rightTypename);
                            if (!argumentType || !boundType || boundType.isValueType() || !argumentType.inheritsFrom(boundType.name))
                            {
                                signatureMatches = false;
                                break;
                            }
                        }
                        else
                        {
                            signatureMatches = false;
                            break;
                        }
                    }
                }

                if (signatureArg.endsWith("&out") != boundArg.endsWith("&out"))
                {
                    signatureMatches = false;
                    break;
                }

                let isReferenceInUnreal = false;
                if (signatureArg.endsWith("&in"))
                    isReferenceInUnreal = true;
                else if (signatureArg.endsWith("&") && !signatureArg.startsWith("const "))
                    isReferenceInUnreal = true;

                let isBindReference = false;
                if (boundArg.endsWith("&in"))
                    isBindReference = true;
                else if (boundArg.endsWith("&") && !boundArg.startsWith("const "))
                    isBindReference = true;

                // If unreal expects a reference property here, we need to make sure the
                // bind is also a reference property or the bind will fail.
                if (isReferenceInUnreal != isBindReference)
                {
                    signatureMatches = false;
                    break;
                }

                // If unreal is expecting a const reference, we must also provide a const reference.
                // The opposite is not a problem, the bind can take a const reference even though the delegate
                // gives a mutable reference
                if (isReferenceInUnreal && isBindReference)
                {
                    if (signatureArg.startsWith("const ") && !boundArg.startsWith("const "))
                    {
                        signatureMatches = false;
                        break;
                    }
                }
            }
        }

        if (!signatureMatches)
        {
            // Function exists but has a wrong function signature
            diagnostics.push(<Diagnostic> {
                severity: DiagnosticSeverity.Error,
                range: scriptModule.getRange(
                    delegateBind.statement.start_offset + delegateBind.node_expression.start,
                    delegateBind.statement.start_offset + delegateBind.node_expression.end),
                message: "Cannot bind function "+foundFunc.name+" in "+foundFunc.containingType.name
                +".\nExpected Signature: "+delegateType.formatDelegateSignature(wildcardParameterName, providedWildcardType)
                +"\nGot Signature: "+foundFunc.format(),
                source: "ccscript"
            });
            continue;
        }
    }
}

function TrimDiagnosticPositions(scriptModule : scriptfiles.CCScriptModule, diagnostics : Array<Diagnostic>)
{
    if (!scriptModule || !scriptModule.loaded)
        return;

    for (let diag of diagnostics)
    {
        let orig_start = diag.range.start;
        let orig_end = diag.range.end;

        // Move the start
        {
            let offset = scriptModule.getOffset(Position.create(diag.range.start.line, 0));
            while (offset < scriptModule.content.length)
            {
                let char = scriptModule.content[offset];
                if (char == ' ' || char == '\t')
                {
                    offset += 1;
                }
                else
                {
                    if (char != '\n' && char != '\r')
                        diag.range.start = scriptModule.getPosition(offset);
                    break;
                }
            }
        }

        // Move the end
        {
            let offset = scriptModule.getOffset(Position.create(diag.range.end.line, 10000)) - 1;
            let foundNewline = false;
            while (offset >= 0)
            {
                let char = scriptModule.content[offset];
                if (char == '\n')
                {
                    if (foundNewline)
                        break;
                    foundNewline = true;
                    offset -= 1;
                }
                else if (char == '\r')
                {
                    offset -= 1;
                }
                else
                    break;
            }
            while (offset >= 0)
            {
                let char = scriptModule.content[offset];
                if (char == ' ' || char == '\t')
                {
                    offset -= 1;
                }
                else
                {
                    if (char != '\n' && char != '\r')
                        diag.range.end = scriptModule.getPosition(offset+1);
                    break;
                }
            }
        }

        // Don't make it too small
        if (diag.range.start.line == diag.range.end.line)
        {
            if (diag.range.end.character - diag.range.start.character <= 3)
            {
                diag.range.start = orig_start;
                diag.range.end = orig_end;
            }
        }
    }
}

function AreDiagnosticsEqual(oldList : Array<Diagnostic>, newList : Array<Diagnostic>) : boolean
{
    if (!oldList && newList)
        return false;
    if (oldList && !newList)
        return false;
    if (oldList.length != newList.length)
        return false;

    for (let i = 0; i < oldList.length; ++i)
    {
        let oldDiag = oldList[i];
        let newDiag = newList[i];

        if (oldDiag.code != newDiag.code)
            return false;
        if (oldDiag.codeDescription != newDiag.codeDescription)
            return false;
        if (oldDiag.data != newDiag.data)
            return false;
        if (oldDiag.message != newDiag.message)
            return false;
        if (oldDiag.severity != newDiag.severity)
            return false;
        if (oldDiag.source != newDiag.source)
            return false;

        if (oldDiag.range.start.line != newDiag.range.start.line)
            return false;
        if (oldDiag.range.start.character != newDiag.range.start.character)
            return false;
        if (oldDiag.range.end.line != newDiag.range.end.line)
            return false;
        if (oldDiag.range.end.character != newDiag.range.end.character)
            return false;

        if (oldDiag.tags && newDiag.tags)
        {
            if (oldDiag.tags.length != newDiag.tags.length)
                return false;
            for (let j = 0; j < oldDiag.tags.length; ++j)
            {
                if (oldDiag.tags[j] != newDiag.tags[j])
                    return false;
            }
        }
        else if (!!oldDiag.tags != !!newDiag.tags)
        {
            return false;
        }
    }

    return true;
}

function AddFunctionDiagnostics(scope : scriptfiles.CCScriptScope, dbfunc : typedb.DBMethod, diagnostics : Array<Diagnostic>)
{
    if (dbfunc.containingType)
    {
        let parentType = dbfunc.containingType.getSuperType();
        if (parentType)
        {
            let parentMethod = parentType.findFirstSymbol(dbfunc.name, typedb.DBAllowSymbol.Functions);
            if (parentMethod && parentMethod instanceof typedb.DBMethod)
            {
                // Add a diagnostic if we aren't calling the super function
                if (!dbfunc.hasSuperCall
                    && ((dbfunc.isBlueprintEvent && (!dbfunc.returnType || dbfunc.returnType == "void") && !parentMethod.isEmpty) || parentMethod.hasMetaData("RequireSuperCall"))
                    && parentMethod.declaredModule
                    && !parentMethod.hasMetaData("NoSuperCall") && !dbfunc.hasMetaData("NoSuperCall"))
                {
                    diagnostics.push(<Diagnostic> {
                        severity: DiagnosticSeverity.Warning,
                        range: scope.module.getRange(
                            scope.declaration.start_offset + scope.declaration.ast.start,
                            scope.declaration.start_offset + scope.declaration.ast.end),
                        message: "Overriding "+parentMethod.name+" from parent without calling Super::"+parentMethod.name+"(...)\n(Add 'NoSuperCall' meta to suppress warning)",
                        source: "ccscript",
                        data: {
                            type: "superCall",
                            inType: parentMethod.containingType.name,
                            name: parentMethod.name,
                        },
                    });
                }

                // Add diagnostic if we're overriding a non-blueprintevent and we aren't using the 'override' specifier
                if (!dbfunc.isOverride && !dbfunc.isBlueprintEvent && parentMethod.declaredModule)
                {
                    let matchesParentSignature = false;
                    let allBaseMethods = parentType.findSymbols(dbfunc.name);
                    for (let baseMethod of allBaseMethods)
                    {
                        if (baseMethod instanceof typedb.DBMethod)
                        {
                            if (baseMethod.isSignatureEqual(dbfunc))
                            {
                                matchesParentSignature = true;
                                break;
                            }
                        }
                    }

                    if (matchesParentSignature)
                    {
                        diagnostics.push(<Diagnostic> {
                            severity: DiagnosticSeverity.Warning,
                            range: scope.module.getRange(
                                scope.declaration.start_offset + scope.declaration.ast.start,
                                scope.declaration.start_offset + scope.declaration.ast.end),
                            message: "Overriding script method "+parentMethod.name+" without `override` keyword",
                            source: "ccscript",
                        });
                    }
                }
            }
        }
    }
}

function AddNamingConventionDiagnostics(scriptModule : scriptfiles.CCScriptModule, diagnostics : Array<Diagnostic>)
{
    // Check if the user turned of naming convention checks
    if (!DiagnosticSettings.namingConventionDiagnostics)
        return;

    AddScopeNamingConventionDiagnostics(scriptModule.rootscope, diagnostics);
}

// Check if the type inherits from AActor, or if the unreal type is unknown,
// check if the unreal type starts with 'A'
function IsMaybeActorType(dbtype : typedb.DBType) : boolean
{
    let checkType = dbtype;
    let depth = 0;
    while (checkType && depth < 100)
    {
        if (checkType.name == "AActor")
            return true;

        if (checkType.supertype)
        {
            let superType = checkType.getSuperType();
            if (superType)
            {
                checkType = superType;
                depth += 1;
                continue;
            }
            else
                return checkType.supertype.startsWith('A');
        }

        if (checkType.unrealsuper)
        {
            let superType = typedb.GetTypeByName(checkType.unrealsuper);
            if (superType)
            {
                checkType = superType;
                depth += 1;
                continue;
            }
            else
                return checkType.unrealsuper.startsWith('A');
        }

        return false;
    }

    return false;
}

function AddScopeNamingConventionDiagnostics(scope : scriptfiles.CCScriptScope, diagnostics : Array<Diagnostic>)
{
    // Check the naming convention for types
    let scopeType = scope.getDatabaseType();
    if (scopeType)
    {
        let suggestedName = scopeType.getDisplayName();
        let hasSuggestion = false;

        // Make sure the type begins with the correct character indicator
        if (scopeType.isEnum)
        {
            if (suggestedName.length >= 1 && suggestedName[0] != 'E')
            {
                if (suggestedName[0] == 'U' || suggestedName[0] == 'A' || suggestedName[0] == 'F')
                    suggestedName = "E"+suggestedName.substring(1);
                else
                    suggestedName = "E"+suggestedName;
                hasSuggestion = true;
            }
        }
        else if (scopeType.isStruct)
        {
            if (suggestedName.length >= 1 && suggestedName[0] != 'F')
            {
                if (suggestedName[0] == 'U' || suggestedName[0] == 'A' || suggestedName[0] == 'E')
                    suggestedName = "F"+suggestedName.substring(1);
                else
                    suggestedName = "F"+suggestedName;
                hasSuggestion = true;
            }
        }
        else if (IsMaybeActorType(scopeType))
        {
            if (suggestedName.length >= 1 && suggestedName[0] != 'A')
            {
                if (suggestedName[0] == 'U' || suggestedName[0] == 'F' || suggestedName[0] == 'E')
                    suggestedName = "A"+suggestedName.substring(1);
                else
                    suggestedName = "A"+suggestedName;
                hasSuggestion = true;
            }
        }
        else
        {
            if (suggestedName.length >= 1 && suggestedName[0] != 'U')
            {
                if (suggestedName[0] == 'A' || suggestedName[0] == 'F' || suggestedName[0] == 'E')
                    suggestedName = "U"+suggestedName.substring(1);
                else
                    suggestedName = "U"+suggestedName;
                hasSuggestion = true;
            }
        }

        // Make sure the second character is capitalized
        if (suggestedName.length >= 2)
        {
            let charCode = suggestedName.charCodeAt(1);
            if (charCode >= 97 && charCode <= 122)
            {
                suggestedName = suggestedName[0] + suggestedName[1].toUpperCase() + suggestedName.substr(2);
                hasSuggestion = true;
            }
        }

        if (hasSuggestion)
        {
            diagnostics.push(<Diagnostic> {
                severity: DiagnosticSeverity.Warning,
                range: scope.module.getRange(scopeType.moduleOffset, scopeType.moduleOffsetEnd),
                message: `Type '${scopeType.getDisplayName()}' violates the Unreal naming convention. Suggested: ${suggestedName}`,
                source: "ccscript"
            });
        }
    }

    // We don't apply the more granular checks for variable and function naming
    // unless the file has been opened by the user.
    if (scope.module.isOpened)
    {
        // Check naming convention for functions
        let scopeFunc = scope.getDatabaseFunction();
        if (scopeFunc)
        {
            let suggestedName = scopeFunc.name;
            let hasSuggestion = false;

            // Make sure the first character is capitalized
            if (suggestedName.length >= 1)
            {
                let charCode = suggestedName.charCodeAt(0);
                if (charCode >= 97 && charCode <= 122)
                {
                    // Standard operator-function names are exempt from the method naming convention.
                    if (!suggestedName.startsWith("operator") || suggestedName.startsWith("~"))
                    {
                        suggestedName = suggestedName[0].toUpperCase() + suggestedName.substr(1);
                        hasSuggestion = true;
                    }
                }
            }

            if (hasSuggestion)
            {
                diagnostics.push(<Diagnostic> {
                    severity: DiagnosticSeverity.Hint,
                    range: scope.module.getRange(scopeFunc.moduleOffset, scopeFunc.moduleOffsetEnd),
                    message: `Function '${scopeFunc.name}' violates the Unreal naming convention. Suggested: ${suggestedName}`,
                    source: "ccscript"
                });
            }
        }

        // Check naming convention for variables
        for (let scopeVar of scope.variables)
        {
            let suggestedName = scopeVar.name;
            let hasSuggestion = false;

            if (typedb.CleanTypeName(scopeVar.typename) == "bool")
            {
                // Bools should start with 'b'
                if (suggestedName.length >= 1 && suggestedName[0] != 'b')
                {
                    // Parameters are also allowed to start with "In" or "Out"
                    if (scopeVar.isArgument && (suggestedName.startsWith("In") || suggestedName.startsWith("Out")))
                        continue;

                    suggestedName = "b"+suggestedName;
                    hasSuggestion = true;
                }

                // Ensure the second character after the 'b' is uppercase
                if (suggestedName.length >= 2)
                {
                    let charCode = suggestedName.charCodeAt(1);
                    if (charCode >= 97 && charCode <= 122)
                    {
                        suggestedName = suggestedName[0] + suggestedName[1].toUpperCase() + suggestedName.substr(2);
                        hasSuggestion = true;
                    }
                }

                // If we could still be typing a function name, don't add this hint
                if (hasSuggestion)
                {
                    if (scope.scopetype == scriptfiles.CCScriptScopeType.Class
                        || scope.scopetype == scriptfiles.CCScriptScopeType.Global
                        || scope.scopetype == scriptfiles.CCScriptScopeType.Namespace)
                    {
                        if (scope.module.isEditingInside(scopeVar.start_offset_name, scopeVar.end_offset_name)
                            && scopeVar.start_offset_expression == -1)
                        {
                            hasSuggestion = false;
                        }
                    }
                }
            }
            else
            {
                // Loop variables are allowed to have a single lowercase character
                if (suggestedName.length == 1 && scopeVar.isLoopVariable)
                    continue;

                // Ensure the first character is uppercase
                if (suggestedName.length >= 1)
                {
                    let charCode = suggestedName.charCodeAt(0);
                    if (charCode >= 97 && charCode <= 122)
                    {
                        // We allow functions that start with 'op' because these are CCScript operator overloads
                        suggestedName = suggestedName[0].toUpperCase() + suggestedName.substr(1);
                        hasSuggestion = true;
                    }
                }
            }

            if (hasSuggestion)
            {
                diagnostics.push(<Diagnostic> {
                    severity: DiagnosticSeverity.Hint,
                    range: scope.module.getRange(scopeVar.start_offset_name, scopeVar.end_offset_name),
                    message: `Variable '${scopeVar.name}' violates the Unreal naming convention. Suggested: ${suggestedName}`,
                    source: "ccscript"
                });
            }
        }
    }

    for (let subscope of scope.scopes)
        AddScopeNamingConventionDiagnostics(subscope, diagnostics);
}

const INTEGER_PRIMITIVE_TYPES = new Set<string>([
    'int', 'int8', 'int16', 'int32', 'int64',
    'uint', 'uint8', 'uint16', 'uint32', 'uint64',
    'long', 'short', 'char',
]);

function IsIntegerPrimitiveType(dbtype : typedb.DBType | null) : boolean
{
    if (!dbtype || !dbtype.isPrimitive)
        return false;
    return INTEGER_PRIMITIVE_TYPES.has(dbtype.name);
}

function IsFloat32TypeName(typename : string | null | undefined) : boolean
{
    if (!typename)
        return false;
    const clean = typedb.CleanTypeName(typename);
    return typedb.ArePrimitiveTypesEquivalent(clean, 'float32');
}

function IsFloat64TypeName(typename : string | null | undefined) : boolean
{
    if (!typename)
        return false;
    const clean = typedb.CleanTypeName(typename);
    return typedb.ArePrimitiveTypesEquivalent(clean, 'float64');
}

function IsConstantDoubleLiteral(node : any) : boolean
{
    if (!node)
        return false;
    if (node.type == node_types.ConstDouble)
        return true;
    if (node.type == node_types.UnaryOperation && node.children && node.children.length > 0)
        return IsConstantDoubleLiteral(node.children[0]);
    return false;
}

function GetEnclosingFunctionReturnType(scope : scriptfiles.CCScriptScope) : typedb.DBType | null
{
    let cur : scriptfiles.CCScriptScope = scope;
    while (cur && !cur.dbfunc)
        cur = cur.parentscope;
    if (!cur || !cur.dbfunc || !cur.dbfunc.returnType)
        return null;
    const cleanRet = typedb.CleanTypeName(cur.dbfunc.returnType);
    if (!cleanRet || cleanRet == 'void')
        return null;
    return typedb.LookupType(cur.getNamespace(), cleanRet) || typedb.GetTypeByName(cleanRet);
}

function IsWordCharCode(ch : number) : boolean
{
    return (ch >= 48 && ch <= 57) // 0-9
        || (ch >= 65 && ch <= 90) // A-Z
        || (ch >= 97 && ch <= 122) // a-z
        || ch == 95; // _
}

function AddLegacyFloatTokenDiagnostics(scriptModule : scriptfiles.CCScriptModule, diagnostics : Array<Diagnostic>)
{
    const text = scriptModule.content;
    if (!text)
        return;

    const len = text.length;
    let i = 0;
    while (i < len)
    {
        const ch = text.charCodeAt(i);
        // Line comment //
        if (ch == 47 && i + 1 < len && text.charCodeAt(i + 1) == 47)
        {
            i += 2;
            while (i < len && text.charCodeAt(i) != 10)
                ++i;
            continue;
        }
        // Block comment /* ... */
        if (ch == 47 && i + 1 < len && text.charCodeAt(i + 1) == 42)
        {
            const closeIdx = text.indexOf('*/', i + 2);
            i = closeIdx >= 0 ? closeIdx + 2 : len;
            continue;
        }
        // Raw string R"( ... )"
        if (ch == 82 && i + 2 < len && text.charCodeAt(i + 1) == 34 && text.charCodeAt(i + 2) == 40
            && (i == 0 || !IsWordCharCode(text.charCodeAt(i - 1))))
        {
            const closeIdx = text.indexOf(')"', i + 3);
            i = closeIdx >= 0 ? closeIdx + 2 : len;
            continue;
        }
        // Normal "..." or '...' literal
        if (ch == 34 || ch == 39)
        {
            const quote = ch;
            ++i;
            while (i < len)
            {
                const c = text.charCodeAt(i);
                if (c == 92) { i += 2; continue; } // backslash escape
                ++i;
                if (c == quote) break;
            }
            continue;
        }

        if (IsWordCharCode(ch))
        {
            const start = i;
            while (i < len && IsWordCharCode(text.charCodeAt(i)))
                ++i;
            const tokenLen = i - start;
            if (tokenLen == 7)
            {
                const word = text.slice(start, i);
                if (word == 'float32' || word == 'float64')
                {
                    diagnostics.push(<Diagnostic> {
                        severity: DiagnosticSeverity.Error,
                        code: 'CCS1002',
                        range: scriptModule.getRange(start, i),
                        message: word == 'float32'
                            ? "Use 'float' in place of 'float32' in script source"
                            : "Use 'double' in place of 'float64' in script source",
                        source: 'ccscript',
                    });
                }
            }
            continue;
        }

        ++i;
    }
}

function AddCompilerParityDiagnostics(scriptModule : scriptfiles.CCScriptModule, diagnostics : Array<Diagnostic>)
{
    if (!scriptModule.rootscope)
        return;

    AddLegacyFloatTokenDiagnostics(scriptModule, diagnostics);

    const seen = new Set<string>();
    const pushWarning = (code : string, startOffset : number, endOffset : number, message : string) =>
    {
        if (startOffset < 0 || endOffset <= startOffset)
            return;
        const key = `${code}:${startOffset}:${endOffset}`;
        if (seen.has(key))
            return;
        seen.add(key);
        diagnostics.push(<Diagnostic> {
            severity: DiagnosticSeverity.Warning,
            code,
            range: scriptModule.getRange(startOffset, endOffset),
            message,
            source: 'ccscript',
        });
    };

    const walkAst = (scope : scriptfiles.CCScriptScope, baseOffset : number, node : any, returnType : typedb.DBType | null) =>
    {
        if (!node || typeof node != 'object')
            return;

        if ((node.type == node_types.BinaryOperation && node.operator == '/')
            || (node.type == node_types.CompoundAssignment && node.operator == '/='))
        {
            if (node.children && node.children.length >= 2)
            {
                const leftType = scriptfiles.ResolveTypeFromExpression(scope, node.children[0]);
                const rightType = scriptfiles.ResolveTypeFromExpression(scope, node.children[1]);
                if (IsIntegerPrimitiveType(leftType) && IsIntegerPrimitiveType(rightType))
                {
                    pushWarning(
                        'CCS2003',
                        baseOffset + node.start,
                        baseOffset + node.end,
                        'Integer division causes precision loss due to truncation, convert the values to floats. If truncated integer division is really needed, explicitly use Math::IntegerDivisionTrunc() to avoid this warning'
                    );
                }
            }
        }
        else if (node.type == node_types.Assignment && (!node.operator || node.operator == '='))
        {
            if (node.children && node.children.length >= 2)
            {
                const lhsType = scriptfiles.ResolveTypeFromExpression(scope, node.children[0]);
                const rhsNode = node.children[1];
                const rhsType = scriptfiles.ResolveTypeFromExpression(scope, rhsNode);
                if (IsFloat32TypeName(lhsType?.name) && IsFloat64TypeName(rhsType?.name) && !IsConstantDoubleLiteral(rhsNode))
                {
                    pushWarning(
                        'CCS2004',
                        baseOffset + rhsNode.start,
                        baseOffset + rhsNode.end,
                        'Implicit conversion from float64 to float32 loses precision'
                    );
                }
            }
        }
        else if (node.type == node_types.ReturnStatement && returnType && IsFloat32TypeName(returnType.name))
        {
            if (node.children && node.children.length >= 1)
            {
                const exprNode = node.children[0];
                const exprType = scriptfiles.ResolveTypeFromExpression(scope, exprNode);
                if (IsFloat64TypeName(exprType?.name) && !IsConstantDoubleLiteral(exprNode))
                {
                    pushWarning(
                        'CCS2004',
                        baseOffset + exprNode.start,
                        baseOffset + exprNode.end,
                        'Implicit conversion from float64 to float32 loses precision'
                    );
                }
            }
        }

        if (Array.isArray(node.children))
        {
            for (const child of node.children)
                walkAst(scope, baseOffset, child, returnType);
        }
    };

    const walkScope = (scope : scriptfiles.CCScriptScope) =>
    {
        const returnType = GetEnclosingFunctionReturnType(scope);

        for (const asvar of scope.variables)
        {
            if (!asvar.node_expression || asvar.start_offset_expression < 0)
                continue;
            const stmtOffset = asvar.start_offset_expression - asvar.node_expression.start;
            walkAst(scope, stmtOffset, asvar.node_expression, returnType);

            if (!asvar.isAuto && IsFloat32TypeName(asvar.typename))
            {
                const rhsType = scriptfiles.ResolveTypeFromExpression(scope, asvar.node_expression);
                if (IsFloat64TypeName(rhsType?.name) && !IsConstantDoubleLiteral(asvar.node_expression))
                {
                    pushWarning(
                        'CCS2004',
                        asvar.start_offset_expression,
                        asvar.start_offset_expression + (asvar.node_expression.end - asvar.node_expression.start),
                        'Implicit conversion from float64 to float32 loses precision'
                    );
                }
            }
        }

        for (const statement of scope.statements)
        {
            if (statement && statement.ast)
                walkAst(scope, statement.start_offset, statement.ast, returnType);
        }

        for (const subscope of scope.scopes)
            walkScope(subscope);
    };

    walkScope(scriptModule.rootscope);
}
