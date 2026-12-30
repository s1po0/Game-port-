# Plan — Bannerlord Recomp for Android

This document is the roadmap for turning the scaffold in this repository into a working Bannerlord port, following the [sekiro-recomp](https://github.com/Lazaer-YZY/sekiro-recomp) architecture.

## 0. Architecture (same as Sekiro)

| Part | What it is | Bannerlord adaptation |
| --- | --- | --- |
| The app | Winlator-Ludashi + patches (`patches/ludashi`) | Package `com.bannerlordrecomp.android`, exe `BannerLord.exe`, game folder `Games/Bannerlord` |
| Windows functions | Wine (Proton 11, ARM64EC) | Same |
| The game's code | FEX runs x86-64 on arm64; rebuild tool pre-compiles hot functions | **Must regenerate** hot-function lists from `BannerLord.exe` |
| The rebuilding | Bloodborne Android Rebuild Tool (changed) | Same tool, new lists |
| Graphics | DXVK + patches, Mesa Turnip | Same, but Bannerlord needs different presets (heavier) |
| Steam's part | Offline stand-in for `steam_api64.dll` (`tools/steamstub`) | **Must adapt**: Bannerlord's Steam calls differ from Sekiro's |

## 1. Phase 1 — Scaffold (this commit) ✅

- [x] Repository structure: `tools/`, `patches/`, `docs/`, `app_licences/`
- [x] README, INSTALL, BUILDING, PLAN, KNOWN_ISSUES, PHONES
- [x] Build scripts adapted from Sekiro (`ban_app_build.sh`, `ban_build_*.sh`)
- [x] Steam stub skeleton (`tools/steamstub/`)
- [x] Patches directory structure (empty, to be filled)
- [ ] First APK build on Windows + WSL (needs ~60 GB, JDK 17, Android SDK, LLVM)

## 2. Phase 2 — Game-specific analysis (needs BannerLord.exe)

1. **Identify the exe**: `BannerLord.exe` (Steam version). Record version, size, SHA-256.
2. **Steam wrapper**: Check if the Steam exe has a DRM wrapper (like Sekiro's). If so, the app must create an unwrapped copy in its own storage.
3. **Steam API calls**: Run the game under Wine with logging, capture which `steam_api64.dll` functions Bannerlord calls. Compare with Sekiro's `methods.txt`.
4. **Hot functions**: Run the rebuild tool's profiler on BannerLord.exe to generate:
   - `tools/aot/lists/keyed/hot_n100.keyed.txt`
   - `tools/aot/lists/keyed/inline_pairs_v1.keyed.tsv`
   - `tools/aot/lists/keyed/sek_guards_v2.keyed.tsv` → rename to `ban_guards_v2.keyed.tsv`
   - `tools/aot/lists/keyed/prof_n.keyed.bin`
   - `tools/aot/lists/keyed/order_regdisp3_temporal.keyed.txt`
5. **File libraries**: Check if Bannerlord needs `sek_rd`/`sek_drop` equivalents (file reading). Likely yes, but with different paths.

## 3. Phase 3 — Steam stub (tools/steamstub/)

- [ ] Copy `steam_stub.c` from Sekiro reference and adapt:
  - Rename `sek_` → `ban_`
  - Update `methods.txt` with Bannerlord's Steam calls
  - Update `patterns.txt` with Bannerlord's code patterns
- [ ] Implement Bannerlord-specific fixes (like Sekiro's `sek_fix_*.c`):
  - `ban_fix_read.c`: file reading fixes
  - `ban_fix_shadow.c`: shadow map fixes (Bannerlord has large shadow maps)
  - `ban_fix_swap.c`: swap chain fixes
  - `ban_fix_drop.c`: drop item fixes
- [ ] Test offline: game must start without Steam, answer with fixed values.

## 4. Phase 4 — App patches (patches/ludashi/)

Copy from Sekiro reference and adapt:
- [ ] `0001-drop-rust-steam-client.patch` → `0001-drop-rust-steam-client.patch` (same)
- [ ] `0002-package-com.sekirorecomp.android.patch` → `0002-package-com.bannerlordrecomp.android.patch`
- [ ] `0005-sek-launcher-game-files.patch` → `0005-ban-launcher-game-files.patch` (exe name, paths)
- [ ] `0006-sek-menu-hooks.patch` → `0006-ban-menu-hooks.patch`
- [ ] `0007-sek-aot-state.patch` → `0007-ban-aot-state.patch`
- [ ] `0008-sek-aot-phone-build.patch` → `0008-ban-aot-phone-build.patch`
- [ ] `0009-sek-controls-hooks.patch` → `0009-ban-controls-hooks.patch`
- [ ] `0012-sek-runtime-downloads.patch` → `0012-ban-runtime-downloads.patch`
- [ ] `0030-sek-second-screen-hooks.patch` → **skip or adapt** (Bannerlord has no second-screen HUD like Sekiro; may not need)
- [ ] `0050-sek-pipeline-list.patch` → `0050-ban-pipeline-list.patch` (shader pipeline list for Bannerlord)
- [ ] Menu/Controls sources: `patches/ludashi/menu/java`, `controls/java` — rename package `com.sekirorecomp.*` → `com.bannerlordrecomp.*`

## 5. Phase 5 — DXVK patches (patches/dxvk/)

- [ ] Start with Sekiro's 17 patches, test which are still needed for Bannerlord.
- [ ] Likely needed: `0004-d3d11-scene-upscale.patch`, `0005-d3d11-temporal-upscaler-gsr2.patch`, `0007-dxvk-limiter-sleep.patch`, `0040-dxvk-pipeline-list.patch`
- [ ] Bannerlord-specific: large shadow maps (`0054-d3d11-small-shadow-maps-when-off.patch` may need tuning), fog/shadow volumes (`0045-dxvk-fog-shadow-volume.patch`)

## 6. Phase 6 — Performance presets

Bannerlord is heavier than Sekiro:
- **Low** (Adreno 640): 360p → 720p, 20 fps, shadows off, low textures
- **Medium** (Adreno 740): 540p → 720p, 30 fps, shadows low
- **High** (Adreno 830): 720p → screen, 30 fps, shadows medium
- Pipeline lists: `tools/android/pipelist/pipes.skp`, `pipes_low.skp` — regenerate for Bannerlord shaders.

## 7. Phase 7 — Testing

- [ ] Boot test: game reaches main menu on AYN Thor / Galaxy S25.
- [ ] Town test: walk through a town (e.g., Danustica), check fps.
- [ ] Battle test: 100-troop battle, check fps and stability.
- [ ] Save/load test: create save, reload, check PC save compatibility.
- [ ] Long session: 30 min play, check memory leaks and thermal throttling.

## 8. Phase 8 — Release

- [ ] Version 0.1.0: first playable build.
- [ ] Documentation: update README with measured fps, PHONES.md with tested devices.
- [ ] Release page with APK + SHA-256.

## Risks

| Risk | Mitigation |
| --- | --- |
| Bannerlord is too heavy for phones (65 GB, large battles) | Start with Low preset, 20 fps target; may need 12 GB RAM |
| Hot-function list is large (Bannerlord exe is huge) | Rebuild may take longer; start with top 100 functions |
| Steam stub needs many fixes | Iterate: run, crash, fix, repeat (like Sekiro did) |
| Build needs Windows + WSL + 60 GB | Document clearly; this sandbox cannot build the APK |
| PC saves don't load | Document; provide save backup instructions |

## What this sandbox cannot do

- Build the APK (needs Windows + WSL + JDK 17 + Android SDK + LLVM, ~60 GB).
- Run BannerLord.exe (needs the game files, which are not here).
- Generate hot-function lists (needs the exe and the rebuild tool).

What it **can** do (and this commit does):
- Scaffold the project, adapt scripts, write docs, and prepare the structure so the next step (on a Windows PC) is clear.
