# Android observability plan

The pilot should answer three questions. Can a rep complete a comment review? How long does saving take? If it fails, which API request handled the attempt? This is an integration design for the live app. The local design preview uses fictional data and has no Dynatrace dependency.

## Android setup

1. Register a dedicated Android mobile frontend in the intended Dynatrace environment. Take its application ID and beacon URL from its setup screen and provide them through the live build configuration. Keep demo and production traffic distinct. [Android initial setup](https://docs.dynatrace.com/latest/observe/mobile/android/01-initial-setup)
2. Verify the Gradle wrapper, daemon JVM, AGP and chosen OneAgent release against the current support matrix. Apply the Dynatrace Gradle instrumentation plugin in the root build for the live variant. Configure Grail startup, startup load balancing and user opt-in. Assemble the instrumented variant and verify delivery on a device. [Supported versions](https://docs.dynatrace.com/latest/observe/mobile/android/02-support-and-limitations)
3. Require an explicit usage-sharing choice before enabling `USER_BEHAVIOR` with `applyUserPrivacyOptions`. The default is `OFF`. Keep Session Replay and crash reporting off for the initial pilot. Keep usage sharing independent of any call-access grant or decision to post a CRM note. Allow withdrawal in Settings. [Android consent settings](https://docs.dynatrace.com/latest/observe/mobile/android/04-privacy-and-data-collection)

## Events and trace propagation

| Signal | Pilot design |
| --- | --- |
| Navigation and actions | Use stable view and control names such as `Today`, `Open lead`, `Review call`, `Review shared message`, `Save comment` and `Discard draft`. Validate auto-generated labels on actual screens. A customer’s name or a message excerpt must never become a control name in telemetry. |
| HTTP requests | Use a supported client such as OkHttp. For the SalesDrone API, use the SDK’s W3C context and preserve `traceparent` and the Dynatrace portion of `tracestate` through ingress to the API. Keep one trace context per attempt. Use stable operation names, redact query strings and replace record IDs in URL paths before emission. |
| Business events | Propose `salesdrone.android.operation.response` for selected HTTP responses. Record the bounded operation (for example `lead.activity.add`), `event.authority=client-observed`, outcome, status, attempt number and `trace_id` from the actual outgoing context. Only the server’s committed activity counts as a saved comment. |
| Consent and identity | Gate custom events both at request start and at completion so withdrawal or account switching during a request takes effect. Start with anonymous sessions. If rep identification is approved, use an opaque workspace-member tag after consent and clear it on sign-out or withdrawal. |
| Data exclusions | Exclude phone numbers, call-log IDs, SMS bodies, comments, customer and contact names, search terms, call audio, tokens, headers and request/response bodies. Inspect automatic URL, control, error and exception fields alongside custom attributes. |

Automatic HTTP instrumentation supports OkHttp and HttpURLConnection. The Android SDK can also generate a W3C context for a custom client. If the selected client cannot expose the actual propagated context safely, omit the optional client business-event trace ID and verify linkage from the native request record. [Android HTTP monitoring](https://docs.dynatrace.com/latest/observe/mobile/android/06-web-request-performance) · [Frontend–backend linking](https://docs.dynatrace.com/latest/observe/digital-experience/concepts/frontend-backend-linking)

## Pilot verification

Record the build, OS, time window and fictional QA workflow. With consent enabled, open a lead, review a shared message, save and reopen its timeline. Repeat with a stale version and with an interrupted response and retry. Record both attempt counts and the final number of committed notes. Check startup duration by `app_start.type` and compare save latency and HTTP errors by build.

In Users & Sessions, select the test Android session. Substitute its actual session ID below. Inspect both actions and requests so each tap can be compared with its network result. [RUM event fields](https://docs.dynatrace.com/latest/reference/semantic-dictionary/rum/user-events)

```dql
fetch user.events, from: -15m
| filter dt.rum.session.id == "<QA session ID>"
| filter characteristics.has_user_action or characteristics.has_request
| fields start_time, view.name, user_action.name, duration,
    http.response.status_code, trace.id, span.id, request.trace_context_hint
| sort start_time asc
```

For the save, copy the native request’s trace ID into the second query. Confirm ingress and API spans and inspect the frontend request’s link to the trace in Dynatrace. A matching ID on a custom business event alone establishes correlation only. If the native link is absent, check the SDK/tenant linking setting, header forwarding, sampling and backend export.

```dql
fetch spans, from: -15m
| filter trace.id == toUid("<32-hex-character trace ID>")
| fields start_time, service.name, span.name, trace.id, span.id, frontend.link
| sort start_time asc
```

Finally, withdraw usage consent while a save is in flight, then relaunch and repeat the workflow. Use a bounded second window to check that new named actions and custom response events cease. Verify that the CRM save still succeeds and that no synthetic customer text or phone-number marker appeared in transmitted telemetry in either window.
