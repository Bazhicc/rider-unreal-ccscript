import {
    TextDocumentPositionParams, CompletionItem, CompletionItemKind, SignatureHelp,
    SignatureInformation, ParameterInformation, Hover, MarkupContent, SymbolInformation,
    TextDocument, SymbolKind, Definition, Location, InsertTextFormat, TextEdit,
    Range, Position, MarkupKind, WorkspaceSymbol, DocumentSymbol
} from 'vscode-languageserver';

import * as scriptfiles from './ccscript_parser';
import * as parsedcompletion from './parsed_completion';
import * as typedb from './database';
import * as specifiers from './specifiers';
import { FormatFunctionDocumentation, FormatPropertyDocumentation } from './documentation';
import { GetSourceCppSymbolInfo } from './native_source';

export function GetDefinition(scriptModule : scriptfiles.CCScriptModule, position : Position) : Array<Location>
{
    let locations = new Array<Location>();
    let offset = scriptModule.getOffset(position);

    // If there is a symbol beneath the cursor, go to that symbol
    let findSymbol = scriptModule.getSymbolAtOrBefore(offset);
    if (findSymbol)
    {
        let defs = GetSymbolDefinition(scriptModule, findSymbol);
        if (defs)
        {
            for (let def of defs)
                locations.push(def.location);
        }
        return locations;
    }

    return locations;
}

export interface SymbolDeclaration
{
    location : Location,
    module : scriptfiles.CCScriptModule,
};

function CallMethods(scriptModule: scriptfiles.CCScriptModule, symbol: scriptfiles.CCScriptSemanticSymbol, fallback: typedb.DBSymbol[])
{
    if (![scriptfiles.CCScriptSymbolType.MemberFunction, scriptfiles.CCScriptSymbolType.GlobalFunction].includes(symbol.type)) return fallback;
    const statement = scriptModule.getStatementAt(symbol.start);
    if (!statement?.ast) return fallback;
    let call: any = null;
    function visit(node: any) {
        if (!node || typeof node != 'object') return;
        if (node.type == scriptfiles.node_types.FunctionCall && node.children?.[0]
            && statement.start_offset + node.children[0].end == symbol.end) call = node;
        for (const value of Object.values(node))
            if (Array.isArray(value)) value.forEach(visit);
            else if (value && typeof value == 'object') visit(value);
    }
    visit(statement.ast);
    return call ? scriptfiles.ResolveCallOverloads(scriptModule.getScopeAt(symbol.start), call) : fallback;
}

