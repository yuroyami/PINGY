#!/usr/bin/env python3
"""Fails when a release APK calls a Java library API that its minSdk does not have.

The app builds without core library desugaring, because the Kotlin Toolchain has no setting for it.
Without desugaring, such a call crashes on older devices with NoSuchMethodError. Android Lint checks
only the app module, so this check reads the dex code of the whole APK instead.

It reads every java.* and javax.* call in the APK and looks up its API level in api-versions.xml of
the newest installed SDK platform. These calls are allowed, because they run only where the API exists:
- calls inside the API outlines that R8 and D8 write for guarded calls ($$ExternalSyntheticApiModelOutline),
- super calls inside an override of the same method,
- the callers in ALLOWED, each with a reason.

Usage: scripts/check_apk_api_level.py <app module> [min sdk]
Build the release APK first: ./kotlin build -v release -p android -m <app module>
The optional min sdk replaces the one of the APK, to see the check fail on a lower level.
"""
import os
import re
import subprocess
import sys
import tempfile
import xml.etree.ElementTree as ET
import zipfile

# Deobfuscated caller class -> reason. Keep each entry short and checkable.
ALLOWED = {
    "kotlinx.serialization.internal.ClassValueReferences":
        "kotlinx.serialization uses ClassValue only after it checks that the class exists",
}

INVOKE = re.compile(r"(invoke-[a-z/-]+) \{[^}]*\}, L([^;]+);\.([^:]+):(\([^)]*\)\S+)")
CLASS = re.compile(r"Class descriptor\s*: 'L([^;]+);'")
METHOD_NAME = re.compile(r"^\s+name\s+: '([^']+)'")


def fail(message: str) -> None:
    print(message, file=sys.stderr)
    sys.exit(2)


def newest(paths: list[str]) -> str:
    def key(path: str) -> list[int]:
        return [int(part) for part in re.findall(r"\d+", os.path.basename(path.rstrip("/")))]

    return sorted(paths, key=key)[-1]


def api_levels(api_xml: str) -> dict:
    """Class name -> (class level, {method signature: level}, parent class names) for java/ and javax/."""
    def level(value: str | None, default: float) -> float:
        return float(value.split(":")[0]) if value else default

    classes = {}
    for cls in ET.parse(api_xml).getroot().iter("class"):
        name = cls.get("name")
        if not name.startswith(("java/", "javax/")):
            continue
        since = level(cls.get("since"), 1)
        methods = {m.get("name"): level(m.get("since"), since) for m in cls.iter("method")}
        parents = [e.get("name") for e in cls if e.tag in ("extends", "implements")]
        classes[name] = (since, methods, parents)
    return classes


def method_level(classes: dict, owner: str, signature: str, seen: set | None = None) -> float | None:
    seen = seen if seen is not None else set()
    if owner in seen or owner not in classes:
        return None
    seen.add(owner)
    since, methods, parents = classes[owner]
    if signature in methods:
        return methods[signature]
    for parent in parents:
        found = method_level(classes, parent, signature, seen)
        if found is not None:
            return found
    return None


def deobfuscation(mapping: str) -> dict:
    names = {}
    with open(mapping, encoding="utf-8") as lines:
        for line in lines:
            if line[:1] not in ("#", " ", "\t", "") and line.rstrip().endswith(":") and " -> " in line:
                original, obfuscated = line.rstrip()[:-1].split(" -> ")
                names[obfuscated] = original
    return names


