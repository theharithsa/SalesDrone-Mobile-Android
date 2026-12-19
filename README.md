# SalesDrone for Android

[Android skills](skills/README.md) · [Contributor instructions](AGENTS.md)

SalesDrone gives a rep access to their workspace leads, callbacks, tasks and conversation history. The native Android app uses the same authenticated API as [SalesDrone CRM](https://github.com/theharithsa/SalesDrone) and the [iOS app](https://github.com/theharithsa/SalesDrone-Mobile-iOS).

[Watch a comment save, reopen and local email reply in 53 seconds](design/android/SalesDrone-1.3.1-review-workspace.mp4) · [Full native walkthrough](design/android/SalesDrone-1.3-native-review.mp4) · [Compare Android with the web app](docs/web-android-parity.md)

## Run the app

Open the repository in Android Studio, select **mobile**, and run the **crmDebug** variant on Android 10 or later. **Continue with Google** opens your SalesDrone membership using Firebase App Check. **Open demo workspace** offers a short tour with sample leads. **Open review workspace** opens the full native interface as an Admin with fictional records and no sign-in.

In the review workspace, leads, comments, attachments, imports and settings survive an app restart. Messages and replies use an on-device mailbox. The assistant, scores and reminders use local providers. **Settings → Reset review workspace** restores the sample data. The privacy policy and account-deletion form are available in Settings. [SalesDrone privacy policy](https://theharithsa.github.io/SalesDrone-Mobile-Android/privacy/)

Build and install from a checkout with Android SDK 37 and JDK 17 or a compatible newer JDK.

```sh
./gradlew :mobile:assembleCrmDebug
adb install -r mobile/build/outputs/apk/crm/debug/mobile-crm-debug.apk
adb shell am start -n com.salesdrone.app/.MainActivity
```

For live sign-in from a fresh checkout, place the registered Android client’s `google-services.json` in `mobile/` before building. The file stays local. The Google sign-in client needs the build’s signing SHA-1, and Play Integrity requires the appropriate signing SHA-256 and app registration. [Firebase Google sign-in](https://firebase.google.com/docs/auth/android/google-signin) · [Firebase Play Integrity setup](https://firebase.google.com/docs/app-check/android/play-integrity-provider)

## Install the Play test build

An invited tester can join with the registered Google account and install SalesDrone from the [internal testing page](https://play.google.com/apps/internaltest/4701575627398661454). Open the app and choose **Continue with Google** using an active SalesDrone member account.

Google Play manages the app-signing keys for `com.salesdrone.app`. Firebase App Check uses Play Integrity with the `PLAY_RECOGNIZED` requirement and the registered Play app-signing certificates. For a release, build the `mobile` module’s `crmRelease` Android App Bundle, sign it with the private upload key, and upload it to the internal-testing track. When Play rotates an app-signing key, register the applicable SHA-256 fingerprint with Firebase App Check and the SHA-1 fingerprint for Google sign-in. [Play App Signing](https://support.google.com/googleplay/android-developer/answer/9842756) · [Firebase Play Integrity](https://firebase.google.com/docs/app-check/android/play-integrity-provider)

## Rep workflows

The icon-only navigation opens Today, Leads, Emails, Tasks and Settings. It becomes a side rail on wide screens. Screen readers announce each destination.

- **Today** brings together callbacks, open tasks and recent leads. Open **Workspace tools** for pipeline reports, the lead worksheet, Team, Lead Hygiene, Lead Assistant, workspace Email and enquiry imports. The list follows the member’s permissions.
- **Leads** opens on Activity. Use Details, Tasks and Files to switch views. Call, Email, Note and Task actions reflect contact restrictions and your permissions.
- **Lead icons** are shared across the workspace. On an editable lead, tap the pencil beside the icon to choose one of 25 designs or **Use default**. The app keeps a bundled preview for offline use. It saves only the catalog ID through the [versioned lead API](https://github.com/theharithsa/SalesDrone/blob/ed9ba0aa376b1bd3a1ba6e644399a1f28c6fa34c/docs/LEAD-AVATARS.md). Older servers that omit the field show automatic icons.
- **Emails** lists conversations, unread mail, sent messages and, for admins, unlinked threads. Search filters the pages already loaded. Email access depends on the workspace.
- **Settings** lets you search the preferences and administration tools available to your role. The worksheet adds filtered export and batch edits.
- **Review activity** on Today accepts text a rep explicitly shares from another app. Choose a lead, edit the comment, and save it to the timeline.
- **Tasks** supports creating, editing, rescheduling, completing, reopening and deleting eligible personal or lead-linked work.
- **Log a call** from a lead, or open the system dialer and record the outcome on return. The rep supplies the outcome.

Light mode uses a pure white background from launch through workspace settings. The rounded phone navigation adapts to a rail on larger screens. Workspace appearance preferences include font, text size, accent and dark mode.

The regular app processes selected share text and requests no SMS or call-log permissions. An optional internal debug build can review recent call metadata for one selected lead after the rep grants access. It requires `-PsalesdroneEnterpriseCalls=true` at build time and an authenticated workspace session. Release variants omit call-log permission. Google Play reviews eligibility for enterprise call-log access separately. [Google Play permission policy](https://support.google.com/googleplay/android-developer/answer/10208820?hl=en)

## Live workspace cache

Android shares a memory cache across screens for one verified sign-in. It holds up to 2 MiB of JSON and at most 24 entries. Repeated requests for the same page share a network call. Each caller receives its own JSON objects.

| Eligible request | Reuse window |
| --- | --- |
| Unfiltered first page of Leads, Companies or accessible Tasks | 15 seconds |
| Today dashboard | 30 seconds |
| Workspace field options | 45 seconds |

Returning from a read-only tool keeps the loaded lists. The windows above apply when a screen requests data again. A save, an uncertain write result, or an incoming reminder invalidates the shared reads. **Refresh** on Today bypasses them. Signing out discards the account cache. Searches, later pages, individual records, files, inbox, credentials and profile checks are excluded. Review and demo workspaces keep their existing storage rules.

While the main activity is visible, Android checks membership and the optional `workspaceRevision` from `GET /api/v1/me?includeCacheRevision=1` once a minute. A change refreshes the visible workspace and invalidates old lists. Forms defer refresh until the user leaves the editor. Servers without the revision and direct database maintenance use a five-minute fallback after a successful check. Refresh requires connectivity. No background polling or persistent live CRM cache is added.

## Release build

The `mobile` release uses R8 full mode with code and resource shrinking. The Android App Bundle contains the optimization metadata and mapping file Google Play uses for analysis and crash deobfuscation. To compare bundles locally, run Google’s Android CLI with `android analyze --analysis=optimization -f json path/to/release.aab`. [Google Play’s DEX metrics](https://developer.android.com/google/play/vitals/code-optimization)

Google Play made 1.3.1 (7) available to internal testers on 12 December 2026. Play rates DEX optimization **High**, reports **80% obfuscation** and confirms 16 KB page-size support. [Build 7 Play Console report](design/android/Play-1.3.1-dex.jpg) · [Build 6 report](design/android/Play-1.3-dex.jpg)

| DEX measure | Play 1.1.0 (4) | Play 1.2.0 (5) | Play 1.3.0 (6) | Play 1.3.1 (7) | Signed 1.3.1 bundle, Google Android CLI |
| --- | ---: | ---: | ---: | ---: | ---: |
| Optimization rating | Low | High | High | High | R8 full mode |
| Optimization percentage | — | — | — | — | 81.40% |
| Obfuscation percentage | 2% | 79% | 80% | 80% | 81.44% |
| Shrinking percentage | — | — | — | — | 81.43% |
| Uncompressed DEX | 23.7 MB | 4.18 MB | 4.25 MB | 4.31 MB | 4,306,664 bytes |

A dash indicates an empty field in Play Console. The Android CLI matched build 7’s signed DEX checksum to its R8 metadata. Google Play has the ReTrace mapping and matching QuickJS and AndroidX DataStore native symbol tables for all four architectures. The resource shrinker retains the sign-in client ID used by Android Credential Manager.

The workspace uses Android views, native dialogs and the system document picker. Reports, the worksheet, lead administration, Email, imports and settings share the current rep’s authenticated session. Gradle packages the Java and Kotlin sources, Android resources and the review workspace's CRM rules.

The packaged review rules are built from [SalesDrone at ed9ba0a](https://github.com/theharithsa/SalesDrone/tree/ed9ba0aa376b1bd3a1ba6e644399a1f28c6fa34c). To regenerate them, run `npm ci` in a clean checkout of that revision, then run the following in the Android repository.

```sh
npm ci --prefix review-workspace
npm run --prefix review-workspace build -- /absolute/path/to/SalesDrone
```

## Monitoring

Google Analytics for Firebase measures screen visits, sign-in, and lead, call, comment and task workflows in the Android app. Product events identify live, demo and review sessions. Dynatrace captures performance, traced requests, crash reports and masked Session Replay. Its user tag is the Firebase email for a signed-in rep or an app-scoped device identifier when signed out. The **Usage diagnostics** switch starts enabled and controls both services. [Event definitions and verification](docs/observability.md)

## Design and source

| Path | Purpose |
| --- | --- |
| `mobile/` | Native Android CRM screens, local demo, Firebase integration and device tests |
| `review-workspace/` | Pinned CRM rules, on-device service providers and reproducible bundle build |
| `design/android/` | Android design board, navigation detail and recordings |
| `docs/` | Data model, API contract and observability notes |

<img src="design/android/native-login.png" width="245" alt="Illustrated SalesDrone Android sign-in with Google and demo workspace actions"> <img src="design/android/native-lead.png" width="245" alt="Native Android lead overview with contact details and activity sections"> <img src="design/android/native-settings.png" width="245" alt="Native Android workspace settings in the demo">

[Call and comment walkthrough](design/android/SalesDrone-native-walkthrough.mp4) · [Design walkthrough](design/android/SalesDrone-Android-walkthrough.mp4) · [Navigation in light and dark](design/android/SalesDrone-Android-navigation.png) · [Product and API contract](docs/product-and-api.md)

The repository follows the issue and pull-request workflow from [App Launchpad](https://github.com/theharithsa/app-launchpad-template/blob/bad1c398767d43630b45617cdf18d984ed3606b1/.agents/skills/app-launchpad/SKILL.md).
