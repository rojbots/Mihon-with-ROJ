"""Validate localized keys, reader controls and format arguments without network access."""
import json
import re
from collections import Counter
from pathlib import Path
from xml.etree import ElementTree as ET

base = Path("i18n/src/commonMain/moko-resources")
assets = Path("app/src/main/assets/roj-l10n")
source = Path("app/src/main/java")
expected = set(json.loads((assets / "en.json").read_text()))
controls = set()
errors = []
for f in source.rglob("*"):
    if f.suffix in {".kt", ".java"}:
        for literal in re.findall(r'(?:RojUi\.translate|rojLabel|\blabel)\(\s*"([^"\n]+)"', f.read_text()):
            if re.search("[أ-ي]", literal) and "$" not in literal:
                controls.add(literal.strip())
if controls - expected:
    errors.append(("Missing labels", sorted(controls - expected)))

def resources(lang, name):
    path = base / lang / (name + ".xml")
    return {
        e.get("name"): e for e in ET.parse(path).getroot()
        if e.get("translatable") != "false"
    }

def args(text):
    return Counter(re.findall(r"%(?:[0-9]+\$)?[dfs]", text or ""))

files = sorted(assets.glob("*.json"))
for f in files:
    strings = json.loads(f.read_text())
    if strings.keys() != expected or not all(isinstance(s, str) and s.strip() for s in strings.values()):
        errors.append(("Missing or empty translation", f.name))
for tag in ["ar"] + [f.stem for f in files if f.stem != "en"]:
    for name in ["strings", "plurals"]:
        translated = resources(tag.replace("-", "-r"), name)
        for key, original in resources("base", name).items():
            if key not in translated:
                errors.append((tag, key, "absent"))
            elif name == "strings" and args(original.text) != args(translated[key].text):
                errors.append((tag, key, "format"))
if errors:
    raise SystemExit(str(errors[:25]) + f" ({len(errors)} errors)")
print(f"{len(files)+1} locale configurations, {len(expected)} ROJ keys, {len(controls)} literal call sites, all resource keys present")
