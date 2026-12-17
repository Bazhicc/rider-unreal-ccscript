import * as fs from 'node:fs';
import * as path from 'node:path';

export const suffix = '.ccs';
export const scriptGlob = '**/*' + suffix;
export const templateSuffix = suffix + '.template';

export interface ScriptRoot {
    directory: string;
    prefix: string;
    namespace: string;
}

function entries(dir: string) {
    try { return fs.readdirSync(dir, {withFileTypes: true}); }
    catch { return []; }
}

function descriptor(dir: string, extension: string) {
    return entries(dir).find(entry => entry.isFile() && entry.name.endsWith(extension))?.name;
}

function configuredScriptNamespace(projectDir: string): string {
    const ini = path.join(projectDir, 'Config/DefaultEngine.ini');
    if (!fs.existsSync(ini)) return '';
    let inCct = false;
    for (const rawLine of fs.readFileSync(ini, 'utf8').split(/\r?\n/)) {
        const line = rawLine.trim();
        if (!line || line.startsWith(';') || line.startsWith('#')) continue;
        const section = line.match(/^\[([^\]]+)\]$/);
        if (section) {
            inCct = section[1].trim() === 'CCT';
            continue;
        }
        if (!inCct) continue;
        const match = line.match(/^ScriptNamespace\s*=\s*([^\s;#]+)/);
        if (match) return match[1].trim();
    }
    return '';
}

function rootInfo(directory: string): ScriptRoot {
    const parent = path.dirname(directory);
    if (path.basename(directory) === 'Script') {
        const plugin = descriptor(parent, '.uplugin');
        if (plugin) {
            const owner = path.basename(plugin, '.uplugin');
            return { directory, prefix: 'Plugin.' + owner + '.', namespace: owner };
        }
        const project = descriptor(parent, '.uproject');
        if (project) {
            const owner = path.basename(project, '.uproject');
            const namespace = configuredScriptNamespace(parent) || owner;
            return { directory, prefix: 'Project.' + owner + '.', namespace };
        }
    }
    return { directory, prefix: '', namespace: '' };
}

export function ownerNamespace(roots: ScriptRoot[], modulename: string): string {
    for (const root of roots) {
        if (root.prefix && modulename.startsWith(root.prefix)) return root.namespace;
    }
    const match = modulename.match(/^(?:Project|Plugin)\.([^.]+)\./);
    return match ? match[1] : '';
}

// UE is authoritative for enabled plugins, including plugins outside the project.
function commandletRoots(project: string, uproject: string): string[] | undefined {
    const log = path.join(project, 'Saved/Logs/CCScriptAllScriptRoots.log');
    const inputs = [path.join(project, uproject), path.join(project, 'Config/DefaultEngine.ini')];
    try {
        const time = fs.statSync(log).mtimeMs;
        if (inputs.some(file => fs.existsSync(file) && fs.statSync(file).mtimeMs > time)) return;
        const line = fs.readFileSync(log, 'utf8').split(/\r?\n/).find(s => s.includes('"CCScriptScriptRoots"'));
        if (!line) return;
        const roots: string[] = JSON.parse(line.slice(line.indexOf('{'))).CCScriptScriptRoots;
        if (roots.length && path.relative(project, roots[0]) === 'Script' &&
            roots.every(root => path.isAbsolute(root) && path.basename(root) === 'Script' && fs.statSync(root).isDirectory())) {
            return roots;
        }
    } catch { /* New, moved or offline project. */ }
}

function projectRoots(project: string, uproject: string): string[] {
    const cached = commandletRoots(project, uproject);
    if (cached) return cached;
    const roots = [path.join(project, 'Script')];
    const enabled = new Map<string, boolean>();
    const extra = new Set<string>();
    try {
        const config = JSON.parse(fs.readFileSync(path.join(project, uproject), 'utf8').replace(/^\uFEFF/, ''));
        for (const plugin of config.Plugins ?? []) enabled.set(plugin.Name, plugin.Enabled);
    } catch { /* Allow an incomplete descriptor during edits. */ }
    const ini = path.join(project, 'Config/DefaultEngine.ini');
    if (fs.existsSync(ini)) {
        for (const line of fs.readFileSync(ini, 'utf8').split(/\r?\n/)) {
            const match = line.match(/^\s*([+-]?)AdditionalScriptPlugins\s*=\s*"?([^"\s;]+)/);
            if (match) match[1] === '-' ? extra.delete(match[2]) : extra.add(match[2]);
        }
    }
    function scanPlugins(folder: string, engine: boolean) {
        const files = entries(folder);
        const plugin = files.find(file => file.name.endsWith('.uplugin'));
        if (plugin) {
            const name = path.basename(plugin.name, '.uplugin');
            const scripts = path.join(folder, 'Script');
            if (enabled.get(name) === false || !fs.existsSync(scripts)) return;
            try {
                const data = JSON.parse(fs.readFileSync(path.join(folder, plugin.name), 'utf8').replace(/^\uFEFF/, ''));
                if ((enabled.get(name) ?? data.EnabledByDefault ?? !engine) &&
                    (data.CanContainContent || extra.has(name))) roots.push(scripts);
            } catch { /* An invalid descriptor cannot enable a script plugin. */ }
            return;
        }
        for (const entry of files) {
            if (entry.isDirectory() && !['Binaries', 'Intermediate', 'Content', 'Saved', 'Source', '.git', 'node_modules'].includes(entry.name))
                scanPlugins(path.join(folder, entry.name), engine);
        }
    }
    scanPlugins(path.join(project, 'Plugins'), false);
    const parent = path.dirname(project);
    for (const base of [parent, path.join(parent, 'UnrealEngine')])
        scanPlugins(path.join(base, 'Engine/Plugins'), true);
    return roots;
}

