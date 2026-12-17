'use strict';

import {
    IPCMessageReader, IPCMessageWriter, createConnection, Connection, TextDocuments,
    Diagnostic, DiagnosticSeverity, InitializeResult, TextDocumentPositionParams, CompletionItem,
    CompletionItemKind, SignatureHelp, Hover, DocumentSymbolParams, SymbolInformation,
    WorkspaceSymbolParams, Definition, ExecuteCommandParams, VersionedTextDocumentIdentifier, Location,
    TextDocumentSyncKind, SemanticTokensOptions, SemanticTokensLegend,
    SemanticTokensParams, SemanticTokens, SemanticTokensBuilder, ReferenceOptions, ReferenceParams,
    CodeLens, CodeLensParams, DocumentHighlight, DocumentHighlightKind, DocumentHighlightParams, DidOpenTextDocumentParams,
    RenameParams, WorkspaceEdit, ResponseError, PrepareRenameParams, Range, Position, Command, SemanticTokensDeltaParams,
    SemanticTokensDelta, TextDocumentItem,
    CodeActionParams,
    CodeAction,
    DidCloseTextDocumentParams,
    FileChangeType,
    DidChangeConfigurationParams, TextEdit,
    DocumentColorRegistrationOptions, DocumentColorParams, ColorInformation,
    ColorPresentationParams, ColorPresentation,
    TypeHierarchyItem, TypeHierarchyPrepareParams,
    TypeHierarchySupertypesParams, TypeHierarchySubtypesParams,
    WorkspaceSymbol, DocumentSymbol,
    InlayHint, InlayHintParams,
    InlineValue, InlineValueParams, WorkspaceFolder,
} from 'vscode-languageserver/node';
import { TextDocument, TextDocumentContentChangeEvent } from 'vscode-languageserver-textdocument';

import { Socket } from 'net';
import { pathToFileURL } from 'url';
import { URI } from 'vscode-uri'

import * as scriptfiles from './ccscript_parser';
import * as parsedcompletion from './parsed_completion';
import * as typedb from './database';
import * as scriptreferences from './references';
import { FindNativeReferences } from './native_references';
import * as scriptoccurances from './highlight_occurances';
import * as scriptsemantics from './semantic_highlighting';
import * as scriptsymbols from './symbols';
import * as scriptdiagnostics from './ls_diagnostics';
import * as scriptlenses from './code_lenses';
import * as scriptactions from './code_actions';
import * as generatedcode from './generated_code';
import * as assets from './assets';
import * as inlayhints from './inlay_hints';
import * as inlinevalues from './inline_values';
import * as colorpicker from './color_picker';
import * as typehierarchy from './type_hierarchy';
import * as api_docs from './api_docs';
import { mergeClientSettings } from './client_settings';
import { foldingRanges, selectionRanges } from './editor_structure';
import * as fs from 'fs';
import * as path from 'node:path';
import { ScriptRoot, scriptRoots, moduleName, ownerNamespace, findNativeApiSnapshot, scriptGlob, suffix, templateSuffix } from '../../shared/scripts';
import { loadNativeApiSnapshot } from './api_snapshot';
import {glob, IOptions} from 'glob';

import {
    Message, MessageType, readMessages, buildGoTo,
    buildDisconnect, buildOpenAssets, buildCreateBlueprint
} from './unreal-buffers';

// Create a connection for the server.
//
// If we have a Node IPC send function available, use that, otherwise use stdio
// to be used as a standalone lsp client.
const ipcSendAvailble = typeof process.send === 'function';
let connection: Connection = ipcSendAvailble
    ? createConnection(new IPCMessageReader(process), new IPCMessageWriter(process))
    : createConnection(process.stdin, process.stdout);

// Create a connection to unreal
let unreal : Socket;

let hostname = "127.0.0.1";
let port : number = 27099;

function reportUnrealStatus(state: 'disconnected' | 'loading' | 'ready')
{
    if (state === 'ready' && (!unreal || unreal.destroyed)) return;
    connection.sendNotification('ccscript/unrealStatus', { state, host: hostname, port });
}

let ParseQueue : Array<scriptfiles.CCScriptModule> = [];
let ParseQueueIndex = 0;
let LoadQueue : Array<scriptfiles.CCScriptModule> = [];
let LoadQueueIndex = 0;
let PostProcessTypesQueue : Array<scriptfiles.CCScriptModule> = [];
let PostProcessTypesQueueIndex = 0;
let ResolveQueue : Array<scriptfiles.CCScriptModule> = [];
let ResolveQueueIndex = 0;
let IsServicingQueues = false;
let ResolvedWithoutUnreal = false;
let ApiSource: 'none' | 'snapshot' | 'live' = 'none';
let initialDiscoveryPromise: Promise<void> = Promise.resolve();

function hasExactDiskCcsFile(file: string): boolean {
    if (!file.endsWith(suffix)) return false;
    try {
        if (!fs.statSync(file).isFile()) return false;
        return fs.realpathSync.native(file).endsWith(suffix);
    } catch {
        return false;
    }
}

async function ensureInitialModulesReady(drainParse = false): Promise<void> {
    await initialDiscoveryPromise;
    while (LoadQueueIndex < LoadQueue.length) {
        const mod = LoadQueue[LoadQueueIndex++];
        if (!mod.created) continue;
        if (!mod.loaded)
            scriptfiles.UpdateModuleFromDisk(mod);
        ParseQueue.push(mod);
    }
    if (LoadQueue.length !== 0) {
        LoadQueue = [];
        LoadQueueIndex = 0;
    }
    if (drainParse) {
        while (ParseQueueIndex < ParseQueue.length) {
            const mod = ParseQueue[ParseQueueIndex++];
            if (!mod.created) continue;
            if (!mod.parsed)
                scriptfiles.ParseModule(mod);
            PostProcessTypesQueue.push(mod);
        }
        if (ParseQueue.length !== 0) {
            ParseQueue = [];
            ParseQueueIndex = 0;
            scriptfiles.SetInitialParseDone();
        }
        while (PostProcessTypesQueueIndex < PostProcessTypesQueue.length) {
            const mod = PostProcessTypesQueue[PostProcessTypesQueueIndex++];
            if (!mod.created) continue;
            if (!mod.typesPostProcessed)
                scriptfiles.PostProcessModuleTypes(mod);
            ResolveQueue.push(mod);
        }
        if (PostProcessTypesQueue.length !== 0) {
            PostProcessTypesQueue = [];
            PostProcessTypesQueueIndex = 0;
        }
    }
}

let ReceivingTypesTimeout : any = null;
let SetTypeTimeout = false;
let UnrealTypesTimedOut = false;

let settings : any = null;
let reconnectTimeoutId : any = undefined;

