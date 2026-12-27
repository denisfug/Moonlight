"""Abre o Moonlight já empacotado num computador de verdade, com internet, e guarda telas e um filme da navegação."""
import glob, json, os, shutil, subprocess, sys, tempfile, wave, struct, math
win = os.name == 'nt'
exe = glob.glob('desktop/saida/win-unpacked/Moonlight.exe' if win else 'desktop/saida/linux-unpacked/moonlight-desktop')[0]
out = os.path.abspath('telas'); os.makedirs(out, exist_ok=True)
tmp = tempfile.mkdtemp(); jogos = os.path.join(tmp, 'Jogos ação')
def put(p, v):
    os.makedirs(os.path.dirname(p), exist_ok=True); open(p, 'w', encoding='utf-8').write(v)
put(os.path.join(jogos, 'Teste de navegador', 'index.html'), open('desktop/ui/teste/index.html', encoding='utf-8').read())
put(os.path.join(jogos, 'Teste de navegador', 'jogo.json'), json.dumps({'nome': 'Teste de navegador', 'descricao': 'Página de teste do próprio Moonlight, usada só na verificação.', 'categoria': 'Teste', 'autor': 'Moonlight'}))
put(os.path.join(jogos, 'Cartucho de teste.sfc'), '0' * 4000)
velho = os.path.join(tmp, 'velho'); put(os.path.join(velho, 'library.json'), json.dumps({'favorites': [{'id': 'tt1160419', 'type': 'movie', 'name': 'Dune', 'poster': 'https://images.metahub.space/poster/medium/tt1160419/img'}], 'history': [{'id': 'tt0903747', 'type': 'series', 'name': 'Breaking Bad', 'poster': 'https://images.metahub.space/poster/medium/tt0903747/img', 'videoId': 'tt0903747:1:2', 'season': 1, 'episode': 2, 'positionMs': 1500000, 'durationMs': 2880000, 'updatedAt': 1790000000000}]}))
def run(nome, passos, args=()):
    f = os.path.join(out, 'roteiro.json'); json.dump(passos, open(f, 'w', encoding='utf-8'))
    try: r = subprocess.run([exe, '--no-sandbox', '--dados=' + os.path.join(tmp, 'dados'), '--antigo=' + velho, '--teste=1', '--roteiro=' + f, *args], timeout=300); rc = r.returncode
    except subprocess.TimeoutExpired: rc = 99
    t = open(os.path.join(out, 'roteiro.txt'), encoding='utf-8').read() if os.path.exists(os.path.join(out, 'roteiro.txt')) else ''
    log = os.path.join(tmp, 'dados', 'moonlight.log'); l = open(log, encoding='utf-8', errors='replace').read() if os.path.exists(log) else ''
    open(os.path.join(out, nome + '.txt'), 'w', encoding='utf-8').write(f'saiu com {rc}\n{t}\n--- log\n{l[-5000:]}'); print(nome, rc, t, l[-3000:]); return rc
J = lambda s: [100, 'js', s]
rc = run('a', [[200, 'tamanho', [1366, 768]], [9000, 'foto', 'a1-inicio'], J("document.querySelector('.page').scrollTop=430"), [2500, 'foto', 'a2-inicio'], J("document.querySelector('.page').scrollTop=900"), [3500, 'foto', 'a3-inicio'], J("document.querySelector('.page').scrollTop=9999"), [4000, 'foto', 'a4-inicio'],
  [100, 'texto', 'Filmes'], [4000, 'foto', 'b1-filmes'], [100, 'texto', 'Ficção científica'], [3500, 'foto', 'b2-genero'], J("document.querySelectorAll('.grid .card')[1].click()"), [4000, 'foto', 'b3-ficha'],
  [100, 'texto', 'Séries'], [4500, 'foto', 'c1-series'], J("document.querySelector('.hero .acts .btn').click()"), [4500, 'foto', 'c2-ficha'], J("document.querySelector('.page').scrollTop=420"), [2500, 'foto', 'c3-episodios'],
  [100, 'texto', 'Música'], [5000, 'foto', 'd1-musica'], J("document.querySelector('.band .btn').click()"), [7000, 'foto', 'd2-tocando'], J("document.querySelector('.time span').textContent"), J("document.querySelector('[aria-label=Fila]').click()"), [1500, 'foto', 'd3-fila'], J("document.querySelector('[aria-label=Fila]').click()"),
  [300, 'jogos', jogos], [500, 'texto', 'Jogos'], [2000, 'foto', 'e1-biblioteca'], [100, 'texto', 'Online'], [1200, 'foto', 'e2-online'], [100, 'texto', 'Jogar no navegador'], [1500, 'js', "document.querySelector('.toast')&&document.querySelector('.toast').textContent"], [100, 'texto', 'Moonlight Lab'], [2500, 'foto', 'e3-lab'],
  J("document.getElementById('busca').focus();var b=document.getElementById('busca');b.value='star wars';b.dispatchEvent(new Event('input',{bubbles:true}))"), [9000, 'foto', 'f1-busca'],
  [100, 'texto', 'Biblioteca'], [100, 'js', "[...document.querySelectorAll('.nav')][5].click()"], [2500, 'foto', 'f2-biblioteca'], [100, 'texto', 'Configurações'], [1800, 'foto', 'f3-ajustes'],
  [100, 'tamanho', [1920, 1040]], [100, 'texto', 'Início'], [5000, 'foto', 'g1-grande'], [100, 'tamanho', [980, 640]], [2500, 'foto', 'g2-pequeno']])
