# Steam stub — Bannerlord

Offline stand-in for `steam_api64.dll`. The game asks Steam questions through this DLL; the stub answers with fixed values and does not contact Steam.

## Files

- `steam_stub.c` — main stub (adapted from Sekiro reference; rename `sek_` → `ban_` done, Bannerlord-specific fixes TODO)
- `methods.txt` — Steam API methods the game calls (to be updated after logging Bannerlord's calls)
- `patterns.txt` — code patterns for the stub to patch (to be updated)
- `gen_ifaces.py`, `gen_patterns.py` — generators (same as Sekiro)
- `build.sh` — builds `out/steamstub/steam_api64.dll` with clang-cl + lld-link

## TODO (Phase 3, docs/PLAN.md)

- [ ] Log Bannerlord's Steam calls under Wine, update `methods.txt`
- [ ] Implement `ban_fix_*.c` for Bannerlord (file reading, shadows, swap chain)
- [ ] Test offline boot

## Build

```bash
EXIT_WAIT=1 bash tools/steamstub/build.sh
# → out/steamstub/steam_api64.dll
```