function connect_unreal()
{
    // connection.console.log('Connecting to unreal editor on port '+port);

    if (reconnectTimeoutId)
    {
        clearTimeout(reconnectTimeoutId);
        reconnectTimeoutId = undefined;
    }

    if (unreal != null)
    {
        unreal.removeAllListeners();
        unreal.write(buildDisconnect());
        unreal.destroy();
    }
    unreal = new Socket;

    unreal.on("data", function(data : Buffer) {
        let messages : Array<Message> = readMessages(data);
        for (let msg of messages)
        {
            if (msg.type == MessageType.Diagnostics)
            {
                let diagnostics: Diagnostic[] = [];

                let localpath = msg.readString();
                if (!localpath.endsWith(suffix)) continue;
                let filename = getFileUri(localpath);
                //connection.console.log('Diagnostics received: '+filename);

                let msgCount = msg.readInt();
                for (let i = 0; i < msgCount; ++i)
                {
                    let message = msg.readString();
                    let line = msg.readInt();
                    let char = msg.readInt();
                    let isError = msg.readBool();
                    let isInfo = msg.readBool();

                    if (isInfo)
                    {
                        let hasExisting : boolean = false;
                        for(let diag of diagnostics)
                        {
                            if (diag.range.start.line == line-1)
                                hasExisting = true;
                        }

                        if(!hasExisting)
                            continue;
                    }

                    if (line <= 0)
                        line = 1;

                    let diagnosic: Diagnostic = {
                        severity: isInfo ? DiagnosticSeverity.Information : (isError ? DiagnosticSeverity.Error : DiagnosticSeverity.Warning),
                        range: {
                            start: { line: line-1, character: 0 },
                            end: { line: line-1, character: 10000 }
                        },
                        message: message,
                        source: 'ccscript'
                    };
                    diagnostics.push(diagnosic);
                }

                scriptdiagnostics.UpdateCompileDiagnostics(filename, diagnostics);
            }
            else if(msg.type == MessageType.DebugDatabase)
            {
                let dbStr = msg.readString();
                let dbObj = JSON.parse(dbStr);
                typedb.AddTypesFromUnreal(dbObj);

                UnrealTypesTimedOut = false;
                if (ReceivingTypesTimeout)
                    clearTimeout(ReceivingTypesTimeout);
                ReceivingTypesTimeout = setTimeout(DetectUnrealTypeListTimeout, 1000);
            }
            else if(msg.type == MessageType.DebugDatabaseFinished)
            {
                if (ReceivingTypesTimeout)
                    clearTimeout(ReceivingTypesTimeout);
                typedb.FinishTypesFromUnreal();
                ApiSource = 'live';

                let scriptSettings = scriptfiles.GetScriptSettings()
                typedb.AddPrimitiveTypes(scriptSettings.floatIsFloat64);

                // Make sure no modules are resolved anymore
                ReResolveAllModules();
                reportUnrealStatus('ready');
            }
            else if(msg.type == MessageType.AssetDatabase)
            {
                let version = msg.readInt();
                if (version == 1)
                {
                    let assetCount = msg.readInt();
                    for (let i = 0; i < assetCount; i += 2)
                    {
                        let assetPath = msg.readString();
                        let className = msg.readString();

                        if (className.length == 0)
                            assets.RemoveAsset(assetPath);
                        else
                            assets.AddAsset(assetPath, className);
                    }
                }
            }
            else if(msg.type == MessageType.AssetDatabaseInit)
            {
                // Remove all old asset info from the database, we're receiving new stuff
                assets.ClearDatabase();
            }
            else if(msg.type == MessageType.AssetDatabaseFinished)
            {
            }
            else if(msg.type == MessageType.DebugDatabaseSettings)
            {
                let version = msg.readInt();

                let scriptSettings = scriptfiles.GetScriptSettings()
                /* automaticImports = */ msg.readBool(); // Unused, non-automatic imports are no longer supported

                if (version >= 2)
                    scriptSettings.floatIsFloat64 = msg.readBool();
                if (version >= 3)
                    scriptSettings.useCCScriptHaze = msg.readBool();
                scriptlenses.GetCodeLensSettings().engineSupportsCreateBlueprint = (version >= 4);
                if (version >= 5)
                {
                    scriptSettings.deprecateStaticClass = msg.readBool();
                    scriptSettings.disallowStaticClass = msg.readBool();
                }
                if (version >= 6)
                {
                    scriptSettings.exposeGlobalFunctions = msg.readBool();
                }
                if (version >= 7)
                {
                    scriptSettings.deprecateActorGenerics = msg.readBool();
                    scriptSettings.disallowActorGenerics = msg.readBool();
                }
            }
            else if(msg.type == MessageType.ReplaceAssetDefinition)
            {
                let assetName = msg.readString();
                let lineCount = msg.readInt();
                let lines : Array<string> = [];
                for (let i = 0; i < lineCount; i += 1)
                    lines.push(msg.readString());

                void ReplaceScriptAssetDefinition(assetName, lines);
            }
        }
    });

    unreal.on("error", function() {
        reportUnrealStatus('disconnected');
        // connection.console.log('Reconnecting to unreal due to error');
        if (unreal != null)
        {
            unreal.destroy();
            unreal = null;
            if (!reconnectTimeoutId)
                reconnectTimeoutId = setTimeout(connect_unreal, 5000);
        }
    });

    unreal.on("close", function() {
        reportUnrealStatus('disconnected');
        // connection.console.log('Ceconnecting to unreal due to close');
        if (unreal != null)
        {
            unreal.destroy();
            unreal = null;
            if (!reconnectTimeoutId)
                reconnectTimeoutId = setTimeout(connect_unreal, 5000);
        }
    });

    unreal.connect(port, hostname, function()
    {
        reportUnrealStatus('loading');
        // connection.console.log('Connection to unreal editor established.');
        setTimeout(function()
        {
            if (!unreal)
                return;
            let reqDb = Buffer.alloc(5);
            reqDb.writeUInt32LE(1, 0);
            reqDb.writeUInt8(MessageType.RequestDebugDatabase, 4);

            unreal.write(reqDb);
        }, 1000);
    });
}

// Connect after initialization so standalone clients can configure the endpoint.

// Create a simple text document manager. The text document manager
// supports full document sync only
// Make the text document manager listen on the connection
// for open, change and close text document events

let shouldSendDiagnosticRelatedInformation: boolean = false;
let roots: ScriptRoot[] = [];

// These should all be optional extras, i.e. the server should still function normally if it's undefined.
type InitializationOptions = {
    watchScripts?: boolean,
    additionalScriptRootFolders?: WorkspaceFolder[],
    unrealCCScript?: any,
} | undefined;

