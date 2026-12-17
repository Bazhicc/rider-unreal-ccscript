import * as fs from 'node:fs';
import * as net from 'node:net';
import * as path from 'node:path';
import { EventEmitter } from 'node:events';

import { writeString } from '../../shared/unreal-string';
import {
    ScriptRoot,
    findProjectAncestor,
    moduleName,
    scriptRoots,
    sourcePath,
} from '../../shared/scripts';

enum MessageType {
    Diagnostics = 0,
    RequestDebugDatabase = 1,
    DebugDatabase = 2,
    StartDebugging = 3,
    StopDebugging = 4,
    Pause = 5,
    Continue = 6,
    RequestCallStack = 7,
    CallStack = 8,
    ClearBreakpoints = 9,
    SetBreakpoint = 10,
    HasStopped = 11,
    HasContinued = 12,
    StepOver = 13,
    StepIn = 14,
    StepOut = 15,
    EngineBreak = 16,
    RequestVariables = 17,
    Variables = 18,
    RequestEvaluate = 19,
    Evaluate = 20,
    GoToDefinition = 21,
    BreakOptions = 22,
    RequestBreakFilters = 23,
    BreakFilters = 24,
    Disconnect = 25,
    DebugDatabaseFinished = 26,
    AssetDatabaseInit = 27,
    AssetDatabase = 28,
    AssetDatabaseFinished = 29,
    FindAssets = 30,
    DebugDatabaseSettings = 31,
    PingAlive = 32,
    DebugServerVersion = 33,
    CreateBlueprint = 34,
    ReplaceAssetDefinition = 35,
    SetDataBreakpoints = 36,
    ClearDataBreakpoints = 37,
    StopPIE = 38,
    RequestRuntimeInspect = 39,
    RuntimeInspect = 40,
    RequestDebugControl = 41,
    DebugControlResult = 42,
    DebugOutput = 43,
}

class MessageReader {
    offset = 0;
    constructor(public readonly type: number, public readonly buffer: Buffer) {}

    readInt(): number {
        const v = this.buffer.readInt32LE(this.offset);
        this.offset += 4;
        return v;
    }

    readByte(): number {
        const v = this.buffer.readUInt8(this.offset);
        this.offset += 1;
        return v;
    }

    readBool(): boolean {
        return this.readInt() !== 0;
    }

    readString(): string {
        let count = this.readInt();
        const ucs2 = count < 0;
        if (ucs2) count = -count;
        if (count === 0) return '';
        let s: string;
        if (ucs2) {
            s = this.buffer.toString('utf16le', this.offset, this.offset + count * 2);
            this.offset += count * 2;
        } else {
            s = this.buffer.toString('utf8', this.offset, this.offset + count);
            this.offset += count;
        }
        if (s.endsWith('\0')) s = s.slice(0, -1);
        return s;
    }
}

function writeInt(value: number): Buffer {
    const b = Buffer.alloc(4);
    b.writeInt32LE(value, 0);
    return b;
}

class DebugClient {
    private socket: net.Socket | null = null;
    private pending: Buffer = Buffer.alloc(0);
    private events = new EventEmitter();

    async connect(host: string, port: number, timeoutMs: number): Promise<void> {
        await new Promise<void>((resolve, reject) => {
            const s = new net.Socket();
            let settled = false;
            const timer = setTimeout(() => {
                if (settled) return;
                settled = true;
                s.destroy();
                reject(new Error(`Timed out connecting to ${host}:${port}`));
            }, timeoutMs);
            s.once('error', (err) => {
                clearTimeout(timer);
                if (!settled) {
                    settled = true;
                    reject(err);
                } else {
                    this.events.emit('error', err);
                }
            });
            s.on('data', (chunk: Buffer) => {
                this.pending = Buffer.concat([this.pending, chunk]);
                while (this.pending.length >= 5) {
                    const msglen = this.pending.readUInt32LE(0);
                    const msgtype = this.pending.readUInt8(4);
                    if (msglen > this.pending.length - 5) break;
                    const payload = this.pending.subarray(5, 5 + msglen);
                    this.pending = this.pending.subarray(5 + msglen);
                    this.events.emit(`msg:${msgtype}`, new MessageReader(msgtype, payload));
                }
            });
            s.once('close', () => {
                this.events.emit('close');
            });
            s.connect(port, host, () => {
                clearTimeout(timer);
                if (settled) return;
                settled = true;
                this.socket = s;
                resolve();
            });
        });
    }

