param(
  [string]$Branch = 'deploy',
  [string]$Message = 'cloud init fix',
  [string]$FileList = ''
)
$ErrorActionPreference = 'Stop'
$repoRoot = 'C:\Users\memo9\IdeaProjects\music-backed'
Set-Location $repoRoot
$Files = $FileList -split ',' | Where-Object { $_.Trim() -ne '' } | ForEach-Object { $_.Trim() }
if ($Files.Count -eq 0) { throw '没有要推送的文件' }

$in = "protocol=https`nhost=github.com`n`n"
$tok = ($in | git credential fill 2>&1 | Where-Object { $_ -match '^password=' }) -replace '^password=',''
$api = 'https://api.github.com/repos/memoer367/music-backed'
$tmp = Join-Path $env:TEMP 'ghpush'
New-Item -ItemType Directory -Force -Path $tmp | Out-Null
$utf8 = New-Object System.Text.UTF8Encoding($false)

# 1) 取分支当前提交
$refFile = Join-Path $tmp 'ref.json'
$code = & curl.exe -s -o $refFile -w '%{http_code}' -H "Authorization: Bearer $tok" -H 'Accept: application/vnd.github+json' "$api/git/ref/heads/$Branch" --max-time 60
Write-Output "GET ref -> HTTP $code"
$ref = Get-Content $refFile -Raw -Encoding utf8 | ConvertFrom-Json
$parentSha = [string]$ref.object.sha
if (-not $parentSha) { throw "拿不到分支 $Branch 的提交 sha" }
Write-Output "分支 $Branch 当前提交 = $parentSha"

# 2) 取 tree
$commitFile = Join-Path $tmp 'commitinfo.json'
$code = & curl.exe -s -o $commitFile -w '%{http_code}' -H "Authorization: Bearer $tok" -H 'Accept: application/vnd.github+json' "$api/git/commits/$parentSha" --max-time 60
$ci = Get-Content $commitFile -Raw -Encoding utf8 | ConvertFrom-Json
$baseTree = [string]$ci.tree.sha
Write-Output "GET commit -> HTTP $code, base tree = $baseTree"

# 3) 逐文件上传 blob
$entries = New-Object System.Collections.ArrayList
foreach ($f in $Files) {
  $abs = Join-Path $repoRoot $f
  if (-not (Test-Path $abs)) { throw "文件不存在: $f" }
  $b64 = [Convert]::ToBase64String([System.IO.File]::ReadAllBytes($abs))
  $bodyFile = Join-Path $tmp 'blobby.json'
  [System.IO.File]::WriteAllText($bodyFile, (@{ content = $b64; encoding = 'base64' } | ConvertTo-Json -Compress), $utf8)
  $blobFile = Join-Path $tmp 'blobresp.json'
  $code = & curl.exe -s -o $blobFile -w '%{http_code}' -X POST "$api/git/blobs" -H "Authorization: Bearer $tok" -H 'Accept: application/vnd.github+json' -H 'Content-Type: application/json' --data-binary "@$bodyFile" --max-time 120
  $blob = Get-Content $blobFile -Raw -Encoding utf8 | ConvertFrom-Json
  if ($code -notmatch '^2') { throw "上传 blob 失败 HTTP $code : $($blob.message)" }
  Write-Output ("  blob {0} = {1} ({2} B)" -f $f, $blob.sha.Substring(0,8), (Get-Item $abs).Length)
  $null = $entries.Add(@{ path = ($f -replace '\\','/'); mode = '100644'; type = 'blob'; sha = $blob.sha })
}

# 4) 建新 tree
$treeBody = Join-Path $tmp 'treebody.json'
[System.IO.File]::WriteAllText($treeBody, (@{ base_tree = $baseTree; tree = @($entries) } | ConvertTo-Json -Compress -Depth 6), $utf8)
$treeResp = Join-Path $tmp 'treeresp.json'
$code = & curl.exe -s -o $treeResp -w '%{http_code}' -X POST "$api/git/trees" -H "Authorization: Bearer $tok" -H 'Accept: application/vnd.github+json' -H 'Content-Type: application/json' --data-binary "@$treeBody" --max-time 120
$tree = Get-Content $treeResp -Raw -Encoding utf8 | ConvertFrom-Json
if ($code -notmatch '^2') { throw "建 tree 失败 HTTP $code : $($tree.message)" }
Write-Output "新 tree = $($tree.sha)"

# 5) 建新提交
$cBody = Join-Path $tmp 'commitbody.json'
[System.IO.File]::WriteAllText($cBody, (@{ message = $Message; tree = $tree.sha; parents = @($parentSha) } | ConvertTo-Json -Compress), $utf8)
$cResp = Join-Path $tmp 'commitresp.json'
$code = & curl.exe -s -o $cResp -w '%{http_code}' -X POST "$api/git/commits" -H "Authorization: Bearer $tok" -H 'Accept: application/vnd.github+json' -H 'Content-Type: application/json' --data-binary "@$cBody" --max-time 120
$newCommit = Get-Content $cResp -Raw -Encoding utf8 | ConvertFrom-Json
if ($code -notmatch '^2') { throw "建提交失败 HTTP $code : $($newCommit.message)" }
Write-Output "新提交 = $($newCommit.sha)"

# 6) 移动分支
$rBody = Join-Path $tmp 'refbody.json'
[System.IO.File]::WriteAllText($rBody, (@{ sha = $newCommit.sha; force = $true } | ConvertTo-Json -Compress), $utf8)
$rResp = Join-Path $tmp 'refresp.json'
$code = & curl.exe -s -o $rResp -w '%{http_code}' -X PATCH "$api/git/refs/heads/$Branch" -H "Authorization: Bearer $tok" -H 'Accept: application/vnd.github+json' -H 'Content-Type: application/json' --data-binary "@$rBody" --max-time 60
Write-Output "PATCH ref -> HTTP $code"
if ($code -notmatch '^2') { throw "移动分支失败 HTTP $code : $((Get-Content $rResp -Raw) )" }
Write-Output "分支 $Branch 已更新 -> $($newCommit.sha)"
$newCommit.sha | Out-File -FilePath (Join-Path $tmp 'newsha.txt') -Encoding ascii
