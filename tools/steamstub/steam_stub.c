/*
 * Offline Steam API stub for the Sekiro port (replaces steam_api64.dll; x86-64 Windows DLL, no C runtime).
 *
 * The game runs without Steam: no network, no account, no sign-in. It gets a fixed local user, its game language,
 * "the game may run", and every other Steam call returns a harmless "no"/"nothing". The interface objects are C++-style:
 * a pointer to a vtable whose slot order is listed in methods.txt (MSVC x64 member ABI: this in rcx; a CSteamID is
 * returned through a hidden pointer in rdx).
 *
 * Settings, read from steam_stub.ini next to the DLL ([stub] section; all optional):
 *   steamid=76561197960265729   the local user's SteamID64 (the game's save folder is named after it)
 *   name=Player                 persona name
 *   language=english            game language
 *   log=0                       1: write steam_stub.log next to the DLL (each Steam method the first time it is called)
 *   save_dir=                   a folder for save transfer (test and setup tool), e.g. E:\Games\Sekiro\saves.
 *                               At SteamAPI_Init (outside the loader lock):
 *                                 - export: the current %APPDATA%\Sekiro\<steamid>\S0000.sl2 is copied to <save_dir>\export\
 *                                 - import: if <save_dir>\import\S0000.sl2 exists it replaces the game's save (the old one
 *                                   is kept as <save_dir>\backup\S0000.<n>.sl2) and is renamed import\S0000.sl2.done
 *                                 - backups are never deleted (n always grows, max + 1), unless backup_prune=1
 *                               The save's own SteamID must match steamid= (the game checks it).
 *   backup_prune=0              1: each import keeps only the newest 10 backups, the newest of each of the last 7 days (by
 *                               the save's own time) and the oldest. Off by default:
 *                               old backups are the player's to delete.
 *   fill=0                      1: Fill screen. At SteamAPI_Init the game's 16:9 viewport clamp (pillarbox on wider screens,
 *                               letterbox on taller ones such as 4:3) is switched off, so the scene fills any screen shape.
 *                               The HUD stays 16:9 (the game's own layout). Found by byte pattern in sekiro.exe (exactly one
 *                               match, our rule: no fixed addresses); no match = nothing patched, logged.
 *   fill_ui=1                   with fill=1 on a screen wider (or taller) than 16:9: the game's full-screen effect movies
 *                               (low-health and stealth vignettes, fades, black screens) are stretched to the whole screen
 *                               instead of stopping at the 16:9 box. 0 = off. Hook by pattern (wideui), see fill_ui_install.
 *   fill_ui_movies=             (test) more movie file names to widen the same way, comma separated (e.g. 02_000_menu.gfx).
 *                               With log=1 every movie the game lays out is logged once (name, viewport, scale mode).
 *   scene=                      WxH (test): the view renders at W x H (view-size patch, same timing and pattern rule). Every
 *                               target the view owns follows, the HUD's included. Alone, the frame is drawn at its size,
 *                               centred; scene_stretch=1 scales it to the screen.
 *   scene_stretch=0             1 (test, with scene=): the view's offset and float size keep the display size, so the game's
 *                               last pass stretches the W x H frame over the whole screen (see
 *                               our notes).
 *   scene_ui=                   WxH (test, with scene= + scene_stretch=1): the view's "UI RenderTarget" (the HUD) and
 *                               "DefRenderTarget" (the HUD + scene composite) are created at W x H (the screen) instead
 *                               of the view size, so the HUD renders at full size while the 3D scene keeps scene=.
 *                               Their size loads are found by pattern (one match each). Needs the DXVK assist
 *                               (patches/dxvk/pending/0004, DXVK_SEK_UI_ASSIST) for the HUD draws that bind the scene's
 *                               smaller depth-stencil and use the view-size viewport.
 *
 * Engine levers (tools/steamstub/sek_engine*.c, their own [engine] section of steam_stub.ini): built in when
 * tools/steamstub/sek_engine.h exists (build.sh defines SEK_ENGINE and compiles sek_engine*.c). At SteamAPI_Init, after the
 * scene patches, sek_engine_init() gets the stub's helpers (log, find-exactly-one by pattern, code write, the ini path), so
 * every lever follows the same rules: patterns from patterns.txt, a missing match switches off only that lever, logged.
 */
#define WIN32_LEAN_AND_MEAN
#include <windows.h>
#include <stdint.h>

struct iface_desc { const char *name; const char *const *methods; const unsigned char *kinds; int count; };
#include "ifaces_gen.h"
#include "patterns_gen.h"   /* k_<name>_pat[]: tools/steamstub/patterns.txt (the single source, shared with the APK) */
#define PAT_LEN(p) ((int)(sizeof(p) / sizeof((p)[0])))

#define PAD_SLOTS 32          /* extra slots after each vtable, in case the game calls past the known list */
#define APP_ID 814380u

/* ---- tiny helpers (no C runtime) ---- */
void *memset(void *d, int c, size_t n) { unsigned char *p = d; while (n--) *p++ = (unsigned char)c; return d; }
void *memcpy(void *d, const void *s, size_t n) { unsigned char *p = d; const unsigned char *q = s; while (n--) *p++ = *q++; return d; }
static int s_eq(const char *a, const char *b) { while (*a && *a == *b) { a++; b++; } return *a == *b; }
static int s_len(const char *s) { int n = 0; while (s[n]) n++; return n; }
static void s_cpy(char *d, const char *s, int cap) { int i = 0; if (cap <= 0) return; for (; i < cap - 1 && s[i]; i++) d[i] = s[i]; d[i] = 0; }
static char *s_cat(char *d, const char *s) { while (*s) *d++ = *s++; *d = 0; return d; }
static char *u_dec(char *d, uint64_t v) { char t[24]; int n = 0; do { t[n++] = (char)('0' + v % 10); v /= 10; } while (v); while (n) *d++ = t[--n]; *d = 0; return d; }
static uint64_t s_u64(const char *s) { uint64_t v = 0; while (*s >= '0' && *s <= '9') v = v * 10 + (uint64_t)(*s++ - '0'); return v; }

/* ---- settings and log ---- */
static char g_dir[MAX_PATH];                 /* the DLL's folder, with a trailing backslash */
static uint64_t g_steamid = 76561197960265729ull;
static char g_name[64] = "Player";
static char g_lang[32] = "english";
static int g_log;
static HANDLE g_logf = INVALID_HANDLE_VALUE;
static char g_save_dir[MAX_PATH];
static int g_backup_prune;   /* backup_prune= */
static int g_fill;
static int g_fill_ui = 1;                  /* fill_ui=1 (with fill=1) */
static char g_fill_ui_more[256];           /* fill_ui_movies= (test): more movie names to widen, comma list */
static uint32_t g_scene_w, g_scene_h;      /* scene=WxH, 0 = off */
static int g_scene_stretch;                /* scene_stretch=1 */
static uint32_t g_ui_w, g_ui_h;            /* scene_ui=WxH, 0 = off */

