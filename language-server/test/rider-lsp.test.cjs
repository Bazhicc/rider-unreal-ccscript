const { test } = require('node:test');
const assert = require('node:assert/strict');
const { spawn, execFileSync } = require('node:child_process');
const { createServer } = require('node:net');
const { mkdtempSync, mkdirSync, writeFileSync, rmSync } = require('node:fs');
const { tmpdir } = require('node:os');
const { join, resolve } = require('node:path');
const { pathToFileURL, fileURLToPath } = require('node:url');

function loadShared(name) {
    const source = require('node:fs').readFileSync(resolve(__dirname, '../../shared', name + '.ts'), 'utf8');
    const compiled = require('esbuild').transformSync(source, { loader: 'ts', format: 'cjs' }).code;
    const mod = new (require('node:module'))(__filename);
    mod._compile(compiled, __filename);
    return mod.exports;
}

test('UE module and stack paths preserve ownership, exact suffixes and Unicode', () => {
    const { moduleName, sourcePath } = loadShared('scripts');
    const { writeString } = loadShared('unreal-string');
    const directory = resolve(__dirname, 'fixtures');
    const roots = [{ directory, prefix: 'Plugin.Tools.' }];
    const file = join(directory, 'NativeNavigation.ccs');
    assert.equal(moduleName(roots, file), 'Plugin.Tools.NativeNavigation');
    assert.equal(moduleName(roots, join(directory, 'Game.ccs.data', 'Foo.ccs')), 'Plugin.Tools.Game.ccs.data.Foo');
    assert.equal(moduleName(roots, join(directory + '2', 'Foo.ccs')), undefined);
    assert.equal(sourcePath(roots, '', 'Plugin.Tools.NativeNavigation'), file);
    assert.equal(sourcePath(roots, '', 'Plugin.Other.NativeNavigation'), '');
    for (const filename of [file, 'F:/Script 中文/Game # 1.ccs', 'Plugin.示例.测试']) {
        const payload = writeString(filename);
        const count = payload.readInt32LE();
        assert.equal(Math.abs(count), filename.length + 1);
        assert.equal(payload.subarray(4).toString(count < 0 ? 'utf16le' : 'ascii'), filename + '\0');
    }
});

test('standalone client defaults match VS Code and preserve nested partial updates', () => {
    const { readFileSync } = require('node:fs');
    const { transformSync } = require('esbuild');
    const Module = require('node:module');
    const source = readFileSync(resolve(__dirname, '../src/client_settings.ts'), 'utf8');
    const compiled = transformSync(source, { loader: 'ts', format: 'cjs' }).code;
    const module = new Module(__filename);
    module._compile(compiled, __filename);
    const { defaultClientSettings, mergeClientSettings } = module.exports;
    const properties = require('../../package.json').contributes.configuration.properties;
    for (const [key, property] of Object.entries(properties)) {
        const parts = key.split('.').slice(1);
        const value = parts.reduce((settings, part) => settings[part], defaultClientSettings);
        assert.deepEqual(value, property.default, key);
    }
    const merged = mergeClientSettings({ unrealConnectionPort: 12345 }, { inlayHints: { inlayHintsEnabled: false } });
    assert.equal(merged.unrealConnectionPort, 12345);
    assert.equal(merged.inlayHints.inlayHintsEnabled, false);
    assert.equal(merged.inlayHints.parameterHintsForConstants, true);
    assert.equal(defaultClientSettings.inlayHints.inlayHintsEnabled, true);
});

test('shared grammar preserves positional assignments, ternaries and namespaces', () => {
    const parser = require('../pegjs/ccscript.js');
    const types = require('../grammar/node_types.js');
    const parse = value => parser.parse(value, { startRule: 'start', endsWithSemicolon: true });
    const ast = parse('return Target(Value = 7, Flag ? Namespace::Value : 9)');
    const args = ast.children[0].children[1].children;
    assert.equal(args[0].type, types.Assignment);
    assert.equal(args[1].type, types.TernaryOperation);
    assert.equal(args[1].children[1].type, types.NamespaceAccess);
    assert.throws(() => parse('return Target(First: 7)'));
});

test('static functions and ordinary local/mixin identifiers retain names and signatures', () => {
    const parser = require('../pegjs/ccscript.js');
    const types = require('../grammar/node_types.js');
    for (const [source, name, scoping, result, parameters] of [
        ['static int TestStaticSyntax()', 'TestStaticSyntax', 'static', 'int', 0],
        ['static TArray<int> Values(int Count = 2)', 'Values', 'static', 'TArray<int>', 1],
        ['UFUNCTION() static int Helper(int Value = 2)', 'Helper', 'static', 'int', 1],
        ['int Ordinary()', 'Ordinary', null, 'int', 0],
    ]) {
        const ast = parser.parse(source, { startRule: 'start_global' });
        assert.equal(ast.type, types.FunctionDecl, source);
        assert.equal(ast.name.value, name, source);
        assert.equal(ast.scoping, scoping, source);
        assert.equal(ast.returntype?.value ?? null, result, source);
        assert.equal(ast.parameters.length, parameters, source);
    }
    for (const source of ['static int Count = 0', '::Game::Nested::FValue Count']) {
        const ast = parser.parse(source, { startRule: 'start_global' });
        assert.equal(ast.type, types.VariableDecl);
        assert.equal(ast.name.value, 'Count');
    }
    for (const name of ['local', 'mixin', 'super'])
        assert.equal(parser.parse('int ' + name + ' = 3', { startRule: 'start_global' }).type, types.VariableDecl);
});

test('standard shifts, bitwise xor and bool comparison retain their operands', () => {
    const parser = require('../pegjs/ccscript.js');
    const types = require('../grammar/node_types.js');
    const parse = value => parser.parse(value, { startRule: 'start', endsWithSemicolon: true });
    for (const operator of ['>>', '<<', '^', '!=']) {
        const ast = parse('return Left ' + operator + ' Right').children[0];
        assert.equal(ast.type, types.BinaryOperation);
        assert.equal(ast.operator, operator);
        assert.deepEqual(ast.children.map(child => child.value), ['Left', 'Right']);
    }
    assert.throws(() => parse('return Left >>> Right'));
    assert.throws(() => parse('return Left ^^ Right'));
    assert.doesNotThrow(() => parse('TMap<int,TArray<TMap<int,FString>>> Values'));
});

