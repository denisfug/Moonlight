import { html, render, useState, useEffect, useRef, use, call, on, nav, go, back, ui, lib, games, playlists, toast, Icon, Round, Art, Dialog } from './core.js';
import { Bar, Queue, player, toggle, step, volume } from './player.js';
import { Video, video } from './video.js';
import { Home, Shelf, Catalog, Detail, Picker, picker } from './views/titles.js';
import { Music } from './views/music.js';
import { Games, playGame } from './views/games.js';
import { Search, Library, Settings } from './views/other.js';

const AREAS = [['home', 'home', 'Início'], ['music', 'music', 'Música'], ['movies', 'film', 'Filmes'], ['series', 'series', 'Séries'], ['games', 'game', 'Jogos'], ['library', 'library', 'Biblioteca'], ['settings', 'settings', 'Configurações']];
const VIEWS = { home: Home, music: Music, movies: p => html`<${Shelf} key=${'m' + (p.genre || '')} type="movie" ...${p}/>`, series: p => html`<${Shelf} key="s" type="series" ...${p}/>`, games: Games, library: Library, settings: Settings, catalog: Catalog, detail: Detail, search: Search };
const areaOf = st => { for (let i = st.length - 1; i >= 0; i--) { const v = st[i].view; if (v === 'detail') return st[i].type === 'series' ? 'series' : st[i].type === 'movie' ? 'movies' : null; if (AREAS.some(a => a[0] === v)) return v; } return null; };

function Side({ mini }) {
  const st = use(nav, n => n.stack), cur = st[st.length - 1].view === 'search' ? null : areaOf(st), g = use(games, x => x.games), last = [...g].filter(x => x.last && x.state === 'ok').sort((a, b) => b.last - a.last)[0];
  const Item = ({ a: [k, i, l] }) => html`<button class=${'nav' + (cur === k ? ' on' : '')} aria-current=${cur === k ? 'page' : undefined} title=${mini ? l : undefined} onClick=${() => go(k, {}, { root: true })}><${Icon} n=${i}/><span>${l}</span></button>`;
  return html`<nav class="side" aria-label="Áreas"><div class="brand"><img src="logo.png" alt=""/><span>Moonlight</span></div>${AREAS.slice(0, 6).map(a => html`<${Item} a=${a}/>`)}<div class="grow"/>${last && html`<button class="again" onClick=${() => playGame(last)} title=${`Jogar ${last.name}`}><${Art} src=${last.art} alt=${last.artAlt} name=${last.name} cls="tiny"/><div><span>Jogar de novo</span><b>${last.name}</b></div></button>`}<${Item} a=${AREAS[6]}/></nav>`;
}
function Top({ mini, flip }) {
  const st = use(nav, n => n.stack), cur = st[st.length - 1], [q, set] = useState(''), t = useRef(), box = useRef();
  useEffect(() => { if (cur.view !== 'search' && document.activeElement !== box.current) set(''); else if (cur.view === 'search') set(cur.q); }, [cur]);
  const find = (v, now) => { set(v); clearTimeout(t.current); if (!v.trim()) return; t.current = setTimeout(() => { const s = nav.get().stack, l = s[s.length - 1]; if (l.view === 'search') nav.set({ stack: [...s.slice(0, -1), { view: 'search', q: v.trim() }] }); else go('search', { q: v.trim() }); }, now ? 0 : 450); };
  return html`<div class="top"><${Round} small icon="panel" label=${mini ? 'Abrir menu' : 'Encolher menu'} onClick=${flip}/>${st.length > 1 && html`<${Round} small icon="back" label="Voltar" onClick=${back}/>`}<label class="search"><${Icon} n="search" size="18"/><input id="busca" ref=${box} placeholder="Buscar música, filme, série ou jogo" value=${q} onInput=${e => find(e.target.value)} onKeyDown=${e => { if (e.key === 'Enter') find(e.target.value, true); if (e.key === 'Escape') { e.target.blur(); e.stopPropagation(); } }} aria-label="Buscar em tudo"/><kbd>Ctrl K</kbd></label></div>`;
}
function Menu({ m }) {
  const box = useRef(), close = () => ui.set({ menu: null });
  useEffect(() => { box.current.querySelector('button').focus({ focusVisible: false }); const f = e => { if (!box.current || !box.current.contains(e.target)) close(); }; addEventListener('mousedown', f, true); addEventListener('blur', close); return () => { removeEventListener('mousedown', f, true); removeEventListener('blur', close); }; }, []);
  return html`<div class="menu" role="menu" ref=${box} style=${`left:${m.x}px;top:${m.y}px`}>${m.items.map(i => html`<button role="menuitem" onClick=${() => { close(); i.run(); }}><${Icon} n=${i.icon} size="18"/>${i.label}</button>`)}</div>`;
}
function App() {
  const st = use(nav, n => n.stack), cur = st[st.length - 1], u = use(ui), on1 = use(player, p => p.at >= 0), View = VIEWS[cur.view] || Home, [w, setW] = useState(innerWidth), [down, setDown] = useState(false), mini = u.mini || w < 1080;
  useEffect(() => { const f = () => setW(innerWidth); addEventListener('resize', f); return () => removeEventListener('resize', f); }, []);
  useEffect(() => { const p = document.querySelector('.page'); if (!p || !cur.scroll) return; let n = 0; const f = () => { p.scrollTop = cur.scroll; if (Math.abs(p.scrollTop - cur.scroll) > 4 && n++ < 40) setTimeout(f, 50); }; f(); }, [cur]);
  useEffect(() => { const p = document.querySelector('.page'); setDown(!!p && p.scrollTop > 30); }, [cur]);
  const flip = () => { ui.set({ mini: !u.mini }); call('settings:set', { mini: !u.mini }); };
  return html`<div class=${on1 ? 'playing' : ''} style=${`height:100%;--b:${on1 ? '92px' : '0px'}`}><div class=${'shell' + (mini ? ' mini' : '')}><${Side} mini=${mini}/><main class=${'main' + (down ? ' scrolled' : '')} onScrollCapture=${e => e.target.classList.contains('page') && setDown(e.target.scrollTop > 30)}><${Top} mini=${mini} flip=${flip}/><${View} key=${cur.view + (cur.id || '') + (cur.r ? cur.r.id : '')} ...${cur}/></main></div>
    <${Bar}/>${u.drawer === 'queue' && html`<${Queue}/>`}<${Picker}/><${Video}/>${u.dialog && html`<${Dialog} d=${u.dialog}/>`}${u.menu && html`<${Menu} m=${u.menu}/>`}${u.toast && html`<div class="toast" role="status">${u.toast}</div>`}</div>`;
}

