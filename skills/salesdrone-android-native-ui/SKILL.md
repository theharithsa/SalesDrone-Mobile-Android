---
name: salesdrone-android-native-ui
description: Build and test SalesDrone Android screens, navigation, lead actions, dashboard, emails, settings and shared avatar selection.
---

# Native UI

Start in `ui/SalesUi.java` for routing and capabilities. Follow `NativeShell`, `NavigationDock` and `Widgets` for shared layout. Keep screens native, light surfaces white and the rounded dock icon-only. Preserve accessible names, selected state and keyboard focus. Check a narrow screen, large text, dark mode, system back and the wide-screen rail.

- Compare workspace metrics and date ranges with the web Overview in the same account. Use `WorkspaceInsights` for Today, `WorkspaceMail` for conversations and `WorkspaceSettings` for settings. Check role restrictions before diagnosing missing actions. Update [web parity](../../docs/web-android-parity.md) for changed behavior.
- Open a lead on Activity. Check Details, Tasks and Files and the alignment of Call, Email, Note and Task with missing contact data and limited permissions. Verify that a draft survives navigation and refresh where supported.
- Trace icons from `data/LeadIcons.java` to `ui/LeadAvatar.java`. Match the 25 catalog IDs, labels, image hashes and Firebase Storage links across clients. Keep bundled previews usable offline. The stable ID range is `sd-01` through `sd-25`. Verify defaults against [shared fixtures](../../docs/lead-avatars/fixtures.json).
- In the picker, verify the exact selected ID by reopening the record. Pine pullover is 7, Blue cap is 17. Distinguish saved sync after reopening from automatic refresh on an open screen. Check reset, denied edits and process restart with `LeadAvatarTest`, `LeadAccessTest` and an isolated workspace.

Reproduce PR navigation failures with `WorkspaceScreenTest` on the API 35 Pixel 6 emulator, animations off. Check native lead actions, modal back behavior, workbook picker return and both themes. Preserve the required flow suite when renaming screens or tests.

If every first-screen selector times out, verify the foreground package and emulator wake state before changing selectors. Wake the isolated device and dismiss its non-secure keyguard before each UI test.
