// Músicas e vídeos que já estão no computador.
const fs = require('fs'), fsp = fs.promises, path = require('path'), crypto = require('crypto');
const AUDIO = new Set(['.mp3', '.flac', '.m4a', '.aac', '.ogg', '.opus', '.wav', '.wma']);
const VIDEO = new Set(['.mp4', '.mkv', '.webm', '.avi', '.mov', '.m4v', '.ts', '.wmv', '.mpg', '.mpeg']);
const hash = s => crypto.createHash('sha1').update(s).digest('hex').slice(0, 20);

async function* walk(dir, exts, depth = 6) {
  let ents;
  try { ents = await fsp.readdir(dir, { withFileTypes: true }); } catch { return; }
  ents.sort((a, b) => a.name.localeCompare(b.name, 'pt', { numeric: true }));
  for (const e of ents) {
    if (e.name.startsWith('.') || e.name === 'node_modules') continue;
    const f = path.join(dir, e.name);
    if (e.isDirectory()) { if (depth > 0) yield* walk(f, exts, depth - 1); }
    else if (exts.has(path.extname(e.name).toLowerCase())) yield f;
  }
}
/** "Artista - Música (Lyrics).mp3" */
function fromName(file) {
  const n = path.basename(file, path.extname(file)).replace(/[_]+/g, ' ').replace(/\s*[([](official|lyrics?|clipe|áudio|audio|video|vídeo|hd|4k)[^)\]]*[)\]]/gi, '').replace(/^\d{1,3}[ .-]+(?=\D)/, '').trim();
  const i = n.indexOf(' - ');
  return i > 0 ? { artist: n.slice(0, i).trim(), title: n.slice(i + 3).trim() } : { artist: '', title: n };
}

class Local {
  constructor(store, files, coverDir) { this.store = store; this.files = files; this.coverDir = coverDir; fs.mkdirSync(coverDir, { recursive: true }); }
  async music(folders, onProgress = () => {}) {
    const old = this.store.get('localMusic', {}), next = {};
    let mm = null, n = 0;
    for (const dir of folders) for await (const f of walk(dir, AUDIO)) {
      let st; try { st = await fsp.stat(f); } catch { continue; }
      const was = old[f];
      if (was && was.mtime === st.mtimeMs) { next[f] = was; continue; }
      mm = mm || await import('music-metadata');
      const guess = fromName(f), t = { id: 'local:' + hash(f), path: f, mtime: st.mtimeMs, title: guess.title, artist: guess.artist, album: '', duration: 0, folder: path.basename(path.dirname(f)), added: st.birthtimeMs || st.mtimeMs };
      try {
        const m = await mm.parseFile(f, { duration: false });
        const c = m.common;
        Object.assign(t, { title: c.title || t.title, artist: c.artist || t.artist, album: c.album || '', track: (c.track || {}).no || 0, duration: Math.round(m.format.duration || 0) });
        const pic = (c.picture || [])[0];
        if (pic) { const name = hash(pic.data.toString('latin1')) + (/png/.test(pic.format) ? '.png' : '.jpg'), to = path.join(this.coverDir, name); if (!fs.existsSync(to)) await fsp.writeFile(to, pic.data); t.cover = name; }
      } catch {}
      if (!t.cover) for (const c of ['cover.jpg', 'folder.jpg', 'cover.png', 'Folder.jpg', 'Cover.jpg']) { const x = path.join(path.dirname(f), c); if (fs.existsSync(x)) { t.coverFile = x; break; } }
      next[f] = t;
      if (++n % 25 === 0) { onProgress(n); await new Promise(r => setImmediate(r)); }
    }
    this.store.set('localMusic', next);
    return this.tracks();
  }
  tracks() {
    return Object.values(this.store.get('localMusic', {})).map(t => ({ id: t.id, title: t.title, artist: t.artist || 'Artista desconhecido', album: t.album, track: t.track, duration: t.duration, folder: t.folder, added: t.added,
      url: this.files.url(t.path), art: t.cover ? this.files.url(path.join(this.coverDir, t.cover)) : t.coverFile ? this.files.url(t.coverFile) : '', source: 'No seu PC' }));
  }
  async videos(folders) {
    const out = [];
    for (const dir of folders) for await (const f of walk(dir, VIDEO, 3)) {
      let st; try { st = await fsp.stat(f); } catch { continue; }
      if (st.size < 200e3) continue;
      out.push({ id: 'file:' + hash(f), type: 'video', name: path.basename(f, path.extname(f)), file: f, url: this.files.url(f), size: st.size, folder: path.basename(path.dirname(f)), at: st.mtimeMs });
      if (out.length >= 2000) return out;
    }
    return out;
  }
}
module.exports = { Local, walk, fromName, AUDIO, VIDEO, hash };
