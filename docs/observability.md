# Android observability

The native SalesDrone Android app sends real user monitoring to `SalesDrone_Android` in the configured Dynatrace environment. Both its sample workspace and signed-in workspace use this frontend.

## Build and startup

The root Gradle build applies the Dynatrace Android instrumentation plugin and pins OneAgent and Session Replay to `8.351.1.1031`. The `crmDebug` and `crmRelease` variants use application ID `72d38bc7-8431-4de2-b0c3-addb7b78d265`, the supplied mobile beacon, startup load balancing and Grail startup. The Gradle plugin starts the SDK. The application applies the current diagnostics settings and Firebase identity as the primary process starts. [Android setup](https://docs.dynatrace.com/latest/observe/mobile/android/01-initial-setup)

`Usage diagnostics` defaults to on. The app applies `USER_BEHAVIOR`, crash reporting, Session Replay and replay on crash. Turning the switch off sets collection to `OFF`, disables both replay modes and disables crash reporting. The preference survives process restarts and is independent of CRM use and call permissions. Recording also depends on the frontend’s capture and sampling settings. [Privacy options](https://docs.dynatrace.com/latest/observe/mobile/android/04-privacy-and-data-collection) · [Mobile replay](https://docs.dynatrace.com/docs/observe/digital-experience/session-replay-latest/configure-session-replay-mobile/latest-session-replay-android)

The SDK user tag is the current signed-in rep’s email. Signed-out and sample sessions use the app-scoped Android ID prefixed with `device-`, with a random installation ID fallback. Account changes end the preceding visit. Opting back in reapplies the current identity. No phone number or customer email is used as a tag. [User and session API](https://docs.dynatrace.com/latest/observe/mobile/android/09-user-and-session)

## Captured signals

| Signal | Implementation |
| --- | --- |
| Native startup and interactions | Automatic SDK instrumentation captures supported native lifecycle, taps and navigation. Named app views use a fixed vocabulary such as Today or Leads. Native Grail action names use control types. Classic action name privacy is also enabled. |
| Business interactions | `salesdrone.android.interaction` reports a fixed action name when the user opens a CRM workflow or submits a supported change. These are client actions. The CRM record and its timeline confirm a committed save. |
| Google sign-in | `salesdrone.android.authentication` reports one outcome and an elapsed time for a Google/Firebase credential attempt. A successful attempt uses the authenticated rep’s tag. |
| API operations | CRM HTTP requests report a fixed route template, method, duration and HTTP status when available. `salesdrone.android.operation.response` records operation, outcome, status and the propagated trace ID when OneAgent supplies it. Routes include session, options, leads, timeline, invitations, tasks and lead-linked tasks. Transport failures carry a separate outcome. |
| Other supported HTTP requests | OneAgent instruments supported network clients. URL filters exclude the CRM origin and credential-provider endpoints from automatic collection. The CRM client reports sanitized request events once per attempt. |
| Session Replay | The native replay SDK uses its Safest masking level for text fields, labels, images and switches. Interactions and surrounding layout remain visible. The app does not send customer text as custom replay events. |

The pipeline, worksheet, team, email, import, intelligence, device, lead administration and settings workflows use the same native API telemetry. Route templates drop query strings and substitute placeholders for record identifiers. The app gives the developer-token screen Android’s secure-window treatment.

The API client never adds token contents, request or response bodies, message text, free-form comments, call metadata, search strings or actual record IDs to these event properties. For each live request the client asks the SDK for W3C trace context, forwards it to the approved HTTPS API origin, and attaches the outgoing traceparent to the sanitized HTTP event. Pending operations are discarded when the user changes identity or disables diagnostics. [Network monitoring](https://docs.dynatrace.com/latest/observe/mobile/android/06-web-request-performance) · [Grail action names](https://docs.dynatrace.com/latest/observe/mobile/android/10-user-actions)

## Google Analytics for Firebase

The native Android build uses the Android data stream for `com.salesdrone.app` in the existing `sales-drone-avinya` GA4 property. Configure the registered Android client in `mobile/google-services.json`. A checkout without this local file can still run the device-local demo. The existing Usage diagnostics preference controls Firebase Analytics collection across app restarts.

| Events | When the app sends them |
| --- | --- |
| `screen_view` | A native screen opens, including back navigation. The main and workspace activities report fixed screen names when a destination opens. |
| `login`, `demo_started` | Google authentication succeeds, or the user enters the fictional demo workspace. The Google login method is `google`. |
| `lead_searched`, `dialer_opened`, `shared_message_reviewed` | A rep submits a nonempty search, opens the system dialer, or opens a shared message for review. |
| `lead_created`, `lead_updated` | The active workspace confirms a lead creation or edit. |
| `comment_saved`, `call_logged` | The workspace confirms that the reviewed note or call was saved. |
| `task_created`, `task_completed`, `task_reopened` | The workspace confirms the corresponding task change. |
| `crm_api_response` | A supported live CRM request finishes. `crm_operation` identifies the operation, such as `lead.activity.add` or `notifications.list`. `response_class` groups HTTP statuses such as `2xx` and `4xx`, or records `transport_failure` when no status is available. |

The GA4 property has event-scoped custom dimensions for `workspace_mode`, `crm_operation`, and `response_class`. Filter on `live` for signed-in rep workflows, `demo` for the sample tour, or `review` for the isolated Admin workspace. The review workspace handles CRM requests on the device and uses the signed-out device tag in Dynatrace. The app sends fixed analytics labels and keeps CRM text, search terms, record identifiers, phone numbers and emails out of GA4 event parameters. Firebase also records standard app lifecycle events. [Firebase event logging](https://firebase.google.com/docs/analytics/android/events)

To inspect a development device in Firebase Analytics DebugView, run `adb shell setprop debug.firebase.analytics.app com.salesdrone.app` and relaunch the app. Exercise a workflow and inspect the event parameters. End the debug session with `adb shell setprop debug.firebase.analytics.app .none.`. [Firebase DebugView](https://firebase.google.com/docs/analytics/debugview)

Android 1.0.2 was exercised on an API 37 emulator. Firebase DebugView showed `screen_view` and `comment_saved`. On the device, two successful demo saves produced two `comment_saved` events. A rejected comment produced none. The SDK also recorded the lead and task workflows, a dialer launch, and one `crm_api_response` for a read-only session request with `workspace_mode=live` and `response_class=4xx`. Turning off Usage diagnostics stopped screen events across a process restart. Turning it back on resumed them.

## Verification

The native debug APK resolved and packaged the replay SDK. The plugin instrumented the native manifest and classes. Grail received native Android user actions, fixed-name business events, a signed-in synthetic email tag, a device tag and a successful authentication event. The three cold-start privacy phases passed on an API 37 emulator. A single credential-free, read-only request to the deployed session endpoint produced one traced HTTP 401 request for `/api/v1/me`. This check did not exercise an authenticated CRM save.

Grail received named visits from version 1.3.0 for Today, Leads, Team, Pipeline report, Lead worksheet, Import enquiries and Workspace. Six events in the release verification window carried the anonymous device tag. The isolated Firebase Auth and independent privacy-phase checks passed on the 1.3.0 code.

During the 1.2 release walkthrough, Grail received named visits to Team, Lead worksheet and Import enquiries, as well as events with the device tag. One completed device-tagged walkthrough session had `characteristics.has_replay=true` in Grail. Playback in the viewer requires a signed-in Dynatrace browser session. The optimized app opened the Google credential provider on the test device. An isolated Firebase Authentication emulator also passed synthetic Google-provider sign-in, cold-start identity restoration and sign-out. The fresh, withdrawn and restored telemetry privacy phases passed in separate processes. Production email tagging and an authenticated QA comment still need an enrolled account on a device.

The frontend’s Settings API confirmed 100% RUM and 100% full-session replay, with replay on crash enabled in both Classic and Grail. A fresh native demo visit opened Today, Leads, Review and Tasks. The replay process recorded nonzero frame count, bytes and duration on the emulator. Visual playback in the Dynatrace console remains unverified.

Use an isolated emulator and synthetic data. This query counts the different signals returned by the device. It reports only the kind of identity observed.

```dql
fetch user.events, from: -30m, scanLimitGBytes: 1
| filter dt.rum.application.id == "72d38bc7-8431-4de2-b0c3-addb7b78d265"
| summarize records = count(), by: {
    dt.rum.agent.type, characteristics.has_user_action,
    characteristics.has_request, characteristics.has_view_summary,
    device_tag = startsWith(user.identifier, "device-"),
    qa_tag = user.identifier == "salesdrone-android-qa@example.invalid"
  }
```

Count client business events by outcome during a known QA window.

```dql
fetch bizevents, from: -30m, scanLimitGBytes: 1
| filter startsWith(event.type, "salesdrone.android.")
| summarize records = count(), by: {event.type, operation, outcome}
```

Inspect replay availability for completed QA sessions in Experience Vitals or query the associated Grail sessions. For live API verification, open a sanitized request and follow its trace to the ingress and API spans. Confirm the saved activity by reopening the lead’s timeline. Review any replay for masking with a unique, fictional marker. [Session fields](https://docs.dynatrace.com/latest/reference/semantic-dictionary/rum/user-sessions) · [Frontend–backend linking](https://docs.dynatrace.com/latest/observe/digital-experience/concepts/frontend-backend-linking)

The `TelemetryPrivacyTest` instrumentation test accepts a `telemetryPhase` runner argument. On a fresh QA install run `fresh`, force-stop the app, run `withdrawn`, force-stop again and run `restored`. Each launch checks OneAgent’s own privacy options. The sequence exercises listener-before-callback sign-in, duplicate completions, account replacement, manual withdrawal and re-enablement. Use a disposable installation because the sequence changes its local diagnostics preference and emits synthetic identities. The optional `unauthenticatedRead` phase issues one real, read-only GET to the deployed session endpoint with no credentials.
