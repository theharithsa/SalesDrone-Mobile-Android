---
name: salesdrone-android-observability
description: Maintain SalesDrone Android Dynatrace, Firebase Analytics, consent, login diagnostics and trace correlation.
---

# Observability

Read [the signal contract](../../docs/observability.md). Check Dynatrace configuration in [root Gradle](../../build.gradle), [the CRM flavor](../../mobile/telemetry.gradle), `telemetry/Telemetry` and `telemetry/ProductAnalytics`.

- Test first launch, opt-out, relaunch and re-enable. Verify the device tag before login and the signed-in email tag only in the approved monitoring channel. Clear identity on sign-out. Keep personal identifiers out of Analytics parameters.
- Use fixed action names, normalized routes, outcomes and status codes. Preserve the backend trace ID when available. Exclude tokens, lead IDs, query strings, message content and raw exception text.
- Compare `salesdrone.android.authentication` with `salesdrone.android.operation.response` for `session.read`. Look for the same test window and device version. An App Check failure may occur before any HTTP operation. Device model alone cannot identify an individual attempt.
- Exercise `ProductAnalyticsTest` and the fresh, withdrawn and restored phases of `TelemetryPrivacyTest`. Separate local assertions, received events, trace linkage and replay playback in the report. Verify each claimed result independently.
