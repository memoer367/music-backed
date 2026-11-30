# 释放 8080 端口：找出占用它的进程并结束
# 用法：双击 free-8080.cmd，或在 PowerShell 里：
#   powershell -NoProfile -ExecutionPolicy Bypass -File .\free-8080.ps1
# 只结束监听 8080 的进程，不会动 IntelliJ IDEA 本身。

$ErrorActionPreference = 'SilentlyContinue'

$listeners = Get-NetTCPConnection -LocalPort 8080 -State Listen
if (-not $listeners) {
    Write-Host '8080 现在是空闲的，可以直接启动后端。' -ForegroundColor Green
    exit 0
}

foreach ($l in $listeners) {
    $p = $l.OwningProcess
    $proc = Get-Process -Id $p
    $name = if ($proc) { $proc.ProcessName } else { '未知进程' }
    Write-Host ("占用 8080 的进程：PID {0} ({1})，正在结束..." -f $p, $name) -ForegroundColor Yellow
    Stop-Process -Id $p -Force
}

Start-Sleep -Seconds 2

$still = Get-NetTCPConnection -LocalPort 8080 -State Listen
if ($still) {
    Write-Host '端口还占着，可能被权限更高的进程持有，请用管理员身份重跑。' -ForegroundColor Red
    exit 1
}

Write-Host '8080 已释放，现在可以启动了。' -ForegroundColor Green