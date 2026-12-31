@echo off
rem Install Godot MCP into a Godot project (Windows).
rem Usage: install_mcp.bat C:\path\to\your-godot-project
set TARGET=%~1
if "%TARGET%"=="" set TARGET=.
if not exist "%TARGET%\project.godot" (
  echo Error: %TARGET%\project.godot not found.
  exit /b 1
)
xcopy /E /I /Y "%~dp0addons\godot_mcp" "%TARGET%\addons\godot_mcp" >nul
copy /Y "%~dp0mcp.json" "%TARGET%\mcp.json" >nul 2>&1
if not exist "%TARGET%\.cursor" mkdir "%TARGET%\.cursor"
copy /Y "%~dp0.cursor\mcp.json" "%TARGET%\.cursor\mcp.json" >nul 2>&1
echo Done! Open the project in Godot, then enable the plugin:
echo Project - Project Settings - Plugins - Godot MCP Bridge - Enable
