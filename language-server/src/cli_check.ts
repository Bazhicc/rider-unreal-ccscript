import * as fs from 'node:fs';
import * as path from 'node:path';
import { pathToFileURL } from 'node:url';
import { glob } from 'glob';
import { DiagnosticSeverity } from 'vscode-languageserver/node';

import {
    ScriptRoot,
    findNativeApiSnapshot,
    findProjectAncestor,
    moduleName,
    ownerNamespace,
    scriptGlob,
    scriptRoots,
    suffix,
} from '../../shared/scripts';
import { loadNativeApiSnapshot } from './api_snapshot';
import * as scriptfiles from './ccscript_parser';
import * as typedb from './database';
import * as scriptdiagnostics from './ls_diagnostics';

interface CliDiagnostic {
    code: string;
    severity: 'error' | 'warning' | 'hint';
    file: string;
    line: number;
    column: number;
    owner: string;
    message: string;
    source: string;
}

function sameFilePath(a: string, b: string): boolean {
    const left = path.resolve(a);
    const right = path.resolve(b);
    return process.platform === 'win32' ? left.toLowerCase() === right.toLowerCase() : left === right;
}

function hasExactCcsFile(file: string): boolean {
    if (!file.endsWith(suffix)) return false;
    try {
        if (!fs.statSync(file).isFile()) return false;
        return fs.realpathSync.native(file).endsWith(suffix);
    } catch {
        return false;
    }
}

function severityLabel(severity: DiagnosticSeverity | undefined): 'error' | 'warning' | 'hint' {
    if (severity === DiagnosticSeverity.Error) return 'error';
    if (severity === DiagnosticSeverity.Warning) return 'warning';
    return 'hint';
}

function usage(): void {
    console.error('Usage: ccscript-check <workspaceOrFile> [--file <path>...] [--snapshot <path>] [--json] [--no-unresolved] [--include-hints]');
}

