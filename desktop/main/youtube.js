// Som do YouTube Music dentro do app, como no celular. Liberado pelo dono do projeto em 27/12/2026 (ver CLAUDE.md).
// A tela só conhece um endereço local; o link de verdade é pedido na hora, vale pouco tempo e não é guardado.
const { listen, end } = require('./server');
const crypto = require('crypto');
const CLIENTS = ['VISIONOS', 'ANDROID_VR', 'IOS', 'YTMUSIC'];   // do que costuma responder melhor para o reserva
const ID = /^[\w-]{11}$/;
const PIECE = 1 << 20;   // pedidos de até 1 MB: pedido aberto o YouTube entrega devagar

/** Melhor faixa de som, sem as dublagens feitas por IA. */
function pickAudio(formats) {
  return formats.filter(f => /^audio\//.test(f.mime_type || '') && !(f.audio_track && f.audio_track.audio_is_default === false) && !f.is_drc)
    .sort((a, b) => (b.average_bitrate || b.bitrate || 0) - (a.average_bitrate || a.bitrate || 0))[0];
}
/** "bytes=5-" vira um pedaço com fim. */
function piece(range, total) {
  const m = /^bytes=(\d+)-(\d*)$/.exec(range || ''), from = m ? +m[1] : 0, last = total ? total - 1 : Infinity;
  return { from, to: Math.min(m && m[2] ? +m[2] : Infinity, last, from + PIECE - 1) };
}
function parseNext(root) {
  const out = [];
  (function walk(n) {
    if (!n || typeof n !== 'object') return;
    const p = n.playlistPanelVideoRenderer;
    if (p && p.videoId) {
      const runs = (((p.longBylineText || {}).runs) || []).map(r => r.text).join('').split(' • '), th = ((p.thumbnail || {}).thumbnails) || [], len = (((p.lengthText || {}).runs || [])[0] || {}).text || '';
      out.push({ id: 'ytmusic:' + p.videoId, title: ((p.title || {}).runs || []).map(r => r.text).join(''), artist: runs[0] || '', album: /^\d{4}$/.test(runs[1] || '') ? '' : runs[1] || '', art: (th[th.length - 1] || {}).url || '', duration: len.split(':').reduce((a, x) => a * 60 + (+x || 0), 0), web: `https://music.youtube.com/watch?v=${p.videoId}`, source: 'YouTube Music' });
      return;
    }
    for (const v of Object.values(n)) walk(v);
  })(root);
  return out;
}

class YouTube {
  /** evaluate(código, dados): roda o script do YouTube isolado, longe dos arquivos da pessoa. */
  constructor({ fetch, evaluate, log = () => {}, http }) { this.fetch = fetch; this.evaluate = evaluate; this.log = log; this.http = http; this.links = new Map(); this.key = crypto.randomBytes(12).toString('hex'); }
  async start() { if (!this.server) { this.server = await listen((q, r) => this.handle(q, r).catch(() => { if (!r.headersSent) end(r, 502); else r.destroy(); })); this.port = this.server.address().port; } }
  async url(videoId) { if (!ID.test(videoId)) throw new Error('Essa música não tem um código válido.'); await this.start(); await this.link(videoId); return `http://127.0.0.1:${this.port}/${this.key}/${videoId}`; }
  async session() {
    if (this.yt) return this.yt;
    this.yt = (async () => {
      const lib = await import('youtubei.js');
      lib.Platform.shim.eval = (data, env) => this.evaluate(data.output, env);
      lib.Log.setLevel(lib.Log.Level.NONE);
      return lib.Innertube.create({ lang: 'pt', location: 'BR', fetch: (u, o) => this.fetch(u, o), generate_session_locally: true });
    })().catch(e => { this.yt = null; throw e; });
    return this.yt;
  }
  async link(id, fresh) {
    const hit = this.links.get(id); if (hit && !fresh && Date.now() < hit.until) return hit;
    const skip = fresh && hit ? CLIENTS.indexOf(hit.client) + 1 : 0, order = [...CLIENTS.slice(skip), ...CLIENTS.slice(0, skip)];
    let why = '';
    for (const client of order) {
      try {
        const yt = await this.session(), info = await yt.getBasicInfo(id, { client }), st = info.playability_status || {};
        if (st.status && st.status !== 'OK') throw new Error(st.reason || st.status);
        const f = pickAudio((info.streaming_data || {}).adaptive_formats || []); if (!f) throw new Error('sem som para esta música');
        const url = await f.decipher(yt.session.player), total = +f.content_length || 0;
        const l = { url, client, total, type: (f.mime_type || 'audio/mp4').split(';')[0], until: Date.now() + Math.min(5 * 3600e3, ((+new URL(url).searchParams.get('expire') || 0) * 1000 - Date.now() - 300e3) || 3600e3) };
        // às vezes vem só o começo da música: confere dois bytes lá do fim
        const at = total ? Math.floor(total * .9) : 1500000, r = await this.ask(l, at, at + 1); if (r.body) r.body.cancel().catch(() => {});
        if (r.status === 403) throw new Error('link recusado');
        this.links.set(id, l); if (this.links.size > 200) this.links.delete(this.links.keys().next().value);
        this.log(`youtube: ${id} por ${client}`);
        return l;
      } catch (e) { why = e.message; this.log(`youtube: ${id} ${client}: ${e.message}`); }
    }
    this.yt = null;   // sessão nova na próxima tentativa
    throw new Error(/bot|sign in|login/i.test(why) ? 'O YouTube pediu confirmação e não liberou esta música agora.' : `O YouTube não liberou esta música: ${why}.`);
  }
  ask(l, from, to) { return this.fetch(l.url, { headers: { Range: `bytes=${from}-${to === Infinity ? '' : to}`, Accept: '*/*' } }); }
  async handle(req, res) {
    const m = new RegExp(`^/${this.key}/([\\w-]{11})$`).exec(req.url); if (!m || !/^(GET|HEAD)$/.test(req.method)) return end(res, 404);
    let l = await this.link(m[1]); const p = piece(req.headers.range, l.total);
    if (l.total && p.from >= l.total) { res.writeHead(416, { 'Content-Range': `bytes */${l.total}` }); return res.end(); }
    let r = await this.ask(l, p.from, p.to);
    if (r.status === 403 || r.status === 410) { l = await this.link(m[1], true); r = await this.ask(l, p.from, p.to); }
    if (r.status !== 206 && r.status !== 200) return end(res, 502);
    const total = l.total || +(/\/(\d+)$/.exec(r.headers.get('content-range') || '') || [])[1] || 0, len = +r.headers.get('content-length') || 0;
    res.writeHead(206, { 'Content-Type': l.type, 'Accept-Ranges': 'bytes', 'Access-Control-Allow-Origin': '*', 'Cache-Control': 'no-store', 'Content-Range': `bytes ${p.from}-${p.from + (len || p.to - p.from + 1) - 1}/${total || '*'}`, ...(len && { 'Content-Length': len }) });
    if (req.method === 'HEAD') return res.end();
    const reader = r.body.getReader(); let open = true; res.on('close', () => { open = false; reader.cancel().catch(() => {}); });
    while (open) { const { done, value } = await reader.read(); if (done) break; if (!res.write(value)) await new Promise(ok => { res.once('drain', ok); res.once('close', ok); }); }
    res.end();
  }
  /** Músicas parecidas, para a fila não acabar. */
  async similar(id) {
    const r = await this.http.json('https://music.youtube.com/youtubei/v1/next?prettyPrint=false', { method: 'POST', headers: { 'Content-Type': 'application/json', Origin: 'https://music.youtube.com' },
      body: JSON.stringify({ context: { client: { clientName: 'WEB_REMIX', clientVersion: '1.20260707.12.00', hl: 'pt', gl: 'BR' } }, videoId: id, playlistId: 'RDAMVM' + id, isAudioOnly: true }) });
    return parseNext(r).filter(t => t.id !== 'ytmusic:' + id);
  }
  stop() { this.server && this.server.close(); }
}
module.exports = { YouTube, pickAudio, piece, parseNext };
