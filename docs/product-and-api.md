# Android product and API design

The first workflow is a rep finishing a customer conversation. Open the lead, review the relevant call or selected message, edit the comment, and save it to that lead’s activity history. Reps can add a dated task from the lead. The native app offers authenticated CRM access and a separate local demo with fictional records.

## Product and data model

The iOS app gives reps Today, Leads, Tasks, Workspace and lead search. Today prioritizes callbacks. The lead screen brings contact details, stage, prior conversations, tasks, files and stage history together. Android reuses Today, Leads and Tasks and adds Review for communication drafts. Workspace tools such as imports, exports, Lead Hygiene and Lead Assistant are later parity work governed by the member’s capabilities. [iOS navigation](https://github.com/theharithsa/SalesDrone-Mobile-iOS/blob/c0310c11d017eb2284fa365ed709ece21db1aa03/SalesDrone/App/AppNavigation.swift) · [iOS rep workflows](https://github.com/theharithsa/SalesDrone-Mobile-iOS/blob/c0310c11d017eb2284fa365ed709ece21db1aa03/SalesDrone/Rep/RepStore.swift)

SalesDrone stores its business records in workspace-scoped Firestore collections. The schema below was checked against the server validators, transaction writers, indexes and rules on the parent repository’s public main branch at `e514979`. Firestore rules deny direct client reads and writes. Android uses the same authorized HTTPS API as iOS. [Input schemas](https://github.com/theharithsa/SalesDrone/blob/e514979f37d3a0b85568a6ffbef7199d4ee5895d/functions/src/contracts.js) · [Indexes](https://github.com/theharithsa/SalesDrone/blob/e514979f37d3a0b85568a6ffbef7199d4ee5895d/firestore.indexes.json) · [Firestore rules](https://github.com/theharithsa/SalesDrone/blob/e514979f37d3a0b85568a6ffbef7199d4ee5895d/firestore.rules)

| Record | Fields relevant to the phone | Design consequence |
| --- | --- | --- |
| `members` | `active`, `role`, `scope`, `capabilities` | Read the effective member from the API. A workspace policy can restrict a member to assigned leads. |
| `leads` | `id`, `name`, `company`, `phoneNormalized`, `assignedToUid`, `stage`, `doNotContact`, `needsReview`, `archived`, `latestComment`, `version` | Show the selected lead before posting. Check contact restrictions before offering a call. Use the server’s current version when saving. |
| `activities` | `id`, `leadId`, `actorUid`, `type`, `notes`, `createdAt`, `revision`; calls can include `outcome`, `disposition`, `durationSeconds` | A reviewed message becomes a note. A call can become a call activity with a rep-selected outcome. The server supplies the author and posting time. |
| `tasks` | `leadId`, `recipientUid`, `creatorUid`, `title`, `dueAt`, `timezone`, `kind`, `state`, `version` | Label lead-linked work and personal reminders separately. Respect per-record management rights. |
| `leadTransitions` | `leadId` and stage transition history | Use Journey for stage changes and Activity for comments and calls. |

## Communication review

| Source | Input to review | Decision before saving |
| --- | --- | --- |
| Rep starts a call from a lead | Open the system dialer with `ACTION_DIAL`. On return, offer the lead’s empty call form. | The rep confirms whether a call happened, picks an outcome and supplies a comment. Returning from the dialer cannot establish connection or duration. [Android dial intent](https://developer.android.com/guide/components/intents-common#DialPhone) |
| Rep selects message text | Receive user-shared `text/plain` where the source app supports sharing, or accept a manual paste. Shared text may omit sender metadata. | Select the lead, remove unrelated content, then save the edited text as a note. Dismiss discards the draft. [Android Sharesheet receiving](https://developer.android.com/develop/ui/compose/sharing/receive) |
| Optional enterprise call-log feature | The managed debug option looks up the selected lead’s number for the last seven days after the signed-in rep requests access and Android grants it. | The rep picks a matching call, reviews its date, direction and duration, and approves the comment. Denial or revocation leaves manual entry available. |

Google Play lists a case-by-case enterprise CRM exception for selected call-log permissions, including `READ_CALL_LOG`. Its CRM exception excludes `READ_SMS`. The general release design uses the dialer, explicit text sharing and manual entry. Approval, disclosure and runtime permission for any call-log edition are separate decisions. [Google Play permission policy and exception table](https://support.google.com/googleplay/android-developer/answer/10208820?hl=en)

## Mobile API contract

All paths below are relative to `/api/v1`. The existing contract supports the pilot’s approved saves. The native client uses these routes for live workspace operations. Authenticate with a Firebase ID token in `Authorization: Bearer …` and an App Check token in `X-Firebase-AppCheck`. Resolve the session with `GET /me` before displaying live data. [OpenAPI 1.40.0](https://github.com/theharithsa/SalesDrone/blob/e514979f37d3a0b85568a6ffbef7199d4ee5895d/docs/openapi.json) · [iOS authenticated client](https://github.com/theharithsa/SalesDrone-Mobile-iOS/blob/c0310c11d017eb2284fa365ed709ece21db1aa03/SalesDrone/Integration/SalesDroneAPI.swift)

| Android action | Existing request | Client behavior |
| --- | --- | --- |
| Show the account photo | `GET /me` and Firebase Auth | Verify the Firebase user ID against the member identity. Load the Google photo over HTTPS without sending CRM tokens and keep the bitmap in memory for this account. Use initials if unavailable. |
| Show workspace insights on Today | `GET /dashboard` | Use the same scoped counts and 14-day activity as the web dashboard. Respect `leads:read`, feature access and scan limits. Refresh when the user requests it or returns after a change. |
| Get a dashboard briefing | `POST /dashboard/insights` with `{}` | Request it automatically only in automatic mode with intelligence enabled. Otherwise an authorized member can tap **Get insights**. Read the `brief` object from a `Ready` response and open its cited records through the workspace API. |
| Load Today or Tasks | `GET /tasks?view=accessible` | Follow `nextCursor`. Linked tasks follow lead visibility. Unlinked personal reminders are restricted to their owner. |
| Find a lead | `GET /leads` with `field` and `search` | For a phone lookup, use the server’s normalized format and percent-encode the leading plus. The lookup is exact and scope-filtered. Require selection when the number matches several records. Offer manual search for missing or unknown numbers. |
| Open a lead | `GET /leads/{id}`, `GET /leads/{id}/activities`, `GET /field-options` | Load current lead version, paginated history and configured stage/outcome/disposition choices. |
| Save a reviewed comment or call | `POST /leads/{id}/activities` with a UUID `Idempotency-Key` | Require `activities:write`. Send the current `expectedVersion`. The response contains `activity` and the updated `lead`. |
| Create or edit a lead | `POST /leads`, `PATCH /leads/{id}` | Send the fields the rep edited and the current version for an update. |
| Add or update a task | `POST /tasks`, `PATCH /tasks/{id}`, `PATCH /leads/{leadId}/tasks/{id}` | Set due time and time zone on creation. Send the task version and update comment on completion or reopening. |
| Accept a workspace invitation | `POST /invitations/{id}/accept`, then `GET /me` | Reload the member’s capabilities after the rep accepts. |

For a shared message, the following is a complete example body. The user can edit the note up to the contract limit of 4,000 characters.

```json
{
  "type": "note",
  "notes": "Please send the revised proposal on Monday.",
  "expectedVersion": 4
}
```

For a call, set `type` to `call`, choose a configured `outcome`, and include the rep’s `notes`. Include `durationSeconds` only if known. The activity contract has no SMS type, message-body field, device call identifier or original event timestamp. `createdAt` refers to posting time. The server updates `latestComment` from the approved notes. A call also updates `lastContactAt` at save time, so importing historical calls as new contacts would distort recency. The call-history picker opens a historical note with the occurrence time for an older call. [Activity transaction](https://github.com/theharithsa/SalesDrone/blob/e514979f37d3a0b85568a6ffbef7199d4ee5895d/functions/src/app.js#L1848-L1948)

Keep a pending attempt’s key and body stable after an uncertain write. A retry can replay the successful response for seven days, subject to current access. On `STALE_VERSION`, refresh the lead, show the draft again and let the rep reconfirm. On an expired key, reconcile the timeline before creating a fresh attempt. Handle scope loss by clearing the lead and its draft. The server rejects calls on suppressed, review-required or archived leads. Changing stage also needs `leads:edit`. Avoid logging phone lookup queries, notes or shared text to diagnostics. [Replay and access contract](https://github.com/theharithsa/SalesDrone/blob/e514979f37d3a0b85568a6ffbef7199d4ee5895d/docs/API.md)

## Pilot acceptance criteria

1. **Verify live reads.** Register production Play Integrity, verify active membership, and compare an assigned rep’s lead and task lists with the web app. Exercise empty lists, pagination and reassignment.
2. **Verify live saves.** Use the dialer return form, share target and manual comment flow. Verify that one approved save yields one timeline entry on the web, even after a dropped response. Check cancel, stale version, restricted outreach and denied access with separate test accounts.
3. **Evaluate enterprise call history.** Confirm distribution, eligibility, scope and retention with the product owner. If structured event time or cross-device source deduplication becomes necessary, design a versioned extension to the activity schema and define retry, deletion and migration behavior before shipping it.
4. **Pilot the wider app.** Test on physical Android phones and a large screen, including TalkBack, system back, large text and reduced motion. Compare API authorization and lead visibility across Android, web and iOS. Validate consent-controlled Dynatrace signals against backend spans during the live pilot.

## Shared lead icons in 1.6.0

An authorized lead detail advertises icon editing with an explicit `avatarId` key. A null value selects the default. Missing keys leave editing unavailable. On an active lead, members with edit access can send an allowed catalog ID from `sd-01` through `sd-25`, or JSON null, using the existing lead PATCH with `expectedVersion` and one idempotency key per save. Omission preserves the current choice.

The app reads the pinned catalog locally, renders bundled previews immediately and downloads verified artwork from the catalog's Firebase Storage links without CRM credentials. Automatic icons use the exact lead ID and Java floor modulo 25 of its string hash. Google account photos remain separate. The existing workspace revision check refreshes shared selections after a change.
