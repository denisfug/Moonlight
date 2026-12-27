// Peças que todas as telas usam.
import { html, render, h, useState, useEffect, useRef, useMemo, useCallback } from './lib/preact.js';
import { ICONS } from './lib/icons.js';
export { html, render, h, useState, useEffect, useRef, useMemo, useCallback };
export const call = window.moon.call, on = window.moon.on;

// ---- estado compartilhado: cada área tem o seu, e a tela só escuta o que usa ----
export function store(value) {
  const subs = new Set();
  return { get: () => value, set(v) { value = typeof v === 'function' ? v(value) : { ...value, ...v }; subs.forEach(f => f(value)); }, sub(f) { subs.add(f); return () => subs.delete(f); } };
}
export function use(s, pick = x => x) {
  const [, tick] = useState(0), last = useRef();
  last.current = pick(s.get());
  useEffect(() => s.sub(v => { if (pick(v) !== last.current) tick(n => n + 1); }), [s]);
  return last.current;
}
/** Busca com estados de carregando e erro; troca de pergunta descarta a resposta velha. */
export function useAsk(fn, deps) {
  const [s, set] = useState({ loading: true });
  const again = useRef(0), [n, bump] = useState(0);
  useEffect(() => { let live = true; set(p => ({ loading: true, data: again.current ? p.data : undefined })); Promise.resolve().then(fn).then(data => live && set({ data }), e => live && set({ error: e.message || String(e) })); return () => { live = false; }; }, [...deps, n]);
  return { ...s, retry: () => { again.current++; bump(x => x + 1); } };
}

// ---- navegação ----
const start = [{ view: 'home' }];
export const nav = store({ stack: start });
export function go(view, params = {}, { root = false } = {}) {
  const st = nav.get().stack, page = document.querySelector('.page');
  if (page) st[st.length - 1].scroll = page.scrollTop;
  nav.set({ stack: root ? [{ view, ...params }] : [...st, { view, ...params }].slice(-30) });
}
export function back() { const st = nav.get().stack; if (st.length > 1) { nav.set({ stack: st.slice(0, -1) }); return true; } return false; }
export function keep(patch) { const st = nav.get().stack; Object.assign(st[st.length - 1], patch); nav.set({ stack: [...st] }); }

// ---- avisos ----
export const ui = store({ toast: '', dialog: null, menu: null, drawer: null, mini: false });
let toastT;
export function toast(t) { clearTimeout(toastT); ui.set({ toast: t }); toastT = setTimeout(() => ui.set({ toast: '' }), 3800); }
export const fail = e => toast((e && e.message || String(e)).replace(/^./, c => c.toUpperCase()));
export const tryCall = (name, arg) => call(name, arg).catch(e => { fail(e); return undefined; });

// ---- o que a pessoa curte, vê, ouve ----
export const lib = store({ ready: false, fav: {}, watch: {}, listen: {} });
let libT;
function saveLib() { clearTimeout(libT); libT = setTimeout(() => { const { fav, watch, listen } = lib.get(); call('library:set', { fav, watch, listen }); }, 400); }
export const keyOf = i => `${i.type}:${i.id}`;
export function toggleFav(i) {
  const fav = { ...lib.get().fav }, k = keyOf(i);
  if (fav[k]) { delete fav[k]; toast('Saiu dos favoritos'); } else { const { type, id, name, poster, background, logo, year, title, artist, art, url, duration, source, web } = i; fav[k] = JSON.parse(JSON.stringify({ type, id, name: name || title, poster, background, logo, year, title, artist, art, url, duration, source, web, at: Date.now() })); toast('Foi para os favoritos'); }
  lib.set({ fav }); saveLib();
}
export function saveWatch(i) { const watch = { ...lib.get().watch }; watch[keyOf(i)] = { ...watch[keyOf(i)], ...i, at: Date.now() }; lib.set({ watch }); saveLib(); }
export function dropWatch(i) { const watch = { ...lib.get().watch }; delete watch[keyOf(i)]; lib.set({ watch }); saveLib(); }
export function saveListen(t) {
  const listen = { ...lib.get().listen }, k = 'music:' + t.id;
  listen[k] = { type: 'music', id: t.id, title: t.title, artist: t.artist, album: t.album, art: t.art, url: t.url, duration: t.duration, source: t.source, live: t.live, at: Date.now(), times: ((listen[k] || {}).times || 0) + 1 };
  const keys = Object.keys(listen); if (keys.length > 300) keys.sort((a, b) => listen[a].at - listen[b].at).slice(0, keys.length - 300).forEach(x => delete listen[x]);
  lib.set({ listen }); saveLib();
}
export const done = w => w.dur > 0 && w.pos / w.dur > 0.93;
export const recent = map => Object.values(map).sort((a, b) => b.at - a.at);
export const games = store({ ready: false, games: [], folders: [], notes: [], platforms: {} });