static void log_line(const char *s)
{
    DWORD w;
    if (g_logf == INVALID_HANDLE_VALUE) return;
    WriteFile(g_logf, s, (DWORD)s_len(s), &w, NULL);
    WriteFile(g_logf, "\r\n", 2, &w, NULL);
}

static void load_settings(HMODULE self)
{
    char ini[MAX_PATH + 32], v[64], *slash = NULL, *p;
    DWORD n = GetModuleFileNameA(self, g_dir, MAX_PATH);
    if (n == 0 || n >= MAX_PATH) { g_dir[0] = 0; }
    for (p = g_dir; *p; p++) if (*p == '\\' || *p == '/') slash = p;
    if (slash) slash[1] = 0; else g_dir[0] = 0;
    p = s_cat(ini, g_dir); s_cat(p, "steam_stub.ini");
    if (GetPrivateProfileStringA("stub", "steamid", "", v, sizeof v, ini) && v[0]) g_steamid = s_u64(v);
    GetPrivateProfileStringA("stub", "name", g_name, g_name, sizeof g_name, ini);
    GetPrivateProfileStringA("stub", "language", g_lang, g_lang, sizeof g_lang, ini);
    g_log = (int)GetPrivateProfileIntA("stub", "log", 0, ini);
    GetPrivateProfileStringA("stub", "save_dir", "", g_save_dir, sizeof g_save_dir, ini);
    g_backup_prune = (int)GetPrivateProfileIntA("stub", "backup_prune", 0, ini);
    g_fill = (int)GetPrivateProfileIntA("stub", "fill", 0, ini);
    g_fill_ui = (int)GetPrivateProfileIntA("stub", "fill_ui", 1, ini);
    GetPrivateProfileStringA("stub", "fill_ui_movies", "", g_fill_ui_more, sizeof g_fill_ui_more, ini);
    if (GetPrivateProfileStringA("stub", "scene", "", v, sizeof v, ini) && v[0]) {   /* WxH */
        char *x = v; while (*x && *x != 'x' && *x != 'X') x++;
        if (*x) { g_scene_w = (uint32_t)s_u64(v); g_scene_h = (uint32_t)s_u64(x + 1); }
        if (g_scene_w < 64 || g_scene_h < 64) g_scene_w = g_scene_h = 0;
    }
    g_scene_stretch = (int)GetPrivateProfileIntA("stub", "scene_stretch", 0, ini);
    if (GetPrivateProfileStringA("stub", "scene_ui", "", v, sizeof v, ini) && v[0]) {   /* WxH */
        char *x = v; while (*x && *x != 'x' && *x != 'X') x++;
        if (*x) { g_ui_w = (uint32_t)s_u64(v); g_ui_h = (uint32_t)s_u64(x + 1); }
        if (g_ui_w < 64 || g_ui_h < 64) g_ui_w = g_ui_h = 0;
    }
    if (g_log) {
        char lp[MAX_PATH + 32];
        p = s_cat(lp, g_dir); s_cat(p, "steam_stub.log");
        g_logf = CreateFileA(lp, GENERIC_WRITE, FILE_SHARE_READ, NULL, CREATE_ALWAYS, FILE_ATTRIBUTE_NORMAL, NULL);
        log_line("steam_stub: started");
    }
}

/* ---- default method bodies ---- */
static uint64_t m_ret0(void) { return 0; }
static uint64_t m_ret1(void) { return 1; }
static uint64_t *m_sret0(void *self, uint64_t *out) { (void)self; *out = 0; return out; }

/* ISteamUser */
static uint64_t *user_GetSteamID(void *self, uint64_t *out) { (void)self; *out = g_steamid; return out; }
/* ISteamApps */
static const char *apps_Language(void *self) { (void)self; return g_lang; }
static uint32_t apps_GetAppInstallDir(void *self, uint32_t app, char *buf, uint32_t cap)
{
    (void)self; (void)app;
    if (!buf || !cap) return 0;
    s_cpy(buf, g_dir, (int)cap);
    return (uint32_t)s_len(buf);
}
/* ISteamUtils */
static uint32_t utils_GetAppID(void *self) { (void)self; return APP_ID; }
static uint32_t utils_GetServerRealTime(void *self)
{
    FILETIME ft; ULARGE_INTEGER u; (void)self;
    GetSystemTimeAsFileTime(&ft); u.LowPart = ft.dwLowDateTime; u.HighPart = ft.dwHighDateTime;
    return (uint32_t)(u.QuadPart / 10000000ull - 11644473600ull);
}
static const char *utils_GetIPCountry(void *self) { (void)self; return "US"; }
static uint32_t utils_Battery(void *self) { (void)self; return 255; }   /* 255 = on AC power */
/* ISteamFriends */
static const char *friends_GetPersonaName(void *self) { (void)self; return g_name; }
/* ISteamUserStats: no achievements unlocked, every write accepted */
static int us_GetAchievement(void *self, const char *n, uint8_t *got) { (void)self; (void)n; if (got) *got = 0; return 1; }
static int us_GetAchievementAndUnlockTime(void *self, const char *n, uint8_t *got, uint32_t *t)
{ (void)self; (void)n; if (got) *got = 0; if (t) *t = 0; return 1; }
static int us_GetStat(void *self, const char *n, uint32_t *v) { (void)self; (void)n; if (v) *v = 0; return 1; }

/* ---- interface objects ---- */
struct obj { void **vtbl; };
static struct obj g_objs[IFACE_COUNT];
static void **g_vtbls[IFACE_COUNT];
static void *g_null_vtbl[128];               /* interfaces the stub does not model: every call returns 0 */
static struct obj g_null_obj = { g_null_vtbl };

static int iface_index(const char *name)
{
    int i;
    for (i = 0; i < IFACE_COUNT; i++) if (s_eq(IFACES[i].name, name)) return i;
    return -1;
}
static void *obj_of(const char *name) { int i = iface_index(name); return i < 0 ? (void *)&g_null_obj : (void *)&g_objs[i]; }

/* ISteamClient: hands out the interface objects */
static void *cl_User(void) { return obj_of("SteamUser016"); }
static void *cl_Friends(void) { return obj_of("SteamFriends013"); }
static void *cl_Utils(void) { return obj_of("SteamUtils005"); }
static void *cl_Matchmaking(void) { return obj_of("SteamMatchMaking009"); }
static void *cl_UserStats(void) { return obj_of("STEAMUSERSTATS_INTERFACE_VERSION011"); }
static void *cl_Apps(void) { return obj_of("STEAMAPPS_INTERFACE_VERSION005"); }
static void *cl_Networking(void) { return obj_of("SteamNetworking005"); }
static void *cl_Null(void) { return &g_null_obj; }

