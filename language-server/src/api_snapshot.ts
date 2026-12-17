import * as fs from 'node:fs';
import * as scriptfiles from './ccscript_parser';
import * as typedb from './database';

export interface NativeApiSnapshotResult {
    ok: boolean;
    chunkCount: number;
    project?: string;
}

/** Load an exported UE NativeApiSnapshot.json file into the type database. */
export function loadNativeApiSnapshot(snapshotPath: string): NativeApiSnapshotResult {
    try {
        const raw = fs.readFileSync(snapshotPath, 'utf8');
        const data = JSON.parse(raw);
        if (!data || data.schemaVersion !== 1 || !Array.isArray(data.chunks)) {
            return { ok: false, chunkCount: 0 };
        }
        const scriptSettings = scriptfiles.GetScriptSettings();
        if (data.settings && typeof data.settings === 'object') {
            if (typeof data.settings.floatIsFloat64 === 'boolean')
                scriptSettings.floatIsFloat64 = data.settings.floatIsFloat64;
            if (typeof data.settings.useCCScriptHaze === 'boolean')
                scriptSettings.useCCScriptHaze = data.settings.useCCScriptHaze;
            if (typeof data.settings.deprecateStaticClass === 'boolean')
                scriptSettings.deprecateStaticClass = data.settings.deprecateStaticClass;
            if (typeof data.settings.disallowStaticClass === 'boolean')
                scriptSettings.disallowStaticClass = data.settings.disallowStaticClass;
            if (typeof data.settings.exposeGlobalFunctions === 'boolean')
                scriptSettings.exposeGlobalFunctions = data.settings.exposeGlobalFunctions;
            if (typeof data.settings.deprecateActorGenerics === 'boolean')
                scriptSettings.deprecateActorGenerics = data.settings.deprecateActorGenerics;
            if (typeof data.settings.disallowActorGenerics === 'boolean')
                scriptSettings.disallowActorGenerics = data.settings.disallowActorGenerics;
        }
        typedb.AddPrimitiveTypes(scriptSettings.floatIsFloat64);
        for (const chunk of data.chunks) {
            if (chunk && typeof chunk === 'object') {
                typedb.AddTypesFromUnreal(chunk);
            }
        }
        typedb.FinishTypesFromUnreal();
        return {
            ok: true,
            chunkCount: data.chunks.length,
            project: typeof data.project === 'string' ? data.project : undefined,
        };
    } catch {
        return { ok: false, chunkCount: 0 };
    }
}
