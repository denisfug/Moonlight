// Música: fila, controles e teclas de mídia. Não divide nada com vídeo nem com jogos.
import { html, useState, useEffect, use, store, Icon, Art, Round, call, ask, toast, time, saveListen, lib, toggleFav, ui, menu, songMenu } from './core.js';

export const player = store({ queue: [], at: -1, playing: false, loading: false, shuffle: false, repeat: 'off', volume: .8, muted: false });
export const clock = store({ pos: 0, dur: 0 });
const audio = new Audio(); audio.preload = 'auto';
let hls = null, fadeT = null, errors = 0, counted = null, order = [];
export const current = () => { const p = player.get(); return p.queue[p.at]; };

function fade(to, ms, then) {
  clearInterval(fadeT); const from = audio.volume, t0 = performance.now();
  fadeT = setInterval(() => { const k = Math.min(1, (performance.now() - t0) / ms); audio.volume = from + (to - from) * k; if (k === 1) { clearInterval(fadeT); then && then(); } }, 16);
}
const level = () => { const p = player.get(); return p.muted ? 0 : p.volume ** 2; };
async function load(t) {
  if (hls) { hls.destroy(); hls = null; }
  clock.set({ pos: 0, dur: t.duration || 0 }); counted = null; player.set({ loading: true, playing: true });
  clearInterval(fadeT); audio.volume = level();
  let url = t.url;
  if (isYt(t)) { try { url = await call('music:youtube', t.id.slice(8)); } catch (e) { if (current() !== t) return; if (/confirmação/.test(e.message)) { player.set({ playing: false, loading: false }); ask({ title: 'O YouTube não liberou o som agora', text: 'Ele pediu uma confirmação para esta rede. Costuma passar sozinho depois de um tempo. Enquanto isso, a música abre no site oficial.', ok: 'Abrir no site', run: () => call('app:open', t.web) }); } else { toast(e.message); broken(true); } return; } if (current() !== t) return; }
  if (/\.m3u8(\?|$)/.test(url)) { const { default: Hls } = await import('./lib/hls.js'); if (current() !== t) return; hls = new Hls(); hls.loadSource(url); hls.attachMedia(audio); hls.on(Hls.Events.ERROR, (_, d) => d.fatal && broken()); }
  else audio.src = url;
  if (!player.get().playing) return;   // pausou enquanto o link chegava
  audio.play().catch(() => {});
  if (navigator.mediaSession) navigator.mediaSession.metadata = new MediaMetadata({ title: t.title, artist: t.artist, album: t.album || '', artwork: t.art ? [{ src: t.art, sizes: '480x480' }] : [] });
}
const isYt = t => /^ytmusic:/.test(t.id);
function broken(said) {
  const t = current(); if (!t) return;
  if (++errors > 3) { errors = 0; player.set({ playing: false, loading: false }); toast('Várias músicas não abriram. Confira a internet.'); return; }
  if (said !== true) toast(`${t.title} não abriu`); if (!step(1, false)) player.set({ playing: false, loading: false });
}
export function play(list, t) {
  const same = current(); if (same && same.id === t.id) return toggle();
  const queue = list.length ? [...list] : [t], at = Math.max(0, queue.findIndex(x => x.id === t.id));
  order = []; player.set({ queue, at }); errors = 0; load(queue[at]); refill();
}
export function toggle() {
  const p = player.get(), t = current(); if (!t) return;
  if (p.playing) { player.set({ playing: false }); fade(0, 260, () => { audio.pause(); audio.volume = level(); }); }
  else { player.set({ playing: true }); if (!audio.getAttribute('src') && !hls) return load(t); audio.volume = 0; audio.play().then(() => fade(level(), 260)).catch(broken); }
}
export function pause() { if (player.get().playing) toggle(); }
export function step(d, byHand = true) {
  const p = player.get(); if (!p.queue.length) return false;
  if (byHand) errors = 0;
  if (d < 0 && audio.currentTime > 4) { audio.currentTime = 0; return true; }
  let at;
  if (p.shuffle && d > 0) { if (order.length >= p.queue.length - 1) { if (p.repeat === 'off' && !byHand) return false; order = []; } order.push(p.queue[p.at].id); const rest = p.queue.map((_, i) => i).filter(i => i !== p.at && !order.includes(p.queue[i].id)); at = rest.length ? rest[Math.floor(Math.random() * rest.length)] : p.at; }
  else if (p.shuffle && order.length) { const id = order.pop(); at = p.queue.findIndex(x => x.id === id); }
  else { at = p.at + d; if (at >= p.queue.length) { if (p.repeat === 'off' && !byHand) return false; at = 0; } if (at < 0) at = p.queue.length - 1; }
  player.set({ at }); load(p.queue[at]); refill(); return true;
}
/** Perto do fim da fila, junta parecidas do YouTube Music para a música não parar. */
let filling = '';
async function refill() {
  const p = player.get(), t = p.queue[p.at]; if (!t || !isYt(t) || p.repeat !== 'off' || p.queue.length - p.at > 3 || filling === t.id) return;
  filling = t.id;
  try { const more = await call('music:similar', t.id.slice(8)), q = player.get(); if ((q.queue[q.at] || {}).id !== t.id) return; const have = new Set(q.queue.map(x => x.id)); player.set({ queue: [...q.queue, ...more.filter(x => !have.has(x.id)).slice(0, 24)] }); } catch {}
}
export function playNext(t) { const p = player.get(); if (p.at < 0) return play([t], t); const queue = p.queue.filter((x, i) => i === p.at || x.id !== t.id), at = queue.indexOf(p.queue[p.at]); queue.splice(at + 1, 0, t); player.set({ queue, at }); toast('Toca em seguida'); }
export function seek(s) { if (isFinite(audio.duration)) { audio.currentTime = s; clock.set({ pos: s }); } }
export function volume(v) { player.set({ volume: v, muted: false }); clearInterval(fadeT); audio.volume = level(); call('settings:set', { volume: v }); }
export function mute() { player.set(p => ({ ...p, muted: !p.muted })); audio.volume = level(); }
export function close() { audio.pause(); audio.removeAttribute('src'); audio.load(); if (hls) { hls.destroy(); hls = null; } player.set({ queue: [], at: -1, playing: false }); }

