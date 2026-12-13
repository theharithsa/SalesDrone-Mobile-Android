# iOS prompt

Implement the shared SalesDrone lead icons in the native SwiftUI app in `theharithsa/SalesDrone-Mobile-iOS`. Start from the latest code and read the repo instructions. Android is using this contract. Implement and test locally, including the fallback for the current API while backend support is rolling out. Keep App Store submission separate.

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

## Native iOS implementation

- Inspect `SalesDrone/Rep/RepRecords.swift`, `RepStore.swift`, `RepScreens.swift`, `LeadScreens.swift`, `SalesDrone/Workspace/WorkspaceEmail.swift`, `SalesDrone/Integration/SalesDroneAPI.swift` and `RecentReads.swift`. Extend `RepLead` and each permitted lead summary, including `RepTask.LeadSummary`. Preserve the difference between absent and explicitly null on the lead detail response. A plain optional decoded with `decodeIfPresent` loses that distinction. Use `container.contains(.avatarId)` or an equivalent tri-state decoder. Older saved fixtures must continue to decode.
- Replace the lead-specific uses of `RepMonogram` in `LeadRow`, `LeadHeader` and other linked views with one reusable `LeadAvatar` view. Include Today, Leads, company lists, lead details, Tasks and linked Emails where the server provides an authorized lead. Keep the member profile and Google image handling in `AccountAvatar.swift` unchanged. Hide the icon for unlinked items and keep names available to VoiceOver.
- Use the catalog links through an isolated URLSession image loader. Restrict requests to the listed SalesDrone Storage paths. Reject redirects, limit response bytes and check the PNG digest before caching. Use a bounded memory cache and a disk cache in the app’s Caches directory. Share in-flight work across rows, respect cell reuse and handle offline and corrupt data with small local previews. Keep authenticated CRM responses in the existing scoped cache.
- Follow the current native design. Use 36–44 pt circular row icons and a 56–64 pt detail icon. When `leads:edit` and assignment constraints allow an active lead to be edited and the response contains `avatarId`, show a small pencil badge. Open a native, scrollable picker with an adaptive grid, visible selection ring, catalog labels, VoiceOver selected state, 44 pt targets, Cancel and Use default. Support dark mode, Dynamic Type and Reduce Motion.
- In `RepStore`, save through the existing versioned lead API. Use a dedicated minimal payload to ensure reset encodes JSON null with `encodeNil(forKey:)`. Preserve unrelated changes when editing other fields. Keep the lead open during the request and prevent double submission. Reconcile confirmed lead data in all loaded summaries, expire affected reads, and use the workspace change signal or existing revalidation path for external edits. Keep synthetic records local. Do not migrate a local picker preference into a shared lead.
- Use this Swift default calculation after checking for a usable lead ID. A valid explicit catalog ID always wins.

```swift
func defaultAvatarIndex(_ leadID: String) -> Int {
    var h: Int32 = 0
    for unit in leadID.utf16 {
        h = (h &* 31) &+ Int32(unit)
    }
    return (Int(h % 25) + 25) % 25
}
```

## Acceptance

Test all five fixtures, an unknown ID, omitted and explicit-null fields, the exact PATCH bodies, unlinked and read-only states, stale writes, cache isolation, forced refresh, offline restart and corrupt-image recovery. Verify in a simulator using synthetic records. When the updated backend and other clients are available, change one synthetic lead on Android, confirm the same ID and image in iOS and web after refresh, reset it from iOS and verify the deterministic default on all three. Include screenshots and test evidence. Report any pending live integration separately.