export function GetSymbolDefinition(scriptModule : scriptfiles.CCScriptModule, findSymbol : scriptfiles.CCScriptSemanticSymbol) : Array<SymbolDeclaration>
{
    let definitions = new Array<SymbolDeclaration>();
    switch (findSymbol.type)
    {
        case scriptfiles.CCScriptSymbolType.Typename:
        case scriptfiles.CCScriptSymbolType.TemplateBaseType:
        {
            let scope = scriptModule ? scriptModule.getScopeAt(findSymbol.start) : null;
            let dbtype = (scope ? typedb.LookupType(scope.getNamespace(), findSymbol.symbol_name) : null)
                || typedb.GetTypeByName(findSymbol.symbol_name);
            if (dbtype && dbtype.declaredModule)
            {
                let symbolModule = scriptfiles.GetModule(dbtype.declaredModule);
                if (symbolModule)
                {
                    return [{
                        module: symbolModule,
                        location: symbolModule.getLocation(dbtype.moduleOffset),
                    }];
                }
            }
        }
        break;
        case scriptfiles.CCScriptSymbolType.Namespace:
        {
            // A type's static namespace uses the same token as the type itself.
            const type = typedb.LookupType(null, findSymbol.symbol_name);
            if (type && type.declaredModule)
            {
                const module = scriptfiles.GetModule(type.declaredModule);
                if (module) definitions.push({ module, location: module.getLocation(type.moduleOffset) });
            }
            let namespace = typedb.LookupNamespace(null, findSymbol.symbol_name);
            if (namespace)
            {
                for (let decl of namespace.declarations)
                {
                    if (!decl.declaredModule || decl.declaredOffset < 0)
                        continue;

                    let declModule = scriptfiles.GetModule(decl.declaredModule);
                    if (declModule)
                    {
                        definitions.push({
                            module: declModule,
                            location: declModule.getLocation(decl.declaredOffset),
                        });
                    }
                }
            }
        }
        break;
        case scriptfiles.CCScriptSymbolType.LocalVariable:
        case scriptfiles.CCScriptSymbolType.Parameter:
        {
            if (!scriptModule)
                return [];
            let scope = scriptModule.getScopeAt(findSymbol.start);
            while (scope)
            {
                if (!scope.isInFunctionBody())
                    break;

                for (let asvar of scope.variables)
                {
                    if (asvar.name == findSymbol.symbol_name)
                    {
                        return [{
                            module: scriptModule,
                            location: scriptModule.getLocationRange(asvar.start_offset_name, asvar.end_offset_name),
                        }];
                    }
                }
                scope = scope.parentscope;
            }
        }
        break;
        case scriptfiles.CCScriptSymbolType.AccessSpecifier:
        {
            if (!scriptModule)
                return [];
            let scope = scriptModule.getScopeAt(findSymbol.start);
            let dbtype = scope.getParentType();
            if (!dbtype)
                return [];

            let spec = dbtype.getAccessSpecifier(findSymbol.symbol_name);
            if (!spec)
                return [];

            return [{
                module: scriptModule,
                location: scriptModule.getLocationRange(spec.moduleOffset, spec.moduleOffsetEnd),
            }];
        }
        break;
        case scriptfiles.CCScriptSymbolType.MemberVariable:
        case scriptfiles.CCScriptSymbolType.MemberFunction:
        {
            let insideType = typedb.GetTypeByName(findSymbol.container_type);
            if (!insideType)
                return null;

            let dbSymbols = CallMethods(scriptModule, findSymbol, insideType.findSymbols(findSymbol.symbol_name));
            for (let sym of dbSymbols)
            {
                if (sym instanceof typedb.DBMethod || sym instanceof typedb.DBProperty)
                {
                    if (!sym.declaredModule)
                        continue;
                    let symbolModule = scriptfiles.GetModule(sym.declaredModule);
                    if (symbolModule)
                    {
                        definitions.push({
                            module: symbolModule,
                            location: symbolModule.getLocation(sym.moduleOffset)
                        });
                    }
                }
            }
        }
        break;
        case scriptfiles.CCScriptSymbolType.GlobalFunction:
        case scriptfiles.CCScriptSymbolType.GlobalVariable:
        {
            let namespace = typedb.LookupNamespace(null, findSymbol.container_type);
            if (!namespace)
                return null;

            let dbSymbols = CallMethods(scriptModule, findSymbol, namespace.findSymbols(findSymbol.symbol_name));
            for (let sym of dbSymbols)
            {
                if (sym instanceof typedb.DBMethod || sym instanceof typedb.DBProperty)
                {
                    if (!sym.declaredModule)
                        continue;
                    let symbolModule = scriptfiles.GetModule(sym.declaredModule);
                    if (symbolModule)
                    {
                        definitions.push({
                            module: symbolModule,
                            location: symbolModule.getLocation(sym.moduleOffset)
                        });
                    }
                }
            }
        }
        break;
        case scriptfiles.CCScriptSymbolType.MemberAccessor:
        {
            let insideType = typedb.GetTypeByName(findSymbol.container_type);
            if (!insideType)
                return null;

            let accessName = findSymbol.symbol_name;
            if (accessName.startsWith("Get") || accessName.startsWith("Set"))
                accessName = accessName.substring(3);

            let dbSymbols = [
                ...insideType.findSymbols("Get"+accessName),
                ...insideType.findSymbols("Set"+accessName),
            ];

            for (let sym of dbSymbols)
            {
                if (sym instanceof typedb.DBMethod || sym instanceof typedb.DBProperty)
                {
                    if (!sym.declaredModule)
                        continue;
                    let symbolModule = scriptfiles.GetModule(sym.declaredModule);
                    if (symbolModule)
                    {
                        definitions.push({
                            module: symbolModule,
                            location: symbolModule.getLocation(sym.moduleOffset)
                        });
                    }
                }
            }
        }
        break;
        case scriptfiles.CCScriptSymbolType.GlobalAccessor:
        {
            let namespace = typedb.LookupNamespace(null, findSymbol.container_type);
            if (!namespace)
                return null;

            let accessName = findSymbol.symbol_name;
            if (accessName.startsWith("Get") || accessName.startsWith("Set"))
                accessName = accessName.substring(3);

            let dbSymbols = [
                ...namespace.findSymbols("Get"+accessName),
                ...namespace.findSymbols("Set"+accessName),
            ];

            for (let sym of dbSymbols)
            {
                if (sym instanceof typedb.DBMethod || sym instanceof typedb.DBProperty)
                {
                    if (!sym.declaredModule)
                        continue;
                    let symbolModule = scriptfiles.GetModule(sym.declaredModule);
                    if (symbolModule)
                    {
                        definitions.push({
                            module: symbolModule,
                            location: symbolModule.getLocation(sym.moduleOffset)
                        });
                    }
                }
            }
        }
        break;
    }

    return definitions;
}

export function GetUnrealTypeFor(typename : string) : string
{
    // Walk through the typedb to find parent types until we find a C++ class
    let type = typedb.GetTypeByName(typename);
    while(type && type.declaredModule && type.supertype)
        type = type.getSuperType();

    if (!type)
        return null;

    return type.name;
}

export function GetCppSymbol(scriptModule : scriptfiles.CCScriptModule, position : Position) : [string, string]
{
    const native = GetCppSymbolInfo(scriptModule, position);
    if (native && native.canNavigateViaUnreal)
    {
        const semantic = scriptModule.getSymbolAtOrBefore(scriptModule.getOffset(position));
        if (native.kind == 'type') return ['', native.symbolName];
        if ([scriptfiles.CCScriptSymbolType.GlobalFunction, scriptfiles.CCScriptSymbolType.GlobalAccessor].includes(semantic.type))
            return ['__' + semantic.container_type, native.symbolName];
        return [native.typeName, native.symbolName];
    }
    let offset = scriptModule.getOffset(position);
    let findSymbol = scriptModule.getSymbolAtOrBefore(offset);
    if (!findSymbol)
        return null;

    switch (findSymbol.type)
    {
        case scriptfiles.CCScriptSymbolType.Typename:
        case scriptfiles.CCScriptSymbolType.Namespace:
        {
            let unrealType = GetUnrealTypeFor(findSymbol.symbol_name);
            if (unrealType)
                return ["", unrealType];
        }
        break;
        case scriptfiles.CCScriptSymbolType.MemberVariable:
        case scriptfiles.CCScriptSymbolType.MemberFunction:
        case scriptfiles.CCScriptSymbolType.GlobalFunction:
        case scriptfiles.CCScriptSymbolType.GlobalVariable:
        case scriptfiles.CCScriptSymbolType.MemberAccessor:
        case scriptfiles.CCScriptSymbolType.GlobalAccessor:
        {
            let unrealType = GetUnrealTypeFor(findSymbol.container_type);
            if (unrealType)
                return [unrealType, findSymbol.symbol_name];
        }
        break;
    }

    return null;
}

/** Native ownership for Rider's in-editor navigation; this query has no editor side effects. */
export function GetCppSymbolInfo(scriptModule : scriptfiles.CCScriptModule, position : Position)
{
    return GetResolvedCppSymbolInfo(scriptModule, position)
        || GetSourceCppSymbolInfo(scriptModule, position);
}