audio.onplaying = () => { errors = 0; player.set({ loading: false, playing: true }); };
audio.onwaiting = () => player.set({ loading: true });
audio.onpause = () => { if (!audio.ended && player.get().playing && !audio.seeking && audio.readyState > 2) player.set({ playing: false }); };
audio.onended = () => { if (player.get().repeat === 'one') { audio.currentTime = 0; audio.play(); } else if (!step(1, false)) player.set({ playing: false }); };
audio.onerror = () => { if (audio.src && current()) broken(); };
audio.ontimeupdate = () => { const t = current(); clock.set({ pos: audio.currentTime, dur: isFinite(audio.duration) ? audio.duration : (t && t.duration) || 0 }); if (t && counted !== t.id && audio.currentTime > 8) { counted = t.id; saveListen(t); } };
if (navigator.mediaSession) for (const [a, f] of [['play', toggle], ['pause', toggle], ['previoustrack', () => step(-1)], ['nexttrack', () => step(1)], ['seekto', d => seek(d.seekTime)]]) navigator.mediaSession.setActionHandler(a, f);

const Range = ({ v, max, onInput, label, text }) => html`<input type="range" min="0" max=${max || 1} step="any" value=${v} style=${`--v:${max ? v / max * 100 : 0}%`} onInput=${e => onInput(+e.target.value)} aria-label=${label} aria-valuetext=${text}/>`;
function Time({ live }) {
  const c = use(clock), [drag, set] = useState(null), v = drag ?? c.pos;
  if (live) return html`<div class="time" style="grid-template-columns:1fr"><span style="text-align:center">Ao vivo</span></div>`;
  return html`<div class="time" onChange=${e => { seek(+e.target.value); set(null); }}><span>${time(v)}</span><${Range} v=${v} max=${c.dur} onInput=${set} label="Posição da música" text=${time(v)}/><span>${time(c.dur)}</span></div>`;
}
export function Bar() {
  const p = use(player), t = p.queue[p.at], fav = use(lib, l => !!(t && l.fav['music:' + t.id])), queueOpen = use(ui, u => u.drawer === 'queue');
  if (!t) return null;
  return html`<div class="bar" role="region" aria-label="Tocando agora">
    <div class="who"><${Art} src=${t.art} name=${t.title} cls="tiny"/><div><b>${t.title}</b><span>${t.artist}</span></div><${Round} small icon="heart" fill=${fav} label=${fav ? 'Tirar dos favoritos' : 'Favoritar'} active=${fav} onClick=${() => toggleFav({ ...t, type: 'music' })}/></div>
    <div class="mid"><div class="ctl">
      <button class=${p.shuffle ? 'on' : ''} aria-label="Misturar" aria-pressed=${p.shuffle} title="Misturar" onClick=${() => { order = []; player.set({ shuffle: !p.shuffle }); }}><${Icon} n="shuffle"/></button>
      <button aria-label="Anterior" title="Anterior" onClick=${() => step(-1)}><${Icon} n="prev" fill/></button>
      <button class="pp" aria-label=${p.playing ? 'Pausar' : 'Tocar'} title="Espaço" onClick=${toggle}><${Icon} n=${p.playing ? 'pause' : 'play'} fill/></button>
      <button aria-label="Próxima" title="Próxima" onClick=${() => step(1)}><${Icon} n="next" fill/></button>
      <button class=${p.repeat !== 'off' ? 'on' : ''} aria-label=${{ off: 'Repetir: desligado', all: 'Repetir a fila', one: 'Repetir esta' }[p.repeat]} title="Repetir" onClick=${() => player.set({ repeat: { off: 'all', all: 'one', one: 'off' }[p.repeat] })}><${Icon} n=${p.repeat === 'one' ? 'repeat1' : 'repeat'}/></button></div><${Time} live=${t.live}/></div>
    <div class="end"><${Round} small icon=${p.muted || !p.volume ? 'mute' : 'volume'} label="Mudo" onClick=${mute}/><div class="vol"><${Range} v=${p.muted ? 0 : p.volume} max=${1} onInput=${volume} label="Volume" text=${Math.round(p.volume * 100) + '%'}/></div><${Round} small icon="queue" label="Fila" active=${queueOpen} onClick=${() => ui.set({ drawer: queueOpen ? null : 'queue' })}/><${Round} small icon="x" label="Fechar player" onClick=${close}/></div></div>`;
}
export function Queue() {
  const p = use(player), t = p.queue[p.at], next = p.queue.slice(p.at + 1, p.at + 60);
  useEffect(() => { if (!t) ui.set({ drawer: null }); }, [t]);
  if (!t) return null;
  return html`<aside class="drawer" aria-label="Fila"><header><h2>Tocando agora</h2><${Round} small icon="x" label="Fechar" onClick=${() => ui.set({ drawer: null })}/></header>
    <${Art} src=${t.artBig || t.art} name=${t.title} cls="now-art"/><header><div style="min-width:0"><h2>${t.title}</h2><span class="note">${[t.artist, t.album].filter(Boolean).join(', ')}</span></div></header>
    <header style="margin-top:22px"><h2 style="font-size:19px">${next.length ? 'Em seguida' : 'Fim da fila'}</h2></header>
    <div class="list">${next.map((x, i) => html`<button class="song" key=${x.id + i} onClick=${() => { player.set({ at: p.at + 1 + i }); load(x); }} onContextMenu=${e => songMenu(e, x)}><${Art} src=${x.art} name=${x.title} cls="tiny"/><div><b>${x.title}</b><span class="by">${x.artist}</span></div><span class="note">${x.duration ? time(x.duration) : ''}</span></button>`)}</div></aside>`;
}
export function Songs({ list, numbers = true }) {
  const now = use(player, p => (p.queue[p.at] || {}).id), fav = use(lib, l => l.fav);
  return html`<div class="list">${list.map((t, i) => html`<div class=${'song' + (now === t.id ? ' now' : '')} key=${t.id + i} onDblClick=${() => play(list, t)} onContextMenu=${e => songMenu(e, t)}><span class="n">${numbers ? i + 1 : ''}</span><button class="art" style="border-radius:10px;display:block" aria-label=${'Tocar ' + t.title} onClick=${() => play(list, t)}><${Art} src=${t.art} name=${t.title} cls="tiny"/></button><div><b>${t.title}</b><span class="by">${t.artist}</span></div><span class="al">${t.album || t.source || ''}</span>
    <div class="end"><button class=${fav['music:' + t.id] ? 'on' : ''} aria-label="Favoritar" onClick=${() => toggleFav({ ...t, type: 'music' })}><${Icon} n="heart" fill=${!!fav['music:' + t.id]} size="18"/></button><button aria-label="Mais opções" onClick=${e => songMenu(e, t)}><${Icon} n="more" size="18"/></button><span>${t.live ? 'Ao vivo' : t.duration ? time(t.duration) : ''}</span></div></div>`)}</div>`;
}
