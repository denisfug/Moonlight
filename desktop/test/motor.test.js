const test = require('node:test'), assert = require('node:assert'), fs = require('fs'), os = require('os'), path = require('path');
const { Store } = require('../main/store'), { Addons, classify, has } = require('../main/addons'), free = require('../main/freecinema');
const M = require('../main/music'), { Files, inside } = require('../main/server'), G = require('../main/games'), { WebPlay } = require('../main/webplay'), { migrate } = require('../main/migrate'), { readSteam, epicGames } = require('../main/steam'), { fromName, Local } = require('../main/local');
const tmp = () => fs.mkdtempSync(path.join(os.tmpdir(), 'moon-'));
const put = (f, v = '') => { fs.mkdirSync(path.dirname(f), { recursive: true }); fs.writeFileSync(f, v); return f; };

test('dados: grava, lê de novo e guarda cópia do arquivo estragado', () => {
  const d = tmp(), s = new Store(d); s.set('a', { x: 'ção' }); s.flush();
  assert.equal(new Store(d).get('a').x, 'ção');
  fs.writeFileSync(path.join(d, 'a.json'), '{x'); assert.deepEqual(new Store(d).get('a', 1), 1); assert.ok(fs.existsSync(path.join(d, 'a.json.estragado')));
});
test('fontes: aceita link, recusa repetida e lixo; fileiras sem as que pedem busca', async () => {
  const man = { id: 'x', name: 'X', types: ['movie'], resources: ['catalog', { name: 'stream', types: ['movie'], idPrefixes: ['tt'] }], catalogs: [{ type: 'movie', id: 'top', name: 'Popular', extra: [{ name: 'genre', options: ['Drama'] }, { name: 'skip' }] }, { type: 'movie', id: 'year', name: 'New', extra: [{ name: 'genre', isRequired: true, options: ['2026', '2025'] }] }, { type: 'movie', id: 'b', name: 'B', extra: [{ name: 'search', isRequired: true }] }] };
  const seen = []; const a = new Addons(new Store(tmp()), { json: async u => { seen.push(u); if (/ruim/.test(u)) return { oi: 1 }; if (/manifest/.test(u)) return man; if (/stream/.test(u)) return { streams: [{ url: 'https://v/x.mp4', name: 'V' }, { infoHash: 'a' }] }; return { metas: [{ id: 'tt1', name: 'A' }, { id: 'tt1', name: 'A' }] }; } });
  assert.equal(await a.add('stremio://fonte.com/'), 'X'); assert.equal(seen[0], 'https://fonte.com/manifest.json');
  await assert.rejects(a.add('https://fonte.com/manifest.json'), /já está/); await assert.rejects(a.add('https://ruim.com'), /compatível/); await assert.rejects(a.add('https://a:b@c.com'), /senha/);
  assert.deepEqual(a.rows('movie').map(r => r.id), ['top', 'year']);
  await a.catalog(a.rows('movie')[0]); assert.match(seen.at(-1), /catalog\/movie\/top\.json$/); await a.catalog(a.rows('movie')[1]); assert.match(seen.at(-1), /year\/genre=2026\.json$/);
  assert.equal((await a.catalog({ ...a.rows('movie')[0], genre: 'Drama', skip: 20 })).length, 1); assert.match(seen.at(-1), /catalog\/movie\/top\/genre=Drama&skip=20\.json$/);
  const parts = []; await a.streams('movie', 'tt1', p => parts.push(p)); assert.equal(parts[0].total, 1); assert.deepEqual(parts[1].list.map(x => x.kind), ['play', 'p2p']);
  assert.equal(has(man, 'stream', 'movie', 'ia:1'), false); assert.equal(classify({ url: 'file:///c:/x' }).kind, 'none');
});
test('cinema livre: exige título e ano iguais', () => {
  assert.ok(free.sameFilm('Nosferatu', '1922', 'Nosferatu (1922)', '')); assert.ok(!free.sameFilm('Nosferatu', '2024', 'Nosferatu', '1922'));
  const s = free.streams('ia:x', { files: [{ name: 'a b.mp4', height: '480', source: 'derivative' }, { name: 'o.mp4', height: '720', source: 'original' }, { name: 'x.ogv' }] }).streams; assert.equal(s.length, 2); assert.match(s[0].url, /a%20b\.mp4$/);
});
test('música: lê cada fonte', () => {
  assert.equal(M.secs('3:35'), 215); assert.equal(M.parseAudius({ data: [{ id: 'a', title: 'T', user: { name: 'U' } }, { id: 'b', is_delete: true }] }).length, 1);
  assert.equal(M.parseRadio([{ url_resolved: 'https://r', name: ' R ' }, { url_resolved: 'http://r' }, { url_resolved: 'https://r' }])[0].title, 'R');
  const y = M.parseYtMusic({ a: [{ musicResponsiveListItemRenderer: { playlistItemData: { videoId: 'v1' }, flexColumns: [{ musicResponsiveListItemFlexColumnRenderer: { text: { runs: [{ text: 'Yellow' }] } } }, { musicResponsiveListItemFlexColumnRenderer: { text: { runs: [{ text: 'Coldplay' }, { text: ' • ' }, { text: 'Parachutes' }, { text: ' • ' }, { text: '4:27' }] } } }] } }] });
  assert.deepEqual([y[0].title, y[0].artist, y[0].album, y[0].duration, y[0].url], ['Yellow', 'Coldplay', 'Parachutes', 267, undefined]);
  assert.deepEqual(fromName('/x/01 - Coldplay - Yellow (Lyrics).mp3'), { artist: 'Coldplay', title: 'Yellow' });
});
test('YouTube Music: escolhe o som, entrega em pedaços e troca o link recusado', async () => {
  const { YouTube, pickAudio, piece, parseNext } = require('../main/youtube');
  assert.equal(pickAudio([{ mime_type: 'video/mp4', bitrate: 9e6 }, { mime_type: 'audio/webm', bitrate: 1 }, { mime_type: 'audio/mp4', bitrate: 5, audio_track: { audio_is_default: false } }, { mime_type: 'audio/mp4', bitrate: 3 }]).bitrate, 3);
  assert.deepEqual(piece('bytes=10-', 5e6), { from: 10, to: 10 + (1 << 20) - 1 }); assert.deepEqual(piece('bytes=10-20', 15), { from: 10, to: 14 });
  assert.equal(parseNext({ x: [{ playlistPanelVideoRenderer: { videoId: 'a', title: { runs: [{ text: 'T' }] }, longBylineText: { runs: [{ text: 'B' }, { text: ' • ' }, { text: '2001' }] }, lengthText: { runs: [{ text: '4:27' }] } } }] })[0].duration, 267);
  const y = new YouTube({ evaluate() {}, fetch: async (u, o) => u === 'velho' ? new Response('', { status: 403 }) : new Response('abc', { status: 206, headers: { 'content-length': '3', 'content-range': 'bytes 0-2/3' } }) }); let n = 0;
  y.link = async (id, fresh) => { n++; return { url: fresh ? 'novo' : 'velho', total: 3, type: 'audio/mp4' }; };
  const url = await y.url('abcdefghijk'), r = await fetch(url, { headers: { Range: 'bytes=0-' } }); assert.equal(r.status, 206); assert.equal(await r.text(), 'abc'); assert.equal(n, 3);
  assert.equal((await fetch(url.replace(y.key, '0'.repeat(24)))).status, 404); await assert.rejects(y.url('../x'), /válido/); y.stop();
});
test('servidor: entrega pedaços e não sai da pasta', async () => {
  const d = tmp(), f = put(path.join(d, 'a.mp3'), '0123456789'), s = new Files(); await s.start();
  const r = await fetch(s.url(f), { headers: { Range: 'bytes=2-4' } }); assert.equal(r.status, 206); assert.equal(await r.text(), '234'); assert.equal((await fetch(s.url(f), { headers: { Range: 'bytes=-3' } })).headers.get('content-range'), 'bytes 7-9/10');
  assert.equal((await fetch(`http://127.0.0.1:${s.port}/f/${'0'.repeat(40)}`)).status, 404); s.stop();
  assert.equal(inside(d, '../x'), null); assert.equal(inside(d, '%2e%2e/x'), null); assert.ok(inside(d, 'a.mp3'));
  if (process.platform !== 'win32') { fs.symlinkSync('/etc', path.join(d, 'l')); assert.equal(inside(d, 'l/hostname'), null); }
});
const zip = files => Buffer.from(require('fflate').zipSync(Object.fromEntries(Object.entries(files).map(([k, v]) => [k, Buffer.from(v)]))));
test('jogos: reconhece formatos e organiza', async () => {
  const d = tmp();
  put(path.join(d, 'Meu Jogo', 'index.html'), 'x'); put(path.join(d, 'Meu Jogo', 'jogo.json'), '{"nome":"Nome bonito","categoria":"Corrida","capa":"../../fora.png"}');
  put(path.join(d, 'pacote.zip'), zip({ 'pasta/index.html': 'oi' })); put(path.join(d, 'rom.zip'), zip({ 'Jogo.gba': 'x' })); put(path.join(d, 'fotos.zip'), zip({ 'a.jpg': 'x' }));
  put(path.join(d, 'snes', 'Aventura (USA) [!].sfc')); put(path.join(d, 'snes', 'Aventura (USA) [!].png'), 'x');
  put(path.join(d, 'psx', 'Disco.cue'), 'FILE "Disco.bin" BINARY'); put(path.join(d, 'psx', 'Disco.bin')); put(path.join(d, 'leia.txt')); put(path.join(d, 'virus.exe'));
  put(path.join(d, 'games.json'), JSON.stringify([{ name: 'Da web', url: 'https://jogo.exemplo/' }, { nome: 'Sem nada' }]));
  const r = await G.scan(d), by = n => r.games.find(g => g.name === n);
  assert.deepEqual([by('Nome bonito').platform, by('Nome bonito').category, by('Nome bonito').art], ['web', 'Corrida', null]);
  assert.ok(by('pacote').zip); assert.equal(by('rom').platform, 'gba'); assert.equal(by('Aventura').platform, 'snes'); assert.match(by('Aventura').art, /png$/); assert.equal(by('Disco').platform, 'ps1'); assert.equal(by('Da web').url, 'https://jogo.exemplo/');
  assert.equal(r.games.length, 6); assert.equal(r.notes.length, 1);   // exe solto e foto não viram jogo
});
test('jogos: abre no navegador, volta, conta o tempo e não vaza arquivos', async () => {
  const d = tmp(), c = tmp(); put(path.join(d, 'J', 'index.html'), '<b>jogo</b>'); put(path.join(d, 'J', 'm', 'x.wasm'), 'w'); put(path.join(d, 'z.zip'), zip({ 'a/index.html': 'zipado', '../fora.txt': 'mal' })); put(path.join(d, 'r.nes'));
  const web = new WebPlay(), files = new Files(); await files.start(); const g = new G.Games(new Store(tmp()), files, c, web); let opened = '';
  await g.addFolder(d); const id = n => g.list().games.find(x => x.name === n).id;
  await g.play(id('J'), async u => { opened = u; }); const page = await (await fetch(opened)).text(); assert.match(page, /Voltar ao Moonlight/);
  assert.equal(await (await fetch(opened + 'jogo/index.html')).text(), '<b>jogo</b>'); assert.equal((await fetch(opened + 'jogo/m/x.wasm')).headers.get('content-type'), 'application/wasm'); assert.equal((await fetch(opened + 'jogo/..%2f..%2fr.nes')).status, 403);
  let back = '', sec = 0; web.onBack = i => { back = i; }; web.onBeat = (_, s) => { sec += s; }; await fetch(opened + '_/voltar', { method: 'POST' }); await fetch(opened + '_/tempo', { method: 'POST' }); assert.equal(back, id('J')); assert.equal(sec, 15);
  assert.equal((await fetch(opened + '_/voltar', { method: 'POST', headers: { Origin: 'https://mal.com' } })).status, 403);
  const v = g.list().games.find(x => x.name === 'J'); assert.equal(v.times, 1); assert.ok(v.last);
  await g.play(id('z'), async u => { opened = u; }); assert.equal(await (await fetch(opened + 'jogo/index.html')).text(), 'zipado'); assert.ok(!fs.existsSync(path.join(c, 'fora.txt')));
  const rom = g.list().games.find(x => x.name === 'r'); assert.equal(rom.state, 'setup'); await assert.rejects(g.play(rom.id, () => {}), /emulador/);
  fs.rmSync(path.join(d, 'J'), { recursive: true }); assert.equal(g.list().games.find(x => x.name === 'J').state, 'gone'); web.stop(); files.stop();
});
test('jogos: emulador escolhido abre o arquivo e o tempo é anotado', { skip: process.platform === 'win32' }, async () => {
  const d = tmp(), files = new Files(); await files.start(); const out = path.join(d, 'saida.txt'), emu = put(path.join(d, 'emu'), `#!/bin/sh\necho "$@" > ${out}\nsleep 1\n`); fs.chmodSync(emu, 0o755); put(path.join(d, 'j', 'Com espaço.gba'));
  const g = new G.Games(new Store(tmp()), files, tmp(), new WebPlay()); await g.addFolder(path.join(d, 'j')); g.setEngine('mgba', emu); const id = g.list().games[0].id;
  await g.play(id, () => {}); assert.equal(g.list().games[0].running, true); await new Promise(r => setTimeout(r, 1400)); assert.match(fs.readFileSync(out, 'utf8'), /Com espaço\.gba/); assert.equal(g.list().games[0].running, false); assert.ok(g.list().games[0].seconds >= 1); files.stop();
});
test('jogos: link colado, favorito e remoção', async () => {
  const files = new Files(); await files.start(); const g = new G.Games(new Store(tmp()), files, tmp(), new WebPlay()); g.addLink({ name: 'Jogo', url: 'jogo.exemplo.com/a' }); assert.throws(() => g.addLink({ url: 'https://jogo.exemplo.com/a' }), /já está/); assert.throws(() => g.addLink({ url: 'javascript:alert(1)' }), /completo/);
  const x = g.list().games[0]; assert.equal(x.local, false); assert.equal(g.fav(x.id).games[0].fav, true); let u; await g.play(x.id, async v => { u = v; }); assert.equal(u, 'https://jogo.exemplo.com/a'); assert.equal(g.remove(x.id).games.length, 0); files.stop();
});
test('Steam e Epic: lê os jogos instalados', () => {
  const d = tmp(), l2 = tmp(); put(path.join(d, 'steamapps', 'libraryfolders.vdf'), `"libraryfolders" { "0" { "path" "${d.replace(/\\/g, '\\\\')}" } "1" { "path" "${l2.replace(/\\/g, '\\\\')}" } }`);
  put(path.join(l2, 'steamapps', 'appmanifest_10.acf'), '"AppState" { "appid" "10" "name" "Jogo Dez" }'); put(path.join(d, 'steamapps', 'appmanifest_228980.acf'), '"AppState" { "appid" "228980" "name" "Steamworks Common Redistributables" }');
  assert.deepEqual(readSteam(d).map(g => g.name), ['Jogo Dez']);
  const e = tmp(); put(path.join(e, 'a.item'), JSON.stringify({ AppName: 'abc', DisplayName: 'Jogo E', AppCategories: ['public', 'games'], MainGameAppName: 'abc' })); put(path.join(e, 'b.item'), 'xx'); assert.deepEqual(epicGames(e).map(g => g.id), ['epic:abc']);
});
test('versão antiga: traz fontes, favoritos e o que estava pela metade, uma vez só', () => {
  const o = tmp(), s = new Store(tmp()); put(path.join(o, 'sources.json'), JSON.stringify({ sources: [{ manifestUrl: 'https://a/manifest.json' }] }));
  put(path.join(o, 'library.json'), JSON.stringify({ favorites: [{ id: 'tt1', type: 'movie', name: 'F' }, { id: 'demo:1', type: 'movie', name: 'D' }], history: [{ id: 'tt2', type: 'series', name: 'S', videoId: 'tt2:1:2', season: 1, episode: 2, positionMs: 60000, durationMs: 600000, updatedAt: 5 }] }));
  const r = migrate(o, s); assert.deepEqual([r.sources.length, r.favorites, r.watching], [1, 1, 1]); assert.equal(s.get('library').watch['series:tt2'].pos, 60); assert.equal(migrate(o, s), null);
});
test('músicas do PC: varre, usa o nome do arquivo e reaproveita na segunda vez', async () => {
  const d = tmp(), files = new Files(); await files.start(); put(path.join(d, 'A', 'Banda - Som.mp3'), 'nada'); put(path.join(d, 'A', 'cover.jpg'), 'x'); const l = new Local(new Store(tmp()), files, tmp());
  const t = await l.music([d]); assert.deepEqual([t[0].artist, t[0].title], ['Banda', 'Som']); assert.match(t[0].art, /\.jpg$/); fs.rmSync(path.join(d, 'A', 'Banda - Som.mp3')); assert.equal((await l.music([d])).length, 0); files.stop();
});
