# Third-party notices

This project changes and combines the work of others. Their licences apply to their code, also to the parts of our patches that are taken from it. Our own code is under the GNU GPL 3.0 ([LICENSE](LICENSE)). Our changes are the patch files in `patches/`; their file names say what each one is for. The programs in the app are changed versions, not official ones of their projects.

## What the app is built from

| Project | Used for | Licence | Changed by us |
|---|---|---|---|
| [Winlator-Ludashi](https://github.com/StevenMXZ/Winlator-Ludashi) by StevenMXZ, a fork of [Winlator Bionic](https://github.com/Pipetto-crypto/winlator) by Pipetto-crypto, from [Winlator](https://github.com/brunodev85/winlator) by brunodev85 | the app itself | GPL-3.0; its own notices are in its `THIRD_PARTY_NOTICES.txt` | yes, `patches/ludashi` |
| [Bloodborne Android Rebuild Tool](https://github.com/ducvd89/Bloodborne-android-rebuild-tool) 1.3.0 by ducvd89 | the program that rebuilds the game's code on the phone | GPL-3.0-or-later **with additional terms** (keep the author's notices, mark changed versions, no use of its name for another product) | yes, `patches/rebuild-tool`. **This is a changed version, not the original, and not supported by its author** |
| [FEX](https://github.com/FEX-Emu/FEX) 2609.1, Copyright (c) 2019 Ryan Houdek and the FEX authors | runs x86-64 code on arm64; also the front end of the Rebuild Tool | MIT | yes, `patches/fex` |
| [LLVM and LLD](https://llvm.org) 23.1.3 | inside the Rebuild Tool | Apache-2.0 with LLVM exceptions | yes, `patches/llvm` |
| [DXVK](https://github.com/doitsujin/dxvk) 2.7.1 by Philip Rebohle, Joshua Ashton and others | Direct3D on Vulkan | zlib | yes, `patches/dxvk` |
| [Snapdragon Game Super Resolution](https://github.com/SnapdragonStudios/snapdragon-gsr) 1 and 2, Copyright (c) 2023-2024 Qualcomm Innovation Center, Inc. | the upscalers inside our DXVK | BSD-3-Clause; the text is in `patches/dxvk/0005-*.patch` | yes, adapted |
| [SekiroFix](https://codeberg.org/Lyall/SekiroFix) by Lyall | the method for effects that fill wide screens | MIT | yes, rewritten for our stand-in |
| [Mesa](https://mesa3d.org) Turnip 27.0.0 and Turnip Gen8 V39 (builds by [StevenMXZ](https://github.com/StevenMXZ/Freedreno)) | the Vulkan driver for Adreno | MIT | no |
| [Lost Odyssey Recomp](https://github.com/freefrank/LostOdysseyRecomp) by freefrank | the touch controls (`ControlsLayout.java`, `TouchController.java`) and, further back, the frame of the Menu's window (`MenuDialog.java`) | GPL-3.0 | yes, adapted and changed in December 2026, and in our earlier ports before |
| [Bloodborne-Android](https://github.com/ducvd89/Bloodborne-Android) by ducvd89 (another project than the Rebuild Tool above) | saving small files safely (`SafeWrite.java`) and reading the rebuild's progress (in `0008-sek-aot-phone-build.patch`) | GPL-2.0-or-later (used here under version 3) | yes, small changes in December 2026 |
| [libadrenotools](https://github.com/bylaws/libadrenotools) and [liblinkernsbypass](https://github.com/bylaws/liblinkernsbypass) by Billy Laws, in the versions of [Pipetto-crypto](https://github.com/Pipetto-crypto) | load that driver | BSD-2-Clause | no |

Parts of the Menu, the touch controls and the app's services reached this app through our own earlier ports, [Lightning Returns](https://github.com/Lazaer-YZY/ff13-lr-recomp), [Dark Souls II](https://github.com/Lazaer-YZY/ds2-sotfs-recomp) and another one, all under the GPL-3.0. Comments in the sources call them "the LR port", "the DS2 port" and "another port".

The stand-in for `steam_api64.dll` (`tools/steamstub`) is our own code. The order of the functions in `methods.txt` comes from the public method lists of Proton's lsteamclient (Valve, BSD-3-Clause).

## Also in the APK

| Part | Licence |
|---|---|
| Berkeley SoftFloat 3e, zstd, xxHash | BSD |
| zlib, innoextract, D8VK, D7VK, vkBasalt, DXVK's shader compiler in `liblsfg_dxbc` | zlib |
| Box64, WowBox64, cnc-ddraw, fmt, mimalloc, Dear ImGui | MIT |
| [vkd3d-proton](https://github.com/HansKristian-Work/vkd3d-proton) 2.8 and 2.14.1 (source: its tags `v2.8` and `v2.14.1`), PulseAudio, libsndfile, ALSA library, GNU libiconv, libltdl | LGPL-2.1 or later |
| 7-Zip 24.08 | LGPL-2.1 with the unRAR restriction |
| PatchELF | GPL-3.0 |
| Boost | BSL-1.0 |
| XZ liblzma, bzip2 | public domain, BSD style |
| OpenXR loader, Vulkan validation layer, AndroidX, Kotlin, OkHttp, Conscrypt, junixsocket | Apache-2.0 |
| Bouncy Castle | MIT style |

## What the app downloads at the first start

It fetches these once and refuses any file with another checksum. They lie on GitHub pages of the Winlator-Ludashi project (StevenMXZ, stevenmx2), which is not always the project that made them. We do not give them out ourselves:

| File | From | Licence |
|---|---|---|
| Linux system files (imagefs v2) | stevenmx2/winlator-imagefs-v2 | many free packages (GPL, LGPL, MIT and others) |
| [Wine](https://www.winehq.org), Proton 11.0-7 for ARM64EC | the same place, release `pnew2` | LGPL-2.1 or later (Wine); BSD-3-Clause (Valve's parts) |
| Windows folder template | StevenMXZ/Winlator-Ludashi | GPL-3.0, LGPL |
| Direct3D runtime DLLs | StevenMXZ/Winlator-Ludashi | Microsoft's files, under Microsoft's own terms |
| Mesa Freedreno and Zink for OpenGL | StevenMXZ/Freedreno, StevenMXZ/Winlator-Ludashi | MIT |

Exact versions, addresses and checksums: [PINS.txt](PINS.txt).

## Source code

The source of everything under the GPL and LGPL in a release is what this repository names: the upstream project at the commit or version in [PINS.txt](PINS.txt), plus our patches here. The sources of the Rebuild Tool, Winlator-Ludashi, adrenotools and linkernsbypass are also attached to the release as archives, in case an upstream page goes away. If you miss something, please open an issue.

## Names

*Sekiro: Shadows Die Twice* and FromSoftware are names of FromSoftware, Inc.; Activision publishes the game outside Japan. Steam and Proton are names of Valve Corporation. Snapdragon and Adreno are names of Qualcomm. They are used here only to say what the app is for. None of these companies has anything to do with this project.
