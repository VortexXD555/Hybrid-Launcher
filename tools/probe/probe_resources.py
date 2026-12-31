#!/usr/bin/env python3
"""Fast resource probe for Hybrid Launcher (no Android SDK needed).

Checks, for the app module app_hybrid:
  1. Every XML file under src/main/res and AndroidManifest.xml is well-formed.
  2. Every @drawable/@color/@string/@style/@dimen/@id/?attr reference in layouts
     and values resolves to a definition somewhere in the resources
     (generated sdp/ssp dimens and android:/framework references are allowed).
  3. Every R.id.* used by MainMenuFragment exists in BOTH the portrait and
     landscape home layouts (fragment_launcher.xml).
  4. Both home layouts keep the same set of interactive controls.
  5. No stale old package/brand references remain in the source tree.

Exit code is non-zero if any check fails, so it can gate CI.
"""
import pathlib
import re
import sys
import xml.etree.ElementTree as ET

ROOT = pathlib.Path(__file__).resolve().parents[2]
APP = ROOT / "app_hybrid"
RES = APP / "src/main/res"
JAVA = APP / "src/main/java"
MAIN_MENU = JAVA / "git/vortex/hybridlauncher/fragments/MainMenuFragment.java"
HOME_LAYOUTS = [RES / "layout/fragment_launcher.xml", RES / "layout-land/fragment_launcher.xml"]

errors = []
warnings = []


def fail(msg):
    errors.append(msg)


def rel(p):
    return p.relative_to(ROOT).as_posix()


# ---------- 1. well-formed XML ----------
xml_files = list(RES.rglob("*.xml")) + [APP / "src/main/AndroidManifest.xml"]
for f in xml_files:
    try:
        ET.parse(f)
    except ET.ParseError as e:
        fail(f"malformed XML {rel(f)}: {e}")

# ---------- collect definitions ----------
defined = {"drawable": set(), "mipmap": set(), "color": set(), "string": set(),
           "style": set(), "dimen": set(), "id": set(), "attr": set(), "layout": set()}

for d in RES.iterdir():
    if not d.is_dir():
        continue
    kind = d.name.split("-")[0]
    if kind in ("drawable", "mipmap"):
        for f in d.iterdir():
            # "name.9.png" (nine-patch) is referenced as @drawable/name
            defined[kind].add(f.name.split(".")[0])
    elif kind == "color":
        for f in d.glob("*.xml"):
            defined["color"].add(f.stem)
    elif kind == "layout":
        for f in d.glob("*.xml"):
            defined["layout"].add(f.stem)

for f in RES.glob("values*/*.xml"):
    try:
        tree = ET.parse(f)
    except ET.ParseError:
        continue
    for el in tree.getroot():
        name = el.get("name")
        if not name:
            continue
        tag = el.tag
        if tag == "color":
            defined["color"].add(name)
        elif tag == "string":
            defined["string"].add(name)
        elif tag == "style":
            defined["style"].add(name)
        elif tag in ("dimen",):
            defined["dimen"].add(name)
        elif tag in ("attr", "declare-styleable"):
            defined["attr"].add(name)
    # <item type="id"> and ids declared with @+id in layouts
for f in RES.rglob("*.xml"):
    text = f.read_text(encoding="utf-8", errors="ignore")
    defined["id"].update(re.findall(r'@\+id/([A-Za-z0-9_]+)', text))
    defined["id"].update(re.findall(r'<item[^>]*name="([A-Za-z0-9_]+)"[^>]*type="id"', text))
    defined["id"].update(re.findall(r'<item[^>]*type="id"[^>]*name="([A-Za-z0-9_]+)"', text))

# ---------- 2. resolve references ----------
REF = re.compile(r'@(\+?)(drawable|mipmap|color|string|style|dimen|id|layout)/([A-Za-z0-9_.]+)')
ATTR_REF = re.compile(r'\?attr/([A-Za-z0-9_]+)')
GENERATED_DIMEN = re.compile(r'^_?\d+(sdp|ssp|dp|sp)$')  # sdp/ssp library dimens, e.g. _36sdp
# Names this redesign owns: unresolved ones are hard failures.
OWNED = re.compile(r'^(home_|hl[A-Z]|HomeMenu|HomeNav|LauncherMenuButton|LauncherFragment|hybrid_|bg_home_|ripple_home_)')

for f in list(RES.rglob("*.xml")):
    text = f.read_text(encoding="utf-8", errors="ignore")
    for plus, kind, name in REF.findall(text):
        if kind == "id" and plus == "+":
            continue  # definition, not a reference
        if kind == "dimen" and GENERATED_DIMEN.match(name):
            continue
        if name not in defined.get(kind, set()):
            msg = f"unresolved @{kind}/{name} in {rel(f)}"
            (fail if OWNED.match(name) else warnings.append)(msg if OWNED.match(name) else msg)
    for name in ATTR_REF.findall(text):
        if name not in defined["attr"] and not name.startswith("android"):
            msg = f"unresolved ?attr/{name} in {rel(f)} (library-provided)"
            if OWNED.match(name):
                fail(msg)
            else:
                warnings.append(msg)

# Dimens referenced as @dimen/x must exist; generated sdp names are accepted above.

# ---------- 3. R.id used by MainMenuFragment ----------
code_ids = set(re.findall(r'R\.id\.([A-Za-z0-9_]+)', MAIN_MENU.read_text(encoding="utf-8")))
layout_ids = {}
for lf in HOME_LAYOUTS:
    if not lf.exists():
        fail(f"missing home layout {rel(lf)}")
        continue
    layout_ids[lf] = set(re.findall(r'android:id="@\+id/([A-Za-z0-9_]+)"', lf.read_text(encoding="utf-8")))
    # Only the ones the Java code needs for the home screen are mandatory in both.
