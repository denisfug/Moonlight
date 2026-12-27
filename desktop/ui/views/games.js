// Jogos: Biblioteca (o que está no PC), Online (o que abre no navegador) e Moonlight Lab.
import { html, useState, useEffect, useRef, useAsk, use, call, on, go, keep, games, Icon, Art, Btn, Round, Empty, ask, menu, toast, fail, plain, ago, long } from '../core.js';
import { Tabs } from './music.js';
import { pause } from '../player.js';

const set = l => l && games.set(l);
const run = p => p.then(set, fail);
export async function playGame(g) {
  if (g.state !== 'ok') { go('games', { sel: g.id }, { root: true }); return toast(g.why); }
  try { pause(); await call('games:play', g.id); toast(g.browser ? `${g.name} abriu no navegador` : `Abrindo ${g.name}`); set(await call('games:list')); } catch (e) { fail(e); }
}
export function Games({ tab = 'lib', sel }) {
  return html`<div class="page pad"><div class="head"><h1>Jogos</h1><${Tabs} tabs=${[['lib', 'Biblioteca'], ['online', 'Online'], ['lab', 'Moonlight Lab']]} on=${tab} pick=${t => keep({ tab: t })}/></div>${tab === 'lab' ? html`<${Lab}/>` : tab === 'online' ? html`<${Online}/>` : html`<${Library} sel=${sel}/>`}</div>`;
}
export const addFolder = async () => { const f = await call('pick:folder', 'Pasta de jogos'); if (f) { toast('Lendo a pasta...'); const n = games.get().games.length; await run(call('games:addFolder', f)); const d = games.get().games.length - n; toast(d > 0 ? (d === 1 ? '1 jogo entrou' : `${d} jogos entraram`) : 'Não reconheci jogos novos nessa pasta'); } };
const addFile = async () => { const f = await call('pick:game'); if (f) run(call('games:addFile', f)); };
const addMenu = e => menu(e, [{ icon: 'folder', label: 'Pasta de jogos', run: addFolder }, { icon: 'monitor', label: 'Um programa ou atalho', run: addFile }, { icon: 'refresh', label: 'Procurar de novo', run: () => run(call('games:refresh')) }]);

