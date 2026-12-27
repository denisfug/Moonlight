// Copia para ui/ só o que a tela usa das bibliotecas (npm run nada mais: sem etapa de build).
const fs = require('fs'), path = require('path'), root = path.join(__dirname, '..'), nm = p => path.join(root, 'node_modules', p), to = p => path.join(root, 'ui', p);
fs.copyFileSync(nm('htm/preact/standalone.module.js'), to('lib/preact.js'));
fs.copyFileSync(nm('hls.js/dist/hls.min.mjs'), to('lib/hls.js'));
fs.copyFileSync(nm('@fontsource-variable/outfit/files/outfit-latin-wght-normal.woff2'), to('fonts/outfit.woff2'));
fs.copyFileSync(nm('@fontsource-variable/outfit/files/outfit-latin-ext-wght-normal.woff2'), to('fonts/outfit-ext.woff2'));
fs.copyFileSync(nm('@fontsource-variable/bricolage-grotesque/files/bricolage-grotesque-latin-standard-normal.woff2'), to('fonts/bricolage.woff2'));
const icons = { play: 'play', pause: 'pause', home: 'house', music: 'music-2', film: 'clapperboard', series: 'tv', game: 'gamepad-2', library: 'library', settings: 'settings', search: 'search', back: 'arrow-left', left: 'chevron-left', right: 'chevron-right', down: 'chevron-down', plus: 'plus', check: 'check', x: 'x',
  heart: 'heart', prev: 'skip-back', next: 'skip-forward', shuffle: 'shuffle', repeat: 'repeat', repeat1: 'repeat-1', volume: 'volume-2', mute: 'volume-x', queue: 'list-music', full: 'maximize', unfull: 'minimize', more: 'ellipsis', folder: 'folder-open', trash: 'trash-2', out: 'external-link', refresh: 'refresh-cw',
  flask: 'flask-conical', globe: 'globe', disc: 'disc-3', radio: 'radio', clock: 'clock', star: 'star', image: 'image', link: 'link', warn: 'triangle-alert', panel: 'panel-left', cpu: 'cpu', monitor: 'monitor', playlist: 'list-plus', keyboard: 'keyboard', back10: 'rotate-ccw', fwd10: 'rotate-cw', sub: 'captions', server: 'server', live: 'antenna' };
let out = '// Lucide (ISC). Gerado por tools/vendor.js\nexport const ICONS = {\n';
for (const [k, f] of Object.entries(icons)) { const s = fs.readFileSync(nm(`lucide-static/icons/${f}.svg`), 'utf8'); out += `  ${k}: ${JSON.stringify(s.replace(/<!--[\s\S]*?-->/g, '').replace(/^[\s\S]*?<svg[\s\S]*?>|<\/svg>\s*$/g, '').replace(/\s+/g, ' ').trim())},\n`; }
fs.writeFileSync(to('lib/icons.js'), out + '};\n');