export function scriptRoots(folders: string[]): ScriptRoot[] {
    const directories = new Set<string>();
    for (const folder of folders) {
        const base = path.resolve(folder);
        const parent = path.basename(base) === 'Script' ? path.dirname(base) : base;
        const project = descriptor(parent, '.uproject');
        if (project) {
            for (const root of projectRoots(parent, project)) directories.add(path.resolve(root));
        } else if (fs.existsSync(path.join(base, 'Script'))) {
            directories.add(path.join(base, 'Script'));
        } else {
            const projects = entries(base).filter(dir => dir.isDirectory() && descriptor(path.join(base, dir.name), '.uproject'));
            if (projects.length === 1) {
                for (const root of scriptRoots([path.join(base, projects[0].name)])) directories.add(root.directory);
            } else directories.add(base);
        }
    }
    const roots = Array.from(directories, rootInfo);
    // Standalone multi-folder workspaces also need distinct, stable index keys.
    if (roots.length > 1) {
        for (const root of roots) if (!root.prefix) root.prefix = root.directory.split(path.sep).join('/') + '/';
    }
    return roots.sort((a, b) => b.directory.length - a.directory.length);
}

export function moduleName(roots: ScriptRoot[], file: string): string | undefined {
    if (!file.endsWith(suffix)) return;
    for (const root of roots) {
        const relative = path.relative(root.directory, file);
        if (!path.isAbsolute(relative) && !relative.startsWith('..' + path.sep))
            return root.prefix + relative.slice(0, -suffix.length).split(path.sep).join('.');
    }
}

export function findProjectAncestor(startDir: string): string | undefined {
    let dir = path.resolve(startDir);
    while (true) {
        if (descriptor(dir, '.uproject')) return dir;
        const next = path.dirname(dir);
        if (next === dir) return undefined;
        dir = next;
    }
}

export function findNativeApiSnapshot(folders: string[]): string | undefined {
    const seen = new Set<string>();
    const checkProject = (projectDir: string): string | undefined => {
        const candidate = path.join(projectDir, 'Saved', 'CCScript', 'NativeApiSnapshot.json');
        return fs.existsSync(candidate) ? candidate : undefined;
    };
    for (const folder of folders) {
        const base = path.resolve(folder);
        let dir = base;
        while (true) {
            if (!seen.has(dir)) {
                seen.add(dir);
                if (descriptor(dir, '.uproject')) {
                    const hit = checkProject(dir);
                    if (hit) return hit;
                }
            }
            const next = path.dirname(dir);
            if (next === dir) break;
            dir = next;
        }
        const projects = entries(base).filter(d => d.isDirectory() && descriptor(path.join(base, d.name), '.uproject'));
        if (projects.length === 1) {
            const hit = checkProject(path.join(base, projects[0].name));
            if (hit) return hit;
        }
    }
    return undefined;
}

export function sourcePath(roots: ScriptRoot[], source: string, module: string): string {
    if (source.startsWith('::') || (path.isAbsolute(source) && source.endsWith(suffix) && fs.existsSync(source))) return source;
    for (const root of roots) {
        if (!module?.startsWith(root.prefix)) continue;
        const parts = module.slice(root.prefix.length).split('.');
        if (parts.some(part => !part || /[\\/]/.test(part))) continue;
        const candidate = path.join(root.directory, ...parts) + suffix;
        if (fs.existsSync(candidate)) return candidate;
    }
    return source;
}