function GetResolvedCppSymbolInfo(scriptModule : scriptfiles.CCScriptModule, position : Position)
{
    const symbol = scriptModule.getSymbolAtOrBefore(scriptModule.getOffset(position));
    if (!symbol) return null;
    if (symbol.type == scriptfiles.CCScriptSymbolType.Typename
        || symbol.type == scriptfiles.CCScriptSymbolType.TemplateBaseType
        || symbol.type == scriptfiles.CCScriptSymbolType.Namespace)
    {
        const type = typedb.LookupType(null, symbol.symbol_name);
        if (type && !type.declaredModule && !type.isPrimitive)
        {
            const name = type.templateBaseType || type.name;
            return { typeName: name, symbolName: name, cppName: name,
                kind: type.isEnum ? 'enum' : 'type', canNavigateViaUnreal: !type.isStruct && !type.isEnum };
        }
        if (symbol.type != scriptfiles.CCScriptSymbolType.Namespace) return null;
        const ns = typedb.LookupNamespace(null, symbol.symbol_name);
        if (!ns || !ns.declarations.some(decl => !decl.declaredModule)) return null;
        return { typeName: '__' + ns.getQualifiedNamespace(), symbolName: ns.name,
            cppName: ns.name, kind: 'namespace', canNavigateViaUnreal: false };
    }
    let symbols: typedb.DBSymbol[];
    let namespace: typedb.DBNamespace = null;
    let type: typedb.DBType = null;
    switch (symbol.type)
    {
        case scriptfiles.CCScriptSymbolType.MemberFunction:
        case scriptfiles.CCScriptSymbolType.MemberVariable:
        case scriptfiles.CCScriptSymbolType.MemberAccessor:
            type = typedb.LookupType(null, symbol.container_type);
            if (!type) return null;
            symbols = type.findSymbols(symbol.symbol_name).filter(Boolean);
            if (symbol.type == scriptfiles.CCScriptSymbolType.MemberAccessor)
            {
                const name = symbol.symbol_name.replace(/^(Get|Set)/, '');
                symbols = [...type.findSymbols('Get' + name), ...type.findSymbols('Set' + name)];
            }
            break;
        case scriptfiles.CCScriptSymbolType.GlobalFunction:
        case scriptfiles.CCScriptSymbolType.GlobalVariable:
        case scriptfiles.CCScriptSymbolType.GlobalAccessor:
            namespace = typedb.LookupNamespace(null, symbol.container_type);
            if (!namespace) return null;
            symbols = namespace.findSymbols(symbol.symbol_name);
            if (symbol.type == scriptfiles.CCScriptSymbolType.GlobalAccessor)
            {
                const name = symbol.symbol_name.replace(/^(Get|Set)/, '');
                symbols = [...namespace.findSymbols('Get' + name), ...namespace.findSymbols('Set' + name)];
            }
            break;
        default:
            return null;
    }
    symbols = CallMethods(scriptModule, symbol, symbols);
    const candidates = symbols.filter(value => value && !value.declaredModule
        && (value instanceof typedb.DBMethod || value instanceof typedb.DBProperty)).map(native => {
        let owner = native.containingType || type;
        const ns = native.namespace || namespace;
        if (owner?.name.startsWith('__')) owner = null; // UE exports static functions as globals.
        if (!owner && ns) owner = typedb.LookupType(null, ns.getQualifiedNamespace());
        const ownerName = owner ? owner.templateBaseType || owner.name : '__' + (ns?.getQualifiedNamespace() || '');
        return { typeName: ownerName, symbolName: native.name,
            cppName: native instanceof typedb.DBMethod ? native.unrealName || native.name : native.name,
            kind: native instanceof typedb.DBMethod ? 'function' : owner?.isEnum ? 'enumValue' : 'property',
            parameterTypes: native instanceof typedb.DBMethod ? native.args.map(arg => arg.typename) : undefined,
            // The UE bridge can only navigate UFunctions and reflected class properties.
            canNavigateViaUnreal: native instanceof typedb.DBMethod ? native.isUFunction
                : !!owner && !owner.isStruct && !owner.isEnum };
    });
    const unique = candidates.filter((value, index) => candidates.findIndex(other =>
        other.typeName == value.typeName && other.cppName == value.cppName && other.kind == value.kind
        && JSON.stringify(other.parameterTypes) == JSON.stringify(value.parameterTypes)) == index);
    if (!unique.length) return null;
    return unique.length == 1 ? unique[0] : { ...unique[0], alternatives: unique.slice(1) };
}

