import json
import plistlib
import re
import sys
from datetime import date
from pathlib import Path

REPOSITORY = "https://github.com/Tamrakar182/Collector"

ipa = Path(sys.argv[1])
info = plistlib.loads(Path(sys.argv[2]).read_bytes())
version = info["CFBundleShortVersionString"]
changelog = Path("CHANGELOG.md").read_text()
section = re.search(rf"^## {re.escape(version)}\n(.*?)(?=^## |\Z)", changelog, re.M | re.S)
if not section:
    sys.exit(f"CHANGELOG.md has nothing about {version}.")

source = {
    "name": "Collector",
    "identifier": "np.com.manjultamrakar.collector.source",
    "website": REPOSITORY,
    "apps": [
        {
            "name": "Collector",
            "bundleIdentifier": info["CFBundleIdentifier"],
            "developerName": "Manjul Tamrakar",
            "subtitle": "An infinite canvas for photos and found things.",
            "localizedDescription": "Drop pictures in, cut stickers out of them, and arrange them however you like. "
            "Everything stays on your device unless you share it.",
            "iconURL": "https://raw.githubusercontent.com/Tamrakar182/Collector/main/docs/images/icon.png",
            "tintColor": "#FF5C35",
            "category": "photo-video",
            "versions": [
                {
                    "version": version,
                    "buildVersion": info["CFBundleVersion"],
                    "date": date.today().isoformat(),
                    "localizedDescription": section[1].strip(),
                    "downloadURL": f"{REPOSITORY}/releases/download/v{version}/{ipa.name}",
                    "size": ipa.stat().st_size,
                    "minOSVersion": info["MinimumOSVersion"],
                }
            ],
            "appPermissions": {
                "entitlements": [],
                "privacy": {key: value for key, value in info.items() if re.fullmatch(r"NS\w+UsageDescription", key)},
            },
        }
    ],
}
print(json.dumps(source, indent=2, ensure_ascii=False))
