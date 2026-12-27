// Fontes de música online. Só APIs abertas; YouTube Music aparece como resultado e abre no site oficial.
const crypto = require('crypto');
const enc = encodeURIComponent;
const APP = 'app_name=Moonlight';
const secs = t => typeof t === 'number' ? t : String(t || '').includes(':') ? String(t).split(':').reduce((a, p) => a * 60 + (parseFloat(p) || 0), 0) : parseFloat(t) || 0;
const first = v => Array.isArray(v) ? String(v[0] ?? '') : v == null ? '' : String(v);

const SOURCES = [
  { id: 'audius', name: 'Audius', about: 'Artistas independentes que publicam direto na rede deles.' },
  { id: 'archive', name: 'Internet Archive', about: 'Álbuns de selos que liberam a música de graça.' },
  { id: 'jamendo', name: 'Jamendo', about: 'Música livre, faixas completas.' },
  { id: 'openverse', name: 'Openverse', about: 'Áudios com licença Creative Commons.' },
  { id: 'radio', name: 'Rádios ao vivo', about: 'Milhares de rádios do Brasil e do mundo.' },
  { id: 'deezer', name: 'Deezer', about: 'Prévias de 30 segundos, com capa.' },
  { id: 'ytmusic', name: 'YouTube Music', about: 'Mostra na busca e abre no site oficial.' },
];

const parseAudius = r => (r.data || []).filter(t => t.is_streamable !== false && !t.is_delete).map(t => ({
  id: 'audius:' + t.id, title: t.title, artist: (t.user || {}).name || '', art: (t.artwork || {})['480x480'] || '', artBig: (t.artwork || {})['1000x1000'] || '', genre: t.genre || '',
  duration: t.duration || 0, url: `https://api.audius.co/v1/tracks/${t.id}/stream?${APP}`, source: 'Audius' }));

const parseRadio = list => { const seen = new Set(); return list.filter(s => /^https:/.test(s.url_resolved || '') && !seen.has(s.url_resolved) && seen.add(s.url_resolved)).map(s => ({
  id: 'radio:' + s.stationuuid, title: String(s.name).trim(), artist: s.country ? `Ao vivo, ${s.country}` : 'Ao vivo', art: /^https:/.test(s.favicon || '') ? s.favicon : '', duration: 0, live: true, hls: !!s.hls, url: s.url_resolved, source: 'Rádio' })); };

function parseArchiveItem(id, root) {
  const meta = root.metadata || {}, seen = new Set();
  return (root.files || []).filter(f => f.format === 'VBR MP3' || /Kbps MP3$/.test(f.format || '')).filter(f => { const k = f.title || f.name; return !seen.has(k) && seen.add(k); }).map(f => ({
    id: `archive:${id}/${f.name}`, title: first(f.title) || f.name.split('/').pop().replace(/\.mp3$/i, ''), artist: first(f.artist) || first(f.creator) || first(meta.creator), album: first(meta.title),
    art: `https://archive.org/services/img/${id}`, duration: secs(f.length), url: `https://archive.org/download/${id}/` + f.name.split('/').map(enc).join('/'), source: 'Internet Archive' }));
}

function parseYtMusic(root) {
  const out = [];
  (function walk(n) {
    if (!n || typeof n !== 'object') return;
    const it = n.musicResponsiveListItemRenderer;
    if (it) {
      const id = (it.playlistItemData || {}).videoId;
      const cols = (it.flexColumns || []).map(c => (((c.musicResponsiveListItemFlexColumnRenderer || {}).text || {}).runs || []).map(r => r.text));
      const thumbs = ((((it.thumbnail || {}).musicThumbnailRenderer || {}).thumbnail || {}).thumbnails) || [];
      if (id && cols[0] && cols[0].length) {
        const info = (cols[1] || []).join('').split(' • ');
        out.push({ id: 'ytmusic:' + id, title: cols[0].join(''), artist: info[0] || '', album: info[1] || '', duration: secs(info.find(x => /^\d+(:\d\d)+$/.test(x))), art: (thumbs[thumbs.length - 1] || {}).url || '', web: `https://music.youtube.com/watch?v=${id}`, source: 'YouTube Music' });
      }
      return;
    }
    for (const v of Object.values(n)) walk(v);
  })(root);
  return out;
}

class Music {
  constructor(store, http) { this.store = store; this.http = http; }
  enabled() { return this.store.get('musicSources', SOURCES.map(s => s.id)); }
  list() { const on = this.enabled(); return SOURCES.map(s => ({ ...s, enabled: on.includes(s.id) })); }
  toggle(id) { const on = this.enabled(); this.store.set('musicSources', on.includes(id) ? on.filter(x => x !== id) : [...on, id]); }
  server() { return this.store.get('subsonic', null); }

