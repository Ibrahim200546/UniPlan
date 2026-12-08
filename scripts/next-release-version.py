"""Validate the shared Android Studio/GitHub version before publishing a release."""
import json
import re
import sys
from pathlib import Path


def version_parts(value):
    if not re.fullmatch(r"(?:0|[1-9][0-9]*)(?:\.(?:0|[1-9][0-9]*)){2}", value):
        raise ValueError(f"Expected major.minor.patch, got {value!r}")
    return tuple(map(int, value.split(".")))


def next_version(minimum, previous, code):
    configured = version_parts(minimum)
    published = version_parts(previous["versionName"])
    if code < previous["versionCode"]:
        raise ValueError("A newer Android build is already published")
    if code == previous["versionCode"]:
        if configured != published:
            raise ValueError("A published build cannot change versionName")
    elif configured <= published:
        raise ValueError("Update config/version.txt above the last published version before releasing")
    return minimum


if __name__ == "__main__":
    minimum = Path("config/version.txt").read_text().strip()
    previous = json.loads(Path(sys.argv[1]).read_text())
    print(next_version(minimum, previous, int(sys.argv[2])))
