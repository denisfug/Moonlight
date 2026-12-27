// "Cinema livre": acervo do Internet Archive falando o protocolo dos addons, sem servidor.
const HOST = 'cinema-livre.moonlight.invalid';
const MANIFEST = `https://${HOST}/manifest.json`;
const shelves = [
  ['classicos', 'Clássicos para ver agora', 'collection:feature_films'],
  ['portugues', 'Em português', 'collection:feature_films AND (language:por OR language:Portuguese)'],
  ['terror', 'Terror e ficção científica', 'collection:SciFi_Horror'],
  ['comedia', 'Comédias antigas', 'collection:Comedy_Films'],
  ['noir', 'Filmes noir', 'collection:Film_Noir'],
  ['mudo', 'Cinema mudo', 'collection:silent_films'],
];
const ALL = '(collection:feature_films OR collection:SciFi_Horror OR collection:Comedy_Films OR collection:Film_Noir OR collection:silent_films)';
const GOOD = 'mediatype:movies AND (format:"h.264" OR format:"512Kb MPEG4" OR format:"MPEG4") AND NOT title:(sex OR nude OR naked OR striptease)';
const text = v => Array.isArray(v) ? v.join('\n') : v == null ? '' : String(v);
const poster = id => `https://archive.org/services/img/${id}`;

const manifest = () => ({
  id: 'moonlight.cinemalivre', version: '1.0.0', name: 'Cinema livre', description: 'Filmes do acervo do Internet Archive, de graça.',
  types: ['movie'], idPrefixes: ['ia:'],
  resources: ['catalog', 'meta', { name: 'stream', types: ['movie'], idPrefixes: ['ia:', 'tt'] }],
  catalogs: [...shelves.map(([id, name]) => ({ type: 'movie', id, name })), { type: 'movie', id: 'busca', name: 'Cinema livre', extra: [{ name: 'search', isRequired: true }] }],
});

function sameFilm(name, year, title, titleYear) {
  const plain = t => t.toLowerCase().normalize('NFD').replace(/\([^)]*\)|\[[^\]]*\]/g, ' ').replace(new RegExp(`\\b${year}\\b`), ' ').replace(/[^a-z0-9]+/g, ' ').trim().replace(/^the /, '');
  return plain(name) === plain(title) && (titleYear.slice(0, 4) === year || title.includes(year));
}

function streams(id, root) {
  const item = id.replace(/^ia:/, ''), seen = new Set();
  return { streams: (root.files || []).filter(f => text(f.name).toLowerCase().endsWith('.mp4'))
    .sort((a, b) => (a.source === 'original') - (b.source === 'original') || (parseInt(b.height) || 0) - (parseInt(a.height) || 0))
    .filter(f => { const k = f.height + '/' + f.format; if (seen.has(k)) return false; seen.add(k); return true; }).slice(0, 4)
    .map(f => ({ name: 'Cinema livre' + (f.height ? ` ${f.height}p` : ''), description: [text(f.format), f.size > 1e6 ? Math.round(f.size / 1e6) + ' MB' : ''].filter(Boolean).join(', '),
      url: `https://archive.org/download/${item}/` + f.name.split('/').map(encodeURIComponent).join('/') })) };
}

function meta(id, root) {
  const m = root.metadata || {};
  return { meta: { id, type: 'movie', name: text(m.title), poster: poster(id.replace(/^ia:/, '')), releaseInfo: text(m.year) || text(m.date).slice(0, 4),
    description: text(m.description).replace(/<br ?\/?>|<\/p>|<\/div>/g, '\n').replace(/<[^>]+>/g, '').replace(/&amp;/g, '&').replace(/&quot;/g, '"').replace(/\n{3,}/g, '\n\n').trim(),
    director: [text(m.director) || text(m.creator)].filter(Boolean) } };
}

const search = (where, rows) => 'https://archive.org/advancedsearch.php?q=' + encodeURIComponent(`${where} AND ${GOOD}`) +
  ['identifier', 'title', 'year'].map(f => '&fl%5B%5D=' + f).join('') + `&sort%5B%5D=downloads+desc&rows=${rows}&output=json`;

/** Responde os mesmos caminhos de um addon. ask(url) busca JSON de verdade no archive.org / Cinemeta. */
async function answer(url, ask) {
  const p = new URL(url).pathname.split('/').filter(Boolean).map(x => decodeURIComponent(x).replace(/\.json$/, ''));
  if (p[0] === 'manifest') return manifest();
  if (p[0] === 'catalog') {
    const q = (/search=([^&]*)/.exec(p[3] || '') || [])[1];
    const clean = q ? q.replace(/[^\p{L}\p{N} ]/gu, ' ').trim() : '';
    const where = clean ? `title:(${clean}) AND ${ALL}` : (shelves.find(s => s[0] === p[2]) || [0, 0, ALL])[2];
    const r = await ask(search(where, 50));
    return { metas: ((r.response || {}).docs || []).map(d => ({ id: 'ia:' + text(d.identifier), type: 'movie', name: text(d.title), poster: poster(text(d.identifier)), releaseInfo: text(d.year) })) };
  }
  if (p[0] === 'meta') return meta(p[2], await ask(`https://archive.org/metadata/${p[2].replace(/^ia:/, '')}`));
  let id = p[2];
  if (!id.startsWith('ia:')) {   // o mesmo filme no acervo: título e ano iguais
    const m = (await ask(`https://v3-cinemeta.strem.io/meta/movie/${id}.json`)).meta || {};
    const year = text(m.releaseInfo || m.year).slice(0, 4), words = text(m.name).replace(/[^\p{L}\p{N} ]/gu, ' ').trim();
    if (!words || year.length !== 4) return { streams: [] };
    const r = await ask(search(`title:(${words}) AND ${ALL}`, 20));
    const hit = ((r.response || {}).docs || []).find(d => sameFilm(m.name, year, text(d.title), text(d.year)));
    if (!hit) return { streams: [] };
    id = 'ia:' + text(hit.identifier);
  }
  return streams(id, await ask(`https://archive.org/metadata/${id.replace(/^ia:/, '')}`));
}
module.exports = { HOST, MANIFEST, answer, sameFilm, streams, meta, manifest };
