"""Faz o app já nascer compilado.

Instalado por fora da loja, o Android só interpreta o código até compilar de
madrugada. A lista do que compilar entra no APK, para o caminho
comum, e em dois .dm, que o atualizador do app entrega junto na instalação.
Ela sai do próprio código do APK, método por método: nem o Gradle 8.2 nem o
profgen aceitam padrões como "tudo de com.moonlight".

  python3 tools/ci/profiles.py app.apk pasta-dos-dm      (altera e reassina o APK)
"""
import glob, os, struct, subprocess, sys, zipfile
SDK = os.environ.get("ANDROID_HOME") or os.environ.get("ANDROID_SDK_ROOT") or "/usr/local/lib/android/sdk"
HERE = os.path.dirname(os.path.abspath(__file__)); KEY, PASS, ALIAS = f"{HERE}/../../android/app/debug.keystore", "android", "androiddebugkey"
if ":" in os.environ.get("CHAVE", ""):      # a chave de verdade, já gravada pelo Gradle no mesmo lugar
    KEY, PASS, ALIAS = os.path.join(os.environ.get("RUNNER_TEMP", "/tmp"), "moonlight.p12"), os.environ["CHAVE"].strip().split(":")[0], "moonlight"
os.environ["KS_PASS"] = PASS
apk, out = sys.argv[1:3]
gen = sorted(glob.glob(f"{SDK}/cmdline-tools/*/bin/profgen"))[-1]
bt = sorted(glob.glob(f"{SDK}/build-tools/3*"))[-1]
# Tudo que desenha tela ou toca mídia. Fora: o leitor do YouTube, que passa o tempo esperando a internet.
HOT = ("com/moonlight/", "androidx/", "dev/chrisbanes/", "coil/", "kotlin/", "kotlinx/", "okio/", "okhttp3/", "com/google/common/")

def methods(dex):
    """Descritores de todos os métodos com código do dex, no formato da lista de perfis."""
    u4 = lambda o, n=1: struct.unpack_from(f"<{n}I", dex, o)
    ns, so, nt, to, np, po, _, _, nm, mo, nc, co = u4(56, 12)
    def leb(o):
        v = sh = 0
        while True:
            b = dex[o]; o += 1; v |= (b & 127) << sh; sh += 7
            if b < 128: return v, o
    def string(i):
        _, o = leb(u4(so + 4 * i)[0]); return dex[o:dex.index(b"\0", o)].decode("utf-8", "surrogatepass")
    types = [string(i) for i in u4(to, nt)]
    protos = []
    for i in range(np):
        _, r, a = u4(po + 12 * i, 3)
        args = "".join(types[t] for t in struct.unpack_from(f"<{u4(a)[0]}H", dex, a + 4)) if a else ""
        protos.append(f"({args}){types[r]}")
    for i in range(nc):
        cls, data = u4(co + 32 * i)[0], u4(co + 32 * i + 24)[0]
        name = types[cls]
        if not name[1:].startswith(HOT): continue
        yield name
        if not data: continue
        sizes, o = [], data
        for _ in range(4): v, o = leb(o); sizes.append(v)
        for _ in range((sizes[0] + sizes[1]) * 2): _, o = leb(o)
        for n in sizes[2:]:
            m = 0
            for _ in range(n):
                d, o = leb(o); _, o = leb(o); code, o = leb(o); m += d
                if code:
                    _, p, nm_ = struct.unpack_from("<HHI", dex, mo + 8 * m)
                    yield f"HSP{name}->{string(nm_)}{protos[p]}"

def run(*a):
    r = subprocess.run(a, capture_output=True, text=True)
    if r.returncode: print(a, r.stdout, r.stderr, subprocess.run([a[0], *a[1:2], "--help"], capture_output=True, text=True).stdout); sys.exit("falhou")
    return r.stdout
rules = f"{out}/hot.txt"
with zipfile.ZipFile(apk) as z:
    lines = [l for n in z.namelist() if n.startswith("classes") and n.endswith(".dex") for l in methods(z.read(n))]
open(rules, "w").write("\n".join(lines) + "\n"); print("regras:", len(lines))
if "--so-regras" in sys.argv: sys.exit()
prof, meta = f"{out}/baseline.prof", f"{out}/baseline.profm"
run(gen, "bin", rules, "--apk", apk, "--output", prof, "--output-meta", meta)
mid = f"{out}/mid.apk"
def pack(extra):
    """Põe os arquivos no APK, alinha e assina de novo."""
    with zipfile.ZipFile(apk) as a, zipfile.ZipFile(mid, "w") as b:
        for i in a.infolist():
            sig = i.filename.startswith("META-INF/") and not i.filename.startswith("META-INF/services/")
            if not sig and i.filename not in extra: b.writestr(i, a.read(i), i.compress_type)
        for name, f in extra.items(): b.write(f, name, zipfile.ZIP_STORED)
    run(f"{bt}/zipalign", "-f", "-p", "4", mid, apk)
    run(f"{bt}/apksigner", "sign", "--v4-signing-enabled", "false", "--ks", KEY, "--ks-pass", "env:KS_PASS", "--key-pass", "env:KS_PASS", "--ks-key-alias", ALIAS, apk)
pack({"assets/dexopt/baseline.prof": prof, "assets/dexopt/baseline.profm": meta})
dms = {}
for api, fmt in ((28, "V0_1_0_P"), (31, "V0_1_5_S")):
    dm = dms[f"assets/turbo/{api}.dm"] = f"{out}/Moonlight-{api}.dm"
    run(gen, "extractProfile", "--apk", apk, "--output-dex-metadata", dm, "--profile-format", fmt)
pack(dms)      # o .dm só depende do código, então pode morar no próprio APK
for f in (rules, prof, meta, mid): print(os.path.basename(f), os.path.getsize(f)); os.remove(f)
for f in sorted(glob.glob(f"{out}/*.dm")): print(os.path.basename(f), os.path.getsize(f))
print(run(f"{bt}/apksigner", "verify", "--print-certs", "--min-sdk-version", "26", apk).splitlines()[1:3])