  auth(s) { return `u=${enc(s.user)}&t=${s.token}&s=${s.salt}&v=1.16.1&c=Moonlight&f=json`; }
  async setServer(s) {
    if (!s) { this.store.set('subsonic', null); return; }
    const url = (/^https?:\/\//.test(s.url) ? s.url : 'https://' + s.url).trim().replace(/\/+$/, '');
    const salt = crypto.randomBytes(8).toString('hex');   // a senha não é guardada, só a prova dela
    const cfg = { url, user: String(s.user).trim(), salt, token: crypto.createHash('md5').update(s.pass + salt).digest('hex') };
    const r = (await this.http.json(`${url}/rest/ping.view?${this.auth(cfg)}`))['subsonic-response'];
    if (!r) throw new Error('Esse endereço não é de um servidor Navidrome.');
    if (r.status !== 'ok') throw new Error('O servidor recusou: ' + ((r.error || {}).message || 'usuário ou senha'));
    this.store.set('subsonic', cfg);
  }
  async subsonic(path) {
    const s = this.server(), r = (await this.http.json(`${s.url}/rest/${path}${path.includes('?') ? '&' : '?'}${this.auth(s)}`))['subsonic-response'] || {};
    const songs = ((r.searchResult3 || r.randomSongs || {}).song) || [];
    return songs.map(t => ({ id: 'subsonic:' + t.id, title: t.title, artist: t.artist || '', album: t.album || '', duration: t.duration || 0, url: `${s.url}/rest/stream.view?id=${enc(t.id)}&${this.auth(s)}`,
      art: t.coverArt ? `${s.url}/rest/getCoverArt.view?id=${enc(t.coverArt)}&size=480&${this.auth(s)}` : '', source: 'Seu servidor' }));
  }

  async radio(path) {
    for (const h of ['de1', 'de2', 'at1', 'fi1']) { try { return parseRadio(await this.http.json(`https://${h}.api.radio-browser.info${path}`, { ttl: 3600e3, timeout: 8000 })); } catch {} }
    throw new Error('as rádios não responderam');
  }
  trending(genre) { return this.http.json(`https://api.audius.co/v1/tracks/trending?time=${genre ? 'month' : 'week'}${genre ? '&genre=' + enc(genre) : ''}&limit=40&${APP}`, { ttl: 1800e3 }).then(parseAudius); }
  radios(country = 'BR') { return this.radio(`/json/stations/search?countrycode=${country}&limit=24&hidebroken=true&is_https=true&order=clickcount&reverse=true`); }

  one(id, q) {
    const e = enc(q);
    switch (id) {
      case 'audius': return this.http.json(`https://api.audius.co/v1/tracks/search?query=${e}&limit=20&${APP}`, { ttl: 600e3 }).then(parseAudius);
      case 'radio': return this.radio(`/json/stations/search?name=${e}&limit=12&hidebroken=true&is_https=true&order=clickcount&reverse=true`);
      case 'jamendo': return this.http.json(`https://api.jamendo.com/v3.0/tracks/?client_id=${this.store.get('settings', {}).jamendoId || 'b6747d04'}&format=json&limit=15&audioformat=mp32&search=${e}`, { ttl: 600e3 })
        .then(r => (r.results || []).filter(t => t.audio).map(t => ({ id: 'jamendo:' + t.id, title: t.name, artist: t.artist_name, album: t.album_name, art: t.image || t.album_image || '', duration: +t.duration || 0, url: t.audio, source: 'Jamendo' })));
      case 'openverse': return this.http.json(`https://api.openverse.org/v1/audio/?q=${e}&page_size=12&category=music`, { ttl: 600e3 })
        .then(r => (r.results || []).filter(t => t.url).map(t => ({ id: 'openverse:' + t.id, title: t.title, artist: t.creator || '', art: t.thumbnail || '', duration: Math.round((t.duration || 0) / 1000), url: t.url, source: 'Openverse' })));
      case 'deezer': return this.http.json(`https://api.deezer.com/search?q=${e}&limit=15`, { ttl: 600e3 })
        .then(r => (r.data || []).filter(t => t.preview).map(t => ({ id: 'deezer:' + t.id, title: t.title, artist: (t.artist || {}).name || '', album: (t.album || {}).title || '', art: (t.album || {}).cover_big || '', duration: 30, preview: true, url: t.preview, source: 'Deezer, prévia' })));
      case 'archive': return (async () => {
        const words = enc(`(${q.replace(/[^\p{L}\p{N} ]/gu, ' ').trim()}) AND mediatype:audio AND collection:netlabels`);
        const r = await this.http.json(`https://archive.org/advancedsearch.php?q=${words}&fl%5B%5D=identifier&sort%5B%5D=downloads+desc&rows=5&output=json`, { ttl: 600e3 });
        const all = await Promise.all(((r.response || {}).docs || []).map(d => this.http.json(`https://archive.org/metadata/${d.identifier}`, { ttl: 600e3 }).then(x => parseArchiveItem(d.identifier, x).slice(0, 4)).catch(() => [])));
        return all.flat();
      })();
      case 'ytmusic': return this.http.json('https://music.youtube.com/youtubei/v1/search?prettyPrint=false', { method: 'POST', headers: { 'Content-Type': 'application/json', Origin: 'https://music.youtube.com', Referer: 'https://music.youtube.com/' },
        body: JSON.stringify({ context: { client: { clientName: 'WEB_REMIX', clientVersion: '1.20260707.12.00', hl: 'pt', gl: 'BR' } }, query: q, params: 'EgWKAQIIAWoKEAkQBRAKEAMQBA==' }) }).then(r => parseYtMusic(r).slice(0, 15));
    }
    return Promise.resolve([]);
  }
  /** Cada fonte aparece assim que responde. */
  async search(q, onPart) {
    const ids = this.enabled(), jobs = ids.map(id => [SOURCES.find(s => s.id === id), () => this.one(id, q)]).filter(j => j[0]);
    if (this.server()) jobs.unshift([{ id: 'subsonic', name: 'Seu servidor' }, () => this.subsonic(`search3.view?query=${enc(q)}&songCount=20&artistCount=0&albumCount=0`)]);
    await Promise.all(jobs.map(async ([s, run]) => {
      try { const list = await run(); if (list.length) onPart({ id: s.id, name: s.name, list }); } catch (e) { onPart({ id: s.id, name: s.name, error: e.message, list: [] }); }
    }));
  }
}
module.exports = { Music, SOURCES, parseAudius, parseRadio, parseArchiveItem, parseYtMusic, secs };
