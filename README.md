# Game Port — Godot + MCP + Android APK

سلاو! بەڵێ، دەتوانین Godot دروست بکەین، MCP بۆ پەرەپێدان بەکاربهێنین، و APK بۆ Android دروست بکەین.

## بەڵێ — بەڵام MCP لەناو APK نییە!

گرنگە ئەمە بزانیت:

| چی | بۆ چیە |
|---|---|
| **Godot** | ماتۆڕی یارییەکەیە — یارییەکە لێ دروست دەکەیت |
| **MCP (Model Context Protocol)** | ڕێگەیەکە بۆ ئەوەی AI (وەک من، Claude، Cursor) بتوانێت لە کاتی پەرەپێداندا Godot بەڕێوە ببات: یارییەکە بکاتەوە، هەڵەکان ببینێت، سینەکان دروست بکات. **MCP تەنها لەسەر کۆمپیوتەری تۆ کار دەکات، ناچێتە ناو APKـەوە.** |
| **APK** | فایلی کۆتایی یارییەکەیە بۆ مۆبایل — بەبێ MCP، تەنها یارییەکە |

واتا: **MCP یارمەتیمان دەدات یارییەکە دروست بکەین، APK ئەوەیە کە لە مۆبایلدا یاری پێ دەکەیت.**

---

## پێویستییەکان

1. **Godot 4.8** (stable) — https://godotengine.org/download
2. **Node.js 18+** — بۆ MCP server
3. **JDK 17** (Temurin) — بۆ دروستکردنی APK
4. **Android SDK** — بۆ دروستکردنی APK (لەسەر کۆمپیوتەر، یان لە GitHub Actions بەخۆڕایی دروست دەبێت)

---

## Godot لەسەر مۆبایل (Android) — بۆ دروستکردنی یاری لە تەلەفۆنەکەت

ئەگەر دەتەوێت **لەسەر مۆبایلەکەت** بە Godot یاری دروست بکەیت، ئەپی Godot Editorـی فەرمی بۆ Android دابەزێنە:

- 🔗 ڕاستەوخۆ: https://github.com/godotengine/godot/releases/download/4.8-stable/Godot_v4.8-stable_android_editor.apk
- یان لەم ڕیپۆیە: **Actions → Get Godot Android Editor → Godot-4.8-Android-Editor** (هەمان APKـی فەرمییە)

پاشان:
1. APKـەکە لەسەر مۆبایلەکەت بکەرەوە و دامەزڕێنە (ڕێگە بدە بۆ "Install unknown apps")
2. Godot بکەرەوە — دەتوانیت پڕۆژەی نوێ دروست بکەیت، یان ئەم تەمپڵێیتە بەکاربهێنیت:
   لە **Actions → Get Godot Android Editor → Godot-Project-With-MCP** فایلی ZIP دابگرە،
   لەناو مۆبایلەکەت بیکەرەوە (unzip)، پاشان لە Godot کرتە بکە لەسەر **Import** و فولدەرەکە هەڵبژێرە (ئەوەی تێیدا `project.godot` هەیە)
3. لەناو Godotـەکەدا دەست بکە بە دروستکردنی یارییەکەت — سینەکان، سکریپتەکان، هەموو شتێک

> تێبینی: هەمان پڕۆژە لەسەر PC (Godot 4.8) و لەسەر مۆبایل (Godot Editor) دەکرێتەوە. MCP لەسەر PC کار دەکات بۆ ئەوەی AI یارمەتیت بدات؛ لەناو ئەپی مۆبایلەکەدا خۆت ڕاستەوخۆ کار دەکەیت.

---

## بە یارمەتی AI یاری دروست بکە (MCP)

سێ ڕێگە هەیە بە یارمەتی AI کار بکەیت — هەموویان ئێستا ئامادەن:

1. **لێرە لەگەڵ من (Arena AI):** پێم بڵێ چ یارییەک دەتەوێت، فایلەکانی (سینەکان و سکریپتەکان)
   لە پڕۆژەکەدا دروست دەکەم، و APKـەکە لە GitHub Actions خۆکار دروست دەبێت. پاشان
   تەمپڵێیتەکە دابگرە و لە Godotـی مۆبایلەکەت بیکەرەوە و دەستکاری بکە.

