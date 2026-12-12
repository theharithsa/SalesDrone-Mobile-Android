# SalesDrone for Android

SalesDrone gives a rep access to their workspace leads, callbacks, tasks and conversation history. The native Android app uses the same authenticated API as [SalesDrone CRM](https://github.com/theharithsa/SalesDrone) and the [iOS app](https://github.com/theharithsa/SalesDrone-Mobile-iOS).

[Watch the Android 1.1 walkthrough](design/android/SalesDrone-1.1-native-review.mp4) · [Compare Android with the web app](docs/web-android-parity.md)

## Run the app

Open the repository in Android Studio, select **mobile**, and run the **crmDebug** variant on Android 10 or later. Use **Continue with Google** for your workspace or **Open demo workspace** to try the app with fictional records stored on the device. Live builds use the Android registration for `com.salesdrone.app` and Firebase App Check.

Build and install from a checkout with Android SDK 37 and JDK 17 or a compatible newer JDK.

```sh
./gradlew :mobile:assembleCrmDebug
adb install -r mobile/build/outputs/apk/crm/debug/mobile-crm-debug.apk
adb shell am start -n com.salesdrone.app/.MainActivity
```

For live sign-in from a fresh checkout, place the registered Android client’s `google-services.json` in `mobile/` before building. The file stays local. The Google sign-in client needs the build’s signing SHA-1, and Play Integrity requires the appropriate signing SHA-256 and app registration. [Firebase Google sign-in](https://firebase.google.com/docs/auth/android/google-signin) · [Firebase Play Integrity setup](https://firebase.google.com/docs/app-check/android/play-integrity-provider)

## Install the Play test build

An invited tester can open the internal-test opt-in link with their tester account, join the test, and install SalesDrone from Google Play. Open the app and choose **Continue with Google** using an active SalesDrone member account.

Google Play manages the app-signing keys for `com.salesdrone.app`. Firebase App Check uses Play Integrity with the `PLAY_RECOGNIZED` requirement and the registered Play app-signing certificates. For a release, build the `mobile` module’s `crmRelease` Android App Bundle, sign it with the private upload key, and upload it to the internal-testing track. When Play rotates an app-signing key, register the applicable SHA-256 fingerprint with Firebase App Check and the SHA-1 fingerprint for Google sign-in. [Play App Signing](https://support.google.com/googleplay/android-developer/answer/9842756) · [Firebase Play Integrity](https://firebase.google.com/docs/app-check/android/play-integrity-provider)

## Rep workflows

- **Today** brings together callbacks, open tasks and recent leads.
- **Leads** supports lookup, lead details and the activity timeline. Workspace capabilities govern CRM actions.
- **Review** accepts text a rep explicitly shares from another app. Choose a lead, edit the comment, and save it to the timeline.
- **Tasks** distinguishes personal and lead-linked work. Reps can complete or reopen tasks they manage.
- **Log a call** from a lead, or open the system dialer and record the outcome on return. The rep supplies the outcome.

The regular app processes selected share text and requests no SMS or call-log permissions. An optional internal debug build can review recent call metadata for one selected lead after the rep grants access. It requires `-PsalesdroneEnterpriseCalls=true` at build time and an authenticated workspace session. Release variants omit call-log permission. Google Play reviews eligibility for enterprise call-log access separately. [Google Play permission policy](https://support.google.com/googleplay/android-developer/answer/10208820?hl=en)

## Monitoring

Google Analytics for Firebase measures screen visits, sign-in, and lead, call, comment and task workflows in the Android app. Product events include the workspace mode so reports can distinguish demo and live use. Dynatrace captures performance, traced requests, crash reports and masked Session Replay. Its user tag is the Firebase email for a signed-in rep or an app-scoped device identifier when signed out. The **Usage diagnostics** switch starts enabled and controls both services. [Event definitions and verification](docs/observability.md)

## Design and source

| Path | Purpose |
| --- | --- |
| `mobile/` | Native Android CRM client, local demo, Firebase integration and Android device tests |
| `app/` | Original offline WebView design preview, installable beside the native app |
| `design/android/` | Android design board, navigation detail and recordings |
| `docs/` | Data model, API contract and observability notes |

<img src="design/android/native-lead.png" width="245" alt="Native Android lead overview with contact details and activity sections"> <img src="design/android/native-settings.png" width="245" alt="Native Android workspace settings in the demo">

[Call and comment walkthrough](design/android/SalesDrone-native-walkthrough.mp4) · [Design walkthrough](design/android/SalesDrone-Android-walkthrough.mp4) · [Navigation in light and dark](design/android/SalesDrone-Android-navigation.png) · [Product and API contract](docs/product-and-api.md)

For the original browser-based design, open [index.html](app/src/main/assets/preview/index.html) from a local checkout. The repository follows the issue and pull-request workflow from [App Launchpad](https://github.com/theharithsa/app-launchpad-template/blob/bad1c398767d43630b45617cdf18d984ed3606b1/.agents/skills/app-launchpad/SKILL.md).
