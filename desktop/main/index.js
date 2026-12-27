const { app, BrowserWindow, ipcMain, protocol, net, shell, dialog, session, powerSaveBlocker, Menu, screen } = require('electron');
const path = require('path'), fs = require('fs'), { pathToFileURL } = require('url');
const { Store } = require('./store'), { makeHttp } = require('./http'), { Addons, STORE, CINEMETA } = require('./addons'), { Music } = require('./music');
const { Local, hash } = require('./local'), { Files, inside } = require('./server'), { Games } = require('./games'), { WebPlay, KEYS } = require('./webplay');
const { findMpv, playMpv } = require('./mpv'), { migrate } = require('./migrate'), { MANIFEST: FREE } = require('./freecinema');

const { YouTube } = require('./youtube');

const arg = n => (process.argv.find(a => a.startsWith(`--${n}=`)) || '').slice(n.length + 3);
const dataDir = arg('dados') || path.join(app.getPath('appData'), 'Moonlight Desktop');
fs.mkdirSync(dataDir, { recursive: true });
app.setPath('userData', dataDir);
app.setPath('sessionData', path.join(dataDir, 'navegador'));
app.setAppUserModelId('com.moonlight.desktop');
if (!app.requestSingleInstanceLock()) app.quit();
protocol.registerSchemesAsPrivileged([{ scheme: 'app', privileges: { standard: true, secure: true, supportFetchAPI: true } }]);
Menu.setApplicationMenu(null);

const store = new Store(path.join(dataDir, 'dados'));
const http = makeHttp((u, o) => net.fetch(u, o), { version: app.getVersion() });
const files = new Files(), addons = new Addons(store, http), music = new Music(store, http), web = new WebPlay();
const local = new Local(store, files, path.join(dataDir, 'capas'));
const games = new Games(store, files, path.join(dataDir, 'jogos'), web);
// O script do YouTube roda numa página vazia e isolada: sem Node, sem arquivos, sem rede.
let lab = null;
async function evaluate(code, env) {
  if (!lab || lab.isDestroyed()) {
    const ses = session.fromPartition('isolado'); ses.webRequest.onBeforeRequest((d, cb) => cb({ cancel: !/^(data|about):/.test(d.url) }));
    lab = new BrowserWindow({ show: false, webPreferences: { sandbox: true, contextIsolation: true, session: ses, webSecurity: true } });
    lab.webContents.setWindowOpenHandler(() => ({ action: 'deny' }));
    await lab.loadURL('data:text/html,<title>x</title>');
  }
  let t; const run = lab.webContents.executeJavaScript(`(()=>{const f=new Function(${JSON.stringify(code)});return f()})()`);
  try { return await Promise.race([run, new Promise((_, no) => { t = setTimeout(() => { lab.destroy(); no(new Error('o script demorou demais')); }, 15000); })]); } finally { clearTimeout(t); }
}
const youtube = new YouTube({ fetch: (u, o) => net.fetch(u, { ...o, credentials: 'omit' }), evaluate, http, log: m => log(m) });
let win, awake = null;
const send = (ch, v) => { if (win && !win.isDestroyed()) win.webContents.send(ch, v); };
const log = m => { try { fs.appendFileSync(path.join(dataDir, 'moonlight.log'), `${new Date().toISOString()} ${m}\n`); } catch {} };
process.on('uncaughtException', e => log('erro: ' + (e.stack || e)));
process.on('unhandledRejection', e => log('erro: ' + ((e && e.stack) || e)));

const settings = () => store.get('settings', {});
const folder = k => { const s = settings(); if (s[k]) return s[k]; try { return [app.getPath(k === 'musicFolders' ? 'music' : 'videos')]; } catch { return []; } };
const openOutside = async url => {
  if (url.startsWith('file:')) { const e = await shell.openPath(url.slice(5)); if (e) throw new Error(e); return; }
  if (/^(https?:|steam:\/\/rungameid\/\d+$|com\.epicgames\.launcher:\/\/apps\/)/.test(url)) { if (arg('teste')) { store.set('ultimoLink', url); return; } return shell.openExternal(url); }
  throw new Error('Esse link não abre no navegador.');
};
const keepAwake = on => { if (on && awake === null) awake = powerSaveBlocker.start('prevent-display-sleep'); else if (!on && awake !== null) { powerSaveBlocker.stop(awake); awake = null; } };

