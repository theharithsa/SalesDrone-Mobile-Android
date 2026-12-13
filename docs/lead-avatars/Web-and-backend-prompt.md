# Web and backend prompt

Implement shared lead avatars in the SalesDrone CRM web app and Firebase Functions backend in `theharithsa/SalesDrone`. Work from the current main branch. Read the repository instructions and use the established feature, test and release workflows. Android already uses the contract below. Keep the API compatible with existing clients. This task covers implementation and test evidence. Keep deployment separate.

## Shared SalesDrone v1 contract

Use the [Firebase Storage catalog](https://firebasestorage.googleapis.com/v0/b/sales-drone-avinya.firebasestorage.app/o/public%2Flead-avatars%2Fv1%2Fcatalog.json?alt=media&token=22927d75-1e6a-4e89-a3c4-6c08245b13d3) for the 25 original SalesDrone icons. Its SHA-256 is `65e4ac886c0eb960c3e00bd7c73240a55a5585d3c4a24872ac0ac76e3b21c4b3`. Download the catalog at development or build time, check its digest, and bundle that exact JSON so startup works offline. The existing bucket is `sales-drone-avinya.firebasestorage.app`. Leave bucket rules unchanged.

The ordered `avatars` array contains `id`, `label`, `url` and `sha256`. Render each 256 × 256 transparent PNG from that entry’s HTTPS URL. The source is the existing versioned public artwork under `public/lead-avatars/v1/`. Preserve each link including its query. Never send CRM authorization, lead data or custom identity headers to Storage. Keep URL queries and lead identifiers out of telemetry. Reject arbitrary image URLs in lead data. Cache artwork by catalog version and ID, merge duplicate in-flight loads and show small bundled previews offline. Keep these easily distinguished, flat, faceless icons across light and dark themes. Keep signed-in Google photos and staff profile avatars separate.

Each lead carries one workspace-shared `avatarId`. Valid values are the strings `sd-01` through `sd-25`, or explicit JSON null for automatic selection. A missing field on a **detail** response means the API has not advertised editing support yet. In that case show the default and hide the edit control. An unknown ID also displays the stable default. Show no lead image for a missing or blank lead ID.

Set an icon with `PATCH /api/v1/leads/{id}` and the body `{"avatarId":"sd-04","expectedVersion":7}`. Reset with `{"avatarId":null,"expectedVersion":8}`, using the current version in each case. Omitting `avatarId` must preserve the choice. Use the existing authenticated client, version checks, and a UUID `Idempotency-Key` per logical change. If the reply is lost, reconcile against a fresh authorized detail response before retrying. On a version conflict, refresh and let the user choose again. Show success only after server confirmation. Never use a private preference, an initial, a URL, a bitmap, a name or a guessed personal attribute as the stored choice.

Use the exact lead ID with no normalization. For automatic selection, start at zero and fold each UTF-16 code unit with signed 32-bit wrapping arithmetic, multiplying by 31 and adding the unit. Apply a non-negative modulo 25 to the final signed integer. Use that zero-based index into the catalog. This matches Android’s `Math.floorMod(leadId.hashCode(), 25)`.

| Lead ID | Expected default |
| --- | --- |
| `anika` | `sd-17` |
| `ravi` | `sd-05` |
| `polygenelubricants` | `sd-03` |
| `ड्रोन` | `sd-18` |
| `🌿A` | `sd-13` |

## Backend first

1. Inspect `functions/src/contracts.js`, `functions/src/app.js`, `functions/src/leads.js` and `functions/src/workspace-revision.js`. Extend the strict `LeadPatch` validator with an optional nullable catalog ID constrained to the 25 exact strings. Reject blank values, numbers, lowercase variants outside the list, arbitrary URLs and non-null objects. Keep the existing strictness on all other fields.
2. Separate `avatarId` before passing ordinary lead fields to `normalizeLead`. The current code reparses changes with the strict `LeadInput` schema. Preserve the old value for unrelated changes, including bulk edits. Check explicit property presence to distinguish reset from omission. Do not require a backfill for old records.
3. Keep `leads:edit`, active membership, assignment scope, archive restrictions, App Check and version checks on the server. Use the existing transaction and audit mechanisms, preserve existing PATCH clients without an idempotency header, and support safe retries for new clients. An avatar-only change must avoid unrelated contact, stage, email, reminder or lead-scoring effects. Advance the version and the existing workspace change signal once. Return the full updated lead with `avatarId`, including null on reset.
4. After the write contract works, expose `avatarId` on authorized lead detail and list responses, including a null default for old records. Carry it on company leads, searches, dashboard, permitted archived rows and linked task, activity, report and email summaries. Use sibling `avatarId` for flat `leadId` projections and `lead.avatarId` for nested summaries. Avoid per-row lookups and changes to denied projections. Include the API docs, demo fixtures and isolated reviewer data. Keep raw Firestore and Storage client writes disabled.

## Web

- Check the current `firebase.json` hosting headers. Include only `https://firebasestorage.googleapis.com` in addition to the current `img-src` sources on the relevant app routes. Keep the other CSP directives intact. The catalog can be bundled at build time. Display artwork with a plain `img` element, the pinned URL, dimensions, a local error fallback and `referrerPolicy="no-referrer"`. Avoid a runtime cross-origin catalog fetch or a canvas requirement.
- Use one reusable, accessible React component wherever a lead identity appears. Inspect `LeadBlade.tsx`, `LeadPage.tsx`, `LeadHeaderContext.tsx`, `WorksheetLeads.tsx` and `BookLeadIndex.tsx` under `apps/web/src/components`, plus the linked views. Use roughly 36–44 px in lists and 56–64 px in the header. Keep adjacent text readable and use empty alt text for decorative images.
- For an authorized, editable lead, place a small pencil next to the icon. Open a keyboard-accessible picker in catalog order with 5 columns where space allows, a visible selection ring, text alternatives using catalog labels, Escape, focus return, Cancel and Use default. Keep the lead visible while saving. Use the existing mutation flow. Update loaded occurrences and invalidate relevant entries in `apps/web/src/lib/workspace-read-cache.ts`. Respect the workspace revision and access changes without polling per row.
- Compute the default index exactly as follows.

```ts
function defaultAvatarIndex(leadId: string): number {
  let h = 0
  for (let i = 0; i < leadId.length; i++) {
    h = (Math.imul(h, 31) + leadId.charCodeAt(i)) | 0
  }
  return ((h % 25) + 25) % 25
}
```

## Acceptance

Run the repository checks plus emulator tests for explicit, missing, null, invalid and stale values, unauthorized or archived changes, retries and unchanged edits. Exercise links under the actual deployed-style CSP, offline reads, light and dark themes, small widths and keyboard navigation. With one synthetic lead, change its icon on web, confirm Android and iOS after revision refresh, reset on another client and verify the stable default everywhere. Record any unavailable clients as pending. Return a change summary, test evidence, screenshots and the API rollout order. Use test data only.