struct override { const char *iface, *method; void *fn; };
static const struct override OVERRIDES[] = {
    { "SteamUser016", "GetHSteamUser", (void *)m_ret1 },
    { "SteamUser016", "BLoggedOn", (void *)m_ret0 },          /* offline: the game skips online features */
    { "SteamUser016", "GetSteamID", (void *)user_GetSteamID },
    { "SteamUser016", "UserHasLicenseForApp", (void *)m_ret0 }, /* 0 = has licence */
    { "STEAMAPPS_INTERFACE_VERSION005", "BIsSubscribed", (void *)m_ret1 },
    { "STEAMAPPS_INTERFACE_VERSION005", "BIsSubscribedApp", (void *)m_ret1 },
    { "STEAMAPPS_INTERFACE_VERSION005", "BIsAppInstalled", (void *)m_ret1 },
    { "STEAMAPPS_INTERFACE_VERSION005", "GetCurrentGameLanguage", (void *)apps_Language },
    { "STEAMAPPS_INTERFACE_VERSION005", "GetAvailableGameLanguages", (void *)apps_Language },
    { "STEAMAPPS_INTERFACE_VERSION005", "GetAppInstallDir", (void *)apps_GetAppInstallDir },
    { "SteamUtils005", "GetAppID", (void *)utils_GetAppID },
    { "SteamUtils005", "GetConnectedUniverse", (void *)m_ret1 },
    { "SteamUtils005", "GetServerRealTime", (void *)utils_GetServerRealTime },
    { "SteamUtils005", "GetIPCountry", (void *)utils_GetIPCountry },
    { "SteamUtils005", "GetCurrentBatteryPower", (void *)utils_Battery },
    { "SteamFriends013", "GetPersonaName", (void *)friends_GetPersonaName },
    { "SteamFriends013", "GetPersonaState", (void *)m_ret1 },
    { "STEAMUSERSTATS_INTERFACE_VERSION011", "RequestCurrentStats", (void *)m_ret1 },
    { "STEAMUSERSTATS_INTERFACE_VERSION011", "GetStat", (void *)us_GetStat },
    { "STEAMUSERSTATS_INTERFACE_VERSION011", "GetStat_2", (void *)us_GetStat },
    { "STEAMUSERSTATS_INTERFACE_VERSION011", "SetStat", (void *)m_ret1 },
    { "STEAMUSERSTATS_INTERFACE_VERSION011", "SetStat_2", (void *)m_ret1 },
    { "STEAMUSERSTATS_INTERFACE_VERSION011", "GetAchievement", (void *)us_GetAchievement },
    { "STEAMUSERSTATS_INTERFACE_VERSION011", "GetAchievementAndUnlockTime", (void *)us_GetAchievementAndUnlockTime },
    { "STEAMUSERSTATS_INTERFACE_VERSION011", "SetAchievement", (void *)m_ret1 },
    { "STEAMUSERSTATS_INTERFACE_VERSION011", "ClearAchievement", (void *)m_ret1 },
    { "STEAMUSERSTATS_INTERFACE_VERSION011", "StoreStats", (void *)m_ret1 },
    { "STEAMUSERSTATS_INTERFACE_VERSION011", "IndicateAchievementProgress", (void *)m_ret1 },
    { "SteamClient012", "CreateSteamPipe", (void *)m_ret1 },
    { "SteamClient012", "BReleaseSteamPipe", (void *)m_ret1 },
    { "SteamClient012", "ConnectToGlobalUser", (void *)m_ret1 },
    { "SteamClient012", "CreateLocalUser", (void *)m_ret1 },
    { "SteamClient012", "BShutdownIfAllPipesClosed", (void *)m_ret1 },
    { "SteamClient012", "GetISteamUser", (void *)cl_User },
    { "SteamClient012", "GetISteamFriends", (void *)cl_Friends },
    { "SteamClient012", "GetISteamUtils", (void *)cl_Utils },
    { "SteamClient012", "GetISteamMatchmaking", (void *)cl_Matchmaking },
    { "SteamClient012", "GetISteamUserStats", (void *)cl_UserStats },
    { "SteamClient012", "GetISteamApps", (void *)cl_Apps },
    { "SteamClient012", "GetISteamNetworking", (void *)cl_Networking },
    { "SteamClient012", "GetISteamGameServer", (void *)cl_Null },
    { "SteamClient012", "GetISteamMatchmakingServers", (void *)cl_Null },
    { "SteamClient012", "GetISteamGameServerStats", (void *)cl_Null },
    { "SteamClient012", "GetISteamRemoteStorage", (void *)cl_Null },
    { "SteamClient012", "GetISteamScreenshots", (void *)cl_Null },
    { "SteamClient012", "GetISteamHTTP", (void *)cl_Null },
    { "SteamClient012", "GetISteamUnifiedMessages", (void *)cl_Null },
    { "SteamClient012", "GetISteamController", (void *)cl_Null },
    { "SteamClient012", "GetISteamUGC", (void *)cl_Null },
};

/* ---- logging thunks (log=1 only): log the first call of each slot, then jump to the real body ---- */
struct slot_info { const char *iface, *method; int index, seen; };
static void __cdecl log_first_call(struct slot_info *s)
{
    char line[256], *p;
    if (s->seen) return;
    s->seen = 1;
    p = s_cat(line, "call ");
    p = s_cat(p, s->iface); p = s_cat(p, "::"); p = s_cat(p, s->method ? s->method : "?");
    p = s_cat(p, " slot "); u_dec(p, (uint64_t)s->index);
    log_line(line);
}

static unsigned char *g_thunk_mem;
static size_t g_thunk_used, g_thunk_cap;
static struct slot_info *g_infos;
static size_t g_info_used, g_info_cap;

static void put8(unsigned char **p, const char *bytes, int n) { memcpy(*p, bytes, (size_t)n); *p += n; }
static void put64(unsigned char **p, uint64_t v) { memcpy(*p, &v, 8); *p += 8; }

static void *make_thunk(const char *iface, const char *method, int index, void *target)
{
    static const char save[] =
        "\x48\x81\xEC\x88\x00\x00\x00"                      /* sub rsp,0x88 */
        "\x48\x89\x4C\x24\x20\x48\x89\x54\x24\x28"          /* mov [rsp+20],rcx; mov [rsp+28],rdx */
        "\x4C\x89\x44\x24\x30\x4C\x89\x4C\x24\x38"          /* mov [rsp+30],r8; mov [rsp+38],r9 */
        "\x0F\x29\x44\x24\x40\x0F\x29\x4C\x24\x50"          /* movaps [rsp+40],xmm0; [rsp+50],xmm1 */
        "\x0F\x29\x54\x24\x60\x0F\x29\x5C\x24\x70";         /* movaps [rsp+60],xmm2; [rsp+70],xmm3 */
    static const char restore[] =
        "\x48\x8B\x4C\x24\x20\x48\x8B\x54\x24\x28"
        "\x4C\x8B\x44\x24\x30\x4C\x8B\x4C\x24\x38"
        "\x0F\x28\x44\x24\x40\x0F\x28\x4C\x24\x50"
        "\x0F\x28\x54\x24\x60\x0F\x28\x5C\x24\x70"
        "\x48\x81\xC4\x88\x00\x00\x00";                     /* add rsp,0x88 */
    unsigned char *start, *p;
    struct slot_info *s;
    if (g_thunk_used + 160 > g_thunk_cap || g_info_used >= g_info_cap) return target;
    s = &g_infos[g_info_used++];
    s->iface = iface; s->method = method; s->index = index; s->seen = 0;
    start = p = g_thunk_mem + g_thunk_used;
    put8(&p, save, sizeof save - 1);
    put8(&p, "\x48\xB9", 2); put64(&p, (uint64_t)(uintptr_t)s);                 /* mov rcx, slot info */
    put8(&p, "\x48\xB8", 2); put64(&p, (uint64_t)(uintptr_t)log_first_call);    /* mov rax, logger */
    put8(&p, "\xFF\xD0", 2);                                                     /* call rax */
    put8(&p, restore, sizeof restore - 1);
    put8(&p, "\x48\xB8", 2); put64(&p, (uint64_t)(uintptr_t)target);            /* mov rax, body */
    put8(&p, "\xFF\xE0", 2);                                                     /* jmp rax */
    g_thunk_used += (size_t)((p - start + 15) & ~15);
    return start;
}