2. **لەسەر PC بە MCP:** لە کۆمپیوتەرەکەت Godot 4.8 بکەرەوە لەگەڵ Cursor / Claude Code.
   MCP لەناو پڕۆژەکەدایە (`package.json` → `@coding-solo/godot-mcp`):
   ```bash
   npm install
   claude mcp add godot -- npx -y @coding-solo/godot-mcp
   ```
   هەروەها **Godot MCP Bridge plugin** لە `addons/godot_mcp/` لەناو خودی Godotـەکەدایە و
   چالاکە (لە `project.godot` دا). بۆ بەکارھێنانی لەگەڵ ئێدیتەرە کراوەکەدا، server binaryـی
   هاوتای لە https://github.com/zeegzoog/godot-mcp/releases دابگرە و لە MCP clientـەکەت تۆماری بکە.

3. **لەسەر مۆبایل:** Godot Editorـی Android (سەرەوە) بکەرەوە و پڕۆژەکە Import بکە — بە دەستت
   یاری دروست دەکەیت، و بۆ یارمەتی AI بگەڕێوە لێرە بۆ من بنووسە.

---

### هەر جارێک پڕۆژەیەکی نوێ دەکەیت — MCP لەگەڵیدا دێت

MCP لەناو Godotـەکەدایە (`addons/godot_mcp` + کۆنفیگەکان)، و دوو ڕێگە هەیە بۆ هەر پڕۆژەیەکی نوێ:

1. **تەمپڵێیتەکە بکاربهێنە** (ئاسانترین): لە **Actions → Get Godot Android Editor → Godot-Project-With-MCP**
   فایلی ZIP دابگرە — ئەم پڕۆژەیە خۆیەتی بە MCPـەوە. هەر جارێک بیکەرەوە بە ناوی نوێ،
   پاشان لە Godotدا دەست پێ بکە.
2. **بۆ هەر پڕۆژەیەکی ئامادەت** (لەسەر PC):
   ```bash
   ./install_mcp.sh /path/to/your-godot-project
   ```
   (Windows: `install_mcp.bat C:\path\to\project`) — addonـەکە لەناو پڕۆژەکەت دادەنێت و چالاک دەکات.

**لەگەڵ من لێرە (Arena AI):** پێویست ناکات MCP بدەیتە من — من ڕاستەوخۆ لەسەر فایلەکانی پڕۆژەکە
(سینەکان، سکریپتەکان، ڕێکخستنەکان) کار دەکەم و APK دروست دەکەم. تەنها پێم بڵێ چ یارییەک دەتەوێت.
**لەگەڵ AIـەکانی تر لەسەر PC:** Cursor / Claude Code بە کۆنفیگە ئامادەکراوەکانەوە دەتوانن
بە MCPـی ناو Godot یارى دروست بکەن لەگەڵتدا.

---

## ١) دانانی MCP بۆ Godot