export function GetHover(scriptModule : scriptfiles.CCScriptModule, position : Position) : Hover
{
    if (!scriptModule)
        return null;

    let offset = scriptModule.getOffset(position);
    let findSymbol = scriptModule.getSymbolAt(offset);
    if (!findSymbol)
    {
        // If there's no symbol below the cursor, try to provider a hover for the world under cursor
        let word = GetWordAt(scriptModule, offset);
        if (!word)
            return null;
        return GetWordHover(word);
    }

    switch (findSymbol.type)
    {
        case scriptfiles.CCScriptSymbolType.Typename:
        {
            let dbtype = typedb.GetTypeByName(findSymbol.symbol_name);
            if (dbtype)
                return GetHoverForType(dbtype);
        }
        break;
        case scriptfiles.CCScriptSymbolType.Namespace:
        {
            let namespace = typedb.LookupNamespace(null, findSymbol.symbol_name);
            if (namespace)
                return GetHoverForNamespace(namespace);
        }
        break;
        case scriptfiles.CCScriptSymbolType.LocalVariable:
        case scriptfiles.CCScriptSymbolType.Parameter:
        {
            let scope = scriptModule.getScopeAt(offset);
            while (scope)
            {
                if (!scope.isInFunctionBody())
                    break;

                for (let asvar of scope.variables)
                {
                    if (asvar.name == findSymbol.symbol_name)
                    {
                        return GetHoverForLocalVariable(scope, asvar);
                    }
                }
                scope = scope.parentscope;
            }
        }
        break;
        case scriptfiles.CCScriptSymbolType.MemberFunction:
        {
            let insideType = typedb.GetTypeByName(findSymbol.container_type);
            if (!insideType)
                return null;

            let symbols = insideType.findSymbols(findSymbol.symbol_name);
            let methods = [];

            for (let func of symbols)
            {
                if (func instanceof typedb.DBMethod)
                    methods.push(func);
            }

            if (methods.length > 1)
                parsedcompletion.SortMethodsBasedOnArgumentTypes(methods, scriptModule, findSymbol.end + 2);

            if (methods.length != 0)
                return GetHoverForFunction(scriptModule, findSymbol.end + 2, insideType, methods[0], false);
        }
        break;
        case scriptfiles.CCScriptSymbolType.GlobalFunction:
        {
            let namespace = typedb.LookupNamespace(null, findSymbol.container_type);
            if (!namespace)
                return null;

            let symbols = namespace.findSymbols(findSymbol.symbol_name);
            let methods = [];

            for (let func of symbols)
            {
                if (func instanceof typedb.DBMethod)
                    methods.push(func);
            }

            if (methods.length > 1)
                parsedcompletion.SortMethodsBasedOnArgumentTypes(methods, scriptModule, findSymbol.end + 2);

            if (methods.length != 0)
                return GetHoverForFunction(scriptModule, findSymbol.end + 2, namespace, methods[0], false);
        }
        break;
        case scriptfiles.CCScriptSymbolType.MemberVariable:
        {
            let insideType = typedb.GetTypeByName(findSymbol.container_type);
            if (!insideType)
                return null;

            let sym = insideType.findFirstSymbol(findSymbol.symbol_name, typedb.DBAllowSymbol.Properties);
            if (sym instanceof typedb.DBProperty)
            {
                return GetHoverForProperty(insideType, sym);
            }
        }
        break;
        case scriptfiles.CCScriptSymbolType.GlobalVariable:
        {
            let namespace = typedb.LookupNamespace(null, findSymbol.container_type);
            if (!namespace)
                return null;

            let sym = namespace.findFirstSymbol(findSymbol.symbol_name, typedb.DBAllowSymbol.Properties);
            if (sym instanceof typedb.DBProperty)
            {
                return GetHoverForProperty(namespace, sym);
            }
        }
        break;
        case scriptfiles.CCScriptSymbolType.MemberAccessor:
        {
            let insideType = typedb.GetTypeByName(findSymbol.container_type);
            if (!insideType)
                return null;

            let accessName = findSymbol.symbol_name;
            if (accessName.startsWith("Get") || accessName.startsWith("Set"))
                accessName = accessName.substring(3);

            let dbSymbols = [
                ...insideType.findSymbols("Get"+accessName),
                ...insideType.findSymbols("Set"+accessName),
            ];

            for (let sym of dbSymbols)
            {
                // Find the symbol that has documentation
                if (sym instanceof typedb.DBMethod && sym.findAvailableDocumentation())
                {
                    return GetHoverForFunction(scriptModule, findSymbol.end + 2, insideType, sym, true)
                }
            }

            for (let sym of dbSymbols)
            {
                // Fall back to first symbol
                if (sym instanceof typedb.DBMethod)
                {
                    return GetHoverForFunction(scriptModule, findSymbol.end + 2, insideType, sym, true)
                }
            }
        }
        break;
        case scriptfiles.CCScriptSymbolType.GlobalAccessor:
        {
            let namespace = typedb.LookupNamespace(null, findSymbol.container_type);
            if (!namespace)
                return null;

            let accessName = findSymbol.symbol_name;
            if (accessName.startsWith("Get") || accessName.startsWith("Set"))
                accessName = accessName.substring(3);

            let dbSymbols = [
                ...namespace.findSymbols("Get"+accessName),
                ...namespace.findSymbols("Set"+accessName),
            ];

            for (let sym of dbSymbols)
            {
                // Find the symbol that has documentation
                if (sym instanceof typedb.DBMethod && sym.findAvailableDocumentation())
                {
                    return GetHoverForFunction(scriptModule, findSymbol.end + 2, namespace, sym, true)
                }
            }

            for (let sym of dbSymbols)
            {
                // Fall back to first symbol
                if (sym instanceof typedb.DBMethod)
                {
                    return GetHoverForFunction(scriptModule, findSymbol.end + 2, namespace, sym, true)
                }
            }
        }
        break;
        case scriptfiles.CCScriptSymbolType.AccessSpecifier:
            return <Hover> {contents: <MarkupContent> {
                kind: "markdown",
                value: `Access specifier \`${findSymbol.symbol_name}\` restricts which other classes this can be used from`,
            }};
        break;
    }
}

function IsIdentifierValid(content : string, index : number)
{
    let charCode = content.charCodeAt(index);
    if (charCode > 47 && charCode < 58)
        return true;
    if (charCode > 64 && charCode < 91)
        return true;
    if (charCode > 96 && charCode < 123)
        return true;
    if (charCode == 95)
        return true;
    return false;
}

function GetWordAt(scriptModule : scriptfiles.CCScriptModule, offset : number) : string
{
    let startOffset = offset;
    while (startOffset > 0)
    {
        if (!IsIdentifierValid(scriptModule.content, startOffset))
        {
            startOffset += 1;
            break;
        }
        startOffset -= 1;
    }

    let endOffset = offset+1;
    while (endOffset > 0)
    {
        if (!IsIdentifierValid(scriptModule.content, endOffset))
            break;
        endOffset += 1;
    }

    if (startOffset < endOffset)
        return scriptModule.content.substring(startOffset, endOffset);
    return null;
}

