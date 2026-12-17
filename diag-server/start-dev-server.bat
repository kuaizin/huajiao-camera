@echo off
chcp 65001 >nul
title Animation Disc Camera - Dev Server
cd /d "%~dp0"

REM IMPORTANT: this file MUST stay pure ASCII.
REM cmd.exe parses .bat files using the system ANSI code page (GBK/936 on Chinese
REM Windows). UTF-8 Chinese bytes get misread as command separators and even
REM swallow the command at the start of the line.
REM "chcp 65001" only changes console OUTPUT encoding - it does NOT change how
REM cmd READS the .bat file. So all Chinese messages live in start-server.js
REM (node reads/writes UTF-8 correctly) and this file stays ASCII-only.

where node >nul 2>nul
if errorlevel 1 (
    echo.
    echo   [ERROR] node command not found.
    echo   Please install Node.js first: https://nodejs.org
    echo.
    pause
    exit /b 1
)

node "%~dp0start-server.js"

echo.
pause