static void build_vtables(void)
{
    int i, j, k, total = 128;
    for (i = 0; i < IFACE_COUNT; i++) total += IFACES[i].count + PAD_SLOTS;
    if (g_log) {
        g_thunk_cap = (size_t)total * 160;
        g_thunk_mem = VirtualAlloc(NULL, g_thunk_cap, MEM_COMMIT | MEM_RESERVE, PAGE_EXECUTE_READWRITE);
        g_info_cap = (size_t)total;
        g_infos = VirtualAlloc(NULL, g_info_cap * sizeof *g_infos, MEM_COMMIT | MEM_RESERVE, PAGE_READWRITE);
        if (!g_thunk_mem || !g_infos) g_thunk_cap = g_info_cap = 0;
    }
    for (i = 0; i < IFACE_COUNT; i++) {
        const struct iface_desc *d = &IFACES[i];
        void **vt = VirtualAlloc(NULL, (size_t)(d->count + PAD_SLOTS) * sizeof(void *), MEM_COMMIT | MEM_RESERVE, PAGE_READWRITE);
        if (!vt) continue;
        for (j = 0; j < d->count + PAD_SLOTS; j++) {
            void *fn = (j < d->count && d->kinds[j] == 2) ? (void *)m_sret0 : (void *)m_ret0;
            if (j < d->count)
                for (k = 0; k < (int)(sizeof OVERRIDES / sizeof OVERRIDES[0]); k++)
                    if (s_eq(OVERRIDES[k].iface, d->name) && s_eq(OVERRIDES[k].method, d->methods[j])) fn = OVERRIDES[k].fn;
            vt[j] = g_log ? make_thunk(d->name, j < d->count ? d->methods[j] : "PAST_END", j, fn) : fn;
        }
        g_vtbls[i] = vt;
        g_objs[i].vtbl = vt;
    }
    for (j = 0; j < 128; j++) g_null_vtbl[j] = g_log ? make_thunk("unmodelled", NULL, j, (void *)m_ret0) : (void *)m_ret0;
    if (g_log) FlushInstructionCache(GetCurrentProcess(), g_thunk_mem, g_thunk_used);
}

/* ---- save transfer (save_dir=), run once from SteamAPI_Init ---- */
typedef HRESULT (WINAPI *get_folder_fn)(HWND, int, HANDLE, DWORD, LPSTR);

static int file_exists(const char *p) { DWORD a = GetFileAttributesA(p); return a != INVALID_FILE_ATTRIBUTES && !(a & FILE_ATTRIBUTE_DIRECTORY); }
static void make_dirs(const char *path)    /* creates every folder of path (path ends with a backslash) */
{
    char t[MAX_PATH]; int i;
    for (i = 0; path[i] && i < MAX_PATH - 1; i++) {
        t[i] = path[i];
        if ((path[i] == '\\' || path[i] == '/') && i > 2) { t[i] = 0; CreateDirectoryA(t, NULL); t[i] = path[i]; }
    }
}
static void log2(const char *a, const char *b) { char l[MAX_PATH * 2 + 32], *p = s_cat(l, a); s_cat(p, b); log_line(l); }

/* Backups in <sd>backup\: S0000.<n>.sl2. Returns the next n (largest + 1). With prune: keeps the newest 10 (largest n),
 * the newest of each of the last 7 days (UTC, by the file's write time, which CopyFile keeps from the save) and the
 * oldest (smallest n); deletes the rest (2026-12-14: test runs that re-import every few minutes left 241 copies, 2.8 GB). */
#define BK_MAX 4096
static uint64_t g_bk_n[BK_MAX]; static uint64_t g_bk_day[BK_MAX]; static unsigned char g_bk_keep[BK_MAX];
static uint64_t backups(const char *sd, int prune)
{
    char pat[MAX_PATH + 80], path[MAX_PATH + 80], *p; WIN32_FIND_DATAA fd; HANDLE h; int cnt = 0, i, j, deleted = 0;
    uint64_t next = 0, today; FILETIME ft; ULARGE_INTEGER u;
    p = s_cat(pat, sd); s_cat(p, "backup\\S0000.*.sl2");
    h = FindFirstFileA(pat, &fd);
    if (h != INVALID_HANDLE_VALUE) {
        do {
            const char *q = fd.cFileName + 6; uint64_t n = 0; int digits = 0;   /* "S0000." */
            while (*q >= '0' && *q <= '9') { n = n * 10 + (uint64_t)(*q++ - '0'); digits++; }
            if (!digits || q[0] != '.' || q[1] != 's' || q[2] != 'l' || q[3] != '2' || q[4]) continue;
            if (n + 1 > next) next = n + 1;
            if (cnt < BK_MAX) {
                u.LowPart = fd.ftLastWriteTime.dwLowDateTime; u.HighPart = fd.ftLastWriteTime.dwHighDateTime;
                g_bk_n[cnt] = n; g_bk_day[cnt] = u.QuadPart / 864000000000ULL; g_bk_keep[cnt] = 0; cnt++;
            }
        } while (FindNextFileA(h, &fd));
        FindClose(h);
    }
    if (!prune || cnt <= 10) return next;
    GetSystemTimeAsFileTime(&ft); u.LowPart = ft.dwLowDateTime; u.HighPart = ft.dwHighDateTime; today = u.QuadPart / 864000000000ULL;
    for (i = 0; i < cnt; i++) {
        int newer = 0, newer_same_day = 0, older = 0;
        for (j = 0; j < cnt; j++) {
            if (g_bk_n[j] > g_bk_n[i]) { newer++; if (g_bk_day[j] == g_bk_day[i]) newer_same_day++; }
            if (g_bk_n[j] < g_bk_n[i]) older++;
        }
        if (newer < 10 || !older || (g_bk_day[i] + 7 > today && !newer_same_day)) g_bk_keep[i] = 1;
    }
    for (i = 0; i < cnt; i++) {
        if (g_bk_keep[i]) continue;
        p = s_cat(path, sd); p = s_cat(p, "backup\\S0000."); p = u_dec(p, g_bk_n[i]); s_cat(p, ".sl2");
        if (DeleteFileA(path)) deleted++;
    }
    if (deleted) { char l[64]; p = s_cat(l, "save: old backups pruned: "); u_dec(p, (uint64_t)deleted); log_line(l); }
    return next;
}