// ---- texto ----
export const time = s => { s = Math.max(0, Math.floor(s || 0)); const h = Math.floor(s / 3600), m = Math.floor(s / 60) % 60, x = String(s % 60).padStart(2, '0'); return h ? `${h}:${String(m).padStart(2, '0')}:${x}` : `${m}:${x}`; };
export const left = w => { const m = Math.round((w.dur - w.pos) / 60); return m >= 60 ? `Faltam ${Math.floor(m / 60)} h ${m % 60 ? m % 60 + ' min' : ''}`.trim() : `Faltam ${Math.max(1, m)} min`; };
export const ago = t => { const d = (Date.now() - t) / 864e5; return !t ? 'Nunca' : d < 1 && new Date(t).getDate() === new Date().getDate() ? 'Hoje' : d < 2 ? 'Ontem' : d < 30 ? `Há ${Math.floor(d)} dias` : new Date(t).toLocaleDateString('pt-BR'); };
export const long = s => s < 60 ? (s ? 'Menos de 1 min' : 'Nada ainda') : s < 3600 ? `${Math.round(s / 60)} min` : `${Math.floor(s / 3600)} h ${Math.round(s % 3600 / 60)} min`;
export const plain = s => String(s || '').toLowerCase().normalize('NFD').replace(/[\u0300-\u036f]/g, '');
const GENRES = { Action: 'Ação', Adventure: 'Aventura', Animation: 'Animação', Biography: 'Biografia', Comedy: 'Comédia', Crime: 'Crime', Documentary: 'Documentário', Drama: 'Drama', Family: 'Família', Fantasy: 'Fantasia', History: 'História', Horror: 'Terror', Mystery: 'Mistério', Romance: 'Romance', 'Sci-Fi': 'Ficção científica', Sport: 'Esporte', Thriller: 'Suspense', War: 'Guerra', Western: 'Faroeste', 'Reality-TV': 'Reality', 'Talk-Show': 'Talk show', 'Game-Show': 'Game show', News: 'Notícias', Music: 'Música', Musical: 'Musical', Short: 'Curta' };
export const genre = g => GENRES[g] || g;
const CATS = { Popular: 'Em alta', New: 'Lançamentos', Featured: 'Destaques' };
export const catName = r => CATS[r.name] || r.name;

