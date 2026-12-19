# SalesDrone Android skills

Read the relevant instructions before editing and update them in the same change. Combine skills when a workflow crosses boundaries. For example, an avatar change can affect the native picker, API and review workspace.

Paths in these skills start at the repository root. Java paths are relative to `mobile/src/main/java/com/salesdrone/app/`. Instrumentation tests are under `mobile/src/androidTest/java/com/salesdrone/app/`.

| Skill | When to use it |
| --- | --- |
| [Native UI](salesdrone-android-native-ui/SKILL.md) | Build and test SalesDrone Android screens, navigation, lead actions, dashboard, emails, settings and shared avatar selection. |
| [Sign-in and App Check](salesdrone-android-session/SKILL.md) | Diagnose SalesDrone Android sign-in, device verification, Firebase App Check, Google credentials and workspace membership. |
| [API and cache](salesdrone-android-data/SKILL.md) | Change SalesDrone Android workspace API calls, lead mutations, data permissions, caching and refresh behavior. |
| [Review workspace](salesdrone-android-review/SKILL.md) | Maintain the isolated Android reviewer workspace, bundled QuickJS service, demo data and synthetic workflows. |
| [Observability](salesdrone-android-observability/SKILL.md) | Maintain SalesDrone Android Dynatrace, Firebase Analytics, consent, login diagnostics and trace correlation. |
| [Build and release](salesdrone-android-release/SKILL.md) | Verify PR checks and branch protection, build, test and distribute SalesDrone Android bundles, verify Android version compatibility and confirm Play testing status. |

See [the maintenance rule](../AGENTS.md) for the local check and discovery path.
