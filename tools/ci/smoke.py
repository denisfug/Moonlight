"""Percorre o app no emulador e salva prints em /tmp/out."""
import os, re, subprocess, time, xml.etree.ElementTree as ET

PKG = "com.moonlight.android.debug"
OUT = "/tmp/out"
os.makedirs(OUT, exist_ok=True)
log = open(f"{OUT}/steps.txt", "w")

def note(*a):
    print(*a, flush=True); print(*a, file=log, flush=True)

def adb(*a, **k):
    return subprocess.run(["adb", *a], capture_output=True, text=True, timeout=90, **k).stdout

def shot(name):
    with open(f"{OUT}/{name}.png", "wb") as f:
        subprocess.run(["adb", "exec-out", "screencap", "-p"], stdout=f, timeout=60)

def nodes():
    adb("shell", "uiautomator", "dump", "/sdcard/ui.xml")
    try:
        return list(ET.fromstring(adb("exec-out", "cat", "/sdcard/ui.xml")).iter("node"))
    except ET.ParseError:
        return []

def tap(text, last=False):
    for _ in range(4):
        hit = [n for n in nodes() if text in (n.get("text") or "") or text == (n.get("content-desc") or "")]
        if hit:
            x1, y1, x2, y2 = map(int, re.findall(r"\d+", hit[-1 if last else 0].get("bounds")))
            adb("shell", "input", "tap", str((x1 + x2) // 2), str((y1 + y2) // 2))
            time.sleep(1.5)
            return True
        time.sleep(1)
    note("NAO ACHEI:", text)
    return False

def back():
    adb("shell", "input", "keyevent", "4"); time.sleep(1.2)

def playing():
    d = adb("shell", "dumpsys", "media_session")
    m = re.findall(r"state=PlaybackState \{state=(\w+)[^,]*, position=(\d+)", d)
    t = re.findall(r"description=(.*)", d)
    return m[:1], t[:1]

adb("logcat", "-c")
adb("shell", "mkdir", "-p", "/sdcard/Music")
for f in os.listdir("/tmp/mp3"):
    adb("push", f"/tmp/mp3/{f}", "/sdcard/Music/")
adb("shell", "content", "call", "--uri", "content://media", "--method", "scan_volume", "--arg", "external_primary")
note(adb("install", "-r", "android/app/build/outputs/apk/debug/app-debug.apk"))
for p in ("READ_MEDIA_AUDIO", "POST_NOTIFICATIONS"):
    adb("shell", "pm", "grant", PKG, f"android.permission.{p}")
time.sleep(3)
adb("shell", "am", "start", "-n", f"{PKG}/com.moonlight.android.ui.MainActivity")
time.sleep(9)
shot("01_musica")

tap("Primeira Volta"); time.sleep(3); shot("02_player"); note("tocando", playing())
time.sleep(17); note("depois do fade", playing()); shot("03_apos_fade")
back(); shot("04_musica_mini")
adb("shell", "input", "swipe", "500", "1700", "500", "900", "300"); time.sleep(1); shot("05_blur")
tap("Conta", last=True); shot("06_conta")
tap("Equalizador e fade"); tap("Trap"); shot("07_som"); back()
tap("Spotify"); shot("08_spotify"); back()
tap("YouTube Music"); shot("09_youtube"); back()
tap("Biblioteca do Mochy") or (adb("shell", "input", "swipe", "500", "1700", "500", "600", "300"), time.sleep(1), tap("Biblioteca do Mochy"))
time.sleep(4); shot("10_conta_fim")
tap("Filmes", last=True); shot("11_filmes")
tap("Buscar", last=True); shot("12_buscar")
tap("Música, artista ou link"); adb("shell", "input", "text", "coldplay%ssparks"); adb("shell", "input", "keyevent", "66")
time.sleep(14); shot("13_resultados")
hit = [n for n in nodes() if (n.get("text") or "").startswith("Sparks")]
if hit:
    tap("Sparks"); time.sleep(14); shot("14_player_online"); note("online", playing()); time.sleep(4); note("online+4s", playing()); back()
else:
    note("busca online sem resultado")
tap("Música", last=True); tap("Playlists"); shot("15_playlists"); tap("(Mochy)"); shot("16_playlist"); back(); back()
tap("Conta", last=True)
adb("shell", "input", "swipe", "500", "600", "500", "1700", "200"); time.sleep(1)
tap("Spotify"); tap("open.spotify.com")
adb("shell", "input", "text", "https://open.spotify.com/playlist/37i9dQZF1DXcBWIGoYBM5M"); time.sleep(1)
tap("Importar playlist"); time.sleep(8); shot("16b_spotify_link")
note("spotify:", [n.get("text") for n in nodes() if n.get("text")][:6])
back(); back()
adb("shell", "am", "start", "-n", f"{PKG}/com.moonlight.android.ui.MainActivity"); time.sleep(2)
tap("Conta", last=True)
adb("shell", "input", "swipe", "500", "1500", "500", "300", "400"); time.sleep(1)
tap("Escuro"); time.sleep(1); shot("17_escuro_conta")
tap("Música", last=True); time.sleep(1); shot("18_escuro_musica")
adb("shell", "input", "swipe", "500", "1500", "500", "500", "400"); time.sleep(1); tap("Rastro", last=True); time.sleep(3); shot("19_escuro_player")
raw = adb("logcat", "-d")
with open(f"{OUT}/log.txt", "w") as f:
    f.write("\n".join(l for l in raw.splitlines() if re.search(r"Crossfade|AndroidRuntime|FATAL|ExoPlayerImpl|moonlight|newpipe", l))[-60000:])
note("CRASH" if "FATAL EXCEPTION" in raw else "sem crash")
