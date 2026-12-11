import argparse
import json
import re
import shutil
import sys
import tempfile
import hashlib
import os
from contextlib import contextmanager

sys.dont_write_bytecode = True
from check_family import SKILL, SKILL_PATH
from pathlib import Path
from xml.sax.saxutils import escape

p = argparse.ArgumentParser()
p.add_argument("--root", type=Path, required=True)
p.add_argument("--name", required=True)
p.add_argument("--title", required=True)
p.add_argument("--package", required=True)
p.add_argument("--starter", choices=("counter", "directory"), default="counter", help="Initial screen flow for the new module")
p.add_argument("--offset", type=int, default=0)
a = p.parse_args()
if not re.fullmatch(r"[a-z][a-z0-9-]{0,39}", a.name):
    p.error("Invalid module slug")
if not re.fullmatch(r"[a-z][a-z0-9]*(\.[a-z][a-z0-9]*)+", a.package):
    p.error("Invalid package name")
if not 0 <= a.offset < 2100000000 or not re.fullmatch(r"[A-Za-z0-9][A-Za-z0-9 &-]{0,59}", a.title):
    p.error("Invalid offset or app title")

# Kotlin files use this name directly in their package declaration.
kotlin_keywords = set("as break class continue do else false for fun if in interface is null object package return super this throw true try typealias typeof val var when while".split())
if kotlin_keywords.intersection(a.package.split(".")):
    p.error("Package segments must be valid unquoted Kotlin identifiers")


@contextmanager
def registry_lock(root):
    # A local OS lock is released even if the generator is killed. It also covers first initialization.
    key = hashlib.sha256(os.fsencode(os.path.normcase(str(root)))).hexdigest()
    with (Path(tempfile.gettempdir()) / ("pixel-apk-" + key + ".lock")).open("a+b") as lock:
        if os.name == "nt":
            import msvcrt
            if lock.tell() == 0:
                lock.write(b"0")
                lock.flush()
            lock.seek(0)
            msvcrt.locking(lock.fileno(), msvcrt.LK_LOCK, 1)
        else:
            import fcntl
            fcntl.flock(lock, fcntl.LOCK_EX)
        yield


template = Path(__file__).resolve().parent.parent / "assets" / "template-monorepo"
root = a.root.resolve()
registry = root / "apps.json"
module = root / "apps" / a.name
with registry_lock(root):
    if not registry.exists():
        if root.exists() and any(root.iterdir()):
            p.error("Initialize in an empty directory or use an existing pixel-apk monorepo")
        if root.is_relative_to(SKILL):
            p.error("Generate outside the source skill")
        shutil.copytree(template / "project", root, dirs_exist_ok=True)
        shutil.copytree(SKILL, root / SKILL_PATH, ignore=shutil.ignore_patterns("__pycache__", "*.pyc"))
    # Every app starts on the owner's shared look: the :family module (theme, rows, switches, morphing
    # icons, haptics, splash handoff) and its rules, copied once into the monorepo.
    kit = template.parent / "family-kit"
    if not (root / "family").exists():
        shutil.copytree(kit, root / "family")
        (root / "docs").mkdir(exist_ok=True)
        shutil.copy(kit / "docs" / "FAMILY-STYLE.md", root / "docs" / "FAMILY-STYLE.md")
    apps = json.loads(registry.read_text(encoding="utf-8"))
    if module.exists() or any(x["name"] == a.name or x["package"] == a.package for x in apps):
        p.error("App slug or package already exists")
    shutil.copytree(template / "module", module)
    if a.starter == "directory":
        shutil.copytree(SKILL / "assets/starters/directory", module, dirs_exist_ok=True)
    for path in module.rglob("*"):
        if path.is_file():
            value = path.read_text(encoding="utf-8")
            for old, new in {"@PACKAGE@": a.package, "@TITLE@": escape(a.title), "@OFFSET@": str(a.offset)}.items():
                value = value.replace(old, new)
            path.write_text(value, encoding="utf-8")
    # The owner's generated icon for this app, if one is stored in assets/icons/<slug>/color.png
    # (see references/icons.md): adaptive foreground, themed monochrome layer, white background.
    icon = template.parent / "icons" / a.name / "color.png"
    if icon.exists():
        import subprocess
        done = subprocess.run([sys.executable, str(Path(__file__).with_name("make_icon.py")), str(icon),
                               str(module / "src" / "main" / "res")])
        if done.returncode == 0:
            (root / "docs" / "icon").mkdir(parents=True, exist_ok=True)
            shutil.copy(icon, root / "docs" / "icon" / (a.name + ".png"))
        else:
            print("WARNING: icon not generated (needs Pillow and numpy); the template icon stays", file=sys.stderr)
    apps.append({"name": a.name, "package": a.package, "offset": a.offset})
    tmp = registry.with_suffix(".tmp")
    tmp.write_text(json.dumps(apps, indent=2) + "\n", encoding="utf-8")
    tmp.replace(registry)
    print(module)

