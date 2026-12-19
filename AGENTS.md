# SalesDrone Android

## Keep skills current on every update

Start with the [skill catalog](skills/README.md). Read the skills for the areas you will touch. **Every repository update must include an update to the relevant instructions in `skills/` in the same change.** Cover each affected workflow, including tests, build changes, documentation and releases.

- Edit the owning `SKILL.md` or a linked reference under that skill. Record what a future contributor must do differently, an invariant to preserve or a concrete verification step. For a correction, add the regression case. Avoid timestamp bumps and duplicate change logs.
- Keep canonical files under `skills/`. The `.agents/skills` link exposes them for discovery. Add new skills to the catalog and keep their descriptions and UI metadata in sync.
- Run the affected checks. Distinguish local review tests from authenticated verification. Mention the updated skills and anything unverified in the handoff.

Run `python3 scripts/check_skills.py` to check the catalog. After staging the intended files, use `python3 scripts/check_skills.py --staged` to check the update. To check a branch, pass `--base origin/main`.

The GitHub workflow checks pull requests and pushes to main. It detects a changed skill file. Review the diff to confirm that the guidance covers the work.
