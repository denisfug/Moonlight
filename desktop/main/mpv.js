// Player completo (mpv) para o que o player da janela não abre: som AC3/DTS, HEVC, AVI...
const net = require('net'), path = require('path'), fs = require('fs'), os = require('os');
const { spawn } = require('child_process');
const W = process.platform === 'win32';

function findMpv(resources) {
  const own = path.join(resources, 'player', W ? 'mpv.exe' : 'mpv');
  if (fs.existsSync(own)) return own;
  for (const d of (process.env.PATH || '').split(path.delimiter)) { const f = path.join(d, W ? 'mpv.exe' : 'mpv'); if (d && fs.existsSync(f)) return f; }
  return null;
}
/** Toca numa janela própria e devolve onde parou. onTick(pos, dur) a cada segundo. */
function playMpv(exe, { url, title, start = 0, headers = {}, volume = 100, extra = [] }, onTick) {
  return new Promise((ok, no) => {
    const pipe = W ? `\\\\.\\pipe\\moonlight-${process.pid}-${Date.now()}` : path.join(os.tmpdir(), `moonlight-${process.pid}-${Date.now()}.sock`);
    const args = ['--no-config', '--force-window=immediate', '--fullscreen', '--keep-open=no', `--title=${title.replace(/\$/g, '$$$$')}`, `--input-ipc-server=${pipe}`, '--hwdec=auto-safe', '--ytdl=no', '--osd-bar=yes', '--osd-color=#F6EAD0', '--alang=pt-BR,pt,por', '--slang=pt-BR,pt,por', '--sub-auto=fuzzy', `--volume=${volume}`, ...extra];
    if (start > 5) args.push(`--start=${start}`);
    for (const [k, v] of Object.entries(headers || {})) args.push(`--http-header-fields-append=${k}: ${v}`);
    const p = spawn(exe, [...args, '--', url], { stdio: 'ignore' });
    let pos = start, dur = 0, sock, tries = 0, closed = false, opened = false;
    const connect = () => {
      if (closed) return;
      sock = net.connect(pipe);
      sock.on('connect', () => { opened = true; sock.write('{"command":["observe_property",1,"time-pos"]}\n{"command":["observe_property",2,"duration"]}\n'); });
      let buf = '', last = 0;
      sock.on('data', d => {
        buf += d; let i;
        while ((i = buf.indexOf('\n')) >= 0) {
          try { const m = JSON.parse(buf.slice(0, i)); if (m.event === 'property-change' && typeof m.data === 'number') { if (m.id === 1) pos = m.data; else dur = m.data; if (Date.now() - last > 1000) { last = Date.now(); onTick(pos, dur); } } } catch {}
          buf = buf.slice(i + 1);
        }
      });
      sock.on('error', () => { if (!opened && ++tries < 60) setTimeout(connect, 150); });
    };
    setTimeout(connect, 200);
    p.on('error', () => no(new Error('O player completo não abriu.')));
    p.on('exit', code => { closed = true; sock && sock.destroy(); if (code === 2 || (code && !pos)) no(new Error('Esse link não abriu. Ele pode ter expirado; tente outro.')); else ok({ pos, dur }); });
  });
}
module.exports = { findMpv, playMpv };
