@echo off
rem Start the upstream Modly FastAPI backend reachable from your phone (LAN).
rem Usage: scripts\run-modly-backend-lan.bat [path-to-modly-clone]
setlocal
set "MODLY_DIR=%~1"
if "%MODLY_DIR%"=="" set "MODLY_DIR=%~dp0..\modly"
set "API_DIR=%MODLY_DIR%\api"

if not exist "%API_DIR%\main.py" (
  echo Modly clone not found at %API_DIR%
  echo Clone it first: git clone https://github.com/lightningpixel/modly.git "%MODLY_DIR%"
  exit /b 1
)

cd /d "%API_DIR%"
if not exist .venv\Scripts\activate.bat (
  echo Creating venv and installing backend requirements ^(one time^)...
  python -m venv .venv
  call .venv\Scripts\activate.bat
  pip install -r requirements.txt
) else (
  call .venv\Scripts\activate.bat
)

echo.
echo Modly backend starting on 0.0.0.0:8765
echo On your phone ^(same Wi-Fi^): Settings -^> Backend base URL -^> http://^<THIS-PC-LAN-IP^>:8765
echo Run "ipconfig" to find this PC's IPv4 address.
echo.
uvicorn main:app --host 0.0.0.0 --port 8765
