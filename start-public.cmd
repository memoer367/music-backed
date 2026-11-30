@echo off
chcp 65001 >nul
title 音乐网站 - 发布到公网
powershell -NoProfile -ExecutionPolicy Bypass -File "%~dp0start-public.ps1"
echo.
echo 脚本已退出（按任意键关闭窗口）
pause
