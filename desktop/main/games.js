// Jogos: encontra, reconhece o formato, organiza e inicia. Nada aqui baixa jogos.
const fs = require('fs'), fsp = fs.promises, path = require('path'), os = require('os'), crypto = require('crypto');
const { spawn } = require('child_process');
const { hash } = require('./local');
const steam = require('./steam');

// ---- formatos ------------------------------------------------------------------------------
const PLATFORMS = {
  web: 'Navegador', pc: 'Computador', steam: 'Steam', epic: 'Epic Games', nes: 'NES', snes: 'Super Nintendo', n64: 'Nintendo 64', gb: 'Game Boy', gbc: 'Game Boy Color', gba: 'Game Boy Advance', nds: 'Nintendo DS',
  gc: 'GameCube e Wii', wiiu: 'Wii U', md: 'Mega Drive', sms: 'Master System', gg: 'Game Gear', ps1: 'PlayStation', ps2: 'PlayStation 2', ps3: 'PlayStation 3', psp: 'PSP', dos: 'DOS', disc: 'Disco (escolha a plataforma)',
};
const EXT = { nes: 'nes', fds: 'nes', sfc: 'snes', smc: 'snes', n64: 'n64', z64: 'n64', v64: 'n64', gb: 'gb', gbc: 'gbc', gba: 'gba', nds: 'nds', gcm: 'gc', rvz: 'gc', wbfs: 'gc', gcz: 'gc', ciso: 'gc', wux: 'wiiu', wud: 'wiiu', wua: 'wiiu',
  md: 'md', gen: 'md', smd: 'md', sms: 'sms', gg: 'gg', pbp: 'psp', cso: 'psp', iso: 'disc', chd: 'disc', cue: 'disc' };
const ART = ['.png', '.jpg', '.jpeg', '.webp'];

// ---- quem abre o quê ------------------------------------------------------------------------
const W = process.platform === 'win32';
const ENGINES = [
  { id: 'retroarch', name: 'RetroArch', platforms: ['nes', 'snes', 'n64', 'gb', 'gbc', 'gba', 'nds', 'md', 'sms', 'gg', 'ps1', 'dos'], site: 'https://www.retroarch.com', exe: ['retroarch'], places: ['C:\\RetroArch-Win64', 'C:\\RetroArch', '%APPDATA%\\RetroArch'], cores: true },
  { id: 'mgba', name: 'mGBA', platforms: ['gb', 'gbc', 'gba'], site: 'https://mgba.io', exe: ['mGBA', 'mgba-qt'], places: ['%PROGRAMFILES%\\mGBA'], args: f => [f] },
  { id: 'melonds', name: 'melonDS', platforms: ['nds'], site: 'https://melonds.kuribo64.net', exe: ['melonDS'], places: [], args: f => [f] },
  { id: 'dolphin', name: 'Dolphin', platforms: ['gc'], site: 'https://dolphin-emu.org', exe: ['Dolphin', 'dolphin-emu'], places: ['%PROGRAMFILES%\\Dolphin', '%PROGRAMFILES%\\Dolphin-x64'], args: f => ['-b', '-e', f] },
  { id: 'cemu', name: 'Cemu', platforms: ['wiiu'], site: 'https://cemu.info', exe: ['Cemu', 'cemu'], places: [], args: f => ['-g', f] },
  { id: 'duckstation', name: 'DuckStation', platforms: ['ps1'], site: 'https://www.duckstation.org', exe: ['duckstation-qt-x64-ReleaseLTCG', 'duckstation-qt'], places: ['%LOCALAPPDATA%\\Programs\\DuckStation'], args: f => [f] },
  { id: 'pcsx2', name: 'PCSX2', platforms: ['ps2'], site: 'https://pcsx2.net', exe: ['pcsx2-qt'], places: ['%PROGRAMFILES%\\PCSX2'], args: f => [f] },
  { id: 'ppsspp', name: 'PPSSPP', platforms: ['psp'], site: 'https://www.ppsspp.org', exe: ['PPSSPPWindows64', 'PPSSPPQt', 'PPSSPPSDL', 'ppsspp'], places: ['%PROGRAMFILES%\\PPSSPP'], args: f => [f] },
  { id: 'rpcs3', name: 'RPCS3', platforms: ['ps3'], site: 'https://rpcs3.net', exe: ['rpcs3'], places: [], args: f => [f] },
];
const CORES = { nes: ['mesen', 'fceumm', 'nestopia'], snes: ['snes9x', 'bsnes'], n64: ['mupen64plus_next', 'parallel_n64'], gb: ['gambatte', 'mgba', 'sameboy'], gbc: ['gambatte', 'mgba', 'sameboy'], gba: ['mgba', 'vba_next'],
  nds: ['melonds', 'desmume'], md: ['genesis_plus_gx', 'picodrive'], sms: ['genesis_plus_gx', 'picodrive'], gg: ['genesis_plus_gx'], ps1: ['swanstation', 'mednafen_psx_hw', 'pcsx_rearmed'], dos: ['dosbox_pure'] };