def main() -> int:
    if len(sys.argv) not in (2, 3):
        print(__doc__, file=sys.stderr)
        return 2
    module = sys.argv[1]
    root = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
    sdk = os.environ.get("ANDROID_HOME") or os.environ.get("ANDROID_SDK_ROOT") or fail("Set ANDROID_HOME.")
    task = os.path.join(root, "build", "tasks", f"_{module}_buildAndroidRelease")
    apks = [os.path.join(task, f) for f in os.listdir(task) if f.endswith(".apk")] if os.path.isdir(task) else []
    if not apks:
        fail(f"No release APK in {task}. Run ./kotlin build -v release -p android -m {module} first.")
    apk = sorted(apks)[0]
    mapping = os.path.join(task, "gradle-project", "build", f"_{module}", "outputs", "mapping", "release", "mapping.txt")
    names = deobfuscation(mapping) if os.path.isfile(mapping) else {}

    tools = newest([os.path.join(sdk, "build-tools", d) for d in os.listdir(os.path.join(sdk, "build-tools"))])
    platforms = [
        os.path.join(sdk, "platforms", d, "data", "api-versions.xml")
        for d in os.listdir(os.path.join(sdk, "platforms"))
        if os.path.isfile(os.path.join(sdk, "platforms", d, "data", "api-versions.xml"))
    ]
    if not platforms:
        fail(f"No api-versions.xml under {sdk}/platforms.")
    api_xml = os.path.join(newest([os.path.dirname(os.path.dirname(p)) for p in platforms]), "data", "api-versions.xml")

    badging = subprocess.run(
        [os.path.join(tools, "aapt2"), "dump", "badging", apk], check=True, capture_output=True, text=True,
    ).stdout
    # aapt2 prints "minSdkVersion:'26'", the older aapt prints "sdkVersion:'26'".
    declared = re.search(r"(?:minSdkVersion|sdkVersion):'(\d+)'", badging)
    if len(sys.argv) < 3 and not declared:
        fail(f"No minSdk in the badging of {apk}.")
    min_sdk = int(sys.argv[2]) if len(sys.argv) == 3 else int(declared.group(1))
    classes = api_levels(api_xml)

    findings = set()
    with tempfile.TemporaryDirectory() as tmp, zipfile.ZipFile(apk) as archive:
        for entry in archive.namelist():
            if not re.fullmatch(r"classes\d*\.dex", entry):
                continue
            dex = archive.extract(entry, tmp)
            dump = subprocess.Popen(
                [os.path.join(tools, "dexdump"), "-d", dex], stdout=subprocess.PIPE, text=True, errors="replace",
            )
            caller, method, in_method_header = "?", "?", False
            for line in dump.stdout:
                found = CLASS.search(line)
                if found:
                    caller = found.group(1).replace("/", ".")
                    continue
                if "(in L" in line:
                    in_method_header = True
                    continue
                if in_method_header:
                    found = METHOD_NAME.match(line)
                    if found:
                        method, in_method_header = found.group(1), False
                    continue
                found = INVOKE.search(line)
                if not found or not found.group(2).startswith(("java/", "javax/")):
                    continue
                kind, owner, name, descriptor = found.groups()
                since = method_level(classes, owner, name + descriptor)
                if since is None and owner in classes:
                    since = classes[owner][0]
                if since is None or since <= min_sdk:
                    continue
                original = names.get(caller, caller)
                if "$$ExternalSyntheticApiModelOutline" in original:
                    continue
                if kind.startswith("invoke-super") and name == method:
                    continue
                if original in ALLOWED:
                    continue
                findings.add(f"{original} calls {owner.replace('/', '.')}.{name}{descriptor} (API {since:g})")
            if dump.wait() != 0:
                fail(f"dexdump failed on {entry}.")

    if findings:
        print(f"{module}: the release APK calls Java APIs above minSdk {min_sdk}. They crash on older devices,")
        print("because the build has no core library desugaring. Guard each call with Build.VERSION.SDK_INT")
        print(f"or use another API. If a library already guards it, add the caller to ALLOWED in {__file__}.")
        for finding in sorted(findings):
            print(f"  {finding}")
        return 1
    print(f"{module}: no Java API call above minSdk {min_sdk} outside guarded code ({os.path.basename(apk)})")
    return 0


if __name__ == "__main__":
    sys.exit(main())
