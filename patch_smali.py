import pathlib
import re
import sys
import xml.etree.ElementTree as ET

ANDROID = "http://schemas.android.com/apk/res/android"
UNITY_ACTIVITY = "com.unity3d.player.UnityPlayerActivity"
PORTRAIT_MAX_ASPECT = "1.7778"  # 16:9, with portrait orientation kept from the APK


def patch_unity_window(manifest_path):
    # Preserve existing namespace prefixes in APKTool's decoded manifest.
    for _, (prefix, uri) in ET.iterparse(manifest_path, events=("start-ns",)):
        if not re.fullmatch(r"ns\d+", prefix):
            ET.register_namespace(prefix, uri)
    tree = ET.parse(manifest_path, parser=ET.XMLParser(target=ET.TreeBuilder(insert_comments=True)))
    name = f"{{{ANDROID}}}name"
    matches = [node for node in tree.findall("./application/activity")
               if node.get(name) == UNITY_ACTIVITY]
    if len(matches) != 1:
        raise ValueError(f"AndroidManifest.xml: esperava uma UnityPlayerActivity, encontrei {len(matches)}")
    activity = matches[0]
    aspect = f"{{{ANDROID}}}maxAspectRatio"
    resize = f"{{{ANDROID}}}resizeableActivity"
    activity.set(aspect, PORTRAIT_MAX_ASPECT)
    activity.set(resize, "false")
    tree.write(manifest_path, encoding="utf-8", xml_declaration=True)
    updated = ET.parse(manifest_path).find("./application/activity[@%s='%s']" % (name, UNITY_ACTIVITY))
    if updated is None or updated.get(aspect) != PORTRAIT_MAX_ASPECT or updated.get(resize) != "false":
        raise ValueError("Nao foi possivel confirmar a proporcao da UnityPlayerActivity")
    print(f"Janela Unity: proporcao maxima {PORTRAIT_MAX_ASPECT} (16:9); orientacao original preservada.")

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
patch_unity_window(root / "AndroidManifest.xml")
path.write_text(text[:m.start()] + new_body + text[m.end():], encoding="utf-8")
print("Botão injetado em", path)
