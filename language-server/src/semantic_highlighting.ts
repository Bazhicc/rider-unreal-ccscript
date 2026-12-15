import * as typedb from './database';
import * as scriptfiles from './ccscript_parser';

import { Range, Position, Location, SemanticTokens, SemanticTokensBuilder, SemanticTokensDelta } from "vscode-languageserver";

export let SemanticTypes : any = {};
export let SemanticTypeList : Array<string> = [
    "namespace", "template_base_type", "parameter",
    "local_variable", "member_variable", "member_accessor", "global_variable",
    "global_accessor", "member_function", "global_function", "unknown_error",
    "typename", "typename_actor", "typename_component", "typename_struct", "typename_event",
    "typename_delegate", "typename_primitive", "access_specifier",
    "typename_enum", "enum_constant", "struct_member_variable", "struct_member_accessor", "overloaded_operator"
];

for (let i = 0, Count = SemanticTypeList.length; i < Count; ++i)
    SemanticTypes[SemanticTypeList[i]] = i;

let PrevTokens : SemanticTokens = null;
export function HighlightSymbols(scriptModule : scriptfiles.CCScriptModule) : SemanticTokens
{
    let builder = new SemanticTokensBuilder();
    BuildSymbols(scriptModule, builder);

    let tokens = builder.build();
    PrevTokens = tokens;
    return tokens;
}

export function HighlightSymbolsDelta(scriptModule : scriptfiles.CCScriptModule, previousId : string = null) : SemanticTokens | SemanticTokensDelta
{
    let builder = new SemanticTokensBuilder();
    BuildSymbols(scriptModule, builder);
    let newTokens = builder.build();
    return newTokens;

    // If the new tokens are identical to the previous ones, don't bother sending them
    if (previousId && PrevTokens.resultId == previousId)
    {
        let identicalToPrevious = true;
        if (PrevTokens.data.length != newTokens.data.length)
        {
            identicalToPrevious = false;
        }
        else
        {
            for (let i = 0; i < newTokens.data.length; ++i)
            {
                if (PrevTokens.data[i] != newTokens.data[i])
                {
                    identicalToPrevious = false;
                    break;
                }
            }
        }

        if (identicalToPrevious)
        {
            return <SemanticTokensDelta> {
                edits: [],
                resultId: newTokens.resultId,
            };
        }
    }

    PrevTokens = newTokens;
    return newTokens;
}

function BuildSymbols(scriptModule : scriptfiles.CCScriptModule, builder : SemanticTokensBuilder)
{
    for (let symbol of scriptModule.semanticSymbols)
    {
        if (symbol.noColor)
            continue;

        let pos = scriptModule.getPosition(symbol.start);
        let length = symbol.end - symbol.start;

        let type = -1;
        if (symbol.type == scriptfiles.CCScriptSymbolType.Typename
            || symbol.type == scriptfiles.CCScriptSymbolType.Namespace)
        {
            let symName = symbol.symbol_name;
            let classification = typedb.DBTypeClassification.Other;
            let isEnum = false;

            if (symbol.type == scriptfiles.CCScriptSymbolType.Typename)
            {
                let dbtype = typedb.GetTypeByName(symbol.symbol_name);
                if (dbtype)
                {
                    classification = dbtype.getTypeClassification();
                    isEnum = dbtype.isEnum;
                }
            }
            else if (symbol.type == scriptfiles.CCScriptSymbolType.Namespace)
            {
                let namespace = typedb.LookupNamespace(null, symbol.symbol_name);
                if (namespace)
                {
                    let dbtype = namespace.getShadowedType();
                    if (dbtype)
                    {
                        classification = dbtype.getTypeClassification();
                        isEnum = dbtype.isEnum;
                    }
                }
            }
            else if (symbol.symbol_name == "auto")
            {
                classification = typedb.DBTypeClassification.Primitive;
            }

            if (isEnum)
                type = SemanticTypes.typename_enum;
            else switch (classification)
            {
                case typedb.DBTypeClassification.Component:
                    type = SemanticTypes.typename_component;
                break;
                case typedb.DBTypeClassification.Actor:
                    type = SemanticTypes.typename_actor;
                break;
                case typedb.DBTypeClassification.Struct:
                    type = SemanticTypes.typename_struct;
                break;
                case typedb.DBTypeClassification.Event:
                    type = SemanticTypes.typename_event;
                break;
                case typedb.DBTypeClassification.Delegate:
                    type = SemanticTypes.typename_delegate;
                break;
                case typedb.DBTypeClassification.Primitive:
                    type = SemanticTypes.typename_primitive;
                break;
                case typedb.DBTypeClassification.Other:
                default:
                    if (symbol.type == scriptfiles.CCScriptSymbolType.Namespace)
                        type = SemanticTypes.namespace;
                    else
                        type = SemanticTypes.typename;
                break;
            }
        }
        else switch (symbol.type)
        {
            case scriptfiles.CCScriptSymbolType.UnknownError:
                type = SemanticTypes.unknown_error;
            break;
            case scriptfiles.CCScriptSymbolType.TemplateBaseType:
                type = SemanticTypes.template_base_type;
            break;
            case scriptfiles.CCScriptSymbolType.Parameter:
                type = SemanticTypes.parameter;
            break;
            case scriptfiles.CCScriptSymbolType.LocalVariable:
                type = SemanticTypes.local_variable;
            break;
            case scriptfiles.CCScriptSymbolType.MemberVariable:
            {
                const owner = typedb.GetTypeByName(symbol.container_type);
                type = owner?.isEnum ? SemanticTypes.enum_constant
                    : owner?.isStruct ? SemanticTypes.struct_member_variable : SemanticTypes.member_variable;
            }
            break;
            case scriptfiles.CCScriptSymbolType.MemberAccessor:
                type = typedb.GetTypeByName(symbol.container_type)?.isStruct
                    ? SemanticTypes.struct_member_accessor : SemanticTypes.member_accessor;
            break;
            case scriptfiles.CCScriptSymbolType.GlobalVariable:
                type = SemanticTypes.global_variable;
            break;
            case scriptfiles.CCScriptSymbolType.GlobalAccessor:
                type = SemanticTypes.global_accessor;
            break;
            case scriptfiles.CCScriptSymbolType.MemberFunction:
                type = SemanticTypes.member_function;
            break;
            case scriptfiles.CCScriptSymbolType.GlobalFunction:
                type = SemanticTypes.global_function;
            break;
            case scriptfiles.CCScriptSymbolType.AccessSpecifier:
                type = SemanticTypes.access_specifier;
            break;
        }

        if (type == -1)
            continue;

        let modifiers = 0;
        builder.push(pos.line, pos.character, length, type, modifiers);
    }
    for (const [start, end] of scriptModule.semanticOperators)
    {
        const pos = scriptModule.getPosition(start);
        builder.push(pos.line, pos.character, end - start, SemanticTypes.overloaded_operator, 0);
    }
}