static void save_transfer(void)
{
    char appdata[MAX_PATH], game_dir[MAX_PATH + 64], game_save[MAX_PATH + 80], sd[MAX_PATH + 2];
    char path[MAX_PATH + 80], path2[MAX_PATH + 80], *p;
    HMODULE sh; get_folder_fn get_folder;
    if (!g_save_dir[0]) return;
    sh = LoadLibraryA("shell32.dll");
    get_folder = sh ? (get_folder_fn)(void *)GetProcAddress(sh, "SHGetFolderPathA") : NULL;
    if (!get_folder || get_folder(NULL, 0x001a /* CSIDL_APPDATA */, NULL, 0, appdata) != S_OK) { log_line("save: no APPDATA"); return; }
    p = s_cat(sd, g_save_dir); if (p > sd && p[-1] != '\\') s_cat(p, "\\");
    p = s_cat(game_dir, appdata); p = s_cat(p, "\\Sekiro\\"); p = u_dec(p, g_steamid); s_cat(p, "\\");
    p = s_cat(game_save, game_dir); s_cat(p, "S0000.sl2");
    /* export the save the game has now */
    if (file_exists(game_save)) {
        p = s_cat(path, sd); s_cat(p, "export\\"); make_dirs(path);
        s_cat(p, "S0000.sl2");
        log2(CopyFileA(game_save, path, FALSE) ? "save: exported to " : "save: export FAILED ", path);
    }
    /* import a save that was put in import\ */
    p = s_cat(path, sd); s_cat(p, "import\\S0000.sl2");
    if (!file_exists(path)) return;
    if (file_exists(game_save)) {
        p = s_cat(path2, sd); s_cat(p, "backup\\"); make_dirs(path2);
        p = s_cat(path2, sd); p = s_cat(p, "backup\\S0000."); p = u_dec(p, backups(sd, 0)); s_cat(p, ".sl2");
        CopyFileA(game_save, path2, TRUE);
        log2("save: backed up the old save to ", path2);
        if (g_backup_prune) backups(sd, 1);
    }
    make_dirs(game_dir);
    if (CopyFileA(path, game_save, FALSE)) {
        log2("save: imported into ", game_save);
        p = s_cat(path2, path); s_cat(p, ".done");
        DeleteFileA(path2);
        MoveFileA(path, path2);
    } else log2("save: import FAILED into ", game_save);
}

/* ---- game patches by byte pattern (our rule: exactly one match, else nothing patched and logged) ---- */
static char *hex64(char *d, uint64_t v) { int i; for (i = 60; i >= 0; i -= 4) *d++ = "0123456789abcdef"[(v >> i) & 15]; *d = 0; return d; }

/* pat: bytes, -1 = any. Returns the single match in an executable section of sekiro.exe, or NULL (logs the count). */
static unsigned char *find_one(const char *what, const short *pat, int n)
{
    unsigned char *base = (unsigned char *)GetModuleHandleA(NULL), *hit = NULL;
    IMAGE_NT_HEADERS64 *nt; IMAGE_SECTION_HEADER *sec; int i, hits = 0;
    char l[128], *p;
    if (!base || ((IMAGE_DOS_HEADER *)base)->e_magic != IMAGE_DOS_SIGNATURE) return NULL;
    nt = (IMAGE_NT_HEADERS64 *)(base + ((IMAGE_DOS_HEADER *)base)->e_lfanew);
    sec = IMAGE_FIRST_SECTION(nt);
    for (i = 0; i < nt->FileHeader.NumberOfSections; i++, sec++) {
        unsigned char *s, *e;
        if (!(sec->Characteristics & IMAGE_SCN_MEM_EXECUTE) || (int)sec->Misc.VirtualSize < n) continue;
        s = base + sec->VirtualAddress; e = s + sec->Misc.VirtualSize - n;
        for (; s <= e; s++) {
            int k;
            if (s[0] != (unsigned char)pat[0] || s[1] != (unsigned char)pat[1]) continue;
            for (k = 2; k < n; k++) if (pat[k] >= 0 && s[k] != (unsigned char)pat[k]) break;
            if (k == n) { if (!hit) hit = s; hits++; }
        }
    }
    p = s_cat(l, what); p = s_cat(p, ": matches "); p = u_dec(p, (uint64_t)hits);
    if (hits != 1) { s_cat(p, " (need exactly 1): not patched"); log_line(l); return NULL; }
    p = s_cat(p, " at rva 0x"); hex64(p, (uint64_t)(hit - base));
    log_line(l);
    return hit;
}

/* Write n bytes of game code. Under FEX, FlushInstructionCache drops compiled (and, with the code-write DLL, AOT) code
 * of that range, so the new bytes run. */
static int write_code(const char *what, unsigned char *at, const unsigned char *bytes, int n)
{
    DWORD old; int i;
    if (!VirtualProtect(at, (SIZE_T)n, PAGE_EXECUTE_READWRITE, &old)) { char l[96]; s_cat(s_cat(l, what), ": VirtualProtect failed"); log_line(l); return 0; }
    for (i = 0; i < n; i++) at[i] = bytes[i];
    VirtualProtect(at, (SIZE_T)n, old, &old);
    FlushInstructionCache(GetCurrentProcess(), at, (SIZE_T)n);
    return 1;
}

/* Fill screen (fill=1). The viewport setup compares width * 9 with height * 16 (the aspect pair of the view's display
 * entry) and clamps the scene to 16:9: "test ecx,ecx; je full" is the first branch. A jmp there keeps the full width and
 * height for any screen shape. Same patch as SekiroFpsUnlockAndMore's "resolution scaling fix" (MIT):
 *   85 C9 74 ?? 47 8B ?? ?? ?? ?? ?? ?? 45 ?? ?? 74  ->  90 90 EB (nop nop jmp) */

static void fill_screen(void)
{
    static const unsigned char jmp[3] = { 0x90, 0x90, 0xEB };
    unsigned char *at = find_one("fill", k_fill_pat, PAT_LEN(k_fill_pat));
    if (at && write_code("fill", at, jmp, 3)) log_line("fill: patched");
}

/* Full-screen effect movies at any width (fill_ui=1, with fill=1). The game lays every Scaleform movie out in its
 * viewport by the movie's scale mode, so with Fill screen the UI keeps a centred 16:9 box. For the full-screen effect
 * movies (by file name: 01_200_dyingeffect low-health vignette, 01_201_stealtheffect stealth vignette, 01_910_fade fades,
 * 01_900_black black screens) the viewport width the scale is computed from is set to the 16:9 width of its height (on a
 * taller screen: the height to the 9:16 height of its width), so those movies stretch over the whole screen. Menus, the
 * HUD and text keep their 16:9 places. Method from SekiroFix by Lyall (MIT, https://codeberg.org/Lyall/SekiroFix):
 * the same pattern and registers, here as a jump to a trampoline that calls fill_ui_filter.
 * wideui = the scale computation, at "mov ecx,edx; cvtdq2ps xmm1,xmm1" (5 bytes, moved into the trampoline): rax = the
 * movie definition (+0x48: its file name record, the name at +0xB), rbx = the movie (+0xb0 x, +0xb4 y, +0xb8 width,
 * +0xbc height of the viewport, ints), xmm5 = viewport width x 20 (twips), xmm7 = (y + height) x 20. No flag is live here. */
