// Copies the shared, unit-tested modules from src/android/ into the app's web assets, wrapped so they
// run in a WebView (no `require`). The shared files are never edited here. Run by build.sh.
'use strict';
const fs = require('fs'), path = require('path');
const src = process.argv[2] || path.join(__dirname, '..', 'shared');
const dst = path.join(__dirname, '..', 'app', 'src', 'main', 'assets', 'www', 'core');
fs.mkdirSync(dst, { recursive: true });
for (const [file, name] of [['intent.js', 'ZG_intent'], ['capability.js', 'ZG_capability']]) {
  const code = fs.readFileSync(path.join(src, file), 'utf8');
  fs.writeFileSync(path.join(dst, file), `// GENERATED from src/android/${file} by android/scripts/sync-core.js. Do not edit.\n` +
    `window.${name} = (function () { var module = { exports: {} };\n${code}\nreturn module.exports; })();\n`);
}
console.log('synced core to', dst);
