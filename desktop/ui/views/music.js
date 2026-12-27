import { html, useState, useEffect, useRef, useAsk, use, call, on, go, keep, lib, recent, Icon, Art, Btn, Row, Sk, Song, Empty, Problem, playlists, setPlaylists, ask, menu, Round, toast, plain, fail, tryCall } from '../core.js';
import { play, player, Songs } from '../player.js';

export const TABS = [['find', 'Descobrir'], ['pc', 'No seu PC'], ['lists', 'Playlists']];
const STYLES = [['', 'Tudo'], ['Electronic', 'Eletrônica'], ['Hip-Hop/Rap', 'Hip hop'], ['Pop', 'Pop'], ['Rock', 'Rock'], ['R&B/Soul', 'R&B e soul'], ['Lo-Fi', 'Lo-fi'], ['Latin', 'Latina'], ['House', 'House'], ['Jazz', 'Jazz'], ['Ambient', 'Ambiente']];
export const Tabs = ({ tabs, on: cur, pick }) => html`<div class="tabs" role="tablist">${tabs.map(([k, l]) => html`<button role="tab" aria-selected=${cur === k} class=${cur === k ? 'on' : ''} onClick=${() => pick(k)}>${l}</button>`)}</div>`;

export function Music({ tab = 'find', list }) {
  return html`<div class="page pad"><div class="head"><h1>Música</h1><${Tabs} tabs=${TABS} on=${tab} pick=${t => keep({ tab: t, list: null })}/></div>${tab === 'pc' ? html`<${Mine}/>` : tab === 'lists' ? html`<${Lists} open=${list}/>` : html`<${Find}/>`}</div>`;
}
function Band({ t, list }) {
  const on1 = use(player, p => p.playing && (p.queue[p.at] || {}).id === t.id);
  return html`<section class="band" aria-label="A mais ouvida"><div class="rim"/><div class="orb"><${Art} src=${t.artBig || t.art} alt=${t.art} name=${t.title} eager/></div><div class="txt"><p>A mais ouvida agora</p><h2>${t.title}</h2><p>${t.artist}</p><div class="acts"><${Btn} go icon=${on1 ? 'pause' : 'play'} fill onClick=${() => play(list, t)}>${on1 ? 'Pausar' : 'Ouvir'}<//></div></div></section>`;
}
function Find() {
  const [g, set] = useState(''), hot = useAsk(() => call('music:trending', g), [g]), fm = useAsk(() => call('music:radios'), []), l = use(lib, x => x.listen), now = use(player, p => (p.queue[p.at] || {}).id), heard = recent(l).slice(0, 14), srv = useAsk(() => call('music:serverSongs'), []);
  return html`<div class="chips">${STYLES.map(([k, n]) => html`<button class=${'chip' + (g === k ? ' on' : '')} onClick=${() => set(k)}>${n}</button>`)}</div>
    ${hot.data && hot.data[0] && html`<${Band} t=${hot.data[0]} list=${hot.data}/>`}
    ${hot.error ? html`<div style="margin-top:28px"><${Problem} what="As músicas em alta não carregaram" why=${hot.error} retry=${hot.retry}/></div>` : html`<${Row} title=${g ? `${STYLES.find(x => x[0] === g)[1]} em alta` : 'Em alta na semana'}>${hot.data ? hot.data.slice(1, 17).map(t => html`<${Song} key=${t.id} t=${t} list=${hot.data} playing=${now === t.id} onPlay=${play}/>`) : html`<${Sk} kind="sq"/>`}<//>`}
    ${heard.length > 0 && !g && html`<${Row} title="Ouvidas por último">${heard.map(t => html`<${Song} key=${t.id} t=${t} list=${heard} playing=${now === t.id} onPlay=${play}/>`)}<//>`}
    ${(srv.data || []).length > 0 && html`<${Row} title="Do seu servidor">${srv.data.slice(0, 16).map(t => html`<${Song} key=${t.id} t=${t} list=${srv.data} playing=${now === t.id} onPlay=${play}/>`)}<//>`}
    ${hot.data && hot.data.length > 17 && html`<section class="row"><header><h2>Para continuar ouvindo</h2></header><${Songs} list=${hot.data.slice(17, 40)} numbers=${false}/></section>`}
    ${(fm.data || []).length > 0 && html`<${Row} title="Rádios do Brasil">${fm.data.map(t => html`<${Song} key=${t.id} t=${t} list=${fm.data} playing=${now === t.id} onPlay=${play}/>`)}<//>`}`;
}
let scanned = false;
function Mine() {
  const [s, set] = useState({ list: null, n: 0, busy: false }), [q, setQ] = useState(''), [by, setBy] = useState('title');
  const scan = async () => { set(x => ({ ...x, busy: true, n: 0 })); try { const list = await call('music:scan'); scanned = true; set({ list, busy: false, n: 0 }); } catch (e) { fail(e); set(x => ({ ...x, busy: false })); } };
  useEffect(() => { const off = on('scan', n => set(x => ({ ...x, n }))); call('music:local').then(list => { set(x => ({ ...x, list })); if (!scanned) scan(); }); return off; }, []);
  const folder = async () => { const f = await call('pick:folder', 'Pasta de músicas'); if (!f) return; const c = await call('settings:get'); await call('settings:set', { musicFolders: [...new Set([...c.musicFolders, f])] }); scan(); };
  const list = (s.list || []).filter(t => !q || plain(`${t.title} ${t.artist} ${t.album}`).includes(plain(q))).sort((a, b) => by === 'new' ? b.added - a.added : by === 'artist' ? a.artist.localeCompare(b.artist, 'pt') || a.album.localeCompare(b.album, 'pt') || a.track - b.track : a.title.localeCompare(b.title, 'pt'));
  if (s.list && !s.list.length) return html`<${Empty} title=${s.busy ? 'Procurando suas músicas...' : 'Nenhuma música neste PC ainda'} acts=${html`<${Btn} go icon="folder" onClick=${folder}>Escolher pasta<//>`}>Olhei a pasta Músicas do seu computador. Se elas ficam em outro lugar, mostre onde.<//>`;
  return html`<div class="head"><label class="search"><${Icon} n="search"/><input placeholder="Filtrar" value=${q} onInput=${e => setQ(e.target.value)} aria-label="Filtrar músicas do PC"/></label><select class="select" style="border:0;padding:0 16px;color:var(--moon)" aria-label="Ordenar" value=${by} onChange=${e => setBy(e.target.value)}><option value="title">Por nome</option><option value="artist">Por artista</option><option value="new">Mais novas</option></select>
    <${Btn} small go icon="play" fill disabled=${!list.length} onClick=${() => play(list, list[0])}>Tocar tudo<//><${Btn} small icon="folder" onClick=${folder}>Adicionar pasta<//><span class="note">${s.busy ? `Procurando... ${s.n || ''}` : `${list.length} músicas`}</span></div>
    ${s.list ? html`<${Songs} list=${list.slice(0, 600)}/>` : html`<div class="sk" style="height:300px"/>`}${list.length > 600 && html`<p class="note" style="margin-top:14px">Mostrando as primeiras 600. Use o filtro para achar as outras.</p>`}`;
}
function Lists({ open }) {
  const { list } = use(playlists), p = list.find(x => x.id === open);
  const make = () => ask({ title: 'Nova playlist', label: 'Nome', ok: 'Criar playlist', run: name => setPlaylists([...playlists.get().list, { id: String(Date.now()), name, tracks: [] }]) });
  if (p) return html`<div class="head"><${Round} icon="back" label="Todas as playlists" onClick=${() => keep({ list: null })}/><h2 style="font-size:30px;margin-right:auto">${p.name}</h2><${Btn} go icon="play" fill disabled=${!p.tracks.length} onClick=${() => play(p.tracks, p.tracks[0])}>Tocar<//><${Round} icon="more" label="Opções da playlist" onClick=${e => menu(e, [{ icon: 'settings', label: 'Mudar nome', run: () => ask({ title: 'Mudar nome', label: 'Nome', value: p.name, ok: 'Salvar nome', run: name => setPlaylists(list.map(x => x.id === p.id ? { ...x, name } : x)) }) }, { icon: 'trash', label: 'Apagar playlist', run: () => ask({ title: `Apagar ${p.name}?`, text: 'As músicas continuam no app. Só a playlist some.', ok: 'Apagar playlist', run: () => { setPlaylists(list.filter(x => x.id !== p.id)); keep({ list: null }); } }) }])}/></div>
    ${p.tracks.length ? html`<${Songs} list=${p.tracks}/>` : html`<${Empty} title="Playlist vazia">Clique com o botão direito em qualquer música e escolha "Pôr em ${p.name}".<//>`}`;
  return html`${list.length ? html`<div class="grid sq"><button class="card sq" onClick=${make}><div class="art" style="display:grid;place-items:center;color:var(--moon)"><${Icon} n="plus" size="44"/></div><b>Nova playlist</b></button>${list.map(x => html`<button class="card sq" key=${x.id} onClick=${() => keep({ list: x.id })}><${Art} src=${(x.tracks[0] || {}).art} name=${x.name}/><b>${x.name}</b><span class="sub">${x.tracks.length === 1 ? '1 música' : `${x.tracks.length} músicas`}</span></button>`)}</div>` : html`<${Empty} title="Crie sua primeira playlist" acts=${html`<${Btn} go icon="plus" onClick=${make}>Criar playlist<//>`}>Junte músicas do PC, da internet e do seu servidor numa lista só.<//>`}`;
}