for (const withUnreal of [false, true])
test(`Rider stdio language features ${withUnreal ? 'with UE diagnostics' : 'without a running UE editor'}`, { timeout: 30000 }, async () => {
    const folder = mkdtempSync(join(tmpdir(), 'rider-ccscript-'));
    const script = join(folder, 'Script 中文 # with spaces');
    mkdirSync(script);
    const filename = join(script, 'Example.ccs');
    const plugin = join(folder, 'SidePlugin');
    const pluginRoot = join(plugin, 'Script');
    mkdirSync(pluginRoot, {recursive: true});
    writeFileSync(join(plugin, 'SidePlugin.uplugin'), '{}');
    const peer = join(pluginRoot, 'Remote.ccs');
    writeFileSync(peer, 'int OtherValue() { return 7; }');
    const ignored = ['Old.as', 'Upper.CCS', 'Copy.ccs.v2'].map(name => join(script, name));
    for (const file of ignored) writeFileSync(file, 'int IgnoredValue() { return 1; }');
    const text = [
        'int DefaultTarget(int First = 1, int Second = 2, int Third = 3)',
        '{ return First + Second + Third; }',
        'int DefaultNamed()',
        '{ return DefaultTarget(19, 2, 7); }',
        'int NestedNamed(bool Flag)',
        '{ return DefaultTarget(19, 2, Flag ? DefaultTarget(7, 2, 8) : 9); }',
        'class AExampleActor',
        '{ public:',
        '    int Count;',
        '    void Tick(float DeltaSeconds)',
        '    {',
        '        int Local = 7;',
        '        Count = Local;',
        '        Count += 1;',
        '    }',
        '};',
        'asset ExampleAsset of AExampleActor',
        '{',
        '    Count = 1;',
        '}',
        'int CrossFile() { return RemoteValue(); }',
        'void UseActor(AExampleActor Actor) { Actor.Tick(1.0f); }',
        'void MoveOther(AActor Other, float DeltaX) {',
        '    FVector Location = Other.GetActorLocation();',
        '    Location.X += DeltaX;',
        '    Other.SetActorLocation(Location);',
        '}',
        'class AChildActor : public AActor { public: void Move() { GetActorLocation(); } };',
        'bool IsHidden(AActor Other) { return Other.ActorHiddenInGame; }',
        'void UseTeleport(ETeleportType Mode) {}',
        'bool BooleanXor(bool Left, bool Right) { auto Xored = Left != Right; return Xored; }',
        'int ArithmeticShiftRight() { int Value = -4; return Value >> 1; }',
        'void ForLoopSourceProbe() { for (uint Index = 0; Index < uint(256); ++Index) { UnknownArray.Add(Index); } }',
        'int RecordFormatOrder(int Value, int& Order) { Order += 1; return Value; }',
        'int ThrowFormatOrder(int Value, int& Order) { return Value; }',
        'FString FormatStringReturn(bool Fail, int& Order)',
        '{',
        '    Order = 0;',
        '    return FString::Printf(TEXT("%d:%04d"), RecordFormatOrder(1, Order), Fail ? ThrowFormatOrder(2, Order) : RecordFormatOrder(2, Order));',
        '}',
        'enum class EColorMode : uint8 { Idle, Active };',
        'struct FColorSample { int Field; FColorSample operator+(FColorSample Other) const { return Other; } };',
        'void ColorProbe(FColorSample Left, FColorSample Right) {',
        '    FColorSample Sum = Left /* + inside comment */ + Right;',
        '    Sum.Field = Left.Field;',
        '    EColorMode Mode = EColorMode::Idle;',
        '}',
    ].join('\n');
    writeFileSync(filename, text);
    const remoteFilename = join(script, 'Remote.ccs');
    writeFileSync(remoteFilename, 'int RemoteValue() { return 42; }');
    const sockets = new Set();
    const ueRequests = [];
    let markConnected;
    const connected = new Promise(resolve => { markConnected = resolve; });
    const unreal = createServer(socket => {
        sockets.add(socket);
        socket.on('error', () => {});
        socket.on('close', () => sockets.delete(socket));
        let received = Buffer.alloc(0);
        socket.on('data', chunk => {
            received = Buffer.concat([received, chunk]);
            while (received.length >= 5) {
                const length = received.readUInt32LE(0);
                if (received.length < length + 4) break;
                ueRequests.push({ type: received[4], body: received.subarray(5, length + 4) });
                received = received.subarray(length + 4);
            }
        });
        // Keep the database pending while testing script features, then deliver it later.
        markConnected();
    });
    await new Promise(resolve => unreal.listen(0, '127.0.0.1', resolve));
    const unrealPort = unreal.address().port;
    if (!withUnreal) await new Promise(resolve => unreal.close(resolve));
    const child = spawn(process.execPath, [resolve(__dirname, '../dist/server.js'), '--stdio'], { stdio: 'pipe' });
    let stderr = '';
    child.stderr.on('data', data => { stderr += data; });
    const pending = new Map();
    const notifications = [];
    const notificationWaiters = new Set();
    let buffer = Buffer.alloc(0);
    let nextId = 0;
    child.stdout.on('data', chunk => {
        buffer = Buffer.concat([buffer, chunk]);
        while (true) {
            const headerEnd = buffer.indexOf('\r\n\r\n');
            if (headerEnd < 0) break;
            const header = buffer.subarray(0, headerEnd).toString();
            const length = Number(/Content-Length:\s*(\d+)/i.exec(header)?.[1]);
            assert.ok(Number.isFinite(length), header);
            if (buffer.length < headerEnd + 4 + length) break;
            const message = JSON.parse(buffer.subarray(headerEnd + 4, headerEnd + 4 + length));
            buffer = buffer.subarray(headerEnd + 4 + length);
            if (message.id != null && pending.has(message.id)) {
                pending.get(message.id)(message);
                pending.delete(message.id);
            } else if (message.method) {
                notifications.push(message);
                for (const notify of notificationWaiters) notify();
            }
        }
    });
    function send(message) {
        const payload = Buffer.from(JSON.stringify({ jsonrpc: '2.0', ...message }));
        child.stdin.write(`Content-Length: ${payload.length}\r\n\r\n`);
        child.stdin.write(payload);
    }
    async function request(method, params) {
        const id = ++nextId;
        const response = new Promise((resolve, reject) => {
            const timer = setTimeout(() => reject(new Error(`${method} timed out; ${stderr}`)), 8000);
            pending.set(id, message => { clearTimeout(timer); resolve(message); });
        });
        send({ id, method, params });
        const message = await response;
        assert.equal(message.error, undefined, JSON.stringify(message.error));
        return message.result;
    }
    async function notification(predicate) {
        const existing = notifications.find(predicate);
        if (existing) return existing;
        return new Promise((resolve, reject) => {
            const timer = setTimeout(() => { notificationWaiters.delete(check); reject(new Error(`Notification timed out: ${JSON.stringify(notifications)}; ${stderr}`)); }, 5000);
            function check() {
                const found = notifications.find(predicate);
                if (!found) return;
                clearTimeout(timer);
                notificationWaiters.delete(check);
                resolve(found);
            }
            notificationWaiters.add(check);
        });
    }
    try {
        const uri = pathToFileURL(script).toString();
        const result = await request('initialize', {
            processId: process.pid, rootUri: uri,
            workspaceFolders: [{ uri, name: 'Script' }, { uri: pathToFileURL(pluginRoot).href, name: 'SidePlugin' }], capabilities: {},
            initializationOptions: { unrealCCScript: { unrealConnectionPort: unrealPort } },
        });
        assert.equal(result.capabilities.definitionProvider, true);
        assert.equal(result.capabilities.experimental.ccscriptCppSymbol, true);
        assert.equal(result.capabilities.foldingRangeProvider, true);
        assert.equal(result.capabilities.selectionRangeProvider, true);
        assert.equal(result.capabilities.completionProvider.resolveProvider, true);
        const expectedSemanticTypes = require('node:fs').readFileSync(resolve(__dirname, '../src/semantic_highlighting.ts'), 'utf8')
            .match(/export let SemanticTypeList[^]*?\];/)[0].match(/"([a-z_]+)"/g).map(value => `ccscript_${JSON.parse(value)}`);
        assert.deepEqual(result.capabilities.semanticTokensProvider.legend.tokenTypes, expectedSemanticTypes);
        if (withUnreal) await Promise.race([connected, new Promise((_, reject) => {
            const timer = setTimeout(() => reject(new Error('Configured Unreal port was not used')), 3000);
            timer.unref();
        })]);
        send({ method: 'initialized', params: {} });
        const status = await notification(message => message.method === 'ccscript/unrealStatus'
            && message.params.state === (withUnreal ? 'loading' : 'disconnected'));
        assert.equal(status.params.host, '127.0.0.1');
        assert.equal(status.params.port, unrealPort);
        send({ method: 'workspace/didChangeConfiguration', params: {
            settings: { CCScript: { inlayHints: { inlayHintsEnabled: false } } },
        }});
        send({ method: 'textDocument/didOpen', params: { textDocument: {
            uri: pathToFileURL(filename).toString(), languageId: 'ccscript', version: 1, text,
        }}});
        const document = { uri: pathToFileURL(filename).toString() };
        function assertDocumentUri(uri) {
            assert.ok(!uri.includes(' '), `Unescaped space in ${uri}`);
            assert.equal(new URL(uri).hash, '', `Unescaped # in ${uri}`);
            // vscode-uri normalizes Windows drive letters; both forms identify the same file.
            const normalize = value => process.platform === 'win32' ? value.toLowerCase() : value;
            assert.equal(normalize(fileURLToPath(uri)), normalize(filename));
        }
        const at = (line, word, shift = 1) => ({ textDocument: document,
            position: { line, character: text.split('\n')[line].indexOf(word) + shift } });
        const symbols = await request('textDocument/documentSymbol', { textDocument: document });
        assert.ok(symbols.some(symbol => symbol.name === 'AExampleActor'), JSON.stringify(symbols));
        assert.ok(symbols.some(symbol => symbol.name === 'DefaultNamed()'), JSON.stringify(symbols));
        const offlineNativeReferences = await request('ccscript/nativeReferences', {
            cppName: 'GetActorLocation', names: ['GetActorLocation'],
        });
        assert.ok(offlineNativeReferences.some(ref => ref.text === 'GetActorLocation'),
            'Workspace-wide native queries must survive resolved for-loop AST annotations without UE');
        const definition = await request('textDocument/definition', at(3, 'DefaultTarget'));
        if (Array.isArray(definition)) assert.equal(definition.length, 1, JSON.stringify(definition));
        assert.equal((Array.isArray(definition) ? definition[0] : definition).range.start.line, 0);
        assertDocumentUri((Array.isArray(definition) ? definition[0] : definition).uri);
        for (const [line, name, targetLine] of [[12, 'Local', 11], [12, 'Count', 8], [21, 'Tick', 9]]) {
            const result = await request('textDocument/definition', at(line, name));
            const target = Array.isArray(result) ? result[0] : result;
            assert.ok(target, `${line}:${name}: ${JSON.stringify(result)}`);
            assert.equal(target.range.start.line, targetLine);
            assertDocumentUri(target.uri);
        }
        // Literal format arguments must not hide either branch from navigation/usages.
        const formatLines = text.split('\n');
        const formatLine = formatLines.findIndex(line => line.includes('return FString::Printf'));
        for (const name of ['RecordFormatOrder', 'ThrowFormatOrder']) {
            const declarationLine = formatLines.findIndex(line => line.startsWith(`int ${name}(`));
            const occurrences = [...formatLines[formatLine].matchAll(new RegExp(name, 'g'))];
            for (const occurrence of occurrences) {
                const result = await request('textDocument/definition', {
                    textDocument: document, position: { line: formatLine, character: occurrence.index + 1 },
                });
                const target = Array.isArray(result) ? result[0] : result;
                assert.ok(target, `Missing format argument definition: ${name} at ${occurrence.index}`);
                assert.equal(target.range.start.line, declarationLine);
                assertDocumentUri(target.uri);
            }
            const usages = await request('textDocument/references', {
                ...at(declarationLine, name), context: { includeDeclaration: false },
            });
            assert.deepEqual(usages.map(usage => [usage.range.start.line, usage.range.start.character])
                .sort((a, b) => a[1] - b[1]), occurrences.map(occurrence => [formatLine, occurrence.index]));
            for (const usage of usages) {
                assert.equal(formatLines[formatLine].slice(usage.range.start.character, usage.range.end.character), name);
                assertDocumentUri(usage.uri);
            }
        }
        const rootInfo = await notification(message => message.method === 'ccscript/scriptRoots');
        assert.ok(rootInfo.params.roots.some(root => root.prefix === 'Plugin.SidePlugin.'));
        const symbolsOf = uri => request('textDocument/documentSymbol', { textDocument: { uri } });
        const peerUri = pathToFileURL(peer).href;
        assert.ok((await symbolsOf(peerUri)).some(symbol => symbol.name.includes('OtherValue')));
        for (const file of ignored) {
            const uri = pathToFileURL(file).href;
            assert.equal(await symbolsOf(uri), null);
            send({ method: 'textDocument/didOpen', params: { textDocument: {
                uri, languageId: 'ccscript', version: 1, text: 'int Wrong() { return 1; }'
            }}});
            send({ method: 'workspace/didChangeWatchedFiles', params: { changes: [{uri, type: 1}] } });
            assert.equal(await symbolsOf(uri), null);
        }
        const moved = join(pluginRoot, 'Moved.ccs');
        require('node:fs').renameSync(peer, moved);
        const movedUri = pathToFileURL(moved).href;
        send({ method: 'workspace/didChangeWatchedFiles', params: { changes: [
            {uri: peerUri, type: 3}, {uri: movedUri, type: 1}
        ] } });
        assert.equal(await symbolsOf(peerUri), null);
        assert.ok((await symbolsOf(movedUri)).some(symbol => symbol.name.includes('OtherValue')));
        const crossFile = await request('textDocument/definition', at(20, 'RemoteValue'));
        const remoteTarget = Array.isArray(crossFile) ? crossFile[0] : crossFile;
        assert.ok(remoteTarget, JSON.stringify(crossFile));
        assert.equal(fileURLToPath(remoteTarget.uri).toLowerCase(), remoteFilename.toLowerCase());
        assert.equal(await request('ccscript/cppSymbol', at(12, 'Local')), null);
        assert.equal(await request('ccscript/cppSymbol', at(21, 'Tick')), null);
        // Native source navigation must also work before any UE database arrives.
        const offlineText = require('node:fs').readFileSync(resolve(__dirname, 'fixtures/SourceNavigation.ccs'), 'utf8');
        const offlineDocument = { uri: pathToFileURL(join(script, 'SourceNavigation.ccs')).toString() };
        send({ method: 'textDocument/didOpen', params: { textDocument: {
            ...offlineDocument, languageId: 'ccscript', version: 1, text: offlineText,
        }}});
        for (const [snippet, word, owner, kind] of [
            ['class AOfflineActor', 'AActor', 'AActor', 'type'],
            ['void MoveOther', 'FVector', 'FVector', 'type'],
            ['FString StringValue', 'FString', 'FString', 'type'],
            ['Other.SetActorLocation', 'SetActorLocation', 'AActor', 'function'],
            ['Location.X', 'X', 'FVector', 'property'],
            ['Values.Add', 'Add', 'TMap', 'function'],
            ['TMap<int, int>', 'TMap', 'TMap', 'type'],
            ['TSet<int>', 'TSet', 'TSet', 'type'],
            ...['FindOrAdd', 'Contains', 'Remove', 'Empty', 'Num'].map(name => [`Values.${name}`, name, 'TMap', 'function']),
            ...['Add', 'Contains', 'Remove', 'Empty', 'Num'].map(name => [`UniqueValues.${name}`, name, 'TSet', 'function']),
            ['        GetActorLocation()', 'GetActorLocation', 'AActor', 'function'],
            ['UAtocNativeCallFixture::Invoke', 'Invoke', 'UAtocNativeCallFixture', 'function'],
            ['UAtocNativeCallFixture::Invoke', 'UAtocNativeCallFixture', 'UAtocNativeCallFixture', 'type'],
            ['SpawnActor(AOfflineActor)', 'SpawnActor', '__', 'function'],
            ['void UseEnum', 'ETeleportType', 'ETeleportType', 'type'],
        ]) {
            const lines = offlineText.split('\n');
            const line = lines.findIndex(value => value.includes(snippet));
            const target = await request('ccscript/cppSymbol', { textDocument: offlineDocument,
                position: { line, character: lines[line].indexOf(word) + 1 } });
            assert.ok([target, ...(target?.alternatives || [])].some(value => value?.typeName == owner && value.kind == kind),
                `${snippet}: ${JSON.stringify(target)}`);
            assert.equal(target.sourceOnly, true);
            assert.equal(target.canNavigateViaUnreal, false);
        }
        const unknownLine = offlineText.split('\n').findIndex(line => line.includes('Unknown.GetActorLocation'));
        assert.equal(await request('ccscript/cppSymbol', { textDocument: offlineDocument,
            position: { line: unknownLine, character: offlineText.split('\n')[unknownLine].indexOf('GetActorLocation') + 1 } }), null,
            'An untyped receiver must not resolve to a same-named member on a different class');
        for (const [snippet, word, typeName, steps] of [
            ...['GetKey', 'GetValue', 'SetValue', 'RemoveCurrent'].map(name =>
                [`MapIt.${name}`, name, 'TMap<FName, FVector>', [{ kind: 'method', name: 'Iterator' }]]),
            ['MapIt.GetValue().X', 'X', 'TMap<FName, FVector>',
                [{ kind: 'method', name: 'Iterator' }, { kind: 'method', name: 'GetValue' }]],
            ['ExplicitIt.GetKey', 'GetKey', 'TMap<FName, FVector>', [{ kind: 'method', name: 'Iterator' }]],
            ['AliasIt.GetValue', 'GetValue', 'TMap<FName, FVector>', [{ kind: 'method', name: 'Iterator' }]],
            ['Vector : Vectors', 'X', 'TArray<FVector>', [{ kind: 'foreach', name: '' }]],
            ['Vector : UniqueVectors', 'X', 'TSet<FVector>', [{ kind: 'foreach', name: '' }]],
        ]) {
            const lines = offlineText.split('\n');
            const line = lines.findIndex(value => value.includes(snippet));
            const target = await request('ccscript/cppSymbol', { textDocument: offlineDocument,
                position: { line, character: lines[line].indexOf(word) + 1 } });
            assert.deepEqual(target?.receiver, { typeName: typeName.replace(/\s/g, ''), steps }, `${snippet}: ${JSON.stringify(target)}`);
            assert.equal(target.sourceOnly, true);
            assert.equal(target.canNavigateViaUnreal, false);
        }
        for (const [line, name] of [[3, 'DefaultTarget'], [12, 'Local']]) {
            const hover = await request('textDocument/hover', at(line, name));
            assert.ok(JSON.stringify(hover).includes(name), `${line}:${name}: ${JSON.stringify(hover)}`);
        }
        const xorHover = await request('textDocument/hover', at(30, 'Xored'));
        assert.ok(JSON.stringify(xorHover).includes('bool'), `Boolean comparison must infer bool: ${JSON.stringify(xorHover)}`);
        const signature = await request('textDocument/signatureHelp', at(3, '19', 0));
        assert.ok(signature.signatures[0].label.includes('DefaultTarget'), JSON.stringify(signature));
        const completion = await request('textDocument/completion', at(13, 'Count', 3));
        assert.ok(completion.some(item => item.label === 'Count'), JSON.stringify(completion));
        const references = await request('textDocument/references', { ...at(12, 'Local'), context: { includeDeclaration: true } });
        assert.ok(references.length >= 2, JSON.stringify(references));
        for (const reference of references) assertDocumentUri(reference.uri);
        // Definitions search outwards; calls resolve back to definitions. The references
        // response must omit declarations when Rider asks for actual usages only.
        for (const [line, word, usageLines] of [[0, 'DefaultTarget', [3, 5, 5]], [9, 'Tick', [21]], [11, 'Local', [12]]]) {
            const usages = await request('textDocument/references', { ...at(line, word), context: { includeDeclaration: false } });
            assert.deepEqual(usages.map(value => value.range.start.line).sort((a, b) => a - b), usageLines,
                `${line}:${word}: ${JSON.stringify(usages)}`);
        }
        const rename = await request('textDocument/rename', { ...at(12, 'Local'), newName: 'RenamedLocal' });
        const edits = Object.values(rename.changes || {}).flat().concat((rename.documentChanges || []).flatMap(change => change.edits || []));
        assert.equal(edits.filter(edit => edit.newText === 'RenamedLocal').length, 2, JSON.stringify(rename));
        assert.equal(Object.keys(rename.changes || {}).length, 1);
        assertDocumentUri(Object.keys(rename.changes)[0]);
        const remoteUri = pathToFileURL(remoteFilename).toString();
        send({ method: 'textDocument/didOpen', params: { textDocument: {
            uri: remoteUri, languageId: 'ccscript', version: 1,
            text: 'int RemoteValue() { return 42; }',
        }}});
        const remoteReferences = await request('textDocument/references', {
            ...at(20, 'RemoteValue'), context: { includeDeclaration: true },
        });
        assert.equal(remoteReferences.length, 2, JSON.stringify(remoteReferences));
        const remoteUsages = await request('textDocument/references', {
            textDocument: { uri: remoteUri }, position: { line: 0, character: 7 }, context: { includeDeclaration: false },
        });
        assert.equal(remoteUsages.length, 1, JSON.stringify(remoteUsages));
        assert.equal(remoteUsages[0].range.start.line, 20);
        assertDocumentUri(remoteUsages[0].uri);
        const remoteRename = await request('textDocument/rename', {
            textDocument: { uri: remoteUri }, position: { line: 0, character: 7 }, newName: 'RenamedRemote',
        });
        assert.equal(Object.keys(remoteRename.changes || {}).length, 2, JSON.stringify(remoteRename));
        assert.equal(Object.values(remoteRename.changes || {}).flat()
            .filter(edit => edit.newText === 'RenamedRemote').length, 2, JSON.stringify(remoteRename));
        const semantic = await request('textDocument/semanticTokens/full', { textDocument: document });
        assert.ok(semantic.data.length > 0 && semantic.data.length % 5 === 0, JSON.stringify(semantic));
        const colored = [];
        let colorLine = 0, colorColumn = 0;
        for (let i = 0; i < semantic.data.length; i += 5) {
            const [lineDelta, columnDelta, length, type] = semantic.data.slice(i, i + 5);
            colorLine += lineDelta;
            colorColumn = lineDelta ? columnDelta : colorColumn + columnDelta;
            colored.push({ line: colorLine, column: colorColumn, length,
                text: text.split('\n')[colorLine].slice(colorColumn, colorColumn + length),
                type: expectedSemanticTypes[type] });
        }
        for (const [name, type] of [['EColorMode', 'typename_enum'], ['Idle', 'enum_constant'], ['Field', 'struct_member_variable']]) {
            const matches = colored.filter(token => token.text === name);
            assert.ok(matches.length >= 2, JSON.stringify(matches));
            assert.ok(matches.every(token => token.type === `ccscript_${type}`), JSON.stringify(matches));
        }
        const overloaded = colored.filter(token => token.type === 'ccscript_overloaded_operator');
        assert.equal(overloaded.length, 1, JSON.stringify(overloaded));
        assert.equal(overloaded[0].text, '+');
        assert.equal(overloaded[0].column, text.split('\n')[overloaded[0].line].indexOf('+ Right'));
        const folds = await request('textDocument/foldingRange', { textDocument: document });
        assert.ok(folds.some(range => range.startLine <= 10 && range.endLine >= 13), JSON.stringify(folds));
        assert.ok(folds.every(range => range.startLine < range.endLine));
        const selections = await request('textDocument/selectionRange', {
            textDocument: document, positions: [at(12, 'Local').position, at(0, 'Third').position],
        });
        for (const [index, name] of ['Local', 'Third'].entries()) {
            let selection = selections[index];
            const lines = text.split('\n');
            assert.equal(lines[selection.range.start.line].slice(selection.range.start.character, selection.range.end.character), name);
            let depth = 0;
            while (selection.parent) {
                const key = position => position.line * 10000 + position.character;
                assert.ok(key(selection.parent.range.start) <= key(selection.range.start));
                assert.ok(key(selection.parent.range.end) >= key(selection.range.end));
                selection = selection.parent;
                ++depth;
            }
            assert.ok(depth >= 2);
        }
        const stopped = { start: { line: 13, character: 8 }, end: { line: 13, character: 8 } };
        const inline = await request('textDocument/inlineValue', {
            textDocument: document, range: stopped, context: { frameId: 0, stoppedLocation: stopped },
        });
        for (const name of ['DeltaSeconds', 'Local', 'Count'])
            assert.ok(inline.some(value => value.variableName === name), JSON.stringify(inline));

        if (withUnreal) {
        // An actual compiler error must still reach the IDE after removal of local grammar diagnostics.
        // Simulate the UE protocol's Diagnostics frame, including a Unicode message and a spaced path.
        const int = value => { const buffer = Buffer.alloc(4); buffer.writeInt32LE(value); return buffer; };
        const string = value => { const buffer = Buffer.from(value + '\0', 'utf8'); return Buffer.concat([int(buffer.length), buffer]); };
        const edited = text + '\nint UnsavedTarget() { return 11; }\nint UnsavedCaller() { return UnsavedTarget(); }';
        send({ method: 'textDocument/didChange', params: {
            textDocument: { ...document, version: 2 }, contentChanges: [{ text: edited }],
        }});
        await request('textDocument/hover', at(12, 'Local'));
        const database = {
            AActor: { properties: { ActorHiddenInGame: ['bool'] }, methods: [
                { name: 'GetActorLocation', return: 'FVector', const: true, ufunction: true, unrealname: 'K2_GetActorLocation' },
                { name: 'SetActorLocation', return: 'bool', args: [{ name: 'NewLocation', type: 'FVector' }], ufunction: true, unrealname: 'K2_SetActorLocation' },
            ] },
            FVector: { isStruct: true, properties: { X: ['float64'], Y: ['float64'], Z: ['float64'] }, methods: [] },
            ETeleportType: { isEnum: true, properties: {}, methods: [] },
        };
        const dbBody = string(JSON.stringify(database));
        for (const socket of sockets) {
            socket.write(Buffer.concat([int(dbBody.length), Buffer.from([2]), dbBody]));
            socket.write(Buffer.from([0, 0, 0, 0, 26]));
        }
        await notification(message => message.method === 'ccscript/unrealStatus' && message.params.state === 'ready');
        // A partial or stale UE database must not disable indexed source navigation.
        for (const [snippet, word, owner] of [
            ['FString StringValue', 'FString', 'FString'],
            ['Values.Add', 'Add', 'TMap'],
            ['UAtocNativeCallFixture::Invoke', 'Invoke', 'UAtocNativeCallFixture'],
        ]) {
            const lines = offlineText.split('\n');
            const line = lines.findIndex(value => value.includes(snippet));
            const target = await request('ccscript/cppSymbol', { textDocument: offlineDocument,
                position: { line, character: lines[line].indexOf(word) + 1 } });
            assert.equal(target?.typeName, owner, `${snippet} after partial UE database: ${JSON.stringify(target)}`);
            assert.equal(target.sourceOnly, true);
            assert.equal(target.canNavigateViaUnreal, false);
        }
        for (const [line, name, owner, kind, cppName, viaUnreal] of [
            [22, 'AActor', 'AActor', 'type', 'AActor', true],
            [23, 'FVector', 'FVector', 'type', 'FVector', false],
            [23, 'GetActorLocation', 'AActor', 'function', 'K2_GetActorLocation', true],
            [24, 'X', 'FVector', 'property', 'X', false],
            [25, 'SetActorLocation', 'AActor', 'function', 'K2_SetActorLocation', true],
            [27, 'GetActorLocation', 'AActor', 'function', 'K2_GetActorLocation', true],
            [28, 'ActorHiddenInGame', 'AActor', 'property', 'ActorHiddenInGame', true],
            [29, 'ETeleportType', 'ETeleportType', 'enum', 'ETeleportType', false],
        ]) {
            const target = await request('ccscript/cppSymbol', at(line, name));
            if (kind === 'function') assert.ok(Array.isArray(target.parameterTypes), 'Carry the resolved native overload signature');
            const { parameterTypes, ...identity } = target;
            assert.deepEqual(identity, {
                typeName: owner, symbolName: name, cppName, kind, canNavigateViaUnreal: viaUnreal,
            });
        }
        assert.equal(ueRequests.filter(message => message.type === 21).length, 0,
            'Resolving targets must not open an editor during Ctrl+hover');
        for (const [line, name] of [[23, 'GetActorLocation'], [25, 'SetActorLocation']])
            assert.equal(await request('textDocument/implementation', at(line, name)), null);
        const start = Date.now();
        while (ueRequests.filter(message => message.type === 21).length < 2 && Date.now() - start < 2000)
            await new Promise(resolve => setTimeout(resolve, 10));
        const goto = ueRequests.filter(message => message.type === 21).map(message => {
            const typeLength = message.body.readInt32LE(0);
            const nameLength = message.body.readInt32LE(4 + typeLength);
            return [message.body.subarray(4, 3 + typeLength).toString(),
                message.body.subarray(8 + typeLength, 7 + typeLength + nameLength).toString()];
        });
        assert.deepEqual(goto, [['AActor', 'GetActorLocation'], ['AActor', 'SetActorLocation']]);
        // A category matrix, not a whitelist of individual engine functions. This
        // includes the user's three examples and symbols introduced after startup.
        const { readFileSync } = require('node:fs');
        const nativeText = readFileSync(resolve(__dirname, 'fixtures/NativeNavigation.ccs'), 'utf8');
        const nativeFilename = join(script, 'NativeNavigation.ccs');
        writeFileSync(nativeFilename, nativeText);
        const nativeDocument = { uri: pathToFileURL(nativeFilename).toString() };
        const nativeLines = nativeText.split('\n');
        function probeAt(snippet, word, occurrence = 0) {
            const line = nativeLines.findIndex(value => value.includes(snippet));
            assert.ok(line >= 0, snippet);
            const escaped = word.replace(/[.*+?^${}()|[\]\\]/g, '\\$&');
            const matches = [...nativeLines[line].matchAll(new RegExp(`(?<![\\w])${escaped}(?![\\w])`, 'g'))];
            const character = matches[occurrence]?.index ?? -1;
            assert.ok(character >= 0, `${snippet}: ${word}`);
            return { textDocument: nativeDocument, position: { line, character: character + 1 } };
        }
        async function deliverTypes(types) {
            const prior = new Set(notifications);
            const body = string(JSON.stringify(types));
            for (const socket of sockets) {
                socket.write(Buffer.concat([int(body.length), Buffer.from([2]), body]));
                socket.write(Buffer.from([0, 0, 0, 0, 26]));
            }
            await notification(message => !prior.has(message) && message.method === 'ccscript/unrealStatus' && message.params.state === 'ready');
        }
        const nativeTypes = JSON.parse(readFileSync(resolve(__dirname, 'fixtures/native-types.json')));
        await deliverTypes(nativeTypes);
        send({ method: 'textDocument/didOpen', params: { textDocument: { ...nativeDocument,
            languageId: 'ccscript', version: 1, text: nativeText } } });
        for (const [snippet, word, owner, kind, occurrence = 0] of [
            ['return SpawnActor', 'SpawnActor', '__', 'function'],
            ['return UAtocNative', 'UAtocNativeCallFixture', 'UAtocNativeCallFixture', 'type'],
            ['return UAtocNative', 'Invoke', 'UAtocNativeCallFixture', 'function'],
            ['It.GetKey().Value', 'GetKey', 'TMapIterator', 'function'],
            ['It.RemoveCurrent', 'RemoveCurrent', 'TMapIterator', 'function'],
            ['Replacement = It.GetValue', 'GetValue', 'TMapIterator', 'function'],
            ['It.SetValue', 'SetValue', 'TMapIterator', 'function'],
            ['Copy.GetValue', 'GetValue', 'TMapIterator', 'function'],
            ['Parent.GetActorLocation', 'GetActorLocation', 'AActor', 'function'],
            ['Parent.GetActorLocation', 'X', 'FVector', 'property'],
            ['auto Iterator = Actor.DynamicScoresByKey.Iterator', 'Iterator', 'TMap', 'function', 1],
            ['MathFixture::Length', 'Length', '__MathFixture', 'function', 1],
            ['MathFixture::Length', 'MathFixture', '__MathFixture', 'namespace'],
            ['auto Now = GlobalClock', 'GlobalClock', '__', 'function'],
            ['EFixtureMode::Second', 'EFixtureMode', 'EFixtureMode', 'enum'],
            ['EFixtureMode::Second', 'Second', 'EFixtureMode', 'enumValue'],
            ['Actor.ActorHiddenInGame', 'ActorHiddenInGame', 'AActor', 'property'],
            ['Actor.SharedNativeName', 'SharedNativeName', 'AActor', 'function'],
            ['TMap<FOverloadValue', 'TMap', 'TMap', 'type'],
            ['void ContainerNavigation', 'TSet', 'TSet', 'type'],
            ...['Add', 'Contains', 'Remove', 'FindOrAdd', 'Empty', 'Num'].map(name => [`    Map.${name}`, name, 'TMap', 'function']),
            ...['Add', 'Contains', 'Remove', 'Empty', 'Num', 'Iterator'].map(name => [`Set.${name}`, name, 'TSet', 'function']),
            ['SetIt.Proceed', 'Proceed', 'TSetIterator', 'function'],
            ['auto Name = FName', 'FName', 'FName', 'type'],
        ]) {
            const target = await request('ccscript/cppSymbol', probeAt(snippet, word, occurrence));
            assert.ok(target, `Native ${snippet}: ${word} was unresolved`);
            assert.equal(target.typeName, owner, `${snippet}: ${JSON.stringify(target)}`);
            assert.equal(target.kind, kind, `${snippet}: ${JSON.stringify(target)}`);
        }
        for (const [snippet, word, declaration, occurrence = 0] of [
            ['return SpawnActor', 'AActorFixture', 'class AActorFixture'],
            ['return UAtocNative', 'AddScore', 'int AddScore', 1],
            ['return UAtocNative', 'AddScore', 'int AddScore', 2],
            ['It.GetKey().Value', 'Value', 'struct FOverloadValue'],
            ['Replacement.Value', 'Value', 'struct FNonPOD'],
            ['Copy.GetValue().Value', 'Value', 'struct FNonPOD'],
            ['Iterator.GetValue().Text', 'Text', 'struct FNonPOD'],
            ['for (auto Value : Items)', 'Value.Value', 'struct FNonPOD'],
            ['for (auto Outer : Nested)', 'Value.Text', 'struct FNonPOD'],
            ['Spawned.AddScore', 'AddScore', 'int AddScore'],
            ['NamedSpawned.AddScore', 'AddScore', 'int AddScore'],
            ['SpawnActor(AActorFixture).AddScore', 'AddScore', 'int AddScore'],
            ['ReorderedSpawned.AddScore', 'AddScore', 'int AddScore'],
        ]) {
            const pos = probeAt(snippet, word, occurrence);
            if (word.includes('.')) pos.position.character += word.indexOf('.') + 1;
            const result = await request('textDocument/definition', pos);
            const targets = Array.isArray(result) ? result : result ? [result] : [];
            assert.ok(targets.some(target => target.range.start.line === nativeLines.findIndex(line => line.includes(declaration))),
                `${snippet}: ${word}: ${JSON.stringify(targets)}`);
        }
        const accessors = await request('ccscript/cppSymbol', probeAt('Actor.Health', 'Health'));
        assert.deepEqual([accessors.cppName, ...(accessors.alternatives || []).map(value => value.cppName)].sort(), ['GetHealth','SetHealth'], JSON.stringify(accessors));
        const navigation = await request('ccscript/navigation', probeAt('Parent.GetActorLocation', 'GetActorLocation'));
        assert.deepEqual(navigation.definitions, []);
        assert.equal(navigation.symbol.cppName, 'K2_GetActorLocation');
        const nativeReferences = await request('ccscript/nativeReferences', { cppName: 'K2_GetActorLocation', names: ['GetActorLocation'] });
        assert.ok(nativeReferences.some(ref => ref.location.uri === nativeDocument.uri && ref.text === 'GetActorLocation'));
        assert.ok(nativeReferences.every(ref => ref.symbol.cppName === 'K2_GetActorLocation'));
        assert.deepEqual(await request('ccscript/nativeReferences', { cppName: 'K2_GetActorLocation', names: ['GetActorLocation'] }), nativeReferences,
            'Warm semantic reference index must preserve the complete result');
        assert.deepEqual(await request('textDocument/definition', probeAt('auto Now = GlobalClock', 'GlobalClock')), [],
            'An unrelated script overload must not hide a native call');
        for (const [snippet, word, type] of [['for (auto It =', 'It', 'TMapIterator'], ['auto Copy = It', 'Copy', 'TMapIterator'], ['auto Spawned =', 'Spawned', 'AActorFixture'], ['auto NamedSpawned =', 'NamedSpawned', 'AActorFixture']]) {
            const hover = await request('textDocument/hover', probeAt(snippet, word));
            assert.ok(JSON.stringify(hover).includes(type), `${snippet}: ${JSON.stringify(hover)}`);
        }
        const memberCompletion = await request('textDocument/completion', probeAt('It.SetValue', 'SetValue'));
        assert.ok(memberCompletion.some(item => item.label.includes('SetValue')), JSON.stringify(memberCompletion));
        for (const snippet of ['UAtocNativeCallFixture::LaterAdded', 'Iterator.LaterAdded']) {
            const target = await request('ccscript/cppSymbol', probeAt(snippet, 'LaterAdded'));
            assert.equal(target?.sourceOnly, true, `A member absent from UE still needs a source fallback: ${JSON.stringify(target)}`);
            assert.equal(target.canNavigateViaUnreal, false);
        }
        nativeTypes.__UAtocNativeCallFixture.methods.push({ name: 'LaterAdded', args: [{ name: 'Target', type: 'UObject' }], ufunction: true });
        nativeTypes.TMapIterator.methods.push({ name: 'LaterAdded', return: 'V&' });
        const beforeRegistration = await request('ccscript/nativeReferences', { cppName: 'LaterAdded', names: ['LaterAdded'] });
        assert.ok(beforeRegistration.some(ref => ref.symbol.sourceOnly), 'Index the source fallback before native registration arrives');
        await deliverTypes({ __UAtocNativeCallFixture: nativeTypes.__UAtocNativeCallFixture, TMapIterator: nativeTypes.TMapIterator });
        const afterRegistration = await request('ccscript/nativeReferences', { cppName: 'LaterAdded', names: ['LaterAdded'] });
        assert.ok(afterRegistration.some(ref => !ref.symbol.sourceOnly), 'A refreshed native registration must invalidate cached semantic references');
        for (const [snippet, owner] of [['UAtocNativeCallFixture::LaterAdded','UAtocNativeCallFixture'], ['Iterator.LaterAdded','TMapIterator']]) {
            const target = await request('ccscript/cppSymbol', probeAt(snippet, 'LaterAdded'));
            assert.equal(target?.typeName, owner, `A newly registered member was not refreshed: ${JSON.stringify(target)}`);
        }
        // Unsaved script declarations added later are available without restarting the server.
        const added = nativeText + '\nint AddedLater() { return 1; }\nint UseAddedLater() { return AddedLater(); }';
        send({ method: 'textDocument/didChange', params: { textDocument: { ...nativeDocument, version: 2 }, contentChanges: [{ text: added }] } });
        const addedResult = await request('textDocument/definition', { textDocument: nativeDocument,
            position: { line: nativeLines.length + 1, character: added.split('\n')[nativeLines.length + 1].lastIndexOf('AddedLater') + 1 } });
        assert.equal((Array.isArray(addedResult) ? addedResult[0] : addedResult)?.range.start.line, nativeLines.length);
        const beforeAddedCall = await request('ccscript/nativeReferences', { cppName: 'K2_GetActorLocation', names: ['GetActorLocation'] });
        const newCall = added + '\nvoid NewNativeCall(AActor Other) { Other.GetActorLocation(); }'
            + '\nvoid GetActorLocation() {}\nvoid ScriptOnlyCall() { GetActorLocation(); }'
            + '\n// GetActorLocation must not be counted as a call\nFString NameOnly = "GetActorLocation";';
        send({ method: 'textDocument/didChange', params: { textDocument: { ...nativeDocument, version: 3 }, contentChanges: [{ text: newCall }] } });
        await request('textDocument/documentSymbol', { textDocument: nativeDocument });
        const afterAddedCall = await request('ccscript/nativeReferences', { cppName: 'K2_GetActorLocation', names: ['GetActorLocation'] });
        assert.equal(afterAddedCall.length, beforeAddedCall.length + 1, 'Unsaved new native calls must refresh the reference index');
        const afterTypes = await request('textDocument/definition', {
            textDocument: document, position: { line: text.split('\n').length + 1, character: 35 },
        });
        const unsavedTarget = Array.isArray(afterTypes) ? afterTypes[0] : afterTypes;
        assert.ok(unsavedTarget, JSON.stringify(afterTypes));
        assert.equal(unsavedTarget.range.start.line, text.split('\n').length);
        assertDocumentUri(unsavedTarget.uri);
        const errorText = '测试 compiler error: expected expression';
        const body = Buffer.concat([string(filename.replaceAll('\\', '/')), int(1), string(errorText), int(4), int(10), int(1), int(0)]);
        for (const socket of sockets) socket.write(Buffer.concat([int(body.length), Buffer.from([0]), body]));
        const diagnostics = await notification(message => message.method === 'textDocument/publishDiagnostics'
            && message.params.diagnostics.some(diagnostic => diagnostic.message === errorText));
        const error = diagnostics.params.diagnostics.find(diagnostic => diagnostic.message === errorText);
        assertDocumentUri(diagnostics.params.uri);
        assert.equal(error.severity, 1);
        assert.equal(error.range.start.line, 3);
        assert.ok(error.range.end.character <= text.split('\n')[3].length);

        // UE asset edits must wait for the client's asynchronous applyEdit acknowledgement before saving.
        function replaceAsset(content) {
            const payload = Buffer.concat([string('ExampleAsset'), int(1), string(content)]);
            for (const socket of sockets) socket.write(Buffer.concat([int(payload.length), Buffer.from([35]), payload]));
        }
        replaceAsset('Count = 42;');
        const apply = await notification(message => message.method === 'workspace/applyEdit');
        assertDocumentUri(Object.keys(apply.params.edit.changes)[0]);
        assert.ok(JSON.stringify(apply.params.edit).includes('Count = 42;'));
        await request('textDocument/hover', at(12, 'Local')); // Allow other requests while applyEdit is pending.
        assert.equal(notifications.filter(message => message.method === 'ccscript/wantSave').length, 0);
        send({ id: apply.id, result: { applied: true } });
        const save = await notification(message => message.method === 'ccscript/wantSave');
        // Positional JSON-RPC parameters: the single parameter is the URI list.
        assertDocumentUri(save.params[0][0]);
        replaceAsset('Count = 99;');
        const rejected = await notification(message => message.method === 'workspace/applyEdit' && message.id !== apply.id);
        send({ id: rejected.id, result: { applied: false, failureReason: 'read only' } });
        const failure = await notification(message => message.method === 'window/showMessageRequest' && message.params.message.includes('read only'));
        send({ id: failure.id, result: null });
        assert.equal(notifications.filter(message => message.method === 'ccscript/wantSave').length, 1);
        for (const socket of sockets) socket.destroy();
        await notification(message => message.method === 'ccscript/unrealStatus' && message.params.state === 'disconnected');
        }
        await request('shutdown', null);
        send({ method: 'exit' });
        await new Promise(resolve => child.once('exit', resolve));
        assert.equal(child.exitCode, 0, stderr);
        assert.equal(stderr, '');
    } finally {
        child.kill();
        for (const socket of sockets) socket.destroy();
        if (unreal.listening) await new Promise(resolve => unreal.close(resolve));
        // This is solely the disposable directory created by this test.
        if (process.platform === 'win32') {
            const literal = `'${folder.replaceAll("'", "''")}'`;
            const shell = 'powershell.exe';
            const run = command => execFileSync(shell, ['-NoProfile', '-NonInteractive', '-Command', command]);
            run(`$target = Get-Item -LiteralPath ${literal}; if ($target.Attributes -band [IO.FileAttributes]::ReparsePoint) { throw 'Unexpected reparse point' }; if (Get-ChildItem -LiteralPath ${literal} -Recurse -Attributes ReparsePoint) { throw 'Unexpected nested reparse point' }`);
            run(`Remove-Item -LiteralPath ${literal} -Recurse -ErrorAction Stop`);
            run(`if (Test-Path -LiteralPath ${literal}) { throw 'Temporary folder was not removed' }`);
        } else {
            rmSync(folder, { recursive: true });
        }
    }
});