function Library({ sel }) {
  const g = use(games), [p, setP] = useState(''), [q, setQ] = useState(''), [by, setBy] = useState('last');
  const mine = g.games.filter(x => x.local), kinds = [...new Set(mine.map(x => x.platform))];
  const list = mine.filter(x => (!p || (p === 'fav' ? x.fav : p === 'played' ? x.last : x.platform === p)) && (!q || plain(x.name).includes(plain(q)))).sort((a, b) => by === 'name' ? a.name.localeCompare(b.name, 'pt') : by === 'time' ? b.seconds - a.seconds : b.last - a.last || (b.state === 'ok') - (a.state === 'ok') || a.name.localeCompare(b.name, 'pt'));
  const cur = list.find(x => x.id === sel) || list[0];
  if (!g.ready) return html`<div class="grid">${Array.from({ length: 10 }, () => html`<div class="card"><div class="sk" style="aspect-ratio:2/3"/></div>`)}</div>`;
  if (!mine.length) return html`<${Empty} title="Mostre onde estão seus jogos" acts=${html`<${Btn} go icon="folder" onClick=${addFolder}>Escolher pasta<//><${Btn} icon="monitor" onClick=${addFile}>Adicionar um programa<//>`}>O Moonlight lê a pasta, reconhece cada formato e monta a biblioteca com capas. Jogos instalados pela Steam e pela Epic entram sozinhos. Nada é copiado nem baixado.<//>`;
  return html`<div class="head" style="margin-bottom:16px"><label class="search" style="width:220px"><${Icon} n="search"/><input placeholder="Filtrar" value=${q} onInput=${e => setQ(e.target.value)} aria-label="Filtrar jogos"/></label><select class="select" style="border:0;padding:0 16px;color:var(--moon)" aria-label="Ordenar" value=${by} onChange=${e => setBy(e.target.value)}><option value="last">Últimos jogados</option><option value="name">Por nome</option><option value="time">Mais jogados</option></select><${Btn} small icon="plus" onClick=${addMenu}>Adicionar<//></div><div style="margin-bottom:24px"><div class="chips"><button class=${'chip' + (p ? '' : ' on')} onClick=${() => setP('')}>Todos</button>${mine.some(x => x.fav) && html`<button class=${'chip' + (p === 'fav' ? ' on' : '')} onClick=${() => setP('fav')}>Favoritos</button>`}${mine.some(x => x.last) && html`<button class=${'chip' + (p === 'played' ? ' on' : '')} onClick=${() => setP('played')}>Já joguei</button>`}${kinds.map(k => html`<button class=${'chip' + (p === k ? ' on' : '')} onClick=${() => setP(k)}>${g.platforms[k]}</button>`)}</div></div>
    ${list.length ? html`<div class="games"><div class="grid">${list.map(x => html`<button class=${'card' + (cur && cur.id === x.id ? ' sel' : '') + (x.state === 'ok' ? '' : ' off')} key=${x.id} aria-pressed=${cur && cur.id === x.id} onClick=${() => keep({ sel: x.id })} onDblClick=${() => playGame(x)}><${Art} src=${x.art} alt=${x.artAlt} name=${x.name}>${x.state !== 'ok' && html`<span class="tag">${x.state === 'gone' ? 'Sumiu' : 'Falta ajustar'}</span>`}${x.running && html`<span class="tag">Aberto</span>`}<//><b>${x.name}</b><span class="sub">${x.platformName}</span></button>`)}</div><${Panel} g=${cur}/></div>` : html`<${Empty} title="Nenhum jogo com esse filtro">Tire um filtro ou mude a busca.<//>`}
    ${g.notes.length > 0 && html`<p class="note" style="margin-top:28px">${g.notes.slice(0, 3).join('. ')}</p>`}`;
}
const more = (e, g) => menu(e, [
  { icon: 'heart', label: g.fav ? 'Tirar dos favoritos' : 'Favoritar', run: () => run(call('games:fav', g.id)) },
  { icon: 'image', label: 'Trocar capa', run: async () => { const f = await call('pick:image'); if (f) run(call('games:cover', { id: g.id, file: f })); } },
  g.path && { icon: 'folder', label: 'Mostrar na pasta', run: () => call('games:openFolder', g.id).catch(fail) },
  g.browser && g.local && { icon: 'keyboard', label: 'Teclas do controle', run: () => keysDialog(g) },
  g.added && { icon: 'trash', label: 'Tirar da biblioteca', run: () => run(call('games:remove', g.id)) },
]);
const KEY_NAMES = [['ArrowUp', 'Seta para cima'], ['ArrowDown', 'Seta para baixo'], ['ArrowLeft', 'Seta esquerda'], ['ArrowRight', 'Seta direita'], ['Space', 'Espaço'], ['Enter', 'Enter'], ['Escape', 'Esc'], ['ShiftLeft', 'Shift'], ['ControlLeft', 'Ctrl'], ...'ABCDEFGHIJKLMNOPQRSTUVWXYZ'.split('').map(c => ['Key' + c, c])];
const PAD_NAMES = [['up', 'Cima'], ['down', 'Baixo'], ['left', 'Esquerda'], ['right', 'Direita'], ['a', 'Botão X (PlayStation) ou A'], ['b', 'Botão bola ou B'], ['x', 'Botão quadrado ou X'], ['y', 'Botão triângulo ou Y'], ['lb', 'L1'], ['rb', 'R1'], ['start', 'Options ou Start'], ['back', 'Share ou Select']];
async function keysDialog(g) { const base = { ...(await call('app:info')).keys, ...(g.keys || {}) }; ask({ title: 'Teclas do controle', text: 'Cada botão do controle vira esta tecla dentro do jogo. Vale para jogos que só entendem teclado.', ok: 'Salvar teclas', fields: PAD_NAMES.map(([name, label]) => ({ name, label, value: base[name], options: KEY_NAMES })), run: async keys => { set(await call('games:keys', { id: g.id, keys })); toast('Teclas salvas'); } }); }

function Panel({ g }) {
  const all = use(games, x => x.platforms);
  if (!g) return null;
  const pick = () => ask({ title: 'De qual console é este disco?', ok: 'Salvar', fields: [{ name: 'platform', label: 'Plataforma', value: 'ps1', options: ['ps1', 'ps2', 'psp', 'gc'].map(k => [k, all[k]]) }], run: async f => set(await call('games:platform', { id: g.id, platform: f.platform })) });
  return html`<aside class="gpanel" aria-label=${g.name}><${Art} src=${g.artAlt || g.art} alt=${g.art} name=${g.name} eager/><div class="in"><h2>${g.name}</h2>
    ${g.state === 'ok' ? html`<${Btn} go icon="play" fill disabled=${g.running} onClick=${() => playGame(g)}>${g.running ? 'Já está aberto' : g.browser ? 'Jogar no navegador' : 'Jogar'}<//>` : html`<p class="bad">${g.why}</p>${g.platform === 'disc' ? html`<${Btn} go onClick=${pick}>Escolher plataforma<//>` : g.state === 'setup' ? html`<${Btn} go icon="flask" onClick=${() => keep({ tab: 'lab' })}>Abrir o Moonlight Lab<//>` : html`<${Btn} icon="refresh" onClick=${() => run(call('games:refresh'))}>Procurar de novo<//>`}`}
    <div class="acts" style="margin:0"><${Btn} small icon="heart" fill=${g.fav} onClick=${() => run(call('games:fav', g.id))}>${g.fav ? 'Favorito' : 'Favoritar'}<//><${Round} small icon="more" label="Mais opções" onClick=${e => more(e, g)}/></div>
    ${g.description && html`<p>${g.description}</p>`}
    <div class="nums"><div><span>Plataforma</span><b>${g.platformName}</b></div><div><span>Jogou por último</span><b>${ago(g.last)}</b></div><div><span>Vezes aberto</span><b>${g.times || 'Nenhuma'}</b></div><div><span>Tempo jogado</span><b>${['steam', 'epic'].includes(g.platform) ? 'Veja na loja' : long(g.seconds)}</b></div>${g.author && html`<div><span>Feito por</span><b>${g.author}</b></div>`}${g.license && html`<div><span>Licença</span><b>${g.license}</b></div>`}</div></div></aside>`;
}
const addLink = () => ask({ title: 'Adicionar jogo da web', text: 'Cole o endereço de um jogo que roda no navegador. O Moonlight guarda na sua lista e abre direto nele.', ok: 'Adicionar jogo', fields: [{ name: 'url', label: 'Endereço', hint: 'https://' }, { name: 'name', label: 'Nome' }, { name: 'category', label: 'Categoria', hint: 'Corrida, quebra-cabeça...', free: true }], run: async f => { set(await call('games:addLink', f)); toast('Jogo adicionado'); } });
function Online() {
  const g = use(games), [c, setC] = useState(''), web = g.games.filter(x => x.browser), cats = [...new Set(web.map(x => x.category).filter(Boolean))], list = web.filter(x => !c || x.category === c);
  if (!web.length) return html`<${Empty} title="Aqui ficam os jogos que abrem no navegador" acts=${html`<${Btn} go icon="folder" onClick=${addFolder}>Escolher pasta de jogos<//><${Btn} icon="link" onClick=${addLink}>Colar um link<//>`}>Escolha a pasta que você separou: tudo que tiver uma página index.html, solta ou dentro de um zip, entra na lista. O Moonlight abre um endereço só deste computador, e o jogo roda no seu navegador.<//>`;
  return html`<div class="head"><div class="chips">${cats.length > 0 && html`<button class=${'chip' + (c ? '' : ' on')} onClick=${() => setC('')}>Todos</button>`}${cats.map(x => html`<button class=${'chip' + (c === x ? ' on' : '')} onClick=${() => setC(x)}>${x}</button>`)}</div><span style="flex:1"/><${Btn} small icon="link" onClick=${addLink}>Colar um link<//><${Btn} small icon="folder" onClick=${addFolder}>Adicionar pasta<//></div>
    <div class="webs">${list.map(x => html`<article class="webgame" key=${x.id}><${Art} src=${x.art} name=${x.name}/><div class="in"><h3>${x.name}</h3><p class="note">${x.description || (x.link ? new URL(x.link).hostname : 'Roda no seu navegador, a partir da sua pasta.')}</p><p class="note">${[x.category, x.author && `Feito por ${x.author}`, x.last && `Jogou por último: ${ago(x.last).toLowerCase()}`].filter(Boolean).join('. ')}</p><div class="acts"><${Btn} small go icon="play" fill onClick=${() => playGame(x)}>Jogar no navegador<//><${Round} small icon="more" label="Mais opções" onClick=${e => more(e, x)}/></div></div></article>`)}</div>`;
}

function Lab() {
  const [n, bump] = useState(0), q = useAsk(() => call('games:engines'), [n]), g = use(games);
  const choose = async e => { const f = await call('pick:program'); if (f) { await call('games:setEngine', { id: e.id, exe: f }).catch(fail); bump(n + 1); run(call('games:list')); } };
  return html`<section class="sect"><h2>Emuladores</h2><p>O Moonlight não traz emuladores nem jogos. Ele encontra os que você já instalou e abre cada jogo no emulador certo.</p><div class="stack">${(q.data || []).map(e => html`<div class="item" key=${e.id}><${Icon} n="cpu" size="26"/><div class="g"><b>${e.name}</b><p>${e.platforms.join(', ')}</p><p class=${e.path ? 'good' : ''}>${e.path ? `Pronto: ${e.path}` : 'Não encontrei neste computador'}</p></div>${!e.path && html`<${Btn} small quiet icon="out" onClick=${() => call('app:open', e.site).catch(fail)}>Site oficial<//>`}<${Btn} small onClick=${() => choose(e)}>${e.path ? 'Trocar' : 'Mostrar onde está'}<//></div>`)}</div></section>
    <section class="sect"><h2>Controle</h2><p>Aperte um botão para o Moonlight reconhecer. O mesmo controle anda pelos menus do app.</p><${Pad}/></section>
    <section class="sect"><h2>Teste do navegador</h2><p>Abre uma página de teste do próprio Moonlight no seu navegador e mostra se teclado, controle, som e 3D funcionam para jogar.</p><${Btn} icon="globe" onClick=${() => call('games:test').then(() => toast('Teste aberto no navegador'), fail)}>Abrir teste<//></section>
    <section class="sect"><h2>Pastas de jogos</h2><p>Para completar um jogo com nome, descrição e capa, ponha um arquivo jogo.json dentro da pasta dele, ou um games.json na pasta principal.</p><div class="stack">${g.folders.map(f => html`<div class="item" key=${f}><${Icon} n="folder" size="24"/><div class="g"><b>${f}</b></div><${Round} small icon="trash" label="Tirar esta pasta" onClick=${() => run(call('games:removeFolder', f))}/></div>`)}<div><${Btn} icon="folder" onClick=${addFolder}>Adicionar pasta<//></div></div></section>
    <section class="sect"><h2>Formatos que ele reconhece</h2><div class="fmt">${FORMATS.map(([a, b]) => html`<div><b>${a}</b><span>${b}</span></div>`)}</div></section>`;
}
const FORMATS = [['Navegador', 'Pasta ou zip com index.html'], ['Computador', 'Programas, atalhos, Steam e Epic'], ['NES e Super Nintendo', 'nes, sfc, smc'], ['Game Boy, Color e Advance', 'gb, gbc, gba'], ['Nintendo 64 e DS', 'n64, z64, nds'], ['GameCube, Wii e Wii U', 'iso, rvz, wbfs, wua'], ['Mega Drive, Master System e Game Gear', 'md, gen, sms, gg'], ['PlayStation 1, 2 e 3', 'cue, chd, iso, pasta PS3_GAME'], ['PSP', 'iso, cso, pbp']];
function Pad() {
  const [p, setP] = useState(null);
  useEffect(() => { let id, old = ''; const f = () => { const x = [...navigator.getGamepads()].find(Boolean), s = x ? x.id + x.buttons.map(b => +b.pressed).join('') + x.axes.map(a => a.toFixed(1)).join() : ''; if (s !== old) { old = s; setP(x ? { id: x.id, b: x.buttons.map(b => b.pressed), a: [...x.axes] } : null); } id = requestAnimationFrame(f); }; f(); return () => cancelAnimationFrame(id); }, []);
  const c = i => p && p.b[i] ? 'hot' : 'off', a = p ? p.a : [0, 0, 0, 0];
  return html`<div class="pad-view"><svg viewBox="0 0 330 210" aria-hidden="true"><path d="M70 40q95-24 190 0 34 10 48 84 12 66-18 72-24 4-46-38-12-22-34-22h-90q-22 0-34 22-22 42-46 38-30-6-18-72 14-74 48-84z" fill="#141C44"/>
    <rect x="66" y="22" width="52" height="13" rx="6" class=${c(4)}/><rect x="212" y="22" width="52" height="13" rx="6" class=${c(5)}/><rect x="72" y="4" width="40" height="13" rx="6" class=${c(6)}/><rect x="218" y="4" width="40" height="13" rx="6" class=${c(7)}/>
    <rect x="80" y="62" width="14" height="18" rx="4" class=${c(12)}/><rect x="80" y="96" width="14" height="18" rx="4" class=${c(13)}/><rect x="61" y="81" width="18" height="14" rx="4" class=${c(14)}/><rect x="95" y="81" width="18" height="14" rx="4" class=${c(15)}/>
    <circle cx="243" cy="67" r="11" class=${c(3)}/><circle cx="243" cy="109" r="11" class=${c(0)}/><circle cx="222" cy="88" r="11" class=${c(2)}/><circle cx="264" cy="88" r="11" class=${c(1)}/><rect x="132" y="58" width="16" height="10" rx="5" class=${c(8)}/><rect x="182" y="58" width="16" height="10" rx="5" class=${c(9)}/>
    <circle cx=${128 + a[0] * 7} cy=${126 + a[1] * 7} r="17" class=${c(10)}/><circle cx=${202 + (a[2] || 0) * 7} cy=${126 + (a[3] || 0) * 7} r="17" class=${c(11)}/></svg><div><b style="color:var(--moon);font-size:18px;font-weight:600">${p ? p.id.replace(/\s*\(.*/, '') : 'Nenhum controle'}</b><p class="note">${p ? 'Conectado. Os botões acendem quando você aperta.' : 'Conecte por cabo ou Bluetooth e aperte qualquer botão.'}</p></div></div>`;
}