static int g_fill_ui_logged, g_fill_ui_seen;

static int s_has(const char *s, const char *sub, int max)
{
    int i, k;
    for (i = 0; i < max && s[i]; i++) {
        for (k = 0; sub[k] && i + k < max && s[i + k] == sub[k]; k++) ;
        if (!sub[k]) return 1;
    }
    return 0;
}

static void fill_ui_filter(const unsigned char *def, const unsigned char *movie, float *w_tw, float *yh_tw)
{
    static const char *const k_names[] = { "01_200_dyingeffect.gfx", "01_201_stealtheffect.gfx", "01_910_fade.gfx",
                                           "01_900_black.gfx" };
    const unsigned char *rec; const char *name; int i, x, y, w, h;
    if (!def || !movie) return;
    rec = *(const unsigned char *const *)(def + 0x48);
    if (!rec) return;
    name = (const char *)(rec + 0xB);
    if (g_log && g_fill_ui_seen < 64) {   /* log=1: each movie once (name, viewport, scale mode) */
        static uint32_t s_seen[64]; uint32_t hsh = 2166136261u; int n = 0, k;
        while (name[n] && n < 200) { hsh = (hsh ^ (unsigned char)name[n]) * 16777619u; n++; }
        for (k = 0; k < g_fill_ui_seen && s_seen[k] != hsh; k++) ;
        if (k == g_fill_ui_seen) {
            char l[300], *p = s_cat(l, "fill_ui: movie "); int j;
            s_seen[g_fill_ui_seen++] = hsh;
            for (j = 0; j < n && j < 120; j++) *p++ = name[j];
            p = s_cat(p, " vp "); p = u_dec(p, (uint64_t)(uint32_t)*(const int *)(movie + 0xb8)); p = s_cat(p, "x");
            p = u_dec(p, (uint64_t)(uint32_t)*(const int *)(movie + 0xbc)); p = s_cat(p, " mode ");
            u_dec(p, (uint64_t)*(const uint32_t *)(movie + 0xf0)); log_line(l);
        }
    }
    for (i = 0; i < 4; i++) if (s_has(name, k_names[i], 260)) break;
    if (i == 4 && g_fill_ui_more[0]) {   /* fill_ui_movies= (test) */
        char one[64]; const char *q = g_fill_ui_more;
        while (*q && i == 4) {
            int k = 0;
            while (*q == ',' || *q == ' ') q++;
            while (*q && *q != ',' && k < 63) one[k++] = *q++;
            one[k] = 0;
            if (k && s_has(name, one, 260)) i = 0;
        }
    }
    if (i == 4) return;
    x = *(const int *)(movie + 0xb0); y = *(const int *)(movie + 0xb4); w = *(const int *)(movie + 0xb8); h = *(const int *)(movie + 0xbc);
    (void)x;
    if (w <= 0 || h <= 0) return;
    if ((int64_t)w * 9 > (int64_t)h * 16) *w_tw = (float)h * (16.0f / 9.0f) * 20.0f;                       /* wider */
    else if ((int64_t)w * 9 < (int64_t)h * 16) *yh_tw = ((float)y + (float)w * (9.0f / 16.0f)) * 20.0f;    /* taller */
    else return;
    if (g_fill_ui_logged < 8) {
        char l[200], *p = s_cat(l, "fill_ui: "); int n = 0;
        while (name[n] && n < 120) n++;
        for (i = 0; i < n; i++) *p++ = name[i];
        p = s_cat(p, " stretched over "); p = u_dec(p, (uint64_t)w); p = s_cat(p, "x"); u_dec(p, (uint64_t)h);
        g_fill_ui_logged++; log_line(l);
    }
}

static unsigned char *fill_ui_alloc_near(const unsigned char *at, SIZE_T size)   /* within +-2 GB of at, for a rel32 jmp */
{
    uint64_t base = (uint64_t)(uintptr_t)at & ~0xFFFFull, d;
    for (d = 0x10000; d < 0x7FF00000ull; d += 0x10000) {
        void *p;
        if (base > d && (p = VirtualAlloc((void *)(uintptr_t)(base - d), size, MEM_RESERVE | MEM_COMMIT, PAGE_EXECUTE_READWRITE))) return (unsigned char *)p;
        if ((p = VirtualAlloc((void *)(uintptr_t)(base + d), size, MEM_RESERVE | MEM_COMMIT, PAGE_EXECUTE_READWRITE))) return (unsigned char *)p;
    }
    return NULL;
}

