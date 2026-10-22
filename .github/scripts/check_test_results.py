#!/usr/bin/env python3
"""Fail unless the suites actually executed and every case passed.

A build that runs no tests is green, which is indistinguishable from a build
whose tests all pass. This reads the test results and refuses both zero results
and any failure. Two sources count:

- folders with JUnit XML reports (JVM and Android tests write them)
- `--teamcity <log>`: the output of `./kotlin test --format=teamcity`, which is
  the only result that Kotlin/Native tests leave behind
"""
import argparse
import glob
import os
import re
import sys
import xml.etree.ElementTree as ET


def from_xml(roots: list[str]) -> tuple[int, int, int, int]:
    total = failed = skipped = suites = 0
    for root in roots:
        for path in glob.glob(os.path.join(root, "**", "*.xml"), recursive=True):
            node = ET.parse(path).getroot()
            if node.tag != "testsuite":
                continue
            suites += 1
            total += int(node.get("tests", 0))
            failed += int(node.get("failures", 0)) + int(node.get("errors", 0))
            skipped += int(node.get("skipped", 0))
    return suites, total, failed, skipped


def from_teamcity(logs: list[str]) -> tuple[int, int, int, int]:
    total = failed = skipped = suites = 0
    for path in logs:
        with open(path, encoding="utf-8", errors="replace") as stream:
            text = stream.read()
        suites += len(re.findall(r"##teamcity\[testSuiteStarted ", text))
        total += len(re.findall(r"##teamcity\[testFinished ", text))
        failed += len(re.findall(r"##teamcity\[testFailed ", text))
        skipped += len(re.findall(r"##teamcity\[testIgnored ", text))
    return suites, total, failed, skipped


def main() -> int:
    parser = argparse.ArgumentParser(description="Fail unless tests ran and all passed.")
    parser.add_argument("roots", nargs="*", help="folders with JUnit XML reports")
    parser.add_argument("--teamcity", action="append", default=[], help="a log of ./kotlin test --format=teamcity")
    args = parser.parse_args()

    results = [from_xml(args.roots), from_teamcity(args.teamcity)]
    suites, total, failed, skipped = (sum(values) for values in zip(*results))
    print(f"suites={suites} tests={total} failures={failed} skipped={skipped}")

    if total == 0:
        print("::error::no test results were produced; a green build is not test evidence")
        return 1
    if failed:
        print(f"::error::{failed} test case(s) failed")
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main())
