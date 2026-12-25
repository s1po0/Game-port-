# Modly Android

**پۆرتی Androidـی Modly** — وێنە بکە بە 3D مۆدێل، وەک ئەپی دێسکتۆپی [Modly](https://github.com/lightningpixel/modly)ی Lightning Pixel.

> کوردی (بە کورتکراوە): ئەمە پۆرتێکی تەواوی ئەپەکەیە بۆ Android (Kotlin + OpenGL).
> مۆدێلە دەستکردەکانی AI (Hunyuan3D، TripoSG، Trellis…) لەسەر GPUی PC ـی خۆت بەڕێوە دەچن —
> مۆبایل CUDA نییە بۆ ئەو وێنە گەورانە — بۆیە APKـەکە ئەپەکە بە تەواوی کۆنترۆڵ و بینەر و
> دەستکارییە، و لەڕێی Wi‑Fi قسە لەگەڵ باکێندی Modly لەسەر PC دەکات. بێ PCـش ئەم کارانە
> لەسەر خۆی مۆبایلەکە دەکەن: بینین و دەستکاریی GLB/OBJ/STL/PLY، Image Studio، و
> دروستکردنی reliefـی سێ‑ڕەهەندی لە وێنە (ئۆفلاین، بەڵام AI نییە).
> دانانی APK و بەستنی PC لە خوارەوەیە. 👇

## دابەزاندنی APK

1. لەم ڕیپۆیە، لە **Actions** (یان Release) فایلی `Modly-Android-debug.apk` دابەزێنە.
2. لەسەر مۆبایلەکە بکەریەوە و (ئەگەر پرسیاری کرد) ڕێگە بدە "install from unknown sources" بۆ ئەم ئەپە.
3. ئەپەکە بکەرەوە — بەبێ هیچ ڕێکخستنێک بینەری 3D و ئامرازە ئۆفلاینەکان کاردەکەن.

> APKـەکە بە debug key واژۆ کراوە (بۆ ئاسانکاریی دانان لەسەر مۆبایلی خۆتە). بۆ بڵاوکردنەوە
> لەسەر Play Store پێویستە بە keyـی خۆتەوە واژۆی بکەیتەوە — بڕوانە بەشی "Build from source".

## بەستنی PCـەکەت (بۆ AI Generation)

مۆدێلە AIـەکان لەسەر GPUی PCـەکەتن:

```bash
git clone https://github.com/lightningpixel/modly.git
cd modly/api
python -m venv .venv
# Windows:  .venv\Scripts\activate     |  Linux/macOS:  source .venv/bin/activate
pip install -r requirements.txt
uvicorn main:app --host 0.0.0.0 --port 8765
```

(ئەپی دێسکتۆپ خۆی باکێندەکە لە `127.0.0.1` دەبەستێت، بۆیە پێویستە بە دەستی لەسەر LAN
بەڕێوەی ببەیت ئەگەر لە مۆبایلەوە دەتەوێت پەیوەندی بکەیت. هەمان کارە، تەنها `--host 0.0.0.0` زیاد دەکەیت.)

دواتر لە ئەپەکەدا: **Settings → Backend base URL** → `http://<ناونیشانی-PCـەکەت-لەسەر-WiFi>:8765`
(وەک `http://192.168.1.20:8765`)، پاشان **Test connection**. مۆبایل و PC پێویستە لەسەر یەک Wi‑Fi بن.
ووردەکاری زیاتر: [`docs/ANDROID_BACKEND.md`](docs/ANDROID_BACKEND.md) و [`scripts/`](scripts/).

---

## What this is

An Android port of [Modly](https://github.com/lightningpixel/modly) (MIT, by Lightning Pixel):
the desktop Electron app that turns a photo into a 3D mesh with local AI models
(Hunyuan3D 2 Mini/Turbo/Fast, TripoSG, Trellis2 GGUF, SF3D, …) running on your own GPU.

### Why the AI runs on your PC, not in the APK

The upstream AI stack is a Python/FastAPI backend + PyTorch/CUDA (or ROCm) extensions with
multi-gigabyte weights. Android phones have no CUDA, no desktop PyTorch runtime, and not the
RAM/storage headroom for those weights — so a literal "all-in-one APK" cannot run Hunyuan3D.
This port therefore keeps the **exact same backend contract** the desktop uses and makes the
phone the full controller:

`photo → POST /generate/from-image → poll /generate/status → download .glb → view/edit/export`

Everything that *can* run on-device does: the 3D viewer, image editing, mesh smooth/decimate,
format conversion, library, and an offline heightmap-relief generator.

## Desktop → Android feature map

| Desktop (Electron) | Android here |
|---|---|
| Home (recents, quick actions) | ✅ Home — backend status, quick actions, recents, recent backend runs |
| Generate (image → model picker, dynamic params, remesh, texture, seed…) | ✅ Generate — same multipart API, dynamic `/model/params`, remesh/texture/collection/prompt, job progress + cancel |
| 3D viewer (solid/wireframe/normals/matcap/UV) | ✅ OpenGL viewer — Solid/Clay/Normals/Wireframe, orbit/pinch/pan, grid, auto-rotate (GLB base-colour textures rendered when present) |
| Mesh edit: smooth, decimate, sculpt | ✅ Smooth + Decimate on-device · sculpt stays desktop-only |
| Export GLB/OBJ/STL/PLY, OrcaSlicer link | ✅ Export GLB/OBJ/STL/PLY via system save dialog (STL = 3D-print path) |
| Image Studio | ✅ Crop (1:1, 4:5, 16:9), rotate/flip, brightness/contrast, grayscale/invert, BG→white/transparent, undo — threshold BG, not AI matting |
| Library / asset library | ✅ Library — on-device meshes (generated, imported, reliefs), thumbnails, share/delete |
| Models / Extensions (install from GitHub, download weights) | ◐ Lists the PC backend's real models (`/model/all`) + Load/switch; installs/downloads happen in desktop Modly on the PC (weights are PC-side) |
| Workflows (node editor) | ◐ Node editor stays on the PC; the phone shows recent backend runs on Home |
| Queue | ✅ Job progress/cancel in Generate (one GPU job at a time on the PC) |
| Print (bed setup) | ✅ via STL export from the viewer |
| Settings | ✅ Backend URL + test, collection, viewer auto-rotate, storage, about |
| First-run setup / agent (Ollama) / updater | ❌ Desktop-only (setup wizard, local LLM agent, Electron updater) |

## ئەگەر ئەپەکە وەستا (crash)

وەشانی 0.1.1 هەڵەگرێکی crashـی هەیە: ئەگەر ئەپەکە بوەستێت، پەڕەیەکی "Modly stopped working" دەردەکەوێت
بە هۆکاری هەڵەکە و دوگمەی Copy/Share بۆ ناردنی تەواوی logـەکە بۆم. هەروەها
**Settings → Last crash log** هەڵە کۆتاییەکە هەڵدەگرێت. تکایە logـەکە بنێرە بۆ ئەوەی هەڵەکە بە ڕاستی بدۆزرێتەوە و چاک بکرێت.

### هەموو شتێک خۆڕاییە — Engineـی Cloud بەپێشوازی (v0.1.16)

لەم ئەپەدا **هیچ APIـی بەپارە نییە** — هەموو مۆدێڵەکان خۆڕایین:
- **Cloud (بەپێشوازی/default):** TRELLIS.2 (Microsoft — بەهێزترین، وردترین + ڕەنگ، تۆکنی خۆڕایی پێویستە)؛ **TripoSG** (وردترین شێوە + texture، تۆکنی خۆڕایی پێویستە)؛ بەبێ تۆکن خۆکار **SF3D** (ڕەنگدار، وردی کەمتر)؛ Hunyuan3D 2.1 بێ تۆکن (وردترین شێوە، بێ ڕەنگ) — لەسەر GPUـی خۆڕایی Hugging Face.
- **PC backend:** هەمان مۆدێڵەکان لەسەر کۆمپیوتەرەکەی خۆت (خۆڕایی و بێسنوور) ئەگەر PCـت هەبێت.
- **On-device relief:** بێ ئینتەرنێت لەسەر مۆبایلەکە.

**هیچ ڕێکخستنێک پێویست نییە:** وێنەیەک هەڵبژێرە و **Generate** دابگرە — ئەپەکە خۆی هەوڵی بێ-تۆکن (anonymous) دەدات لەسەر GPUـی خۆڕایی Hugging Face.
سنووری بێ-تۆکن بچووکە و هاوبەشە لەگەڵ هەمووان، بۆیە هەندێک جار پەیامی «سنوور تەواوە، دواتر هەوڵبدەرەوە» دەردەکەوێت.
تۆکنی خۆڕایی لە Settings **ئارەزوومەندانەیە** (تەنها بۆ سنووری زیاتر و texture): **Settings → Get a free token** → ئەکاونتێکی خۆڕایی (پارە نییە، کارتی بانکی ناوێت) → تۆکنەکە دابنێ → Save.
بەپێشوازی مۆدێلی Cloud ئێستا **TRELLIS.2**ـە (باشترین کوالێتی بە ڕەنگەوە، تۆکنی خۆڕایی پێویستە)؛ **TripoSG**ـیش هەیە (وردترین شێوە + texture، تۆکنی خۆڕایی پێویستە)؛ بەبێ تۆکن خۆکار **SF3D** بەکار دەهێنێت (بە ڕەنگەوە، بێ تۆکن، خێراترە). لە **v0.1.14** هەڵبژێرەری مۆدێلی Cloud ڕاستەوخۆ لە پەڕەی **Generate** دانراوە (بەشێک بە ناوی "Cloud model — pick here")، هەروەها لە Settings هەیە — هەردووکیان یەک هەڵبژاردە پاشەکەوت دەکەن. لە پەڕەی Generate دەتوانیت ببینیت تۆکنەکەت پاشەکەوت کراوە یان نا (✓ Token saved).
**لە v0.1.14ـدا API/توکن بە تەواوی لە ئەپەکە لابراوە:** هیچ خانەی توکن و هیچ پەیامێکی «توکن/API دابنێ» نییە؛ ئەپەکە هەمیشە بێ هیچ دانانێک کار دەکات. لە **v0.1.15** مۆدێلی **TRELLIS** (community Space لە Hugging Face، خۆڕایی بێ توکن بە دەروازەی 120 چرکە = نزیکەی ١ مۆدێل لە ڕۆژێکدا) بووەتە بەپێشوازی — وردترینە و نزیکترینە لە وێنەکە؛ کاتێک سنوورەکە تەواو دەبێت ئەپەکە خۆکار دەگۆڕێت بۆ SF3D ڕەنگدار. لە **v0.1.16** هەموو مۆدێلەکان جیاوازن (هەر یەکێک سێرڤەری خۆی تاقی دەکاتەوە و پاشان TRELLIS و SF3D) و دوخی **Normal / High** لە پەڕەی Generate زیادکرا. لە **v0.1.17** UI/UXـی Generate لە بنەڕەتدا گۆڕا: دوخی Quality (High) لە سەرەوەیە و بەبێ scroll دیارە، دوگمەی Generate هەمیشە لە خوارەوە دەردەکەوێت، و بەشی **3D Skills** لە پەڕەی Home زیادکرا. لە **v0.1.18** Hunyuanـیش جێگرەوەی خۆکاری هەیە (TRELLIS پاشان SF3D) کاتێک سنووری خۆڕایی تەواو دەبێت، و پەیامی هەڵە چیتر لینکی توکن پیشان نادات بەڵکو دوگمەی دروستکردنەوە بە SF3D ڕەنگدار هەیە. لە **v0.1.19** بژاردەی **Procedural** (img2threejs-style، لە کۆدەوە ئۆفلاین) زیادکرا: لە وێنەکە خۆیەوە مۆدێلێکی سێ ڕەهەندی ڕەنگدار دروست دەکات بە شێوەی ئۆبجێکت + قوڵایی لە ڕووناکی و وێنەکە وەک texture، بێ سنوور و بێ سێرڤەر. لە **v0.1.20** بژاردەی **Blender (MCP)** زیادکرا: Modly خۆی لەسەر هەمان مۆبایل پەیوەندی بە Blender Android (نافەرمی، wisdom131-max) دەکات لە ڕێگەی MCP (`127.0.0.1:9876`)، مۆدێلەکە لەناو Blenderدا smooth و subdiv دەکرێت و جوانتر دەردەچێت، پاشان GLB دەگەڕێتەوە بۆ Modly. پێویستی بە دانانی ئەپی Blender هەیە (251MB، یەک جار).
وەشانی پێشوو (v0.1.3) لە بێ-تۆکنیدا پەنجەرەیەکی دەهێنایە پێشەوە؛ لە v0.1.4 ئەو پەنجەرەیە لابراوە — Generate دابگرە، بەس.

## Offline (no PC needed)

- **3D viewer** for `.glb`, `.gltf`, `.obj`, `.stl`, `.ply` — import from Files, or open the built-in sample torus-knot mesh.
- **Mesh tools**: Laplacian smooth, vertex-clustering decimate to a target face count, export to GLB/OBJ/STL/PLY, share.
- **Image Studio** (above) — save a prepared copy straight into Generate.
- **On-device relief**: photo brightness → a solid 100 mm plate (GLB for viewing, STL for printing). This is a heightmap conversion, **not** AI reconstruction — the app says so in the UI.

## Limitations (honest list)

- GLB base-colour **textures are rendered** when the file carries them (TEXCOORD_0 + embedded image): textured cloud/PC models show their texture in the viewer, in Solid mode. Untextured files show vertex/base colours as before; Clay/Normals/Wireframe modes ignore textures by design.
- Node transforms in complex multi-node GLBs are applied; exotic skinning/animation is ignored (static meshes only).
- AI generation, model downloads, extension installs, the workflow node editor, sculpting and the Ollama agent require the PC app.
- The distributed APK is debug-signed for personal sideloading. See below to sign your own release.

## Build from source

CI (`.github/workflows/build-apk.yml`) builds the APK on every push touching `android/`:
JDK 17 + Android SDK 34 + Gradle 8.9 → unit tests → `assembleDebug` → downloadable artifact
(`Modly-Android-debug.apk`). Download it from the run's **Artifacts** section, or trigger it
manually via Actions → *Build Android APK* → Run workflow.

Locally:

```bash
# Requires JDK 17 and the Android SDK (platform 34, build-tools 34.0.0).
cd android
gradle wrapper --gradle-version 8.9   # once, if the wrapper is missing
./gradlew testDebugUnitTest           # mesh IO / generator tests (pure JVM)
./gradlew assembleDebug               # → app/build/outputs/apk/debug/app-debug.apk
```

To ship a Play-store style build, create a release keystore, add a signing config in
`android/app/build.gradle.kts`, and run `./gradlew assembleRelease`.

## Project structure

```
android/                     Kotlin Android app (com.s1po0.modly)
  app/src/main/java/com/s1po0/modly/
    MainActivity.kt          bottom-nav shell (Home/Generate/Library/Models/Settings + Studio)
    ui/                      Home, Generate, ImageStudio, Library, Models, Settings fragments
    net/ModlyApi.kt          FastAPI client — same contract as the desktop app
    mesh/                    MeshData, MeshIO (GLB/glTF/OBJ/STL/PLY, smooth, decimate), MiniJson,
                             MeshGenerators (sample torus knot, heightmap relief) — pure Kotlin, JVM-tested
    viewer/                  OpenGL ES viewer/editor activity
    util/                    Storage, Bitmap image ops
  app/src/test/              JUnit tests: IO round-trips, smooth/decimate, relief, JSON
docs/ANDROID_BACKEND.md      How to run the Modly backend on your LAN for the phone
scripts/                     helpers to launch the PC backend bound to 0.0.0.0
.github/workflows/           APK build (tests + assembleDebug + artifact upload)
```

## License & credits

- Upstream **Modly** © Lightning Pixel, MIT — see [`LICENSE.upstream.txt`](LICENSE.upstream.txt). The app icon is upstream's (`resources/icons/icon.png`, MIT).
- This Android port © s1po0, MIT — see [`LICENSE`](LICENSE).
- Not affiliated with the upstream project; bugs in the port are this repo's, praise for Modly goes upstream. ⭐ the original if you like it: <https://github.com/lightningpixel/modly>