function cleanupTempDir(folder) {
    if (process.platform === 'win32') {
        const literal = `'${folder.replaceAll("'", "''")}'`;
        const run = command => execFileSync('powershell.exe', ['-NoProfile', '-NonInteractive', '-Command', command]);
        run(`if (Test-Path -LiteralPath ${literal}) { $target = Get-Item -LiteralPath ${literal}; if ($target.Attributes -band [IO.FileAttributes]::ReparsePoint) { throw 'Unexpected reparse point' }; if (Get-ChildItem -LiteralPath ${literal} -Recurse -Attributes ReparsePoint) { throw 'Unexpected nested reparse point' }; Remove-Item -LiteralPath ${literal} -Recurse -ErrorAction Stop }`);
    } else {
        rmSync(folder, { recursive: true, force: true });
    }
}

async function startLspClient(initParams) {
    const child = spawn(process.execPath, [resolve(__dirname, '../dist/server.js'), '--stdio'], { stdio: 'pipe' });
    child.stdin.on('error', () => {});
    let stderr = '';
    child.stderr.on('data', data => { stderr += data; });
    const pending = new Map();
    const notifications = [];
    const waiters = new Set();
    let buffer = Buffer.alloc(0);
    let nextId = 0;
    child.stdout.on('data', chunk => {
        buffer = Buffer.concat([buffer, chunk]);
        while (true) {
            const headerEnd = buffer.indexOf('\r\n\r\n');
            if (headerEnd < 0) break;
            const header = buffer.subarray(0, headerEnd).toString();
            const length = Number(/Content-Length:\s*(\d+)/i.exec(header)?.[1]);
            assert.ok(Number.isFinite(length), header);
            if (buffer.length < headerEnd + 4 + length) break;
            const message = JSON.parse(buffer.subarray(headerEnd + 4, headerEnd + 4 + length));
            buffer = buffer.subarray(headerEnd + 4 + length);
            if (message.id != null && pending.has(message.id)) {
                pending.get(message.id)(message);
                pending.delete(message.id);
            } else if (message.method) {
                notifications.push(message);
                for (const notify of waiters) notify();
            }
        }
    });
    const send = message => {
        const payload = Buffer.from(JSON.stringify({ jsonrpc: '2.0', ...message }));
        child.stdin.write(`Content-Length: ${payload.length}\r\n\r\n`);
        child.stdin.write(payload);
    };
    const requestRaw = (method, params) => new Promise((resolvePromise, reject) => {
        const id = ++nextId;
        const timer = setTimeout(() => reject(new Error(`${method} timed out; ${stderr}`)), 10000);
        pending.set(id, msg => { clearTimeout(timer); resolvePromise(msg); });
        send({ id, method, params });
    });
    const request = async (method, params) => {
        const msg = await requestRaw(method, params);
        assert.equal(msg.error, undefined, JSON.stringify(msg.error));
        return msg.result;
    };
    const notification = (predicate, timeoutMs = 5000, label = '', fromIndex = 0) => {
        const hit = notifications.slice(fromIndex).find(predicate);
        if (hit) return Promise.resolve(hit);
        return new Promise((resolvePromise, reject) => {
            const timer = setTimeout(() => { waiters.delete(check); reject(new Error(`Notification timeout (${label}): received=${JSON.stringify(notifications.slice(fromIndex).map(n => n.method + (n.params?.uri ? ':' + n.params.diagnostics?.length : '')))}; ${stderr}`)); }, timeoutMs);
            const check = () => {
                const found = notifications.slice(fromIndex).find(predicate);
                if (!found) return;
                clearTimeout(timer);
                waiters.delete(check);
                resolvePromise(found);
            };
            waiters.add(check);
        });
    };
    await request('initialize', initParams);
    send({ method: 'initialized', params: {} });
    return {
        child, send, request, requestRaw, notification, notifications,
        getStderr: () => stderr,
        close: async () => {
            if (child.exitCode === null) {
                try {
                    await request('shutdown', null);
                    send({ method: 'exit' });
                    await new Promise(resolvePromise => {
                        const timer = setTimeout(() => { child.kill(); resolvePromise(); }, 2000);
                        child.once('exit', () => { clearTimeout(timer); resolvePromise(); });
                    });
                } catch {
                    child.kill();
                    await new Promise(resolvePromise => child.once('exit', resolvePromise));
                }
            }
        },
    };
}