function GetWordHover(word : string) : Hover
{
    if (!word)
        return;

    let specifier_lists = [
        specifiers.CCScriptPropertySpecifiers,
        specifiers.CCScriptClassSpecifiers,
        specifiers.CCScriptFunctionSpecifiers,
        specifiers.CCScriptStructSpecifiers,
    ];

    if (scriptfiles.GetScriptSettings().useCCScriptHaze)
    {
        specifier_lists.push(specifiers.CCScriptPropertySpecifiers_HAZE);
        specifier_lists.push(specifiers.CCScriptFunctionSpecifiers_HAZE);
    }
    else
    {
        specifier_lists.push(specifiers.CCScriptPropertySpecifiers_NO_HAZE);
        specifier_lists.push(specifiers.CCScriptFunctionSpecifiers_NO_HAZE);
    }

    let subspecifier_lists = [
        specifiers.CCScriptPropertySubSpecifiers,
        specifiers.CCScriptClassSubSpecifiers,
        specifiers.CCScriptFunctionSubSpecifiers,
        specifiers.CCScriptStructSubSpecifiers,
    ];

    for (let sublist of subspecifier_lists)
    {
        for (let subspec in sublist)
            specifier_lists.push(sublist[subspec]);
    }

    let documentation = null;
    for (let speclist of specifier_lists)
    {
        if (word in speclist)
        {
            documentation = speclist[word];
            break;
        }
    }

    if (documentation)
    {
        return <Hover> {contents: <MarkupContent> {
            kind: "markdown",
            value: documentation,
        }};
    }
    return null;
}

function FormatHoverDocumentation(doc : string) : string
{
    if (doc)
    {
        let outDoc = "*";
        outDoc += doc.replace(/\s*\r?\n\s*/g,"*\n\n*");
        outDoc += "*\n\n";
        return outDoc;
    }
    return "";
}

function GetHoverForType(hoveredType : typedb.DBType) : Hover
{
    if (hoveredType.isPrimitive)
        return null;

    let hover = "";
    hover += FormatHoverDocumentation(hoveredType.documentation);
    hover += "```ccscript_snippet\n";
    if (hoveredType.isEnum)
    {
        hover += "enum "+hoveredType.name;
    }
    else if (hoveredType.isDelegate)
    {
        hover += "delegate ";
        let mth = hoveredType.getMethod("ExecuteIfBound");
        if (mth)
            hover += mth.format(null, false, false, hoveredType.name);
        else
            hover += hoveredType.name;
    }
    else if (hoveredType.isEvent)
    {
        hover += "event ";
        let mth = hoveredType.getMethod("Broadcast");
        if (mth)
            hover += mth.format(null, false, false, hoveredType.name);
        else
            hover += hoveredType.name;
    }
    else
    {
        if (hoveredType.isStruct)
            hover += "struct ";
        else
            hover += "class ";

        hover += hoveredType.name;
        if (hoveredType.supertype)
            hover += " : "+hoveredType.supertype;
        else if (hoveredType.unrealsuper)
            hover += " : "+hoveredType.unrealsuper;
    }

    hover += "\n```";
    return <Hover> {contents: <MarkupContent> {
        kind: "markdown",
        value: hover,
    }};
}

function GetHoverForNamespace(hoveredNamespace : typedb.DBNamespace) : Hover
{
    let hover = "";
    hover += FormatHoverDocumentation(hoveredNamespace.documentation);
    hover += "```ccscript_snippet\n";
    hover += "namespace "+hoveredNamespace.name;

    hover += "\n```";
    return <Hover> {contents: <MarkupContent> {
        kind: "markdown",
        value: hover,
    }};
}

function GetHoverForLocalVariable(scope : scriptfiles.CCScriptScope, asvar : scriptfiles.CCScriptVariable) : Hover
{
    let hover = "";
    if(asvar.documentation)
        hover += FormatHoverDocumentation(asvar.documentation);

    hover += "```ccscript_snippet\n"+asvar.typename+" "+asvar.name+"\n```";
    return <Hover> {contents: <MarkupContent> {
        kind: "markdown",
        value: hover,
    }};
}

function GetHoverForProperty(type : typedb.DBType | typedb.DBNamespace, prop : typedb.DBProperty) : Hover
{
    let prefix = null;
    if(type instanceof typedb.DBNamespace)
    {
        if (!type.isRootNamespace())
            prefix = type.getQualifiedNamespace()+"::";
    }

    let hover = "";
    hover += FormatPropertyDocumentation(prop.documentation);
    hover += "```ccscript_snippet\n"+prop.format(prefix)+"\n```";

    return <Hover> {contents: <MarkupContent> {
        kind: "markdown",
        value: hover,
    }};
}

function GetHoverForFunction(scriptModule : scriptfiles.CCScriptModule, offset : number, type : typedb.DBType | typedb.DBNamespace, func : typedb.DBMethod, isAccessor : boolean) : Hover
{
    let prefix = "";
    let suffix = "";
    if (func.isMixin && func.args && func.args.length != 0)
    {
        prefix = func.args[0].typename+".";
        suffix = " mixin";
    }
    else if (type instanceof typedb.DBNamespace)
    {
        if (!type.isRootNamespace())
            prefix = type.getQualifiedNamespace()+"::";
    }
    else
    {
        prefix = type.name+".";
    }

    let hover = "";

    let doc = func.findAvailableDocumentation();
    if (doc)
        hover += FormatFunctionDocumentation(doc, func);

    let determineType : typedb.DBType = null;
    if (func.determinesOutputTypeArgumentIndex != -1)
        determineType = parsedcompletion.GetDetermineTypeFromArguments(scriptModule, offset, func.determinesOutputTypeArgumentIndex);

    if (isAccessor)
    {
        if (func.name.startsWith("Get"))
            hover += "```ccscript_snippet\n"+func.returnType+" "+prefix+func.name.substring(3)+"\n```";
        else if (func.args && func.args.length > 0)
            hover += "```ccscript_snippet\n"+func.args[0].typename+" "+prefix+func.name.substring(3)+"\n```";
    }
    else
    {
        hover += "```ccscript_snippet\n"+func.format(prefix, func.isMixin, false, null, determineType)+suffix+"\n```";
    }

    return <Hover> {contents: <MarkupContent> {
        kind: "markdown",
        value: hover,
    }};
}

