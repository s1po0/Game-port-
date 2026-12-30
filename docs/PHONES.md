# Which phones — Bannerlord Recomp

## Targets (not yet tested on any device)

| Device | Chip | Preset | Speed (target) |
| --- | --- | --- | --- |
| AYN Thor | Snapdragon 8 Gen 2 (Adreno 740) | Medium: 540p → 720p, 30 fps | 30 fps in towns and battles (to be measured) |
| Galaxy S25 | Snapdragon 8 Elite (Adreno 830) | High: 720p → screen, 30 fps | to be measured |
| Galaxy S10 | Snapdragon 855 (Adreno 640) | Low: 360p → 720p, 20 fps | to be measured |

## Requirements

- **Snapdragon** chip (Adreno GPU). The app has never run on Mali, PowerVR or Xclipse and may not start there.
- **8 GB RAM** minimum, **12 GB recommended**.
- **Android 11+**.
- **~75 GB free storage**.

## Presets

The app picks a preset for other Adreno chips too, but those are untested.

- **Low**: 360p upscaled to 720p, 20 fps limit, shadows off, low textures. For Adreno 640 and older.
- **Medium**: 540p upscaled to 720p, 30 fps limit, shadows low. For Adreno 740 and similar.
- **High**: 720p upscaled to screen resolution, 30 fps limit, shadows medium. For Adreno 830 and newer.

30 fps looks slightly uneven on a 60 Hz screen. You can set the limit to 20 in the Menu.

## Bannerlord notes

Bannerlord is heavier than Sekiro:
- Open-world towns with hundreds of NPCs.
- Battles with up to 500 troops.
- Large shadow maps and fog.

Expect lower fps than Sekiro on the same device. Start with Medium on Adreno 740+, Low on older chips.
