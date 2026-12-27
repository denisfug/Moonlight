// Início, Filmes, Séries, ficha e escolha do link.
import { html, useState, useEffect, useRef, useAsk, use, call, on, go, back, open, lib, keyOf, toggleFav, done, recent, games, left, ago, genre, catName, Icon, Phase, Art, Btn, Round, Row, Sk, Poster, Song, Empty, Problem, titleMenu, ui, toast, fail, keep, nav, store } from '../core.js';
import { play, player } from '../player.js';
import { watch } from '../video.js';
import { playGame } from './games.js';

const asItem = (m, type) => ({ type: m.type || type, id: m.id, name: m.name, poster: m.poster, background: m.background, logo: m.logo, year: String(m.releaseInfo || m.year || '') });
const heroMemory = {};
/** Os títulos em alta que têm imagem grande de verdade. */
async function featured(types) {
  const k = types.join(); if (heroMemory[k]) return heroMemory[k];
  const lists = await Promise.all(types.map(async t => { const r = (await call('video:rows', t)).find(x => /cinemeta/i.test(x.sourceName)) || (await call('video:rows', t))[0]; return r ? (await call('video:catalog', r)).slice(0, 5) : []; }));
  const mix = []; for (let i = 0; i < 5; i++) for (const l of lists) if (l[i]) mix.push(l[i]);
  const full = (await Promise.all(mix.slice(0, 6).map(async m => { try { return { ...m, ...await call('video:meta', { type: m.type, id: m.id }) }; } catch { return null; } }))).filter(m => m && m.background);
  if (full.length) heroMemory[k] = full;
  return full;
}
export const Facts = ({ m }) => html`<div class="facts">${m.imdbRating && html`<span class="rate"><${Icon} n="star" fill/>${m.imdbRating}</span>`}${m.releaseInfo && html`<span>${m.releaseInfo}</span>`}${m.runtime && html`<span>${m.runtime}</span>`}<span>${(m.genres || m.genre || []).slice(0, 3).map(genre).join(', ')}</span></div>`;

function Hero({ types }) {
  const { data, loading } = useAsk(() => featured(types), [types.join()]), [i, set] = useState(0), hold = useRef(false), fav = use(lib, l => l.fav);
  const [badLogo, setBad] = useState({});
  useEffect(() => { if (!data || data.length < 2) return; const t = setInterval(() => { if (!hold.current && !document.hidden) set(x => (x + 1) % data.length); }, 9000); return () => clearInterval(t); }, [data]);
  if (loading) return html`<div class="hero"><div class="rim"/><div class="orb"><div class="sk" style="height:100%;border-radius:0"/></div></div>`;
  if (!data || !data.length) return html`<div style="height:84px"/>`;
  const m = data[i], it = asItem(m);
  return html`<section class="hero" aria-label="Destaque" onMouseEnter=${() => { hold.current = true; }} onMouseLeave=${() => { hold.current = false; }} onFocusCapture=${() => { hold.current = true; }} onBlurCapture=${() => { hold.current = false; }}>
    <div class="rim"/><div class="orb"><img key=${m.id} src=${m.background} alt=""/></div>
    <div class="txt">${m.logo && !badLogo[m.id] ? html`<img class="logo" src=${m.logo} alt=${m.name} onError=${() => setBad({ ...badLogo, [m.id]: 1 })}/>` : html`<h1>${m.name}</h1>`}<${Facts} m=${m}/><p>${m.description}</p>
      <div class="acts"><${Btn} go icon="play" fill onClick=${() => m.type === 'series' ? open(it) : pickStream(it, m)}>${m.type === 'series' ? 'Ver episódios' : 'Assistir'}<//><${Btn} onClick=${() => open(it)}>Detalhes<//><${Round} icon="heart" fill=${!!fav[keyOf(it)]} active=${!!fav[keyOf(it)]} label="Favoritar" onClick=${() => toggleFav(it)}/></div></div>
    <div class="dots">${data.map((x, n) => html`<button class=${n === i ? 'on' : ''} aria-label=${x.name} onClick=${() => set(n)}><i/></button>`)}</div></section>`;
}

