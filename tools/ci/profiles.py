"""Copia os .dm (o que compilar na instalação) com a versão mínima do Android no nome."""
import json, os, shutil, sys
SRC = "android/app/build/outputs/apk/release"
meta = json.load(open(f"{SRC}/output-metadata.json"))
found = meta.get("baselineProfiles", [])
for p in found:
    for f in p["baselineProfiles"]:
        shutil.copy(f"{SRC}/{f}", f"{sys.argv[1]}/Moonlight-{p['minApi']}.dm")
print("perfis:", [p["minApi"] for p in found])
if not found: sys.exit("o Gradle não gerou os perfis")
