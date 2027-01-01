#!/usr/bin/env python3
"""Check Square HW attribution in the source checkout and optionally in an APK."""
import argparse
from pathlib import Path
import xml.etree.ElementTree as ET
from zipfile import ZipFile

ROOT = Path(__file__).resolve().parents[1]
MAIN = ROOT / "app/src/main"
ASSETS = MAIN / "assets/licenses"


def require(condition, reason):
    if not condition:
        raise SystemExit(reason)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("apk", nargs="?", type=Path)
    args = parser.parse_args()
    notices = {p.name: p.read_bytes() for p in ASSETS.glob("*.txt")}
    required = {
        "GPL-3.0.txt", "AGPL-3.0.txt", "LGPL-2.1.txt", "GCC-exception-3.1.txt",
        "MPL-2.0.txt", "NOTICE-Square-HW.txt", "NOTICE-visual-assets.txt",
        "Debian-libc6.txt", "Debian-gcc-14-base.txt", "PFFFT.txt", "EJS-dependencies.txt",
        "UNLICENSE.txt", "InstrumentSerif-OFL.txt", "RobotoFlex-OFL.txt", "Inter-OFL.txt",
        *(f"LICENSE-{name}.txt" for name in (
            "backdrop", "c-vector", "ebur128", "librespot", "liquid-glass", "phosphor-icon",
            "phosphor-icons", "quickjs", "quickjs-kt", "rive-android",
        )),
    }
    require(required <= notices.keys(), f"Missing licence texts: {required - notices.keys()}")
    for name, text in notices.items():
        require(text.decode("utf-8").strip(), f"Empty notice: {name}")
    require((ROOT / "LICENSE").read_text("utf-8").splitlines() ==
            notices["GPL-3.0.txt"].decode().splitlines(), "Bundled GPL differs from LICENSE")
    require(b"END OF TERMS AND CONDITIONS" in notices["AGPL-3.0.txt"], "Incomplete AGPL")
    for path in (MAIN / "res").glob("values*/strings.xml"):
        label = ET.parse(path).find("./string[@name='app_name']")
        if label is not None or path.parent.name == "values":
            require(label is not None and label.text == "Square HW", f"Wrong label in {path}")
    if args.apk:
        with ZipFile(args.apk) as apk:
            for name, expected in notices.items():
                require(apk.read(f"assets/licenses/{name}") == expected, f"APK mismatch: {name}")
    print(f"Checked Square HW labels and {len(notices)} bundled notices")


if __name__ == "__main__":
    main()
