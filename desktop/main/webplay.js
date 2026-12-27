// Abre jogos de navegador no navegador da pessoa, com uma barra para voltar ao Moonlight.
const crypto = require('crypto'), path = require('path');
const { listen, sendFile, end, inside } = require('./server');

const KEYS = { up: 'ArrowUp', down: 'ArrowDown', left: 'ArrowLeft', right: 'ArrowRight', a: 'Space', b: 'KeyX', x: 'KeyZ', y: 'KeyC', lb: 'KeyQ', rb: 'KeyE', start: 'Enter', back: 'Escape' };

class WebPlay {
  constructor(shell) { this.shell = shell; this.items = new Map(); this.onBeat = () => {}; this.onBack = () => {}; }
  async start() { if (this.server) return; this.server = await listen((q, s) => this.handle(q, s)); this.port = this.server.address().port; }
  /** Cada jogo ganha um endereço próprio e secreto; de um não se chega aos arquivos do outro. */
  async publish(id, g) {
    await this.start();
    let key = [...this.items].find(([, v]) => v.id === id);
    key = key ? key[0] : crypto.randomBytes(12).toString('hex');
    this.items.set(key, { id, ...g });
    return `http://127.0.0.1:${this.port}/${key}/`;
  }
  handle(req, res) {
    const u = new URL(req.url, 'http://x'), m = /^\/([0-9a-f]{24})\/(.*)$/.exec(u.pathname), g = m && this.items.get(m[1]);
    if (!g) return end(res, 404, 'Este jogo foi fechado. Abra de novo pelo Moonlight.');
    const rest = m[2];
    if (req.method === 'POST') {
      const o = req.headers.origin;
      if (o && new URL(o).host !== req.headers.host) return end(res, 403);
      if (rest === '_/tempo') { this.onBeat(g.id, 15); return end(res, 204); }
      if (rest === '_/voltar') { this.onBack(g.id); return end(res, 204); }
      return end(res, 404);
    }
    if (req.method !== 'GET' && req.method !== 'HEAD') return end(res, 405);
    if (rest === '') return end(res, 200, shellPage(g), 'text/html; charset=utf-8');
    if (!rest.startsWith('jogo/')) return end(res, 404);
    let f = inside(g.root, rest.slice(5) || g.entry);
    if (!f) return end(res, 403);
    if (u.pathname.endsWith('/')) f = path.join(inside(g.root, rest.slice(5)), 'index.html');
    // isolamento que motores com threads (Unity, Godot) pedem
    sendFile(req, res, f, { 'Cache-Control': 'no-cache', 'Cross-Origin-Opener-Policy': 'same-origin', 'Cross-Origin-Embedder-Policy': 'credentialless', 'Cross-Origin-Resource-Policy': 'same-origin' });
  }
  stop() { this.server && this.server.close(); }
}

const esc = s => String(s).replace(/[&<>"]/g, c => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;' }[c]));
function shellPage(g) {
  const conf = JSON.stringify({ keys: { ...KEYS, ...(g.keys || {}) }, native: !!g.gamepad }).replace(/</g, '\\u003c');
  return `<!doctype html><html lang="pt-BR"><meta charset="utf-8"><meta name="viewport" content="width=device-width"><title>${esc(g.name)}</title>
<style>*{box-sizing:border-box}html,body{margin:0;height:100%;background:#070b1c;color:#f6ead0;font:500 15px system-ui,sans-serif;display:flex;flex-direction:column}
header{display:flex;align-items:center;gap:14px;padding:8px 16px;background:#0d1433}b{font-weight:650}span{flex:1;color:#9aa6d6;overflow:hidden;white-space:nowrap;text-overflow:ellipsis}
button{font:inherit;color:inherit;background:#1a2350;border:0;border-radius:999px;padding:8px 16px;cursor:pointer}button:hover{background:#26316b}button:focus-visible{outline:3px solid #f5b83d;outline-offset:2px}button.go{background:#f5b83d;color:#10163a;font-weight:650}
iframe{flex:1;border:0;width:100%;background:#000}:fullscreen header{display:none}</style>
<header><button class="go" id="back">Voltar ao Moonlight</button><b>${esc(g.name)}</b><span id="pad">Teclado e mouse</span><button id="map" hidden></button><button id="full">Tela cheia</button></header>
<iframe id="f" src="jogo/${encodeURI(g.entry)}" allow="autoplay; fullscreen; gamepad" allowfullscreen></iframe>
<script>
const C=${conf},f=document.getElementById('f'),pad=document.getElementById('pad'),map=document.getElementById('map');
const post=p=>fetch('_/'+p,{method:'POST',keepalive:true}).catch(()=>{});
document.getElementById('back').onclick=()=>post('voltar');
document.getElementById('full').onclick=()=>document.documentElement.requestFullscreen();
setInterval(()=>{if(!document.hidden)post('tempo')},15000);
f.onload=()=>f.contentWindow.focus();
let on=!C.native,held={};
const label=()=>{map.textContent=on?'Controle vira teclado':'Controle direto no jogo'};map.onclick=()=>{on=!on;label();f.contentWindow.focus()};label();
const CODE={Space:[' ',32],Enter:['Enter',13],Escape:['Escape',27],ArrowUp:['ArrowUp',38],ArrowDown:['ArrowDown',40],ArrowLeft:['ArrowLeft',37],ArrowRight:['ArrowRight',39],ShiftLeft:['Shift',16],ControlLeft:['Control',17]};
function key(code,down){const k=CODE[code]||[code.replace(/^Key|^Digit/,'').toLowerCase(),code.replace(/^Key|^Digit/,'').charCodeAt(0)];let d;try{d=f.contentDocument}catch{return}if(!d)return;
 const W=f.contentWindow,e=new W.KeyboardEvent(down?'keydown':'keyup',{key:k[0],code,bubbles:true,cancelable:true});for(const n of['keyCode','which'])Object.defineProperty(e,n,{get:()=>k[1]});(d.activeElement||d.body||d).dispatchEvent(e)}
const B=['a','b','x','y','lb','rb',,,'back','start',,,'up','down','left','right'];
(function loop(){const p=[...navigator.getGamepads()].find(Boolean);if(p){if(pad.dataset.id!==p.id){pad.dataset.id=p.id;pad.textContent=p.id.replace(/\\(.*/,'');map.hidden=false}
 const now={};if(on){p.buttons.forEach((b,i)=>{if(b.pressed&&B[i])now[C.keys[B[i]]]=1});const[x,y]=p.axes;if(x<-.5)now[C.keys.left]=1;if(x>.5)now[C.keys.right]=1;if(y<-.5)now[C.keys.up]=1;if(y>.5)now[C.keys.down]=1}
 for(const k in now)if(!held[k])key(k,true);for(const k in held)if(!now[k])key(k,false);held=now}requestAnimationFrame(loop)})();
</script></html>`;
}
module.exports = { WebPlay, KEYS };
