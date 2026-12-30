# Install — Bannerlord Recomp for Android

## 1. What you need

- **Your own copy** of Mount & Blade II: Bannerlord on Steam (PC). The app does not include game files and does not contact Steam.
- **A Snapdragon phone/handheld**, 8 GB RAM minimum (12 GB recommended), Android 11+.
- **~75 GB free storage**: ~65 GB game + ~5 GB app + ~5 GB rebuilt code/shaders.
- The game folder copied from PC: `Games/Bannerlord` on the phone.

## 2. Copy the game

1. On your PC, find the Steam folder: `SteamLibrary/steamapps/common/Mount & Blade II Bannerlord`.
2. Copy the **whole folder** to your phone at:
   ```
   Internal storage/Games/Bannerlord/
   ```
   (or `Android/data/com.bannerlordrecomp.android/files/Games/Bannerlord` if the app asks for that path).
3. Make sure `BannerLord.exe` (or `BannerLord.exe` in `bin/Win64_Shipping_Client/`) is present.

## 3. Install the APK

1. Download the APK from the [release page](https://github.com/s1po0/Game-port-/releases/latest).
2. Verify the SHA-256 checksum shown on the release page.
3. Install it. Allow "Install unknown apps" for your browser/file manager if asked.

## 4. First start

1. Open **Bannerlord Recomp**.
2. Allow **"All files access"** (MANAGE_EXTERNAL_STORAGE) so the app can read `Games/Bannerlord`.
3. Leave the phone **on the charger** with the screen on.
4. The app downloads ~380 MB once (Wine/Proton, drivers, tools), then rebuilds the game's code for your phone:
   - First part: **10–30 minutes** (game starts after this).
   - Rest: **1–2.5 hours** in the background while charging and not playing.

## 5. Play

- Use a controller (recommended) or touch buttons (move/resize in Menu).
- **Back key** or **Select + Start** opens the Menu: presets, resolution, frame limit, quality, controls.
- Start with the **Medium** preset on Adreno 740+, **Low** on older chips.

## 6. Saves

- Saves are stored inside the app's container. **Back them up** before updating the app:
  - Menu → Advanced → Save report (creates a report + save backup).
  - Or copy the container's `Documents/Mount and Blade II Bannerlord` folder.
- PC saves **may not load** (different format). Start a new campaign if they fail.

## 7. If something fails

- **App won't start / black screen**: check [docs/KNOWN_ISSUES.md](docs/KNOWN_ISSUES.md), try Low preset, close other apps, free RAM.
- **"Game files not found"**: check the path `Games/Bannerlord` and that `BannerLord.exe` is inside.
- **Crash on load**: often out-of-memory. Close other apps, use Low preset, reduce resolution.
- **Still stuck**: Menu → Advanced → Save report, then [open an issue](https://github.com/s1po0/Game-port-/issues/new) and attach the report. **Never attach game files.**

## 8. Updating

1. Back up your save (step 6).
2. Uninstall the old APK (Android won't install over a different signature).
3. Install the new APK.
4. Re-copy the game folder if the app asks (it may need to re-detect `BannerLord.exe`).

## 9. Uninstall

Uninstall the app, then delete `Games/Bannerlord` from storage if you no longer need it.