function main(): number {
    const args = process.argv.slice(2);
    let targetArg: string | undefined;
    const explicitFiles: string[] = [];
    let snapshotArg: string | undefined;
    let jsonMode = false;
    let noUnresolved = false;
    let includeHints = false;

    for (let i = 0; i < args.length; ++i) {
        const arg = args[i];
        if (arg === '--json') jsonMode = true;
        else if (arg === '--no-unresolved') noUnresolved = true;
        else if (arg === '--include-hints') includeHints = true;
        else if (arg === '--snapshot' && i + 1 < args.length) snapshotArg = args[++i];
        else if (arg === '--file' && i + 1 < args.length) explicitFiles.push(path.resolve(args[++i]));
        else if (arg === '--help' || arg === '-h') {
            usage();
            return 0;
        } else if (!arg.startsWith('-') && !targetArg) {
            targetArg = arg;
        } else {
            usage();
            return 2;
        }
    }

    if (!targetArg) {
        usage();
        return 2;
    }

    const absTarget = path.resolve(targetArg);
    if (!fs.existsSync(absTarget)) {
        const msg = `Target not found: ${absTarget}`;
        if (jsonMode) {
            console.log(JSON.stringify({ schemaVersion: 1, ok: false, snapshotPath: null, filesChecked: 0, errorCount: 1, warningCount: 0, diagnostics: [{ code: 'CCS0001', severity: 'error', file: absTarget, line: 1, column: 1, owner: '', message: msg, source: 'ccscript' }] }));
        } else {
            console.error(msg);
        }
        return 1;
    }

    const targetIsFile = fs.statSync(absTarget).isFile();
    if (targetIsFile) {
        explicitFiles.push(absTarget);
    }

    const rootInput = targetIsFile ? path.dirname(absTarget) : absTarget;
    const projectAncestor = findProjectAncestor(rootInput);
    let roots: ScriptRoot[] = scriptRoots([projectAncestor || rootInput]);
    if (targetIsFile && roots.every(r => !moduleName([r], absTarget))) {
        roots = [];
    }

    typedb.AddPrimitiveTypes(scriptfiles.GetScriptSettings().floatIsFloat64);

    let snapshotPath: string | undefined = snapshotArg ? path.resolve(snapshotArg) : undefined;
    if (!snapshotPath) {
        const searchFolders = [rootInput, ...roots.map(r => r.directory)];
        snapshotPath = findNativeApiSnapshot(searchFolders);
    }

    let hasSnapshot = false;
    if (snapshotPath && fs.existsSync(snapshotPath)) {
        hasSnapshot = loadNativeApiSnapshot(snapshotPath).ok;
    }

    const loadedModules: scriptfiles.CCScriptModule[] = [];
    const seenFiles = new Set<string>();
    const addModule = (filePath: string) => {
        const abs = path.resolve(filePath);
        const key = process.platform === 'win32' ? abs.toLowerCase() : abs;
        if (seenFiles.has(key) || !hasExactCcsFile(abs)) return;
        seenFiles.add(key);
        let name = moduleName(roots, abs);
        if (!name) name = 'Standalone.' + abs;
        const mod = scriptfiles.GetOrCreateModule(name, abs, pathToFileURL(abs).href);
        mod.ownerNamespace = ownerNamespace(roots, name);
        mod.isOpened = true;
        loadedModules.push(mod);
    };

    for (const root of roots) {
        const files = glob.sync(scriptGlob, { cwd: root.directory, nodir: true });
        for (const rel of files) {
            if (!rel.endsWith(suffix)) continue;
            addModule(path.resolve(root.directory, rel));
        }
    }
    for (const file of explicitFiles) {
        addModule(file);
    }

    for (const mod of loadedModules) {
        scriptfiles.UpdateModuleFromDisk(mod);
    }
    for (const mod of loadedModules) {
        scriptfiles.ParseModule(mod);
    }
    scriptfiles.SetInitialParseDone();
    for (const mod of loadedModules) {
        scriptfiles.PostProcessModuleTypes(mod);
    }

    const checkedModules = explicitFiles.length > 0
        ? loadedModules.filter(mod => explicitFiles.some(f => sameFilePath(mod.filename, f)))
        : loadedModules;

    const diagnostics: CliDiagnostic[] = [];
    for (const mod of checkedModules) {
        scriptfiles.ResolveModule(mod);
        const rawDiags = scriptdiagnostics.CollectScriptModuleDiagnostics(mod, !noUnresolved && hasSnapshot);
        for (const diag of rawDiags) {
            const sev = severityLabel(diag.severity);
            if (!includeHints && sev === 'hint') continue;
            diagnostics.push({
                code: typeof diag.code === 'string' || typeof diag.code === 'number' ? String(diag.code) : 'CCS0000',
                severity: sev,
                file: mod.filename,
                line: diag.range.start.line + 1,
                column: diag.range.start.character + 1,
                owner: mod.ownerNamespace || '',
                message: diag.message,
                source: diag.source || 'ccscript',
            });
        }
    }

    const errorCount = diagnostics.filter(d => d.severity === 'error').length;
    const warningCount = diagnostics.filter(d => d.severity === 'warning').length;
    const result = {
        schemaVersion: 1,
        ok: errorCount === 0,
        snapshotPath: hasSnapshot ? snapshotPath : null,
        filesChecked: checkedModules.length,
        errorCount,
        warningCount,
        diagnostics,
    };

    if (jsonMode) {
        console.log(JSON.stringify(result));
    } else {
        for (const d of diagnostics) {
            console.log(`${d.file}:${d.line}:${d.column} [${d.code}] ${d.severity}: ${d.message}`);
        }
        console.log(`Checked ${result.filesChecked} file(s): ${errorCount} error(s), ${warningCount} warning(s).`);
    }

    return errorCount > 0 ? 1 : 0;
}

process.exit(main());
