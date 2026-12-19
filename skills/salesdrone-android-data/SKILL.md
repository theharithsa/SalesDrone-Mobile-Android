---
name: salesdrone-android-data
description: Change SalesDrone Android workspace API calls, lead mutations, data permissions, caching and refresh behavior.
---

# API and cache

Start with [the API mapping](../../docs/product-and-api.md), then `data/WorkspaceApi`, `SalesDroneApi` and `WorkspaceReadCache`. Compare the versioned contract in [SalesDrone](https://github.com/theharithsa/SalesDrone/blob/main/docs/openapi.json). Check parity in demo and review implementations when changing an interface.

- Preserve authenticated requests, assignment scope and capability checks. Keep an idempotency key for retries of the same write and send the current expected version. Reconcile ambiguous outcomes before repeating a mutation. Never silently overwrite a newer edit.
- For lead icons, PATCH the chosen `avatarId`. Explicit null resets it. Omission leaves the value alone. Preserve access to older read projections and avoid editing archived records. Verify list and detail after a save.
- Keep the live cache in memory and scoped to one verified session. Share identical in-flight reads and return independent JSON copies. Follow the [cache table](../../README.md#live-workspace-cache) for first pages, Today and field options. Exclude searches, record details, later pages, files, inbox and credentials.
- Test the foreground `workspaceRevision` check, fallback when missing, pending forms, explicit refresh, incoming reminders, successful and uncertain writes, and sign-out during an in-flight read. Results from the old session must never populate a new one.

Exercise `SalesDroneApiTest` and relevant workspace tests. For authorized live QA, use a uniquely named synthetic lead, archive it after testing and verify both the archive and zero active matches.

Run `:mobile:testCrmDebugUnitTest` for lead creation. Keep the JVM JSON dependency test-only. Cover formatted numbers, digit limits, malformed input, date validity and the exact client-owned fields. Confirm error codes separately for missing phone and invalid date.
