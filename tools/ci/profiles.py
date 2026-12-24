"""Faz o app já nascer compilado.

Instalado por fora da loja, o Android só interpreta o código até compilar de
madrugada. A lista do que compilar (hot-code.txt) entra no APK, para o caminho
comum, e em dois .dm, que o atualizador do app entrega junto na instalação.
O Gradle 8.2 descarta padrões com ** nessa lista, por isso ela é montada aqui.

  python3 tools/ci/profiles.py app.apk pasta-dos-dm      (altera e reassina o APK)
"""
import glob, os, subprocess, sys, zipfile
SDK = os.environ.get("ANDROID_HOME") or os.environ.get("ANDROID_SDK_ROOT") or "/usr/local/lib/android/sdk"
HERE = os.path.dirname(os.path.abspath(__file__)); KEY = f"{HERE}/../../android/app/debug.keystore"
apk, out = sys.argv[1:3]
gen = sorted(glob.glob(f"{SDK}/cmdline-tools/*/bin/profgen"))[-1]
bt = sorted(glob.glob(f"{SDK}/build-tools/3*"))[-1]
def run(*a):
    r = subprocess.run(a, capture_output=True, text=True)
    if r.returncode: print(a, r.stdout, r.stderr, subprocess.run([a[0], *a[1:2], "--help"], capture_output=True, text=True).stdout); sys.exit("falhou")
    return r.stdout
prof, meta = f"{out}/baseline.prof", f"{out}/baseline.profm"
run(gen, "bin", f"{HERE}/hot-code.txt", "--apk", apk, "--output", prof, "--output-meta", meta)
mid = f"{out}/mid.apk"
with zipfile.ZipFile(apk) as a, zipfile.ZipFile(mid, "w") as b:
    for i in a.infolist():
        if not i.filename.startswith(("assets/dexopt/", "META-INF/")) or i.filename.startswith("META-INF/services/"): b.writestr(i, a.read(i), i.compress_type)
    b.write(prof, "assets/dexopt/baseline.prof", zipfile.ZIP_STORED); b.write(meta, "assets/dexopt/baseline.profm", zipfile.ZIP_STORED)
run(f"{bt}/zipalign", "-f", "-p", "4", mid, apk)
run(f"{bt}/apksigner", "sign", "--ks", KEY, "--ks-pass", "pass:android", "--key-pass", "pass:android", "--ks-key-alias", "androiddebugkey", apk)
for api, fmt in ((28, "V0_1_0_P"), (31, "V0_1_5_S")):
    run(gen, "extractProfile", "--apk", apk, "--output-dex-metadata", f"{out}/Moonlight-{api}.dm", "--profile-format", fmt)
for f in (prof, meta, mid): print(os.path.basename(f), os.path.getsize(f)); os.remove(f)
for f in sorted(glob.glob(f"{out}/*.dm")): print(os.path.basename(f), os.path.getsize(f))
print(run(f"{bt}/apksigner", "verify", "--print-certs", "--min-sdk-version", "26", apk).splitlines()[1:3])
