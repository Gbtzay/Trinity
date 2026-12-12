"""Collect a single Trinity version or verify an already downloaded release."""

import argparse
import re
import shutil
import zipfile
from pathlib import Path

from prepare import REPO, digest, project_version


def artifacts(version):
    if not re.fullmatch(r"[0-9][A-Za-z0-9.+_-]*", version):
        raise ValueError("Invalid release version")
    return {
        f"trinity-runtime-{version}-all.jar": "trinity-runtime-neoforge",
        f"trinity-early-locator-{version}-all.jar": "trinity-runtime-neoforge",
        f"trinity-installer-{version}-all.jar": "trinity-installer",
        f"trinity-doctor-{version}.jar": "trinity-doctor",
    }


def checksums(folder, version):
    names = set(artifacts(version))
    if {p.name for p in folder.glob("*.jar")} != names:
        raise ValueError(f"Expected exactly four Trinity {version} JARs in {folder}")
    license_text = (REPO / "LICENSE").read_text(encoding="utf-8")
    result = {}
    for name in sorted(names):
        path = folder / name
        with zipfile.ZipFile(path) as jar:
            if jar.testzip() is not None:
                raise ValueError(f"Corrupt archive: {name}")
            entry = "META-INF/LICENSE-Trinity.txt"
            if (
                jar.namelist().count(entry) != 1
                or jar.read(entry).decode().replace("\r\n", "\n") != license_text
            ):
                raise ValueError(f"Missing or incorrect license: {name}")
        result[name] = digest(path)
    return result


def verify(folder, version):
    lines = (folder / "SHA256SUMS.txt").read_text(encoding="utf-8").splitlines()
    expected = checksums(folder, version)
    if sorted(lines) != sorted(f"{sha}  {name}" for name, sha in expected.items()):
        raise ValueError("SHA256SUMS.txt does not match the four release files")
    return expected


def collect(folder, version):
    folder.mkdir(parents=True, exist_ok=False)
    for name, module in artifacts(version).items():
        shutil.copy2(REPO / module / "build/libs" / name, folder / name)
    manifest = checksums(folder, version)
    (folder / "SHA256SUMS.txt").write_text(
        "".join(f"{sha}  {name}\n" for name, sha in manifest.items()),
        encoding="utf-8",
        newline="\n",
    )


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("folder", type=Path)
    parser.add_argument(
        "--verify", action="store_true", help="Check existing files without writing"
    )
    parser.add_argument("--version", default=project_version())
    args = parser.parse_args()
    if not args.verify:
        collect(args.folder, args.version)
    for filename, checksum in verify(args.folder, args.version).items():
        print(checksum, filename)