    send(type: MessageType, payload: Buffer = Buffer.alloc(0)): void {
        if (!this.socket || this.socket.destroyed) {
            throw new Error('Debug socket is not connected');
        }
        const header = Buffer.alloc(5);
        header.writeUInt32LE(1 + payload.length, 0);
        header.writeUInt8(type, 4);
        this.socket.write(Buffer.concat([header, payload]));
    }

    waitFor(type: MessageType, timeoutMs: number): Promise<MessageReader> {
        return new Promise<MessageReader>((resolve, reject) => {
            const eventName = `msg:${type}`;
            const onMsg = (msg: MessageReader) => {
                cleanup();
                resolve(msg);
            };
            const onClose = () => {
                cleanup();
                reject(new Error(`Socket closed while waiting for message ${MessageType[type] ?? type}`));
            };
            const onErr = (err: Error) => {
                cleanup();
                reject(err);
            };
            const timer = setTimeout(() => {
                cleanup();
                reject(new Error(`Timed out waiting for ${MessageType[type] ?? type} (${timeoutMs}ms)`));
            }, timeoutMs);
            const cleanup = () => {
                clearTimeout(timer);
                this.events.off(eventName, onMsg);
                this.events.off('close', onClose);
                this.events.off('error', onErr);
            };
            this.events.once(eventName, onMsg);
            this.events.once('close', onClose);
            this.events.once('error', onErr);
        });
    }

    onMessage(type: MessageType, handler: (msg: MessageReader) => void): () => void {
        const eventName = `msg:${type}`;
        this.events.on(eventName, handler);
        return () => this.events.off(eventName, handler);
    }

    disconnect(): void {
        if (!this.socket) return;
        try {
            if (!this.socket.destroyed) {
                this.send(MessageType.Disconnect);
                this.socket.end();
            }
        } catch {}
        this.socket.destroy();
        this.socket = null;
    }
}

function usage(): void {
    console.error([
        'Usage:',
        '  ccscript-dbg status [--host <h>] [--port <p>] [--timeout <ms>] [--json]',
        '  ccscript-dbg inspect [filter] [--max <n>] [--host <h>] [--port <p>] [--timeout <ms>] [--json]',
        '  ccscript-dbg reload [--host <h>] [--port <p>] [--timeout <ms>] [--json]',
        '  ccscript-dbg check [--file <path>]... [--force] [--all] [--no-warnings] [--host <h>] [--port <p>] [--timeout <ms>] [--json]',
        '  ccscript-dbg pie <start|stop> [--host <h>] [--port <p>] [--timeout <ms>] [--json]',
        '  ccscript-dbg screenshot [outPath] [--out <path>] [--show-ui] [--wait-ms <ms>] [--host <h>] [--port <p>] [--timeout <ms>] [--json]',
        '  ccscript-dbg key <keyName> [--mode <tap|down|up>] [--hold-ms <ms>] [--host <h>] [--port <p>] [--timeout <ms>] [--json]',
        '  ccscript-dbg break <file>:<line> [--condition <expr>] [--hit <expr>] [--log <msg>] [--eval <expr>]... [--locals] [--step <in|over|out>] [--pie-start] [--pie-stop] [--host <h>] [--port <p>] [--timeout <ms>] [--json]',
    ].join('\n'));
}

