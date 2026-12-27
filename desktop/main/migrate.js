// Traz da versão antiga (pasta "Moonlight") as fontes, os favoritos e o que estava pela metade.
const fs = require('fs'), path = require('path');
const read = f => { try { return JSON.parse(fs.readFileSync(f, 'utf8')); } catch { return null; } };

function migrate(oldDir, store) {
  if (store.get('migrated', false)) return null;
  const r = { sources: [], favorites: 0, watching: 0 };
  const s = read(path.join(oldDir, 'sources.json')), l = read(path.join(oldDir, 'library.json')), sub = read(path.join(oldDir, 'subsonic.json'));
  const list = Array.isArray(s) ? s : (s && s.sources) || [];
  r.sources = list.map(x => x && (x.manifestUrl || x.url)).filter(u => /^https?:\/\//.test(u || ''));
  const lib = store.get('library', { fav: {}, watch: {}, listen: {} });
  const ok = i => i && i.id && i.name && !String(i.id).startsWith('demo');
  for (const i of (l && l.favorites) || []) if (ok(i)) { lib.fav[`${i.type}:${i.id}`] = { type: i.type, id: i.id, name: i.name, poster: i.poster, at: i.updatedAt || 0 }; r.favorites++; }
  for (const i of (l && l.history) || []) if (ok(i) && i.durationMs > 0) { lib.watch[`${i.type}:${i.id}`] = { type: i.type, id: i.id, name: i.name, poster: i.poster, videoId: i.videoId, season: i.season, episode: i.episode, pos: i.positionMs / 1000, dur: i.durationMs / 1000, at: i.updatedAt || 0 }; r.watching++; }
  store.set('library', lib);
  if (sub && sub.url && sub.token && sub.salt) store.set('subsonic', { url: sub.url, user: sub.user, salt: sub.salt, token: sub.token });
  store.set('migrated', true);
  return r;
}
module.exports = { migrate };
