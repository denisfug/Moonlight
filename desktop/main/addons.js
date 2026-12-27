// Fontes de filmes e séries (protocolo dos addons do Stremio).
const free = require('./freecinema');
const CINEMETA = 'https://v3-cinemeta.strem.io/manifest.json';
const HOUR = 3600e3;

/** Loja: só fontes gratuitas e legais. */
const STORE = [
  { name: 'Cinema livre', url: free.MANIFEST, about: 'Clássicos, terror, comédia, noir e cinema mudo do Internet Archive.', gives: 'Toca aqui' },
  { name: 'Cinemeta', url: CINEMETA, about: 'Quase todos os filmes e séries, com sinopse, elenco e episódios.', gives: 'Catálogo' },
  { name: 'WatchHub', url: 'https://watchhub.strem.io/manifest.json', about: 'Mostra em qual serviço o título está e abre o site dele.', gives: 'Abre fora' },
];

const base = url => url.replace(/\/manifest\.json(\?.*)?$/, '');
const enc = v => encodeURIComponent(v);
function has(manifest, resource, type, id) {
  return (manifest.resources || []).some(r => {
    if (typeof r === 'string') {
      if (r !== resource || !(manifest.types || []).includes(type)) return false;
      const p = manifest.idPrefixes;
      return id == null || !p || !p.length || p.some(x => id.startsWith(x));
    }
    if (r.name !== resource) return false;
    if (r.types && !r.types.includes(type)) return false;
    const p = r.idPrefixes || manifest.idPrefixes;
    return id == null || !p || !p.length || p.some(x => id.startsWith(x));
  });
}

/** O que dá para fazer com um link: tocar, abrir fora ou nada. */
function classify(s) {
  if (s.infoHash) return { kind: 'p2p' };
  if (s.ytId) return { kind: 'web', url: 'https://www.youtube.com/watch?v=' + s.ytId };
  if (s.externalUrl) return /^https?:/.test(s.externalUrl) ? { kind: 'web', url: s.externalUrl } : { kind: 'none' };
  if (s.url && /^https?:/.test(s.url)) return { kind: 'play', url: s.url };
  if (s.url && /^magnet:/.test(s.url)) return { kind: 'p2p' };
  return { kind: 'none' };
}

class Addons {
  constructor(store, http) { this.store = store; this.http = http; }
  ask(url, opt = {}) {
    if (new URL(url).host === free.HOST) return free.answer(url, u => this.http.json(u, { ttl: HOUR, timeout: 20000 }));
    return this.http.json(url, { timeout: 20000, ...opt });
  }
  list() { return this.store.get('sources', []); }
  save(l) { this.store.set('sources', l); }
  async add(input) {
    let url = String(input).trim().replace(/^stremio:\/\//i, 'https://');
    if (!/^https?:\/\//i.test(url)) url = 'https://' + url;
    let u;
    try { u = new URL(url); } catch { throw new Error('Esse link não está completo.'); }
    if (u.username) throw new Error('Links com usuário e senha não são aceitos.');
    if (!/manifest\.json$/.test(u.pathname)) u.pathname = u.pathname.replace(/\/+$/, '').replace(/\/configure$/, '') + '/manifest.json';
    url = u.toString();
    if (this.list().some(s => s.url === url)) throw new Error('Essa fonte já está na lista.');
    let m;
    try { m = await this.ask(url); } catch (e) { throw new Error(`Não consegui abrir essa fonte: ${e.message}.`); }
    if (!m || !m.id || !m.name || !Array.isArray(m.resources)) throw new Error('Esse link não é de uma fonte compatível.');
    this.save([...this.list(), { url, enabled: true, manifest: m }]);
    return m.name;
  }
  remove(url) { this.save(this.list().filter(s => s.url !== url)); }
  toggle(url) { this.save(this.list().map(s => s.url === url ? { ...s, enabled: !s.enabled } : s)); }
  active() { return this.list().filter(s => s.enabled); }
  /** Fileiras de um tipo: cada catálogo que abre sem pedir nada. */
  rows(type) {
    const out = [];
    for (const s of this.active()) for (const c of s.manifest.catalogs || []) {
      if (c.type !== type) continue;
      const extra = c.extra || (c.extraRequired || []).map(name => ({ name, isRequired: true }));
      const need = extra.filter(e => e.isRequired);
      const genre = extra.find(e => e.name === 'genre');
      if (need.some(e => e.name !== 'genre') || /last-videos|calendar/.test(c.id)) continue;
      // catálogo que só abre com um filtro (os lançamentos vêm por ano): usa o primeiro, que é o mais novo
      const fixed = need.length ? (genre && genre.options || [])[0] : undefined;
      if (need.length && !fixed) continue;
      out.push({ source: s.url, sourceName: s.manifest.name, type, id: c.id, name: c.name || c.id, genres: fixed ? [] : (genre && genre.options) || [], ...(fixed && { genre: fixed }), pages: extra.some(e => e.name === 'skip') });
    }
    return out;
  }
  async catalog({ source, type, id, genre, skip, search }) {
    const extra = [search && `search=${enc(search)}`, genre && `genre=${enc(genre)}`, skip && `skip=${skip}`].filter(Boolean).join('&');
    const r = await this.ask(`${base(source)}/catalog/${type}/${enc(id)}${extra ? '/' + extra : ''}.json`, { ttl: HOUR });
    const seen = new Set();
    return (r.metas || []).filter(m => m && m.id && m.name && !seen.has(m.id) && seen.add(m.id)).map(m => ({ id: m.id, type: m.type || type, name: m.name, poster: m.poster, background: m.background, logo: m.logo,
      year: String(m.releaseInfo || m.year || ''), rating: m.imdbRating, genres: m.genres || m.genre || [], description: m.description }));
  }
  async search(q, type) {
    const jobs = [];
    for (const s of this.active()) for (const c of s.manifest.catalogs || []) {
      if (c.type !== type) continue;
      const extra = c.extra || (c.extraSupported || []).map(name => ({ name }));
      if (extra.some(e => e.name === 'search')) jobs.push(this.catalog({ source: s.url, type, id: c.id, search: q }).catch(() => []));
    }
    const seen = new Set();
    return (await Promise.all(jobs)).flat().filter(m => !seen.has(m.id) && seen.add(m.id));
  }
  async meta(type, id) {
    let last = 'nenhuma fonte ativa tem os detalhes deste título';
    for (const s of this.active()) {
      if (!has(s.manifest, 'meta', type, id)) continue;
      try { const r = await this.ask(`${base(s.url)}/meta/${type}/${enc(id)}.json`, { ttl: HOUR }); if (r.meta && r.meta.name) return r.meta; }
      catch (e) { last = e.message; }
    }
    throw new Error(last);
  }
  /** Pergunta a todas ao mesmo tempo e avisa conforme cada uma responde. */
  async streams(type, videoId, onPart) {
    const ask = this.active().filter(s => has(s.manifest, 'stream', type, videoId));
    onPart({ total: ask.length });
    await Promise.all(ask.map(async s => {
      try {
        const r = await this.ask(`${base(s.url)}/stream/${type}/${enc(videoId)}.json`, { timeout: 40000 });
        const list = (r.streams || []).map(x => ({ ...classify(x), name: x.name || s.manifest.name, description: x.description || x.title || '', headers: ((x.behaviorHints || {}).proxyHeaders || {}).request, file: (x.behaviorHints || {}).filename }));
        onPart({ source: s.manifest.name, list });
      } catch (e) { onPart({ source: s.manifest.name, error: e.message }); }
    }));
  }
}
module.exports = { Addons, STORE, CINEMETA, has, classify };
