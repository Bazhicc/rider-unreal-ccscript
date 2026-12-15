import * as parser from './ccscript_parser';
import * as glob from 'glob';
import * as fs from 'fs';

import { performance } from "perf_hooks";

import { scriptGlob, suffix } from '../../shared/scripts';

let scriptModules : parser.CCScriptModule[] = [];
glob.glob(scriptGlob, { cwd: process.argv[2], absolute: true, nodir: true }, function(err : any, files : string[])
{
    if (err) throw err;
    for (const filename of files)
    {
        if (!filename.endsWith(suffix)) continue;
        scriptModules.push(parser.GetOrCreateModule(filename, filename, filename));
    }

    for (let scriptModule of scriptModules)
        parser.UpdateModuleFromDisk(scriptModule);

    let startTime = performance.now()
    for (let scriptModule of scriptModules)
    {
        //console.log("parse: "+scriptModule.filename);
        parser.ParseModule(scriptModule, true);

        //for (let statement of scriptModule.rootscope.scopes[0].scopes[1].scopes[0].statements)
            //console.dir(statement, {depth: 0});
        //ParseAllStatements(scriptModule.rootscope);
        //return;
    }

    console.log("ParseModule took " + (performance.now() - startTime) + " ms")

    startTime = performance.now()
    for (let scriptModule of scriptModules)
    {
        //console.log("module: "+scriptModule.filename);
        parser.ResolveModule(scriptModule);
    }
    console.log("ResolveModule " + (performance.now() - startTime) + " ms")
});