async function startMockUnrealServer() {
    const sockets = new Set();
    const server = createServer(socket => {
        sockets.add(socket);
        socket.on('error', () => {});
        socket.on('close', () => sockets.delete(socket));
    });
    await new Promise(resolvePromise => server.listen(0, '127.0.0.1', resolvePromise));
    const port = server.address().port;
    const int = value => { const b = Buffer.alloc(4); b.writeInt32LE(value); return b; };
    const str = value => { const b = Buffer.from(value + '\0', 'utf8'); return Buffer.concat([int(b.length), b]); };
    return {
        port,
        sendDatabase: db => {
            const body = str(JSON.stringify(db));
            for (const s of sockets) {
                s.write(Buffer.concat([int(body.length), Buffer.from([2]), body]));
                s.write(Buffer.from([0, 0, 0, 0, 26]));
            }
        },
        sendDiagnostics: (filePath, entries) => {
            const chunks = [str(filePath.replaceAll('\\', '/')), int(entries.length)];
            for (const [msg, line, isError] of entries) {
                chunks.push(str(msg), int(line), int(1), int(isError ? 1 : 0), int(0));
            }
            const body = Buffer.concat(chunks);
            for (const s of sockets) s.write(Buffer.concat([int(body.length), Buffer.from([0]), body]));
        },
        close: async () => {
            for (const s of sockets) s.destroy();
            if (server.listening) await new Promise(resolvePromise => server.close(resolvePromise));
        },
    };
}