بەکارھێنراو: [`@coding-solo/godot-mcp`](https://github.com/Coding-Solo/godot-mcp) — بەناوبانگترین MCP بۆ Godot.

MCP serverـەکە **لەناو ئێرە لە پڕۆژەکەدا هەیە** (`package.json`): جارێک `npm install` بکە لەسەر کۆمپیوتەرەکەت، پاشان `npm run mcp` کاری دەکات — یان هەر کۆنفیگە ئامادەکراوەکان بەکاربهێنە (خۆکار دادەبەزێنن). تاقیکراوەتەوە و دەست دەدات بە ئەدواتەکان: `launch_editor`, `run_project`, `get_debug_output`, `get_godot_version`, `create_scene`, `add_node`...

ئەم پڕۆژەیە ئامادەی کردووە:
- `.cursor/mcp.json` — بۆ Cursor
- `mcp.json` — بۆ Claude Code / Cline / هەر MCP clientێک
- `.vscode/mcp.json` — بۆ VS Code

### Cursor
پڕۆژەکە لە Cursor بکەرەوە → Settings → MCP → دەبێت `godot` دەربکەوێت و enable بێت. پاشان لە Agent chat بپرسە:
> "Use the Godot MCP get_godot_version tool and show me the version"

### Claude Code
```bash
claude mcp add godot -- npx -y @coding-solo/godot-mcp
# ئەگەر Godot لە PATH نییە:
claude mcp add godot -e GODOT_PATH=/path/to/godot -e DEBUG=true -- npx -y @coding-solo/godot-mcp
```

### Cline / هەر MCP clientێک
ئەمە بخەرە ناو MCP settings:
```json
{
  "mcpServers": {
    "godot": {
      "command": "npx",
      "args": ["-y", "@coding-solo/godot-mcp"],
      "env": { "DEBUG": "true" }
    }
  }
}
```

> ⚠️ `GODOT_PATH`: ئەگەر MCP نەتوانی Godot بدۆزێتەوە، ڕێگای تەواوی Godot دابنێ، بۆ نموونە:
> - Windows: `C:/Godot/Godot_v4.8-stable_win64.exe`
> - macOS: `/Applications/Godot.app/Contents/MacOS/Godot`
> - Linux: `/usr/local/bin/godot`

### MCP دەتوانێت چی بکات؟
- `get_godot_version` — وەشانەکە ببینێت
- `list_projects` — پڕۆژەکان لیست بکات
- `run_project` / `stop_project` — یارییەکە بکاتەوە و بیوەستێنێت
- `get_debug_output` — هەڵە و لاگەکان ببینێت
- دروستکردن و دەستکاریکردنی سینەکان

---

## ٢) دروستکردنی APK بۆ Android

### ڕێگای ئاسان (پێشنیارکراو): GitHub Actions — بەخۆڕایی و ئۆتۆماتیک

ئەم پڕۆژەیە فایلی `.github/workflows/build-android.yml` تێدایە. هەر جارێک push بکەیت، GitHub بەخۆڕایی:
1. Godot 4.8 + JDK 17 + Android SDK دادەمەزرێنێت
2. APK دروست دەکات
3. وەک artifact دەیخاتە بەردەستت

بۆ بینینی APK: بچۆ بۆ **GitHub → Actions → Build Android APK → GamePort-APK** → download.

### ڕێگای لۆکاڵ (لەسەر کۆمپیوتەری خۆت)

1. Godot بکەرەوە → **Editor → Manage Export Templates** → Download and Install (بۆ 4.8)
2. **Project → Install Android Build Template**
3. **Editor → Editor Settings → Export → Android**: ڕێگای JDK 17 و Android SDK دابنێ
4. **Project → Export → Android** → Export Project → `build/GamePort.apk`
5. یان لە تێرمیناڵ:
   ```bash
   chmod +x build_apk.sh
   ./build_apk.sh
   ```

### دامەزراندن لەسەر مۆبایل
```bash
adb install build/GamePort.apk
# یان: APK بکۆپێ بۆ مۆبایل و لێی بدە (ڕێگە بدە بۆ "Install unknown apps")
```

### Keystore (بۆ بڵاوکردنەوە لە Google Play)
بۆ تاقیکردنەوە، debug keystore بەشی دەکات. بۆ Google Play پێویستت بە release keystore دەبێت:
```bash
keytool -v -genkey -keystore release.keystore -alias gameport -keyalg RSA -keysize 2048 -validity 10000
```
پاشان لە Export presetـدا ڕێگای keystore و وشەی نهێنی دابنێ. **ئەم فایلە لەدەست مەدە — بەبێ ئەوە ناتوانیت update بڵاو بکەیتەوە!**

---

## ئەم پڕۆژەیە چییە؟

تەمپڵێیتێکی ئامادەی **بەتاڵە** — هیچ یارییەک تێدا نییە. تەنها ئەو شتانە ئامادەن کە پێویستن:
Godot 4.8 + MCP + ڕێکخستنی Android APK. یارییەکەی خۆت تێدا دروست دەکەیت:
سینەکان لە `scenes/` و سکریپتەکان لە `scripts/` دابنێ.

فایلەکان:
```
project.godot          — ڕێکخستنی Godot 4.8
export_presets.cfg     — ڕێکخستنی Android export (APK)
scenes/main.tscn       — سینەی سەرەکیی بەتاڵ ( دەست پێ بکە لێرەوە)
package.json           — MCP server لەناو پڕۆژەکەدا (@coding-solo/godot-mcp)
.cursor/mcp.json       — MCP بۆ Cursor
mcp.json               — MCP بۆ Claude Code / Cline
.github/workflows/     — دروستکردنی APK لە GitHub
build_apk.sh           — دروستکردنی APK لەسەر کۆمپیوتەر
```

---

## English summary

Yes — we can build a Godot game, use MCP during development (so an AI assistant can run/debug the game), and export an Android APK. MCP itself does **not** go inside the APK; it runs on your PC while developing. The APK is the final game for phones.

- **MCP:** `@coding-solo/godot-mcp` via `npx -y @coding-solo/godot-mcp` (configs included for Cursor, Claude Code, Cline, VS Code)
- **APK:** GitHub Actions workflow builds `GamePort.apk` automatically on every push, or run `./build_apk.sh` locally with Godot 4.8 + JDK 17 + Android SDK.
