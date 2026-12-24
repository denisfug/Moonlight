"""Extrai do APK a lista do que compilar na instalação: um .dm por formato, com a versão mínima do Android no nome."""
import glob, os, subprocess, sys
SDK = os.environ.get("ANDROID_HOME") or os.environ.get("ANDROID_SDK_ROOT") or "/usr/local/lib/android/sdk"
apk, out = sys.argv[1:3]
tool = sorted(glob.glob(f"{SDK}/cmdline-tools/*/bin/profgen"))[-1]
for api, fmt in ((28, "V0_1_0_P"), (31, "V0_1_5_S")):
    dm = f"{out}/Moonlight-{api}.dm"
    r = subprocess.run([tool, "extractProfile", "--apk", apk, "--output-dex-metadata", dm, "--profile-format", fmt], capture_output=True, text=True)
    if r.returncode or not os.path.exists(dm):
        print(r.stdout, r.stderr, subprocess.run([tool, "extractProfile", "--help"], capture_output=True, text=True)); sys.exit("profgen falhou")
    print(dm, os.path.getsize(dm))
