# SalesDrone web and Android feature comparison

Android 1.3.0 (6) implements the ten destinations and twenty settings sections in SalesDrone web 2.16.0 with native Android views. The comparison follows the web navigation, settings registry and backend handlers at revision `e514979`. Access follows the signed-in member’s workspace, role, capabilities and enabled features. [Web app](https://sales-drone-avinya.firebaseapp.com/) · [Web navigation](https://github.com/theharithsa/SalesDrone/blob/e514979f37d3a0b85568a6ffbef7199d4ee5895d/apps/web/src/components/WorkspaceNavigation.tsx)

## Find a workflow

| Web destination | Where it lives in Android |
| --- | --- |
| Today | **Workspace insights** shows the visible pipeline, open reminders, 14 days of outreach, and scores when permitted. The briefing follows the workspace’s manual or automatic setting and links to the leads and reminders it references. **View full dashboard** opens pipeline grouping, workloads, call outcomes and follow-ups. The agenda and next callback follow the snapshot. |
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

Settings use the signed-in member’s permissions to show the personal and administrative sections available to them. [Web settings registry](https://github.com/theharithsa/SalesDrone/blob/e514979f37d3a0b85568a6ffbef7199d4ee5895d/apps/web/src/lib/settings-sections.json)

| Sections | Android implementation |
| --- | --- |
| Profile, About SalesDrone, Appearance & time | The header, Settings and Profile show the signed-in Google photo, with initials while it loads or when unavailable. Profile shows the account and role. Appearance controls include light/dark/system mode, time zone, accent palette, font, reading size, book mode and alphabetical lead index. Reading size builds on Android’s accessibility text scale. |
| Automatic reminders, Email preferences, Reports & lead access, Feature access | Native controls for personal schedules, delivery preferences and authorized workspace policies. |
| Notifications & devices, Archives | Manage devices and retained leads. Enabling reminders on this Android device also requests its OS notification permission where required. |
| Field definitions, Field order, Lead page header, Choice lists | Configure the shared lead model, ordering, header fields and workspace choices. |
| Dashboard insights, Lead scoring, Lead research | Manage the workspace’s intelligence settings. |
| Developer settings, People & access, Lead data management, Email notifications | Manage scoped tokens, membership, reviewed bulk changes and workspace delivery policies. The searchable API reference shows methods, routes and responses in Android. |

## Presentation and verification

The illustrated sign-in adapts to portrait and wide windows. Four primary destinations share a rounded navigation bar on phones and a navigation rail on wider screens. The sign-in, workspace navigation and lead panels use Android motion settings. The launcher provides adaptive and monochrome icons. [Release walkthrough](../design/android/SalesDrone-1.3-native-review.mp4)

The app uses Android form controls, account selection, dialogs, date pickers and system file selection. Workbook parsing and Excel generation run on the device. The short demo supports local reports and workbook previews. In 1.3.1, **Open review workspace** makes the Admin screens available with fictional device-local data, including import commits, attachments, email, scoring and settings. Production workspaces use the member’s real permissions and configured services.

The 1.3.1 release walkthrough shows a saved lead comment surviving an app restart, followed by a locally delivered email reply. The device suite passed 36 tests and skipped three conditional identity and telemetry checks. [Review workspace recording](../design/android/SalesDrone-1.3.1-review-workspace.mp4)

On an Android 17 emulator a synthetic member opened all 25 workspace destinations and lead-tool sections against an isolated instance of the SalesDrone API. Integration checks exercised comment correction, archiving and restoring a lead, field reordering, custom fields, dashboard grouping, and sending and replying to workspace email through a test mail provider. A CSV import preserved the lead and its comment, and an Excel export reopened with both lead records and their versions.

The first 68 seconds of the video show the optimized release using its fictional demo workspace. The second chapter shows role-gated Email, field administration, a corrected timeline entry, scoring and member access on the isolated backend. The standard device run passed 34 of 37 tests. The other three passed separately using the Firebase Authentication emulator and isolated cold starts for telemetry opt-out and restoration. Signed-in tester identity, a production comment and visual playback of that session in Dynatrace still require a Google Play device signed in to the tester account.
