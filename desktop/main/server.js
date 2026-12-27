// Servidor só deste computador (127.0.0.1). Entrega arquivos escolhidos pelo app e abre jogos no navegador:
// páginas em file:// quebram módulos, fetch, WebAssembly e som, por isso os jogos passam por aqui.
const http = require('http'), fs = require('fs'), path = require('path'), crypto = require('crypto');
const TYPES = { html: 'text/html; charset=utf-8', htm: 'text/html; charset=utf-8', js: 'text/javascript; charset=utf-8', mjs: 'text/javascript; charset=utf-8', css: 'text/css; charset=utf-8', json: 'application/json', wasm: 'application/wasm',
  png: 'image/png', jpg: 'image/jpeg', jpeg: 'image/jpeg', gif: 'image/gif', webp: 'image/webp', svg: 'image/svg+xml', ico: 'image/x-icon', avif: 'image/avif', woff: 'font/woff', woff2: 'font/woff2', ttf: 'font/ttf',
  mp3: 'audio/mpeg', flac: 'audio/flac', m4a: 'audio/mp4', aac: 'audio/aac', ogg: 'audio/ogg', opus: 'audio/ogg', wav: 'audio/wav', mp4: 'video/mp4', m4v: 'video/mp4', webm: 'video/webm', mkv: 'video/x-matroska', mov: 'video/quicktime', ts: 'video/mp2t', txt: 'text/plain; charset=utf-8', xml: 'application/xml' };
const typeOf = f => TYPES[path.extname(f).slice(1).toLowerCase()] || 'application/octet-stream';

function sendFile(req, res, file, headers = {}) {
  let st;
  try { st = fs.statSync(file); } catch { return end(res, 404); }
  if (!st.isFile()) return end(res, 404);
  const h = { 'Content-Type': typeOf(file), 'Accept-Ranges': 'bytes', 'X-Content-Type-Options': 'nosniff', 'Last-Modified': st.mtime.toUTCString(), ...headers };
  const m = /^bytes=(\d*)-(\d*)$/.exec(req.headers.range || '');
  let from = 0, to = st.size - 1, code = 200;
  if (m && (m[1] || m[2])) {
    if (m[1]) { from = +m[1]; if (m[2]) to = Math.min(to, +m[2]); } else from = Math.max(0, st.size - +m[2]);
    if (from > to || from >= st.size) { res.writeHead(416, { 'Content-Range': `bytes */${st.size}` }); return res.end(); }
    code = 206; h['Content-Range'] = `bytes ${from}-${to}/${st.size}`;
  }
  h['Content-Length'] = Math.max(0, to - from + 1);
  res.writeHead(code, h);
  if (req.method === 'HEAD' || !st.size) return res.end();
  const s = fs.createReadStream(file, { start: from, end: to });
  s.on('error', () => res.destroy()); res.on('close', () => s.destroy()); s.pipe(res);
}
function end(res, code, body = '', type = 'text/plain; charset=utf-8') { res.writeHead(code, { 'Content-Type': type, 'Cache-Control': 'no-store' }); res.end(body); }

/** Caminho pedido dentro de uma pasta, ou null se tentar sair dela (inclusive por atalho). */
function inside(root, rel) {
  let p; try { p = decodeURIComponent(rel); } catch { return null; }
  if (p.includes('\0')) return null;
  const base = path.resolve(root), full = path.resolve(base, '.' + path.sep + p);
  if (full !== base && !full.startsWith(base + path.sep)) return null;
  try { const real = fs.realpathSync(full), rb = fs.realpathSync(base); if (real !== rb && !real.startsWith(rb + path.sep)) return null; } catch {}
  return full;
}

function listen(handler) {
  return new Promise((ok, no) => {
    const s = http.createServer((req, res) => {
      const host = (req.headers.host || '').replace(/:\d+$/, '');   // contra sites que apontam um domínio para 127.0.0.1
      if (host !== '127.0.0.1' && host !== 'localhost') return end(res, 403);
      try { handler(req, res); } catch { end(res, 500); }
    });
    s.on('error', no); s.listen(0, '127.0.0.1', () => ok(s));
  });
}

/** Arquivos soltos (música, capa, vídeo): só o que o app registrou tem endereço. */
class Files {
  constructor() { this.key = crypto.randomBytes(16).toString('hex'); this.map = new Map(); }
  async start() { this.server = await listen((req, res) => this.handle(req, res)); this.port = this.server.address().port; }
  url(file) { const id = crypto.createHash('sha1').update(this.key + file).digest('hex'); this.map.set(id, file); return `http://127.0.0.1:${this.port}/f/${id}${path.extname(file).toLowerCase()}`; }
  path(url) { const m = /\/f\/([0-9a-f]{40})/.exec(url || ''); return m ? this.map.get(m[1]) : undefined; }
  handle(req, res) {
    const f = this.path(req.url);
    if (!f || !/^(GET|HEAD)$/.test(req.method)) return end(res, 404);
    sendFile(req, res, f, { 'Access-Control-Allow-Origin': '*', 'Cache-Control': 'max-age=3600' });
  }
  stop() { this.server && this.server.close(); }
}

module.exports = { Files, listen, sendFile, end, inside, typeOf };