# um filme livre de verdade, do Internet Archive, no player da janela e no player completo
rc |= run('b', [[200, 'tamanho', [1366, 768]], [4000, 'texto', 'Filmes'], [3000, 'js', "moon.call('video:rows','movie').then(r=>r.map(x=>x.sourceName+': '+x.name).join(' | '))"],
  [100, 'js', "moon.call('video:catalog',{source:'https://cinema-livre.moonlight.invalid/manifest.json',type:'movie',id:'classicos'}).then(l=>l.length+' '+l[0].name)"],
  [100, 'js', "import('./views/titles.js').then(m=>moon.call('video:catalog',{source:'https://cinema-livre.moonlight.invalid/manifest.json',type:'movie',id:'classicos'}).then(l=>{m.pickStream(l[0]);return l[0].name}))"], [6000, 'foto', 'h1-links'], J("document.querySelector('.drawer .src').click()"), [16000, 'mouse', [600, 400]], [500, 'foto', 'h2-video'], J("var v=document.querySelector('video');[v.currentTime,v.duration,v.videoWidth,v.webkitAudioDecodedByteCount].join()"),
  J("document.querySelector('.video footer .txt').click()"), [15000, 'foto', 'h3-mpv'], [100, 'js', "moon.call('library:get').then(l=>JSON.stringify(Object.values(l.watch).map(w=>[w.name,Math.round(w.pos),Math.round(w.dur)])))"]])
rc |= run('y', [[200, 'tamanho', [1366, 768]], J("document.getElementById('busca').focus();var b=document.getElementById('busca');b.value='coldplay yellow';b.dispatchEvent(new Event('input',{bubbles:true}))"), [9000, 'js', "[...document.querySelectorAll('.song')].slice(0,5).map(x=>x.innerText.replace(/\\n/g,' / ')).join(' || ')"], [100, 'foto', 'y1-busca'],
  [100, 'js', "moon.call('music:search',{q:'coldplay yellow',ticket:'z'}).then(()=>'ok')"], [100, 'js', "document.querySelector('.song button.art').click()"], [20000, 'foto', 'y2-tocando'], J("document.querySelector('.bar')?document.querySelector('.bar').innerText.replace(/\\n/g,' '):'sem player'"),
  J("document.querySelector('.time input').value=200;document.querySelector('.time input').dispatchEvent(new Event('input',{bubbles:true}));document.querySelector('.time input').dispatchEvent(new Event('change',{bubbles:true}))"), [6000, 'js', "document.querySelector('.bar .time').innerText.replace(/\\n/g,' ')"], J("document.querySelector('[aria-label=Fila]').click()"), [1200, 'foto', 'y3-fila']])
rc |= run('c', [[200, 'tamanho', [1280, 720]], [6000, 'filme', 'nav'], [1800, 'tecla', 'Down'], [500, 'tecla', 'Right'], [500, 'tecla', 'Down'], [900, 'tecla', 'Right'], [350, 'tecla', 'Right'], [350, 'tecla', 'Right'], [350, 'tecla', 'Right'], [700, 'tecla', 'Down'], [900, 'tecla', 'Enter'], [3000, 'tecla', 'Escape'], [1200, 'texto', 'Séries'], [2600, 'texto', 'Música'], [2600, 'js', "document.querySelector('.band .btn').click()"], [3000, 'texto', 'Jogos'], [2200, 'texto', 'Online'], [1800, 'texto', 'Moonlight Lab'], [2000, 'texto', 'Início'], [2000, 'filme', None], [300, 'js', '1']])
open(os.path.join(out, 'resultado.txt'), 'w').write(str(rc))
sys.exit(1 if rc else 0)