const samePath = (a, b) => {
    const norm = p => process.platform === 'win32' ? resolve(p).toLowerCase() : resolve(p);
    return norm(a) === norm(b);
};
const uriMatchesFile = (uri, filePath) => {
    try { return samePath(fileURLToPath(uri), filePath); } catch { return false; }
};

async function waitUntil(fn, timeoutMs = 5000) {
    const start = Date.now();
    while (true) {
        const val = await fn();
        if (val) return val;
        if (Date.now() - start > timeoutMs) throw new Error('waitUntil timed out');
        await new Promise(r => setTimeout(r, 50));
    }
}

test('A1: standalone single .ccs file supports completion, definition, hover, and diagnostics without workspace folders', async () => {
    const folder = mkdtempSync(join(tmpdir(), 'ccs-a1-'));
    const unreal = await startMockUnrealServer();
    try {
        const file = join(folder, 'SoloScript.ccs');
        const text = [
            'int ComputeScore(int Base) { return Base + 42; }',
            'class USoloActor {',
            '    int Run() { return ComputeScore(7); }',
            '}',
        ].join('\n');
        writeFileSync(file, text);
        const client = await startLspClient({
            processId: process.pid, rootUri: null, workspaceFolders: [], capabilities: {},
            initializationOptions: { unrealCCScript: { unrealConnectionPort: unreal.port } },
        });
        try {
            const uri = pathToFileURL(file).href;
            client.send({ method: 'textDocument/didOpen', params: { textDocument: { uri, languageId: 'ccscript', version: 1, text } } });
            const doc = { uri };
            const def = await client.request('textDocument/definition', { textDocument: doc, position: { line: 2, character: text.split('\n')[2].indexOf('ComputeScore') + 2 } });
            const target = Array.isArray(def) ? def[0] : def;
            assert.equal(target?.range.start.line, 0);
            const hover = await client.request('textDocument/hover', { textDocument: doc, position: { line: 2, character: text.split('\n')[2].indexOf('ComputeScore') + 2 } });
            assert.ok(JSON.stringify(hover).includes('ComputeScore'));
            const comp = await client.request('textDocument/completion', { textDocument: doc, position: { line: 2, character: text.split('\n')[2].indexOf('ComputeScore') + 4 } });
            assert.ok(comp.some(item => item.label === 'ComputeScore'));

            await client.notification(m => m.method === 'ccscript/unrealStatus' && m.params.state === 'loading', 5000, 'loading');
            unreal.sendDatabase({ UObject: { properties: {}, methods: [] } });
            await client.notification(m => m.method === 'ccscript/unrealStatus' && m.params.state === 'ready', 5000, 'ready');

            const broken = text + '\nint badSoloFunc() { return 1; }';
            const beforeBroken = client.notifications.length;
            client.send({ method: 'textDocument/didChange', params: { textDocument: { uri, version: 2 }, contentChanges: [{ text: broken }] } });
            const diag = await client.notification(m => m.method === 'textDocument/publishDiagnostics' && uriMatchesFile(m.params.uri, file) && m.params.diagnostics.length > 0, 5000, 'badSoloFunc', beforeBroken);
            assert.ok(diag.params.diagnostics.some(d => d.message.includes('badSoloFunc')));
            const beforeClear = client.notifications.length;
            client.send({ method: 'textDocument/didChange', params: { textDocument: { uri, version: 3 }, contentChanges: [{ text }] } });
            await client.notification(m => m.method === 'textDocument/publishDiagnostics' && uriMatchesFile(m.params.uri, file) && m.params.diagnostics.length === 0, 5000, 'clearBad', beforeClear);
            const beforeUe = client.notifications.length;
            unreal.sendDiagnostics(file, [['UE error: MissingSymbol', 4, true]]);
            const ueDiag = await client.notification(m => m.method === 'textDocument/publishDiagnostics' && uriMatchesFile(m.params.uri, file) && m.params.diagnostics.some(d => d.message.includes('MissingSymbol')), 5000, 'ueDiag', beforeUe);
            assert.ok(ueDiag);
            const beforeUeClear = client.notifications.length;
            unreal.sendDiagnostics(file, []);
            await client.notification(m => m.method === 'textDocument/publishDiagnostics' && uriMatchesFile(m.params.uri, file) && m.params.diagnostics.length === 0, 5000, 'ueClear', beforeUeClear);
        } finally {
            await client.close();
        }
    } finally {
        await unreal.close();
        cleanupTempDir(folder);
    }
});

