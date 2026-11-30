@echo off
rem 双击我：释放被占用的 8080 端口
powershell -NoProfile -ExecutionPolicy Bypass -File "%~dp0free-8080.ps1"
echo.
pause
