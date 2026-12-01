# Changelog

- 2026-12-01 18:00 Configure signed non-debuggable release APK, lint 9.5.3 without task suppression, and CI baseline-profile/nondebuggable checks; build verification pending GitHub.

## 2026-12-01 17:44 UTC — Restore successful debug build configuration

- Restore the workflow and three Gradle files exactly to commit `9089f25`, the previously successful debug configuration.
- Revert the release/ProfileInstaller change and subsequent release lint workaround after release lint analysis failed. Vela navigation source is unchanged.
- Validation: exact baseline file comparison and `git diff --check`; no new Android compilation or device test.
