"""Anda pelo app numa Android TV só com as teclas do controle."""
import os, re, subprocess, time, xml.etree.ElementTree as ET
OUT = "/tmp/out"; os.makedirs(OUT, exist_ok=True); PKG = "com.moonlight.android.debug"; log = open(f"{OUT}/steps.txt", "w")
def adb(*a, **k): return subprocess.run(["adb", *a], capture_output=True, text=True, timeout=90, **k).stdout
def sh(*a): return adb("shell", *a)
def note(*a): print(*a, flush=True); print(*a, file=log, flush=True)
def shot(n): open(f"{OUT}/{n}.png", "wb").write(subprocess.run(["adb", "exec-out", "screencap", "-p"], capture_output=True, timeout=60).stdout)
K = dict(up=19, down=20, left=21, right=22, ok=23, back=4, menu=82, play=85)
def key(*ks):
    for k in ks: sh("input", "dpad", "keyevent", str(K[k])); time.sleep(.55)
def nodes():
    for _ in range(4):
        sh("uiautomator", "dump", "/sdcard/u.xml"); x = sh("cat", "/sdcard/u.xml")
        try: return list(ET.fromstring(x[x.index("<?xml"):]).iter("node"))
        except Exception: time.sleep(1)
    return []
def words(n): return [t for c in n.iter("node") for t in (c.get("text"), c.get("content-desc")) if t]
def focus():
    f = [n for n in nodes() if n.get("focused") == "true"]
    return (words(f[-1])[:4], f[-1].get("bounds")) if f else "NADA ESCOLHIDO"
def texts(k=20): return [n.get("text") for n in nodes() if n.get("text")][:k]
def seek(text, move, n=14):
    for _ in range(n):
        f = focus()
        if f != "NADA ESCOLHIDO" and any(text.lower() in w.lower() for w in f[0]): return True
        key(move)
    note("NAO CHEGOU EM", text, focus()); return False
def start(): sh("am", "start", "-W", "-n", f"{PKG}/com.moonlight.android.ui.TvActivity"); time.sleep(4)
def dead(w):
    raw = adb("logcat", "-d", "-b", "crash"); note(("QUEDA " + w + "\n" + raw[:3500]) if PKG in raw and "FATAL" in raw else w + " ok")
def rail(text):
    for _ in range(12):
        f = focus()
        if f != "NADA ESCOLHIDO" and int(re.findall(r"\d+", f[1])[0]) < 60 and "Conta" in texts(40): break
        key("left")
    for _ in range(8): key("up")
    seek(text, "down", 10)
    key("ok"); time.sleep(4)
note(adb("install", "-r", "-g", "/tmp/limpo.apk")); note(sh("cmd", "package", "query-activities", "-a", "android.intent.action.MAIN", "-c", "android.intent.category.LEANBACK_LAUNCHER", "--brief")[-300:])
sh("am", "start", "-W", "-a", "android.intent.action.MAIN", "-c", "android.intent.category.LEANBACK_LAUNCHER", "-n", f"{PKG}/com.moonlight.android.ui.TvActivity"); time.sleep(1.5); shot("00_intro"); time.sleep(3); shot("00_intro2"); time.sleep(8)
shot("01_musica"); note("abriu em:", focus(), texts()); dead("abrir")
key("down", "down"); shot("02_desce"); note(focus())
note("escolhido ao abrir:", focus())
rail("Buscar"); note("buscar:", focus()); shot("03_buscar"); seek("link de playlist", "down", 4); key("ok"); time.sleep(3); shot("04_teclado"); sh("input", "text", "oceano%sdjavan"); sh("input", "keyevent", "66"); time.sleep(9); shot("05_resultado"); note("resultado:", focus(), texts(16)); dead("busca")
seek("Djavan ·", "down", 6); sh("input", "keyevent", "--longpress", "23"); time.sleep(3); shot("06_menu"); note("menu:", focus(), texts(12)); key("down", "down"); note(focus()); key("back"); time.sleep(2); note("fechou:", focus()); dead("menu")
seek("Djavan ·", "down", 4); key("ok"); time.sleep(9); shot("07_player"); note("player:", focus(), texts(14)); key("right", "right", "right"); note(focus()); key("ok"); time.sleep(2); shot("08_fila"); note("fila:", texts(16)); key("up"); note("barra:", focus()); shot("09_barra"); key("back"); time.sleep(3); shot("10_voltou"); note("voltou:", focus()); dead("player")
for _ in range(3): key("back")
start(); rail("Filmes"); time.sleep(5); shot("11_filmes"); note("filmes:", focus(), texts(24)); key("down", "down", "down", "down"); time.sleep(2); shot("12_filmes2"); note(focus()); key("ok"); time.sleep(8); shot("13_detalhe"); note("detalhe:", focus(), texts(12)); dead("filmes")
if seek("Assistir", "down", 5): key("ok"); time.sleep(10); shot("14_opcoes"); note("opcoes:", focus(), texts(16)); key("down", "ok"); time.sleep(16); shot("15_video"); note("video:", focus(), texts(8)); key("ok"); time.sleep(1); shot("16_controles"); key("right", "right"); note(focus()); dead("video"); key("back"); time.sleep(2); key("back")
start()
for _ in range(3):
    if "Conta" in texts(): break
    key("back"); time.sleep(1)