// After the server has started the client sends an initialize request. The server receives
// in the passed params the rootPath of the workspace plus the client capabilities.
connection.onInitialize((_params): InitializeResult => {
    ApplyConfiguration((_params.initializationOptions as InitializationOptions)?.unrealCCScript);
    // Script declarations and local variables are useful before the editor is running.
    typedb.AddPrimitiveTypes(scriptfiles.GetScriptSettings().floatIsFloat64);
    shouldSendDiagnosticRelatedInformation = _params.capabilities && _params.capabilities.textDocument && _params.capabilities.textDocument.publishDiagnostics && _params.capabilities.textDocument.publishDiagnostics.relatedInformation;

    const options = _params.initializationOptions as InitializationOptions;
    const folders = _params.workspaceFolders?.map(folder => URI.parse(folder.uri).fsPath) ?? [];
    if (!folders.length) {
        const fallback = _params.rootUri ? URI.parse(_params.rootUri).fsPath : _params.rootPath;
        if (fallback) folders.push(fallback);
    }
    for (const extra of options?.additionalScriptRootFolders ?? [])
        folders.push(URI.parse(extra.uri).fsPath);
    roots = scriptRoots(folders);
    connection.console.log("Workspace roots: " + roots.map(root => root.directory).join(", "));

    if (!options?.unrealCCScript?.disableNativeApiSnapshot && ApiSource === 'none') {
        const snapshotPath = findNativeApiSnapshot(folders.length ? folders : roots.map(r => r.directory));
        if (snapshotPath) {
            const loaded = loadNativeApiSnapshot(snapshotPath);
            if (loaded.ok) {
                ApiSource = 'snapshot';
                connection.console.log(`Loaded native API snapshot (${loaded.chunkCount} chunks): ${snapshotPath}`);
            }
        }
    }

    const discoveryPromises: Promise<void>[] = [];
    for (const {directory} of roots) {
        discoveryPromises.push(new Promise<void>((resolve) => {
            const globOptions: IOptions = { cwd: directory, nodir: true, ignore: settings?.scriptIgnorePatterns || [] };
            glob(scriptGlob, globOptions, (error, files) => {
                if (error) connection.console.error(error.message);
                for (const file of files ?? []) {
                    if (!file.endsWith(suffix)) continue;
                    const module = moduleForUri(getFileUri(path.resolve(directory, file)));
                    if (module) LoadQueue.push(module);
                }
                resolve();
            });
        }));
        glob('.vscode/templates/*' + templateSuffix, { cwd: directory, nodir: true }, (error, files) => {
            if (!error) scriptlenses.LoadFileTemplates(files.filter(file => file.endsWith(templateSuffix))
                .map(file => path.resolve(directory, file)));
        });
        // Rider opens documents over LSP; watch unopened scripts too, including external plugins.
        if (options?.watchScripts && fs.existsSync(directory)) {
            try {
                fs.watch(directory, { recursive: true, persistent: false }, (_, relative) => {
                    if (!relative || !relative.toLowerCase().endsWith(suffix)) return;
                    const file = path.resolve(directory, relative);
                    if (!relative.endsWith(suffix)) {
                        const targetLower = file.toLowerCase();
                        for (const mod of scriptfiles.GetAllLoadedModules()) {
                            if (mod.filename.toLowerCase() === targetLower && !hasExactDiskCcsFile(mod.filename))
                                updateFromDisk(mod.displayUri, FileChangeType.Deleted);
                        }
                        return;
                    }
                    updateFromDisk(getFileUri(file), hasExactDiskCcsFile(file) ? FileChangeType.Changed : FileChangeType.Deleted);
                }).on('error', e => connection.console.error(e.message));
            } catch (error) { connection.console.error(String(error)); }
        }
    }
    initialDiscoveryPromise = Promise.all(discoveryPromises).then(() => {
        TickQueues();
    });

    setTimeout(DetectUnrealConnectionTimeout, 20000)

    return {
        capabilities: {
            // Tell the client that the server works in FULL text document sync mode
            textDocumentSync: {
                openClose: true,
                change: TextDocumentSyncKind.Incremental,
            },
            // Tell the client that the server support code complete
            completionProvider: {
                resolveProvider: true,
                triggerCharacters: [".", ":"],
            },
            signatureHelpProvider: {
                triggerCharacters: ["(", ")", ","],
                retriggerCharacters: ["="],
            },
            hoverProvider: true,
            documentSymbolProvider: true,
            foldingRangeProvider: true,
            selectionRangeProvider: true,
            workspaceSymbolProvider: { "resolveProvider": true },
            definitionProvider: true,
            experimental: { ccscriptCppSymbol: true, ccscriptNavigation: true, ccscriptNativeReferences: true },
            implementationProvider: true,
            referencesProvider: true,
            documentHighlightProvider: true,
            inlayHintProvider: true,
            inlineValueProvider: true,
            renameProvider: {
                prepareProvider: true
            },
            codeLensProvider: {
                resolveProvider: false
            },
            executeCommandProvider: {
                commands: ["ccscript.openAssets", "ccscript.createBlueprint", "ccscript.editAsset"],
            },
            codeActionProvider: {
                resolveProvider: true,
            },
            semanticTokensProvider: {
                legend: {
                    tokenTypes: scriptsemantics.SemanticTypeList.map(t => "ccscript_"+t),
                    tokenModifiers: [],
                },
                range: false,
                full: {
                    delta: true,
                },
            },
            colorProvider : <DocumentColorRegistrationOptions> {
                documentSelector: null,
            },
            typeHierarchyProvider: true,
        }
    }
});

connection.onInitialized(() => {
    connection.sendNotification('ccscript/scriptRoots', { roots });
});

function DetectUnrealConnectionTimeout()
{
    UnrealTypesTimedOut = true;
}

function DetectUnrealTypeListTimeout()
{
    typedb.FinishTypesFromUnreal();

    let scriptSettings = scriptfiles.GetScriptSettings()
    typedb.AddPrimitiveTypes(scriptSettings.floatIsFloat64);

    // Make sure no modules are resolved anymore
    ReResolveAllModules();
    reportUnrealStatus('ready');
}