static void fill_ui_install(void)
{
    static const unsigned char k_orig[5] = { 0x8B, 0xCA, 0x0F, 0x5B, 0xC9 };   /* mov ecx,edx; cvtdq2ps xmm1,xmm1 */
    static const unsigned char k_head[] = {
        0x50, 0x51, 0x52, 0x41, 0x50, 0x41, 0x51, 0x41, 0x52, 0x41, 0x53,       /* push rax rcx rdx r8 r9 r10 r11 */
        0x55, 0x48, 0x89, 0xE5, 0x48, 0x83, 0xE4, 0xF0,                         /* push rbp; mov rbp,rsp; and rsp,-16 */
        0x48, 0x81, 0xEC, 0x90, 0x00, 0x00, 0x00,                               /* sub rsp,0x90 */
        0x0F, 0x11, 0x44, 0x24, 0x20, 0x0F, 0x11, 0x4C, 0x24, 0x30,             /* movups [rsp+20],xmm0; [rsp+30],xmm1 */
        0x0F, 0x11, 0x54, 0x24, 0x40, 0x0F, 0x11, 0x5C, 0x24, 0x50,             /* [rsp+40],xmm2; [rsp+50],xmm3 */
        0x0F, 0x11, 0x64, 0x24, 0x60, 0x0F, 0x11, 0x6C, 0x24, 0x70,             /* [rsp+60],xmm4; [rsp+70],xmm5 */
        0x0F, 0x11, 0xBC, 0x24, 0x80, 0x00, 0x00, 0x00,                         /* [rsp+80],xmm7 */
        0x48, 0x89, 0xC1, 0x48, 0x89, 0xDA,                                     /* mov rcx,rax; mov rdx,rbx */
        0x4C, 0x8D, 0x44, 0x24, 0x70, 0x4C, 0x8D, 0x8C, 0x24, 0x80, 0x00, 0x00, 0x00,   /* lea r8,[rsp+70]; lea r9,[rsp+80] */
        0x48, 0xB8 };                                                            /* mov rax, imm64 (fill_ui_filter) */
    static const unsigned char k_tail[] = {
        0xFF, 0xD0,                                                              /* call rax */
        0x0F, 0x10, 0x44, 0x24, 0x20, 0x0F, 0x10, 0x4C, 0x24, 0x30,             /* movups xmm0..xmm5, xmm7 back */
        0x0F, 0x10, 0x54, 0x24, 0x40, 0x0F, 0x10, 0x5C, 0x24, 0x50,
        0x0F, 0x10, 0x64, 0x24, 0x60, 0x0F, 0x10, 0x6C, 0x24, 0x70,
        0x0F, 0x10, 0xBC, 0x24, 0x80, 0x00, 0x00, 0x00,
        0x48, 0x89, 0xEC, 0x5D,                                                  /* mov rsp,rbp; pop rbp */
        0x41, 0x5B, 0x41, 0x5A, 0x41, 0x59, 0x41, 0x58, 0x5A, 0x59, 0x58,       /* pop r11 r10 r9 r8 rdx rcx rax */
        0x8B, 0xCA, 0x0F, 0x5B, 0xC9,                                           /* the 5 moved bytes */
        0xFF, 0x25, 0x00, 0x00, 0x00, 0x00 };                                   /* jmp [rip+0]; dq back (appended) */
    unsigned char *at = find_one("wideui", k_wideui_pat, PAT_LEN(k_wideui_pat)), *m, *q, patch[5];
    uint64_t f = (uint64_t)(uintptr_t)fill_ui_filter, back; int i; int64_t rel;
    if (!at) return;
    for (i = 0; i < 5; i++) if (at[i] != k_orig[i]) { log_line("fill_ui: unexpected code at the match: not patched"); return; }
    m = fill_ui_alloc_near(at, 4096);
    if (!m) { log_line("fill_ui: no memory within 2 GB of the game: not patched"); return; }
    q = m;
    for (i = 0; i < (int)sizeof k_head; i++) *q++ = k_head[i];
    for (i = 0; i < 8; i++) *q++ = (unsigned char)(f >> (8 * i));
    for (i = 0; i < (int)sizeof k_tail; i++) *q++ = k_tail[i];
    back = (uint64_t)(uintptr_t)(at + 5);
    for (i = 0; i < 8; i++) *q++ = (unsigned char)(back >> (8 * i));
    FlushInstructionCache(GetCurrentProcess(), m, (SIZE_T)(q - m));
    rel = (int64_t)(m - (at + 5));
    patch[0] = 0xE9; for (i = 0; i < 4; i++) patch[1 + i] = (unsigned char)((uint64_t)rel >> (8 * i));
    if (write_code("fill_ui", at, patch, 5)) log_line("fill_ui: patched (effect movies stretched to the screen)");
}

/* Scene size (scene=WxH, test). Right after the aspect fit, the view's size is rounded up to 4 and stored at view+0x110
 * (width) / +0x114 (height); the offsets and float sizes after it are computed from those. Replacing the two
 * "load + round" sequences with constants renders the 3D view at W x H while the frame buffer (and so the HUD) keeps the
 * display size (another port's view-size lever; G2 found the site):
 *   (the bytes: pattern "scene")
 *   -> BA <W> + 7-byte nop | kept | B9 <H> + 7-byte nop | kept.  W and H are rounded down to multiples of 4. */

/* scene_stretch=1: keep each "load" (edx / ecx = the display-fitted size, which the centring offset and the float size
 * after it are computed from) and replace "round + store" (12 bytes) with a store of the constant:
 *   83 C2 03 83 E2 FC 89 93 10 01 00 00 -> C7 83 10 01 00 00 <W> 66 90   (mov dword [rbx+0x110], W; xchg ax,ax)
 *   83 C1 03 83 E1 FC 89 8B 14 01 00 00 -> C7 83 14 01 00 00 <H> 66 90
 * The 3D targets follow view+0x110/+0x114 (W x H); the offset becomes 0 and the float size the display's, so the composite
 * that places the view (it uses the offset: the plain scene= test draws the scene centred) covers the whole screen. */
static void scene_size_stretch(unsigned char *at, uint32_t w, uint32_t h)
{
    unsigned char sw[12] = { 0xC7, 0x83, 0x10, 0x01, 0x00, 0x00, 0, 0, 0, 0, 0x66, 0x90 };
    unsigned char sh[12] = { 0xC7, 0x83, 0x14, 0x01, 0x00, 0x00, 0, 0, 0, 0, 0x66, 0x90 };
    int i;
    for (i = 0; i < 4; i++) { sw[6 + i] = (unsigned char)(w >> (8 * i)); sh[6 + i] = (unsigned char)(h >> (8 * i)); }
    if (write_code("scene", at + 6, sw, 12) && write_code("scene", at + 24, sh, 12)) {
        char l[80], *p = s_cat(l, "scene: view size set to "); p = u_dec(p, w); p = s_cat(p, "x"); p = u_dec(p, h);
        s_cat(p, ", stretched to the display"); log_line(l);
    }
}

static void scene_size(void)
{
    unsigned char *at = find_one("scene", k_scene_pat, PAT_LEN(k_scene_pat)), mw[12], mh[12];
    static const unsigned char nop7[7] = { 0x0F, 0x1F, 0x80, 0x00, 0x00, 0x00, 0x00 };
    uint32_t w = g_scene_w & ~3u, h = g_scene_h & ~3u; int i;
    if (!at) return;
    if (g_scene_stretch) { scene_size_stretch(at, w, h); return; }
    mw[0] = 0xBA; mh[0] = 0xB9;   /* mov edx, imm32 / mov ecx, imm32 */
    for (i = 0; i < 4; i++) { mw[1 + i] = (unsigned char)(w >> (8 * i)); mh[1 + i] = (unsigned char)(h >> (8 * i)); }
    for (i = 0; i < 7; i++) { mw[5 + i] = nop7[i]; mh[5 + i] = nop7[i]; }
    if (write_code("scene", at, mw, 12) && write_code("scene", at + 18, mh, 12)) {
        char l[64], *p = s_cat(l, "scene: view size set to "); p = u_dec(p, w); p = s_cat(p, "x"); u_dec(p, h); log_line(l);
    }
}

/* scene_ui=WxH (test). The view creates its targets in one function, each descriptor's size read from view+0x110/+0x114:
 *   "UI RenderTarget" (RGBA8, the HUD):   mov eax,[rbx+0x110]; ...; mov eax,[rbx+0x114];
 *                                         (format 0x1c; pattern "ui")
 *   "DefRenderTarget" (RGB10A2, composite): mov edx,[rbx+0x114]; mov eax,[rbx+0x110];
 *                                         (format 0x18; pattern "def")
 * Each 6-byte load becomes mov reg, imm32 + nop (B8 / BA <imm32> 90). */

static void imm6(unsigned char *b, unsigned char op, uint32_t v)
{
    int i; b[0] = op; for (i = 0; i < 4; i++) b[1 + i] = (unsigned char)(v >> (8 * i)); b[5] = 0x90;
}

