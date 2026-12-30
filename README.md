# Bannerlord Recomp for Android

Unofficial port of **Mount & Blade II: Bannerlord** (PC / Steam version) to Snapdragon phones and handhelds, following the architecture of [sekiro-recomp](https://github.com/Lazaer-YZY/sekiro-recomp). You bring your own copy of the game. There are no game files here or in the app.

> **Status: project scaffold, not playable yet.** The fps numbers and the known issues below are unverified targets and examples, not measurements. This repository is the starting point — app structure, build scripts, and documentation configured for Bannerlord. The game-specific parts (hot-function lists, Steam stub fixes, performance presets) still need to be generated and tuned on a real device. See [docs/PLAN.md](docs/PLAN.md) for the full roadmap.

**[Install](INSTALL.md)** | [Build it yourself](docs/BUILDING.md) | [Plan & roadmap](docs/PLAN.md) | [Known issues](docs/KNOWN_ISSUES.md)

## What you need

- Your own Steam copy of **Mount & Blade II: Bannerlord** (current version). Steam itself does not run in the app: you play offline, without achievements.
- A phone or handheld with a **Snapdragon** chip, **8 GB+ RAM** (12 GB recommended) and **Android 11+**
- About **75 GB** of free storage: ~65 GB for the game, ~5 GB for the app, ~5 GB for rebuilt code and shaders

## Install (summary)

1. Copy the whole game folder from your PC to `Games/Bannerlord` on the phone.
2. Install the APK from the release page (not published yet).
3. Open the app and allow access to all files, so that it can read the game folder.
4. Leave the phone on the charger. The app downloads ~380 MB once, then rebuilds the game's code for your phone. The first part takes 10–30 minutes; the rest runs in the background while charging (1–2.5 hours in total).

Full details: [INSTALL.md](INSTALL.md).

## How it runs (target)

| Device | Preset | Speed (target) |
| --- | --- | --- |
| AYN Thor (Adreno 740) | Medium: 540p upscaled to 720p, 30 fps limit | 30 fps in towns and battles (to be measured) |
| Galaxy S25 (Adreno 830) | High: 720p upscaled to screen, 30 fps limit | to be measured |
| Galaxy S10 (Adreno 640) | Low: 360p upscaled to 720p, 20 fps limit | to be measured |

Bannerlord is heavier than Sekiro (open-world towns, hundreds of troops). Expect lower fps and higher memory use. These numbers are **targets**, not measurements.

## Controls and Menu

Use a controller, or the touch buttons, which you can move and resize. The Back key or Select + Start opens the Menu, with presets, resolution, frame limit, quality and controls.

## Known issues (expected)

- An area can stutter on your first visit, while its shaders are prepared.
- Android may close the game when memory runs out, mostly while loading. Close other apps before you play.
- Saves from the PC may not load (format differs).
- Bannerlord is large: loading a town or a 500-troop battle may take longer than on PC.

See [docs/KNOWN_ISSUES.md](docs/KNOWN_ISSUES.md).

## Credits

The app is based on [Winlator-Ludashi](https://github.com/StevenMXZ/Winlator-Ludashi) by StevenMXZ. The game's code is rebuilt by a changed version of the [Bloodborne Android Rebuild Tool](https://github.com/ducvd89/Bloodborne-android-rebuild-tool) by ducvd89. Touch controls come from [Lost Odyssey Recomp](https://github.com/freefrank/LostOdysseyRecomp) by freefrank. Wine, changed versions of [FEX](https://github.com/FEX-Emu/FEX) and [DXVK](https://github.com/doitsujin/dxvk), and Mesa's Turnip driver run the game. All others are in [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md).

None of them made this app or supports it, so please report problems here.

## Source and licence

Our code and patches are in this repository, under the [GNU GPL 3.0](LICENSE). The other parts keep their own licences. [docs/BUILDING.md](docs/BUILDING.md) explains how the parts fit together and how to build the app.

*Mount & Blade II: Bannerlord* belongs to TaleWorlds Entertainment. This project is not affiliated with them or with Valve.

## Reference

The Sekiro implementation this project is modeled on is kept in `reference/sekiro-recomp/` (not part of the build; for comparison only).
