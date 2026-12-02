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

- 2026-12-02 21:37 Restore selected-place map scrolling by disconnecting the unused website Look Around preview, including late insertion; connect native deselection to map pin clearing, invalidate pending lookup/status, and handle Back for medium/results sheet while preserving selected-place dismissal priority (source commit 6726183035da2aff463667c1187bff2e954488af). Two live Apple Maps touchscreen cycles covered actual POI selection/native echo, drag with selection retained, selection-only/full-search clear, repeated injection and zero page errors. JavaScript parser and native callback/state source assertions passed. GitHub Actions run 46975254218 succeeded; release ci-21-1 APK downloaded with matching SHA-256 4d7f2a112a1510007bf9b2c51c52d5256dbf672c6f7cdc39a13ea09e0c0860a6. Native Android X/Back UI remains untested.

- 2026-12-02 22:09 Fix Flyover R3D georeference on current Apple v1490 while retaining older tiles: match the shared five-byte transform prefix in R3dCodec.kt. One current and two saved older real tile bodies passed marker/transform checks; source commit 521c2550772b5d5aa8eda4b02b88d8ea19d55d77, GitHub Actions run 46982474626 succeeded, release ci-22-1 downloaded with matching SHA-256 9f0476e7559c8c75289c45d761f8d7aa75e7dc9f60fd49d6a670478f4f7ef18b. Phone UI remains unverified.

- 2026-12-02 22:46 Stage FLW2 Flyover fidelity on test branch codex/flyover-flw2: versioned full-resolution tile stream with ground and per-layer splat constants; Worker depth indices, camera-plane group order, clipped old-tile fade, mesh/splat/resolve targets, complete MapKit GL state restore and a remote fallback switch. Add GitHub-only debug artifact with automatic diagnostic upload for phone testing. Pure JVM current v1490 tile and headless live MapKit render checks passed; GitHub Android build and phone UI remain unverified. Files: R3dCodec.kt, AppleFlyoverSource.kt, FlyoverRules.kt, FlyoverWebTiles.kt, FlyoverWebRenderer.kt, ConsumerMapController.kt, build-apk.yml.