static void scene_ui(void)
{
    unsigned char *ui = find_one("scene_ui", k_ui_pat, PAT_LEN(k_ui_pat)), *def = find_one("scene_ui", k_def_pat, PAT_LEN(k_def_pat)), b[6];
    int ok = 1;
    if (!ui || !def) return;
    imm6(b, 0xB8, g_ui_w); ok &= write_code("scene_ui", ui, b, 6);         /* UI: mov eax, W */
    imm6(b, 0xB8, g_ui_h); ok &= write_code("scene_ui", ui + 10, b, 6);    /* UI: mov eax, H */
    imm6(b, 0xBA, g_ui_h); ok &= write_code("scene_ui", def, b, 6);        /* Def: mov edx, H */
    imm6(b, 0xB8, g_ui_w); ok &= write_code("scene_ui", def + 6, b, 6);    /* Def: mov eax, W */
    if (ok) {
        char l[80], *p = s_cat(l, "scene_ui: UI and Def targets set to "); p = u_dec(p, g_ui_w); p = s_cat(p, "x"); u_dec(p, g_ui_h);
        log_line(l);
    }
}

#ifdef SEK_ENGINE
#include "sek_engine.h"   /* struct sek_host, void sek_engine_init(const struct sek_host *) */
static void engine_init(void)
{
    static struct sek_host h;
    static char ini[MAX_PATH + 32];
    s_cat(s_cat(ini, g_dir), "steam_stub.ini");
    h.log = log_line; h.find = find_one; h.write = write_code; h.ini = ini; h.dir = g_dir;
    sek_engine_init(&h);
}
static void engine_early(void)   /* from DllMain; does nothing unless [engine] aff_cpus (or aff_log=2) is set */
{
    static char ini[MAX_PATH + 32];
    s_cat(s_cat(ini, g_dir), "steam_stub.ini");
    sek_engine_early(ini);
}
#endif

#ifdef SEK_SECOND
#include "sek_second.h"   /* void sek_second_init(log, find, dir) */
#endif

#ifdef SEK_INPUT
#include "sek_input.h"   /* [input] pad_only (keyboard/mouse the player did not make kept from the game) */
#endif

#ifdef SEK_FIX
#include "sek_fix.h"   /* fixes for the game's own faults, [fix] in steam_stub.ini */
#endif

#ifdef SEK_EXIT
#include "sek_exit.h"   /* how the process ended ([stub] exit_log, log only) */
#endif

/* ---- exported flat API (the names sekiro.exe imports, plus a few common ones) ---- */
static void log_export(const char *name) { if (g_log) { char l[96], *p = s_cat(l, "export "); s_cat(p, name); log_line(l); } }
#define EXPORT __declspec(dllexport)

EXPORT int SteamAPI_Init(void)
{
    static int done;
    log_export("SteamAPI_Init");
    if (!done) { done = 1; save_transfer(); if (g_fill) fill_screen(); if (g_fill && g_fill_ui) fill_ui_install(); if (g_scene_w) scene_size(); if (g_scene_w && g_ui_w) scene_ui();
#ifdef SEK_EXIT
        sek_exit_init(g_logf, g_dir);
#endif
#ifdef SEK_ENGINE
        engine_init();
#endif
#ifdef SEK_FIX
        sek_fix_init(log_line, find_one, write_code, g_dir);
#endif
#ifdef SEK_INPUT
        sek_input_init(log_line, find_one, g_dir);   /* the Controls Guide icons ([input] prompts=) */
#endif
#ifdef SEK_SECOND
        sek_second_init(log_line, find_one, write_code, g_dir);   /* the second-screen reader (off unless SEK_SECOND names a file) */
#endif
    }
    return 1;
}
EXPORT int SteamAPI_InitSafe(void) { log_export("SteamAPI_InitSafe"); return 1; }
EXPORT int SteamAPI_RestartAppIfNecessary(uint32_t app) { (void)app; log_export("SteamAPI_RestartAppIfNecessary"); return 0; }
EXPORT void SteamAPI_Shutdown(void) { log_export("SteamAPI_Shutdown"); if (g_logf != INVALID_HANDLE_VALUE) FlushFileBuffers(g_logf); }
EXPORT void SteamAPI_RunCallbacks(void) { }
EXPORT void SteamAPI_RegisterCallback(void *cb, int id) { (void)cb; (void)id; log_export("SteamAPI_RegisterCallback"); }
EXPORT void SteamAPI_UnregisterCallback(void *cb) { (void)cb; }
EXPORT void SteamAPI_RegisterCallResult(void *cb, uint64_t call) { (void)cb; (void)call; log_export("SteamAPI_RegisterCallResult"); }
EXPORT void SteamAPI_UnregisterCallResult(void *cb, uint64_t call) { (void)cb; (void)call; }
EXPORT int32_t SteamAPI_GetHSteamUser(void) { return 1; }
EXPORT int32_t SteamAPI_GetHSteamPipe(void) { return 1; }
EXPORT int SteamAPI_IsSteamRunning(void) { return 1; }
EXPORT void *SteamClient(void) { log_export("SteamClient"); return obj_of("SteamClient012"); }
EXPORT void *SteamUser(void) { log_export("SteamUser"); return obj_of("SteamUser016"); }
EXPORT void *SteamFriends(void) { log_export("SteamFriends"); return obj_of("SteamFriends013"); }
EXPORT void *SteamUtils(void) { log_export("SteamUtils"); return obj_of("SteamUtils005"); }
EXPORT void *SteamMatchmaking(void) { log_export("SteamMatchmaking"); return obj_of("SteamMatchMaking009"); }
EXPORT void *SteamUserStats(void) { log_export("SteamUserStats"); return obj_of("STEAMUSERSTATS_INTERFACE_VERSION011"); }
EXPORT void *SteamApps(void) { log_export("SteamApps"); return obj_of("STEAMAPPS_INTERFACE_VERSION005"); }
EXPORT void *SteamNetworking(void) { log_export("SteamNetworking"); return obj_of("SteamNetworking005"); }
EXPORT void *SteamRemoteStorage(void) { log_export("SteamRemoteStorage"); return &g_null_obj; }
EXPORT void *SteamScreenshots(void) { return &g_null_obj; }
EXPORT void *SteamHTTP(void) { return &g_null_obj; }
EXPORT void *SteamMatchmakingServers(void) { return &g_null_obj; }

BOOL WINAPI DllMain(HINSTANCE inst, DWORD reason, LPVOID reserved)
{
    (void)reserved;
    if (reason == DLL_PROCESS_ATTACH) {
        DisableThreadLibraryCalls(inst);
        load_settings(inst);
        build_vtables();
#ifdef SEK_ENGINE
        engine_early();
#endif
    } else if (reason == DLL_PROCESS_DETACH) {
#ifdef SEK_EXIT
        sek_exit_detach(reserved);
#endif
        if (g_logf != INVALID_HANDLE_VALUE) { CloseHandle(g_logf); g_logf = INVALID_HANDLE_VALUE; }
    }
    return TRUE;
}