function TickQueues()
{
    IsServicingQueues = true;

    // let startTime = performance.now();

    if (LoadQueueIndex < LoadQueue.length)
    {
        for (let n = 0; n < 200 && LoadQueueIndex < LoadQueue.length; ++n, ++LoadQueueIndex)
        {
            if (!LoadQueue[LoadQueueIndex].created) continue;
            if (!LoadQueue[LoadQueueIndex].loaded)
                scriptfiles.UpdateModuleFromDisk(LoadQueue[LoadQueueIndex]);
            ParseQueue.push(LoadQueue[LoadQueueIndex]);
        }
    }
    else if (LoadQueue.length != 0)
    {
        LoadQueue = [];
        LoadQueueIndex = 0;
    }
    else if (ParseQueueIndex < ParseQueue.length)
    {
        for (let n = 0; n < 10 && ParseQueueIndex < ParseQueue.length; ++n, ++ParseQueueIndex)
        {
            if (!ParseQueue[ParseQueueIndex].created) continue;
            if (!ParseQueue[ParseQueueIndex].parsed)
                scriptfiles.ParseModule(ParseQueue[ParseQueueIndex]);
            PostProcessTypesQueue.push(ParseQueue[ParseQueueIndex]);
        }
    }
    else if (ParseQueue.length != 0)
    {
        ParseQueue = [];
        ParseQueueIndex = 0;
        scriptfiles.SetInitialParseDone();
    }
    else if (PostProcessTypesQueueIndex < PostProcessTypesQueue.length)
    {
        if (CanResolveModules())
        {
            for (let n = 0; n < 50 && PostProcessTypesQueueIndex < PostProcessTypesQueue.length; ++n, ++PostProcessTypesQueueIndex)
            {
                if (!PostProcessTypesQueue[PostProcessTypesQueueIndex].created) continue;
                if (!PostProcessTypesQueue[PostProcessTypesQueueIndex].typesPostProcessed)
                    scriptfiles.PostProcessModuleTypes(PostProcessTypesQueue[PostProcessTypesQueueIndex]);
                ResolveQueue.push(PostProcessTypesQueue[PostProcessTypesQueueIndex]);
            }
        }
    }
    else if (PostProcessTypesQueue.length != 0)
    {
        PostProcessTypesQueue = [];
        PostProcessTypesQueueIndex = 0;
    }
    else if (ResolveQueueIndex < ResolveQueue.length)
    {
        if (CanResolveModules())
        {
            for (let n = 0; n < 20 && ResolveQueueIndex < ResolveQueue.length; ++n, ++ResolveQueueIndex)
            {
                if (!ResolveQueue[ResolveQueueIndex].created) continue;
                if (!ResolveQueue[ResolveQueueIndex].resolved)
                {
                    scriptfiles.ResolveModule(ResolveQueue[ResolveQueueIndex]);
                    scriptdiagnostics.UpdateScriptModuleDiagnostics(ResolveQueue[ResolveQueueIndex], true);
                }
            }
        }
    }
    else if (ResolveQueue.length != 0)
    {
        ResolveQueue = [];
        ResolveQueueIndex = 0;
    }

    // let endTime = performance.now();
    // if (endTime - startTime > 40.0)
    // {
    //     let type = "";
    //     if (LoadQueue.length != 0)
    //         type = "Load";
    //     else if (ParseQueue.length != 0)
    //         type = "Parse";
    //     else if (PostProcessTypesQueue.length != 0)
    //         type = "PostProcess";
    //     else if (ResolveQueue.length != 0)
    //         type = "Resolve";

    //     console.log("Servicing queues took "+(endTime - startTime)+" ms for "+type);
    // }

    if (LoadQueue.length != 0 || ParseQueue.length != 0 || PostProcessTypesQueue.length != 0 || ResolveQueue.length != 0)
    {
        setTimeout(TickQueues, 1);
    }
    else
    {
        IsServicingQueues = false;
        // console.log("Finished servicing queues");
    }
}

function DirtyAllDiagnostics()
{
    if (IsServicingQueues)
        return;

    // Update diagnostics on all modules
    let moduleIndex = 0;
    let moduleList = scriptfiles.GetAllLoadedModules();
    let timerHandle = setInterval(UpdateDiagnostics, 1);

    function UpdateDiagnostics()
    {
        for (let i = 0; i < 20; ++i)
        {
            if (moduleIndex >= moduleList.length)
            {
                clearInterval(timerHandle);
                return;
            }

            let module = moduleList[moduleIndex];
            if (module && module.resolved)
                scriptdiagnostics.UpdateScriptModuleDiagnostics(module);
            moduleIndex += 1;
        }
    }
}

function ReResolveAllModules()
{
    // Offline resolution also generates members based on inheritance. Reparse once
    // when native types arrive, using current buffers (including unsaved edits).
    if (ResolvedWithoutUnreal && typedb.HasTypesFromUnreal())
    {
        ResolvedWithoutUnreal = false;
        for (const module of scriptfiles.GetAllLoadedModules())
        {
            if (module.content == null) continue;
            scriptfiles.UpdateModuleFromContent(module, module.content);
            ParseQueue.push(module);
        }
        if (!IsServicingQueues) TickQueues();
        return;
    }

    scriptfiles.ClearAllResolvedModules();
    if (IsServicingQueues)
        return;

    // Update diagnostics on all modules
    let moduleIndex = 0;
    let moduleList = scriptfiles.GetAllLoadedModules();
    let timerHandle = setInterval(ReResolveModules, 1);

    function ReResolveModules()
    {
        for (let i = 0; i < 20; ++i)
        {
            if (moduleIndex >= moduleList.length)
            {
                clearInterval(timerHandle);
                return;
            }

            let module = moduleList[moduleIndex];
            if (module && !module.resolved)
            {
                scriptfiles.ResolveModule(module);
                scriptdiagnostics.UpdateScriptModuleDiagnostics(module);
            }
            moduleIndex += 1;
        }
    }
}

function CanResolveModules()
{
    if (LoadQueue.length != 0) return false;
    if (!typedb.HasTypesFromUnreal()) ResolvedWithoutUnreal = true;
    return true;
}

function IsInitialParseDone()
{
    return CanResolveModules() && ParseQueue.length == 0 && LoadQueue.length == 0;
}

scriptdiagnostics.OnDiagnosticsChanged( function (uri : string, diagnostics : Array<Diagnostic>){
    connection.sendDiagnostics({ "uri": uri, "diagnostics": diagnostics });
});

connection.onDidChangeWatchedFiles(({ changes }) => {
    for (const change of changes) updateFromDisk(change.uri, change.type);
});

function updateFromDisk(uri: string, type: FileChangeType) {
    const file = URI.parse(uri).fsPath;
    if (!file.endsWith(suffix)) {
        if (file.toLowerCase().endsWith(suffix)) {
            const targetLower = file.toLowerCase();
            for (const mod of scriptfiles.GetAllLoadedModules()) {
                if (mod.filename.toLowerCase() === targetLower && !hasExactDiskCcsFile(mod.filename)) {
                    scriptfiles.RemoveModule(mod);
                    scriptdiagnostics.ClearDiagnostics(mod.displayUri);
                }
            }
        }
        return;
    }
    if (type === FileChangeType.Deleted || !hasExactDiskCcsFile(file)) {
        const module = scriptfiles.GetModuleByUri(uri);
        if (!module) return;
        scriptfiles.RemoveModule(module);
        scriptdiagnostics.ClearDiagnostics(uri);
        return;
    }
    const module = moduleForUri(uri);
    if (!module || module.isOpened) return;
    scriptfiles.UpdateModuleFromDisk(module);
    scriptfiles.ParseModule(module);
    if (CanResolveModules() && !ParseQueue.length && !LoadQueue.length) {
        scriptfiles.PostProcessModuleTypes(module);
        scriptfiles.ResolveModule(module);
        scriptdiagnostics.UpdateScriptModuleDiagnostics(module, false, type === FileChangeType.Created);
    }
}

