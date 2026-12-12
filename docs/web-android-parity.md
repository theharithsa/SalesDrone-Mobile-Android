# SalesDrone web and Android feature comparison

Reviewed the deployed SalesDrone 2.16.0 sample workspace on 12 December 2026. The walkthrough included Settings, the lead worksheet, and a lead’s expanded Details & qualification and activity tabs. The web navigation, settings registry and API handlers at commit `e514979` cover additional role-gated workflows. The Android baseline is the internal Play release 1.0.2 (3). [Deployed web app](https://sales-drone-avinya.firebaseapp.com/) · [Web navigation](https://github.com/theharithsa/SalesDrone/blob/e514979f37d3a0b85568a6ffbef7199d4ee5895d/apps/web/src/components/WorkspaceNavigation.tsx) · [Web application](https://github.com/theharithsa/SalesDrone/blob/e514979f37d3a0b85568a6ffbef7199d4ee5895d/apps/web/src/App.tsx)

## Workspace destinations

Android 1.0.2 covered parts of **3 of the 10** destinations in the web navigation. **7** had no native counterpart. Version 1.1.0 adds Companies and Notifications, bringing native coverage to **5 of 10**. The table counts a destination when it has a working native workflow. The app’s Android-specific Review tab handles the system dialer and selected shared text. Settings is inventoried separately because the web opens it outside the navigation groups.

| Web destination | Android 1.0.2 | Android 1.1.0 and remaining work |
| --- | --- | --- |
| Today | Agenda and next callback | Agenda, callback and access to the inbox. The web also has pipeline grouping, drill-down reports, dashboard insights and weekly summaries. |
| Leads | List, basic record, call/comment entry, limited edit form | Configured lead details, qualification, linked records and editing are available. See the record comparison below. |
| Companies | Missing | Search the scoped, paginated directory, open leads for an exact company match, and start an enquiry with its company already filled in. |
| Tasks | Create, complete or reopen | These operations and lead-linked tasks are available. The web also supports editing task details, rescheduling, deletion and broader team assignment workflows. |
| Email | Missing | The gated workspace for email threads and sending remains on the web. Personal email delivery settings are accessible in Android. |
| Notifications | Missing | Open the inbox from Today, page through entries, change read status, and open the referenced lead or task. Background push delivery and device registration remain on the web. |
| Team | Missing | Team-level performance, rep drill-down and activity reports remain on the web. |
| Lead Hygiene | Missing | Contact matches, missing-data findings and archive review remain on the web. |
| Lead Assistant | Missing | Natural-language queries, sourced answers and saved conversations remain on the web. |
| Import enquiries | Missing | Spreadsheet upload, column and stage mapping, duplicate review and import history remain on the web. |

## Lead records

| Workflow | Android coverage in 1.1.0 |
| --- | --- |
| Contact and enquiry | Shows available contact, organisation, source, stage, enquiry dates, status and discussion fields. The form uses workspace labels, choices and supported custom field types. Reads and writes use the signed-in member’s scope. |
| Qualification and journey | Shows the existing score and supporting evidence when available to the member, plus recorded stage history and configured stages. Recalculating scores remains a web workflow. |
| Activity and related work | Supports comments, calls, linked tasks, and file metadata. Web-only workflows include attaching or downloading files, correcting an earlier timeline entry and email thread management. |
| Worksheet operations | Search is available in the native app. The web remains the destination for spreadsheet export, batch edits and its full combination of filters and configurable worksheet columns. |
| Record administration | Reassignment, outreach suppression and archiving/restoring records remain web workflows. The native app observes server restrictions on outreach. |

## Settings

The web registry contains **20** sections: 7 personal/product sections and 13 marked Admin. The previous native workspace screen surfaced profile details, local dark mode, diagnostics and sign-out. It had partial counterparts for **2** catalog entries. In 1.1.0, **7** sections have native controls or content. The other **13** have browser handoffs subject to the signed-in member’s access. Opening the web uses the browser’s own SalesDrone session. The Android demo keeps its changes on the device. [Web settings registry](https://github.com/theharithsa/SalesDrone/blob/e514979f37d3a0b85568a6ffbef7199d4ee5895d/apps/web/src/lib/settings-sections.json)

| Web settings | Android 1.1.0 |
| --- | --- |
| Profile, About SalesDrone | Native identity, workspace role, product and version details. The extended product story is on the web. |
| Appearance & time | Native system, light and dark themes and display time zone. Font families, accents, book mode and web display scale remain web preferences. Android respects the device font size. |
| Automatic reminders, Email preferences | Native personal reminder rules and personal email delivery/digest schedules, according to account access. |
| Reports & lead access, Feature access | Native Admin workspace policy controls. Version checks protect concurrent changes. |
| Notifications & devices, Archives | Browser handoff for device registration and retained records. The native notification inbox is under Today. |
| Field definitions, Field order, Lead page header, Choice lists | Browser handoffs for configuring the lead model. Native lead screens consume workspace field options. |
| Dashboard insights, Lead scoring, Lead research | Browser handoffs for configuring intelligence. |
| Developer settings, People & access, Lead data management, Email notifications | Browser handoffs for token management, membership, bulk data operations and workspace-wide email policy. |

## Android presentation

On compact screens, four labeled Material navigation destinations share a rounded surface and an active indicator. Wider windows use a navigation rail. Tabs and parent/child screens use different transitions. An Android animation scale of zero disables app transitions. The launcher uses the SalesDrone brand mark, an adaptive background, and an Android 13+ monochrome layer. The same app identity is available to the share sheet and system app information. A 512 px Play listing asset is included under `design/android/`. [Android navigation patterns](https://developer.android.com/design/ui/mobile/guides/layout-and-content/layout-and-nav-patterns) · [Adaptive icon guidance](https://developer.android.com/develop/ui/compose/system/icon_design_adaptive)