optional_in_code = set()  # none: every R.id used by the fragment must exist in both layouts
for lf, ids in layout_ids.items():
    for missing in sorted(code_ids - ids):
        fail(f"MainMenuFragment uses R.id.{missing} but {rel(lf)} does not define it")

# ---------- 4. both home layouts keep the same controls ----------
if len(layout_ids) == 2:
    portrait, landscape = list(layout_ids.values())
    # center_guideline and decorative structure IDs may differ; controls must match.
    decor = {"skin_panel", "menu_scroll", "center_guideline"}
    diff = (portrait ^ landscape) - decor
    for name in sorted(diff):
        fail(f"home layouts differ on control '{name}' (must match in portrait and landscape)")

# ---------- 5. stale names ----------
STALE = re.compile(r'git\.artdeell\.hybridlaunch|git/artdeell/hybridlaunch|git_artdeell_hybridlaunch|hybridlauncherexec|app_mojo|MojoApplication')
for f in ROOT.rglob("*"):
    if not f.is_file() or ".git" in f.parts or f.suffix in (".jks", ".jar", ".aar", ".png", ".webp", ".so", ".ogg", ".jpg", ".zip"):
        continue
    if "tools/probe" in rel(f) or ".github" in rel(f):
        continue
    try:
        text = f.read_text(encoding="utf-8")
    except (UnicodeDecodeError, OSError):
        continue
    for m in STALE.finditer(text):
        fail(f"stale reference '{m.group(0)}' in {rel(f)}")
        break

# ---------- 5b. upstream download URLs and Jitpack coordinates must keep the upstream org ----------
# A brand rename must never rewrite external artifact hosts: the lwjgl/JRE downloads and the
# alsoft Jitpack dependency live under the MojoLauncher org, and renaming them breaks the build.
UPSTREAM_BAD = re.compile(r'github\.com/HybridLauncher/|com\.github\.HybridLauncher[:.]|jitpack\.io/com/github/HybridLauncher/')
for f in ROOT.rglob("*"):
    if not f.is_file() or ".git" in f.parts or f.suffix in (".jks", ".jar", ".aar", ".png", ".webp", ".so", ".ogg", ".jpg", ".zip"):
        continue
    if "tools/probe" in rel(f) or ".github" in rel(f):
        continue
    try:
        text = f.read_text(encoding="utf-8")
    except (UnicodeDecodeError, OSError):
        continue
    m = UPSTREAM_BAD.search(text)
    if m:
        fail(f"upstream URL/coordinate rewritten to HybridLauncher org ('{m.group(0)}') in {rel(f)}")

# ---------- 6. Java imports of app classes must resolve (catches broken package renames) ----------
app_classes = set()
for jf in JAVA.rglob("*.java"):
    m = re.search(r'^package\s+([\w.]+);', jf.read_text(encoding="utf-8", errors="ignore"), re.M)
    if m:
        app_classes.add(m.group(1) + "." + jf.stem)
for jf in JAVA.rglob("*.java"):
    text = jf.read_text(encoding="utf-8", errors="ignore")
    for imp in re.findall(r'^import\s+(?:static\s+)?(git\.vortex\.hybridlauncher\.[\w.]+);', text, re.M):
        parts = imp.split(".")
        # an import may name a class, a nested class, or a static member of a class
        ok = any(".".join(parts[:i]) in app_classes for i in range(len(parts), 2, -1))
        # R and BuildConfig are generated at build time, so they are allowed
        if not ok and not imp.endswith((".R", ".BuildConfig")):
            fail(f"unresolved import {imp} in {rel(jf)}")

# ---------- 7. attributes must be declared by the app or an allowlisted library attr ----------
# aapt2 hard-fails on an undeclared attribute used as a style item or a ?attr/ reference
# (this is how an undeclared colorBackground broke the build). Library attrs are listed in
# tools/probe/library_attrs.txt, verified against material-components 1.12.0 and androidx.
ALLOW = set()
allow_file = ROOT / "tools/probe/library_attrs.txt"
if allow_file.exists():
    ALLOW = {l.strip() for l in allow_file.read_text().splitlines() if l.strip() and not l.startswith("#")}
else:
    fail("tools/probe/library_attrs.txt is missing")
app_attrs = set()
needed_attrs = {}
for f in RES.rglob("*.xml"):
    t = f.read_text(encoding="utf-8", errors="ignore")
    app_attrs |= set(re.findall(r'<attr[^>]*name="([A-Za-z0-9_]+)"', t))
    app_attrs |= set(re.findall(r'<declare-styleable name="([A-Za-z0-9_]+)"', t))
    app_attrs |= set(re.findall(r'<item[^>]*type="id"[^>]*name="([A-Za-z0-9_]+)"', t))
    app_attrs |= set(re.findall(r'<item[^>]*name="([A-Za-z0-9_]+)"[^>]*type="id"', t))
    for name in re.findall(r'\?attr/([A-Za-z0-9_]+)', t):
        needed_attrs.setdefault(name, rel(f))
    for st in re.findall(r'<style\b.*?</style>', t, re.S):
        for name in re.findall(r'<item name="([^"]+)"', st):
            if not name.startswith(("android:", "@")) and ":" not in name:
                needed_attrs.setdefault(name, rel(f))
for name, where in sorted(needed_attrs.items()):
    if name in app_attrs or name in ALLOW:
        continue
    fail(f"attribute '{name}' used in {where} is not declared by the app or in library_attrs.txt")

# ---------- report ----------
for w in warnings:
    print("WARN:", w)
for e in errors:
    print("FAIL:", e)
print(f"\nprobe: {len(xml_files)} XML files checked, {len(errors)} error(s), {len(warnings)} warning(s)")
sys.exit(1 if errors else 0)