function GetAndParseModule(uri : string) : scriptfiles.CCScriptModule
{
    let scriptModule = scriptfiles.GetModuleByUri(uri);
    if (!scriptModule)
        return null;

    scriptfiles.LoadAndParseModule(scriptModule);
    if (CanResolveModules())
    {
        scriptfiles.PostProcessModuleTypes(scriptModule);
        scriptfiles.ResolveModule(scriptModule);
    }
    return scriptModule;
}

connection.onCompletion(async (_textDocumentPosition: TextDocumentPositionParams): Promise<CompletionItem[]> => {
    await ensureInitialModulesReady(true);
    let scriptModule = GetAndParseModule(_textDocumentPosition.textDocument.uri);
    if (!scriptModule)
        return null;
    // let startTime = performance.now();
    let completions = parsedcompletion.Complete(scriptModule, _textDocumentPosition.position);
    // let endTime = performance.now();
    // console.log("Generating completion took "+(endTime - startTime)+" ms");
    return completions;
});

connection.onCompletionResolve((item: CompletionItem): CompletionItem => {
    let resolvedItem = parsedcompletion.Resolve(item);
    if (resolvedItem)
        return resolvedItem;
    else
        return item;
});

connection.onSignatureHelp(async (_textDocumentPosition: TextDocumentPositionParams): Promise<SignatureHelp> => {
    await ensureInitialModulesReady(true);
    let scriptModule = GetAndParseModule(_textDocumentPosition.textDocument.uri);
    if (!scriptModule)
        return null;
    let help = parsedcompletion.Signature(scriptModule, _textDocumentPosition.position);
    return help;
});

connection.onDefinition(async (_textDocumentPosition: TextDocumentPositionParams): Promise<Definition | null> => {
    await ensureInitialModulesReady(true);
    let scriptModule = GetAndParseModule(_textDocumentPosition.textDocument.uri);
    if (!scriptModule)
        return null;
    if (!scriptModule.resolved)
        return null;
    let definitions = scriptsymbols.GetDefinition(scriptModule, _textDocumentPosition.position);
    if (definitions && definitions.length == 1)
        return definitions[0];
    return definitions;
});

connection.onRequest("ccscript/cppSymbol", async (params: TextDocumentPositionParams) => {
    await ensureInitialModulesReady(true);
    const scriptModule = GetAndParseModule(params.textDocument.uri);
    if (!scriptModule || !scriptModule.resolved) return null;
    const symbol = scriptsymbols.GetCppSymbolInfo(scriptModule, params.position);
    if (symbol) symbol.canNavigateViaUnreal = symbol.canNavigateViaUnreal && !!unreal && !unreal.destroyed;
    return symbol;
});

// A single semantic pass and round trip for script and native navigation.
connection.onRequest("ccscript/navigation", async (params: TextDocumentPositionParams) => {
    await ensureInitialModulesReady(true);
    const scriptModule = GetAndParseModule(params.textDocument.uri);
    if (!scriptModule?.resolved) return null;
    const definitions = scriptsymbols.GetDefinition(scriptModule, params.position) || [];
    const symbol = definitions.length ? null : scriptsymbols.GetCppSymbolInfo(scriptModule, params.position);
    if (symbol) symbol.canNavigateViaUnreal = symbol.canNavigateViaUnreal && !!unreal && !unreal.destroyed;
    return { definitions, symbol };
});

connection.onRequest("ccscript/nativeReferences", async (params: { names: string[], cppName: string }, token) => {
    await ensureInitialModulesReady(true);
    if (LoadQueue.length) throw new ResponseError(-32801, "CCScript workspace is still loading");
    return FindNativeReferences(params.names, params.cppName, () => token.isCancellationRequested);
});

connection.onImplementation(async (_textDocumentPosition: TextDocumentPositionParams): Promise<Definition | null> => {
    await ensureInitialModulesReady(true);
    let scriptModule = GetAndParseModule(_textDocumentPosition.textDocument.uri);
    if (!scriptModule)
        return null;
    if (!scriptModule.resolved)
        return null;
    let definitions = scriptsymbols.GetDefinition(scriptModule, _textDocumentPosition.position);
    if (definitions && definitions.length != 0)
    {
        if (definitions.length == 1)
            return definitions[0];
        return definitions;
    }

    let cppSymbol = scriptsymbols.GetCppSymbol(scriptModule, _textDocumentPosition.position);
    if (cppSymbol)
    {
        // the unreal editor with the type and symbol we've resolved that we want.
        if (unreal)
            unreal.write(buildGoTo(cppSymbol[0], cppSymbol[1]));
    }

    return null;
});

connection.onHover(async (_textDocumentPosition: TextDocumentPositionParams): Promise<Hover> => {
    await ensureInitialModulesReady(true);
    let scriptModule = GetAndParseModule(_textDocumentPosition.textDocument.uri);
    if (!scriptModule)
        return null;
    if (!scriptModule.resolved)
        return null;
    return scriptsymbols.GetHover(scriptModule, _textDocumentPosition.position);
});

connection.onDocumentSymbol(async (_params : DocumentSymbolParams) : Promise<DocumentSymbol[]> => {
    await ensureInitialModulesReady(true);
    let scriptModule = GetAndParseModule(_params.textDocument.uri);
    if (!scriptModule)
        return null;
    return scriptsymbols.DocumentSymbols(scriptModule);
});

connection.onWorkspaceSymbol(async (_params : WorkspaceSymbolParams) : Promise<WorkspaceSymbol[]> => {
    await ensureInitialModulesReady(true);
    return scriptsymbols.WorkspaceSymbols(_params.query);
});

connection.onWorkspaceSymbolResolve((symbol : WorkspaceSymbol) : WorkspaceSymbol => {
    return scriptsymbols.ResolveWorkspaceSymbol(symbol);
});

connection.onReferences(async function (params : ReferenceParams) : Promise<Location[]>
{
    await ensureInitialModulesReady(true);
    if (!CanResolveModules())
        return null;
    if (LoadQueue.length != 0)
        return null;

    let generator = scriptreferences.FindReferences(params.textDocument.uri, params.position, params.context.includeDeclaration);
    let result = generator.next();
    if (result && result.value)
        return result.value;

    return new Promise<Location[]>((resolve, reject) => {
        let timerHandle = setInterval(MakeProgress, 1);
        function MakeProgress()
        {
            let result = generator.next();
            if (result && result.value)
            {
                clearInterval(timerHandle);
                resolve(result.value);
            }
        }
    });
});

