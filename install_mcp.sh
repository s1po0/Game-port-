#!/usr/bin/env bash
# Install Godot MCP into any Godot 4.8 project folder.
# Usage:
#   ./install_mcp.sh /path/to/your-godot-project
# Copies addons/godot_mcp (in-editor MCP bridge plugin), the MCP client
# configs (mcp.json, .cursor/mcp.json) and enables the plugin in
# project.godot. After that, any MCP-capable AI (Claude Code, Cursor...)
# on this PC can work on that project.
set -euo pipefail

TARGET="${1:-.}"
SRC="$(cd "$(dirname "$0")" && pwd)"

if [ ! -f "$TARGET/project.godot" ]; then
  echo "Error: '$TARGET/project.godot' not found. Point this script at a Godot project folder."
  exit 1
fi
if [ ! -d "$SRC/addons/godot_mcp" ]; then
  echo "Error: addons/godot_mcp not found next to this script ($SRC)."
  exit 1
fi

mkdir -p "$TARGET/addons" "$TARGET/.cursor"
cp -R "$SRC/addons/godot_mcp" "$TARGET/addons/"
[ -f "$SRC/mcp.json" ] && cp -n "$SRC/mcp.json" "$TARGET/mcp.json" || true
[ -f "$SRC/.cursor/mcp.json" ] && cp -n "$SRC/.cursor/mcp.json" "$TARGET/.cursor/mcp.json" || true

python3 - "$TARGET/project.godot" <<'PY'
import pathlib, sys
p = pathlib.Path(sys.argv[1]); t = p.read_text()
line = 'enabled=PackedStringArray("res://addons/godot_mcp/plugin.cfg")'
if "addons/godot_mcp/plugin.cfg" not in t:
    if "[editor_plugins]" in t:
        t = t.replace("[editor_plugins]", "[editor_plugins]\n\n" + line, 1)
    else:
        t = t.rstrip() + "\n\n[editor_plugins]\n\n" + line + "\n"
    p.write_text(t)
print("plugin enabled in", p)
PY

echo ""
echo "Done! Godot MCP is now inside: $TARGET"
echo "Next: open the project in Godot 4.8 (plugin enables automatically),"
echo "then connect your AI client (Claude Code / Cursor / Cline)."
echo "Node MCP server:  npm install  +  npx -y @coding-solo/godot-mcp"
echo "In-editor bridge server binary: https://github.com/zeegzoog/godot-mcp/releases"