export function DocumentSymbols(scriptModule : scriptfiles.CCScriptModule) : DocumentSymbol[]
{
    let symbols = new Array<DocumentSymbol>();
    if (!scriptModule)
        return symbols;

    AddScopeSymbols(scriptModule, scriptModule.rootscope, symbols);
    return symbols;
}

function AddScopeSymbols(scriptModule : scriptfiles.CCScriptModule, scope : scriptfiles.CCScriptScope, symbols: Array<DocumentSymbol>)
{
    if (!scope)
        return;
    if (scope.scopetype == scriptfiles.CCScriptScopeType.Class
        || scope.scopetype == scriptfiles.CCScriptScopeType.Global
        || scope.scopetype == scriptfiles.CCScriptScopeType.Namespace
        || scope.scopetype == scriptfiles.CCScriptScopeType.Enum
        )
    {
        let varKind : SymbolKind = SymbolKind.Variable;

        if (scope.scopetype == scriptfiles.CCScriptScopeType.Class
            || scope.scopetype == scriptfiles.CCScriptScopeType.Enum)
        {
            let dbtype = scope.getDatabaseType();
            if (dbtype)
            {
                let scopeSymbol = <DocumentSymbol> {};
                if (dbtype.moduleScopeEnd != -1)
                    scopeSymbol.range = scriptModule.getRange(dbtype.moduleOffset, dbtype.moduleScopeEnd);
                else if (dbtype.moduleOffsetEnd != -1)
                    scopeSymbol.selectionRange = scriptModule.getRange(dbtype.moduleOffset, dbtype.moduleOffsetEnd);
                else
                    scopeSymbol.range = scriptModule.getRange(dbtype.moduleOffset, dbtype.moduleOffset);

                if (dbtype.moduleOffsetEnd != -1)
                    scopeSymbol.selectionRange = scriptModule.getRange(dbtype.moduleOffset, dbtype.moduleOffsetEnd);
                else
                    scopeSymbol.selectionRange = scriptModule.getRange(dbtype.moduleOffset, dbtype.moduleOffset);

                scopeSymbol.name = dbtype.name
                if (scope.scopetype == scriptfiles.CCScriptScopeType.Enum)
                {
                    scopeSymbol.kind = SymbolKind.Enum;
                    varKind = SymbolKind.EnumMember;
                }
                else
                {
                    scopeSymbol.kind = SymbolKind.Class;
                    if (dbtype.isStruct)
                        scopeSymbol.kind = SymbolKind.Struct;
                }

                scopeSymbol.children = new Array<DocumentSymbol>();

                symbols.push(scopeSymbol);
                symbols = scopeSymbol.children;
            }
        }
        else if (scope.scopetype == scriptfiles.CCScriptScopeType.Namespace)
        {
            let namespace = scope.getNamespace();
            if (namespace && scope.previous instanceof scriptfiles.CCScriptStatement && scope.previous.ast
                && scope.previous.ast.type == scriptfiles.node_types.NamespaceDefinition)
            {
                let nsdef = scope.previous.ast;

                let scopeSymbol = <DocumentSymbol> {};
                scopeSymbol.range = scriptModule.getRange(scope.start_offset, scope.end_offset);
                scopeSymbol.kind = SymbolKind.Namespace;
                scopeSymbol.selectionRange = scriptModule.getRange(scope.previous.start_offset + nsdef.name.start, scope.previous.start_offset + nsdef.name.end);
                scopeSymbol.name = namespace.name;
                scopeSymbol.children = new Array<DocumentSymbol>();

                symbols.push(scopeSymbol);
                symbols = scopeSymbol.children;
            }
        }

        for (let classVar of scope.variables)
        {
            if (classVar.isArgument)
                continue;

            let signature = classVar.typename;
            if (classVar.accessSpecifier)
                signature = "access:"+classVar.accessSpecifier.name+" "+signature;
            else if (classVar.isPrivate)
                signature = "private "+signature;
            else if (classVar.isProtected)
                signature = "protected "+signature;

            symbols.push({
                name : classVar.name,
                kind : varKind,
                detail : signature,
                range : scriptModule.getRange(classVar.start_offset_name, classVar.end_offset_name),
                selectionRange : scriptModule.getRange(classVar.start_offset_name, classVar.end_offset_name),
            });
        }
    }

    let scopeFunc = scope.getDatabaseFunction();
    if (scopeFunc)
    {
        let scopeSymbol = <DocumentSymbol> {
            name : scopeFunc.name,
        };

        if (scopeFunc.args.length != 0)
            scopeSymbol.name += "(…)";
        else
            scopeSymbol.name += "()";

        if (scopeFunc.accessSpecifier)
            scopeSymbol.detail = "access:"+scopeFunc.accessSpecifier.name;
        else if (scopeFunc.isPrivate)
            scopeSymbol.detail = "private";
        else if (scopeFunc.isProtected)
            scopeSymbol.detail = "protected";

        if (scopeFunc.moduleScopeEnd != -1)
            scopeSymbol.range = scriptModule.getRange(scopeFunc.moduleOffset, scopeFunc.moduleScopeEnd);
        else if (scopeFunc.moduleOffsetEnd != -1)
            scopeSymbol.range = scriptModule.getRange(scopeFunc.moduleOffset, scopeFunc.moduleOffsetEnd);
        else
            scopeSymbol.range = scriptModule.getRange(scopeFunc.moduleOffset, scopeFunc.moduleOffset);

        if (scopeFunc.moduleOffsetEnd != -1)
            scopeSymbol.selectionRange = scriptModule.getRange(scopeFunc.moduleOffset, scopeFunc.moduleOffsetEnd);
        else
            scopeSymbol.selectionRange = scriptModule.getRange(scopeFunc.moduleOffset, scopeFunc.moduleOffset);

        if (scope.scopetype == scriptfiles.CCScriptScopeType.Function)
        {
            if (scope.parentscope && scope.parentscope.scopetype == scriptfiles.CCScriptScopeType.Class)
                scopeSymbol.kind = SymbolKind.Method;
            else
                scopeSymbol.kind = SymbolKind.Function;

            symbols.push(scopeSymbol);
        }
    }
    else
    {
        for (let subscope of scope.scopes)
            AddScopeSymbols(scriptModule, subscope, symbols);
    }
}