// ---- desenho ----
export const Icon = ({ n, fill, size }) => html`<svg class=${'ic' + (fill ? ' fill' : '')} viewBox="0 0 24 24" aria-hidden="true" style=${size && `width:${size}px;height:${size}px`} dangerouslySetInnerHTML=${{ __html: ICONS[n] }}></svg>`;
/** A fase da lua conta quanto já passou: nova = começo, cheia = quase no fim. */
export function Phase({ p }) {
  p = Math.min(1, Math.max(0.04, p));
  const r = 9, rx = Math.abs(1 - 2 * p) * r;
  return html`<svg viewBox="0 0 24 24" role="img" aria-label=${Math.round(p * 100) + '% visto'}><circle cx="12" cy="12" r="10.5" fill="#2b3873"/>${p > .985 ? html`<circle cx="12" cy="12" r=${r} fill="#F6EAD0"/>` : html`<path d=${`M12 ${12 - r}A${r} ${r} 0 0 1 12 ${12 + r}A${rx} ${r} 0 0 ${p < .5 ? 0 : 1} 12 ${12 - r}`} fill="#F6EAD0"/>`}</svg>`;
}
const hue = s => { let n = 7; for (const c of String(s)) n = (n * 31 + c.charCodeAt(0)) >>> 0; return [226, 248, 268, 326, 204, 350, 188][n % 7]; };
export function Art({ src, alt, name, cls = '', children, eager }) {
  const list = [src, alt].filter(Boolean), [i, set] = useState(0), [ok, setOk] = useState(false);
  useEffect(() => { set(0); setOk(false); }, [src]);
  return html`<div class=${'art ' + cls} style=${`--h:${hue(name)}`}>${!ok && html`<div class="none"><b>${name}</b></div>`}${list[i] && html`<img key=${list[i]} src=${list[i]} loading=${eager ? 'eager' : 'lazy'} decoding="async" alt="" style=${ok ? '' : 'opacity:0'} onLoad=${() => setOk(true)} onError=${() => set(i + 1)}/>`}${children}</div>`;
}
export const Btn = ({ icon, fill, go: g, small, quiet, children, ...p }) => html`<button class=${'btn' + (g ? ' go' : '') + (small ? ' small' : '') + (quiet ? ' quiet' : '')} ...${p}>${icon && html`<${Icon} n=${icon} fill=${fill}/>`}${children}</button>`;
export const Round = ({ icon, label, small, active, fill, ...p }) => html`<button class=${'round' + (small ? ' small' : '') + (active ? ' on' : '')} aria-label=${label} title=${label} ...${p}><${Icon} n=${icon} fill=${fill}/></button>`;
export const Empty = ({ title, children, acts }) => html`<div class="empty"><h3>${title}</h3><p>${children}</p>${acts && html`<div class="acts">${acts}</div>`}</div>`;
export const Problem = ({ what, why, retry }) => html`<div class="empty"><h3>${what}</h3><p>${(why || '').replace(/^./, c => c.toUpperCase())}. Confira a internet e tente de novo.</p>${retry && html`<div class="acts"><${Btn} icon="refresh" onClick=${retry}>Tentar de novo<//></div>`}</div>`;

export function Row({ title, more, children, kind = '' }) {
  const t = useRef(), [edge, set] = useState([true, false]);
  const look = () => { const e = t.current; if (e) set([e.scrollLeft < 8, e.scrollLeft + e.clientWidth > e.scrollWidth - 8]); };
  useEffect(() => { look(); const o = new ResizeObserver(look); o.observe(t.current); return () => o.disconnect(); }, []);
  useEffect(look);
  const move = d => t.current.scrollBy({ left: d * t.current.clientWidth * .82 });
  return html`<section class="row"><header><h2>${title}</h2><span class="grow"/>
    <div class="arrows" style=${edge[0] && edge[1] ? 'visibility:hidden' : ''}><${Round} small icon="left" label="Voltar na fileira" disabled=${edge[0]} onClick=${() => move(-1)}/><${Round} small icon="right" label="Avançar na fileira" disabled=${edge[1]} onClick=${() => move(1)}/></div>${more && html`<button class="btn small quiet" style="margin-right:-16px" onClick=${more}>Ver tudo</button>`}</header>
    <div class=${'track ' + kind} ref=${t} onScroll=${look}>${children}</div></section>`;
}
export const Sk = ({ n = 7, kind = '' }) => Array.from({ length: n }, (_, i) => html`<div class=${'card ' + kind} key=${i}><div class="sk" style=${`aspect-ratio:${kind === 'wide' ? '16/9' : kind === 'sq' ? 1 : '2/3'}`}/></div>`);

export const open = i => go('detail', { type: i.type, id: i.id, seed: i });
export const Poster = ({ i, extra }) => html`<button class="card" onClick=${() => open(i)} onContextMenu=${e => titleMenu(e, i)} aria-label=${i.name}><${Art} src=${i.poster} name=${i.name}/><b>${i.name}</b><span class="sub">${extra || [i.year, i.type === 'series' && 'Série'].filter(Boolean).join(', ') || ' '}</span></button>`;
export const Song = ({ t, list, playing, onPlay }) => html`<button class=${'card sq' + (playing ? ' now' : '')} onClick=${() => onPlay(list, t)} onContextMenu=${e => songMenu(e, t)} aria-label=${`${t.title}, ${t.artist}`}><${Art} src=${t.art} name=${t.title}><span class="over"><${Icon} n="play" fill/></span><//><b>${t.title}</b><span class="sub">${t.artist}</span></button>`;