test('A2 & A3: owner-rooted namespaces isolate colliding plugins and honor DefaultEngine.ini roots', async () => {
    const folder = mkdtempSync(join(tmpdir(), 'ccs-a2a3-'));
    try {
        const ws = join(folder, 'Workspace');
        const proj = join(ws, 'HostProj');
        const uprojScript = join(proj, 'Script');
        const alphaScript = join(proj, 'Plugins', 'CCTModuleAlpha', 'Script', 'Common');
        const betaScript = join(proj, 'Plugins', 'CCTModuleBeta', 'Script', 'Common');
        const funcScript = join(ws, 'UnrealEngine', 'Engine', 'Plugins', 'CCScriptUnreal', 'CCScriptTestFunc', 'Script', 'Tests');
        const testsScript = join(ws, 'UnrealEngine', 'Engine', 'Plugins', 'CCScriptUnreal', 'CCScriptTests', 'Script', 'Probes');
        for (const d of [join(proj, 'Config'), uprojScript, alphaScript, betaScript, funcScript, testsScript]) mkdirSync(d, { recursive: true });
        writeFileSync(join(proj, 'HostProj.uproject'), JSON.stringify({ FileVersion: 3, Plugins: [{ Name: 'CCTModuleAlpha', Enabled: true }, { Name: 'CCTModuleBeta', Enabled: true }] }));
        writeFileSync(join(proj, 'Config', 'DefaultEngine.ini'), '[/Script/CCScript.CCScriptSettings]\n+AdditionalScriptPlugins=CCScriptTestFunc\n');
        writeFileSync(join(proj, 'Plugins', 'CCTModuleAlpha', 'CCTModuleAlpha.uplugin'), JSON.stringify({ FileVersion: 3, CanContainContent: true }));
        writeFileSync(join(proj, 'Plugins', 'CCTModuleBeta', 'CCTModuleBeta.uplugin'), JSON.stringify({ FileVersion: 3, CanContainContent: true }));
        writeFileSync(join(ws, 'UnrealEngine', 'Engine', 'Plugins', 'CCScriptUnreal', 'CCScriptTestFunc', 'CCScriptTestFunc.uplugin'), JSON.stringify({ FileVersion: 3, EnabledByDefault: true }));
        writeFileSync(join(ws, 'UnrealEngine', 'Engine', 'Plugins', 'CCScriptUnreal', 'CCScriptTests', 'CCScriptTests.uplugin'), JSON.stringify({ FileVersion: 3, EnabledByDefault: true, CanContainContent: false }));

        const alphaFile = join(alphaScript, 'Shared.ccs');
        const betaFile = join(betaScript, 'Shared.ccs');
        const hostFile = join(uprojScript, 'TestPluginModules.ccs');
        const funcFile = join(funcScript, 'TestCalls.ccs');
        const ignoredTestsFile = join(testsScript, 'ExcludedProbe.ccs');

        const alphaText = [
            'namespace Metrics {',
            '    int Base() { return 19; }',
            '}',
            'int Value() { return 101; }',
            'class UPluginAlphaItem : public UObject {',
            '    int GetAlphaTag() { return 7; }',
            '}',
        ].join('\n');
        const betaText = [
            'int Value() { return 202; }',
            'class UPluginBetaItem : public CCTModuleAlpha::UPluginAlphaItem {',
            '    int GetBetaTag() { return GetAlphaTag() + 1; }',
            '}',
        ].join('\n');
        const hostText = [
            'int RunChecks() {',
            '    int a = CCTModuleAlpha::Value();',
            '    int b = CCTModuleBeta::Value();',
            '    int m = CCTModuleAlpha::Metrics::Base();',
            '    return a + b + m;',
            '}',
        ].join('\n');
        writeFileSync(alphaFile, alphaText);
        writeFileSync(betaFile, betaText);
        writeFileSync(hostFile, hostText);
        writeFileSync(funcFile, 'int FuncModuleHelper() { return 33; }\n');
        writeFileSync(ignoredTestsFile, 'int ExcludedTestProbeSymbol() { return 99; }\n');

        const { scriptRoots } = loadShared('scripts');
        const discovered = scriptRoots([uprojScript]);
        assert.ok(discovered.some(r => r.namespace === 'CCScriptTestFunc'), JSON.stringify(discovered));
        assert.ok(!discovered.some(r => r.namespace === 'CCScriptTests'), JSON.stringify(discovered));

        const client = await startLspClient({
            processId: process.pid,
            rootUri: pathToFileURL(uprojScript).href,
            workspaceFolders: [{ uri: pathToFileURL(uprojScript).href, name: 'Script' }],
            capabilities: {},
        });
        try {
            const rootsNote = await client.notification(m => m.method === 'ccscript/scriptRoots');
            assert.ok(rootsNote.params.roots.some(r => r.namespace === 'CCScriptTestFunc'));
            assert.ok(!rootsNote.params.roots.some(r => r.namespace === 'CCScriptTests'));

            const hostUri = pathToFileURL(hostFile).href;
            client.send({ method: 'textDocument/didOpen', params: { textDocument: { uri: hostUri, languageId: 'ccscript', version: 1, text: hostText } } });
            const alphaUri = pathToFileURL(alphaFile).href;
            const betaUri = pathToFileURL(betaFile).href;
            const norm = u => process.platform === 'win32' ? u.toLowerCase() : u;

            const hostLines = hostText.split('\n');
            const defAlpha = await client.request('textDocument/definition', { textDocument: { uri: hostUri }, position: { line: 1, character: hostLines[1].indexOf('Value') + 1 } });
            assert.equal(norm((Array.isArray(defAlpha) ? defAlpha[0] : defAlpha)?.uri), norm(alphaUri));
            const defBeta = await client.request('textDocument/definition', { textDocument: { uri: hostUri }, position: { line: 2, character: hostLines[2].indexOf('Value') + 1 } });
            assert.equal(norm((Array.isArray(defBeta) ? defBeta[0] : defBeta)?.uri), norm(betaUri));
            const defBase = await client.request('textDocument/definition', { textDocument: { uri: hostUri }, position: { line: 3, character: hostLines[3].indexOf('Base') + 1 } });
            assert.equal(norm((Array.isArray(defBase) ? defBase[0] : defBase)?.uri), norm(alphaUri));
            assert.equal((Array.isArray(defBase) ? defBase[0] : defBase)?.range.start.line, 1);

            const nsComp = await client.request('textDocument/completion', { textDocument: { uri: hostUri }, position: { line: 1, character: hostLines[1].indexOf('Value') } });
            assert.ok(nsComp.some(c => c.label === 'Value'));
            assert.ok(nsComp.some(c => c.label === 'Metrics'));

            client.send({ method: 'textDocument/didOpen', params: { textDocument: { uri: betaUri, languageId: 'ccscript', version: 1, text: betaText } } });
            const betaLines = betaText.split('\n');
            const defInherit = await client.request('textDocument/definition', { textDocument: { uri: betaUri }, position: { line: 2, character: betaLines[2].indexOf('GetAlphaTag') + 2 } });
            assert.equal(norm((Array.isArray(defInherit) ? defInherit[0] : defInherit)?.uri), norm(alphaUri));
            assert.equal((Array.isArray(defInherit) ? defInherit[0] : defInherit)?.range.start.line, 5);

            const betaRefs = await client.request('textDocument/references', { textDocument: { uri: betaUri }, position: { line: 0, character: 5 }, context: { includeDeclaration: false } });
            assert.equal(betaRefs.length, 1, JSON.stringify(betaRefs));
            assert.equal(norm(betaRefs[0].uri), norm(hostUri));
            assert.equal(betaRefs[0].range.start.line, 2);

            const betaRename = await client.request('textDocument/rename', { textDocument: { uri: betaUri }, position: { line: 0, character: 5 }, newName: 'BetaRenamedValue' });
            const renameFor = f => Object.entries(betaRename.changes).find(([u]) => uriMatchesFile(u, f))?.[1];
            assert.equal(renameFor(alphaFile), undefined, 'Renaming Beta::Value must not edit Alpha');
            assert.ok(renameFor(betaFile)?.length >= 1, 'Renaming Beta::Value must edit Beta declaration');
            assert.equal(renameFor(hostFile)?.[0].range.start.line, 2);

            const prepImplicitNs = await client.requestRaw('textDocument/prepareRename', { textDocument: { uri: hostUri }, position: { line: 1, character: hostLines[1].indexOf('CCTModuleAlpha') + 2 } });
            assert.ok(prepImplicitNs.error, 'Implicit owner namespace must reject rename');

            const funcSym = await client.request('workspace/symbol', { query: 'FuncModuleHelper' });
            assert.ok(funcSym.some(s => s.name === 'CCScriptTestFunc::FuncModuleHelper()'), JSON.stringify(funcSym));
            const testProbeSym = await client.request('workspace/symbol', { query: 'ExcludedTestProbeSymbol' });
            assert.equal(testProbeSym.length, 0);
        } finally {
            await client.close();
        }
    } finally {
        cleanupTempDir(folder);
    }
});

