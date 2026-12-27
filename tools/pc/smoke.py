"""Abre o Moonlight no Windows com um roteiro de cliques e guarda as telas."""
import glob, os, shutil, subprocess, sys, tempfile, threading, http.server, functools

os.makedirs('saida', exist_ok=True)
z = glob.glob('pacote/**/*.zip', recursive=True)[0]
shutil.copy(z, 'saida/Moonlight-PC.zip')
for f in glob.glob('pacote/**/*', recursive=True):
    if os.path.isfile(f) and not f.endswith('.zip'): shutil.copy(f, 'saida/')
shutil.unpack_archive(z, 'app')
exe = os.path.abspath(glob.glob('app/*/Moonlight.exe')[0])
out = os.path.abspath('saida')
env = dict(os.environ, SDL_AUDIODRIVER='dummy')

def run(nome, passos, dados):
    script = ';'.join(passos).replace('@', out + os.sep + nome + '-')
    try:
        r = subprocess.run([exe, '--data=' + dados, '--script=' + script], env=env, timeout=180)
        print(nome, 'saiu com', r.returncode)
        rc = r.returncode
    except subprocess.TimeoutExpired:
        print(nome, 'travou'); rc = 99
    log = os.path.join(dados, 'moonlight.log')
    if os.path.exists(log):
        t = open(log, encoding='utf-8', errors='replace').read()
        print(t[-6000:])
        open(os.path.join(out, nome + '.log'), 'w', encoding='utf-8').write(t)
    return rc

dados = os.path.join(tempfile.mkdtemp(), 'ação teste', 'Moonlight')
rc = 0
rc |= run('a', ['4000:SHOT=@1inicio.png', '4500:TAP=70,260', '14000:SHOT=@2filmes.png', '14500:TAP=520,520', '19000:SHOT=@3detalhe.png',
                '19500:ESC', '20000:TAP=70,440', '21000:SHOT=@4ajustes.png', '21200:TAP=600,230', '22500:SHOT=@5fontes.png', '22700:ESC',
                '23000:QUIT'], dados)
rc |= run('b', ['1500:FIND', '2500:TYPE=coldplay yellow ação', '3000:SHOT=@1busca.png', '3200:ESC', '3500:FIND', '4000:TYPE=coldplay yellow',
                '4500:FIND', '16000:SHOT=@2resultado.png', '16500:ENTER', '40000:SHOT=@3tocando.png', '41000:SPACE', '42000:SHOT=@4pausa.png', '42500:QUIT'], dados)
# arquivo de vídeo local, pela tela Vídeos
v = os.path.join(dados, 'videos'); os.makedirs(v, exist_ok=True)
shutil.copy('assets/videos/intro.mp4', os.path.join(v, 'teste.mp4'))
rc |= run('c', ['1500:TAP=70,440'] + ['%d:DOWN' % (2500 + i * 150) for i in range(17)] + ['5400:SHOT=@1lista.png', '5600:ENTER', '6500:SHOT=@2videos.png', '6700:ENTER',
                '9500:SHOT=@3player.png', '10500:SPACE', '11500:SHOT=@4player.png', '12000:ESC', '13000:SHOT=@5volta.png', '13500:QUIT'], dados)
sys.exit(1 if rc else 0)
