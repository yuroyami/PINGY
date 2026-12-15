#!/usr/bin/env python3
"""Check every downloaded library file against its SHA-256 in dependency-checksums.txt.

The Kotlin Toolchain downloads the libraries of the project into its own Maven cache. This script
asks the toolchain for the resolved dependency graph of every module, finds the files of each
resolved library in that cache, and compares their SHA-256 with the committed list. A file with
another checksum, or a file that the list does not know, fails the check. So a mirror that serves
different bytes fails the build instead of ending up in a release.

Usage:
  python3 scripts/verify_dependencies.py           check the files (run it after a build)
  python3 scripts/verify_dependencies.py --write   write the list again after a version change

The list holds `<sha256>  <path in the cache>` lines, the format of `shasum -a 256`.
A listed file that is not in the cache was not downloaded on this machine, and the check skips it.
"""
import argparse
import hashlib
import os
import pathlib
import re
import subprocess
import sys

ROOT = pathlib.Path(__file__).resolve().parent.parent
LIST = ROOT / "dependency-checksums.txt"

# One node of the `./kotlin show dependencies` tree, for example
# "├─── org.jetbrains.kotlin:kotlin-stdlib:2.2.20 -> 2.4.21 (*)".
NODE = re.compile(r"─── (\S+)(?: -> (\S+))?(.*)$")

# Checksum and signature files from the repository, IDE downloads that no build uses (sources, javadoc and
# the API version data of androidx), and the ".flag" markers that the toolchain writes when it unpacks an archive.
SKIPPED_ENDINGS = (".sha1", ".sha256", ".sha512", ".md5", ".asc", ".lastUpdated", ".flag", "-sources.jar", "-javadoc.jar", "-versionMetadata.json")

# Hidden files, and the "~" temp files of the toolchain downloader, which can stay behind as empty files.
SKIPPED_PREFIXES = (".", "~")


def cache_root() -> pathlib.Path:
    """The Maven cache of the Kotlin Toolchain on this OS."""
    if sys.platform == "darwin":
        base = pathlib.Path.home() / "Library/Caches/JetBrains/Kotlin"
    elif sys.platform == "win32":
        base = pathlib.Path(os.environ["LOCALAPPDATA"]) / "JetBrains/Kotlin"
    else:
        base = pathlib.Path.home() / ".cache/JetBrains/Kotlin"
    return base / ".m2.cache"


def resolved_coordinates() -> set[tuple[str, str, str]]:
    """Every library (group, artifact, version) in the main and test graphs of every module."""
    command = [str(ROOT / "kotlin"), "show", "dependencies", "--all-modules", "--include-tests"]
    env = dict(os.environ, KOTLIN_CLI_NO_WELCOME_BANNER="1")
    result = subprocess.run(command, cwd=ROOT, env=env, capture_output=True, text=True)
    if result.returncode != 0:
        sys.stdout.write(result.stdout + result.stderr)
        sys.exit(f"`{' '.join(command[1:])}` failed with exit code {result.returncode}")
    found = set()
    for line in result.stdout.splitlines():
        match = NODE.search(line)
        if not match or match.group(1) == "Module" or "(c)" in match.group(3):
            continue
        # A declared dependency carries a "<module>:<platform>:" prefix. The last three parts are the coordinates.
        parts = match.group(1).split(":")
        if len(parts) < 3:
            continue
        group, artifact, version = parts[-3], parts[-2], match.group(2) or parts[-1]
        found.add((group, artifact, version))
    if not found:
        sys.exit("The toolchain listed no library. Check the output of `./kotlin show dependencies --all-modules`.")
    return found


def library_files(cache: pathlib.Path, coordinates) -> dict[str, pathlib.Path]:
    """The cache files of each library, keyed by their path in the cache."""
    files = {}
    for group, artifact, version in coordinates:
        folder = cache / group.replace(".", "/") / artifact / version
        if not folder.is_dir():
            continue
        for file in folder.iterdir():
            if file.is_file() and not file.name.startswith(SKIPPED_PREFIXES) and not file.name.endswith(SKIPPED_ENDINGS):
                files[file.relative_to(cache).as_posix()] = file
    return files


def sha256(file: pathlib.Path) -> str:
    digest = hashlib.sha256()
    with file.open("rb") as stream:
        for block in iter(lambda: stream.read(1 << 20), b""):
            digest.update(block)
    return digest.hexdigest()


def read_list() -> dict[str, str]:
    if not LIST.is_file():
        return {}
    entries = {}
    for line in LIST.read_text().splitlines():
        if line.strip() and not line.startswith("#"):
            checksum, path = line.split(None, 1)
            entries[path.strip()] = checksum
    return entries


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    parser.add_argument("--write", action="store_true", help="write dependency-checksums.txt from the files in the cache")
    args = parser.parse_args()

    cache = cache_root()
    coordinates = resolved_coordinates()
    files = library_files(cache, coordinates)
    listed = read_list()

    if args.write:
        # Keep the entries of resolved libraries whose files this machine did not download.
        folders = {f"{g.replace('.', '/')}/{a}/{v}/" for g, a, v in coordinates}
        kept = {path: checksum for path, checksum in listed.items() if path not in files and path.rsplit("/", 1)[0] + "/" in folders}
        entries = kept | {path: sha256(file) for path, file in files.items()}
        header = "# SHA-256 of every library file that the build downloads. Written by scripts/verify_dependencies.py --write.\n"
        LIST.write_text(header + "".join(f"{entries[path]}  {path}\n" for path in sorted(entries)))
        print(f"Wrote {len(entries)} checksums for {len(coordinates)} libraries to {LIST.name}.")
        return 0

    unknown, wrong = [], []
    for path, file in sorted(files.items()):
        expected = listed.get(path)
        if expected is None:
            unknown.append(path)
        elif sha256(file) != expected:
            wrong.append(path)
    for path in unknown:
        print(f"::error::no checksum for {path}")
    for path in wrong:
        print(f"::error::checksum mismatch for {path}")
    print(f"libraries={len(coordinates)} files={len(files)} unknown={len(unknown)} mismatches={len(wrong)}")
    if unknown or wrong:
        print("A changed version needs `python3 scripts/verify_dependencies.py --write`. A mismatch on an unchanged version is a different download: do not ship it.")
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main())
