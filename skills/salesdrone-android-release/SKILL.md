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

Use a pull request for every change to `main`, including dependency and release updates. Update the affected skill instructions, run `python3 scripts/check_skills.py --staged` before committing and confirm that `check-skills`, `GitGuardian Security Checks`, `Android build`, `Android lint`, `Android unit tests` and `Android flow tests` pass on the latest revision. Bring the branch up to date if GitHub reports it behind.

When changing CI, compare the required contexts and their GitHub App IDs with actual PR runs. Register new PR checks in branch protection before relying on them. Keep enforcement enabled for admins. Verify that a catalog-only edit fails and that a relevant instruction change passes. Pages deployment runs after merge.

Run [Android verification](../../.github/workflows/android.yml) on every PR, including documentation and dependencies. Use JDK 17, platform 37.0 and build tools 36.0.0. Build both the debug APK and the optimized unsigned release AAB without a production Firebase file or signing secrets. Run release lint and `:mobile:testCrmDebugUnitTest` separately. Check actual artifacts and reports with [the output validator](../../scripts/check_android_results.py). Missing suites, skips or absent outputs must fail even when Gradle exits successfully. Keep release signing and Play access outside these jobs.

Bootstrap the SDK with setup-android on a clean hosted runner. Verify package installation before Gradle starts. A runner can have an Android SDK directory while `sdkmanager` is absent from PATH.

Compile debug and instrumentation packages before booting the ephemeral CI emulator. Keep its screen on through installation and UI automation. Never change the power or lock settings of a personal device for this job.
