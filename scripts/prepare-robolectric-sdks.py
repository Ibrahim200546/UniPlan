"""Prefetch official, checksum-pinned Robolectric 4.14.1 test SDKs into a flat local cache."""
import hashlib
from pathlib import Path
import subprocess
import sys
import tempfile

REPOSITORIES = (
    "https://maven-central.storage-download.googleapis.com/maven2",
    "https://repo.maven.apache.org/maven2",
)
ARTIFACT = "org/robolectric/android-all-instrumented"
# API 28, 33 and 34 appear in @Config. API 35 is the build's resource SDK.
SDKS = {
    "9-robolectric-4913185-2-i7": "24687b9ea919eb20f5e27e47274f2aa711e98eb332d4769d34044a3b4952a71393831d0a3f61ba726dc8fe220673a76138c11a0716f304999e5b029146fe88eb",
    "13-robolectric-9030017-i7": "0ffcb15c867dcfd87e57b6eef601067de84d23db0e818f8ea8a6035745482a144e91eb65a7f532dd9614ce27eba67204b117b7185058c2aac074dcb26e62acc9",
    "14-robolectric-10818077-i7": "7cdc0b1306e7865f1acd25a363073149654caee5b8e278c5ae37ff4724185724eff39f0b0111800b521e640bb28698d9d2e655134a801569a0f07470e7b5f455",
    "15-robolectric-12650502-i7": "87bdd0341838f5f630e1ff412ab29cb2f06e0f8cb7751f14679d11b4ee6084873001f8f6a8581ae6e139fa7c9a654b632412827430f984ebecc3c2588674f7e7",
}


def checksum(path):
    with path.open("rb") as jar:
        return hashlib.file_digest(jar, "sha512").hexdigest()


def prepare(directory, sdks=SDKS):
    directory.mkdir(parents=True, exist_ok=True)
    for version, digest in sdks.items():
        target = directory / f"android-all-instrumented-{version}.jar"
        if target.is_file() and checksum(target) == digest:
            continue
        # Unverified or incomplete downloads never occupy the resolved artifact path.
        with tempfile.TemporaryDirectory(dir=directory) as staging:
            temp = Path(staging) / target.name
            for repository in REPOSITORIES:
                temp.unlink(missing_ok=True)
                result = subprocess.run(
                    ["curl", "--fail", "--silent", "--show-error", "--location",
                     "--proto", "=https", "--proto-redir", "=https", "--connect-timeout", "20",
                     "--max-time", "120", "--retry", "2", "--retry-all-errors", "--retry-max-time", "180",
                     "--output", str(temp), f"{repository}/{ARTIFACT}/{version}/{target.name}"],
                )
                if result.returncode == 0:
                    break
                print(f"{repository} download failed for {target.name}; trying next source", flush=True)
            else:
                raise RuntimeError(f"Could not download Robolectric SDK: {target.name}")
            if checksum(temp) != digest:
                raise RuntimeError(f"Robolectric SDK checksum mismatch: {target.name}")
            temp.replace(target)
        print(f"Verified {target.name}", flush=True)


if __name__ == "__main__":
    prepare(Path(sys.argv[1]))