/** Uma fileira de catálogo que só busca quando está chegando perto da tela. */
export function CatalogRow({ r, title, extra = {}, eager, hide = [] }) {
  const box = useRef(), [near, set] = useState(!!eager);
  useEffect(() => { if (near) return; const o = new IntersectionObserver(e => e[0].isIntersecting && set(true), { rootMargin: '500px' }); o.observe(box.current); return () => o.disconnect(); }, []);
  const q = useAsk(() => near ? call('video:catalog', { ...r, ...extra }) : new Promise(() => {}), [near, r.source + r.id + JSON.stringify(extra)]);
  const list = (q.data || []).filter(m => !hide.includes(m.id));
  if (q.data && !list.length) return null;
  return html`<div ref=${box}><${Row} title=${title} more=${q.data && list.length > 7 && (() => go('catalog', { r, title, extra }))}>${q.error ? html`<${Problem} what="Esta fileira não carregou" why=${q.error} retry=${q.retry}/>` : q.data ? list.slice(0, 30).map(m => html`<${Poster} key=${m.id} i=${m}/>`) : html`<${Sk}/>`}<//></div>`;
}

const Keep = ({ w }) => w.type === 'music'
  ? html`<button class="card wide" onClick=${() => play([w], w)} aria-label=${`Ouvir ${w.title}`}><${Art} src=${w.art} name=${w.title}><span class="tag">Ouvir de novo</span><span class="over"><${Icon} n="play" fill/></span><//><b>${w.title}</b><span class="sub">${w.artist}</span></button>`
  : w.type === 'game' ? html`<button class="card wide" onClick=${() => playGame(w.g)} aria-label=${`Jogar ${w.g.name}`}><${Art} src=${w.g.artAlt || w.g.art} alt=${w.g.art} name=${w.g.name}><span class="tag">Jogar</span><span class="over"><${Icon} n="play" fill/></span><//><b>${w.g.name}</b><span class="sub">${w.g.platformName}, ${ago(w.g.last).toLowerCase()}</span></button>`
  : html`<button class="card wide" onClick=${() => resume(w)} onContextMenu=${e => titleMenu(e, w)} aria-label=${`Continuar ${w.name}`}><${Art} src=${w.thumb || w.background || (/^tt\d/.test(w.id) ? `https://images.metahub.space/background/medium/${w.id}/img` : '')} alt=${w.poster} name=${w.name}><span class="phase"><${Phase} p=${w.pos / w.dur}/>${left(w)}</span><span class="over"><${Icon} n="play" fill/></span><//><b>${w.name}</b><span class="sub">${w.type === 'series' ? `T${w.season} E${w.episode}${w.epName ? ', ' + w.epName : ''}` : w.type === 'video' ? 'Vídeo do PC' : 'Filme'}</span></button>`;
function resume(w) {
  if (w.type === 'video') return watch({ url: w.url, title: w.name, start: w.pos, item: w });
  if (w.last && w.last.url && Date.now() - w.at < 6 * 3600e3) return watch({ ...w.last, title: titleOf(w), start: w.pos, item: w });
  pickStream(w, null, { id: w.videoId, season: w.season, episode: w.episode, name: w.epName });
}
/** Assistir, ouvir e jogar juntos, do mais recente para o mais antigo. */
export function Continue({ only }) {
  const l = use(lib), g = use(games);
  const watching = recent(l.watch).filter(w => w.dur && w.pos > 30 && !done(w)).slice(0, 12), songs = only ? [] : recent(l.listen).filter(t => /^(ytmusic|audius|archive|jamendo|openverse|radio):/.test(t.id)).slice(0, 4), played = only ? [] : g.games.filter(x => x.last && x.state === 'ok').sort((a, b) => b.last - a.last).slice(0, 5).map(x => ({ type: 'game', id: x.id, at: x.last, g: x }));
  const all = [...watching.filter(w => !only || w.type === only), ...songs, ...played].sort((a, b) => b.at - a.at);
  return all.length ? html`<${Row} title=${only ? 'Continuar assistindo' : 'Continuar de onde parou'}>${all.map(w => html`<${Keep} key=${w.type + w.id} w=${w}/>`)}<//>` : null;
}
function Because() {
  const l = use(lib), w = recent(l.watch).find(x => /^tt/.test(x.id));
  const q = useAsk(async () => { if (!w) return null; const m = await call('video:meta', { type: w.type, id: w.id }), g = (m.genres || m.genre || [])[0], r = (await call('video:rows', w.type)).find(x => x.genres.includes(g)); return r ? { g, r } : null; }, [w && w.id]);
  return q.data ? html`<${CatalogRow} r=${q.data.r} extra=${{ genre: q.data.g }} title=${`Porque você viu ${w.name}`} hide=${[w.id]}/>` : null;
}
const useRows = type => { const [n, set] = useState(0); useEffect(() => on('sources', () => { for (const k in heroMemory) delete heroMemory[k]; set(x => x + 1); }), []); return useAsk(() => call('video:rows', type), [type, n]); };