test('A4, A5 & A6: watchScripts lifecycle, exact .ccs casing/non-.ccs exclusion, and CJK/space diagnostics', async () => {
    const folder = mkdtempSync(join(tmpdir(), 'ccs-a4a6-'));
    const unreal = await startMockUnrealServer();
    try {
        const script = join(folder, 'GameProj', 'Script');
        const cjkDir = join(script, '测试目录');
        mkdirSync(cjkDir, { recursive: true });
        writeFileSync(join(folder, 'GameProj', 'GameProj.uproject'), JSON.stringify({ FileVersion: 3 }));
        const mainFile = join(script, 'Main.ccs');
        const ignoredAs = join(script, 'Legacy.as');
        const ignoredUpper = join(script, 'Upper.CCS');
        const ignoredV2 = join(script, 'Draft.ccs.v2');
        const cjkFile = join(cjkDir, '带空格 文件.ccs');

        writeFileSync(mainFile, 'int MainEntry() { return 1; }\n');
        writeFileSync(ignoredAs, 'int IgnoredAsSymbol() { return 1; }\n');
        writeFileSync(ignoredUpper, 'int IgnoredUpperSymbol() { return 1; }\n');
        writeFileSync(ignoredV2, 'int IgnoredV2Symbol() { return 1; }\n');
        writeFileSync(cjkFile, 'class badCjkType {}\nint CjkBroken() { return 1; }\n');

        const client = await startLspClient({
            processId: process.pid,
            rootUri: pathToFileURL(script).href,
            workspaceFolders: [{ uri: pathToFileURL(script).href, name: 'Script' }],
            initializationOptions: { watchScripts: true, unrealCCScript: { unrealConnectionPort: unreal.port } },
            capabilities: {},
        });
        try {
            await client.notification(m => m.method === 'ccscript/unrealStatus' && m.params.state === 'loading');
            unreal.sendDatabase({ UObject: { properties: {}, methods: [] } });
            await client.notification(m => m.method === 'ccscript/unrealStatus' && m.params.state === 'ready');

            const badDiag = await client.notification(m => m.method === 'textDocument/publishDiagnostics' && uriMatchesFile(m.params.uri, cjkFile) && m.params.diagnostics.length > 0);
            assert.ok(badDiag.params.diagnostics.some(d => d.message.includes('badCjkType')));
            unreal.sendDiagnostics(cjkFile, [['UE error on CJK path', 1, true]]);
            const ueDiag = await client.notification(m => m.method === 'textDocument/publishDiagnostics' && uriMatchesFile(m.params.uri, cjkFile) && m.params.diagnostics.some(d => d.message === 'UE error on CJK path'));
            assert.ok(ueDiag);
            unreal.sendDiagnostics(cjkFile, []);
            writeFileSync(cjkFile, 'class UCjkFixed {}\nint CjkFixed() { return 7; }\n');
            await client.notification(m => m.method === 'textDocument/publishDiagnostics' && uriMatchesFile(m.params.uri, cjkFile) && m.params.diagnostics.length === 0);

            for (const ignored of ['IgnoredAsSymbol', 'IgnoredUpperSymbol', 'IgnoredV2Symbol']) {
                const res = await client.request('workspace/symbol', { query: ignored });
                assert.equal(res.length, 0, ignored);
            }

            const dynFile = join(script, 'DynamicAdded.ccs');
            writeFileSync(dynFile, 'int DynamicAlphaSym() { return 5; }\n');
            await waitUntil(async () => (await client.request('workspace/symbol', { query: 'DynamicAlphaSym' })).some(s => s.name === 'GameProj::DynamicAlphaSym()'));

            writeFileSync(dynFile, 'int DynamicBetaSym() { return 6; }\n');
            await waitUntil(async () => (await client.request('workspace/symbol', { query: 'DynamicBetaSym' })).some(s => s.name === 'GameProj::DynamicBetaSym()'));
            assert.equal((await client.request('workspace/symbol', { query: 'DynamicAlphaSym' })).length, 0);

            const upperRenamed = join(script, 'DynamicAdded.CCS');
            require('node:fs').renameSync(dynFile, upperRenamed);
            await waitUntil(async () => (await client.request('workspace/symbol', { query: 'DynamicBetaSym' })).length === 0);

            const delFile = join(script, 'DynamicDelete.ccs');
            writeFileSync(delFile, 'int DynamicDeleteSym() { return 9; }\n');
            await waitUntil(async () => (await client.request('workspace/symbol', { query: 'DynamicDeleteSym' })).some(s => s.name === 'GameProj::DynamicDeleteSym()'));
            require('node:fs').unlinkSync(delFile);
            await waitUntil(async () => (await client.request('workspace/symbol', { query: 'DynamicDeleteSym' })).length === 0);
        } finally {
            await client.close();
        }
    } finally {
        await unreal.close();
        cleanupTempDir(folder);
    }
});

test('Batch 1: LSP loads offline NativeApiSnapshot and cli_check reports structured JSON diagnostics', async () => {
    const folder = mkdtempSync(join(tmpdir(), 'ccs-snap-'));
    try {
        const proj = join(folder, 'SnapProj');
        const script = join(proj, 'Script');
        const saved = join(proj, 'Saved', 'CCScript');
        mkdirSync(script, { recursive: true });
        mkdirSync(saved, { recursive: true });
        writeFileSync(join(proj, 'SnapProj.uproject'), JSON.stringify({ FileVersion: 3 }));
        writeFileSync(join(saved, 'NativeApiSnapshot.json'), JSON.stringify({
            schemaVersion: 1,
            project: 'SnapProj',
            settings: { floatIsFloat64: false },
            chunks: [{
                UObject: { properties: {}, methods: [] },
                AActor: {
                    inherits: 'UObject',
                    properties: {},
                    methods: [{ name: 'GetActorLocation', return: 'FVector', const: true, ufunction: true }],
                },
                FVector: { isStruct: true, properties: { X: ['float64'] }, methods: [] },
            }],
        }));

        const validFile = join(script, 'SnapValid.ccs');
        const validText = [
            'class ASnapActor : public AActor',
            '{',
            '    FVector ReadLoc()',
            '    {',
            '        return GetActorLocation();',
            '    }',
            '};',
        ].join('\n');
        writeFileSync(validFile, validText);

        // Ensure dist/cli_check.js runs cleanly on valid project with snapshot.
        const cliJs = resolve(__dirname, '../dist/cli_check.js');
        const okOut = execFileSync(process.execPath, [cliJs, script, '--json'], { encoding: 'utf8' });
        const okJson = JSON.parse(okOut);
        assert.equal(okJson.schemaVersion, 1);
        assert.equal(okJson.ok, true, okOut);
        assert.equal(okJson.errorCount, 0, okOut);
        assert.ok(okJson.snapshotPath && okJson.snapshotPath.endsWith('NativeApiSnapshot.json'));

        // Verify LSP loads NativeApiSnapshot without a live Unreal socket.
        const client = await startLspClient({
            processId: process.pid,
            rootUri: pathToFileURL(script).href,
            workspaceFolders: [{ uri: pathToFileURL(script).href, name: 'Script' }],
            capabilities: {},
        });
        try {
            const uri = pathToFileURL(validFile).href;
            client.send({ method: 'textDocument/didOpen', params: { textDocument: { uri, languageId: 'ccscript', version: 1, text: validText } } });
            const comp = await client.request('textDocument/completion', { textDocument: { uri }, position: { line: 4, character: 18 } });
            assert.ok(comp.some(c => c.label === 'GetActorLocation'), 'Offline snapshot should populate native AActor methods');
            const hover = await client.request('textDocument/hover', { textDocument: { uri }, position: { line: 4, character: 18 } });
            assert.ok(JSON.stringify(hover).includes('FVector'));

            const beforeHint = client.notifications.length;
            const hintText = validText + '\nint badOfflineFunc() { return 1; }\n';
            client.send({ method: 'textDocument/didChange', params: { textDocument: { uri, version: 2 }, contentChanges: [{ text: hintText }] } });
            const diag = await client.notification(m => m.method === 'textDocument/publishDiagnostics' && uriMatchesFile(m.params.uri, validFile) && m.params.diagnostics.some(d => d.message.includes('badOfflineFunc')), 5000, 'offlineSnapshotDiag', beforeHint);
            assert.ok(diag);
        } finally {
            await client.close();
        }

        // Verify cli_check exits non-zero with structured CCS1001 diagnostic on unresolved symbol.
        writeFileSync(join(script, 'SnapBroken.ccs'), 'int BrokenEntry() { return MissingNativeCall(); }\n');
        let errOut = '';
        let exitCode = 0;
        try {
            execFileSync(process.execPath, [cliJs, script, '--json'], { encoding: 'utf8' });
        } catch (err) {
            exitCode = err.status;
            errOut = err.stdout || '';
        }
        assert.equal(exitCode, 1);
        const failJson = JSON.parse(errOut);
        assert.equal(failJson.ok, false);
        assert.ok(failJson.errorCount >= 1);
        assert.ok(failJson.diagnostics.some(d => d.code === 'CCS1001' && d.message.includes('MissingNativeCall') && d.line === 1), errOut);
    } finally {
        cleanupTempDir(folder);
    }
});

test('Batch 2: cli_dbg status, inspect, reload, v3 conditional/logpoint break & DebugOutput golden frames', async () => {
    const net = require('node:net');
    const { execFile } = require('node:child_process');
    const execFileAsync = (cmd, args) => new Promise((res, rej) => {
        execFile(cmd, args, { encoding: 'utf8' }, (err, stdout, stderr) => {
            if (err) { err.stdout = stdout; err.stderr = stderr; rej(err); }
            else res({ stdout, stderr });
        });
    });
    const folder = mkdtempSync(join(tmpdir(), 'ccs-dbg-'));
    try {
        const proj = join(folder, 'DbgProj');
        const scriptDir = join(proj, 'Script', 'Game');
        mkdirSync(scriptDir, { recursive: true });
        writeFileSync(join(proj, 'DbgProj.uproject'), JSON.stringify({ FileVersion: 3 }));
        const scriptFile = join(scriptDir, 'DbgActor.ccs');
        writeFileSync(scriptFile, 'class ADbgActor : public AActor\n{\n    void Tick(float Delta)\n    {\n        int Hp = 50;\n    }\n};\n');

        function encFString(str) {
            const nonAscii = /[^\x00-\x7f]/.test(str);
            const txt = str + '\0';
            const body = Buffer.from(txt, nonAscii ? 'utf16le' : 'utf8');
            const hdr = Buffer.alloc(4);
            hdr.writeInt32LE(nonAscii ? -(str.length + 1) : body.length, 0);
            return Buffer.concat([hdr, body]);
        }
        function decFString(buf, state) {
            let count = buf.readInt32LE(state.o);
            state.o += 4;
            const ucs2 = count < 0;
            if (ucs2) count = -count;
            if (count === 0) return '';
            const byteLen = ucs2 ? count * 2 : count;
            let s = buf.toString(ucs2 ? 'utf16le' : 'utf8', state.o, state.o + byteLen);
            state.o += byteLen;
            if (s.endsWith('\0')) s = s.slice(0, -1);
            return s;
        }
        // UE Server->Client wire frame: 4B Body.Num() + 1B MsgType + Body.
        function packServerMsg(type, body) {
            const hdr = Buffer.alloc(5);
            hdr.writeUInt32LE(body.length, 0);
            hdr.writeUInt8(type, 4);
            return Buffer.concat([hdr, body]);
        }

        const received = [];
        const server = net.createServer((socket) => {
            let pending = Buffer.alloc(0);
            socket.on('data', (chunk) => {
                pending = Buffer.concat([pending, chunk]);
                while (pending.length >= 5) {
                    const len = pending.readUInt32LE(0);
                    const type = pending.readUInt8(4);
                    // Client->Server wire frame: 4B (1 + Body.Num()) + 1B MsgType + Body.
                    const bodyLen = len - 1;
                    if (bodyLen < 0 || bodyLen > pending.length - 5) break;
                    const payload = pending.subarray(5, 5 + bodyLen);
                    pending = pending.subarray(5 + bodyLen);
                    const st = { o: 0 };
                    if (type === 41) { // RequestDebugControl
                        const action = decFString(payload, st);
                        decFString(payload, st);
                        received.push({ type, action });
                        const reply = action === 'reload'
                            ? { ok: true, action, reloadedFiles: 1, diagnostics: [] }
                            : { ok: true, action, debugServerVersion: 3, cctStatus: { enabled: true } };
                        socket.write(packServerMsg(42, encFString(JSON.stringify(reply))));
                    } else if (type === 39) { // RequestRuntimeInspect
                        const filter = decFString(payload, st);
                        received.push({ type, filter });
                        socket.write(packServerMsg(40, encFString(JSON.stringify({ schemaVersion: 1, counts: { matched: 1 }, slots: [{ owner: filter || 'DbgActor', effectiveMode: 'cct_native' }] }))));
                    } else if (type === 3) { // StartDebugging
                        const adapterVer = payload.readInt32LE(0);
                        received.push({ type, adapterVer });
                        const ver = Buffer.alloc(4);
                        ver.writeInt32LE(3, 0);
                        socket.write(packServerMsg(33, ver));
                    } else if (type === 10) { // SetBreakpoint
                        const file = decFString(payload, st);
                        const line = payload.readInt32LE(st.o); st.o += 4;
                        const id = payload.readInt32LE(st.o); st.o += 4;
                        const mod = decFString(payload, st);
                        const cond = st.o < payload.length ? decFString(payload, st) : '';
                        const hit = st.o < payload.length ? decFString(payload, st) : '';
                        const log = st.o < payload.length ? decFString(payload, st) : '';
                        received.push({ type, file, line, id, mod, cond, hit, log });
                        if (log) {
                            const lineBuf = Buffer.alloc(4);
                            lineBuf.writeInt32LE(line, 0);
                            socket.write(packServerMsg(43, Buffer.concat([encFString('console'), encFString('hp=50'), encFString(file), lineBuf])));
                        } else {
                            socket.write(packServerMsg(11, Buffer.concat([encFString('breakpoint'), encFString(''), encFString('')])));
                        }
                    } else if (type === 7) { // RequestCallStack
                        const countBuf = Buffer.alloc(4); countBuf.writeInt32LE(1, 0);
                        const lineBuf = Buffer.alloc(4); lineBuf.writeInt32LE(5, 0);
                        socket.write(packServerMsg(8, Buffer.concat([countBuf, encFString('ADbgActor::Tick'), encFString(scriptFile.replace(/\\/g, '/')), lineBuf, encFString('Project.DbgProj.Game.DbgActor')])));
                    } else if (type === 19) { // RequestEvaluate
                        const expr = decFString(payload, st);
                        socket.write(packServerMsg(20, Buffer.concat([encFString(expr), encFString('50'), encFString('int'), Buffer.alloc(4)])));
                    } else {
                        received.push({ type });
                    }
                }
            });
        });

        await new Promise(resolve => server.listen(0, '127.0.0.1', resolve));
        const port = server.address().port;
        try {
            const dbgJs = resolve(__dirname, '../dist/cli_dbg.js');
            const stOut = JSON.parse((await execFileAsync(process.execPath, [dbgJs, 'status', '--port', String(port), '--json'])).stdout);
            assert.equal(stOut.ok, true);
            assert.equal(stOut.debugServerVersion, 3);

            const reloadOut = JSON.parse((await execFileAsync(process.execPath, [dbgJs, 'reload', '--port', String(port), '--json'])).stdout);
            assert.equal(reloadOut.ok, true);
            assert.equal(reloadOut.reloadedFiles, 1);

            const inspOut = JSON.parse((await execFileAsync(process.execPath, [dbgJs, 'inspect', 'DbgActor', '--port', String(port), '--json'])).stdout);
            assert.equal(inspOut.slots[0].effectiveMode, 'cct_native');

            const logOut = JSON.parse((await execFileAsync(process.execPath, [dbgJs, 'break', `${scriptFile}:5`, '--log', 'hp={Hp}', '--condition', 'Hp > 10', '--hit', '>= 1', '--port', String(port), '--json'])).stdout);
            assert.equal(logOut.mode, 'logpoint');
            assert.equal(logOut.logs[0].output, 'hp=50');
            assert.ok(received.some(r => r.type === 10 && r.cond === 'Hp > 10' && r.hit === '>= 1' && r.log === 'hp={Hp}' && r.mod === 'Project.DbgProj.Game.DbgActor'));

            const brkOut = JSON.parse((await execFileAsync(process.execPath, [dbgJs, 'break', `${scriptFile}:5`, '--condition', 'Hp == 50', '--eval', 'Hp', '--port', String(port), '--json'])).stdout);
            assert.equal(brkOut.mode, 'breakpoint');
            assert.equal(brkOut.callStack[0].line, 5);
            assert.equal(brkOut.evaluations[0].value, '50');
            assert.ok(received.some(r => r.type === 3 && r.adapterVer === 3));
            assert.ok(received.some(r => r.type === 4)); // StopDebugging
        } finally {
            server.close();
        }
    } finally {
        cleanupTempDir(folder);
    }
});