function parseBreakpointTarget(target: string): { file: string; line: number } | undefined {
    const colon = target.lastIndexOf(':');
    if (colon <= 0 || colon === target.length - 1) return undefined;
    const line = Number.parseInt(target.slice(colon + 1), 10);
    if (!Number.isInteger(line) || line <= 0) return undefined;
    return { file: target.slice(0, colon), line };
}

function resolveScriptModule(absFile: string): { roots: ScriptRoot[]; modName: string } {
    const dir = path.dirname(absFile);
    const projectDir = findProjectAncestor(dir);
    let roots = scriptRoots([projectDir || dir]);
    let mod = moduleName(roots, absFile);
    if (!mod) {
        const scriptAncestor = dir.split(path.sep);
        const idx = scriptAncestor.lastIndexOf('Script');
        if (idx >= 0) {
            roots = scriptRoots([scriptAncestor.slice(0, idx + 1).join(path.sep)]);
            mod = moduleName(roots, absFile);
        }
    }
    if (!mod) {
        const base = path.basename(absFile, path.extname(absFile));
        mod = base;
    }
    return { roots, modName: mod };
}

async function main(): Promise<number> {
    const argv = process.argv.slice(2);
    if (argv.length === 0 || argv[0] === '--help' || argv[0] === '-h') {
        usage();
        return argv.length === 0 ? 2 : 0;
    }

    const command = argv[0];
    let host = '127.0.0.1';
    let port = 27099;
    let timeoutMs = 15000;
    let jsonMode = false;
    let maxResults = 200;
    let condition = '';
    let hitCondition = '';
    let logMessage = '';
    const evalExprs: string[] = [];
    let captureLocals = false;
    let stepKind: 'in' | 'over' | 'out' | undefined;
    let pieStart = false;
    let pieStop = false;
    let screenshotOut = '';
    let showUI = false;
    let waitMs = 5000;
    let keyMode: 'tap' | 'down' | 'up' = 'tap';
    let holdMs = 0;
    const checkFiles: string[] = [];
    let checkForce = false;
    let checkAll = false;
    let includeWarnings = true;
    const positional: string[] = [];

    for (let i = 1; i < argv.length; ++i) {
        const arg = argv[i];
        if (arg === '--host' && i + 1 < argv.length) host = argv[++i];
        else if (arg === '--port' && i + 1 < argv.length) port = Number.parseInt(argv[++i], 10);
        else if (arg === '--timeout' && i + 1 < argv.length) timeoutMs = Number.parseInt(argv[++i], 10);
        else if (arg === '--max' && i + 1 < argv.length) maxResults = Number.parseInt(argv[++i], 10);
        else if (arg === '--condition' && i + 1 < argv.length) condition = argv[++i];
        else if (arg === '--hit' && i + 1 < argv.length) hitCondition = argv[++i];
        else if (arg === '--log' && i + 1 < argv.length) logMessage = argv[++i];
        else if (arg === '--eval' && i + 1 < argv.length) evalExprs.push(argv[++i]);
        else if (arg === '--out' && i + 1 < argv.length) screenshotOut = argv[++i];
        else if (arg === '--show-ui') showUI = true;
        else if (arg === '--wait-ms' && i + 1 < argv.length) waitMs = Number.parseInt(argv[++i], 10);
        else if (arg === '--mode' && i + 1 < argv.length) {
            const m = argv[++i];
            if (m !== 'tap' && m !== 'down' && m !== 'up') {
                console.error(`Invalid --mode value: ${m}`);
                return 2;
            }
            keyMode = m;
        } else if (arg === '--hold-ms' && i + 1 < argv.length) holdMs = Number.parseInt(argv[++i], 10);
        else if (arg === '--step' && i + 1 < argv.length) {
            const k = argv[++i];
            if (k !== 'in' && k !== 'over' && k !== 'out') {
                console.error(`Invalid --step value: ${k}`);
                return 2;
            }
            stepKind = k;
        } else if (arg === '--locals') captureLocals = true;
        else if (arg === '--pie-start') pieStart = true;
        else if (arg === '--pie-stop') pieStop = true;
        else if (arg === '--file' && i + 1 < argv.length) checkFiles.push(argv[++i]);
        else if (arg === '--force') checkForce = true;
        else if (arg === '--all') checkAll = true;
        else if (arg === '--no-warnings') includeWarnings = false;
        else if (arg === '--json') jsonMode = true;
        else if (!arg.startsWith('-')) positional.push(arg);
        else {
            console.error(`Unknown option: ${arg}`);
            usage();
            return 2;
        }
    }

    const client = new DebugClient();
    const emit = (obj: Record<string, unknown>, textSummary?: string) => {
        if (jsonMode) console.log(JSON.stringify(obj));
        else if (textSummary) console.log(textSummary);
        else console.log(JSON.stringify(obj, null, 2));
    };

    try {
        await client.connect(host, port, timeoutMs);

        if (command === 'status' || command === 'reload' || command === 'pie') {
            let action = command;
            if (command === 'pie') {
                const sub = positional[0];
                if (sub !== 'start' && sub !== 'stop') {
                    console.error('Usage: ccscript-dbg pie <start|stop>');
                    return 2;
                }
                action = sub === 'start' ? 'pie_start' : 'pie_stop';
            }
            const waitControl = client.waitFor(MessageType.DebugControlResult, timeoutMs);
            client.send(MessageType.RequestDebugControl, Buffer.concat([writeString(action), writeString('')]));
            const reply = await waitControl;
            const parsed = JSON.parse(reply.readString() || '{}');
            emit(parsed);
            return parsed.ok === false ? 1 : 0;
        }

        if (command === 'check') {
            const payload = JSON.stringify({
                files: [...checkFiles, ...positional].map(f => path.resolve(f)),
                force: checkForce,
                all: checkAll,
                includeWarnings,
            });
            const waitControl = client.waitFor(MessageType.DebugControlResult, timeoutMs);
            client.send(MessageType.RequestDebugControl, Buffer.concat([writeString('check'), writeString(payload)]));
            const reply = await waitControl;
            const parsed = JSON.parse(reply.readString() || '{}');
            emit(parsed);
            return parsed.ok === false ? 1 : 0;
        }

        if (command === 'screenshot') {
            const targetOut = screenshotOut || positional[0] || '';
            const payload = JSON.stringify({
                path: targetOut ? path.resolve(targetOut).replace(/\\/g, '/') : '',
                showUI,
                waitMs,
            });
            const effectiveTimeout = Math.max(timeoutMs, waitMs + 3000);
            const waitControl = client.waitFor(MessageType.DebugControlResult, effectiveTimeout);
            client.send(MessageType.RequestDebugControl, Buffer.concat([writeString('screenshot'), writeString(payload)]));
            const reply = await waitControl;
            const parsed = JSON.parse(reply.readString() || '{}');
            emit(parsed);
            return parsed.ok === false ? 1 : 0;
        }

        if (command === 'key') {
            const keyName = positional[0];
            if (!keyName) {
                console.error('Usage: ccscript-dbg key <keyName> [--mode <tap|down|up>] [--hold-ms <ms>] ...');
                return 2;
            }
            const payload = JSON.stringify({
                key: keyName,
                mode: keyMode,
                holdMs,
            });
            const waitControl = client.waitFor(MessageType.DebugControlResult, timeoutMs);
            client.send(MessageType.RequestDebugControl, Buffer.concat([writeString('input_key'), writeString(payload)]));
            const reply = await waitControl;
            const parsed = JSON.parse(reply.readString() || '{}');
            emit(parsed);
            return parsed.ok === false ? 1 : 0;
        }

        if (command === 'inspect') {
            const filter = positional[0] ?? '';
            const waitInspect = client.waitFor(MessageType.RuntimeInspect, timeoutMs);
            client.send(MessageType.RequestRuntimeInspect, Buffer.concat([writeString(filter), writeInt(maxResults)]));
            const reply = await waitInspect;
            const parsed = JSON.parse(reply.readString() || '{}');
            emit(parsed);
            return 0;
        }

        if (command === 'break') {
            const target = positional[0] ? parseBreakpointTarget(positional[0]) : undefined;
            if (!target) {
                console.error('Usage: ccscript-dbg break <file>:<line> ...');
                return 2;
            }
            const absFile = path.resolve(target.file);
            if (!fs.existsSync(absFile)) {
                throw new Error(`Script file not found: ${absFile}`);
            }
            const canonFile = absFile.replace(/\\/g, '/');
            const { roots, modName } = resolveScriptModule(absFile);

            const waitServerVer = client.waitFor(MessageType.DebugServerVersion, timeoutMs);
            client.send(MessageType.StartDebugging, writeInt(3));
            let debugServerVersion = 0;
            try {
                debugServerVersion = (await waitServerVer).readInt();
            } catch {}

            let debugSessionStarted = true;
            try {
                let resolvedLine = target.line;
                let adjustedSettled = false;
                const offAdjust = client.onMessage(MessageType.SetBreakpoint, (msg) => {
                    msg.readString();
                    const adjLine = msg.readInt();
                    const id = msg.readInt();
                    if (id === 1) {
                        if (adjLine > 0) resolvedLine = adjLine;
                        adjustedSettled = true;
                    }
                });

                const outputs: Array<{ category: string; output: string; source: string; line: number }> = [];
                let pausedUnexpectedly = false;
                let resolveFirstLog: (() => void) | null = null;
                const waitFirstLog = logMessage
                    ? new Promise<void>((resolve, reject) => {
                        const timer = setTimeout(() => {
                            offOut();
                            offStop();
                            reject(new Error(`Timed out waiting for DebugOutput (${timeoutMs}ms)`));
                        }, timeoutMs);
                        resolveFirstLog = () => {
                            clearTimeout(timer);
                            resolve();
                        };
                    })
                    : null;
                const offOut = logMessage
                    ? client.onMessage(MessageType.DebugOutput, (msg) => {
                        outputs.push({
                            category: msg.readString(),
                            output: msg.readString(),
                            source: msg.readString(),
                            line: msg.readInt(),
                        });
                        resolveFirstLog?.();
                    })
                    : () => {};
                const offStop = logMessage
                    ? client.onMessage(MessageType.HasStopped, () => {
                        pausedUnexpectedly = true;
                    })
                    : () => {};
                const waitStopped = !logMessage ? client.waitFor(MessageType.HasStopped, timeoutMs) : null;

                client.send(MessageType.ClearBreakpoints, Buffer.concat([writeString(canonFile), writeString(modName)]));
                const bpParts = [writeString(canonFile), writeInt(target.line), writeInt(1), writeString(modName)];
                if (condition || hitCondition || logMessage) {
                    bpParts.push(writeString(condition), writeString(hitCondition), writeString(logMessage));
                }
                client.send(MessageType.SetBreakpoint, Buffer.concat(bpParts));

                const runPieControl = async (action: 'pie_start' | 'pie_stop') => {
                    const p = client.waitFor(MessageType.DebugControlResult, timeoutMs);
                    client.send(MessageType.RequestDebugControl, Buffer.concat([writeString(action), writeString('')]));
                    const res = JSON.parse((await p).readString() || '{}');
                    if (res.ok === false) throw new Error(res.error || `${action} failed`);
                    return res;
                };

                if (pieStart) {
                    const deadline = Date.now() + 120;
                    while (!adjustedSettled && Date.now() < deadline) {
                        await new Promise(r => setTimeout(r, 20));
                    }
                    await runPieControl('pie_start');
                }

                if (logMessage) {
                    await waitFirstLog;
                    await new Promise(r => setTimeout(r, 100));
                    offAdjust();
                    offOut();
                    offStop();
                    if (pieStop) await runPieControl('pie_stop');
                    emit({
                        ok: !pausedUnexpectedly && outputs.length > 0,
                        mode: 'logpoint',
                        debugServerVersion,
                        moduleName: modName,
                        requestedLine: target.line,
                        resolvedLine,
                        pausedUnexpectedly,
                        logs: outputs,
                    });
                    return !pausedUnexpectedly && outputs.length > 0 ? 0 : 1;
                }

                const stopMsg = await waitStopped!;
                offAdjust();
                const stopReason = stopMsg.readString();
                const stopDescription = stopMsg.readString();
                const stopText = stopMsg.readString();

                const readCallStack = async () => {
                    const p = client.waitFor(MessageType.CallStack, timeoutMs);
                    client.send(MessageType.RequestCallStack);
                    const csMsg = await p;
                    const count = csMsg.readInt();
                    const frames: Array<{ name: string; source: string; line: number; module: string }> = [];
                    for (let i = 0; i < count; ++i) {
                        const name = csMsg.readString();
                        const rawSource = csMsg.readString();
                        const line = csMsg.readInt();
                        const frameMod = debugServerVersion > 0 ? csMsg.readString() : '';
                        frames.push({
                            name,
                            source: frameMod ? sourcePath(roots, rawSource, frameMod) : rawSource,
                            line,
                            module: frameMod,
                        });
                    }
                    return frames;
                };

                const callStack = await readCallStack();

                let locals: Array<{ name: string; value: string; type: string; hasMembers: boolean }> | undefined;
                if (captureLocals) {
                    const p = client.waitFor(MessageType.Variables, timeoutMs);
                    client.send(MessageType.RequestVariables, writeString('0:%local%'));
                    const vMsg = await p;
                    const count = vMsg.readInt();
                    locals = [];
                    for (let i = 0; i < count; ++i) {
                        const name = vMsg.readString();
                        const value = vMsg.readString();
                        const type = vMsg.readString();
                        const hasMembers = vMsg.readBool();
                        if (debugServerVersion >= 2) {
                            vMsg.offset += 9;
                        }
                        locals.push({ name, value, type, hasMembers });
                    }
                }

                const evaluations: Array<{ expression: string; name: string; value: string; type: string; hasMembers: boolean }> = [];
                for (const expr of evalExprs) {
                    const p = client.waitFor(MessageType.Evaluate, timeoutMs);
                    client.send(MessageType.RequestEvaluate, Buffer.concat([writeString(expr), writeInt(0)]));
                    const eMsg = await p;
                    const name = eMsg.readString();
                    const value = eMsg.readString();
                    const type = eMsg.readString();
                    const hasMembers = eMsg.readBool();
                    evaluations.push({ expression: expr, name, value, type, hasMembers });
                }

                let steppedCallStack: typeof callStack | undefined;
                if (stepKind) {
                    const pStop = client.waitFor(MessageType.HasStopped, timeoutMs);
                    const stepType = stepKind === 'in' ? MessageType.StepIn : (stepKind === 'out' ? MessageType.StepOut : MessageType.StepOver);
                    client.send(stepType);
                    await pStop;
                    steppedCallStack = await readCallStack();
                }

                try {
                    client.send(MessageType.Continue);
                } catch {}
                if (pieStop) await runPieControl('pie_stop');

                emit({
                    ok: true,
                    mode: 'breakpoint',
                    debugServerVersion,
                    moduleName: modName,
                    requestedLine: target.line,
                    resolvedLine,
                    stopReason,
                    stopDescription,
                    stopText,
                    callStack,
                    locals,
                    evaluations,
                    steppedCallStack,
                });
                return 0;
            } finally {
                if (debugSessionStarted) {
                    try { client.send(MessageType.StopDebugging); } catch {}
                }
            }
        }

        console.error(`Unsupported command: ${command}`);
        usage();
        return 2;
    } finally {
        client.disconnect();
    }
}

main()
    .then(code => process.exit(code))
    .catch(err => {
        console.error(err instanceof Error ? err.message : String(err));
        process.exit(1);
    });
