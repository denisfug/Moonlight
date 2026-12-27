// Vídeo em tela cheia dentro da janela. O que o player da janela não abre vai para o player completo (mpv).
import { html, useState, useEffect, useRef, use, store, Icon, Round, Btn, call, on, time, saveWatch, lib, fail, toast, Problem } from './core.js';
import { pause as pauseMusic } from './player.js';

export const video = store({ now: null });
/** now: { url, item, title, start, headers, next } - item é o que fica salvo em "Continuar". */
export function watch(now) { pauseMusic(); video.set({ now }); }
const HARD = /\b(hevc|x265|h\.?265|dts|truehd|ac-?3|e-?ac-?3|ddp?5|atmos|avi|wmv|xvid)\b/i;

export function Video() { const now = use(video, v => v.now); return now ? html`<${Screen} key=${now.url} now=${now}/>` : null; }
function Screen({ now }) {
  const box = useRef(), v = useRef(), hls = useRef(), [s, set] = useState({ pos: now.start || 0, dur: 0, playing: false, wait: true, idle: false, err: '', ext: false, end: false }), up = p => set(x => ({ ...x, ...p })), idleT = useRef(), saved = useRef(0), full = useRef(false);
  const save = (pos, dur, force) => { if (!now.item || !dur || (!force && Date.now() - saved.current < 5000)) return; saved.current = Date.now(); saveWatch({ ...now.item, pos, dur }); };
  const leave = () => { const e = v.current; if (e && e.duration) save(e.currentTime, e.duration, true); if (full.current) call('win:full', false); call('video:awake', false); video.set({ now: null }); };
  const external = async () => {
    const e = v.current, start = e ? e.currentTime || now.start || 0 : now.start || 0; if (e) { e.pause(); e.removeAttribute('src'); e.load(); } if (hls.current) { hls.current.destroy(); hls.current = null; }
    up({ ext: true, err: '', wait: false });
    try { const r = await call('video:mpv', { url: now.url, title: now.title, start, headers: now.headers }); if (r.dur) save(r.pos, r.dur, true); if (r.dur && r.pos / r.dur > .97 && now.next) up({ ext: false, end: true }); else leave(); }
    catch (x) { up({ ext: false, err: x.message }); }
  };
  useEffect(() => on('mpv', p => save(p.pos, p.dur)), []);
  useEffect(() => {
    let dead = false; const e = v.current; e.volume = 1;
    (async () => {
      await call('video:headers', { url: now.url, headers: now.headers });
      if (dead) return;
      const info = await call('app:info');
      if (info.mpv && HARD.test(`${now.title} ${now.file || ''} ${now.url}`)) return external();
      if (/\.m3u8(\?|$)/i.test(now.url)) { const { default: Hls } = await import('./lib/hls.js'); if (dead) return; const x = hls.current = new Hls({ startPosition: now.start || -1 }); x.loadSource(now.url); x.attachMedia(e); x.on(Hls.Events.ERROR, (_, d) => d.fatal && stuck()); }
      else e.src = now.url;
      e.play().catch(() => {});
    })();
    const stuck = async () => { if (dead) return; if ((await call('app:info')).mpv) external(); else up({ wait: false, err: 'Esse vídeo não abriu no player da janela.' }); };
    e.onerror = () => e.src && !hls.current && stuck();
    e.onloadedmetadata = () => { if (now.start > 5 && !hls.current) e.currentTime = now.start; };
    let t0 = 0;
    e.onplaying = () => { up({ playing: true, wait: false }); call('video:awake', true); if (!t0) { t0 = 1; setTimeout(async () => { if (!dead && !e.paused && (e.videoWidth === 0 || (e.webkitAudioDecodedByteCount === 0 && /\.(mkv|ts|avi)/i.test(now.url))) && (await call('app:info')).mpv) { toast('O som deste vídeo precisa do player completo'); external(); } }, 3500); } };
    e.onwaiting = () => up({ wait: true }); e.onpause = () => { up({ playing: false }); call('video:awake', false); };
    e.ontimeupdate = () => { up({ pos: e.currentTime, dur: e.duration || 0 }); save(e.currentTime, e.duration); };
    e.onended = () => { save(e.duration, e.duration, true); up({ playing: false, end: true }); };
    return () => { dead = true; hls.current && hls.current.destroy(); e.onerror = null; e.pause(); e.removeAttribute('src'); };
  }, []);
  const wake = () => { up({ idle: false }); clearTimeout(idleT.current); idleT.current = setTimeout(() => v.current && !v.current.paused && up({ idle: true }), 2600); };
  const jump = d => { const e = v.current; if (e && isFinite(e.duration)) e.currentTime = Math.max(0, Math.min(e.duration, e.currentTime + d)); wake(); };
  const flip = () => { const e = v.current; e.paused ? e.play() : e.pause(); wake(); };
  const screen = () => { full.current = !full.current; call('win:full', full.current); };
  useEffect(() => {
    wake();
    const k = e => {
      if (e.target.tagName === 'INPUT' && e.key.startsWith('Arrow')) return;
      const f = { ' ': flip, k: flip, ArrowLeft: () => jump(-10), ArrowRight: () => jump(10), ArrowUp: () => { v.current.volume = Math.min(1, v.current.volume + .1); wake(); }, ArrowDown: () => { v.current.volume = Math.max(0, v.current.volume - .1); wake(); }, f: screen, F11: screen, m: () => { v.current.muted = !v.current.muted; }, Escape: () => full.current ? screen() : leave() }[e.key];
      if (f && !(e.key === ' ' && e.target.tagName === 'BUTTON')) { e.preventDefault(); e.stopPropagation(); f(); }
    };
    addEventListener('keydown', k, true); return () => { removeEventListener('keydown', k, true); clearTimeout(idleT.current); };
  }, []);
  return html`<div class=${'video' + (s.idle && s.playing ? ' idle' : '')} ref=${box} onMouseMove=${wake} role="dialog" aria-label="Vídeo"><video ref=${v} onClick=${flip} onDblClick=${screen} crossorigin="anonymous"/>
    <div class="ui" onClick=${e => e.target === e.currentTarget && flip()}><header><${Round} icon="back" label="Voltar" onClick=${leave}/><h2>${now.title}</h2></header>
    ${!s.err && !s.ext && html`<footer><div class="time"><span>${time(s.pos)}</span><input type="range" min="0" max=${s.dur || 1} step="any" value=${s.pos} style=${`--v:${s.dur ? s.pos / s.dur * 100 : 0}%`} aria-label="Posição do vídeo" onInput=${e => { v.current.currentTime = +e.target.value; wake(); }}/><span>${s.dur ? time(s.dur) : ''}</span></div>
      <div class="ctl"><button aria-label=${s.playing ? 'Pausar' : 'Tocar'} onClick=${flip}><${Icon} n=${s.playing ? 'pause' : 'play'} fill/></button><button aria-label="Voltar 10 segundos" title="Voltar 10 s" onClick=${() => jump(-10)}><${Icon} n="back10"/></button><button aria-label="Avançar 10 segundos" title="Avançar 10 s" onClick=${() => jump(10)}><${Icon} n="fwd10"/></button><button aria-label="Mudo" onClick=${() => { v.current.muted = !v.current.muted; }}><${Icon} n="volume"/></button><span class="grow"/>
        ${now.next && html`<button class="txt" onClick=${() => { leave(); now.next.run(); }}><${Icon} n="next" fill/>${now.next.label}</button>`}<button class="txt" title="Abre no player completo, com mais formatos, legendas e faixas de som" onClick=${external}>Som e legendas</button><button aria-label="Tela cheia" onClick=${screen}><${Icon} n="full"/></button></div></footer>`}</div>
    <div class="mid">${s.err ? html`<div class="dialog"><h2>Não deu para tocar</h2><p>${s.err}</p><div class="acts"><${Btn} go onClick=${leave}>Escolher outro link<//></div></div>` : s.end ? html`<div class="dialog"><h2>Acabou</h2><div class="acts">${now.next && html`<${Btn} go icon="next" fill onClick=${() => { leave(); now.next.run(); }}>${now.next.label}<//>`}<${Btn} onClick=${leave}>Voltar<//></div></div>` : s.ext ? html`<div class="dialog"><h2>Tocando no player completo</h2><p>O vídeo abriu em outra janela, porque este formato pede mais do que o player daqui. Aperte Q para fechar; o Moonlight guarda onde você parou.</p></div>` : s.wait && html`<div class="spin" role="status" aria-label="Carregando"/>`}</div></div>`;
}
