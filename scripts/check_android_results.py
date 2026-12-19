"""Reject missing CI outputs, including NO-SOURCE tasks and skipped test suites."""
import sys
import xml.etree.ElementTree as ET
from pathlib import Path

build = Path("mobile/build")
check = sys.argv[1]


def require(pattern):
    files = [p for p in build.glob(pattern) if p.is_file() and p.stat().st_size]
    if not files:
        sys.exit(f"Missing output for {pattern}")
    return files


if check == "build":
    require("outputs/apk/crm/debug/*.apk")
    require("outputs/bundle/crmRelease/*.aab")
elif check == "lint":
    report, = require("reports/lint-results-crmRelease.xml")
    issues = ET.parse(report).findall("issue")
    if any(issue.get("severity") in ("Fatal", "Error") for issue in issues):
        sys.exit("Release lint reported errors")
elif check in ("unit tests", "flow tests"):
    if check == "unit tests":
        reports = require("test-results/testCrmDebugUnitTest/TEST-*.xml")
        suites = {"data.LeadCreateInputTest"}
    else:
        reports = require("outputs/androidTest-results/connected/**/TEST-*.xml")
        suites = {"WorkspaceScreenTest", "WorkspaceTest", "data.ReviewWorkspaceTest"}
    missing = {"com.salesdrone.app." + name for name in suites}
    total = 0
    for report in reports:
        for case in ET.parse(report).iter("testcase"):
            if any(case.find(tag) is not None for tag in ("skipped", "failure", "error")):
                sys.exit(f"Test did not pass: {case.get('classname')}.{case.get('name')}")
            missing.discard(case.get("classname"))
            total += 1
    if missing:
        sys.exit(f"Missing test suites: {sorted(missing)}")
    print(f"{total} tests passed")
else:
    sys.exit(f"Unknown Android check: {check}")
