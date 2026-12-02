# Changelog

- 2026-12-01 18:00 Configure signed non-debuggable release APK, lint 9.5.3 without task suppression, and CI baseline-profile/nondebuggable checks; build verification pending GitHub.

- 2026-12-01 20:51 Add satellite/hybrid Flyover mesh and splats with bounded streaming/cache/upload work; preserve standard building mode, default-off toggle and release logging off. Source/shader checks passed; Android CI and device acceptance pending.

- 2026-12-01 21:05 Preserve native place annotation identity during card selection; reuse existing POIs and reserve red fallback for explicit coordinate pins. Source syntax checked; GitHub build and real UI pending.

- 2026-12-02 18:42 Port approved 2x Flyover R3D unpacker to the iOS web map; source diff checked, GitHub build and phone UI pending.

## 2026-12-01 17:44 UTC — Restore successful debug build configuration

- Restore the workflow and three Gradle files exactly to commit `9089f25`, the previously successful debug configuration.
- Revert the release/ProfileInstaller change and subsequent release lint workaround after release lint analysis failed. Vela navigation source is unchanged.
- Validation: exact baseline file comparison and `git diff --check`; no new Android compilation or device test.

- 2026-12-01 18:24 Release builds no longer start DiagLog uploader or enqueue diagnostic messages; debug uploader retained. Source syntax checked; GitHub release pending.

- 2026-12-01 18:41 Custom iOS buildings toggle on/off from 2D/3D button, off by default; drawing/fetching requires on, standard map, and 3D pitch. Source checks passed; GitHub build pending.

- 2026-12-02 21:21 Correct map control adapter startup by separating concatenated production scripts with an explicit semicolon (source commit 8271d1149254770e7f6f1f51402e1e4162a0b3ae). Live Chromium checked adapter initialization, hidden duplicate controls, camera movement, visible 55-degree tilt, mouse drag, repeated injection and zero page errors. GitHub Actions run 46972409020 succeeded; release ci-20-1 APK downloaded with matching SHA-256 249b57a80462bd11391932e110972e476b5c3b7bf460fa58f16106ed8e6e12bc. Native Android UI remains untested.