// ---- o que a tela pode pedir ------------------------------------------------------------------
const api = {
  'app:info': () => ({ version: app.getVersion(), platform: process.platform, mpv: !!findMpv(process.resourcesPath), dataDir, keys: KEYS, moved: store.get('movedReport', null) }),
  'app:open': url => openOutside(/^https:\/\//.test(url) ? url : ''),
  'app:folder': () => shell.openPath(dataDir),
  'settings:get': () => ({ ...settings(), musicFolders: folder('musicFolders'), videoFolders: folder('videoFolders') }),
  'settings:set': patch => { store.set('settings', { ...settings(), ...patch }); return api['settings:get'](); },
  'pick:folder': async title => (await dialog.showOpenDialog(win, { title, properties: ['openDirectory'] })).filePaths[0] || null,
  'pick:image': async () => (await dialog.showOpenDialog(win, { title: 'Escolher capa', properties: ['openFile'], filters: [{ name: 'Imagens', extensions: ['png', 'jpg', 'jpeg', 'webp'] }] })).filePaths[0] || null,
  'pick:program': async () => (await dialog.showOpenDialog(win, { title: 'Escolher programa', properties: ['openFile'], filters: process.platform === 'win32' ? [{ name: 'Programas', extensions: ['exe'] }] : [] })).filePaths[0] || null,
  'pick:game': async () => (await dialog.showOpenDialog(win, { title: 'Escolher jogo', properties: ['openFile'], filters: [{ name: 'Jogos', extensions: process.platform === 'win32' ? ['exe', 'lnk', 'url', 'html', 'htm'] : ['*'] }] })).filePaths[0] || null,
  // filmes e séries
  'video:sources': () => ({ list: addons.list().map(s => ({ url: s.url, enabled: s.enabled, name: s.manifest.name, about: s.manifest.description || '', logo: s.manifest.logo, types: s.manifest.types, p2p: !!(s.manifest.behaviorHints || {}).p2p })), store: STORE }),
  'video:addSource': url => addons.add(url), 'video:removeSource': url => addons.remove(url), 'video:toggleSource': url => addons.toggle(url),
  'video:rows': type => addons.rows(type), 'video:catalog': q => addons.catalog(q), 'video:search': ({ q, type }) => addons.search(q, type), 'video:meta': ({ type, id }) => addons.meta(type, id),
  'video:streams': ({ type, id, ticket }) => addons.streams(type, id, part => send('streams', { ticket, ...part })),
  'video:headers': ({ url, headers }) => { extraHeaders = headers && Object.keys(headers).length ? { host: new URL(url).host, headers } : null; },
  'video:mpv': async ({ url, title, start, headers, volume }) => {
    const exe = findMpv(process.resourcesPath);
    if (!exe) throw new Error('O player completo (mpv) não está instalado.');
    const f = files.path(url);
    keepAwake(true);
    try { return await playMpv(exe, { url: f || url, title: title || 'Moonlight', start, headers, volume, extra: arg('teste') ? ['--vo=null', '--ao=null', '--no-fullscreen'] : [] }, (pos, dur) => send('mpv', { pos, dur })); }
    finally { keepAwake(false); if (win) { win.show(); win.focus(); } }
  },
  'video:local': () => local.videos(folder('videoFolders')),
  'video:awake': on => keepAwake(on),
  'live:import': async () => { const f = (await dialog.showOpenDialog(win, { title: 'Lista de canais', properties: ['openFile'], filters: [{ name: 'Lista M3U', extensions: ['m3u', 'm3u8'] }] })).filePaths[0]; if (!f) return null; const l = parseM3u(fs.readFileSync(f, 'utf8')); if (!l.length) throw new Error('Não achei canais nessa lista.'); store.set('channels', l); return l; },
  'live:list': () => store.get('channels', []), 'live:clear': () => store.set('channels', []),
  // música
  'music:local': () => local.tracks(), 'music:scan': () => local.music(folder('musicFolders'), n => send('scan', n)),
  'music:trending': genre => music.trending(genre), 'music:radios': () => music.radios(), 'music:search': ({ q, ticket }) => music.search(q, part => send('music', { ticket, ...part })),
  'music:youtube': id => youtube.url(id), 'music:similar': id => youtube.similar(id),
  'music:sources': () => ({ list: music.list(), server: music.server() && { url: music.server().url, user: music.server().user } }), 'music:toggle': id => music.toggle(id), 'music:server': s => music.setServer(s),
  'music:serverSongs': () => music.server() ? music.subsonic('getRandomSongs.view?size=40') : [],
  // jogos
  'games:list': () => games.list(), 'games:refresh': () => games.refresh(), 'games:addFolder': f => games.addFolder(f), 'games:removeFolder': f => games.removeFolder(f), 'games:addFile': f => games.addFile(f), 'games:addLink': g => games.addLink(g),
  'games:remove': id => games.remove(id), 'games:fav': id => games.fav(id), 'games:play': id => games.play(id, openOutside), 'games:cover': ({ id, file }) => games.patch(id, 'covers', file), 'games:platform': ({ id, platform }) => games.patch(id, 'platforms', platform), 'games:keys': ({ id, keys }) => games.patch(id, 'keys', keys),
  'games:engines': () => games.engines(), 'games:setEngine': ({ id, exe }) => games.setEngine(id, exe),
  'games:openFolder': id => shell.showItemInFolder(games.find(id).path),
  'games:test': async () => openOutside(await web.publish('_teste', { name: 'Teste do navegador e do controle', root: path.join(__dirname, '..', 'ui', 'teste'), entry: 'index.html', gamepad: true })),
  // o que a pessoa faz
  'library:get': () => store.get('library', { fav: {}, watch: {}, listen: {} }), 'library:set': l => { store.set('library', l); },
  'playlists:get': () => store.get('playlists', []), 'playlists:set': l => { store.set('playlists', l); },
  'win:full': on => win.setFullScreen(on),
};
let extraHeaders = null;
function parseM3u(t) {
  const out = []; let info = null;
  for (const raw of t.split(/\r?\n/)) {
    const l = raw.trim();
    if (l.startsWith('#EXTINF')) info = { name: l.slice(l.lastIndexOf(',') + 1).trim(), logo: (/tvg-logo="(https?:[^"]*)"/.exec(l) || [])[1] || '', group: (/group-title="([^"]*)"/.exec(l) || [])[1] || 'Canais' };
    else if (/^https?:\/\//.test(l)) { out.push({ id: 'live:' + hash(l), name: (info && info.name) || l, logo: info ? info.logo : '', group: info ? info.group : 'Canais', url: l }); info = null; }
  }
  return out.slice(0, 5000);
}
ipcMain.handle('call', async (e, name, a) => {
  if (!e.senderFrame || !e.senderFrame.url.startsWith('app://moonlight/')) return { error: 'recusado' };
  if (!Object.hasOwn(api, name)) return { error: 'recusado' };
  try { return { value: await api[name](a) }; } catch (x) { return { error: x.message || String(x) }; }
});

// ---- janela -------------------------------------------------------------------------------------
app.on('second-instance', () => { if (win) { if (win.isMinimized()) win.restore(); win.show(); win.focus(); } });
app.whenReady().then(async () => {
  await files.start();
  const ui = path.join(__dirname, '..', 'ui');
  protocol.handle('app', req => { const f = inside(ui, new URL(req.url).pathname); return f ? net.fetch(pathToFileURL(f).toString()) : new Response('', { status: 404 }); });
  const ses = session.defaultSession;
  ses.setPermissionRequestHandler((_, p, cb) => cb(p === 'fullscreen'));
  // vídeo e listas ao vivo: alguns endereços pedem cabeçalhos próprios e não liberam outras páginas
  ses.webRequest.onBeforeSendHeaders((d, cb) => { const h = d.requestHeaders; if (extraHeaders && new URL(d.url).host === extraHeaders.host) Object.assign(h, extraHeaders.headers); if (/^app:/.test(h.Origin || '')) delete h.Origin; if (/^app:/.test(h.Referer || '')) delete h.Referer; cb({ requestHeaders: h }); });
  ses.webRequest.onHeadersReceived((d, cb) => { const h = { ...d.responseHeaders }; for (const k of Object.keys(h)) if (/^access-control-allow-origin$/i.test(k)) delete h[k]; h['Access-Control-Allow-Origin'] = ['*']; cb({ responseHeaders: h }); });

  if (!store.get('migrated', false)) {
    const old = migrate(arg('antigo') || path.join(app.getPath('appData'), 'Moonlight'), store);
    store.set('sources', []);
    const first = [...new Set([CINEMETA, FREE, ...old.sources])];
    store.set('pendingSources', first);
    if (old.sources.length || old.favorites || old.watching) store.set('movedReport', { ...old, sources: old.sources.length });
  }
  // nunca maior que a tela; em tela pequena já abre maximizado
  const area = screen.getPrimaryDisplay().workAreaSize, b = { ...store.get('window', { width: 1360, height: 820, max: area.width < 1500 || area.height < 860 }) };
  b.width = Math.min(b.width, area.width); b.height = Math.min(b.height, area.height);
  if (b.x != null && !screen.getAllDisplays().some(d => b.x < d.bounds.x + d.bounds.width - 80 && b.x + b.width > d.bounds.x + 80 && b.y >= d.bounds.y - 20 && b.y < d.bounds.y + d.bounds.height - 80)) { delete b.x; delete b.y; }
  win = new BrowserWindow({ ...b, minWidth: 900, minHeight: 560, show: false, backgroundColor: '#070B1E', title: 'Moonlight', titleBarStyle: 'hidden', titleBarOverlay: { color: '#00000000', symbolColor: '#C9D2F5', height: 44 },
    icon: path.join(__dirname, '..', 'ui', 'logo.png'), webPreferences: { preload: path.join(__dirname, 'preload.js'), sandbox: true, contextIsolation: true, spellcheck: false, autoplayPolicy: 'no-user-gesture-required', backgroundThrottling: false } });
  if (b.max) win.maximize();
  win.once('ready-to-show', () => win.show());
  win.webContents.setWindowOpenHandler(({ url }) => { if (/^https:/.test(url)) shell.openExternal(url); return { action: 'deny' }; });
  win.webContents.on('will-navigate', (e, url) => { if (!url.startsWith('app://moonlight/')) e.preventDefault(); });
  win.webContents.on('render-process-gone', (_, d) => { log('a tela fechou: ' + d.reason); if (d.reason !== 'clean-exit') win.reload(); });
  win.webContents.on('console-message', e => { if (e.level === 'error') log('tela: ' + e.message); });
  win.on('closed', () => { win = null; if (lab && !lab.isDestroyed()) lab.destroy(); });
  win.on('close', () => { store.set('window', { ...win.getNormalBounds(), max: win.isMaximized() }); });
  win.on('enter-full-screen', () => send('full', true)); win.on('leave-full-screen', () => send('full', false));
  web.onBack = () => { if (win.isMinimized()) win.restore(); win.show(); win.focus(); if (process.platform === 'win32') { win.setAlwaysOnTop(true); win.setAlwaysOnTop(false); } };
  web.onBeat = (id, s) => { games.stat(id, x => { x.seconds = (x.seconds || 0) + s; x.last = Date.now(); }); };
  games.onChange = () => send('games', games.list());
  win.loadURL('app://moonlight/index.html');
  // fontes de fábrica e as da versão antiga entram sem segurar a abertura
  const wait = store.get('pendingSources', []);
  if (wait.length) { const left = []; for (const u of wait) { try { await addons.add(u); send('sources'); } catch (e) { if (!/já está/.test(e.message)) left.push(u); } } store.set('pendingSources', left); }
  games.refresh().catch(e => log('jogos: ' + e.message));
  if (arg('roteiro')) require('./script').run(win, arg('roteiro'), { games, addons, store });
});
app.on('window-all-closed', () => app.quit());
app.on('before-quit', () => { store.flush(); files.stop(); web.stop(); youtube.stop(); });