connection.onPrepareRename(async function (params : PrepareRenameParams) : Promise<Range | ResponseError<void>>
{
    await ensureInitialModulesReady(true);
    if (!CanResolveModules())
        return null;
    if (LoadQueue.length != 0)
        return null;

    let result : Range | ResponseError<void> = null;
    if (!CanResolveModules())
        result = new ResponseError<void>(0, "Please wait for all script parsing to finish...");
    else
        result = scriptreferences.PrepareRename(params.textDocument.uri, params.position);

    return result;
});

connection.onRenameRequest(async function (params : RenameParams) : Promise<WorkspaceEdit>
{
    await ensureInitialModulesReady(true);
    if (!CanResolveModules())
        return null;
    if (LoadQueue.length != 0)
        return null;

    let generator = scriptreferences.PerformRename(params.textDocument.uri, params.position, params.newName);
    return new Promise<WorkspaceEdit>((resolve, reject) => {
        let timerHandle = setInterval(MakeProgress, 1);
        function MakeProgress()
        {
            let result = generator.next();
            if (result && result.value)
            {
                clearInterval(timerHandle);

                let workspaceEdit : WorkspaceEdit = {};
                workspaceEdit.changes = {};
                for (let [uri, edits] of result.value)
                    workspaceEdit.changes[uri] = edits;
                resolve(workspaceEdit);
            }
        }
    });
});

connection.onDocumentHighlight(function (params : DocumentHighlightParams) : Array<DocumentHighlight>
{
    if (!CanResolveModules())
        return null
    return scriptoccurances.HighlightOccurances(params.textDocument.uri, params.position);
})

connection.onCodeLens(function (params : CodeLensParams) : CodeLens[]
{
    if (!CanResolveModules())
        return null;
    let scriptModule = scriptfiles.GetModuleByUri(params.textDocument.uri);
    if (!scriptModule)
        return null;

    scriptfiles.LoadAndParseModule(scriptModule);
    scriptfiles.PostProcessModuleTypes(scriptModule);
    scriptfiles.ResolveModule(scriptModule);
    return scriptlenses.ComputeCodeLenses(scriptModule);
})

connection.onCodeLensResolve(function (lens : CodeLens) : CodeLens{
    return lens;
});

connection.onExecuteCommand(function (params : ExecuteCommandParams)
{
    if (params.command == "ccscript.openAssets")
    {
        if (params.arguments && params.arguments[0])
        {
            let argList = params.arguments as Array<any>;
            let className = argList[0];

            let references = assets.GetAssetsImplementing(argList[0]);
            if (!references || references.length == 0)
                return;

            if (unreal)
                unreal.write(buildOpenAssets(references, className));
            else
                connection.window.showErrorMessage("Cannot open asset: not connected to unreal editor.");
        }
    }
    else if (params.command == "ccscript.editAsset")
    {
        if (params.arguments && params.arguments[0])
        {
            let assetPath = params.arguments[0] as string;
            if (unreal)
                unreal.write(buildOpenAssets([assetPath], ""));
            else
                connection.window.showErrorMessage("Cannot edit asset: not connected to unreal editor.");
        }
    }
    else if (params.command == "ccscript.createBlueprint")
    {
        if (params.arguments && params.arguments[0])
        {
            let className = params.arguments[0] as string;
            if (unreal)
                unreal.write(buildCreateBlueprint(className));
            else
                connection.window.showErrorMessage("Cannot create blueprint: not connected to unreal editor.");
        }
    }
});

connection.onCodeAction(function (params : CodeActionParams) : Array<CodeAction>
{
    let scriptModule = GetAndParseModule(params.textDocument.uri);
    if (!scriptModule)
        return null;
    if (!scriptModule.resolved)
        return null;

    return scriptactions.GetCodeActions(scriptModule, params.range, params.context.diagnostics);
});

connection.onCodeActionResolve(function (action : CodeAction) : CodeAction
{
    let data = action.data as any;
    if (!data || !data.uri)
        return action;
    let scriptModule = GetAndParseModule(data.uri);
    if (!scriptModule)
        return action;
    if (!scriptModule.resolved)
        return action;

    return scriptactions.ResolveCodeAction(scriptModule, action, data);
});

async function ReplaceScriptAssetDefinition(assetName : string, assetContent : Array<string>)
{
    // Find the literal asset
    let asset = scriptfiles.ScriptLiteralAssetsByName.get(assetName);
    if (!asset)
        return;

    let outerIndent = scriptactions.GetIndentForStatement(asset.statement);
    let indent = scriptactions.GetIndentForBlock(asset.content_scope);

    let newContent = "\n";
    for (let line of assetContent)
    {
        newContent += indent+line;
        newContent += "\n";
    }
    newContent += outerIndent;

    let edit = <WorkspaceEdit> {};
    edit.changes = {};
    edit.changes[asset.module.displayUri] = [
        TextEdit.replace(
            asset.module.getRange(asset.content_scope.start_offset, asset.content_scope.end_offset),
            newContent)
    ];

    try
    {
        const result = await connection.workspace.applyEdit(edit);
        if (result.applied)
            connection.sendNotification("ccscript/wantSave", [asset.module.displayUri]);
        else
            connection.window.showErrorMessage("Cannot update asset: " + (result.failureReason || "the editor rejected the edit."));
    }
    catch (error)
    {
        connection.window.showErrorMessage("Cannot update asset: " + String(error));
    }
}

function TryResolveSymbols(scriptModule : scriptfiles.CCScriptModule) : SemanticTokens | null
{
    if (CanResolveModules())
    {
        if (!scriptModule)
            return null;
        scriptfiles.LoadAndParseModule(scriptModule);
        scriptfiles.PostProcessModuleTypes(scriptModule);
        scriptfiles.ResolveModule(scriptModule);
        return scriptsemantics.HighlightSymbols(scriptModule);
    }
    else
    {
        return null;
    }
}

function WaitForResolveSymbols(params : SemanticTokensParams) : SemanticTokens | Thenable<SemanticTokens>
{
    let scriptModule = scriptfiles.GetModuleByUri(params.textDocument.uri);
    let result = TryResolveSymbols(scriptModule);
    if (result)
        return result;

    function timerFunc(resolve : any, reject : any, triesLeft : number) {
        let result = TryResolveSymbols(scriptModule);
        if (result)
            return resolve(result);
        setTimeout(function() { timerFunc(resolve, reject, triesLeft-1); }, 100);
    }
    let promise = new Promise<SemanticTokens>(function(resolve, reject)
    {
        timerFunc(resolve, reject, 50);
    });
    return promise;
};

connection.languages.semanticTokens.onDelta(function (params : SemanticTokensDeltaParams) : SemanticTokensDelta | Thenable<SemanticTokensDelta> | SemanticTokens | Thenable<SemanticTokens>
{
    if (!CanResolveModules())
        return WaitForResolveSymbols(params);

    let scriptModule = scriptfiles.GetModuleByUri(params.textDocument.uri);
    scriptfiles.LoadAndParseModule(scriptModule);
    scriptfiles.PostProcessModuleTypes(scriptModule);
    scriptfiles.ResolveModule(scriptModule);
    let delta = scriptsemantics.HighlightSymbolsDelta(scriptModule, params.previousResultId);
    return delta;
});

