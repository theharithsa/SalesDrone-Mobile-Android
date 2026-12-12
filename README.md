# SalesDrone for Android

Sales representatives use SalesDrone to find a lead, review its history and record the next interaction. This Android design milestone explores turning a call or a selected message into an editable lead comment. The walkthrough uses fictional records.

The backend and database live in the [SalesDrone CRM repository](https://github.com/theharithsa/SalesDrone). The mobile workflow reference is the [SalesDrone iOS app](https://github.com/theharithsa/SalesDrone-Mobile-iOS).

## Review the design

![SalesDrone Android screens showing a rep’s day, lead activity and the floating navigation bar](design/android/SalesDrone-Android-design.png)

[Watch the Android walkthrough](design/android/SalesDrone-Android-walkthrough.mp4) · [See the navigation bar in light and dark appearance](design/android/SalesDrone-Android-navigation.png)

To try the same interface on a computer, open [index.html](app/src/main/assets/preview/index.html) from a local checkout in a browser. A narrow window shows the phone layout. The rounded, matte navigation bar keeps **Today**, **Leads**, **Review** and **Tasks** labeled as you switch between them. A marker identifies the current tab. With large text on a narrow screen, the destinations wrap into two rows. Open **Review**, choose the shared message, select a lead, edit the comment and save it. The lead’s timeline shows your approved text.

To run the Android preview, open the repository in Android Studio, install Android SDK Platform 37.0 and run the `app` configuration on an Android 10 or newer emulator or device. The preview bundles its interface in a WebView and stores edits on the review device. Its manifest requests zero Android permissions.

From a local checkout with a configured Android SDK, JDK 17 or newer compatible JDK, and a running emulator, the equivalent commands are below.

```sh
./gradlew :app:assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb shell am start -n com.salesdrone.app.preview/.PreviewActivity
```

On a network-mounted checkout where Gradle cannot lock the project cache, supply `--no-watch-fs --project-cache-dir "$HOME/.gradle/salesdrone-android-project-cache"` to the build command to keep that cache on local disk. To start the Android walkthrough with fresh sample data, use **Clear storage** in the system settings for **SalesDrone Preview**.

## Repository structure

| Path | Purpose |
| --- | --- |
| `app/` | Android preview application and bundled interface |
| `design/android/` | Motion walkthrough captured from the running design |
| `docs/` | Mobile workflows, API contracts and observability design |

The [product and API design](docs/product-and-api.md) maps the preview to the CRM records and documents the permission constraints for call and message features. The [observability plan](docs/observability.md) covers the planned Android RUM actions, consent and correlation with backend requests. Production integration follows design review.

## Delivery

Android sources, product contracts and review evidence live together so a reviewer can inspect the running behavior alongside its design decisions. Product changes follow the issue and pull-request workflow in [App Launchpad 1.18.0](https://github.com/theharithsa/app-launchpad-template/blob/bad1c398767d43630b45617cdf18d984ed3606b1/.agents/skills/app-launchpad/SKILL.md).