export function menu(e, items) { e.preventDefault(); e.stopPropagation(); const r = e.currentTarget.getBoundingClientRect(), x = e.clientX || r.left, y = e.clientY || r.bottom; ui.set({ menu: { x: Math.min(x, innerWidth - 260), y: Math.min(y, innerHeight - items.length * 46 - 30), items: items.filter(Boolean) } }); }
export function titleMenu(e, i) { const l = lib.get(); menu(e, [{ icon: 'heart', label: l.fav[keyOf(i)] ? 'Tirar dos favoritos' : 'Favoritar', run: () => toggleFav(i) }, l.watch[keyOf(i)] && { icon: 'x', label: 'Tirar de "Continuar"', run: () => dropWatch(i) }]); }
export const playlists = store({ list: [] });
export function setPlaylists(list) { playlists.set({ list }); call('playlists:set', list); }
export const slim = ({ id, title, artist, album, art, url, duration, source, live, web }) => ({ id, title, artist, album, art, url, duration, source, live, web });
export function songMenu(e, t) {
  const { list } = playlists.get(), fav = lib.get().fav['music:' + t.id];
  menu(e, [
    { icon: 'queue', label: 'Tocar em seguida', run: () => import('./player.js').then(m => m.playNext(t)) },
    { icon: 'heart', label: fav ? 'Tirar dos favoritos' : 'Favoritar', run: () => toggleFav({ ...t, type: 'music' }) },
    ...list.slice(0, 8).map(p => ({ icon: 'playlist', label: `Pôr em ${p.name}`, run: () => { if (p.tracks.some(x => x.id === t.id)) return toast('Essa música já está lá'); setPlaylists(playlists.get().list.map(x => x.id === p.id ? { ...x, tracks: [...x.tracks, slim(t)] } : x)); toast(`Entrou em ${p.name}`); } })),
    t.web && { icon: 'out', label: 'Abrir no YouTube Music', run: () => call('app:open', t.web).catch(fail) },
    { icon: 'plus', label: 'Nova playlist', run: () => ask({ title: 'Nova playlist', label: 'Nome', ok: 'Criar playlist', run: name => { setPlaylists([...playlists.get().list, { id: String(Date.now()), name, tracks: [slim(t)] }]); toast(`Playlist ${name} criada`); } }) },
  ]);
}
/** Pergunta uma coisa só. */
export const ask = d => ui.set({ dialog: d });
export function Dialog({ d }) {
  const box = useRef(), close = () => ui.set({ dialog: null }), [busy, setBusy] = useState(false), [err, setErr] = useState('');
  useEffect(() => { const e = box.current.querySelector('input') || box.current.querySelector('.go'); e && e.focus(); }, []);
  const send = async ev => {
    ev.preventDefault();
    const f = Object.fromEntries(new FormData(ev.target)); if (d.label && !String(f.value || '').trim()) return;
    setBusy(true); setErr('');
    try { await d.run(d.label ? f.value.trim() : f); close(); } catch (e) { setErr(e.message); setBusy(false); }
  };
  return html`<div class="scrim" onClick=${close}/><form class="dialog" role="dialog" aria-label=${d.title} ref=${box} onSubmit=${send}><h2>${d.title}</h2>${d.text && html`<p>${d.text}</p>`}
    ${d.label && html`<label class="field">${d.label}<input name="value" value=${d.value || ''} placeholder=${d.hint || ''} autocomplete="off"/></label>`}
    ${(d.fields || []).map(f => html`<label class="field">${f.label}${f.options ? html`<select name=${f.name} value=${f.value}>${f.options.map(([v, l]) => html`<option value=${v}>${l}</option>`)}</select>` : html`<input name=${f.name} type=${f.type || 'text'} value=${f.value || ''} placeholder=${f.hint || ''} required=${!f.free} autocomplete="off"/>`}</label>`)}
    ${err && html`<p class="bad" role="alert">${err}</p>`}
    <div class="acts"><${Btn} type="button" quiet onClick=${close}>Cancelar<//><${Btn} go type="submit" disabled=${busy}>${busy ? 'Um instante...' : d.ok}<//></div></form>`;
}