connection.languages.semanticTokens.on(function(params : SemanticTokensParams) : SemanticTokens | Thenable<SemanticTokens>
{
    return WaitForResolveSymbols(params);
});

function getFileUri(pathname : string) : string
{
    return pathToFileURL(pathname).href;
}

function moduleForUri(uri: string): scriptfiles.CCScriptModule | undefined {
    const parsed = URI.parse(uri);
    if (parsed.scheme !== 'file') return;
    const file = parsed.fsPath;
    if (!file.endsWith(suffix)) return;
    let name = moduleName(roots, file);
    if (!name && roots.length === 0) name = 'Standalone.' + path.resolve(file);
    if (!name) return;
    const module = scriptfiles.GetOrCreateModule(name, file, uri);
    module.ownerNamespace = ownerNamespace(roots, name);
    return module;
}

connection.onRequest("ccscript/getAPI", (root : string) : any => {
    if (typedb.HasTypesFromUnreal())
        return api_docs.GetAPIList(root);

    function timerFunc(resolve : any, reject : any, triesLeft : number) {
        if (typedb.HasTypesFromUnreal())
            return resolve(api_docs.GetAPIList(root));
        setTimeout(function() { timerFunc(resolve, reject, triesLeft-1); }, 100);
    }
    let promise = new Promise<any>(function(resolve, reject)
    {
        timerFunc(resolve, reject, 50);
    });
    return promise;
});

connection.onRequest("ccscript/getAPISearch", (filter : string) : any => {
    if (typedb.HasTypesFromUnreal())
        return api_docs.GetAPISearch(filter);

    function timerFunc(resolve : any, reject : any, triesLeft : number) {
        if (typedb.HasTypesFromUnreal())
            return resolve(api_docs.GetAPISearch(filter));
        setTimeout(function() { timerFunc(resolve, reject, triesLeft-1); }, 100);
    }
    let promise = new Promise<any>(function(resolve, reject)
    {
        timerFunc(resolve, reject, 50);
    });
    return promise;
});

connection.onRequest("ccscript/getAPIDetails", (root : any) : any => {
    if (typedb.HasTypesFromUnreal())
        return api_docs.GetAPIDetails(root);

    function timerFunc(resolve : any, reject : any, triesLeft : number) {
        if (typedb.HasTypesFromUnreal())
            return resolve(api_docs.GetAPIDetails(root));
        setTimeout(function() { timerFunc(resolve, reject, triesLeft-1); }, 100);
    }
    let promise = new Promise<any>(function(resolve, reject)
    {
        timerFunc(resolve, reject, 50);
    });
    return promise;
});

connection.languages.inlineValue.on(function (params : InlineValueParams) : Array<InlineValue> {
    let scriptModule = GetAndParseModule(params.textDocument.uri);
    if (!scriptModule)
        return null;
    if (!scriptModule.resolved)
        return null;
    return inlinevalues.ProvideInlineValues(scriptModule, params.context.stoppedLocation.start);
});

function TriggerThrottledModuleParse(scriptModule : scriptfiles.CCScriptModule)
{
    if (!scriptModule.parseDelay)
    {
        // We don't parse because of didChange more than ten times per second,
        // so we don't end up with a giant backlog of parses.
        scriptfiles.LoadAndParseModule(scriptModule);
        if (CanResolveModules() && ParseQueue.length == 0 && LoadQueue.length == 0)
        {
            scriptfiles.PostProcessModuleTypes(scriptModule);
            scriptfiles.ResolveModule(scriptModule);
            scriptdiagnostics.UpdateScriptModuleDiagnostics(scriptModule);
        }

        scriptModule.parseDelay = setTimeout(function() {
            scriptModule.parseDelay = null;

            if (scriptModule.parseAfterDelay)
            {
                scriptModule.parseAfterDelay = false;
                TriggerThrottledModuleParse(scriptModule);
            }
        }, 100);
    }
    else
    {
        scriptModule.parseAfterDelay = true;
    }
}

connection.onDidChangeTextDocument((params) => {
    // The content of a text document did change in VSCode.
    // params.uri uniquely identifies the document.
    // params.contentChanges describe the content changes to the document.
    if (params.contentChanges.length == 0)
        return;

    let uri = params.textDocument.uri;
    const scriptModule = moduleForUri(uri);
    if (!scriptModule) return;
    if (!scriptModule.loaded)
        scriptfiles.UpdateModuleFromDisk(scriptModule);
    scriptfiles.UpdateModuleFromContentChanges(scriptModule, params.contentChanges);
    TriggerThrottledModuleParse(scriptModule);

    if (scriptModule.lastEditStart != -1 && parsedcompletion.GetCompletionSettings().correctFloatLiteralsWhenExpectingDoublePrecision)
    {
        let floatPromise = parsedcompletion.HandleFloatLiteralHelper(scriptModule);
        if (floatPromise)
        {
            floatPromise.then(
                function (edit : WorkspaceEdit)
                {
                    if (edit)
                        connection.workspace.applyEdit(edit);
                });
        }
    }
});

connection.onDidOpenTextDocument(function (params : DidOpenTextDocumentParams)
{
    let uri = params.textDocument.uri;
    const scriptModule = moduleForUri(uri);
    if (!scriptModule) return;
    scriptModule.isOpened = true;
    scriptfiles.UpdateModuleFromContent(scriptModule, params.textDocument.text);
    scriptfiles.LoadAndParseModule(scriptModule);
    if (CanResolveModules() && ParseQueue.length == 0 && LoadQueue.length == 0)
    {
        scriptfiles.PostProcessModuleTypes(scriptModule);
        scriptfiles.ResolveModule(scriptModule);
        scriptdiagnostics.UpdateScriptModuleDiagnostics(scriptModule);
    }
});

connection.onDidCloseTextDocument(function (params : DidCloseTextDocumentParams)
{
    let scriptModule = scriptfiles.GetModuleByUri(params.textDocument.uri);
    if (scriptModule)
        scriptModule.isOpened = false;
});

connection.onDidChangeConfiguration(function (change : DidChangeConfigurationParams)
{
    let settingsObject = change.settings as any;
    if (settingsObject?.CCScript)
        ApplyConfiguration(settingsObject.CCScript);
});

connection.onFoldingRanges(params => {
    const module = GetAndParseModule(params.textDocument.uri);
    return module ? foldingRanges(module) : [];
});

connection.onSelectionRanges(params => {
    const module = GetAndParseModule(params.textDocument.uri);
    return module ? selectionRanges(module, params.positions) : [];
});

