$ErrorActionPreference = 'Continue'
$root      = $PSScriptRoot
$urlFile   = Join-Path $root 'public-url.txt'
$keyPath   = Join-Path $env:USERPROFILE '.ssh\serveo_key'
$subdomain = 'chenzhiwen-music'                       # 固定子域名 → https://chenzhiwen-music.serveo.net
$fixedUrl  = "https://$subdomain.serveo.net"
$port      = 8080

function Test-Port([int]$p) {
    return [bool](Get-NetTCPConnection -LocalPort $p -State Listen -ErrorAction SilentlyContinue)
}

# ---------- 1) 后端没跑就起一个 ----------
if (-not (Test-Port $port)) {
    Write-Host "[1/2] 8080 上没有程序，正在启动后端（会弹一个新窗口，不要关它）..." -ForegroundColor Yellow
    $mvn = 'C:\Program Files\JetBrains\IntelliJ IDEA 2024.3.1.1\plugins\maven\lib\maven3\bin\mvn.cmd'
    if (-not (Test-Path $mvn)) {
        $mvn = (Get-ChildItem 'C:\Program Files\JetBrains' -Directory -ErrorAction SilentlyContinue |
                ForEach-Object { Join-Path $_.FullName 'plugins\maven\lib\maven3\bin\mvn.cmd' } |
                Where-Object { Test-Path $_ } | Select-Object -First 1)
    }
    if (-not $mvn -or -not (Test-Path $mvn)) {
        Write-Host "没找到 Maven，请在 IDEA 里启动后端，再重跑本脚本。" -ForegroundColor Red
        exit 1
    }
    Start-Process -FilePath 'powershell' -ArgumentList @(
        '-NoProfile', '-ExecutionPolicy', 'Bypass', '-NoExit',
        '-Command', "`$env:JAVA_HOME='C:\Program Files\Java\jdk-23'; & '$mvn' -o spring-boot:run"
    ) -WorkingDirectory $root
    for ($i = 0; $i -lt 60; $i++) {
        if (Test-Port $port) { break }
        Start-Sleep -Seconds 2
    }
    if (-not (Test-Port $port)) {
        Write-Host "后端 60 秒内没起来，看那个新窗口里的报错。" -ForegroundColor Red
        exit 1
    }
}
Write-Host "[1/2] 后端已在 8080 运行。" -ForegroundColor Green
Write-Host "[2/2] 正在开公网隧道（关掉本窗口 = 停止对外发布）" -ForegroundColor Cyan
Write-Host ""

$commonSsh = @('-T', '-o', 'StrictHostKeyChecking=no', '-o', 'ServerAliveInterval=30', '-o', 'ConnectTimeout=15')

# 隧道方案，按顺序尝试：① serveo 固定子域名  ② localhost.run（临时地址，兜底用）
$providers = @(
    @{ Name = 'serveo（固定域名）'; Args = @('-i', $keyPath) + $commonSsh + @('serveo.net', '-R', "${subdomain}:80:localhost:$port") },
    @{ Name = 'localhost.run（备用）'; Args = $commonSsh + @('-R', "80:localhost:$port", 'nokey@localhost.run') }
)

function Show-Line([string]$line) {
    Write-Host $line
    if ($line -match 'console\.serveo\.net') {
        $m = [regex]::Match($line, 'https://console\.serveo\.net/(ssh/keys|settings)\S*')
        if ($m.Success) {
            Write-Host ""
            Write-Host "  ⚠ serveo 还没登记本机 SSH 公钥，所以现在只能拿临时地址。" -ForegroundColor Yellow
            Write-Host "    用浏览器打开下面这个地址，Google/GitHub 登录一次（只需一次）：" -ForegroundColor Yellow
            Write-Host "    $($m.Value)" -ForegroundColor Cyan
            Write-Host "    登记完关掉脚本重开，地址就固定成 $fixedUrl" -ForegroundColor Yellow
            Write-Host ""
            Set-Content -Path (Join-Path $root 'serveo-register.txt') -Value $m.Value -Encoding UTF8
        }
    }
    $u = [regex]::Match($line, 'https://[a-z0-9\-\.]+\.(lhr\.life|serveousercontent\.com|serveo\.net)')
    if ($u.Success -and $line -notmatch 'console\.serveo\.net') {
        $url = $u.Value
        Set-Content -Path $urlFile -Value $url -Encoding UTF8
        Write-Host ""
        Write-Host "  ★ 公网地址：$url" -ForegroundColor Green
        if ($url -ne $fixedUrl) {
            Write-Host "    （这是临时地址，会变；登记公钥后就能固定成 $fixedUrl）" -ForegroundColor DarkYellow
        }
        Write-Host "    发给同学即可，打开就能注册/登录。" -ForegroundColor Green
        Write-Host ""
    }
}

$i = 0
while ($true) {
    $p = $providers[$i % $providers.Count]
    Write-Host "  → 尝试隧道：$($p.Name)" -ForegroundColor DarkCyan
    $started = Get-Date
    # 用 cmd /c 跑：PowerShell 直接调 native 程序时，stderr 行会被包成
    # "System.Management.Automation.RemoteException"，抓不到里面的地址
    $sshExe = Join-Path $env:WINDIR 'System32\OpenSSH\ssh.exe'
    $argLine = ($p.Args | ForEach-Object { if ($_ -match '[\s"]') { '"' + $_ + '"' } else { $_ } }) -join ' '
    & cmd /c "`"$sshExe`" $argLine 2>&1" | ForEach-Object { Show-Line ([string]$_) }
    $alive = ((Get-Date) - $started).TotalSeconds

    if ($alive -lt 45) {
        # 这么快就退出，基本是连不上/被拦，换下一个方案
        $i++
        Write-Host "  （这个方案没通，换下一个）" -ForegroundColor DarkYellow
    } else {
        Write-Host "  （隧道断开，重连同一个方案）" -ForegroundColor DarkYellow
    }
    Start-Sleep -Seconds 5
}