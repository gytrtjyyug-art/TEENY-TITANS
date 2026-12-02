import pathlib
import re
import sys

# Uso: python3 patch_smali.py <pasta_do_apktool>
root = pathlib.Path(sys.argv[1])
matches = list(root.glob("smali*/com/unity3d/player/UnityPlayerActivity.smali"))
if len(matches) != 1:
    sys.exit(f"UnityPlayerActivity.smali não encontrado ({len(matches)} resultados)")

path = matches[0]
text = path.read_text(encoding="utf-8")

if "Lcom/ttmod/SaveButton;" in text:
    sys.exit("O botão já foi injetado")

CALL = "    invoke-static {p0}, Lcom/ttmod/SaveButton;->install(Landroid/app/Activity;)V\n"

# Pega o método onCreate inteiro.
m = re.search(r"\.method [^\n]*onCreate\(Landroid/os/Bundle;\)V.*?\.end method", text, re.S)
if not m:
    sys.exit("Método onCreate não encontrado")

body = m.group(0)
idx = body.rfind("    return-void")
if idx == -1:
    sys.exit("return-void não encontrado dentro do onCreate")

new_body = body[:idx] + CALL + body[idx:]
path.write_text(text[:m.start()] + new_body + text[m.end():], encoding="utf-8")
print("Botão injetado em", path)
