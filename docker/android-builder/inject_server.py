#!/usr/bin/env python3
"""Подставляет SIGNALB_PUBLIC_URL как адрес сервера по умолчанию в исходниках Android."""

from __future__ import annotations

import os
import pathlib
import sys

DEFAULT_URL = "http://10.0.2.2:6070"
ROOT = pathlib.Path(os.environ.get("ANDROID_SRC", "/src"))
PUBLIC_URL = os.environ.get("SIGNALB_PUBLIC_URL", "").strip().rstrip("/")
BRANCH = os.environ.get("SIGNALB_ANDROID_BRANCH", "").strip()
SKIP_SUFFIXES = {".apk", ".jar", ".png", ".jpg", ".webp", ".so", ".keystore"}
TEXT_SUFFIXES = {".kt", ".kts", ".java", ".xml", ".properties", ".gradle"}


def main() -> int:
    if not PUBLIC_URL:
        print("SIGNALB_PUBLIC_URL пуст — нечего прописывать в APK", file=sys.stderr)
        return 1
    if not ROOT.is_dir():
        print(f"Нет каталога исходников {ROOT}", file=sys.stderr)
        return 1

    local_properties = ROOT / "local.properties"
    local_properties.write_text(f"sdk.dir={os.environ.get('ANDROID_HOME', '/opt/android-sdk')}\n", encoding="utf-8")

    app_gradle = ROOT / "app" / "build.gradle.kts"
    if app_gradle.exists():
        app_text = app_gradle.read_text(encoding="utf-8")
        if "buildToolsVersion" not in app_text and "compileSdk = 35" in app_text:
            app_text = app_text.replace(
                "compileSdk = 35",
                'compileSdk = 35\n    buildToolsVersion = "35.0.0"',
                1,
            )
            app_gradle.write_text(app_text, encoding="utf-8")
            print("Для сборки задан buildToolsVersion 35.0.0")

    gradle_properties = ROOT / "gradle.properties"
    existing = gradle_properties.read_text(encoding="utf-8") if gradle_properties.exists() else ""
    lines = [
        line
        for line in existing.splitlines()
        if not line.startswith("signalbPublicUrl=") and not line.startswith("signalbBranch=")
    ]
    lines.append(f"signalbPublicUrl={PUBLIC_URL}")
    if BRANCH:
        lines.append(f"signalbBranch={BRANCH}")
        print(f"Ветка сборки: {BRANCH}")
    gradle_properties.write_text("\n".join(lines) + "\n", encoding="utf-8")

    replaced = 0
    for path in ROOT.rglob("*"):
        if not path.is_file() or path.suffix.lower() in SKIP_SUFFIXES:
            continue
        if path.suffix.lower() not in TEXT_SUFFIXES and path.name not in {"gradle.properties"}:
            continue
        if any(part in {".git", "build", ".gradle"} for part in path.parts):
            continue
        text = path.read_text(encoding="utf-8")
        if DEFAULT_URL not in text:
            continue
        path.write_text(text.replace(DEFAULT_URL, PUBLIC_URL), encoding="utf-8")
        replaced += 1

    print(f"Адрес сервера по умолчанию: {PUBLIC_URL}. Обновлено файлов: {replaced}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
