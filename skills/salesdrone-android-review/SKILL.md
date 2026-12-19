---
name: salesdrone-android-review
description: Maintain the isolated Android reviewer workspace, bundled QuickJS service, demo data and synthetic workflows.
---

# Review workspace

Distinguish the sample tour in `DemoWorkspace` from the persistent reviewer flow in `data/ReviewSession`. Keep the reviewer’s records, mailbox, files and simulated providers isolated from live services. Trace routes through [the workspace builder](../../review-workspace/build.mjs) and the provider adapters in `review-workspace/`.

Use a separate clean SalesDrone backend checkout at the revision pinned by the builder. When updating that pin, review upstream route and dependency changes, install the matching Functions dependencies, then run from the Android root

```sh
npm ci --prefix review-workspace
npm run --prefix review-workspace build -- /absolute/path/to/SalesDrone
```

Review the generated `mobile/src/main/assets/reviewer/workspace.js` and `licenses.txt` together. Make changes in source and regenerate the bundle. Check that no secrets or customer fixtures entered the output.

Run `ReviewWorkspaceTest` and open the review workspace offline. Create a fictional enquiry, edit its icon, save a note, link a task and reopen the lead after a cold restart. Verify local email behavior and reset only the isolated test workspace.
