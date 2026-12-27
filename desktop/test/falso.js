// Só para ver as telas sem internet: respostas inventadas e claramente de teste, no lugar da rede.
const http = require('http'), fs = require('fs'), path = require('path'), { net } = require('electron');
const dir = process.env.FALSO || '/tmp/mock';
const srv = http.createServer((q, r) => { try { r.end(fs.readFileSync(path.join(dir, path.basename(q.url)))); } catch { r.writeHead(404).end(); } }).listen(8765, '127.0.0.1');
srv.unref();
const N = ['A maré alta', 'Cidade de vidro', 'O último farol', 'Órbita', 'Noite sem lua', 'Caminho do sal', 'Depois da chuva', 'Ferro e fogo', 'A casa do vale', 'Horizonte frio', 'Vento norte', 'Sete luas', 'O mapa', 'Terra de ninguém', 'Linha azul', 'Boa sorte, Ana', 'Ruído', 'Verão de 82'];
const img = (k, i) => `http://127.0.0.1:8765/${k}${i % 18}.jpg`, G = ['Action', 'Comedy', 'Horror', 'Animation', 'Sci-Fi', 'Romance', 'Drama', 'Crime'];
const m = (type, i) => ({ id: `tt${type === 'series' ? 9 : 1}${String(i).padStart(4, '0')}`, type, name: N[i % 18] + (i > 17 ? ' ' + (i / 18 | 0) : ''), poster: img('p', i), background: img('b', i), releaseInfo: String(2026 - i % 9), imdbRating: (8.6 - i % 7 / 5).toFixed(1), genres: [G[i % 8], G[(i + 3) % 8]], description: 'Título de teste. Uma família volta à ilha onde tudo começou e descobre que a maré esconde bem mais do que pedras.', runtime: '118 min' });
const extra = [{ name: 'genre', options: G }, { name: 'search' }, { name: 'skip' }];
const man = { id: 'com.linvo.cinemeta', name: 'Cinemeta', version: '3', description: 'Catálogo de teste', types: ['movie', 'series'], idPrefixes: ['tt'], resources: ['catalog', 'meta', { name: 'stream', types: ['movie', 'series'], idPrefixes: ['tt'] }],
  catalogs: ['movie', 'series'].flatMap(type => [['top', 'Popular'], ['year', 'New'], ['imdbRating', 'Featured']].map(([id, name]) => ({ type, id, name, extra: id === 'year' ? [{ name: 'genre', options: ['2026', '2025'], isRequired: true }] : extra }))) };
net.fetch = async (url, o) => {
  if (/^file:/.test(url)) { const f = require('url').fileURLToPath(url); const t = { html: 'text/html', js: 'text/javascript', css: 'text/css', png: 'image/png', woff2: 'font/woff2' }[f.split('.').pop()]; return new Response(fs.readFileSync(f), { headers: { 'Content-Type': t || 'application/octet-stream' } }); }
  const p = new URL(url).pathname, j = v => new Response(JSON.stringify(v)); await new Promise(r => setTimeout(r, 60));
  let x;
  if (/cinemeta/.test(url)) {
    if (p === '/manifest.json') return j(man);
    if (/skip=\D/.test(p)) return j({ metas: [] });
    if ((x = /^\/catalog\/(\w+)\/(\w+)/.exec(p))) return j({ metas: Array.from({ length: 30 }, (_, i) => m(x[1], (i + (x[2] === 'year' ? 6 : x[2] === 'top' ? 0 : 11)) % 36)) });
    if ((x = /^\/meta\/(\w+)\/tt\d(\d+)/.exec(p))) { const b = m(x[1], +x[2]); return j({ meta: { ...b, cast: ['Pessoa Um', 'Pessoa Dois', 'Pessoa Três'], director: ['Alguém'], trailerStreams: [{ ytId: 'x' }], videos: x[1] === 'series' ? Array.from({ length: 16 }, (_, i) => ({ id: `${b.id}:${1 + (i >> 3)}:${1 + i % 8}`, season: 1 + (i >> 3), episode: 1 + i % 8, name: 'O farol', overview: 'Resumo do episódio de teste, com o que acontece sem contar o fim.', thumbnail: img('b', i + 3), released: '2025-01-01' })) : [] } }); }
    if (/^\/stream/.test(p)) return j({ streams: [{ name: 'Teste 1080p', description: 'MP4, 1,2 GB', url: 'http://127.0.0.1:8765/v.mp4' }, { name: 'Teste 4K', description: 'HEVC 10bit HDR, 18 GB', url: 'http://127.0.0.1:8765/v.mp4?4' }, { name: 'Teste 1080p', description: 'x265, 2 GB', url: 'http://127.0.0.1:8765/v.mp4?5' }, { name: 'Teste torrent', infoHash: 'a' }, { name: 'Serviço de teste', externalUrl: 'https://exemplo.com' }] });
  }
  if (/audius/.test(url)) return j({ data: Array.from({ length: 40 }, (_, i) => ({ id: 'a' + i, title: N[(i * 5) % 18], user: { name: 'Artista ' + (i + 1) }, artwork: { '480x480': img('s', i) }, duration: 150 + i * 7 })) });
  if (/radio-browser/.test(url)) return j(Array.from({ length: 12 }, (_, i) => ({ stationuuid: 'r' + i, name: 'Rádio Teste ' + (i + 1), country: 'Brazil', url_resolved: 'https://exemplo.com/' + i, favicon: '' })));
  return new Response('', { status: 404 });
};
require('../main/index.js');