const expand = p => p.replace(/%([A-Z()0-9]+)%/g, (_, k) => process.env[k] || '');
const exists = p => { try { return fs.existsSync(p); } catch { return false; } };

function findEngine(e, manual) {
  if (manual && exists(manual)) return manual;
  const dirs = [...(W ? e.places.map(expand) : []), ...(process.env.PATH || '').split(path.delimiter), ...(W ? [] : ['/usr/games', '/usr/local/bin'])];
  for (const d of dirs) if (d) for (const n of e.exe) { const f = path.join(d, n + (W ? '.exe' : '')); if (exists(f)) return f; }
  return null;
}
function findCore(exe, platform) {
  const ext = W ? '.dll' : process.platform === 'darwin' ? '.dylib' : '.so';
  const dirs = [path.join(path.dirname(exe), 'cores'), path.join(os.homedir(), '.config/retroarch/cores'), '/usr/lib/libretro', '/usr/lib/x86_64-linux-gnu/libretro'];
  for (const c of CORES[platform] || []) for (const d of dirs) { const f = path.join(d, c + '_libretro' + ext); if (exists(f)) return f; }
  return null;
}

// ---- leitura da pasta -----------------------------------------------------------------------
const nice = n => n.replace(/\.[^.]+$/, '').replace(/[_]+/g, ' ').replace(/\s*[([][^)\]]*[)\]]/g, '').replace(/\s+/g, ' ').trim() || n;
const readJson = f => { try { const j = JSON.parse(fs.readFileSync(f, 'utf8').replace(/^\uFEFF/, '')); return j && typeof j === 'object' ? j : null; } catch { return null; } };

/** ISO de PS2, PSP, PS1 e GameCube se identificam por dentro. Lê só o começo do arquivo. */
function sniffDisc(file) {
  let fd; try { fd = fs.openSync(file, 'r'); } catch { return 'disc'; }
  try {
    const b = Buffer.alloc(2048 * 40), n = fs.readSync(fd, b, 0, b.length, 0), t = b.toString('latin1', 0, n);
    if (n > 32 && b.readUInt32BE(0x1c) === 0xC2339F3D || n > 32 && b.readUInt32BE(0x18) === 0x5D1C9EA3) return 'gc';
    if (/PSP GAME/.test(t)) return 'psp';
    if (/PLAYSTATION/.test(t)) return fs.fstatSync(fd).size > 800e6 ? 'ps2' : 'ps1';
  } catch {} finally { fs.closeSync(fd); }
  return 'disc';
}
function artFor(file, isDir) {
  const names = isDir ? ['cover', 'capa', 'icon', 'poster', 'thumbnail'].map(n => path.join(file, n)) : [file.replace(/\.[^.\\/]+$/, '')];
  for (const n of names) for (const e of ART) if (exists(n + e)) return n + e;
  return null;
}
function webRoot(dir) { for (const s of ['', 'www', 'dist', 'build', 'public', 'html5']) if (exists(path.join(dir, s, 'index.html'))) return path.join(dir, s); return null; }

/**
 * Varre uma pasta. Cada subpasta com index.html é um jogo de navegador; zip com index.html também.
 * jogo.json (na pasta do jogo) ou games.json (na raiz) completam nome, descrição, categoria e capa.
 */
