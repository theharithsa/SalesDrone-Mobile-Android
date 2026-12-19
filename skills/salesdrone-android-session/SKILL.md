---
name: salesdrone-android-session
description: Diagnose SalesDrone Android sign-in, device verification, Firebase App Check, Google credentials and workspace membership.
---

# Sign-in and App Check

Trace `MainActivity` → `data/LiveSession` → `data/SalesDroneApi` → `ui/SalesUi`. Separate the following stages when diagnosing a failed login.

1. Check the installed package, version, installer and Android version. The local Firebase configuration belongs in `mobile/google-services.json`. Keep it private. Match Google OAuth SHA-1 and App Check SHA-256 to the certificate Play delivers for that Android version. Check previous signing keys after rotation.
2. Distinguish credential selection, Firebase sign-in, ID token retrieval and Play Integrity attestation. The “Device verification failed” message groups failures obtaining the App Check token, including timeouts. A Play install alone does not identify the failing condition.
3. Check the session request and active membership separately. A Google success event can precede an App Check failure. A successful `GET /api/v1/me` response alone does not prove active membership. Check invitations and revoked access.
4. Record time with zone, app version, Play Protect certification, Play services updates and network conditions. Correlate redacted events using the [observability skill](../salesdrone-android-observability/SKILL.md). Avoid collecting raw tokens or credentials.

Verify with a Play-installed build on a physical device when checking live login. `LiveIdentityEmulatorTest` covers simulated identity. An offline emulator smoke test cannot establish live authentication. Keep production enforcement intact.
