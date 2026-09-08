#!/usr/bin/env python3
"""Fail unless the suites actually executed and every case passed.

A build that runs no tests is green, which is indistinguishable from a build
whose tests all pass. This reads the JUnit XML the Gradle test tasks leave
behind and refuses both zero results and any failure.
"""
import glob
import os
import sys
import xml.etree.ElementTree as ET


def main(roots: list[str]) -> int:
    total = failed = skipped = 0
    suites = 0
    for root in roots:
        for path in glob.glob(os.path.join(root, "**", "*.xml"), recursive=True):
            node = ET.parse(path).getroot()
            if node.tag != "testsuite":
                continue
            suites += 1
            total += int(node.get("tests", 0))
            failed += int(node.get("failures", 0)) + int(node.get("errors", 0))
            skipped += int(node.get("skipped", 0))

    print(f"suites={suites} tests={total} failures={failed} skipped={skipped}")

    if suites == 0 or total == 0:
        print("::error::no test results were produced; a green build is not test evidence")
        return 1
    if failed:
        print(f"::error::{failed} test case(s) failed")
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:] or ["shared/build/test-results"]))