function ApplyConfiguration(overrides: any)
{
    settings = mergeClientSettings(settings, overrides);

    let diagnosticSettings = scriptdiagnostics.GetDiagnosticSettings();
    let dirtyDiagnostics = false;

    if (diagnosticSettings.namingConventionDiagnostics != settings.diagnosticsForUnrealNamingConvention)
    {
        diagnosticSettings.namingConventionDiagnostics = settings.diagnosticsForUnrealNamingConvention;
        dirtyDiagnostics = true;
    }

    if (diagnosticSettings.markUnreadVariablesAsUnused != settings.markUnreadVariablesAsUnused)
    {
        diagnosticSettings.markUnreadVariablesAsUnused = settings.markUnreadVariablesAsUnused;
        dirtyDiagnostics = true;
    }

    if (dirtyDiagnostics)
        DirtyAllDiagnostics();

    if (!unreal || port != settings.unrealConnectionPort || hostname != settings.unrealConnectionHost)
    {
        port = settings.unrealConnectionPort;
        hostname = settings.unrealConnectionHost;

        // If the port has changed, reconnect
        connect_unreal();
    }

    let completionSettings = parsedcompletion.GetCompletionSettings();
    completionSettings.mathCompletionShortcuts = settings.mathCompletionShortcuts;
    completionSettings.dependencyRestrictions = settings.completion.dependencyRestrictions;
    completionSettings.correctFloatLiteralsWhenExpectingDoublePrecision = settings.correctFloatLiteralsWhenExpectingDoublePrecision;
    parsedcompletion.RefreshDependencyRestrictions();

    let inlayHintSettings = inlayhints.GetInlayHintSettings();
    inlayHintSettings.inlayHintsEnabled = settings.inlayHints.inlayHintsEnabled;
    inlayHintSettings.parameterHintsForConstants = settings.inlayHints.parameterHintsForConstants;
    inlayHintSettings.parameterHintsForComplexExpressions = settings.inlayHints.parameterHintsForComplexExpressions;
    inlayHintSettings.parameterReferenceHints = settings.inlayHints.parameterReferenceHints;
    inlayHintSettings.parameterHintsForSingleParameterFunctions = settings.inlayHints.parameterHintsForSingleParameterFunctions;
    inlayHintSettings.typeHintsForAutos = settings.inlayHints.typeHintsForAutos;
    inlayHintSettings.typeHintsIgnoredTypes = new Set<string>(settings.inlayHints.typeHintsForAutoIgnoredTypes as Array<string>);
    inlayHintSettings.parameterHintsIgnoredParameterNames = new Set<string>(settings.inlayHints.parameterHintsIgnoredParameterNames as Array<string>);
    inlayHintSettings.parameterHintsIgnoredFunctionNames = new Set<string>(settings.inlayHints.parameterHintsIgnoredFunctionNames as Array<string>);

    let inlineValueSettings = inlinevalues.GetInlineValueSettings();
    inlineValueSettings.showInlineValueForFunctionThisObject = settings.inlineValues.showInlineValueForFunctionThisObject;
    inlineValueSettings.showInlineValueForLocalVariables = settings.inlineValues.showInlineValueForLocalVariables;
    inlineValueSettings.showInlineValueForParameters = settings.inlineValues.showInlineValueForParameters;
    inlineValueSettings.showInlineValueForMemberAssignment = settings.inlineValues.showInlineValueForMemberAssignment;

    let codeLensSettings = scriptlenses.GetCodeLensSettings();
    codeLensSettings.showCreateBlueprintClasses = settings.codeLenses.showCreateBlueprintClasses;

    let projectCodeGenerationSettings = generatedcode.GetProjectCodeGenerationSettings();
    projectCodeGenerationSettings.enable = settings.projectCodeGeneration.enable;
    projectCodeGenerationSettings.generators = settings.projectCodeGeneration.generators;
}

function TryResolveInlayHints(scriptModule : scriptfiles.CCScriptModule, range : Range) : Array<InlayHint> | null
{
    if (CanResolveModules())
    {
        if (!scriptModule)
            return null;
        scriptfiles.LoadAndParseModule(scriptModule);
        scriptfiles.PostProcessModuleTypes(scriptModule);
        scriptfiles.ResolveModule(scriptModule);
        return inlayhints.GetInlayHintsForRange(scriptModule, range);
    }
    else
    {
        return null;
    }
}

function WaitForInlayHints(uri : string, range : Range) : Array<InlayHint> | Thenable<Array<InlayHint>>
{
    let scriptModule = scriptfiles.GetModuleByUri(uri);
    let result = TryResolveInlayHints(scriptModule, range);
    if (result)
        return result;

    function timerFunc(resolve : any, reject : any, triesLeft : number) {
        let result = TryResolveInlayHints(scriptModule, range);
        if (result)
            return resolve(result);
        setTimeout(function() { timerFunc(resolve, reject, triesLeft-1); }, 100);
    }
    let promise = new Promise<Array<InlayHint>>(function(resolve, reject)
    {
        timerFunc(resolve, reject, 50);
    });
    return promise;
};

connection.languages.inlayHint.on(function (params : InlayHintParams) : Array<InlayHint> | Thenable<Array<InlayHint>>
{
    let uri : string = params.textDocument.uri;
    return WaitForInlayHints(uri, params.range);
});

connection.onDocumentColor(function (params : DocumentColorParams) : ColorInformation[]
{
    let scriptModule = GetAndParseModule(params.textDocument.uri);
    if (!scriptModule)
        return null;
    if (!scriptModule.resolved)
        return null;

    return colorpicker.ProvideDocumentColors(scriptModule);
});

connection.onColorPresentation(function(params : ColorPresentationParams) : ColorPresentation[]
{
    let scriptModule = GetAndParseModule(params.textDocument.uri);
    if (!scriptModule)
        return null;
    if (!scriptModule.resolved)
        return null;

    return colorpicker.ProvideColorPresentations(scriptModule, params.range, params.color);
});

connection.languages.typeHierarchy.onPrepare(function (params : TypeHierarchyPrepareParams) : TypeHierarchyItem[]
{
    let scriptModule = GetAndParseModule(params.textDocument.uri);
    if (!scriptModule)
        return null;
    if (!scriptModule.resolved)
        return null;

    return typehierarchy.PrepareTypeHierarchy(scriptModule, params.position);
});

connection.languages.typeHierarchy.onSupertypes(function (params : TypeHierarchySupertypesParams) : TypeHierarchyItem[]
{
    return typehierarchy.GetTypeHierarchySupertypes(params.item);
});

connection.languages.typeHierarchy.onSubtypes(function (params : TypeHierarchySubtypesParams) : TypeHierarchyItem[]
{
    return typehierarchy.GetTypeHierarchySubtypes(params.item);
});

// Listen on the connection
connection.listen();
