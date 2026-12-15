import * as scriptfiles from './ccscript_parser';

import { Range, Position, Location, DocumentHighlight, DocumentHighlightKind } from "vscode-languageserver";

export function HighlightOccurances(uri : string, position : Position) : Array<DocumentHighlight>
{
    let matches = new Array<DocumentHighlight>();

    // Find the symbol that is at the specified location in the document
    let scriptModule = scriptfiles.GetModuleByUri(uri);
    if (!scriptModule)
        return null;

    // Make sure the module is parsed and resolved
    scriptfiles.LoadAndParseModule(scriptModule);
    scriptfiles.PostProcessModuleTypes(scriptModule);
    scriptfiles.ResolveModule(scriptModule);

    let offset = scriptModule.getOffset(position);
    let findSymbol = scriptModule.getSymbolAtOrBefore(offset);
    if (!findSymbol)
        return null;

    // Unknown symbols cannot be highlighted
    if (findSymbol.type == scriptfiles.CCScriptSymbolType.UnknownError)
        return null;

    let scopeLimited = false;
    if (findSymbol.type == scriptfiles.CCScriptSymbolType.LocalVariable)
        scopeLimited = true;
    else if (findSymbol.type == scriptfiles.CCScriptSymbolType.Parameter)
        scopeLimited = true;

    let declaredScope : scriptfiles.CCScriptScope = null;

    if (scopeLimited)
    {
        declaredScope = scriptModule.getScopeDeclaringLocalSymbol(findSymbol);
        if (!declaredScope)
            return null;
    }

    // Find all symbols in the file that match
    for (let symbol of scriptModule.semanticSymbols)
    {
        if (symbol.type != findSymbol.type)
            continue;
        if (symbol.container_type != findSymbol.container_type)
            continue;
        if (symbol.symbol_name != findSymbol.symbol_name)
            continue;

        // Need to check if the symbol is in our scope or one of our parent scopes
        if (scopeLimited)
        {
            if (symbol.start >= declaredScope.end_offset)
                continue;
            if (symbol.end < declaredScope.start_offset)
                continue;
        }

        let highlight = DocumentHighlight.create(
            scriptModule.getRange(symbol.start, symbol.end),
            symbol.isWriteAccess ? DocumentHighlightKind.Write : DocumentHighlightKind.Read
        );
        matches.push(highlight);
    }

    return matches;
}