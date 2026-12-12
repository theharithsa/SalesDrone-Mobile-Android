# SalesDrone web and Android feature comparison

Android 1.2.0 (5) includes all ten destinations in the SalesDrone 2.16.0 web navigation. The previous release, 1.1.0 (4), included five. This comparison uses the deployed web sample and the web navigation, settings registry and backend handlers at revision `e514979`. Access follows the signed-in member’s workspace, role, capabilities and enabled features. [Web app](https://sales-drone-avinya.firebaseapp.com/) · [Web navigation](https://github.com/theharithsa/SalesDrone/blob/e514979f37d3a0b85568a6ffbef7199d4ee5895d/apps/web/src/components/WorkspaceNavigation.tsx)

## Find a workflow

| Web destination | Where it lives in Android 1.2 |
| --- | --- |
| Today | The Today tab shows the agenda and next callback. Open **Workspace tools → Pipeline report** for grouping, insights and drill-downs to matching leads. |
| Leads | Open the Leads tab for search, contact details, configured qualification fields, sales journey, calls, comments and tasks. **Workspace tools → Lead worksheet** adds search across lead fields and comments, column filters, pagination, Excel export and a reviewed batch editor. |
| Companies | Open the company directory from Leads. Search companies, open the matching lead list or start a new enquiry for that company. |
| Tasks | The Tasks tab and an individual lead show work in the member’s scope. Authorized reps can create, edit, reschedule, complete, reopen and delete tasks. Open a lead’s task tools to manage assignments. |
| Notifications | Open the inbox from Today. Page through notices, mark read status and follow references to leads or tasks. **Settings → Notifications & devices** supports Android push registration, test delivery and revocation. |
| Team | **Today → Workspace tools → Team** shows team workloads, outcomes, trends, member activity and related leads. |
| Lead Hygiene | **Workspace tools → Lead Hygiene** opens scans, findings and review actions. AI review uses the workspace’s permissions. |
| Lead Assistant | **Workspace tools → Lead Assistant** opens questions, sourced answers and saved conversations for authorized members. |
| Email | **Workspace tools → Email** opens threads, compose and reply when workspace Email beta is enabled for the member. |
| Import enquiries | **Workspace tools → Import enquiries** opens the Android file picker, parses CSV or Excel, maps columns and stages, and supports server preview, commit and import history for authorized users. |

The Android Review tab also accepts explicitly shared text. A rep can select the lead, edit the comment and save it. The Play build can open the dialer and record a rep-entered call outcome. It requests neither SMS nor call-log access.

## Lead details and administration

The native lead view uses configured labels and field order. It supports standard and custom fields, including multiple-choice values, scores, stage history, activity and linked tasks. Lead tools add file upload/download, score refresh, eligible activity corrections, automatic reminders, task assignment, reassignment, suppression and archiving. **Settings → Archives** can restore a retained record. File transfers use Android’s system document picker. Lead uploads follow the server’s 8 MiB limit.

## Settings

All 20 web settings sections have in-app entry points. Seven use Android controls. The other 13 now open packaged workspace screens in the current SalesDrone session. [Web settings registry](https://github.com/theharithsa/SalesDrone/blob/e514979f37d3a0b85568a6ffbef7199d4ee5895d/apps/web/src/lib/settings-sections.json)

| Sections | Android implementation |
| --- | --- |
| Profile, About SalesDrone, Appearance & time | Native account, role, version, system/light/dark theme and display time zone. Android uses system text size. The extended product story and browser-specific reading styles remain on the web. |
| Automatic reminders, Email preferences, Reports & lead access, Feature access | Native controls for personal schedules, delivery preferences and authorized workspace policies. |
| Notifications & devices, Archives | Manage devices and retained leads. Enabling reminders on this Android device also requests its OS notification permission where required. |
| Field definitions, Field order, Lead page header, Choice lists | Configure the shared lead model, ordering, header fields and workspace choices. |
| Dashboard insights, Lead scoring, Lead research | Manage the workspace’s intelligence settings. |
| Developer settings, People & access, Lead data management, Email notifications | Manage scoped tokens, membership, reviewed bulk changes and workspace delivery policies. Developer documentation opens in the browser. |

## Presentation and verification

The illustrated sign-in adapts to portrait and wide windows. Four primary destinations share a rounded navigation bar on phones and a navigation rail on wider screens. The sign-in, workspace navigation and lead panels use Android motion settings. The launcher provides adaptive and monochrome icons. [Release walkthrough](../design/android/SalesDrone-1.2-review.mp4)

Advanced screens reuse the pinned web implementation packaged with the app. An origin-restricted Android adapter handles authorization, API calls and document selection. Android System WebView or Chrome 107+ is required for these screens. The fictional demo allows local reports and workbook previews. Sending email, administering a workspace, committing an import and receiving live push require a suitably authorized live account.

The release walkthrough uses fictional data on Android. Separately, 25 packaged screens and lead-tool sections rendered against an isolated instance of the SalesDrone backend with a synthetic member. That exercise included reading a saved comment, retrieving a worksheet row and previewing an import. Production Google sign-in, an authenticated save and replay playback require a separate signed-in device check.
