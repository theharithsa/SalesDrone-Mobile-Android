---
name: salesdrone-android-release
description: Verify PR checks and branch protection, build, test and distribute SalesDrone Android bundles, verify Android version compatibility and confirm Play testing status.
---

# Build and release

Read [mobile Gradle](../../mobile/build.gradle) for the package, SDK levels and build number. Check the intended variant and the release notes. Use a local checkout if the mounted volume cannot support Gradle locks. Preserve uncommitted files.

```sh
./gradlew :mobile:assembleCrmDebug :mobile:lintCrmRelease
./gradlew :mobile:connectedCrmDebugAndroidTest
./gradlew :mobile:bundleCrmRelease
```

Run connected tests on an isolated, identified emulator with the required fixtures. Check skips and run the auth and telemetry cases with their documented setup. Keep signing material outside Git.

For a compatibility report, inspect the signed AAB with bundletool and extract APKs for the target SDK and ABI. Different devices can receive different minimum SDKs. Android 12 is API 31 and 12L is API 32. Verify the installed package with `adb -s SERIAL shell dumpsys package com.salesdrone.app`. Test a cold launch, navigation, an edit and restart. Separate review data from a live Play login.

For an authorized rollout, verify backend readiness, version code, bundle hash, R8 mapping and native symbols. Reuse the same bundle for the requested tracks. Confirm internal availability separately. For closed Alpha, verify the intended changes in Publishing overview, submit for review and recheck after automated checks. Report the status shown for that build. Announce only when authorized and distinguish pending review from availability.

## Verify merge requirements

Use a pull request for every change to `main`, including dependency and release updates. Update the affected skill instructions, run `python3 scripts/check_skills.py --staged` before committing and confirm that both `check-skills` and `GitGuardian Security Checks` pass on the latest revision. Bring the branch up to date if GitHub reports it behind.

When changing CI, compare the required contexts and their GitHub App IDs with actual PR runs. Register new PR checks in branch protection before relying on them. Keep enforcement enabled for admins. Verify that a catalog-only edit fails and that a relevant instruction change passes. Pages deployment runs after merge.