rail("TV ao vivo"); shot("17_tv"); note("tv:", focus(), texts(16))
rail("Playlists"); shot("18_playlists"); note("playlists:", focus(), texts(12))
rail("Conta"); shot("19_conta"); note("conta:", focus(), texts(24)); key("down", "down", "down", "down", "down"); shot("20_conta2"); note(focus()); dead("fim")
start(); rail("Celular"); shot("21_celular"); note("celular:", focus(), texts(20))
import urllib.request, json
u = next((re.search(r"http://\S+", n.get("content-desc"))[0] for n in nodes() if "QR Code de" in (n.get("content-desc") or "")), "")
if u:
    host, k = re.match(r"http://([^/]+)/\?k=(\w+)", u).groups(); adb("forward", "tcp:9770", "tcp:" + host.split(":")[1])
    def ask(p, body=None, key_=k, h=host):
        try: return urllib.request.urlopen(urllib.request.Request(f"http://127.0.0.1:9770{p}?k={key_}", data=body.encode() if body is not None else None, headers={"Host": h}), timeout=60).read().decode()
        except Exception as e: return repr(e)
    # O servidor só atende no endereço da rede; o adb chega por dentro com nc.
    def inside(p, body, key_=k):
        b = body.encode(); raw = f"{'POST' if body else 'GET'} {p}?k={key_} HTTP/1.1\r\nHost: {host}\r\nContent-Length: {len(b)}\r\n\r\n".encode() + b
        open("/tmp/req", "wb").write(raw); adb("push", "/tmp/req", "/data/local/tmp/req"); ip, po = host.split(":")
        return sh(f"(cat /data/local/tmp/req; sleep {'12' if p != '/tecla' else '2'}) | nc {ip} {po}")[-700:]
    note("pagina:", len(inside("/", "")), "chave errada:", inside("/tecla", "cima", "x" * 32)[:40])
    note("fontes:", inside("/fontes", "https://raw.githubusercontent.com/denisfug/Moonlight/moonlight-v34-entertainment/tools/ci/addon/manifest.json\nhttps://nao-existe.exemplo/manifest.json"))
    note("tudo:", inside("/tudo", json.dumps({"moonlight": 1, "playlists": [{"name": "God is king", "songs": [{"title": "Neemias", "artist": "Os Meireles", "uri": "ytmatch:Neemias%20Os%20Meireles"}]}], "library": "[]", "addons": [], "music": []})))
    note("antes:", focus()); inside("/tecla", "esquerda"); note("esquerda:", focus()); inside("/tecla", "cima"); note("cima:", focus())
    inside("/buscar", "neemias os meireles"); time.sleep(6); shot("22_busca_do_celular"); note("buscou:", texts(18)); dead("celular")
    start(); rail("Playlists"); shot("23_playlists"); note("playlists:", texts(14)); rail("Filmes"); time.sleep(4); note("filmes:", texts(24))
note("desenho:", [l.strip() for l in sh("dumpsys", "gfxinfo", PKG).splitlines() if "Pipeline" in l or "Total frames" in l], [l for l in sh("dumpsys", "window", "windows").splitlines() if "HARDWARE_ACCEL" in l and "moonlight" in l][:3])
key("back"); sh("input", "keyevent", "3"); time.sleep(6); note("servicos depois de sair:", [l.strip()[:160] for l in sh("dumpsys", "activity", "services", PKG).splitlines() if "ServiceRecord" in l or "isForeground" in l])