test('Compiler parity diagnostics: CCS1002 float32/float64, CCS2003 int division, CCS2004 double->float narrowing', () => {
    const { execFileSync } = require('node:child_process');
    const folder = mkdtempSync(join(tmpdir(), 'ccs-parity-'));
    try {
        const proj = join(folder, 'ParityProj');
        const script = join(proj, 'Script');
        mkdirSync(join(proj, 'Config'), { recursive: true });
        mkdirSync(join(proj, 'Saved', 'CCScript'), { recursive: true });
        mkdirSync(script, { recursive: true });
        writeFileSync(join(proj, 'ParityProj.uproject'), JSON.stringify({ FileVersion: 3 }));
        writeFileSync(join(proj, 'Config', 'DefaultEngine.ini'), '[Core]\n[/Script/CCScriptCode.CCScriptSettings]\nbScriptFloatIsFloat64=False\nbDeprecateDoubleType=False\n');
        writeFileSync(join(proj, 'Saved', 'CCScript', 'NativeApiSnapshot.json'), JSON.stringify({
            schemaVersion: 1,
            project: 'ParityProj',
            settings: { floatIsFloat64: false },
            chunks: [{
                FString: {
                    isStruct: true,
                    properties: {},
                    methods: [],
                },
                Math: {
                    isNamespace: true,
                    properties: {},
                    methods: [{
                        name: 'IntegerDivisionTrunc',
                        return: 'int',
                        args: [{ name: 'Value', type: 'int' }, { name: 'DivideBy', type: 'int' }],
                    }],
                },
            }],
        }));

        const badFile = join(script, 'ParityErrors.ccs');
        writeFileSync(badFile, [
            '// float64 float32 inside comment must be ignored',
            'float NarrowReturn(double D)',
            '{',
            '    return D;',
            '}',
            'void RunTests()',
            '{',
            '    float64 LegacyD = 1.0;',
            '    float32 LegacyF = 1.0f;',
            '    int A = 10;',
            '    int B = A / 3;',
            '    A /= 2;',
            '    double Src = 2.5;',
            '    float NarrowInit = Src;',
            '    float NarrowAssign = 0.0f;',
            '    NarrowAssign = Src;',
            '    FString IgnoreText = "float64 and float32 in string";',
            '}',
        ].join('\n'));

        const cleanFile = join(script, 'ParityClean.ccs');
        writeFileSync(cleanFile, [
            'float CleanFunc(double D)',
            '{',
            '    float Lit = 0.0;',
            '    float Explicit = float(D);',
            '    float FloatDiv = float(10) / 3.0f;',
            '    int SafeInt = Math::IntegerDivisionTrunc(10, 3);',
            '    return float(D);',
            '}',
        ].join('\n'));

        const cliJs = resolve(__dirname, '../dist/cli_check.js');

        let badOut = '';
        let badExit = 0;
        try {
            execFileSync(process.execPath, [cliJs, proj, '--file', badFile, '--json'], { encoding: 'utf8' });
        } catch (err) {
            badExit = err.status;
            badOut = err.stdout || '';
        }
        assert.equal(badExit, 1, badOut);
        const badJson = JSON.parse(badOut);
        assert.equal(badJson.errorCount, 2, badOut);
        const ccs1002 = badJson.diagnostics.filter(d => d.code === 'CCS1002');
        assert.equal(ccs1002.length, 2, badOut);
        assert.ok(ccs1002.some(d => d.line === 8 && d.message.includes("'double'")));
        assert.ok(ccs1002.some(d => d.line === 9 && d.message.includes("'float'")));

        const ccs2003 = badJson.diagnostics.filter(d => d.code === 'CCS2003');
        assert.equal(ccs2003.length, 2, badOut);
        assert.ok(ccs2003.some(d => d.line === 11));
        assert.ok(ccs2003.some(d => d.line === 12));

        const ccs2004 = badJson.diagnostics.filter(d => d.code === 'CCS2004');
        assert.equal(ccs2004.length, 3, badOut);
        assert.ok(ccs2004.some(d => d.line === 4));
        assert.ok(ccs2004.some(d => d.line === 14));
        assert.ok(ccs2004.some(d => d.line === 16));

        const cleanOut = execFileSync(process.execPath, [cliJs, proj, '--file', cleanFile, '--json'], { encoding: 'utf8' });
        const cleanJson = JSON.parse(cleanOut);
        assert.equal(cleanJson.ok, true, cleanOut);
        assert.equal(cleanJson.errorCount, 0, cleanOut);
        assert.equal(cleanJson.warningCount, 0, cleanOut);
    } finally {
        cleanupTempDir(folder);
    }
});

test('cli_dbg check sends RequestDebugControl("check") with options and maps ok to exit code', async () => {
    const net = require('node:net');
    const { execFile } = require('node:child_process');
    const { promisify } = require('node:util');
    const execFileAsync = promisify(execFile);
    const cliDbgJs = resolve(__dirname, '../dist/cli_dbg.js');
    const received = [];
    let nextOk = true;

    const readFString = (buf, offset) => {
        const count = buf.readInt32LE(offset);
        offset += 4;
        if (count === 0) return { value: '', offset };
        if (count > 0) {
            let s = buf.toString('utf8', offset, offset + count);
            if (s.endsWith('\0')) s = s.slice(0, -1);
            return { value: s, offset: offset + count };
        }
        const byteCount = (-count) * 2;
        let s = buf.toString('utf16le', offset, offset + byteCount);
        if (s.endsWith('\0')) s = s.slice(0, -1);
        return { value: s, offset: offset + byteCount };
    };

    const writeFString = (str) => {
        if (!str) return Buffer.alloc(4);
        const body = Buffer.from(str + '\0', 'utf8');
        const out = Buffer.alloc(4 + body.length);
        out.writeInt32LE(body.length, 0);
        body.copy(out, 4);
        return out;
    };

    const server = net.createServer((socket) => {
        let pending = Buffer.alloc(0);
        socket.on('data', (chunk) => {
            pending = Buffer.concat([pending, chunk]);
            while (pending.length >= 5) {
                const msgLen = pending.readUInt32LE(0);
                const msgType = pending.readUInt8(4);
                const bodyLen = msgLen - 1;
                if (bodyLen < 0 || bodyLen > pending.length - 5) break;
                const body = pending.subarray(5, 5 + bodyLen);
                pending = pending.subarray(5 + bodyLen);
                if (msgType !== 41) continue;

                const act = readFString(body, 0);
                const pay = readFString(body, act.offset);
                const parsedPayload = JSON.parse(pay.value || '{}');
                received.push({ action: act.value, payload: parsedPayload });

                const replyJson = JSON.stringify({
                    ok: nextOk,
                    action: 'check',
                    compiledCleanly: nextOk,
                    ranReload: true,
                    reloadedFiles: 1,
                    errorCount: nextOk ? 0 : 1,
                    warningCount: 0,
                    diagnostics: nextOk ? [] : [{ file: 'Foo.ccs', line: 10, column: 5, severity: 'error', message: 'Boom' }],
                });
                const replyBody = writeFString(replyJson);
                const hdr = Buffer.alloc(5);
                hdr.writeUInt32LE(replyBody.length, 0);
                hdr.writeUInt8(42, 4);
                socket.write(Buffer.concat([hdr, replyBody]));
            }
        });
    });

    await new Promise(resolveListen => server.listen(0, '127.0.0.1', resolveListen));
    const port = server.address().port;
    try {
        const { stdout: okOut } = await execFileAsync(
            process.execPath,
            [cliDbgJs, 'check', '--port', String(port), '--file', 'Foo.ccs', '--force', '--all', '--no-warnings', '--json'],
            { encoding: 'utf8' }
        );
        const okJson = JSON.parse(okOut);
        assert.equal(okJson.ok, true, okOut);
        assert.equal(received.length, 1);
        assert.equal(received[0].action, 'check');
        assert.equal(received[0].payload.force, true);
        assert.equal(received[0].payload.all, true);
        assert.equal(received[0].payload.includeWarnings, false);
        assert.ok(Array.isArray(received[0].payload.files) && received[0].payload.files[0].endsWith('Foo.ccs'));

        nextOk = false;
        let failExit = 0;
        let failOut = '';
        try {
            await execFileAsync(process.execPath, [cliDbgJs, 'check', '--port', String(port), '--json'], { encoding: 'utf8' });
        } catch (err) {
            failExit = err.code;
            failOut = err.stdout || '';
        }
        assert.equal(failExit, 1, failOut);
        assert.equal(JSON.parse(failOut).errorCount, 1);
    } finally {
        await new Promise(resolveClose => server.close(resolveClose));
    }
});
