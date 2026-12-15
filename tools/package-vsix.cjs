const { readFileSync, mkdirSync } = require('node:fs');
const { execFileSync } = require('node:child_process');
const { version } = require('../package.json');

const rider = readFileSync('gradle.properties', 'utf8').match(/^pluginVersion=([^\s]+)$/m)?.[1];
if (rider !== version) throw new Error('Rider and VS Code versions must match');
mkdirSync('build/distributions', { recursive: true });
execFileSync(process.execPath, [process.env.npm_execpath, 'exec', '--yes', '--package=@vscode/vsce@3.7.1',
    '--', 'vsce', 'package', '--no-dependencies', '--out', 'build/distributions/CCScript-' + version + '.vsix'],
    { stdio: 'inherit' });
