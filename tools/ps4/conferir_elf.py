"""Recusa um binário do PS4 com função que chama a si mesma sem fim, símbolo faltando ou
construtor estático. Foi assim que as versões 01.37 a 02.00 ficaram paradas na logo: um
`floorf` de mentira virava `jmp floorf`."""
import re, subprocess, sys
elf = sys.argv[1]; tool = lambda n: subprocess.run(["sh", "-c", f"command -v llvm-{n} || command -v llvm-{n}-18"], capture_output=True, text=True).stdout.strip() or n
bad = []
dis = subprocess.run([tool("objdump"), "-d", "--no-show-raw-insn", elf], capture_output=True, text=True).stdout
for f in re.split(r"\n(?=[0-9a-f]{8,} <)", dis):
    m = re.match(r"([0-9a-f]+) <(.+?)>:\n", f)
    if not m: continue
    start = int(m[1], 16); code = [l.split(":", 1)[1].split() for l in f.splitlines()[1:] if re.match(r"\s*[0-9a-f]+:", l)]
    code = [c for c in code if c and not c[0].startswith("nop")]
    # Pulo para o próprio começo sem nenhuma condição antes: nunca sai.
    for c in code:
        if c[0].startswith("j") and c[0] != "jmp" or c[0].startswith("ret"): break
        if c[0] in ("jmp", "callq", "call") and len(c) > 1 and re.fullmatch(r"0x[0-9a-f]+", c[1]) and int(c[1], 16) == start: bad.append(f"{m[2]} chama a si mesma para sempre"); break
    if code and all(c[0] in ("pushq", "movq") for c in code) and len(code) <= 3: bad.append(f"{m[2]} não termina")
nm = subprocess.run([tool("nm"), elf], capture_output=True, text=True).stdout
for name in ("floorf", "log", "exp", "sin", "cos", "pow", "round", "time", "strtod", "vfprintf"):
    if re.search(rf" [Ww] {name}$", nm, re.M) and name not in ("",): bad.append(f"{name} é uma versão provisória")
if " sys_sdk_jailbreak" not in nm: bad.append("sem o acesso a /data e ao pendrive (GoldHEN)")
if re.search(r"_GLOBAL__sub_I", nm): bad.append("tem construtor estático")
und = [l.split()[-1] for l in subprocess.run([tool("nm"), "-u", elf], capture_output=True, text=True).stdout.splitlines()]
libs = " ".join(und); odd = [u for u in und if not u.startswith(("sce", "_sce"))]
print(f"{len(und)} símbolos do sistema; fora do padrão sce*: {odd}")
if bad: print("\n".join("ERRO: " + b for b in bad)); sys.exit(1)
print("binário do PS4 conferido")
