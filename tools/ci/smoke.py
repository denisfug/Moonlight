"""Percorre o app no emulador, mede fluidez contra o APK anterior e salva prints em /tmp/out."""
import os, re, subprocess, time, xml.etree.ElementTree as ET

PKG = "com.moonlight.android.debug"
NEW = "android/app/build/outputs/apk/release/app-release.apk"
OUT = "/tmp/out"
os.makedirs(OUT, exist_ok=True)
ONLY_ADDONS = "[addons]" in subprocess.run(["git", "log", "-1", "--format=%B"], capture_output=True, text=True).stdout
PROFILE = "[perfil]" in subprocess.run(["git", "log", "-1", "--format=%B"], capture_output=True, text=True).stdout
COMPARE = "[comparar]" in subprocess.run(["git", "log", "-1", "--format=%B"], capture_output=True, text=True).stdout
# Links como as pessoas colam: a página do addon no site, não o manifest.
LINKS = [f"https://stremio-addons.net/addons/{a}" for a in ("fenixflix", "torrentio", "streaming-catalogs", "imdb-catalogs", "mico-leao-dublado", "tvvio", "torrentsdb", "peerflix", "cinetorrent")]
log = open(f"{OUT}/steps.txt", "w")

def note(*a):
    print(*a, flush=True); print(*a, file=log, flush=True)

def adb(*a):
    try: return subprocess.run(["adb", *a], capture_output=True, text=True, timeout=120).stdout
    except subprocess.TimeoutExpired: note("timeout", a[:3]); return ""

def sh(*a): return adb("shell", *map(str, a))

def shot(name):
    with open(f"{OUT}/{name}.png", "wb") as f:
        subprocess.run(["adb", "exec-out", "screencap", "-p"], stdout=f, timeout=60)

def nodes():
    sh("rm", "-f", "/sdcard/ui.xml"); sh("uiautomator", "dump", "/sdcard/ui.xml")
    try: return list(ET.fromstring(adb("exec-out", "cat", "/sdcard/ui.xml")).iter("node"))
    except ET.ParseError: return []

