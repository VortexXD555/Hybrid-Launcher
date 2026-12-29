#!/usr/bin/env python3
"""Write one line per declared activity: '<short-name> <fully.qualified.Class>' to out/activities.txt."""
import pathlib, xml.etree.ElementTree as ET

ROOT = pathlib.Path(__file__).resolve().parents[2]
ANDROID = "{http://schemas.android.com/apk/res/android}"
manifest = ET.parse(ROOT / "app_hybrid/src/main/AndroidManifest.xml").getroot()
namespace = "git.vortex.hybridlauncher"  # must match build.gradle namespace
out = ROOT / "out"
out.mkdir(exist_ok=True)
lines = []
for el in manifest.iter("activity"):
    name = el.get(ANDROID + "name")
    fq = namespace + name if name.startswith(".") else name
    short = fq.split(".")[-1]
    lines.append(f"{short} {fq}")
(out / "activities.txt").write_text("\n".join(lines) + "\n")
print("\n".join(lines))