export function WorkspaceSymbols( query : string ) : WorkspaceSymbol[]
{
    let symbols = new Array<WorkspaceSymbol>();

    // Always ignore case for queries
    query = query.toLowerCase();

    // This is intentional, we don't send anything when there's no query because it's way too slow
    if (query.length == 0)
        return symbols;

    // We never match for members unless we've typed a longer query string, to improve performance.
    // The vscode filtering on all this stuff is also incredibly bad, so this isn't a very useful usecase anyway.
    let matchMembers = query.length >= 5;

    for (let [_, dbtype] of typedb.GetAllTypesById())
    {
        if (!dbtype.declaredModule)
            continue;

        let scriptModule = scriptfiles.GetModule(dbtype.declaredModule);
        if (!scriptModule)
            continue;

        let displayTypename = dbtype.getDisplayName();
        let qualifiedTypename = dbtype.getQualifiedTypenameInNamespace(null);

        let typeIsMatching = displayTypename.toLowerCase().indexOf(query) != -1;
        if (typeIsMatching)
        {
            let symbol = <WorkspaceSymbol> {
                name: qualifiedTypename,
            };

            symbol.location = {uri: scriptModule.displayUri};

            if (dbtype.isEnum)
                symbol.kind = SymbolKind.Enum;
            else
                symbol.kind = SymbolKind.Class;

            symbol.data = qualifiedTypename;
            symbols.push(symbol);
        }

        if (matchMembers)
        {
            let memberPrefix = qualifiedTypename;
            if (dbtype.isEnum)
                memberPrefix += "::";
            else
                memberPrefix += ".";

            dbtype.forEachSymbol(function (sym : typedb.DBSymbol)
            {
                if (sym instanceof typedb.DBMethod)
                {
                    let dbfunc = sym;
                    if (dbfunc.isAutoGenerated)
                        return;
                    let funcIsMatching = dbfunc.name.toLowerCase().indexOf(query) != -1;
                    if (!funcIsMatching && !typeIsMatching)
                        return;

                    let symbol = <WorkspaceSymbol> {};
                    if (dbfunc.args && dbfunc.args.length != 0)
                        symbol.name = memberPrefix+dbfunc.name+"(…)";
                    else
                        symbol.name = memberPrefix+dbfunc.name+"()";

                    symbol.data = [qualifiedTypename, dbfunc.name, dbfunc.id];
                    symbol.location = {uri: scriptModule.displayUri};

                    if (dbfunc.isBlueprintEvent)
                        symbol.kind = SymbolKind.Event;
                    else
                        symbol.kind = SymbolKind.Method;
                    symbol.containerName = displayTypename;

                    symbols.push(symbol);
                }
                else if (sym instanceof typedb.DBProperty)
                {
                    let dbprop = sym;
                    if (dbprop.isAutoGenerated)
                        return;
                    let propIsMatching = dbprop.name.toLowerCase().indexOf(query) != -1;
                    if (!propIsMatching && !typeIsMatching)
                        return;

                    let symbol = <WorkspaceSymbol> {};
                    symbol.name = memberPrefix+dbprop.name;
                    symbol.data = [qualifiedTypename, dbprop.name];
                    symbol.location = {uri: scriptModule.displayUri};

                    symbol.kind = SymbolKind.Field;
                    symbol.containerName = displayTypename;

                    symbols.push(symbol);
                }
            }, false);
        }
    }

    for (let [_, namespace] of typedb.GetAllNamespaces())
    {
        let displayName = namespace.name;
        let qualifiedName = namespace.getQualifiedNamespace();
        let typeIsMatching = false;

        if (!namespace.isRootNamespace())
        {
            let scriptDecl = namespace.getFirstScriptDeclaration();
            if (!scriptDecl)
            {
                if (!namespace.declarations.some(decl => decl.declaredModule != null))
                    continue;
                typeIsMatching = displayName.toLowerCase().indexOf(query) != -1;
            }
            else
            {
                let scriptModule = scriptfiles.GetModule(scriptDecl.declaredModule);
                if (!scriptModule)
                    continue;

                typeIsMatching = displayName.toLowerCase().indexOf(query) != -1;
                if (typeIsMatching && !namespace.isShadowingType())
                {
                    let symbol = <WorkspaceSymbol> {
                        name: qualifiedName,
                    };

                    symbol.location = {uri: scriptModule.displayUri};
                    symbol.kind = SymbolKind.Namespace;
                    symbol.data = namespace.getQualifiedNamespace();

                    symbols.push(symbol);
                }
            }
        }

        if (matchMembers)
        {
            let memberPrefix = qualifiedName;
            if (memberPrefix.length != 0)
                memberPrefix += "::";

            namespace.forEachSymbol(
                function (dbsym : typedb.DBSymbol)
                {
                    if (!dbsym.declaredModule)
                        return;

                    if (dbsym instanceof typedb.DBMethod)
                    {
                        if (dbsym.isAutoGenerated)
                            return;
                        let dbfunc = dbsym;
                        if (dbfunc.isAutoGenerated)
                            return;
                        let funcIsMatching = dbfunc.name.toLowerCase().indexOf(query) != -1;
                        if (!funcIsMatching && !typeIsMatching)
                            return;
                        let symbolModule = scriptfiles.GetModule(dbsym.declaredModule);
                        if (!symbolModule)
                            return;

                        let symbol = <WorkspaceSymbol> {};
                        if (dbfunc.args && dbfunc.args.length != 0)
                            symbol.name = memberPrefix+dbfunc.name+"(…)";
                        else
                            symbol.name = memberPrefix+dbfunc.name+"()";

                        symbol.data = [namespace.getQualifiedNamespace(), dbfunc.name, dbfunc.id];
                        symbol.location = {uri: symbolModule.displayUri};

                        if (dbfunc.isBlueprintEvent)
                            symbol.kind = SymbolKind.Event;
                        else
                            symbol.kind = SymbolKind.Method;
                        symbol.containerName = qualifiedName;

                        symbols.push(symbol);
                    }
                    else if (dbsym instanceof typedb.DBProperty)
                    {
                        if (dbsym.isAutoGenerated)
                            return;
                        let dbprop = dbsym;
                        if (dbprop.isAutoGenerated)
                            return;
                        let propIsMatching = dbprop.name.toLowerCase().indexOf(query) != -1;
                        if (!propIsMatching && !typeIsMatching)
                            return;
                        let symbolModule = scriptfiles.GetModule(dbsym.declaredModule);
                        if (!symbolModule)
                            return;

                        let symbol = <WorkspaceSymbol> {};
                        symbol.name = memberPrefix+dbprop.name;
                        symbol.data = [namespace.getQualifiedNamespace(), dbprop.name];
                        symbol.location = {uri: symbolModule.displayUri};

                        symbol.kind = SymbolKind.Field;
                        symbol.containerName = qualifiedName;

                        symbols.push(symbol);
                    }
                });
        }
    }

    return symbols;
}