async function scan(root, { depth = 4 } = {}) {
  const out = [], notes = [];
  const list = readJson(path.join(root, 'games.json')) || readJson(path.join(root, 'jogos.json'));
  const info = new Map();
  for (const g of (Array.isArray(list) ? list : (list && list.games) || [])) {
    if (!g || typeof g !== 'object') continue;
    const at = g.path || g.file || g.pasta || g.arquivo;
    if (at) info.set(path.resolve(root, String(at)), g);
    else if (/^https?:\/\//.test(g.url || '') && (g.name || g.nome)) out.push(describe({ id: 'web:' + hash(g.url), platform: 'web', url: g.url }, g, root));
    else notes.push(`Item sem caminho nem link em games.json: ${g.name || g.nome || '?'}`);
  }
  async function visit(dir, left) {
    const here = webRoot(dir);
    if (here && dir !== root) {
      const g = { ...(readJson(path.join(dir, 'jogo.json')) || readJson(path.join(dir, 'game.json')) || {}), ...(info.get(dir) || {}) };
      out.push(describe({ id: 'web:' + hash(dir), platform: 'web', path: dir, root: here, name: nice(path.basename(dir) + '.x'), art: artFor(dir, true) || artFor(here, true) }, g, dir));
      return;
    }
    let ents; try { ents = await fsp.readdir(dir, { withFileTypes: true }); } catch { notes.push(`Não consegui ler ${dir}`); return; }
    const files = ents.filter(e => e.isFile()).map(e => e.name), low = files.map(f => f.toLowerCase());
    const covered = new Set(low.filter(f => f.endsWith('.cue')).flatMap(c => { try { return [...fs.readFileSync(path.join(dir, files[low.indexOf(c)]), 'latin1').matchAll(/FILE "([^"]+)"/gi)].map(m => m[1].toLowerCase()); } catch { return []; } }));
    if (exists(path.join(dir, 'PS3_GAME', 'USRDIR', 'EBOOT.BIN'))) { out.push(describe({ id: 'rom:' + hash(dir), platform: 'ps3', path: path.join(dir, 'PS3_GAME', 'USRDIR', 'EBOOT.BIN'), name: nice(path.basename(dir) + '.x'), art: artFor(dir, true) }, info.get(dir) || {}, dir)); return; }
    for (const name of files) {
      const f = path.join(dir, name), ext = path.extname(name).slice(1).toLowerCase(), g = info.get(f) || {};
      if (covered.has(name.toLowerCase())) continue;
      if (ext === 'zip') {
        const kind = await zipKind(f);
        if (kind === 'web') out.push(describe({ id: 'web:' + hash(f), platform: 'web', path: f, zip: true, name: nice(name), art: artFor(f) }, g, dir));
        else if (kind) out.push(describe({ id: 'rom:' + hash(f), platform: kind, path: f, name: nice(name), art: artFor(f) }, g, dir));
      } else if (EXT[ext]) {
        const platform = g.platform && PLATFORMS[g.platform] ? g.platform : EXT[ext] === 'disc' ? folderPlatform(f) || (ext === 'iso' ? sniffDisc(f) : 'disc') : EXT[ext];
        out.push(describe({ id: 'rom:' + hash(f), platform, path: f, name: nice(name), art: artFor(f) }, g, dir));
      } else if (info.has(f) && /^(html?|exe|lnk|appimage|sh|desktop|x86_64)$/.test(ext)) {
        out.push(describe(/^html?$/.test(ext) ? { id: 'web:' + hash(f), platform: 'web', path: f, root: dir, entry: name, name: nice(name), art: artFor(f) } : { id: 'pc:' + hash(f), platform: 'pc', path: f, name: nice(name), art: artFor(f) }, g, dir));
      }
    }
    if (left > 0) for (const e of ents) if (e.isDirectory() && !e.name.startsWith('.') && !/^(node_modules|\$RECYCLE\.BIN|System Volume Information)$/i.test(e.name)) await visit(path.join(dir, e.name), left - 1);
  }
  if (!exists(root)) return { games: [], notes: ['Essa pasta não está mais aqui.'] };
  await visit(path.resolve(root), depth);
  const seen = new Set();
  return { games: out.filter(g => !seen.has(g.id) && seen.add(g.id)), notes };
}
/** Pastas chamadas "PS1", "psx", "Wii"... resolvem a dúvida dos discos. */
function folderPlatform(f) {
  const p = path.dirname(f).toLowerCase().split(/[\\/]/).slice(-2).join(' ');
  for (const [re, k] of [[/\b(ps1|psx|playstation 1)\b/, 'ps1'], [/\b(ps2|playstation 2)\b/, 'ps2'], [/\bpsp\b/, 'psp'], [/\b(gamecube|wii|gc|ngc)\b/, 'gc']]) if (re.test(p)) return k;
  return null;
}
function describe(g, i, dir) {
  const art = i.cover || i.capa, artPath = art && !/^https?:/.test(art) ? path.resolve(dir, String(art)) : null;
  return { ...g, name: String(i.name || i.nome || g.name || ''), description: String(i.description || i.descricao || ''), category: String(i.category || i.categoria || ''), author: String(i.author || i.autor || ''), license: String(i.license || i.licenca || ''),
    art: artPath && artPath.startsWith(path.resolve(dir)) && exists(artPath) ? artPath : /^https:/.test(art || '') ? art : g.art || null, gamepad: i.gamepad === true || i.controle === true };
}
async function zipKind(file) {
  try {
    if (fs.statSync(file).size > 600e6) return null;
    const names = await zipNames(file);
    if (names.some(n => /^([^/]+\/)?index\.html$/i.test(n))) return 'web';
    const roms = names.map(n => EXT[path.extname(n).slice(1).toLowerCase()]).filter(k => k && k !== 'disc');
    return roms.length === 1 ? roms[0] : null;
  } catch { return null; }
}
/** Só o índice do zip, no fim do arquivo: não descompacta nada para olhar. */
async function zipNames(file) {
  const h = await fsp.open(file, 'r');
  try {
    const { size } = await h.stat(), tail = Buffer.alloc(Math.min(size, 66000));
    await h.read(tail, 0, tail.length, size - tail.length);
    const e = tail.lastIndexOf(Buffer.from([0x50, 0x4b, 5, 6]));
    if (e < 0) return [];
    const len = tail.readUInt32LE(e + 12), at = tail.readUInt32LE(e + 16), dir = Buffer.alloc(Math.min(len, 8e6));
    await h.read(dir, 0, dir.length, at);
    const names = [];
    for (let p = 0; p + 46 <= dir.length && dir.readUInt32LE(p) === 0x02014b50;) { const n = dir.readUInt16LE(p + 28); names.push(dir.toString('utf8', p + 46, p + 46 + n)); p += 46 + n + dir.readUInt16LE(p + 30) + dir.readUInt16LE(p + 32); }
    return names;
  } finally { await h.close(); }
}
/** Descompacta um jogo de navegador no cache. Nome com ".." ou absoluto fica de fora. */
async function unzip(file, to) {
  const { unzipSync } = require('fflate');
  let total = 0;
  const all = unzipSync(await fsp.readFile(file), { filter: f => (total += f.originalSize) < 2e9 && !f.name.endsWith('/') });
  await fsp.rm(to, { recursive: true, force: true });
  const base = path.resolve(to);
  for (const [name, data] of Object.entries(all)) {
    const f = path.resolve(base, name);
    if (!f.startsWith(base + path.sep)) continue;
    await fsp.mkdir(path.dirname(f), { recursive: true });
    await fsp.writeFile(f, data);
  }
  const top = webRoot(base) || (await fsp.readdir(base, { withFileTypes: true })).filter(e => e.isDirectory()).map(e => webRoot(path.join(base, e.name))).find(Boolean);
  if (!top) throw new Error('Não achei o index.html dentro do zip.');
  return top;
}

// ---- biblioteca ------------------------------------------------------------------------------
class Games {
  constructor(store, files, cacheDir, web) { this.store = store; this.files = files; this.cacheDir = cacheDir; this.web = web; this.found = []; this.notes = []; this.running = new Map(); this.onChange = () => {}; }
  conf() { return this.store.get('games', { folders: [], added: [], stats: {}, engines: {}, covers: {}, platforms: {}, keys: {} }); }
  save(c) { this.store.set('games', c); }
  engines() { const c = this.conf(); return ENGINES.map(e => ({ id: e.id, name: e.name, site: e.site, platforms: e.platforms.map(p => PLATFORMS[p]), path: findEngine(e, c.engines[e.id]), manual: !!c.engines[e.id] })); }
  engineFor(g) {
    const c = this.conf(); let missingCore = null;
    for (const e of ENGINES.filter(x => x.platforms.includes(g.platform)).sort((a, b) => (a.cores ? 1 : 0) - (b.cores ? 1 : 0))) {
      const exe = findEngine(e, c.engines[e.id]);
      if (!exe) continue;
      if (!e.cores) return { e, exe, args: e.args(g.path) };
      const core = findCore(exe, g.platform);
      if (core) return { e, exe, args: ['-L', core, g.path] };
      missingCore = e;
    }
    return missingCore ? { missing: `O RetroArch está instalado, mas falta o núcleo de ${PLATFORMS[g.platform]}. Baixe dentro dele, em Atualizador online.` } : null;
  }
  async refresh() {
    const c = this.conf(), all = [], notes = [];
    for (const f of c.folders) { const r = await scan(f); all.push(...r.games.map(g => ({ ...g, folder: f }))); notes.push(...r.notes); }
    try { all.push(...await steam.steamGames()); } catch {}
    try { all.push(...steam.epicGames()); } catch {}
    this.found = all; this.notes = notes; this.ready = true;
    this.onChange();
    return this.list();
  }
  raw() { return [...this.found, ...this.conf().added]; }
  view(g) {
    const c = this.conf(), s = c.stats[g.id] || {}, platform = c.platforms[g.id] || g.platform;
    let state = 'ok', why = '';
    if (g.path && !exists(g.path)) { state = 'gone'; why = 'O arquivo não está mais nessa pasta.'; }
    else if (!['web', 'pc', 'steam', 'epic'].includes(platform)) {
      const e = platform === 'disc' ? null : this.engineFor({ ...g, platform });
      if (platform === 'disc') { state = 'setup'; why = 'Escolha a plataforma deste disco.'; }
      else if (!e) { state = 'setup'; why = `Falta um emulador de ${PLATFORMS[platform]}. Veja no Moonlight Lab.`; }
      else if (e.missing) { state = 'setup'; why = e.missing; }
    }
    const art = c.covers[g.id] || g.art;
    return { id: g.id, name: g.name, platform, platformName: PLATFORMS[platform], description: g.description || '', category: g.category || '', author: g.author || '', license: g.license || '', art: !art ? '' : /^https?:/.test(art) ? art : exists(art) ? this.files.url(art) : '',
      artAlt: g.artAlt || '', local: !g.url, browser: platform === 'web', link: g.url || '', added: !!g.added, path: g.path || '', state, why, fav: !!s.fav, last: s.last || 0, times: s.times || 0, seconds: s.seconds || 0, running: this.running.has(g.id), keys: c.keys[g.id] || null, gamepad: !!g.gamepad };
  }
  list() { return { ready: !!this.ready, games: this.raw().map(g => this.view(g)), folders: this.conf().folders, notes: this.notes, platforms: PLATFORMS }; }
  find(id) { const g = this.raw().find(x => x.id === id); if (!g) throw new Error('Esse jogo não está mais na biblioteca.'); return g; }
  addFolder(f) { const c = this.conf(); if (!c.folders.includes(f)) c.folders.push(f); this.save(c); return this.refresh(); }
  removeFolder(f) { const c = this.conf(); c.folders = c.folders.filter(x => x !== f); this.save(c); return this.refresh(); }
  addFile(file) {
    const c = this.conf(), ext = path.extname(file).slice(1).toLowerCase(), web = /^html?$/.test(ext);
    const id = (web ? 'web:' : 'pc:') + hash(file);
    if (this.raw().some(g => g.id === id)) throw new Error('Esse jogo já está na biblioteca.');
    c.added.push(web ? { id, added: true, platform: 'web', path: file, root: path.dirname(file), entry: path.basename(file), name: /^index\./i.test(path.basename(file)) ? path.basename(path.dirname(file)) : nice(path.basename(file)), art: artFor(path.dirname(file), true) }
      : { id, added: true, platform: 'pc', path: file, name: nice(path.basename(file)), art: artFor(file) });
    this.save(c); return this.list();
  }
  addLink({ name, url, category = '', description = '' }) {
    let u; try { u = new URL(/^https?:\/\//i.test(url) ? url : 'https://' + url); } catch { throw new Error('Esse link não está completo.'); }
    if (!/^https?:$/.test(u.protocol) || !u.hostname.includes('.')) throw new Error('Esse link não está completo.');
    const c = this.conf(), id = 'web:' + hash(u.toString());
    if (this.raw().some(g => g.id === id)) throw new Error('Esse jogo já está na lista.');
    c.added.push({ id, added: true, platform: 'web', url: u.toString(), name: String(name || '').trim() || u.hostname, category, description });
    this.save(c); return this.list();
  }
  remove(id) { const c = this.conf(); c.added = c.added.filter(g => g.id !== id); this.save(c); return this.list(); }
  patch(id, k, v) { const c = this.conf(); if (v == null) delete c[k][id]; else c[k][id] = v; this.save(c); return this.list(); }
  fav(id) { this.stat(id, s => { s.fav = !s.fav; }); return this.list(); }
  setEngine(id, exe) { const c = this.conf(); if (exe) c.engines[id] = exe; else delete c.engines[id]; this.save(c); return this.engines(); }
  stat(id, fn) { const c = this.conf(), s = c.stats[id] = c.stats[id] || {}; fn(s); this.save(c); }

  /** Inicia do jeito certo para cada plataforma. open(url) abre o navegador do sistema. */
  async play(id, open) {
    const g = this.find(id), v = this.view(g);
    if (v.state !== 'ok') throw new Error(v.why);
    if (v.platform === 'web') {
      let url = g.url;
      if (!url) {
        const root = g.zip ? await this.unpacked(g) : g.root;
        url = await this.web.publish(id, { name: v.name, root, entry: g.entry || 'index.html', keys: v.keys, gamepad: v.gamepad });
      }
      await open(url);
    } else if (v.platform === 'steam') await open(`steam://rungameid/${g.appid}`);
    else if (v.platform === 'epic') await open(`com.epicgames.launcher://apps/${encodeURIComponent(g.appName)}?action=launch&silent=true`);
    else {
      const run = v.platform === 'pc' ? { exe: g.path, args: [] } : this.engineFor({ ...g, platform: v.platform });
      await this.launch(id, run.exe, run.args, open);
    }
    this.stat(id, s => { s.last = Date.now(); s.times = (s.times || 0) + 1; });
    return this.view(g);
  }
  async unpacked(g) {
    const to = path.join(this.cacheDir, hash(g.path + fs.statSync(g.path).mtimeMs));
    const ok = path.join(to, '.pronto');
    if (exists(ok)) return fs.readFileSync(ok, 'utf8');
    const root = await unzip(g.path, to);
    fs.writeFileSync(ok, root);
    return root;
  }
  launch(id, exe, args, open) {
    if (/\.(lnk|url|desktop)$/i.test(exe)) return open('file:' + exe);
    return new Promise((ok, no) => {
      if (!W) { try { fs.accessSync(exe, fs.constants.X_OK); } catch { return no(new Error('Esse arquivo não tem permissão para executar.')); } }
      const p = spawn(exe, args, { cwd: path.dirname(exe), detached: true, stdio: 'ignore' }), t0 = Date.now();
      p.once('error', e => no(new Error(e.code === 'EACCES' ? 'O Windows não deixou abrir (talvez peça administrador).' : 'Não consegui abrir: ' + e.message)));
      p.once('spawn', () => { this.running.set(id, p.pid); p.unref(); ok(); this.onChange(); });
      p.once('exit', () => { this.running.delete(id); this.stat(id, s => { s.seconds = (s.seconds || 0) + Math.round((Date.now() - t0) / 1000); }); this.onChange(); });
    });
  }
}
module.exports = { Games, scan, zipNames, unzip, ENGINES, PLATFORMS, EXT, sniffDisc, nice };
