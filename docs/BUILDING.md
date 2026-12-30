# Building it yourself — Bannerlord Recomp

You do not need this to play. It is here because the licences of the parts ask for it, and because you may want to change something.

**Be warned:** these are the scripts the app is really built with, on one Windows PC with WSL. They have not been tried on another machine yet. Expect to change paths. Please tell us in an issue where you got stuck.

## How the parts fit together

| Part | What it is |
| --- | --- |
| The app | [Winlator-Ludashi](https://github.com/StevenMXZ/Winlator-Ludashi) with our patches (`patches/ludashi`): launcher, first start, Menu, touch controls |
| Windows functions | Wine (Proton 11, ARM64EC) |
| The game's code | [FEX](https://github.com/FEX-Emu/FEX) runs x86-64 code on arm64. Our patch (`patches/fex`) lets it call functions that were rebuilt ahead of time. A function that does not match your exe byte for byte runs in FEX as usual |
| The rebuilding | the [Bloodborne Android Rebuild Tool](https://github.com/ducvd89/Bloodborne-android-rebuild-tool) by ducvd89, changed by us for Windows programs and for running on the phone (`patches/rebuild-tool`) |
| Graphics | [DXVK](https://github.com/doitsujin/dxvk) with our patches (`patches/dxvk`), on Mesa's Turnip driver |
| Steam's part | our own offline stand-in for `steam_api64.dll` (`tools/steamstub`) |

**Steam.** The Steam version of `BannerLord.exe` may have a wrapper around it that needs the Steam client, and there is none on Android. The app makes a copy without the wrapper in its own storage and leaves your file as it is. The game also asks Steam questions through `steam_api64.dll`. The app uses the stand-in for that file: it runs offline and answers with fixed values. It also carries our fixes for the game on phones. It does not contact Steam and does not know your account.

## What you need

- Windows with Git Bash, and WSL with Ubuntu 24.04. Set `WSL_USER` to your user name in WSL.
- In `C:\dev`: JDK 17 (`jdk17`), the Android SDK (`android-sdk`, with NDK 29.0.14206865), LLVM (`llvm`, for clang-cl), and the Windows SDK headers from [xwin](https://github.com/Jake-Shadle/xwin) (`xwin`).
- In WSL: `meson`, `ninja-build`, `cmake`, `rsync`, `nasm`, `python3`, `zstd`, `git`; the scripts call the distribution by the name `Ubuntu-24.04`.
- On Windows: Python 3 and the GitHub command line (`gh`), which fetches one tool. About 60 GB of free space; LLVM is most of it.
- Every version and checksum is in [PINS.txt](../PINS.txt).

## The parts, in the order they are needed

All scripts are started from the top folder of this repository.

Comments in the sources sometimes name notes, tests and tools of ours that are not in this repository; we know of nothing you need for a build that is missing. Where a comment speaks of a "released library", it means the library that the released app builds on a phone. We do not publish such a library: it is made from the game.

| Part | Source | How |
| --- | --- | --- |
| **Rebuild Tool** | commit `6ebb33b` of ducvd89's repository, then by hand `patches/rebuild-tool/base` 0001 to 0010 (`patch -p1`). The 15 patches in `patches/rebuild-tool`, 0001 to 0026 with gaps, are applied by `ban_build_recomp.sh` itself, in the copy it makes at `BAN_TREE`; LLVM 23.1.3 with `patches/llvm` | the scripts expect the tool in `~/rebuild-work/rebuild-tool`, with the base patches applied, `fetch-deps.sh`, `fetch-fex.sh` and `fetch-ndk.sh` run, and FEX once more where our scripts look for it: `./fetch-fex.sh "" out/fex-src`. Then in WSL: `bash tools/wsl/ban_build_llvm_cc.sh`, `BAN_TREE=$HOME/banw/rebuild-tool-abi bash tools/wsl/ban_build_recomp.sh`, `bash tools/wsl/ban_build_recomp_android.sh both`, `bash tools/wsl/ban_pack_recomp_android.sh pack` |
| **FEX DLL** | FEX commit `9fbdc00bd6401aff3b32d79e78ff98b8a13e4dcf` as the Rebuild Tool prepares it, + `patches/fex` | `wsl bash tools/wsl/ban_build_fex_ec.sh`; it uses the FEX of the row above, and it also fetches the compiler (llvm-mingw) that DXVK needs |
| **DXVK** for ARM64EC | tag `v2.7.1` + the 17 patches in `patches/dxvk`, in number order | `wsl bash tools/wsl/ban_build_dxvk_ec.sh` |
| **Steam stand-in** | `tools/steamstub` | `EXIT_WAIT=1 bash tools/steamstub/build.sh` |
| **File libraries** | `tools/steamstub/ban_rd` | `bash tools/steamstub/ban_rd/build_ec.sh` and `build_drop_ec.sh` |
| **The app** | Winlator-Ludashi commit `3c19563` + `patches/ludashi` | `bash tools/android/ban_app_build.sh`. See below for the pieces it takes |

The app script takes only the exact DXVK of our release unless it is told otherwise. With your own pieces, start it like this:

```bash
BAN_DXVK_BUILD=ec-2.7.1 BAN_DXVK_NOT_RELEASE=1 BAN_FEX_DLL=<your libarm64ecfex.dll> BAN_STUB_DLL=out/steamstub/steam_api64.dll \
  BAN_RD_DLL=out/steamstub_ec/ban_rd_ec.dll BAN_DROP_DLL=out/steamstub_ec/ban_drop_ec.dll \
  BAN_PIPE_LIST_LOW=tools/android/pipelist/pipes_low.skp BAN_DEFAULTS="ntspin=1 pipes_low=adreno6 mt_uiwait=1" \
  BAN_LICENCE_TEXTS=app_licences bash tools/android/ban_app_build.sh
```

`BAN_PIPE_LIST_LOW` and `BAN_DEFAULTS` hold our release's settings: the shader list for the Low preset on Adreno 6xx, and two switches for how threads wait. Without them you get an app that works the same but lacks these three. `BAN_LICENCE_TEXTS` names the folder with the texts of the page "About and licences"; the build stops without it.

`ban_build_fex_ec.sh` leaves the FEX DLL in `~/banw/fex/install/usr/lib/wine/aarch64-windows/`; copy it to the Windows side. The file libraries lie in `out/steamstub_ec`. The app script takes the recompiler from `out/recomp-android`, where `ban_pack_recomp_android.sh` puts it. Without that folder the build does not stop, but the app then runs the game without rebuilt code, slower.

The driver for Adreno 8xx (`Turnip_Gen8_V39_Patched.zip`, release v39 of [StevenMXZ's drivers](https://github.com/StevenMXZ/Freedreno/releases)) goes into `downloads/turnip-gen8`.

An APK you build is signed with your own key. Android does not install it over ours: remove ours first, and save your game before that (INSTALL, section 6).

## How the source here relates to a release

- The tag of a release marks the patches and sources it was built from. For the publication private paths and file dates were taken out and comments were shortened; no line of code is different.
- The Steam stand-in and the two file libraries built from this folder are the release's files, except for the build time that the linker writes into them.
- `patches/rebuild-tool` and `tools/aot` may hold lists that begin with keys such as `Ke54e7ee72fcfffbe+0`. They say which functions of the game are used most: a checksum of a function, positions and counts. There is no code of the game in them.

## Bannerlord-specific notes

- **Exe**: `BannerLord.exe` (Steam version). Record the version and SHA-256 in PINS.txt when you start.
- **Game folder**: `Games/Bannerlord` on the phone.
- **Hot functions**: must be generated from BannerLord.exe (see docs/PLAN.md, Phase 2). The lists in `tools/aot/lists/keyed/` are placeholders until then.
- **Steam stub**: Bannerlord's Steam calls differ from Sekiro's. Start from `tools/steamstub/` and adapt `methods.txt` / `patterns.txt` after logging the game's calls.
