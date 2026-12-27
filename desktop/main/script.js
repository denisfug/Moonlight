// Roteiro automático usado para conferir as telas: --roteiro=arquivo.json  [[ms, ação, valor], ...]
const fs = require('fs'), path = require('path');
async function run(win, file, { games }) {
  const steps = JSON.parse(fs.readFileSync(file, 'utf8')), out = path.dirname(file), wc = win.webContents, wait = ms => new Promise(r => setTimeout(r, ms));
  let filming = null; const log = []; wc.on('console-message', e => { if (e.level === 'error') log.push('console: ' + e.message); });
  await wait(1500);
  for (const [ms, act, v] of steps) {
    await wait(ms);
    try {
      if (act === 'foto') fs.writeFileSync(path.join(out, v + '.png'), (await wc.capturePage()).toPNG());
      else if (act === 'js') log.push(`${v.slice(0, 60)} => ${JSON.stringify(await wc.executeJavaScript(v))}`);
      else if (act === 'texto') { const ok = await wc.executeJavaScript(`(()=>{const e=[...document.querySelectorAll('button,a,[data-f]')].filter(x=>x.offsetParent&&(x.getAttribute('aria-label')||x.textContent).trim().includes(${JSON.stringify(v)}));if(!e.length)return false;e[0].click();return true})()`); if (!ok) log.push('NÃO ACHEI: ' + v); }
      else if (act === 'tecla') { wc.sendInputEvent({ type: 'keyDown', keyCode: v }); if (v.length === 1 || v === 'Enter') wc.sendInputEvent({ type: 'char', keyCode: v }); wc.sendInputEvent({ type: 'keyUp', keyCode: v }); }
      else if (act === 'mouse') { wc.sendInputEvent({ type: 'mouseMove', x: v[0], y: v[1] }); if (v[2]) { wc.sendInputEvent({ type: 'mouseDown', x: v[0], y: v[1], button: 'left', clickCount: 1 }); wc.sendInputEvent({ type: 'mouseUp', x: v[0], y: v[1], button: 'left', clickCount: 1 }); } }
      else if (act === 'filme') { filming = v; let n = 0; if (v) (async () => { while (filming === v && !win.isDestroyed()) { const t = Date.now(); try { fs.writeFileSync(path.join(out, `${v}-${String(n++).padStart(4, '0')}.jpg`), (await wc.capturePage()).toJPEG(80)); } catch {} await wait(Math.max(5, 83 - (Date.now() - t))); } })(); }
      else if (act === 'tamanho') win.setContentSize(v[0], v[1]);
      else if (act === 'jogos') await games.addFolder(v);
    } catch (e) { log.push(`${act} ${v}: ${e.message}`); }
    fs.writeFileSync(path.join(out, 'roteiro.txt'), log.join('\n'));
  }
  require('electron').app.quit();
}
module.exports = { run };