const HOME_G = [['Action', 12], ['Comedy', 42], ['Horror', 350], ['Animation', 188], ['Sci-Fi', 226], ['Romance', 326], ['Documentary', 150], ['Crime', 268]];
export function Home() {
  const mv = useRows('movie'), sr = useRows('series'), l = use(lib), g = use(games), hot = useAsk(() => call('music:trending'), []), now = use(player, p => (p.queue[p.at] || {}).id);
  const m = mv.data || [], s = sr.data || [], find = (list, re) => list.find(r => /cinemeta/i.test(r.sourceName) && re.test(r.name)) || null;
  const favs = recent(l.fav), top = find(m, /popular/i) || m[0], newM = find(m, /new|year/i), topS = find(s, /popular/i) || s[0];
  return html`<div class="page"><${Hero} types=${['movie', 'series']}/><${Continue}/>
    ${newM && html`<${CatalogRow} r=${newM} title="Novidades em filmes" eager/>`}${topS && html`<${CatalogRow} r=${topS} title="Séries em alta" eager/>`}
    ${hot.data && hot.data.length > 0 && html`<${Row} title="Para ouvir agora" more=${() => go('music', {}, { root: true })}>${hot.data.slice(0, 14).map(t => html`<${Song} key=${t.id} t=${t} list=${hot.data} playing=${now === t.id} onPlay=${play}/>`)}<//>`}
    ${g.games.length > 0 && html`<${Row} title="Seus jogos" more=${() => go('games', {}, { root: true })}>${[...g.games].sort((a, b) => b.fav - a.fav || b.last - a.last).slice(0, 14).map(x => html`<button class="card" key=${x.id} onClick=${() => go('games', { sel: x.id }, { root: true })}><${Art} src=${x.art} alt=${x.artAlt} name=${x.name}/><b>${x.name}</b><span class="sub">${x.platformName}</span></button>`)}<//>`}
    <${Because}/>
    ${favs.length > 0 && html`<${Row} title="Seus favoritos" more=${() => go('library', { tab: 'fav' }, { root: true })}>${favs.slice(0, 16).map(i => i.type === 'music' ? html`<${Song} key=${keyOf(i)} t=${i} list=${favs.filter(x => x.type === 'music')} playing=${now === i.id} onPlay=${play}/>` : html`<${Poster} key=${keyOf(i)} i=${i}/>`)}<//>`}
    ${top && top.genres.length > 0 && html`<${Row} title="Escolher pelo clima">${HOME_G.filter(x => top.genres.includes(x[0])).map(([k, h]) => html`<button class="card wide" style="width:216px" key=${k} onClick=${() => go('movies', { genre: k }, { root: true })} aria-label=${genre(k)}><div class="art" style=${`--h:${h};aspect-ratio:2/1`}><div class="none"><b style="font-size:21px">${genre(k)}</b></div></div></button>`)}<//>`}
    ${mv.data && !m.length && !s.length && html`<div style="padding:0 var(--pad)"><${Empty} title="Ligue uma fonte para ver filmes e séries" acts=${html`<${Btn} go onClick=${() => go('settings', { tab: 'video' })}>Escolher fontes<//>`}>As fontes trazem os catálogos. Há opções gratuitas prontas para ligar.<//></div>`}</div>`;
}

export function Shelf({ type, genre: g0 }) {
  const q = useRows(type), [g, set] = useState(g0 || ''), rows = q.data || [], genres = [...new Set(rows.flatMap(r => r.genres))].filter(x => !/^\d+$/.test(x));
  const base = rows.find(r => r.genres.includes(g));
  const pick = x => { set(x); keep({ genre: x }); };
  return html`<div class="page">${g ? html`<div style="height:88px"/>` : html`<${Hero} types=${[type]}/>`}
    ${genres.length > 0 && html`<div class="chips" style="padding:22px var(--pad) 0"><button class=${'chip' + (g ? '' : ' on')} onClick=${() => pick('')}>Tudo</button>${genres.slice(0, 15).map(x => html`<button class=${'chip' + (g === x ? ' on' : '')} onClick=${() => pick(g === x ? '' : x)}>${genre(x)}</button>`)}</div>`}
    ${g && base ? html`<div style="padding:28px var(--pad) 0"><${Grid} key=${g} r=${base} extra=${{ genre: g }}/></div>` : html`<${Continue} only=${type}/>${rows.map((r, i) => html`<${CatalogRow} key=${r.source + r.id} r=${r} title=${catName(r)} eager=${i < 2}/>`)}`}
    ${q.data && !rows.length && html`<div style="padding:0 var(--pad)"><${Empty} title=${type === 'movie' ? 'Nenhuma fonte de filmes ligada' : 'Nenhuma fonte de séries ligada'} acts=${html`<${Btn} go onClick=${() => go('settings', { tab: 'video' })}>Escolher fontes<//>`}>Ligue uma fonte para os catálogos aparecerem aqui.<//></div>`}</div>`;
}
/** Grade que continua buscando enquanto a pessoa desce. */
function Grid({ r, extra }) {
  const [s, set] = useState({ list: [], end: false, busy: false, err: '' }), foot = useRef(), st = useRef(s); st.current = s;
  const more = async () => { const c = st.current; if (c.busy || c.end) return; set(x => ({ ...x, busy: true, err: '' })); try { const l = await call('video:catalog', { ...r, ...extra, skip: c.list.length || undefined }), have = new Set(c.list.map(m => m.id)), fresh = l.filter(m => !have.has(m.id)); set(x => ({ list: [...x.list, ...fresh], end: !fresh.length || !r.pages, busy: false, err: '' })); } catch (e) { set(x => ({ ...x, busy: false, err: e.message })); } };
  useEffect(() => { const o = new IntersectionObserver(e => e[0].isIntersecting && more(), { rootMargin: '900px' }); o.observe(foot.current); return () => o.disconnect(); }, []);
  return html`<div class="grid">${s.list.map(m => html`<${Poster} key=${m.id} i=${m}/>`)}${s.busy && html`<${Sk} n=${8}/>`}</div>${s.err && html`<div style="margin-top:20px"><${Problem} what="Não consegui carregar mais" why=${s.err} retry=${more}/></div>`}<div ref=${foot} style="height:2px"/>`;
}
export const Catalog = ({ r, title, extra }) => html`<div class="page pad"><div class="head"><h1>${title}</h1></div><${Grid} r=${r} extra=${extra}/></div>`;

export function Detail({ type, id, seed }) {
  const q = useAsk(() => call('video:meta', { type, id }), [type, id]), m = q.data || {}, l = use(lib), w = l.watch[`${type}:${id}`], it = { ...asItem({ ...seed, ...m, id, type }, type), name: m.name || (seed && seed.name) || '' }, fav = l.fav[keyOf(it)], [bad, setBad] = useState(false);
  const eps = (m.videos || []).filter(v => v.season != null), seasons = [...new Set(eps.map(e => e.season))].sort((a, b) => (a || 99) - (b || 99)), [ss, setS] = useState(null), cur = ss ?? (w && w.season) ?? seasons[0];
  const list = eps.filter(e => e.season === cur).sort((a, b) => (a.episode || a.number) - (b.episode || b.number)), wait = e => e.released && new Date(e.released) > new Date();
  const ep = e => ({ id: e.id, season: e.season, episode: e.episode || e.number, name: e.name || e.title, thumb: e.thumbnail });
  const nextUp = () => { if (w && w.videoId && !done(w)) return { id: w.videoId, season: w.season, episode: w.episode, name: w.epName }; const all = eps.filter(e => e.season > 0 && !wait(e)).sort((a, b) => a.season - b.season || (a.episode || a.number) - (b.episode || b.number)); const i = w ? all.findIndex(e => e.id === w.videoId) : -1; return all.length ? ep(all[i + 1] || all[0]) : null; };
  const go1 = type === 'series' ? nextUp() : null, trailer = (m.trailerStreams || [])[0] || ((m.trailers || [])[0] && { ytId: m.trailers[0].source });
  const alike = useAsk(async () => { const g = (m.genres || m.genre || [])[0]; if (!g) return null; const r = (await call('video:rows', type)).find(x => x.genres.includes(g)); return r && { r, g }; }, [m.id]);
  return html`<div class="page detail"><div style="position:relative">${(m.background || it.background) && html`<div class="art-bg"><img src=${m.background || it.background} alt=""/></div>`}
    <div class="info">${m.logo && !bad ? html`<img class="logo" src=${m.logo} alt=${it.name} onError=${() => setBad(true)}/>` : html`<h1>${it.name}</h1>`}${q.data && html`<${Facts} m=${m}/>`}
      ${q.loading && html`<div class="sk" style="height:96px;max-width:560px"/>`}${q.error && html`<${Problem} what="Os detalhes não carregaram" why=${q.error} retry=${q.retry}/>`}
      <p>${m.description}</p>
      <div class="acts"><${Btn} go icon="play" fill disabled=${type === 'series' && !go1} onClick=${() => pickStream(it, m, go1)}>${w && !done(w) && w.pos > 30 ? 'Continuar' : 'Assistir'}${go1 ? ` T${go1.season} E${go1.episode}` : ''}<//>
        <${Btn} icon="heart" fill=${!!fav} onClick=${() => toggleFav(it)}>${fav ? 'Favorito' : 'Favoritar'}<//>${trailer && trailer.ytId && html`<${Btn} icon="out" onClick=${() => call('app:open', 'https://www.youtube.com/watch?v=' + trailer.ytId).catch(fail)}>Trailer no YouTube<//>`}</div>
      ${w && !done(w) && w.pos > 30 && html`<div class="facts" style="align-items:center"><span style="width:24px;height:24px"><${Phase} p=${w.pos / w.dur}/></span><span>${left(w)}</span></div>`}
      <dl class="dl">${(m.cast || []).length > 0 && html`<dt>Elenco</dt><dd>${m.cast.slice(0, 5).join(', ')}</dd>`}${[].concat(m.director || []).filter(Boolean).length > 0 && html`<dt>Direção</dt><dd>${[].concat(m.director).join(', ')}</dd>`}</dl></div></div>
    ${eps.length > 0 && html`<section class="row"><header><h2>Episódios</h2>${seasons.length > 1 && html`<select class="select" style="border:0;padding:0 16px;color:var(--moon)" aria-label="Temporada" value=${cur} onChange=${e => setS(+e.target.value)}>${seasons.map(s => html`<option value=${s}>${s ? `Temporada ${s}` : 'Especiais'}</option>`)}</select>`}</header>
      <div class="eps">${list.map(e => html`<button class=${'ep' + (wait(e) ? ' soon' : '')} key=${e.id} disabled=${wait(e)} onClick=${() => pickStream(it, m, ep(e))}><${Art} src=${e.thumbnail} name=${e.name || e.title}>${w && w.videoId === e.id && !done(w) && html`<span class="phase"><${Phase} p=${w.pos / w.dur}/>${left(w)}</span>`}<//><div><b>${e.episode || e.number}. ${e.name || e.title || 'Episódio'}</b><p>${e.overview || e.description || ''}</p></div><span class="when">${wait(e) ? 'Estreia ' + new Date(e.released).toLocaleDateString('pt-BR') : ''}</span></button>`)}</div></section>`}
    ${alike.data && html`<${CatalogRow} r=${alike.data.r} extra=${{ genre: alike.data.g }} title="Parecidos" hide=${[id]}/>`}</div>`;
}

// ---- escolher o link ----
export const picker = store({ on: null });
let ticket = 0;
const titleOf = w => w.type === 'series' && w.season != null ? `${w.name}, T${w.season} E${w.episode}` : w.name;
export function pickStream(it, meta, ep) { picker.set({ on: { it, meta, ep, ticket: ++ticket } }); }
export function Picker() {
  const p = use(picker, x => x.on); return p ? html`<${Streams} key=${p.ticket} p=${p}/>` : null;
}
/** Pelo que o nome do link diz: 0 toca liso, 1 pode travar, 2 pesado para computador simples. */
export const weight = x => { const t = `${x.name} ${x.description} ${x.file || ''}`; return /2160|\b4k\b|\buhd\b|\bav1\b|remux/i.test(t) || (/hevc|[xh]\.?265/i.test(t) && /10.?bit|hdr|\bdv\b/i.test(t)) ? 2 : /hevc|[xh]\.?265|10.?bit|60 ?fps|truehd|dts/i.test(t) ? 1 : 0; };
const LOAD = [['Toca liso', 'good'], ['Pode travar', 'warm'], ['Pesado', 'bad']];
const rank = x => { const t = `${x.name} ${x.description}`; return weight(x) * 10 + (/1080/.test(t) ? 0 : /720/.test(t) ? 1 : 2); };
function Streams({ p }) {
  const { it, ep } = p, [s, set] = useState({ parts: [], total: null }), box = useRef(), close = () => picker.set({ on: null });
  useEffect(() => {
    const off = on('streams', m => { if (m.ticket !== p.ticket) return; if (m.total != null) set(x => ({ ...x, total: m.total })); else set(x => ({ ...x, parts: [...x.parts, m] })); });
    call('video:streams', { type: it.type, id: ep ? ep.id : it.id, ticket: p.ticket }).catch(fail); box.current.focus(); return off;
  }, []);
  const all = s.parts.flatMap(x => (x.list || []).map(y => ({ ...y, from: x.source }))), can = all.filter(x => x.kind === 'play').sort((a, b) => rank(a) - rank(b)), out = all.filter(x => x.kind === 'web'), p2p = all.filter(x => x.kind === 'p2p').length, waiting = s.total == null ? 1 : s.total - s.parts.length;
  const w = lib.get().watch[keyOf(it)], same = w && (ep ? w.videoId === ep.id : true) && !done(w);
  const run = x => {
    close();
    const item = { ...it, videoId: ep ? ep.id : it.id, season: ep && ep.season, episode: ep && ep.episode, epName: ep && ep.name, thumb: ep && ep.thumb, last: { url: x.url, headers: x.headers, file: x.file } };
    const eps = ((p.meta && p.meta.videos) || []).filter(e => e.season > 0 && !(e.released && new Date(e.released) > new Date())).sort((a, b) => a.season - b.season || (a.episode || a.number) - (b.episode || b.number)), i = ep ? eps.findIndex(e => e.id === ep.id) : -1, n = i >= 0 && eps[i + 1];
    watch({ url: x.url, headers: x.headers, file: `${x.name} ${x.description} ${x.file || ''}`, title: titleOf(item), start: same ? w.pos : 0, item, next: n && { label: 'Próximo episódio', run: () => pickStream(it, p.meta, { id: n.id, season: n.season, episode: n.episode || n.number, name: n.name || n.title, thumb: n.thumbnail }) } });
  };
  const Src = ({ x }) => html`<button class="src" onClick=${() => x.kind === 'web' ? (close(), call('app:open', x.url.replace(/^http:/, 'https:')).then(() => toast('Abrindo no navegador'), fail)) : run(x)}><b>${x.name.replace(/\s+/g, ' ')}</b>${x.description && html`<span>${x.description.slice(0, 220)}</span>`}<div class="meta">${x.kind === 'play' && html`<span class=${'pill ' + LOAD[weight(x)][1]}>${LOAD[weight(x)][0]}</span>`}<span class="pill">${x.from}</span>${x.kind === 'web' && html`<span class="pill">Abre no navegador</span>`}</div></button>`;
  return html`<div class="scrim" onClick=${close}/><aside class="drawer" role="dialog" aria-label="Onde assistir" tabindex="-1" ref=${box}><header><h2>Onde assistir</h2><${Round} small icon="x" label="Fechar" onClick=${close}/></header><p class="note" style="margin:-6px 8px 18px">${titleOf({ ...it, ...(ep || {}), name: it.name })}</p>
    <div class="stack">${can.map(x => html`<${Src} x=${x}/>`)}${out.map(x => html`<${Src} x=${x}/>`)}
      ${waiting > 0 && html`<div class="sk" style="height:74px;border-radius:18px"/>`}
      ${!waiting && !can.length && !out.length && html`<${Empty} title="Nenhum link para este título" acts=${html`<${Btn} onClick=${() => { close(); go('settings', { tab: 'video' }); }}>Ver minhas fontes<//>`}>${s.total ? 'As suas fontes responderam, mas nenhuma tem este vídeo.' : 'Nenhuma fonte ligada entrega vídeo para este título.'}<//>`}
      ${s.parts.filter(x => x.error).map(x => html`<p class="note bad">${x.source}: ${x.error}</p>`)}${p2p > 0 && html`<p class="note">${p2p === 1 ? 'Um link é de torrent e não abre aqui.' : `${p2p} links são de torrent e não abrem aqui.`}</p>`}</div></aside>`;
}
