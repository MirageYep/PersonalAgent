#!/usr/bin/env python3
"""Writes app/src/main/assets/licenses/third_party.json (Settings > Open-source licenses).

Run after changing dependencies: ./scripts/update-licenses.py
Reads what the release build really ships (releaseRuntimeClasspath) and the license in each library's POM from the
local Gradle cache. Stops when a library or license is unknown, so nothing is listed wrongly or left out.
"""
import json
import re
import subprocess
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
OUT = ROOT / "app/src/main/assets/licenses"
CACHE = Path.home() / ".gradle/caches/modules-2/files-2.1"

# Group prefix -> name shown in the app. The first match wins.
PROJECTS = [
    ("androidx.", "AndroidX and Jetpack Compose"),
    ("org.jetbrains.compose", "Compose Multiplatform"),
    ("org.jetbrains.androidx", "Compose Multiplatform"),
    ("org.jetbrains.kotlinx", "Kotlin libraries (kotlinx)"),
    ("org.jetbrains", "Kotlin"),
    ("io.ktor", "Ktor"),
    ("io.coil-kt", "Coil"),
    ("com.squareup", "OkHttp and Okio"),
    ("com.mikepenz", "Multiplatform Markdown Renderer"),
    ("dev.snipme", "Highlights"),
    ("com.google.dagger", "Dagger and Hilt"),
    ("com.google.crypto.tink", "Tink"),
    ("com.google.code.gson", "Gson"),
    ("com.google.accompanist", "Accompanist"),
    ("com.google.zxing", "ZXing"),
    ("com.google.", "Guava and Java annotations"),
    ("jakarta.inject", "Jakarta and javax Inject"),
    ("javax.inject", "Jakarta and javax Inject"),
    ("org.jspecify", "JSpecify"),
    ("org.slf4j", "SLF4J"),
]
APACHE = {
    "The Apache Software License, Version 2.0",
    "The Apache License, Version 2.0",
    "Apache License, Version 2.0",
    "Apache-2.0",
    "Apache 2.0",
}
# Licenses that the library's own POM only inherits.
INHERITED = {
    "org.slf4j": "MIT",
    "com.google.guava": "Apache-2.0",
    "com.google.zxing": "Apache-2.0",
    "com.google.auto.value": "Apache-2.0",
}
# Libraries whose POM names a second license, for code inside them that EXTRA lists.
CONTAINS = {"androidx.camera:camera-core": "BSD-3-Clause"}
FILES = {"Apache-2.0": "Apache-2.0.txt", "MIT": "MIT-slf4j.txt"}

# Shipped with a license text of its own, or not (separately) a Gradle dependency.
EXTRA = [
    ("Protocol Buffers", "BSD-3-Clause", "BSD-3-Clause-protobuf.txt", ["inside DataStore and Tink"]),
    ("Checker Framework", "MIT", "MIT-checkerframework.txt", ["org.checkerframework:checker-qual"]),
    ("libyuv", "BSD-3-Clause", "BSD-3-Clause-libyuv.txt", ["inside CameraX"]),
    ("Material Symbols", "Apache-2.0", "Apache-2.0.txt", ["icons"]),
    ("Inter", "OFL-1.1", "OFL-inter.txt", ["font"]),
    ("Newsreader", "OFL-1.1", "OFL-newsreader.txt", ["font"]),
    ("JetBrains Mono", "OFL-1.1", "OFL-jetbrainsmono.txt", ["font"]),
    ("models.dev", "MIT", "MIT-modelsdev.txt", ["public price lists, read on request"]),
]


def shipped():
    text = subprocess.run(
        ["./gradlew", "--offline", ":app:dependencies", "--configuration", "releaseRuntimeClasspath", "--console=plain"],
        cwd=ROOT, check=True, capture_output=True, text=True,
    ).stdout
    found = set()
    for line in text.splitlines():
        m = re.search(r"--- ([\w.\-]+):([\w.\-]+)(?::(\{[^}]*\}|[^\s]+))?(?: -> ([^\s]+))?", line)
        if m:
            found.add((m[1], m[2], m[4] or m[3]))
    return sorted(found)


def license_of(group, artifact, version):
    if group in INHERITED:
        return INHERITED[group]
    if artifact in ("datastore-preferences-external-protobuf", "checker-qual"):
        return None  # Protocol Buffers and Checker Framework, see EXTRA
    poms = list((CACHE / group / artifact / version).glob("*/*.pom"))
    if not poms:
        sys.exit(f"No POM in the Gradle cache: {group}:{artifact}:{version}")
    names = [n.strip() for n in re.findall(r"<license>.*?<name>(.*?)</name>", poms[0].read_text(), re.S)]
    if CONTAINS.get(f"{group}:{artifact}") in names:
        names.remove(CONTAINS[f"{group}:{artifact}"])
    if len(names) != 1 or names[0] not in APACHE:
        sys.exit(f"Check the license of {group}:{artifact}:{version}: {names}")
    return "Apache-2.0"


def main():
    entries = {}
    for group, artifact, version in shipped():
        license_id = license_of(group, artifact, version)
        if license_id is None:
            continue
        name = next((n for prefix, n in PROJECTS if group.startswith(prefix)), None)
        if name is None:
            sys.exit(f"Add {group} to PROJECTS")
        entries.setdefault((name, license_id), set()).add(f"{group}:{artifact}")
    rows = [(name, lic, FILES[lic], sorted(parts)) for (name, lic), parts in entries.items()] + EXTRA
    rows.sort(key=lambda r: r[0].lower())
    for row in rows:
        if not (OUT / row[2]).is_file():
            sys.exit(f"Missing license text: {row[2]}")
    data = [dict(zip(("name", "license", "file", "components"), row)) for row in rows]
    (OUT / "third_party.json").write_text(json.dumps(data, indent=1, ensure_ascii=False) + "\n")
    print(f"{len(data)} entries")


if __name__ == "__main__":
    main()