def tap(text, last=False, tries=4, wait=1.5):
    for _ in range(tries):
        hit = [n for n in nodes() if text in (n.get("text") or "") or text == (n.get("content-desc") or "")]
        if hit:
            x1, y1, x2, y2 = map(int, re.findall(r"\d+", hit[-1 if last else 0].get("bounds")))
            sh("input", "tap", (x1 + x2) // 2, (y1 + y2) // 2); time.sleep(wait)
            return True
        time.sleep(1)
    note("NAO ACHEI:", text); return False

def swipe(y1, y2, ms=300, wait=0.6): sh("input", "swipe", 540, y1, 540, y2, ms); time.sleep(wait)
def find(text, n=8):
    for _ in range(n):
        if any(text in (x.get("text") or "") for x in nodes()): return True
        swipe(1500, 700)
    return False
def back(): sh("input", "keyevent", 4); time.sleep(1.2)
def texts(n=8): return [x.get("text") for x in nodes() if x.get("text")][:n]

def launch():
    sh("am", "force-stop", PKG); sh("am", "start", "-n", f"{PKG}/com.moonlight.android.ui.MainActivity"); time.sleep(9)

def install(apk):
    adb("uninstall", PKG); note(apk, adb("install", "-r", apk).split()[-1:])
    for p in ("READ_MEDIA_AUDIO", "POST_NOTIFICATIONS"): sh("pm", "grant", PKG, f"android.permission.{p}")

def frames(label):
    d = sh("dumpsys", "gfxinfo", PKG)
    g = lambda k: (re.search(k + r"[^\d]*([\d.]+)", d) or [0, "?"])[1]
    note(f"  {label}: quadros={g('Total frames rendered')} engasgos={g('Janky frames')} p50={g('50th percentile')}ms p90={g('90th percentile')}ms p95={g('95th percentile')}ms")

def ui_time(label):
    """Tempo só da parte do app em cada quadro (entrada até entregar o desenho), sem a GPU simulada."""
    ms = []
    for l in sh("dumpsys", "gfxinfo", PKG, "framestats").splitlines():
        c = l.split(",")
        if len(c) > 15 and c[0] == "0":
            v = list(map(int, c[:-1])); ms.append((v[13] - v[5]) / 1e6)      # HandleInputStart -> SyncQueued
    ms = sorted(m for m in ms if 0 < m < 5000)
    if ms: note(f"  {label}: tela n={len(ms)} p50={ms[len(ms)//2]:.1f} p90={ms[int(len(ms)*.9)]:.1f} max={ms[-1]:.1f} soma={sum(ms):.0f}ms")

def trace(name, action):
    sh("am", "profile", "start", "--sampling", "500", PKG, f"/data/local/tmp/{name}.trace"); time.sleep(1); action()
    sh("am", "profile", "stop", PKG); time.sleep(4); adb("pull", f"/data/local/tmp/{name}.trace", f"{OUT}/{name}.trace")

def cpu():
    """Processador já gasto pela thread da tela, em ms: não depende da GPU simulada nem de quem mais usa a máquina."""
    pid = sh("pidof", PKG).strip()
    t = sh(f"cat /proc/{pid}/task/{pid}/schedstat").split()
    return int(t[0]) / 1e6 if t else 0

def measure(label):
    launch(); a = cpu()
    for i in range(5): sh("input", "tap", [335, 540, 745, 950, 130][i], 2210); time.sleep(1.5)
    b = cpu()
    for i in range(10): sh("input", "tap", [335, 540, 745, 950, 130][i % 5], 2210); time.sleep(1.2)
    c = cpu(); sh("input", "tap", 540, 2210); time.sleep(2); d = cpu()
    for _ in range(6): swipe(1600, 900, 150, .5); swipe(900, 1600, 150, .5)
    e = cpu()
    note(f"  {label}: abrir={a:.0f}ms 1a volta nas abas={b-a:.0f}ms 2 voltas={c-b:.0f}ms rolar filmes={e-d:.0f}ms")
    return b - a, c - b, e - d

def setup():
    launch(); sh("am", "start", "-a", "android.intent.action.VIEW", "-d", "stremio://v3-cinemeta.strem.io/manifest.json", PKG); time.sleep(3)
    tap("Adicionar"); time.sleep(8); launch(); tap("Filmes", last=True); time.sleep(6)

def perf(name):
    note("FLUIDEZ", name); launch()
    tap("Conta", last=True); find("Biblioteca do Mochy"); tap("Biblioteca do Mochy"); time.sleep(5)
    tap("Música", last=True); tap("Tocar tudo"); time.sleep(3); back()
    tap("Playlists"); tap("Magic"); time.sleep(3)
    sh("dumpsys", "gfxinfo", PKG, "reset")
    for _ in range(8): swipe(1500, 500, 120, 0.7)
    for _ in range(4): swipe(600, 1600, 120, 0.7)
    frames("rolar playlist com capas, tocando")
    back(); back(); time.sleep(1)
    xs = [130, 335, 540, 745, 950]
    sh("dumpsys", "gfxinfo", PKG, "reset")
    for i in range(15): sh("input", "tap", xs[i % 5], 2210); time.sleep(0.8)
    frames("trocar de aba")

sh("settings", "put", "global", "hide_error_dialogs", 1)
note("tela", sh("wm", "size").strip())
for _ in range(40):      # logo após ligar, o armazenamento ainda pode não estar montado
    sh("mkdir", "-p", "/sdcard/Music")
    for f in os.listdir("/tmp/mp3"): adb("push", f"/tmp/mp3/{f}", "/sdcard/Music/")
    if sh("ls", "/sdcard/Music").count(".mp3") >= 3: break
    time.sleep(3)
for i in range(12):
    sh("content", "call", "--uri", "content://media", "--method", "scan_volume", "--arg", "external_primary")
    time.sleep(3)
    q = sh("content", "query", "--uri", "content://media/external/audio/media", "--projection", "title:duration:is_music")
    if q.count("Row:") >= 3: break
note("midia:", i, q.strip()[:300], sh("ls", "/sdcard/Music").split("\n"))
def films(name):
    """Filmes: fluidez com capas e o defeito das cópias em "Continuar assistindo"."""
    launch()
    sh("am", "start", "-a", "android.intent.action.VIEW", "-d", "stremio://v3-cinemeta.strem.io/manifest.json", PKG); time.sleep(3)
    tap("Adicionar"); time.sleep(8); launch(); tap("Filmes", last=True); time.sleep(8)
    sh("dumpsys", "gfxinfo", PKG, "reset")
    for _ in range(5):
        for y in (1200, 1900): sh("input", "swipe", 900, y, 150, y, 120); time.sleep(.6)
        swipe(1600, 900, 150, .6)
    for _ in range(5): swipe(800, 1600, 150, .5)
    frames("rolar pôsteres")
    xs = [130, 335, 540, 745, 950]; sh("dumpsys", "gfxinfo", PKG, "reset")
    for i in range(15): sh("input", "tap", xs[i % 5], 2210); time.sleep(0.8)
    frames("trocar de aba, com catálogos")
    sh("am", "force-stop", PKG); adb("root"); time.sleep(4); adb("wait-for-device")
    db = f"/data/data/{PKG}/databases/moonlight.db"
    for n in (1, 2, 3):
        note("  sqlite:", sh("sqlite3", db, f"'insert into library_item(id,type,name,poster,videoId,season,episode,positionMs,durationMs,updatedAt,isFavorite) values(\"tt9\",\"movie\",\"Teste\",\"\",\"\",0,0,{n}000,90000,{n},0)'").strip() or "ok")
    sh(f"chown $(stat -c %u:%g {db}) {db}*; restorecon {db}*")
    adb("logcat", "-c"); launch(); tap("Filmes", last=True); time.sleep(5)
    note(f"  CRASH DO FILME em {name}:", "SIM" if "FATAL EXCEPTION" in adb("logcat", "-d") else "nao", texts(12))
    adb("logcat", "-c")

def dexopt(label): note(f"  {label}:", [l.strip() for l in sh("dumpsys", "package", "dexopt").split(f"[{PKG}]")[-1].splitlines()[:6] if "status" in l or "path" in l])

if "[otimizar]" in subprocess.run(["git", "log", "-1", "--format=%B"], capture_output=True, text=True).stdout:
    # Caminho de quem baixou pelo navegador: aviso do app, reinstalação já compilada e depois uma versão nova.
    import json, shutil
    shutil.copy(NEW, "/tmp/dm/Moonlight.apk"); base = "http://10.0.2.2:8000/"
    ver = re.search(r'versionName = "(.*)"', open("android/app/build.gradle.kts").read())[1]
    def publish(v): open("/tmp/dm/releases.json", "w").write(json.dumps([{"tag_name": "v" + v, "draft": False, "prerelease": False, "body": "- Nota de teste",
        "assets": [{"name": n, "browser_download_url": base + n} for n in ("Moonlight.apk", "Moonlight-28.dm", "Moonlight-31.dm")]}]))
    web = subprocess.Popen(["python3", "-m", "http.server", "8000", "--directory", "/tmp/dm"], stdout=subprocess.DEVNULL, stderr=open("/tmp/out/web.txt", "w"))
    def confirm(name):
        time.sleep(10); shot(name); note("sistema:", texts(12))
        for t in ("Update", "Install"):
            hit = [n for n in nodes() if (n.get("text") or "") == t]
            if hit:
                x1, y1, x2, y2 = map(int, re.findall(r"\d+", hit[0].get("bounds"))); sh("input", "tap", (x1 + x2) // 2, (y1 + y2) // 2); break
        time.sleep(25)
    publish(ver); install(NEW); dexopt("baixado pelo navegador"); sh("appops", "set", PKG, "REQUEST_INSTALL_PACKAGES", "allow")
    launch(); time.sleep(12); shot("30_aviso"); note("aviso:", texts(12)); tap("Otimizar"); confirm("31_sistema"); dexopt("depois de otimizar")
    launch(); time.sleep(12); shot("32_reaberto"); note("reaberto, sem aviso:", texts(6))
    sh("cmd", "package", "compile", "-m", "verify", "-f", PKG); publish("99.99")
    launch(); time.sleep(12); shot("33_versao_nova"); note("versao nova:", texts(12)); tap("Atualizar"); confirm("34_sistema"); dexopt("depois de atualizar")
    launch(); tap("Depois", tries=2); tap("Conta", last=True); find("Atualizar o Moonlight"); shot("35_conta"); note("conta:", texts(40)[-14:])
    note(adb("logcat", "-d", "-s", "AppUpdate", "AndroidRuntime")[-1500:]); web.kill(); raise SystemExit

def add_links(links, n):
    launch(); tap("Filmes", last=True); tap("Fontes") if any("Fontes" == (x.get("text") or "") for x in nodes()) else tap("Adicionar fonte")
    tap("Links dos addons")
    for l in links: sh("input", "text", l); sh("input", "keyevent", 66); time.sleep(3)
    time.sleep(8); back(); tap(f"Adicionar {n}" if n > 1 else "Adicionar"); time.sleep(35)

def cinema(label):
    """Aba Filmes com os addons de verdade: processador da tela e memória, da abertura ao fim das prateleiras."""
    for i in range(2):
        # Rodada 0 sem nada guardado, como depois de instalar um addon; rodada 1 com os catálogos já no aparelho.
        if i == 0: sh("am", "force-stop", PKG); sh(f"rm -rf /data/data/{PKG}/cache/catalogs /data/data/{PKG}/cache/image_cache")
        adb("logcat", "-c"); launch(); sh("dumpsys", "gfxinfo", PKG, "reset"); a = cpu(); sh("input", "tap", 540, 2210); time.sleep(12); b = cpu(); ui_time(f"{label} {i} abrindo")
        for _ in range(14): swipe(1700, 700, 200, .5)
        c = cpu()
        for _ in range(14): swipe(700, 1700, 200, .5)
        d = cpu(); mem = re.search(r"TOTAL PSS:\s+(\d+)", sh("dumpsys", "meminfo", PKG))
        note(f"  {label} {i}: abrir a aba={b-a:.0f}ms descer={c-b:.0f}ms voltar={d-c:.0f}ms memoria={int(mem[1])//1024 if mem else '?'}MB crash={'FATAL EXCEPTION' in adb('logcat', '-d')}")

if "[tela]" in subprocess.run(["git", "log", "-1", "--format=%B"], capture_output=True, text=True).stdout:
    import json
    base = "http://10.0.2.2:8000"
    LINKS = LINKS[:2] + LINKS[3:]     # streaming-catalogs é longo e o teclado do emulador corta
    os.makedirs("/tmp/web/catalog/movie", exist_ok=True); os.makedirs("/tmp/web/stream/movie", exist_ok=True)
    json.dump({"id": "teste", "version": "1.0.0", "name": "Addon de teste", "types": ["movie"], "resources": ["catalog", "stream"], "catalogs": [{"type": "movie", "id": "t", "name": "Prateleira de teste"}]}, open("/tmp/web/manifest.json", "w"))
    json.dump({"metas": [{"id": "tt0000001", "type": "movie", "name": "Filme de teste"}]}, open("/tmp/web/catalog/movie/t.json", "w"))
    json.dump({"streams": [{"name": "Direto", "url": base + "/filme.mp4"}]}, open("/tmp/web/stream/movie/tt0000001.json", "w"))
    web = subprocess.Popen(["python3", "-m", "http.server", "8000", "--directory", "/tmp/web"], stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
    if "[tv]" in subprocess.run(["git", "log", "-1", "--format=%B"], capture_output=True, text=True).stdout:
        # Só o vídeo e a folha da TV. Toques por posição: com vídeo rodando o uiautomator não enxerga a tela.
        install(NEW); launch(); tap("Depois", tries=2); add_links([base + "/manifest.json"], 1); launch(); tap("Depois", tries=1); tap("Filmes", last=True); time.sleep(4)
        tap("Filme de teste"); time.sleep(4); tap("Assistir"); time.sleep(6); tap("Direto"); time.sleep(3); adb("logcat", "-c")
        sh("input", "tap", 974, 212); time.sleep(4); shot("63_tv"); note("tv:", texts(12)); sh("input", "tap", 540, 600); time.sleep(3); shot("64_volta")
        sh("input", "tap", 974, 212); time.sleep(3); shot("65_tv"); tap("Espelhar a tela"); time.sleep(4); shot("66_espelhar"); note("espelhar:", texts(10)); back(); time.sleep(2); shot("67_volta"); back(); time.sleep(3); shot("68_sair")
        note("app vivo:", sh("pidof", PKG).strip(), [l[-200:] for l in adb("logcat", "-d").splitlines() if "AndroidRuntime" in l and PKG in l][:4]); web.kill(); raise SystemExit
    adb("root"); time.sleep(4); adb("wait-for-device")
    install("/tmp/old.apk"); add_links(LINKS, len(LINKS)); note("fontes:", texts(30)); cinema("01.90, seus addons")
    # Atualização por cima: a playlist criada na versão antiga tem que continuar.
    sh("am", "force-stop", PKG); db = f"/data/data/{PKG}/databases/moonlight.db"
    def sql(q): return sh("sqlite3", db, f"'{q}'").strip()
    sql('insert into playlist(name,createdAt) values("Minha playlist",1)')
    for i, (t, a) in enumerate((("Yellow", "Coldplay"), ("Sparks", "Coldplay"), ("Fix You", "Coldplay"), ("Halo", "Outro"))):
        sql(f'insert into playlist_item(playlistId,title,artist,uri,albumArtUri,position,addedAt) values(1,"{t}","{a}","youtube:abc{i}","https://picsum.photos/seed/{i}/400",{i},{i})')
    sh(f"chown $(stat -c %u:%g {db}) {db}*; restorecon {db}*")
    note("atualizar por cima:", adb("install", "-r", NEW).split()[-1:]); cinema("nova, seus addons")
    dexopt("antes"); sh("appops", "set", PKG, "REQUEST_INSTALL_PACKAGES", "allow"); launch(); time.sleep(12); shot("39_otimizar"); note("aviso:", texts(6)); tap("Otimizar"); time.sleep(8); note("sistema:", texts(6)); tap("Update"); time.sleep(25); dexopt("depois"); cinema("nova otimizada, seus addons")
    launch(); tap("Filmes", last=True); time.sleep(8); shot("40_filmes"); swipe(1800, 500); time.sleep(4); shot("41_filmes")
    tap("Buscar em Filmes") if any("Buscar em Filmes" in (x.get("text") or "") for x in nodes()) else (swipe(700, 1900), swipe(700, 1900), tap("Buscar em Filmes"))
    sh("input", "text", "matrix"); time.sleep(8); back(); shot("42_busca"); note("busca:", texts(20))
    launch(); tap("Playlists"); time.sleep(2); shot("43_playlists"); note("playlists:", texts(10)); tap("Minha playlist"); time.sleep(4); shot("44_playlist"); note("playlist:", texts(20))
    tap("Organizar"); shot("45_organizar")
    launch(); tap("Buscar", last=True); tap("Música, artista ou link"); sh("input", "text", "parachutes%scoldplay"); sh("input", "keyevent", 66); time.sleep(9); tap("Ver artista"); time.sleep(6)
    for _ in range(3):
        if any(x.get("text") == "Parachutes" for x in nodes()): break
        swipe(1600, 900)
    tap("Moon Music") if any(x.get("text") == "Moon Music" for x in nodes()) else sh("input", "tap", 250, 1400); time.sleep(7); shot("46_album"); note("album:", texts(12))
    launch(); tap("Primeira Volta"); time.sleep(3); back(); tap("Conta", last=True); time.sleep(1); shot("47_conta"); swipe(1700, 500); shot("48_conta"); swipe(500, 1800); swipe(500, 1800)
    tap("Tema, barra e abertura"); time.sleep(1); shot("49_aparencia"); tap("Líquida"); time.sleep(2); shot("50_liquida")
    tap("Buscar", last=True); tap("Música", last=True); time.sleep(2); swipe(1500, 1100); shot("51_liquida_musica")
    tap("Filmes", last=True); time.sleep(5); swipe(1700, 700); time.sleep(3); shot("52_liquida_filmes"); cinema("nova, barra liquida")
    launch(); tap("Conta", last=True); tap("Tema, barra e abertura"); tap("Escuro"); tap("Filmes", last=True); time.sleep(5); swipe(1700, 700); time.sleep(3); shot("53_liquida_escuro")
    tap("Conta", last=True); time.sleep(1); shot("54_conta_escuro")
    tap("Normal") or (tap("Tema, barra e abertura"), tap("Normal")); time.sleep(1); shot("55_normal")
    adb("logcat", "-c"); add_links([base + "/manifest.json"], 1); launch(); tap("Filmes", last=True); time.sleep(4)
    for _ in range(40):
        if any("Filme de teste" == (x.get("text") or "") for x in nodes()): break
        swipe(1700, 900, 250, .4)
    tap("Filme de teste"); time.sleep(4); tap("Assistir"); time.sleep(6); shot("60_opcoes"); tap("Direto"); time.sleep(8); shot("61_video"); sh("input", "tap", 540, 1200); time.sleep(1); shot("62_controles")
    sh("input", "tap", 540, 1200) if not any("Ver na TV" == (x.get("content-desc") or "") for x in nodes()) else None
    tap("Ver na TV"); time.sleep(3); shot("63_tv"); note("tv:", texts(12)); back(); time.sleep(8); back(); time.sleep(1)
    launch(); tap("Filmes", last=True); time.sleep(5); shot("64_continuar"); note("continuar:", texts(12))
    raw = adb("logcat", "-d"); note("CRASH " + raw[raw.find("FATAL EXCEPTION"):][:1800] if "FATAL EXCEPTION" in raw else "sem crash"); web.kill(); raise SystemExit

if "[gosto]" in subprocess.run(["git", "log", "-1", "--format=%B"], capture_output=True, text=True).stdout:
    import json as J, urllib.request, urllib.parse
    def web(u):
        try: return J.load(urllib.request.urlopen(urllib.request.Request(u, headers={"User-Agent": "Moonlight/1.0"}), timeout=20))
        except Exception as e: return {"erro": str(e)}
    for q in ("Tim Bernardes", "O Terno", "Rubel", "Marisa Monte", "Alee", "Matuê", "Liniker", "Coldplay", "Jorge e Mateus", "Djavan"):
        r = web("https://itunes.apple.com/search?" + urllib.parse.urlencode(dict(term=q, entity="musicVideo", country="BR", limit=25)))
        note("clipes", q, len(r.get("results", [])), sum(1 for x in r.get("results", []) if x.get("artistName") == q), r.get("erro"))
    r = web("https://api.stats.fm/api/v1/users/martijn/top/tracks?range=lifetime&limit=2"); it = (r.get("items") or [{}])[0]
    note("stats.fm", list(r), list(it), list((it.get("track") or {})), r.get("erro"))
    adb("root"); time.sleep(4); adb("wait-for-device"); install(NEW); launch(); time.sleep(4); tap("Depois", tries=1); setup(); sh("am", "force-stop", PKG); time.sleep(1)
    now = int(time.time() * 1000); D = f"/data/data/{PKG}/databases/moonlight.db"; rows = []
    for i, (t, a) in enumerate([("Recomeçar", "Tim Bernardes"), ("Tanto Faz", "Tim Bernardes"), ("Quando Bate Aquela Saudade", "Rubel"), ("Volta e Meia", "O Terno"), ("Ainda Bem", "Marisa Monte"), ("Baby 95", "Liniker"), ("Oceano", "Djavan"), ("Yellow", "Coldplay"), ("Fix You", "Coldplay"), ("Partilhar", "Rubel")]):
        for k in range(3): rows.append(f"INSERT INTO music_history_entry(title,artist,uri,playedAt,listenedMs) VALUES('{t}','{a}','ytmatch:{urllib.parse.quote(t + ' ' + a)}',{now - (i * 3 + k) * 3600000 * 9},180000);")
    for i, (d, n) in enumerate([("tt0816692", "Interstellar"), ("tt1375666", "Inception"), ("tt0133093", "The Matrix")]):
        rows.append(f"INSERT INTO library_item(id,type,name,poster,videoId,season,episode,positionMs,durationMs,updatedAt,isFavorite) VALUES('{d}','movie','{n}','https://images.metahub.space/poster/medium/{d}/img','{d}',0,0,9500,10000,{now - i * 1000},0);")
    open("/tmp/g.sql", "w").write("\n".join(rows)); adb("push", "/tmp/g.sql", "/data/local/tmp/g.sql")
    note("banco:", sh(f"sqlite3 {D} < /data/local/tmp/g.sql; sqlite3 {D} 'select count(*) from music_history_entry; select count(*) from library_item'")); sh(f"chown $(stat -c %u:%g /data/data/{PKG}) {D}*"); sh(f"restorecon -R /data/data/{PKG}/databases")
    for k in ("window_animation_scale", "transition_animation_scale", "animator_duration_scale"): sh("settings", "put", "global", k, 1)
    sh("svc", "wifi", "enable"); adb("logcat", "-c"); launch(); time.sleep(25); shot("1_musica"); note("musica:", texts(40))
    tap("Para você"); time.sleep(4); shot("2_para_voce"); note("para voce:", texts(50)); swipe(1900, 500); swipe(1900, 500); swipe(1900, 500); time.sleep(1); shot("3_para_voce_fim"); note(texts(50))
    launch(); tap("Música", last=True); find("Feitas para você"); 
    for n in nodes():
        if (n.get("text") or "").startswith("Mix "): note("abrindo", n.get("text")); tap(n.get("text")); break
    time.sleep(3); shot("4_mix"); swipe(1900, 500); time.sleep(1); note("mix:", texts(40)); back()
    launch(); tap("Música", last=True); swipe(600, 1900); swipe(600, 1900); tap("Aleatório"); time.sleep(9); shot("5_player_clipe"); note("player:", texts(12)); time.sleep(4); shot("6_player_clipe2"); swipe(1900, 500); swipe(1900, 700); time.sleep(2); shot("7_fila"); note("fila:", texts(40)); back()
    launch(); tap("Filmes", last=True); time.sleep(16); shot("8_filmes"); swipe(1700, 700); time.sleep(3); shot("9_filmes2"); note("filmes:", texts(50))
    launch(); tap("Conta", last=True); find("stats.fm"); tap("stats.fm"); time.sleep(2); f = [n for n in nodes() if n.get("class") == "android.widget.EditText"]
    if f: x1, y1, x2, y2 = map(int, re.findall(r"\d+", f[0].get("bounds"))); sh("input", "tap", (x1 + x2) // 2, (y1 + y2) // 2); sh("input", "text", "stats.fm/martijn"); back(); tap("Ligar", last=True); time.sleep(9); shot("10_statsfm"); note("statsfm linhas:", len(texts(60)))
    launch(); tap("Música", last=True); tap("Para você"); tap("Outras"); time.sleep(20); swipe(1900, 400); swipe(1900, 400); swipe(1900, 400); time.sleep(1); shot("11_fontes"); note("fontes:", texts(60)[-10:])
    raw = adb("logcat", "-d"); i = raw.find("FATAL EXCEPTION"); note("CAIU" if i > 0 else "sem quedas", raw[i:i + 3000] if i > 0 else ""); note([l[31:300] for l in raw.splitlines() if re.search(r"Moonlight|ClipView", l)][:15])
    raise SystemExit

if "[caos]" in subprocess.run(["git", "log", "-1", "--format=%B"], capture_output=True, text=True).stdout:
    # Com as animações LIGADAS (o emulador vem com elas desligadas): dedo nervoso na barra, no player e em tudo.
    adb("root"); time.sleep(4); adb("wait-for-device")
    def dead(tag):
        raw = adb("logcat", "-d"); bad = [l for l in raw.splitlines() if "FATAL EXCEPTION" in l or f"ANR in {PKG}" in l or ("Fatal signal" in l)]
        adb("logcat", "-c")
        if bad:
            i = raw.find("FATAL EXCEPTION"); i = i if i > 0 else raw.find("Fatal signal"); note("CAIU", tag, bad[:2]); note(raw[i:i + 3500])
        return bool(bad)
    def busy_queue():
        d = sh("dumpsys", "media_session"); m = re.search(PKG + r".*?(state=PlaybackState.*?)\n.*?(description=[^\n]*)", d, re.S); note("  sessao:", m.groups() if m else "-")
    def clean():
        for p in (PKG, "com.android.settings", "com.google.android.googlequicksearchbox"): sh("am", "force-stop", p)
        sh("cmd", "statusbar", "collapse"); launch(); time.sleep(3)
        for b in ("Depois", "Fechar"): tap(b, tries=1)
        time.sleep(1)
    def tapfield():
        f = [n for n in nodes() if n.get("class") == "android.widget.EditText"]
        if f: x1, y1, x2, y2 = map(int, re.findall(r"\d+", f[0].get("bounds"))); sh("input", "tap", (x1 + x2) // 2, (y1 + y2) // 2); time.sleep(1)
        else: note("sem campo de busca")
    def song(tag):
        launch(); tap("Buscar", last=True); time.sleep(2); tapfield(); sh("input", "text", "recomecar%stim%sbernardes"); sh("input", "keyevent", 66); time.sleep(9); adb("logcat", "-c")
        if tap("Recomeçar", tries=3): time.sleep(20); shot("tocando_" + tag); busy_queue(); note(tag, "tempo:", [t for t in texts(40) if re.fullmatch(r"\d+:\d\d", t)])
        note(tag, "erros:", [l[30:330] for l in adb("logcat", "-d").splitlines() if re.search(r"Playback error|Caused by|IOException|Moonlight", l)][:14])
    if "[audio]" in subprocess.run(["git", "log", "-1", "--format=%B"], capture_output=True, text=True).stdout:
        install(NEW); clean(); song("nova")
        swipe(1900, 500); swipe(1900, 700); time.sleep(2); shot("vibe"); note("vibe sozinha:", texts(40))
    # O que mudou nesta versão, primeiro
    install(NEW); clean(); adb("logcat", "-c")
    tap("Música", last=True); tap("Música", last=True); shot("musica"); note(texts(30))
    if tap("Sua retrospectiva", tries=2): shot("retrospectiva"); note("recap:", texts(12)); dead("retrospectiva"); back()
    tap("Conta", last=True); find("Baixados"); tap("Baixados"); time.sleep(2); shot("baixados"); dead("baixados"); back(); tap("Música", last=True)
    launch(); tap("Música", last=True); tap("Embaralhar"); time.sleep(4); swipe(1900, 500); swipe(1900, 700); shot("fila"); note("fila:", texts(40)); back(); time.sleep(1); shot("volta")
    launch(); tap("Buscar", last=True); time.sleep(2); note("tela busca:", texts(12)); tapfield(); sh("input", "text", "recomecar%stim%sbernardes"); sh("input", "keyevent", 66); time.sleep(9); shot("busca"); note(texts(20))
    if tap("Recomeçar", tries=3): time.sleep(14); shot("tocando"); swipe(1900, 500); swipe(1900, 700); time.sleep(2); shot("vibe"); note("vibe:", texts(40)); busy_queue()
    sh("am", "crash", PKG); time.sleep(3); launch(); time.sleep(4); shot("aviso"); note("aviso:", texts(14)); note("fim", dead("fim"))
    if "[rapido]" in subprocess.run(["git", "log", "-1", "--format=%B"], capture_output=True, text=True).stdout: raise SystemExit
    for apk, name in ((NEW, "nova"),):
        if not os.path.exists(apk): continue
        for k in ("window_animation_scale", "transition_animation_scale", "animator_duration_scale"): sh("settings", "put", "global", k, 1)
        install(apk); clean(); setup(); adb("logcat", "-c"); clean()
        for glass in ("Líquida", "Desfocada"):
            launch(); tap("Conta", last=True); find("Tema, barra e abertura"); tap("Tema, barra e abertura"); time.sleep(1); find(glass); tap(glass); back()
            tap("Música", last=True); find("Primeira Volta"); tap("Primeira Volta"); time.sleep(3)
            for style in range(3):
                tap("Estilo do player", tries=1); swipe(1500, 600)
                for b in (("Fina", "Grossa", "Onda")[style],): tap(b, tries=1)
                back(); w = [n for n in nodes() if n.get("content-desc") == "Posição da música"]
                if w:
                    x1, y1, x2, y2 = map(int, re.findall(r"\d+", w[0].get("bounds"))); y = (y1 + y2) // 2
                    for i in range(14): sh("input", "swipe", x1 + 20 + (i * 137) % 700, y, x2 - 20 - (i * 91) % 700, y, 180)
                    sh("input", "swipe", x1 + 20, y, x2 + 60, y, 300); sh("input", "swipe", x2 - 20, y, x1 - 40, y, 300)
                else: note("sem barra de posicao")
                dead(f"{name} {glass} posicao {style}")
            back(); time.sleep(1)
            for i in range(40): sh("input", "swipe", 130 + 200 * (i % 5), 2230, 950 - 200 * (i % 4), 2230, 90 + 40 * (i % 5))
            for i in range(60): sh("input", "tap", 130 + 200 * ((i * 3) % 5), 2230)
            time.sleep(2); dead(f"{name} {glass} barra")
        for seed in (7, 21, 99, 5, 1234):
            clean(); out = adb("shell", "monkey", "-p", PKG, "-s", str(seed), "--throttle", "60", "--pct-syskeys", "0", "--pct-appswitch", "0", "--pct-anyevent", "0", "--pct-touch", "45", "--pct-motion", "40", "--pct-nav", "0", "--pct-majornav", "0", "--pct-trackball", "0", "--pct-pinchzoom", "15", "--ignore-security-exceptions", "1500")
            note(name, "macaco", seed, out.strip().splitlines()[-1:] , "CAIU" if dead(f"{name} macaco {seed}") else "ok")
    raise SystemExit

if "[queda]" in subprocess.run(["git", "log", "-1", "--format=%B"], capture_output=True, text=True).stdout:
    # O que ficou registrado de uma queda na versão antiga aparece na nova; e a barra se acalma sozinha.
    adb("root"); time.sleep(4); adb("wait-for-device")
    def bar(): return [n.get("text") for n in nodes() if "barra " in (n.get("text") or "")]
    def conta(name):
        launch(); tap('Depois', tries=1); launch(); tap("Conta", last=True); time.sleep(1); note(name, bar()); find("Aplicativo"); swipe(1500, 900); shot(name); note([t for t in texts(60) if "fechou" in t or "segurança" in t or "copiar" in t])
        note("  registro:", sh(f"cat /data/data/{PKG}/files/queda.txt")[:1500])
    install("/tmp/ultima.apk"); launch(); tap("Depois", tries=2); sh("input", "swipe", 130, 2230, 950, 2230, 300); sh("kill", "-SEGV", sh("pidof", PKG).strip()); time.sleep(4)
    note("por cima:", adb("install", "-r", NEW).split()[-1:]); note(re.findall(r"reason=.*|status=.*", sh("dumpsys", "activity", "exit-info", PKG))[:4]); conta("queda_antiga"); tap("O app fechou sozinho"); note("depois de copiar:", [t for t in texts(60) if "fechou" in t])
    launch(); tap("Conta", last=True); tap("Tema, barra e abertura"); tap("Desfocada"); back()
    launch(); sh("input", "swipe", 130, 2230, 950, 2230, 300); time.sleep(1); sh("am", "crash", PKG); time.sleep(4); conta("queda_nova")
    launch(); tap("Conta", last=True); tap("Tema, barra e abertura"); tap("Líquida"); launch(); sh("input", "swipe", 130, 2230, 750, 2230, 400); time.sleep(2); shot("liquida"); raise SystemExit

if "[barra]" in subprocess.run(["git", "log", "-1", "--format=%B"], capture_output=True, text=True).stdout:
    # Maltrata a barra de baixo nos três materiais, na versão entregue antes e na nova.
    def mem(): return (re.search(r"TOTAL PSS:\s+(\d+)", sh("dumpsys", "meminfo", PKG)) or [0, "0"])[1]
    def dead():
        raw = adb("logcat", "-d"); bad = [l for l in raw.splitlines() if "FATAL EXCEPTION" in l or f"ANR in {PKG}" in l or "Fatal signal" in l]
        if bad:
            i = raw.find("FATAL EXCEPTION"); note("CAIU", bad[:3], raw[i:i + 2500] if i > 0 else "")
        return bool(bad)
    def bully(tag):
        pid = sh("pidof", PKG).strip(); m0 = mem(); c0 = cpu(); sh("dumpsys", "gfxinfo", PKG, "reset")
        for i in range(12):
            sh("input", "swipe", *((130, 2230, 950, 2230, 900) if i % 2 == 0 else (950, 2230, 130, 2230, 900)))
        sh("input", "motionevent", "DOWN", 130, 2230)
        for k in range(80): sh("input", "motionevent", "MOVE", 130 + (k * 97) % 830, 2230)
        if tag.startswith("nova"): shot(tag.replace(" ", "_"))
        sh("input", "motionevent", "UP", 130, 2230); time.sleep(2)
        for i in range(20): sh("input", "swipe", 130 + 200 * (i % 5), 2230, 950 - 200 * (i % 5), 2230, 120)
        time.sleep(3); note(f"{tag}: memoria {m0} -> {mem()} KB, processador {cpu() - c0:.0f} ms, vivo={sh('pidof', PKG).strip() == pid}"); frames(tag); dead(); adb("logcat", "-c")
    # Celular de verdade: 700 músicas com capas já guardadas e várias fontes de filmes.
    adb("root"); time.sleep(4); adb("wait-for-device")
    os.makedirs("/tmp/muitas/Music/Muitas", exist_ok=True)
    for i in range(700):
        subprocess.run(["ffmpeg", "-loglevel", "error", "-y", "-i", "/tmp/base.mp3", "-c", "copy", "-metadata", f"title=Faixa numero {i}", "-metadata", f"artist=Banda {i % 40}", "-metadata", f"album=Disco {i % 60}", f"/tmp/muitas/Music/Muitas/f{i}.mp3"])
    adb("push", "/tmp/muitas/Music/Muitas", "/sdcard/Music/"); sh("content", "call", "--uri", "content://media", "--method", "scan_volume", "--arg", "external_primary"); time.sleep(10)
    capas = "<map>" + "".join(f'<string name="Faixa numero {i}|Banda {i % 40}">https://picsum.photos/seed/{i}/500/500</string>' for i in range(700)) + "</map>"
    open("/tmp/capas.xml", "w").write("<?xml version='1.0' encoding='utf-8' standalone='yes' ?>\n" + capas)
    def cheio():
        launch(); tap("Depois", tries=2)
        for l in ("v3-cinemeta.strem.io/manifest.json", "7a82163c306e-stremio-netflix-catalog-addon.baby-beamup.club/manifest.json", "stremio.fenixflix.com/manifest.json"):
            sh("am", "start", "-a", "android.intent.action.VIEW", "-d", "stremio://" + l, PKG); time.sleep(3); tap("Adicionar"); time.sleep(8)
        note("fontes:", texts(20)); sh("am", "force-stop", PKG); d = f"/data/data/{PKG}/shared_prefs"
        adb("push", "/tmp/capas.xml", d + "/capas.xml"); sh(f"chown $(stat -c %u:%g {d}) {d}/capas.xml; chmod 660 {d}/capas.xml; restorecon {d}/capas.xml")
        launch(); tap("Filmes", last=True); time.sleep(8); swipe(1500, 700); shot("filmes_cheio"); tap("Séries", last=True); time.sleep(6)
    def na_hora(tag):
        """Abre e já mexe na barra, como quem tem pressa."""
        sh("am", "force-stop", PKG); adb("logcat", "-c"); sh("am", "start", "-n", f"{PKG}/com.moonlight.android.ui.MainActivity"); time.sleep(3.5); c0 = cpu()
        for i in range(25): sh("input", "swipe", 130 + 200 * (i % 5), 2230, 950 - 200 * (i % 4), 2230, 250)
        time.sleep(6); t = adb("logcat", "-d", "-s", "Choreographer"); note(f"{tag} logo ao abrir: processador {cpu() - c0:.0f} ms, maior engasgo {max([0] + [int(x) for x in re.findall(r'Skipped (\d+) frames', t)])} quadros", mem(), dead())
    for apk, name in (("/tmp/ultima.apk", "antes"), (NEW, "nova")):
        if not os.path.exists(apk): continue
        install(apk); cheio(); na_hora(name); na_hora(name); adb("logcat", "-c"); launch(); tap("Embaralhar"); time.sleep(3); back()
        for glass in ("Desfocada", "Líquida", "Normal"):
            launch(); tap("Conta", last=True); find("Tema, barra e abertura"); tap("Tema, barra e abertura"); time.sleep(1); find(glass)
            if not tap(glass): note(texts(40))
            note(name, glass, dead()); back(); tap("Filmes", last=True); time.sleep(4); bully(f"{name} {glass}")
        na_hora(name)
        # trocar de material sem parar
        launch(); tap("Conta", last=True); find("Tema, barra e abertura"); tap("Tema, barra e abertura"); time.sleep(1); find("Líquida")
        for i in range(8):
            for g in ("Líquida", "Desfocada", "Normal"): tap(g, tries=1, wait=.2)
        if name == "nova": shot("aparencia")
        note(name, "trocas:", "caiu" if dead() else "ok", mem())
    launch(); tap("Conta", last=True); find("Biblioteca do Mochy"); shot("conta"); note("fim", dead()); raise SystemExit

if "[arrastar]" in subprocess.run(["git", "log", "-1", "--format=%B"], capture_output=True, text=True).stdout:
    adb("root"); time.sleep(4); adb("wait-for-device"); install("/tmp/old.apk"); launch(); time.sleep(4); sh("am", "force-stop", PKG)
    db = f"/data/data/{PKG}/databases/moonlight.db"
    def sql(q): return sh("sqlite3", db, f"'{q}'").strip()
    sql('insert into playlist(name,createdAt) values("Minha playlist",1)')
    for i in range(5): sql(f'insert into playlist_item(playlistId,title,artist,uri,position,addedAt) values(1,"Faixa {i}","Banda","youtube:abc{i}",{i},{i})')
    sh(f"chown $(stat -c %u:%g {db}) {db}*; restorecon {db}*"); note("por cima:", adb("install", "-r", NEW).split()[-1:]); adb("logcat", "-c"); launch(); tap("Depois", tries=2)
    tap("Playlists"); time.sleep(2); tap("Minha playlist"); time.sleep(3); shot("01_playlist"); note("antes:", texts(16))
    def drag(name, x1, x2, hold=False):
        b = [n for n in nodes() if n.get("text") == name]
        if not b: note("SEM", name); return
        y = int(re.findall(r"\d+", b[0].get("bounds"))[1]) + 30
        if hold:
            sh("input", "motionevent", "DOWN", x1, y)
            for k in range(1, 6): sh("input", "motionevent", "MOVE", x1 + (x2 - x1) * k // 5, y)
            time.sleep(1); shot(hold); sh("input", "motionevent", "UP", x2, y)
        else: sh("input", "swipe", x1, y, x2, y, 350)
        time.sleep(1.5)
    drag("Faixa 1", 850, 150, "02_tirar"); shot("03_tirou"); note("tirou:", texts(16)); tap("Desfazer"); time.sleep(1); note("desfez:", texts(16))
    drag("Faixa 2", 850, 150); time.sleep(6); note("banco:", sql("select title,synced from playlist_item"), sql("pragma user_version"))
    launch(); swipe(1700, 700); tap("Primeira Volta"); time.sleep(4); back(); time.sleep(1)
    drag("Rastro", 250, 900, "04_fila"); shot("05_na_fila"); time.sleep(1)
    note("fila:", re.findall(r"size=\d+|description=[^,]*", sh("dumpsys", "media_session"))[:6]); tap("Primeira Volta"); time.sleep(3); swipe(1800, 500); shot("06_player"); note("player:", texts(24))
    def state(): return re.findall(r"state=PlaybackState \{state=[^,]*, position=\d+", sh("dumpsys", "media_session"))[:1]
    launch(); swipe(700, 1700); tap("Primeira Volta"); time.sleep(3); back(); time.sleep(1)
    adb("logcat", "-c"); vol = subprocess.Popen(["adb", "logcat", "-s", "Fade"], stdout=subprocess.PIPE, text=True)
    n = [x for x in nodes() if x.get("content-desc") == "Pausar"]
    if n:
        x1, y1, x2, y2 = map(int, re.findall(r"\d+", n[0].get("bounds"))); X, Y = (x1 + x2) // 2, (y1 + y2) // 2
        note("tocando", state()); sh("input", "tap", X, Y); note("logo apos pausar", state()); time.sleep(1.5); note("pausada", state(), [x.get("content-desc") for x in nodes() if x.get("content-desc") in ("Pausar", "Tocar")])
        sh("input", "tap", X, Y); time.sleep(1.5); note("voltou", state(), [x.get("content-desc") for x in nodes() if x.get("content-desc") in ("Pausar", "Tocar")])
        sh("input", "tap", X, Y); sh("input", "tap", X, Y); time.sleep(1.5); note("toque duplo", state(), [x.get("content-desc") for x in nodes() if x.get("content-desc") in ("Pausar", "Tocar")])
    vol.kill()
    sh("input", "motionevent", "DOWN", 130, 2230)
    for k in range(1, 9): sh("input", "motionevent", "MOVE", 130 + 65 * k, 2230)
    time.sleep(.6); shot("07_barra"); sh("input", "motionevent", "UP", 650, 2230); time.sleep(2); shot("08_soltou"); note("aba:", texts(4))
    launch(); tap("Conta", last=True); time.sleep(1); swipe(1500, 900); tap("Som") or tap("Equalizador"); time.sleep(2); shot("09_som"); note("som:", texts(30)); tap("Ajustar para mim"); time.sleep(4); shot("10_auto"); note("auto:", texts(8)); tap("Escolher meu fone na lista"); time.sleep(6); tap("Marca e modelo do fone"); sh("input", "text", "akg%sk371"); time.sleep(2); shot("11_lista"); sh("input", "keyevent", 4); tap("AKG K371"); time.sleep(4); shot("12_fone"); note("fone:", texts(8)); swipe(1800, 500); shot("13_onda"); tap("Barras"); time.sleep(1); shot("14_barras")
    raw = adb("logcat", "-d"); note("CRASH " + raw[raw.find("FATAL EXCEPTION"):][:1800] if "FATAL EXCEPTION" in raw else "sem crash"); raise SystemExit

if "[menu]" in subprocess.run(["git", "log", "-1", "--format=%B"], capture_output=True, text=True).stdout:
    import zipfile, json as J
    with zipfile.ZipFile("/tmp/dados.zip", "w") as z:
        z.writestr("Spotify Account Data/Playlist1.json", J.dumps({"playlists": [{"name": "God is king", "items": [{"track": {"trackName": t, "artistName": a}} for t, a in [("Recomeçar", "Tim Bernardes"), ("Partilhar", "Rubel"), ("Volta e Meia", "O Terno"), ("Ainda Bem", "Marisa Monte")]]}]}))
        z.writestr("Spotify Account Data/StreamingHistory_music_0.json", J.dumps([{"endTime": f"2026-12-{d:02d} 20:00", "artistName": "Rubel", "trackName": "Partilhar", "msPlayed": 200000} for d in range(1, 20)]))
    def at(n): x1, y1, x2, y2 = map(int, re.findall(r"\d+", n.get("bounds"))); return (x1 + x2) // 2, (y1 + y2) // 2
    def hold(t):
        h = [n for n in nodes() if (n.get("text") or "") == t and "EditText" not in n.get("class")]
        if not h: note("SEM", t, texts(25)); return False
        x, y = at(h[0]); sh("input", "swipe", x, y, x, y, 900); time.sleep(2); return True
    def dead(w): raw = adb("logcat", "-d", "-b", "crash"); note(("CRASH " + w + raw[-2500:]) if "FATAL" in raw else w + " ok")
    install(NEW); adb("logcat", "-b", "all", "-c"); adb("push", "/tmp/dados.zip", "/sdcard/Download/dados.zip"); launch(); tap("Depois", tries=1)
    pass
    def launch2(): sh("am start -a android.intent.action.SEND -t text/plain --es android.intent.extra.TEXT 'https://open.spotify.com/track/3AJwUDP919kvQ9QcozQPxg' " + PKG); time.sleep(11); any("Depois" == (n.get("text") or "") for n in nodes()) and tap("Depois", tries=1)
    launch2()
    if hold("Yellow"):
        shot("7_menu"); note("menu:", texts(14)); tap("Pôr na fila"); time.sleep(2); dead("fila"); hold("Yellow"); tap("Adicionar à playlist"); time.sleep(3); shot("8_escolher"); note("playlist:", texts(8)); back(); time.sleep(1)
        hold("Yellow"); tap("Ouvir no Spotify"); time.sleep(3); note("spotify:", texts(6)); dead("spotify"); launch2(); hold("Yellow"); tap("Compartilhar"); time.sleep(5); shot("9_compartilhar"); note("compartilhar:", texts(8)); back()
        launch2(); hold("Yellow"); tap("Ir para o artista"); time.sleep(8); note("artista:", texts(8)); swipe(1900, 500); swipe(1900, 700); time.sleep(2); shot("10_artista")
        d = [n for n in nodes() if (n.get("text") or "") not in ("", "Álbuns", "Singles e EPs")]
        x = sh("input", "swipe", 220, 1400, 220, 1400, 900); time.sleep(2); shot("11_menu_album"); note("menu album:", texts(10)); dead("album"); back()
        launch2(); hold("Yellow"); tap("Tocar parecidas"); time.sleep(8); shot("12_player"); note("player:", texts(12)); dead("parecidas"); tap("Mais opções"); time.sleep(2); shot("13_menu_player"); note(texts(10)); back()
    sh("am start -a android.intent.action.SEND -t text/plain --es android.intent.extra.TEXT 'https://open.spotify.com/playlist/37i9dQZF1DXcBWIGoYBM5M?si=1' " + PKG); time.sleep(10); shot("14_recebido"); note("compartilhou playlist:", texts(10)); dead("playlist")
    sh("am start -a android.intent.action.SEND -t text/plain --es android.intent.extra.TEXT 'https://open.spotify.com/track/3AJwUDP919kvQ9QcozQPxg' " + PKG); time.sleep(12); shot("15_musica"); note("compartilhou musica:", texts(14)); dead("fim"); raise SystemExit

if "[retro]" in subprocess.run(["git", "log", "-1", "--format=%B"], capture_output=True, text=True).stdout:
    import urllib.parse
    adb("root"); time.sleep(4); adb("wait-for-device"); install(NEW); adb("logcat", "-c"); launch(); tap("Depois", tries=1); note("vazia:", tap("Sua retrospectiva", tries=2), texts(6)); shot("0_vazia")
    import datetime
    base = int(datetime.datetime(2026, 12, 20, 21).timestamp() * 1000); D = f"/data/data/{PKG}/databases/moonlight.db"; rows = []
    for i, (t, a, n, c) in enumerate([("Recomeçar", "Tim Bernardes", 41, "tt0816692"), ("Quando Bate Aquela Saudade", "Rubel", 30, "tt1375666"), ("Volta e Meia", "O Terno", 22, "tt0133093"), ("Ainda Bem", "Marisa Monte", 15, "tt0068646"), ("Baby 95", "Liniker", 9, "tt0110912"), ("Oceano", "Djavan", 4, "tt0111161")]):
        for k in range(n): rows.append(f"INSERT INTO music_history_entry(title,artist,uri,albumArtUri,playedAt,listenedMs) VALUES('{t}','{a}','ytmatch:{urllib.parse.quote(t + ' ' + a)}','https://images.metahub.space/poster/medium/{c}/img',{base - (i + k * 7) * 3600000},215000);")
    sh("am", "force-stop", PKG); time.sleep(1); open("/tmp/r.sql", "w").write("\n".join(rows)); adb("push", "/tmp/r.sql", "/data/local/tmp/r.sql"); note("banco", sh(f"sqlite3 {D} < /data/local/tmp/r.sql"), sh("sqlite3", D, "'select count(*) from music_history_entry'")); sh(f"chown $(stat -c %u:%g {D}) {D}*; restorecon {D}*")
    launch(); shot("1_musica"); tap("Sua retrospectiva"); time.sleep(3)
    for i in range(8):
        shot(f"p{i}"); note(f"p{i}", texts(14))
        if i < 7: sh("input", "swipe", 950, 1900, 150, 1900, 200) if i % 2 else sh("input", "tap", 900, 2150)
        time.sleep(3)
    tap("Compartilhar"); time.sleep(4); shot("9_compartilhar"); note("compartilhar:", texts(10)); raw = adb("logcat", "-d"); note("CRASH " + raw[raw.find("FATAL EXCEPTION"):][:1800] if "FATAL EXCEPTION" in raw else "sem crash"); raise SystemExit

if "[fundo]" in subprocess.run(["git", "log", "-1", "--format=%B"], capture_output=True, text=True).stdout:
    # Pausar, sair e voltar: a notificação fica, e a fila, o aleatório e o ponto voltam até com o app morto.
    adb("root"); time.sleep(4); adb("wait-for-device")
    def est(w):
        d = sh("dumpsys", "media_session"); m = re.search(r"state=PlaybackState \{state=(\w+).*?position=(\d+)", d[d.find(PKG):] if PKG in d else ""); n = re.search(PKG + r"/.*?description=([^\n]*)", d, re.S)
        svc = sh("dumpsys", "activity", "services", PKG + "/com.moonlight.android.service.MoonlightPlaybackService")
        note(w, "| sessao:", m.groups() if m else "-", n[1][:60] if n else "-", "| primeiro plano:", re.findall(r"isForeground=(\w+)", svc), "| notificacao:", len(re.findall(r"NotificationRecord\(.*?pkg=" + PKG, sh("dumpsys", "notification", "--noredact"))), "| vivo:", sh("pidof", PKG).strip())
    def fila(w): j = sh("cat", f"/data/data/{PKG}/files/fila.json"); note(w, re.findall(r'"(?:index|shuffle|repeat)":\w+|"order":\[[^]]*\]', j), sh("cat", f"/data/data/{PKG}/shared_prefs/fila.xml").replace("\n", " ")[60:260])
    def dead(w): raw = adb("logcat", "-d", "-b", "crash"); note(("CRASH " + w + raw[-3000:]) if "FATAL" in raw else w + " ok")
    def vidro(v): launch(); tap("Conta", last=True); find("Tema, barra e abertura"); tap("Tema, barra e abertura"); time.sleep(1); find(v); tap(v); back()
    def media(k): sh("cmd", "media_session", "dispatch", k)
    def abrir(): sh("am", "start", "-n", f"{PKG}/com.moonlight.android.ui.MainActivity"); time.sleep(8)
    install(NEW); adb("logcat", "-b", "all", "-c"); launch(); tap("Depois", tries=1); vidro("Desfocada"); tap("Música", last=True)
    if not tap("Aleatório", tries=2): tap("Embaralhar", tries=2)
    time.sleep(12); shot("1_tocando"); note(texts(20)); est("tocando"); fila("fila")
    sh("input", "keyevent", 3); time.sleep(8); est("fora do app, tocando"); media("pause"); time.sleep(5); est("pausada 5 s"); fila("fila")
    sh("am", "start", "-a", "android.settings.SETTINGS"); time.sleep(100); est("pausada 105 s, outro app"); sh("cmd", "statusbar", "expand-notifications"); time.sleep(3); shot("2_notificacao"); sh("cmd", "statusbar", "collapse"); time.sleep(1)
    media("play"); time.sleep(5); est("tocar pela barra"); media("pause"); time.sleep(3); abrir(); shot("3_voltou"); note(texts(20)); dead("voltar")
    sh("input", "keyevent", 3); time.sleep(2); fila("antes de morrer"); sh("kill", "-9", sh("pidof", PKG).strip()); time.sleep(3); est("morto pelo sistema"); abrir(); shot("4_depois_de_morto"); note(texts(20)); est("reaberto"); media("play"); time.sleep(5); est("tocar depois de reabrir"); fila("fila"); dead("reabrir")
    sh("input", "keyevent", 3); time.sleep(3); est("tocando fora")
    t = re.findall(r"Task\{\w+ #(\d+)[^\n]*" + PKG, sh("dumpsys", "activity", "recents")); note("tarefa", t[:1]); sh("am", "stack", "remove", t[0] if t else 0); time.sleep(4); est("fechado nos recentes"); sh("cmd", "statusbar", "expand-notifications"); time.sleep(3); shot("5_fechado"); sh("cmd", "statusbar", "collapse")
    sh("am", "start", "-n", f"{PKG}/com.moonlight.android.ui.MainActivity"); time.sleep(3); shot("6a_reaberto_3s"); time.sleep(5); shot("6_reaberto"); note(texts(20)); tap("Conta", last=True); time.sleep(2); shot("7_conta"); tap("Música", last=True); time.sleep(3); shot("8_musica"); est("reaberto depois de fechar"); fila("fila"); dead("fim")
    sh("input", "keyevent", 3); sh("am", "force-stop", PKG); time.sleep(2); abrir(); shot("9_do_zero"); note(texts(20)); dead("do zero")
    vidro("Líquida"); sh("input", "keyevent", 3); sh("am", "force-stop", PKG); time.sleep(2); abrir(); time.sleep(10); shot("9b_liquida"); t = re.findall(r"Task\{\w+ #(\d+)[^\n]*" + PKG, sh("dumpsys", "activity", "recents")); sh("am", "stack", "remove", t[0] if t else 0); time.sleep(3); abrir(); time.sleep(10); shot("9c_liquida"); tap("Conta", last=True); time.sleep(3); shot("9d_conta"); note(texts(6)); dead("liquida")
    subprocess.run(["cp", "/tmp/limpo.apk", OUT + "/app-release.apk"]); raise SystemExit

if "[travar]" in subprocess.run(["git", "log", "-1", "--format=%B"], capture_output=True, text=True).stdout:
    # Som vindo de uma internet ruim: conexão que cai, link que vence no meio e 12 s sem rede.
    import http.server, threading
    subprocess.run("ffmpeg -loglevel error -y -f lavfi -i sine=440:duration=240 -c:a aac -b:a 128k -movflags +faststart /tmp/som.m4a", shell=True)
    DATA = open("/tmp/som.m4a", "rb").read(); used, t0, hits = {}, [time.time()], []
    class H(http.server.BaseHTTPRequestHandler):
        protocol_version = "HTTP/1.1"
        def log_message(self, *a): pass
        def do_POST(self):
            self.rfile.read(int(self.headers.get("Content-Length") or 0)); r = re.match(r"bytes=(\d+)-(\d*)", self.headers.get("Range") or "bytes=0-"); a = int(r[1]); b = min(int(r[2] or len(DATA)), len(DATA) - 1)
            out = 40 < time.time() - t0[0] < 52
            code = 403 if used.get(self.path, 0) > 700_000 else 206; hits.append((round(time.time() - t0[0], 1), code, a, out)); self.close_connection = True
            if out: return
            self.send_response(code); self.send_header("Connection", "close")
            if code == 403: self.send_header("Content-Length", "0"); self.end_headers(); return
            self.send_header("Content-Type", "audio/mp4"); self.send_header("Content-Length", str(b - a + 1)); self.send_header("Content-Range", f"bytes {a}-{b}/{len(DATA)}"); self.end_headers()
            sent = 0
            try:
                while a <= b and sent < 300_000 and not 40 < time.time() - t0[0] < 52:
                    k = DATA[a:min(b + 1, a + 7500)]; self.wfile.write(k); a += len(k); sent += len(k); used[self.path] = used.get(self.path, 0) + len(k); time.sleep(.25)      # 30 KB/s
            except OSError: pass
    srv = http.server.ThreadingHTTPServer(("0.0.0.0", 8000), H); threading.Thread(target=srv.serve_forever, daemon=True).start()
    for tag in ("antes", "depois"):
        if not os.path.exists(f"/tmp/{tag}.apk"): note("SEM", tag); continue
        install(f"/tmp/{tag}.apk"); adb("logcat", "-c"); launch(); tap("Depois", tries=2); tap("Buscar", last=True); time.sleep(2)
        f = [n for n in nodes() if n.get("class") == "android.widget.EditText"]
        if f: x1, y1, x2, y2 = map(int, re.findall(r"\d+", f[0].get("bounds"))); sh("input", "tap", (x1 + x2) // 2, (y1 + y2) // 2); time.sleep(1)
        sh("input", "text", "recomecar%stim%sbernardes"); sh("input", "keyevent", 66); time.sleep(9); used.clear(); hits.clear(); t0[0] = time.time(); tap("Recomeçar"); time.sleep(8); shot(tag); sh("input", "keyevent", 3)
        bad, seen = 0, []
        for _ in range(170):
            m = re.search(PKG + r".*?state=PlaybackState \{state=(?:\w+\()?(\d+)", sh("dumpsys", "media_session"), re.S); st = m[1] if m else "-"
            if st != "3": bad += 1
            if not seen or seen[-1][1] != st: seen.append((round(time.time() - t0[0]), st))
            time.sleep(1)
        note(tag, "amostras sem tocar:", bad, "de 170", seen); note("  pedidos:", hits[:40]); raw = adb("logcat", "-d")
        note("\n".join(l[19:230] for l in raw.splitlines() if "OnlineMusic" in l or "FATAL" in l)[:3000])
    raise SystemExit

if "[pasta]" in subprocess.run(["git", "log", "-1", "--format=%B"], capture_output=True, text=True).stdout:
    # Baixado tem de virar arquivo comum em Downloads/Moonlight, tocar de lá e sair do cache.
    adb("root"); time.sleep(4); adb("wait-for-device"); install(NEW); adb("logcat", "-G", "8M"); adb("logcat", "-c"); launch(); tap("Depois", tries=2)
    def folder(): return sh("ls -la /sdcard/Download/Moonlight").strip(), "cache:", sh(f"du -sk /data/data/{PKG}/no_backup/filmes").split()[:1]
    sh("svc", "wifi", "enable")
    sh("am", "start", "-a", "android.intent.action.VIEW", "-d", "stremio://raw.githubusercontent.com/denisfug/Moonlight/moonlight-v34-entertainment/tools/ci/addon/manifest.json", PKG); time.sleep(3); tap("Adicionar"); time.sleep(8); note("addon:", texts(14)); shot("00_addon")
    for i, (q, kind) in enumerate((("pedacos", "Teste em pedaços"), ("inteiro", "Teste inteiro"))):
        launch(); tap("Filmes", last=True); time.sleep(5); tap("Buscar em Filmes"); sh("input", "text", q); sh("input", "keyevent", 66); time.sleep(12)
        hit = [n for n in nodes() if (n.get("text") or "").lower() == kind.lower() and "EditText" not in n.get("class")]
        if not hit: note("SEM FILME", texts(20)); shot(f"x{i}"); break
        x1, y1, x2, y2 = map(int, re.findall(r"\d+", hit[0].get("bounds"))); sh("input", "tap", (x1 + x2) // 2, y1 - 200); time.sleep(8)
        tap("Baixar"); time.sleep(12); note("opcoes:", texts(14)); shot(f"{i}1_opcoes")
        for _ in range(6):
            if tap("Opção " + kind, tries=1): break
            swipe(1800, 1200)
        time.sleep(7); sh("input", "keyevent", 3); time.sleep(25)      # termina com o app fora da tela
        note(kind, folder()); note("QUEDA", adb("logcat", "-d", "-b", "crash")[:5000]); note("saidas", sh("dumpsys", "activity", "exit-info", PKG)[:1200]); note("\n".join(l[-260:] for l in adb("logcat", "-d").splitlines() if re.search(r"Filmes|Transformer|ExoPlayerAsset|MPEG4Writer|FolderJob|lowmemory|has died|Killing", l))[-4000:]); launch(); tap("Filmes", last=True); time.sleep(3); tap("Baixados"); time.sleep(3); shot(f"{i}2_baixados"); note("baixados:", texts(12))
        f = sh("ls /sdcard/Download/Moonlight").strip().split("\n")[0]; adb("pull", "/sdcard/Download/Moonlight/" + f, "/tmp/f.mp4")
        note("ffprobe:", subprocess.run(["ffprobe", "-v", "error", "-show_entries", "format=duration,format_name:stream=codec_name,nb_frames", "-of", "csv=p=0", "/tmp/f.mp4"], capture_output=True, text=True))
        note("decodifica:", subprocess.run(["ffmpeg", "-v", "error", "-i", "/tmp/f.mp4", "-f", "null", "-"], capture_output=True, text=True).stderr[:600] or "limpo")
        sh("svc", "wifi", "disable"); sh("svc", "data", "disable"); time.sleep(3)
        hit = [n for n in nodes() if (n.get("content-desc") or "").startswith("Assistir")]
        if hit: x1, y1, x2, y2 = map(int, re.findall(r"\d+", hit[0].get("bounds"))); sh("input", "tap", (x1 + x2) // 2, (y1 + y2) // 2)
        time.sleep(9); shot(f"{i}3_sem_internet"); note("tocando:", texts(8))
        sh("svc", "wifi", "enable"); sh("svc", "data", "enable"); time.sleep(8); launch(); tap("Filmes", last=True); time.sleep(3); tap("Baixados"); time.sleep(2)
        if i == 0:
            hit = [n for n in nodes() if (n.get("content-desc") or "").startswith("Apagar")]
            if hit: x1, y1, x2, y2 = map(int, re.findall(r"\d+", hit[0].get("bounds"))); sh("input", "tap", (x1 + x2) // 2, (y1 + y2) // 2)
            time.sleep(4); note("apagado no app:", folder(), texts(8))
        else:
            tap("Abrir a pasta Downloads"); time.sleep(4); shot("14_arquivos"); note("arquivos:", texts(12))
            sh("content", "delete", "--uri", "content://media/external/downloads", "--where", "\"relative_path='Download/Moonlight/'\""); launch(); tap("Filmes", last=True); time.sleep(3); tap("Baixados"); time.sleep(3); note("apagado por fora:", folder(), texts(8))
    raw = adb("logcat", "-d"); note("CRASH " + raw[raw.find("FATAL EXCEPTION"):][:1800] if "FATAL EXCEPTION" in raw else "sem crash"); note("\n".join(l[-300:] for l in raw.splitlines() if " Filmes" in l or "Transformer" in l)[:3000]); raise SystemExit

if "[baixar]" in subprocess.run(["git", "log", "-1", "--format=%B"], capture_output=True, text=True).stdout:
    adb("root"); time.sleep(4); adb("wait-for-device"); install(NEW); sh("pm", "grant", PKG, "android.permission.POST_NOTIFICATIONS"); adb("logcat", "-c"); launch(); tap("Depois", tries=2)
    def disk(): return sh(f"du -sm /data/data/{PKG}/no_backup/filmes").split()[:1]
    def film_page(q, name, save=False):
        launch(); tap("Filmes", last=True); time.sleep(5); tap("Buscar em Filmes"); sh("input", "text", q.replace(" ", "%s")); sh("input", "keyevent", 66); time.sleep(12)
        hit = [n for n in nodes() if name.lower() in (n.get("text") or "").lower() and n.get("text") != q]
        if not hit: note("SEM", name, texts(20)); return False
        x1, y1, x2, y2 = map(int, re.findall(r"\d+", hit[0].get("bounds"))); sh("input", "tap", (x1 + x2) // 2, y1 - 200); time.sleep(8); return True
    def option():
        # A menor: a última da lista costuma ser a de 240p.
        o = [n for n in nodes() if (n.get("text") or "").startswith("Cinema livre")]; low = [n for n in o if "240p" in n.get("text")] or o[-1:]
        if low: x1, y1, x2, y2 = map(int, re.findall(r"\d+", low[0].get("bounds"))); sh("input", "tap", (x1 + x2) // 2, (y1 + y2) // 2)
        return [n.get("text") for n in low]
    for u in ("tvbrasil-stream.ebc.com.br/index.m3u8", "player-tvcultura.stream.uol.com.br/live/tvcultura.m3u8", "canaleducacao-stream.ebc.com.br/index.m3u8", "canalgov-stream.ebc.com.br/index.m3u8", "stream3.camara.gov.br/tv1/manifest.m3u8", "canallibras-stream.ebc.com.br/mux_video_ts/index-1.m3u8", "streaming.procergs.com.br:8443/tve/stve/playlist.m3u8", "globoplay.globo.com/agora-na-tv/", "mais.sbt.com.br/", "www.recordplus.com/", "bandplay.com/", "www.redetv.uol.com.br/aovivo", "www12.senado.leg.br/tv", "pluto.tv/"):
        note(u, subprocess.run(["curl", "-sL", "-m", "15", "-A", "Mozilla/5.0 (Linux; Android 14) Chrome/130.0 Mobile", "-o", "/dev/null", "-w", "%{http_code} %{content_type} %{url_effective}", "https://" + u], capture_output=True, text=True).stdout[:160])
    tap("Filmes", last=True); time.sleep(4); shot("20_filmes"); tap("TV ao vivo"); time.sleep(14); shot("21_tv"); note("tv:", texts(30))
    ch = [n.get("text") for n in nodes() if n.get("text") in ("TV Brasil", "TV Cultura", "Canal Gov", "TV Câmara", "Canal Libras", "Canal Educação", "TVE RS")]
    for c in ch[:3]:
        tap(c); time.sleep(16); shot("22_" + c.replace(" ", "")); note(c, texts(5)); back(); time.sleep(2)
    film_page("night of the living dead", "Night of the Living Dead"); shot("01_pagina"); note("pagina:", texts(8)); tap("Baixar"); time.sleep(14); shot("02_qual"); note("opcoes:", texts(14)); note("escolhi", option()); time.sleep(20); shot("03_baixando"); note("pagina:", texts(8), disk())
    tap("Baixando"); time.sleep(3); shot("04_baixados"); note("baixados:", texts(16), disk()); time.sleep(15); note("baixados:", texts(6), disk())
    note("servico:", re.findall(r"foregroundId=\d+|types=\S+", sh("dumpsys", "activity", "services", PKG))[:4])
    # Sem internet: o pedaço que já veio tem de tocar.
    sh("svc", "wifi", "disable"); sh("svc", "data", "disable"); time.sleep(4); sh("input", "keyevent", 4); time.sleep(1); tap("Assistir"); time.sleep(12); shot("05_sem_internet"); note("sem internet:", texts(8))
    time.sleep(8); back(); time.sleep(1); back(); launch(); tap("Baixados"); time.sleep(3); shot("06_esperando"); note("baixados:", texts(10), disk())
    sh("svc", "wifi", "enable"); sh("svc", "data", "enable"); time.sleep(40); shot("07_voltou"); note("baixados:", texts(10), disk())
    note("progresso:", sh("sqlite3", f"/data/data/{PKG}/databases/moonlight.db", "'select name,positionMs,durationMs from library_item'"))
    # Fecha o app no meio e abre de novo.
    sh("am", "force-stop", PKG); time.sleep(2); a = disk(); launch(); time.sleep(30); note("reaberto:", a, disk())
    tap("Filmes", last=True); time.sleep(2); tap("Baixados"); time.sleep(3); shot("08_reaberto"); note("baixados:", texts(10))
    # Oito dias depois, com o app fechado, a limpeza roda sozinha.
    sh("input", "keyevent", 3); sh("settings", "put", "global", "auto_time", "0"); sh("svc", "wifi", "disable"); sh("svc", "data", "disable"); time.sleep(3); note("vence:", sh("date", "@" + str(int(time.time()) + 8 * 86400)).strip())
    note("job:", sh("cmd", "jobscheduler", "run", "-f", PKG, "41").strip()); time.sleep(15); note("depois da limpeza:", disk()); launch(); tap("Filmes", last=True); time.sleep(2); tap("Baixados"); time.sleep(3); shot("09_limpo"); note("baixados:", texts(10))
    raw = adb("logcat", "-d"); note("CRASH " + raw[raw.find("FATAL EXCEPTION"):][:1800] if "FATAL EXCEPTION" in raw else "sem crash"); note("\n".join(l[-240:] for l in raw.splitlines() if "DownloadManager" in l or "ForegroundServ" in l or "CinemaLivre" in l)[:2500]); raise SystemExit

if "[migra]" in subprocess.run(["git", "log", "-1", "--format=%B"], capture_output=True, text=True).stdout:
    # Atualiza por cima de uma versão com playlist, salva a cópia, reinstala do zero e restaura.
    adb("root"); time.sleep(4); adb("wait-for-device"); install("/tmp/old.apk"); launch(); tap("Primeira Volta"); time.sleep(4); sh("am", "force-stop", PKG)
    db = f"/data/data/{PKG}/databases/moonlight.db"
    def sql(q): return sh("sqlite3", db, f"'{q}'").strip()
    sql('insert into playlist(name,createdAt) values("Minha playlist",1)')
    for i in range(4): sql(f'insert into playlist_item(playlistId,title,artist,uri,position,addedAt) values(1,"Faixa {i}","Banda","youtube:abc{i}",{i},{i})')
    sh(f"chown $(stat -c %u:%g {db}) {db}*; restorecon {db}*"); note("banco antigo:", sql("pragma user_version"))
    note("por cima:", adb("install", "-r", NEW).split()[-1:]); adb("logcat", "-c"); launch(); tap("Depois", tries=2); shot("01_musica"); tap("Playlists"); time.sleep(2); note("playlists:", texts(12)); shot("02_playlists")
    launch(); tap("Retrospectiva"); time.sleep(2); note("recap:", texts(14))
    launch(); tap("Conta", last=True); swipe(1800, 500); swipe(1800, 500); tap("Salvar cópia"); time.sleep(3); tap("SAVE"); time.sleep(3)
    install(NEW); launch(); tap("Depois", tries=2); tap("Conta", last=True); swipe(1800, 500); swipe(1800, 500); tap("Restaurar cópia"); time.sleep(3); tap("moonlight-copia.json"); time.sleep(8); note("restaurada:", [t for t in texts(40) if "Voltaram" in t or "cópia" in t])
    launch(); tap("Playlists"); time.sleep(2); note("playlists:", texts(12))
    launch(); tap("Filmes", last=True); time.sleep(3); tap("Loja"); time.sleep(1); tap("Adicionar"); time.sleep(6); launch(); tap("Filmes", last=True); time.sleep(5)
    tap("Buscar em Filmes"); sh("input", "text", "night%sof%sthe%sliving%sdead"); sh("input", "keyevent", 66); time.sleep(12)
    hit = [n for n in nodes() if "Night of the Living Dead" in (n.get("text") or "")]; y = [int(re.findall(r"\d+", n.get("bounds"))[1]) for n in hit]
    if len(y) > 2 and max(y) > min(y) + 300: sh("input", "tap", 200, max(y) - 250); time.sleep(8); note("filme:", texts(8)); tap("Assistir"); time.sleep(16); shot("03_gemeo"); note("opcoes:", texts(12))
    raw = adb("logcat", "-d"); note("CRASH " + raw[raw.find("FATAL EXCEPTION"):][:1800] if "FATAL EXCEPTION" in raw else "sem crash"); note("\n".join(l[-260:] for l in raw.splitlines() if "CinemaLivre" in l)[:1500]); raise SystemExit

if "[loja]" in subprocess.run(["git", "log", "-1", "--format=%B"], capture_output=True, text=True).stdout:
    install(NEW); adb("logcat", "-c"); launch(); tap("Depois", tries=2)
    tap("Filmes", last=True); time.sleep(8); shot("70_filmes"); note("filmes:", texts(20))
    for u in ("https://archive.org/metadata/night_of_the_living_dead", "https://archive.org/metadata/CC_1915_02_01_HisNewJob"):
        r = subprocess.run(["curl", "-sL", "-m", "20", "-w", "\n%{http_code} %{url_effective}", u], capture_output=True, text=True).stdout
        note(u, r[-90:], re.findall(r'"name":"([^"]*mp4)"', r)[:4], len(r))
    for i, x in enumerate((200, 540)):
        sh("input", "tap", x, 1150); time.sleep(8); shot(f"71_filme{i}"); note("filme:", texts(12)); tap("Assistir"); time.sleep(15); shot(f"72_opcoes{i}"); note("opcoes:", texts(16))
        hit = [n for n in nodes() if (n.get("text") or "").startswith("Cinema livre")]
        if hit:
            x1, y1, x2, y2 = map(int, re.findall(r"\d+", hit[0].get("bounds"))); sh("input", "tap", (x1 + x2) // 2, (y1 + y2) // 2); time.sleep(20); shot(f"73_video{i}"); back(); time.sleep(1)
        launch(); tap("Filmes", last=True); time.sleep(5)
    note("\n".join(l[-260:] for l in adb("logcat", "-d", "-s", "CinemaLivre").splitlines()[:12]))
    launch(); tap("Filmes", last=True); time.sleep(3); tap("Loja"); time.sleep(2); shot("74_loja")
    for i in range(6):
        if not tap("Adicionar", tries=1): swipe(1700, 700)
        time.sleep(7); note("  loja:", [t for t in texts(60) if "Não entrou" in t or t == "No app"])
    shot("75_loja"); swipe(1700, 500); shot("76_loja")
    swipe(500, 1900); swipe(500, 1900); tap("Música"); time.sleep(1); shot("77_musica")
    for i in range(4):
        if not tap("Adicionar", tries=1): swipe(1700, 700)
        time.sleep(9); note("  musica:", [t for t in texts(60) if "Não entrou" in t or t == "No app"])
    shot("78_musica"); launch(); tap("Filmes", last=True); time.sleep(8); shot("79_filmes"); note("filmes:", texts(20))
    tap("Buscar", last=True); tap("Música, artista ou link"); sh("input", "text", "jazz"); sh("input", "keyevent", 66); time.sleep(14); shot("80_busca")
    for title in ("Audius", "Rádios ao vivo", "Internet Archive"):
        for _ in range(14):
            hit = [x for x in nodes() if x.get("text") == title]
            if hit and int(re.findall(r"\d+", hit[0].get("bounds"))[1]) < 1500: break
            swipe(1500, 900, 300, .8)
        if not hit: note("SEM", title); continue
        y = int(re.findall(r"\d+", hit[0].get("bounds"))[3]); shot("81_" + title.split()[0]); sh("input", "tap", 450, y + 110); time.sleep(12); shot("82_" + title.split()[0])
        note(title, re.findall(r"state=PlaybackState \{state=[^,]*, position=\d+", sh("dumpsys", "media_session"))[:2], texts(8)); back(); time.sleep(2)
    # Um filme de outro catálogo que existe no acervo tem de aparecer sozinho.
    launch(); tap("Filmes", last=True); time.sleep(5); tap("Buscar em Filmes"); sh("input", "text", "night%sof%sthe%sliving%sdead"); sh("input", "keyevent", 66); time.sleep(12); shot("90_busca_filme"); note("busca filme:", texts(20))
    hit = [n for n in nodes() if "Night of the Living Dead" in (n.get("text") or "")]
    note("achados:", [(n.get("text"), n.get("bounds")) for n in hit][:6])
    launch(); tap("Retrospectiva"); time.sleep(2); shot("91_recap"); note("recap:", texts(20)); swipe(1700, 500); shot("92_recap")
    launch(); tap("Conta", last=True); swipe(1800, 500); swipe(1800, 500); shot("83_conta"); tap("Salvar cópia"); time.sleep(3); shot("84_salvar"); note("salvar:", texts(12)); tap("Save") or tap("SAVE"); time.sleep(3); shot("85_salvo"); note("conta:", texts(30))
    tap("Restaurar cópia"); time.sleep(3); shot("86_abrir"); tap("moonlight-copia.json"); time.sleep(8); shot("87_restaurado"); note("conta:", texts(30))
    raw = adb("logcat", "-d"); note("CRASH " + raw[raw.find("FATAL EXCEPTION"):][:1800] if "FATAL EXCEPTION" in raw else "sem crash")
    note("\n".join([l[-220:] for l in raw.splitlines() if "OnlineMusic" in l or "ExoPlayerImplInternal" in l][:25])); raise SystemExit

if PROFILE:
    adb("root"); time.sleep(4); adb("wait-for-device")
    if os.path.exists("/tmp/old.apk"):
        install("/tmp/old.apk"); setup()
        for i in range(2): sh("cmd", "package", "compile", "--reset", PKG); measure(f"01.82 sem compilar {i}")
    adb("uninstall", PKG); import shutil; shutil.copy(NEW, "/tmp/dm/base.apk"); shutil.copy("/tmp/dm/Moonlight-31.dm", "/tmp/dm/base.dm")
    subprocess.run(["adb", "install-multiple", "/tmp/dm/base.apk", "/tmp/dm/base.dm"]); dexopt("instalado com perfil"); setup()
    for i in range(3):
        measure(f"nova, como instalou com perfil {i}") if i == 0 else None
        sh("cmd", "package", "compile", "--reset", PKG); sh("cmd", "package", "compile", "-m", "verify", "-f", PKG); dexopt("agora"); measure(f"nova sem compilar {i}")
        sh("cmd", "package", "compile", "-m", "speed", "-f", PKG); dexopt("agora"); measure(f"nova compilada {i}")
    raise SystemExit
if COMPARE and os.path.exists("/tmp/old.apk"): install("/tmp/old.apk"); perf("ANTES"); films("ANTES")
install(NEW)
if not ONLY_ADDONS: perf("AGORA"); films("AGORA"); shot("19_filmes_continuar"); install(NEW)
if not ONLY_ADDONS:

    sh("input", "keyevent", 3); time.sleep(2); swipe(1700, 500); time.sleep(2); shot("00_icone"); sh("input", "keyevent", 3)
    sh("rm", "-f", "/sdcard/i.mp4"); sh("am", "force-stop", PKG)
    rec = subprocess.Popen(["adb", "shell", "screenrecord", "--time-limit", "20", "/sdcard/i.mp4"]); time.sleep(1.5)
    adb("logcat", "-c"); note(sh("am", "start", "-W", "-n", f"{PKG}/com.moonlight.android.ui.MainActivity").split("\n")[2:6]); rec.wait(); time.sleep(1); adb("pull", "/sdcard/i.mp4", f"{OUT}/intro.mp4")
    with open(f"{OUT}/intro.txt", "w") as f: f.write(adb("logcat", "-d", "-v", "time")[-150000:])
    adb("logcat", "-c"); launch(); shot("01_musica")
    tap("Primeira Volta"); time.sleep(4); shot("02_player_retro"); sh("cmd", "statusbar", "expand-notifications"); time.sleep(2); shot("02b_notificacao"); sh("cmd", "statusbar", "collapse"); time.sleep(1)
    sh("cmd", "media_session", "dispatch", "play") if "state=PLAYING" not in sh("dumpsys", "media_session") and "state=3" not in sh("dumpsys", "media_session") else None
    swipe(1700, 500); swipe(1700, 500); time.sleep(3); shot("03_player_rolado"); note("rolado:", texts(14))
    swipe(1700, 500); shot("04_player_artista")
    swipe(400, 1900, 200); swipe(400, 1900, 200); swipe(400, 1900, 200)
    for _ in range(20):
        if "sumiu em" in adb("logcat", "-d", "-s", "Fade"): break
        time.sleep(1.5)
    shot("05_passagem"); time.sleep(14); note("transicao:", [l.split("Fade")[-1] for l in adb("logcat", "-d", "-v", "time", "-s", "Fade").splitlines() if "Fade" in l])
    tap("Estilo do player"); shot("06_estilos")
    for i, st in enumerate(["Vidro", "Tonal", "Vinil", "Pôster", "Letra"]):
        if not any(st == (n.get("text") or "") for n in nodes()): sh("input", "swipe", 900, 700, 350, 700, 300); time.sleep(1)
        hit = [n for n in nodes() if n.get("text") == st]
        if hit:
            x1, y1, x2, y2 = map(int, re.findall(r"\d+", hit[0].get("bounds"))); sh("input", "tap", max(60, min(1020, (x1 + x2) // 2)), y1 - 300); time.sleep(1)
        else: note("sem estilo", st)
        if st == "Tonal": shot("06b_estilos")
        if not any("Ver no player" in (n.get("text") or "") for n in nodes()): swipe(1600, 700)
        tap("Ver no player"); time.sleep(2); shot(f"07_{i}_{st}"); tap("Estilo do player")
    back(); back()
    launch(); tap("Buscar", last=True); tap("Música, artista ou link"); sh("input", "text", "coldplay"); sh("input", "keyevent", 66); time.sleep(9); shot("08_busca")
    tap("Ver artista"); time.sleep(7); shot("09_artista"); note("artista:", texts())
    swipe(1700, 600); swipe(1700, 600); time.sleep(2); shot("10_discografia")
    if tap("Ver tudo"): time.sleep(5); shot("11_grade"); tap("Everyday Life"); time.sleep(6); shot("12_album"); note("album:", texts()); back(); back()
    for _ in range(9): swipe(1800, 300, 150, 0.4)
    time.sleep(1); shot("13_historia")
launch(); tap("Filmes", last=True); tap("Adicionar fonte"); shot("15_fonte")
sh("am", "start", "-a", "android.intent.action.VIEW", "-d", "stremio://v3-cinemeta.strem.io/manifest.json", PKG); time.sleep(3)
tap("Links dos addons"); sh("input", "keyevent", 123)
for l in LINKS: sh("input", "text", l); sh("input", "keyevent", 66); time.sleep(3)
time.sleep(8)
back(); shot("15b_varios"); tap("Adicionar 10"); time.sleep(30); shot("15c_resultado"); note("fonte:", texts(60))
for i in range(4): swipe(1700, 600); note("  mais:", texts(60)); shot(f"15d_{i}")
back()
time.sleep(6); shot("16_filmes"); note("filmes:", texts(14)); sh("input", "tap", 200, 1150); time.sleep(6); shot("17_filme"); note("filme:", texts()); tap("Assistir"); time.sleep(20); shot("17b_opcoes"); note("opcoes:", texts(30))
launch(); tap("Séries", last=True); time.sleep(6); shot("18_series"); note("series:", texts(14)); sh("input", "tap", 200, 1150); time.sleep(6); swipe(1700, 900); shot("18b_serie"); note("serie:", texts(14))
if not ONLY_ADDONS:
    launch(); tap("Conta", last=True); find("Escuro"); tap("Escuro"); tap("Música", last=True); shot("14_escuro")
raw = adb("logcat", "-d")
with open(f"{OUT}/log.txt", "w") as f:
    f.write("\n".join(l for l in raw.splitlines() if re.search(r" Fade| Intro|OnlineMusic|FATAL|E AndroidRuntime|ExoPlayerImpl|newpipe", l))[-60000:])
note("CRASH" if "FATAL EXCEPTION" in raw else "sem crash")