// ---- teclado e controle: a mesma lógica anda pela tela ----
const SEL = 'button:not(:disabled),input,select,[tabindex="0"]';
function scope() { return document.querySelector('.menu') || document.querySelector('.dialog') || document.querySelector('.video') || (picker.get().on && document.querySelector('.drawer')) || document; }
export function move(dir) {
  const root = scope(), all = [...root.querySelectorAll(SEL)].filter(e => e.offsetParent !== null && getComputedStyle(e).visibility !== 'hidden');
  let from = document.activeElement; if (!from || from === document.body || !root.contains(from)) from = null;
  const mid = r => [r.left + r.width / 2, r.top + r.height / 2];
  if (!from) { const e = all.find(x => x.closest('.page') && x.getBoundingClientRect().top > 60 && x.closest('.hero .acts, .card')) || all.find(x => x.closest('.page')) || all[0]; e && e.focus(); return; }
  const a = from.getBoundingClientRect(), [ax, ay] = mid(a), H = dir === 'left' || dir === 'right', s = dir === 'left' || dir === 'up' ? -1 : 1; let best, score = 1e9;
  for (const e of all) {
    if (e === from || from.contains(e) || e.contains(from)) continue;
    const b = e.getBoundingClientRect(); if (!b.width) continue; const [bx, by] = mid(b);
    const along = H ? (s > 0 ? b.left - a.right : a.left - b.right) : (s > 0 ? b.top - a.bottom : a.top - b.bottom), c = H ? (bx - ax) * s : (by - ay) * s;
    if (along < -Math.min(H ? a.width : a.height, H ? b.width : b.height) * .5 || c <= 2) continue;
    const gap = H ? Math.max(0, Math.max(a.top, b.top) - Math.min(a.bottom, b.bottom)) : Math.max(0, Math.max(a.left, b.left) - Math.min(a.right, b.right)), off = H ? Math.abs(by - ay) : Math.abs(bx - ax);
    if (H && gap > 40) continue;
    const v = Math.max(0, along) + gap * 3 + off * (H ? .8 : .25) + (from.closest('.side') !== e.closest('.side') ? 60 : 0);
    if (v < score) { score = v; best = e; }
  }
  if (best) { best.focus({ preventScroll: true, focusVisible: true }); best.scrollIntoView({ block: best.closest('.hero') ? 'end' : 'nearest', inline: 'center', behavior: document.body.classList.contains('calm') ? 'auto' : 'smooth' }); }
}
export function goBack() { const u = ui.get(); if (u.menu) ui.set({ menu: null }); else if (u.dialog) ui.set({ dialog: null }); else if (picker.get().on) picker.set({ on: null }); else if (u.drawer) ui.set({ drawer: null }); else if (!back() && nav.get().stack[0].view !== 'home') go('home', {}, { root: true }); }
addEventListener('keydown', e => {
  const typing = /^(INPUT|SELECT|TEXTAREA)$/.test(e.target.tagName) && e.target.type !== 'range', k = e.key;
  if ((e.ctrlKey && k.toLowerCase() === 'k') || (k === '/' && !typing)) { e.preventDefault(); const b = document.getElementById('busca'); b.focus(); b.select(); return; }
  if (e.altKey && /^[1-7]$/.test(k)) { e.preventDefault(); go(AREAS[k - 1][0], {}, { root: true }); return; }
  if (k === 'F11') { e.preventDefault(); full = !full; call('win:full', full); return; }
  if (e.ctrlKey && k === 'ArrowRight') { e.preventDefault(); step(1); return; } if (e.ctrlKey && k === 'ArrowLeft') { e.preventDefault(); step(-1); return; }
  if (k === 'Escape' || (k === 'Backspace' && !typing) || (e.altKey && k === 'ArrowLeft')) { e.preventDefault(); goBack(); return; }
  if (k === ' ' && !typing && e.target.tagName !== 'BUTTON') { e.preventDefault(); toggle(); return; }
  const d = { ArrowUp: 'up', ArrowDown: 'down', ArrowLeft: 'left', ArrowRight: 'right' }[k];
  if (d && !e.altKey && !(typing && (d === 'left' || d === 'right' || e.target.tagName === 'SELECT')) && !(e.target.type === 'range' && (d === 'left' || d === 'right'))) { e.preventDefault(); move(d); }
});
addEventListener('mouseup', e => { if (e.button === 3) goBack(); });
let full = false; on('full', v => { full = v; });
{
  const held = {}; const press = (b, f, now) => { const h = held[b]; if (!h) { held[b] = now + 420; f(); } else if (now > h && /^(up|down|left|right)$/.test(b)) { held[b] = now + 110; f(); } };
  const shift = d => { const s = areaOf(nav.get().stack) || 'home', i = AREAS.findIndex(a => a[0] === s); go(AREAS[(i + d + AREAS.length) % AREAS.length][0], {}, { root: true }); };
  const key = k => document.dispatchEvent(new KeyboardEvent('keydown', { key: k, bubbles: true }));
  const poll = now => {
    const p = document.hasFocus() && [...navigator.getGamepads()].find(Boolean);
    if (p) {
      const vid = !!video.get().now, b = i => p.buttons[i] && p.buttons[i].pressed, x = p.axes[0] || 0, y = p.axes[1] || 0;
      const want = { up: b(12) || y < -.6, down: b(13) || y > .6, left: b(14) || x < -.6, right: b(15) || x > .6, ok: b(0), no: b(1), play: b(2), find: b(3), lb: b(4), rb: b(5) };
      const act = { up: () => move('up'), down: () => move('down'), left: () => vid ? key('ArrowLeft') : move('left'), right: () => vid ? key('ArrowRight') : move('right'), ok: () => { const e = document.activeElement; if (vid && (!e || e === document.body)) key(' '); else if (e && e !== document.body) e.click(); else move('down'); }, no: () => vid ? key('Escape') : goBack(), play: () => vid ? key(' ') : toggle(), find: () => document.getElementById('busca').focus(), lb: () => vid || shift(-1), rb: () => vid || shift(1) };
      for (const k in want) if (want[k]) press(k, act[k], now); else delete held[k];
    }
    requestAnimationFrame(poll);
  };
  requestAnimationFrame(poll);
}

// ---- começo ----
const setGames = l => games.set(l);
on('games', setGames);
Promise.all([call('library:get'), call('playlists:get'), call('settings:get'), call('games:list'), call('app:info')]).then(([l, p, s, g, info]) => {
  lib.set({ ...l, ready: true }); playlists.set({ list: p }); games.set(g); ui.set({ mini: !!s.mini }); document.body.classList.toggle('calm', !!s.calm);
  if (typeof s.volume === 'number') player.set({ volume: s.volume });
  render(html`<${App}/>`, document.getElementById('app'));
  if (info.moved) setTimeout(() => toast('Trouxe seus favoritos e fontes da versão antiga'), 2500);
});
