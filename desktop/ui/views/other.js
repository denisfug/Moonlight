// Busca global, Biblioteca e Configurações.
import { html, useState, useEffect, useRef, useAsk, use, call, on, go, back, keep, lib, keyOf, recent, done, games, Icon, Art, Btn, Round, Row, Poster, Song, Empty, Problem, Sk, ask, toast, fail, plain, ui, left, Phase, ago, playlists } from '../core.js';
import { play, player, Songs } from '../player.js';
import { watch } from '../video.js';
import { Tabs } from './music.js';
import { playGame } from './games.js';

let ticket = 0;
export function Search({ q }) {
  const [music, setMusic] = useState([]), films = useAsk(() => q ? call('video:search', { q, type: 'movie' }) : [], [q]), series = useAsk(() => q ? call('video:search', { q, type: 'series' }) : [], [q]), g = use(games), now = use(player, p => (p.queue[p.at] || {}).id), [busy, setBusy] = useState(true), local = useAsk(() => call('music:local'), []);
  useEffect(() => { const t = 's' + ++ticket; setMusic([]); setBusy(true); const off = on('music', m => { if (m.ticket === t && m.list.length) setMusic(x => [...x, m]); }); call('music:search', { q, ticket: t }).then(() => setBusy(false), () => setBusy(false)); return off; }, [q]);
  const has = s => plain(s).includes(plain(q)), gs = g.games.filter(x => has(x.name)), pc = (local.data || []).filter(t => has(`${t.title} ${t.artist} ${t.album}`)).slice(0, 12), pl = playlists.get().list.filter(p => has(p.name));
  const songs = music.filter(m => m.id !== 'radio' && m.id !== 'ytmusic').flatMap(m => m.list), good = [...pc, ...songs].map(t => ({ t, s: (plain(t.title) === plain(q)) * 4 + has(t.title) * 2 + plain(q).split(' ').every(w => plain(`${t.title} ${t.artist}`).includes(w)) * 3 - (t.preview ? 1 : 0) })).sort((a, b) => b.s - a.s).map(x => x.t), only = id => (music.find(m => m.id === id) || {}).list || [];
  const empty = !busy && !films.loading && !series.loading && !gs.length && !good.length && !(films.data || []).length && !(series.data || []).length && !music.length;
  return html`<div class="page pad"><div class="head"><h1>${`Resultados para "${q}"`}</h1></div>
    ${gs.length > 0 && html`<${Row} title="Jogos">${gs.slice(0, 14).map(x => html`<button class="card" key=${x.id} onClick=${() => go('games', { sel: x.id, tab: x.local ? 'lib' : 'online' }, { root: true })}><${Art} src=${x.art} alt=${x.artAlt} name=${x.name}/><b>${x.name}</b><span class="sub">${x.platformName}</span></button>`)}<//>`}
    ${pl.length > 0 && html`<${Row} title="Playlists">${pl.map(p => html`<button class="card sq" onClick=${() => go('music', { tab: 'lists', list: p.id })}><${Art} src=${(p.tracks[0] || {}).art} name=${p.name}/><b>${p.name}</b></button>`)}<//>`}
    ${(films.loading || (films.data || []).length > 0) && html`<${Row} title="Filmes">${films.data ? films.data.slice(0, 24).map(m => html`<${Poster} key=${m.id} i=${m}/>`) : html`<${Sk}/>`}<//>`}
    ${(series.loading || (series.data || []).length > 0) && html`<${Row} title="Séries">${series.data ? series.data.slice(0, 24).map(m => html`<${Poster} key=${m.id} i=${m}/>`) : html`<${Sk}/>`}<//>`}
    ${(good.length > 0 || busy) && html`<section class="row"><header><h2>Músicas</h2></header>${good.length ? html`<${Songs} list=${good.slice(0, 20)} numbers=${false}/>` : html`<div class="sk" style="height:180px"/>`}</section>`}
    ${only('ytmusic').length > 0 && html`<${Row} title="No YouTube Music">${only('ytmusic').map(t => html`<${Song} key=${t.id} t=${t} list=${[]} onPlay=${play}/>`)}<//>`}
    ${only('radio').length > 0 && html`<${Row} title="Rádios">${only('radio').map(t => html`<${Song} key=${t.id} t=${t} list=${only('radio')} playing=${now === t.id} onPlay=${play}/>`)}<//>`}
    ${empty && html`<${Empty} title="Nada com esse nome">Confira a escrita ou tente só uma parte do nome.<//>`}</div>`;
}

export function Library({ tab = 'fav' }) {
  const l = use(lib), g = use(games), now = use(player, p => (p.queue[p.at] || {}).id), fav = recent(l.fav), songs = fav.filter(x => x.type === 'music'), titles = fav.filter(x => x.type !== 'music'), gf = g.games.filter(x => x.fav);
  return html`<div class="page pad"><div class="head"><h1>Biblioteca</h1><${Tabs} tabs=${[['fav', 'Favoritos'], ['hist', 'Histórico'], ['files', 'Vídeos do PC'], ['live', 'Ao vivo']]} on=${tab} pick=${t => keep({ tab: t })}/></div>
    ${tab === 'files' ? html`<${Files}/>` : tab === 'live' ? html`<${Live}/>` : tab === 'hist' ? html`<${History}/>` : html`${!fav.length && !gf.length && html`<${Empty} title="Guarde aqui o que você gosta">Clique no coração de um filme, série, música ou jogo e ele aparece nesta tela.<//>`}
      ${titles.length > 0 && html`<${Row} title="Filmes e séries">${titles.map(i => html`<${Poster} key=${keyOf(i)} i=${i}/>`)}<//>`}${gf.length > 0 && html`<${Row} title="Jogos">${gf.map(x => html`<button class="card" key=${x.id} onClick=${() => go('games', { sel: x.id }, { root: true })}><${Art} src=${x.art} alt=${x.artAlt} name=${x.name}/><b>${x.name}</b><span class="sub">${x.platformName}</span></button>`)}<//>`}${songs.length > 0 && html`<section class="row"><header><h2>Músicas</h2></header><${Songs} list=${songs}/></section>`}`}</div>`;
}
function History() {
  const l = use(lib), g = use(games), all = [...recent(l.watch).map(w => ({ at: w.at, art: w.poster || w.thumb, name: w.name, sub: w.type === 'series' ? `Série, T${w.season} E${w.episode}` : w.type === 'video' ? 'Vídeo do PC' : 'Filme', p: w.dur ? w.pos / w.dur : 0, run: () => w.type === 'video' ? watch({ url: w.url, title: w.name, start: done(w) ? 0 : w.pos, item: w }) : go('detail', { type: w.type, id: w.id, seed: w }) })), ...recent(l.listen).map(t => ({ at: t.at, art: t.art, name: t.title, sub: `Música, ${t.artist}`, run: () => play([t], t) })), ...g.games.filter(x => x.last).map(x => ({ at: x.last, art: x.art, name: x.name, sub: `Jogo, ${x.platformName}`, run: () => go('games', { sel: x.id }, { root: true }) }))].sort((a, b) => b.at - a.at).slice(0, 150);
  let day = '';
  return all.length ? html`<div class="stack" style="max-width:900px">${all.map(x => { const d = ago(x.at), h = d !== day; day = d; return html`${h && html`<h3 style="margin:16px 0 4px;font-size:19px">${d}</h3>`}<button class="item" style="padding:10px 16px 10px 10px" onClick=${x.run}><${Art} src=${x.art} name=${x.name} cls="tiny" children=${null}/><div class="g"><b>${x.name}</b><p>${x.sub}</p></div>${x.p > .01 && html`<span style="width:26px;height:26px"><${Phase} p=${x.p}/></span>`}</button>`; })}</div>` : html`<${Empty} title="Nada por aqui ainda">O que você assistir, ouvir e jogar fica anotado nesta tela, só no seu computador.<//>`;
}
function Files() {
  const [n, bump] = useState(0), q = useAsk(() => call('video:local'), [n]), l = use(lib, x => x.watch);
  const add = async () => { const f = await call('pick:folder', 'Pasta de vídeos'); if (!f) return; const c = await call('settings:get'); await call('settings:set', { videoFolders: [...new Set([...c.videoFolders, f])] }); bump(n + 1); };
  if (q.loading) return html`<div class="sk" style="height:300px"/>`;
  if (!(q.data || []).length) return html`<${Empty} title="Nenhum vídeo neste PC ainda" acts=${html`<${Btn} go icon="folder" onClick=${add}>Escolher pasta<//>`}>Olhei a pasta Vídeos do seu computador. Se eles ficam em outro lugar, mostre onde.<//>`;
  return html`<div class="head"><span class="note">${q.data.length === 1 ? '1 vídeo' : `${q.data.length} vídeos`}</span><${Btn} small icon="folder" onClick=${add}>Adicionar pasta<//></div><div class="stack">${q.data.map(v => { const w = l['video:' + v.id]; return html`<button class="item" key=${v.id} onClick=${() => watch({ url: v.url, file: v.file, title: v.name, start: w && !done(w) ? w.pos : 0, item: { type: 'video', id: v.id, name: v.name, url: v.url } })}><${Icon} n="film" size="26"/><div class="g"><b>${v.name}</b><p>${v.folder}, ${(v.size / 1e6).toFixed(0)} MB</p></div>${w && !done(w) && w.dur > 0 && html`<span class="note">${left(w)}</span><span style="width:26px;height:26px"><${Phase} p=${w.pos / w.dur}/></span>`}</button>`; })}</div>`;
}
function Live() {
  const [n, bump] = useState(0), q = useAsk(() => call('live:list'), [n]), [f, setF] = useState(''), list = q.data || [], groups = [...new Set(list.map(c => c.group))];
  const add = () => call('live:import').then(l => l && (toast(`${l.length} canais entraram`), bump(n + 1)), fail), shown = list.filter(c => !f || c.group === f);
  if (!list.length) return html`<${Empty} title="Abra sua lista de canais" acts=${html`<${Btn} go icon="folder" onClick=${add}>Escolher lista M3U<//>`}>Use uma lista M3U de canais que você tem direito de assistir.<//>`;
  return html`<div class="head"><div class="chips">${groups.length > 1 && html`<button class=${'chip' + (f ? '' : ' on')} onClick=${() => setF('')}>Todos</button>`}${groups.length > 1 && groups.slice(0, 16).map(x => html`<button class=${'chip' + (f === x ? ' on' : '')} onClick=${() => setF(x)}>${x}</button>`)}</div><span style="flex:1"/><${Btn} small icon="folder" onClick=${add}>Trocar lista<//></div><div class="grid sq">${shown.slice(0, 300).map(c => html`<button class="card sq" key=${c.id} onClick=${() => watch({ url: c.url, title: c.name })}><${Art} src=${c.logo} name=${c.name}/><b>${c.name}</b><span class="sub">${c.group}</span></button>`)}</div>`;
}

export function Settings({ tab = 'app' }) {
  return html`<div class="page pad"><div class="head"><h1>Configurações</h1><${Tabs} tabs=${[['app', 'Geral'], ['video', 'Fontes de filmes'], ['music', 'Fontes de música'], ['keys', 'Atalhos']]} on=${tab} pick=${t => keep({ tab: t })}/></div>${tab === 'video' ? html`<${VideoSources}/>` : tab === 'music' ? html`<${MusicSources}/>` : tab === 'keys' ? html`<${Keys}/>` : html`<${General}/>`}</div>`;
}
const Switch = ({ on: v, label, ...p }) => html`<button class=${'switch' + (v ? ' on' : '')} role="switch" aria-checked=${v} aria-label=${label} ...${p}/>`;
function General() {
  const [n, bump] = useState(0), q = useAsk(() => call('settings:get'), [n]), info = useAsk(() => call('app:info'), []), s = q.data;
  if (!s || !info.data) return html`<div class="sk" style="height:320px;max-width:920px"/>`;
  const put = async p => { await call('settings:set', p); document.body.classList.toggle('calm', !!(await call('settings:get')).calm); bump(n + 1); };
  const folders = (k, title, text) => html`<section class="sect"><h2>${title}</h2><p>${text}</p><div class="stack">${s[k].map(f => html`<div class="item"><${Icon} n="folder" size="24"/><div class="g"><b>${f}</b></div><${Round} small icon="trash" label="Tirar esta pasta" onClick=${() => put({ [k]: s[k].filter(x => x !== f) })}/></div>`)}<div><${Btn} icon="folder" onClick=${async () => { const f = await call('pick:folder', title); if (f) put({ [k]: [...new Set([...s[k], f])] }); }}>Adicionar pasta<//></div></div></section>`;
  return html`${folders('musicFolders', 'Pastas de música', 'Onde o Moonlight procura as músicas do computador.')}${folders('videoFolders', 'Pastas de vídeo', 'Onde ele procura seus filmes e gravações.')}
    <section class="sect"><h2>Movimento</h2><div class="stack"><div class="item"><div class="g"><b>Menos animação</b><p>Deixa o app mais leve em computadores simples.</p></div><${Switch} on=${!!s.calm} label="Menos animação" onClick=${() => put({ calm: !s.calm })}/></div></div></section>
    <section class="sect"><h2>Sobre</h2><div class="stack"><div class="item"><div class="g"><b>Moonlight ${info.data.version}</b><p>${info.data.mpv ? 'Player completo pronto: abre todos os formatos de vídeo.' : 'O player completo (mpv) não está instalado. Vídeos comuns tocam; HEVC e alguns sons podem não abrir.'}</p></div><${Btn} small icon="folder" onClick=${() => call('app:folder')}>Pasta de dados<//></div></div></section>`;
}
function VideoSources() {
  const [n, bump] = useState(0), q = useAsk(() => call('video:sources'), [n]), [busy, setBusy] = useState(''), again = () => bump(x => x + 1);
  useEffect(() => on('sources', again), []);
  const add = async url => { setBusy(url); try { toast(`${await call('video:addSource', url)} entrou`); } catch (e) { fail(e); } setBusy(''); again(); };
  const mine = (q.data || {}).list || [], shop = ((q.data || {}).store || []).filter(s => !mine.some(m => m.url === s.url));
  return html`<section class="sect"><h2>Suas fontes</h2><p>Cada fonte traz catálogos, detalhes ou links de vídeo. Desligue as que não usa.</p><div class="stack">${mine.map(s => html`<div class="item" key=${s.url}><div class="g"><b>${s.name}</b><p>${s.about}</p>${s.p2p && html`<p>Usa torrent: os links dela não abrem aqui.</p>`}</div><${Switch} on=${s.enabled} label=${`Usar ${s.name}`} onClick=${() => call('video:toggleSource', s.url).then(again)}/><${Round} small icon="trash" label=${`Tirar ${s.name}`} onClick=${() => call('video:removeSource', s.url).then(again)}/></div>`)}
      <div><${Btn} go icon="link" onClick=${() => ask({ title: 'Adicionar fonte', text: 'Cole o endereço do addon. Ele costuma terminar em manifest.json.', label: 'Endereço', hint: 'https://', ok: 'Adicionar fonte', run: async url => { toast(`${await call('video:addSource', url)} entrou`); again(); } })}>Colar endereço<//></div></div></section>
    ${shop.length > 0 && html`<section class="sect"><h2>Loja</h2><p>Todas são gratuitas.</p><div class="stack">${shop.map(s => html`<div class="item" key=${s.url}><div class="g"><b>${s.name}</b><p>${s.about}</p></div><span class="pill">${s.gives}</span><${Btn} small icon="plus" disabled=${!!busy} onClick=${() => add(s.url)}>${busy === s.url ? 'Conferindo...' : 'Adicionar'}<//></div>`)}</div></section>`}`;
}
function MusicSources() {
  const [n, bump] = useState(0), q = useAsk(() => call('music:sources'), [n]), again = () => bump(x => x + 1), srv = (q.data || {}).server;
  const connect = () => ask({ title: 'Conectar seu servidor', text: 'Funciona com Navidrome e outros servidores Subsonic. A senha não fica guardada.', ok: 'Conectar', fields: [{ name: 'url', label: 'Endereço', hint: 'https://' }, { name: 'user', label: 'Usuário' }, { name: 'pass', label: 'Senha', type: 'password' }], run: async f => { await call('music:server', f); toast('Servidor conectado'); again(); } });
  return html`<section class="sect"><h2>Onde a busca procura</h2><p>As respostas aparecem juntas na busca.</p><div class="stack">${((q.data || {}).list || []).map(s => html`<div class="item" key=${s.id}><div class="g"><b>${s.name}</b><p>${s.about}</p></div><${Switch} on=${s.enabled} label=${`Usar ${s.name}`} onClick=${() => call('music:toggle', s.id).then(again)}/></div>`)}</div></section>
    <section class="sect"><h2>Seu servidor de música</h2><p>Para quem guarda as próprias músicas num servidor em casa.</p><div class="stack"><div class="item"><${Icon} n="server" size="24"/><div class="g"><b>${srv ? srv.user : 'Nenhum servidor'}</b><p>${srv ? srv.url : 'Conecte para ouvir suas músicas em qualquer lugar.'}</p></div>${srv ? html`<${Btn} small onClick=${() => call('music:server', null).then(again)}>Desconectar<//>` : html`<${Btn} small onClick=${connect}>Conectar<//>`}</div></div></section>`;
}
const KEYS = [['Ctrl + K', 'Buscar em tudo'], ['Setas', 'Andar pela tela'], ['Enter', 'Abrir'], ['Esc ou Backspace', 'Voltar'], ['Espaço', 'Tocar ou pausar a música'], ['Ctrl + setas', 'Música anterior ou próxima'], ['Alt + 1 a 7', 'Ir direto para uma área'], ['F11', 'Tela cheia'], ['No vídeo', 'Espaço pausa, setas pulam 10 segundos, F abre a tela cheia'], ['Controle', 'Direcional anda, X ou A abre, bola ou B volta, L1 e R1 trocam de área']];
const Keys = () => html`<section class="sect"><div class="stack">${KEYS.map(([k, d]) => html`<div class="item"><b style="width:190px">${k}</b><div class="g">${d}</div></div>`)}</div></section>`;