export function ResolveWorkspaceSymbol(symbol : WorkspaceSymbol) : WorkspaceSymbol
{
    if (typeof symbol.data === "string")
    {
        {
            let dbtype = typedb.GetTypeByName(symbol.data);
            if (dbtype && dbtype.declaredModule)
            {
                let scriptModule = scriptfiles.GetModule(dbtype.declaredModule);
                if (!scriptModule)
                    return;

                if (dbtype.moduleScopeStart != -1)
                    symbol.location = scriptModule.getLocationRange(dbtype.moduleOffset, dbtype.moduleScopeEnd);
                else
                    symbol.location = scriptModule.getLocation(dbtype.moduleOffset);
                return symbol;
            }
        }

        {
            let namespace = typedb.LookupNamespace(null, symbol.data);
            if (namespace)
            {
                let scriptDecl = namespace.getFirstScriptDeclaration();
                if (scriptDecl)
                {
                    let scriptModule = scriptfiles.GetModule(scriptDecl.declaredModule);
                    if (!scriptModule)
                        return;

                    if (scriptDecl.scopeOffsetStart != -1)
                        symbol.location = scriptModule.getLocationRange(scriptDecl.scopeOffsetStart, scriptDecl.scopeOffsetEnd);
                    else
                        symbol.location = scriptModule.getLocation(scriptDecl.declaredOffset);
                    return symbol;
                }
            }
        }
    }
    else
    {
        {
            let dbtype = typedb.GetTypeByName(symbol.data[0]);
            if (dbtype && dbtype.declaredModule)
            {
                let scriptModule = scriptfiles.GetModule(dbtype.declaredModule);
                if (!scriptModule)
                    return;

                let allSymbols = dbtype.findSymbols(symbol.data[1]);
                let subSymbol : typedb.DBSymbol = null;
                for (let checkSymbol of allSymbols)
                {
                    if (checkSymbol instanceof typedb.DBMethod)
                    {
                        if (symbol.data.length < 3 || checkSymbol.id == symbol.data[2])
                        {
                            subSymbol = checkSymbol;
                            break;
                        }
                    }
                    else
                    {
                        subSymbol = checkSymbol;
                        break;
                    }
                }

                if (subSymbol)
                {
                    if (subSymbol instanceof typedb.DBMethod)
                    {
                        if (subSymbol.moduleScopeStart != -1)
                            symbol.location = scriptModule.getLocationRange(subSymbol.moduleOffset, subSymbol.moduleScopeEnd);
                        else
                            symbol.location = scriptModule.getLocation(subSymbol.moduleOffset);
                    }
                    else if (subSymbol instanceof typedb.DBProperty)
                    {
                        symbol.location = scriptModule.getLocation(subSymbol.moduleOffset);
                    }
                    return symbol;
                }
            }
        }

        {
            let namespace = typedb.LookupNamespace(null, symbol.data[0]);
            if (namespace)
            {
                let allSymbols = namespace.findSymbols(symbol.data[1]);
                let subSymbol : typedb.DBSymbol = null;
                for (let checkSymbol of allSymbols)
                {
                    if (!checkSymbol.declaredModule)
                        continue;

                    if (checkSymbol instanceof typedb.DBMethod)
                    {
                        if (symbol.data.length < 3 || checkSymbol.id == symbol.data[2])
                        {
                            subSymbol = checkSymbol;
                            break;
                        }
                    }
                    else
                    {
                        subSymbol = checkSymbol;
                        break;
                    }
                }

                if (subSymbol)
                {
                    let symbolModule = scriptfiles.GetModule(subSymbol.declaredModule);
                    if (symbolModule)
                    {
                        if (subSymbol instanceof typedb.DBMethod)
                        {
                            if (subSymbol.moduleScopeStart != -1)
                                symbol.location = symbolModule.getLocationRange(subSymbol.moduleOffset, subSymbol.moduleScopeEnd);
                            else
                                symbol.location = symbolModule.getLocation(subSymbol.moduleOffset);
                        }
                        else if (subSymbol instanceof typedb.DBProperty)
                        {
                            symbol.location = symbolModule.getLocation(subSymbol.moduleOffset);
                        }
                        return symbol;
                    }
                }
            }
        }
    }

    return symbol;
}
