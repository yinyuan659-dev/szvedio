# 新电脑一键装环境：建目录链接 + 下载运行环境压缩包 + 校验 + 解压到原来的路径。
# 用法（在克隆下来的仓库里，PowerShell）：
#   powershell -ExecutionPolicy Bypass -File env\setup-env.ps1                 全部
#   powershell -ExecutionPolicy Bypass -File env\setup-env.ps1 -Only pc-libs    只装某几个组件（名字见 env\manifest.json）
#   ... -SkipLinks      不建目录链接        ... -SkipDownload   压缩包已经在 -Cache 目录里，不下载
#   ... -Force          目标目录已存在也覆盖解压   ... -SetEnv   顺便设 JAVA_HOME 并把 jdk17\bin、node 加进当前用户的 PATH
# 前提：这台电脑要有 E 盘（工程和脚本里写的都是 E:\ 开头的绝对路径）；已装 Git；仓库是私有的话，git 要已经登录过能拉这个仓库。
# 装不了的（要手工）：VS 2022 和 Windows SDK，见本脚本最后打印的说明。
param(
    [string]$Tag = 'env-20261205',
    [string]$Repo = 'yinyuan659-dev/szvedio',
    [string]$Cache = '',
    [string[]]$Only = @(),
    [switch]$SkipLinks,
    [switch]$SkipDownload,
    [switch]$Force,
    [switch]$SetEnv
)
$ErrorActionPreference = 'Stop'
$ProgressPreference = 'SilentlyContinue'
$EnvDir = Split-Path -Parent $MyInvocation.MyCommand.Path
$Root = Split-Path -Parent $EnvDir
$SevenZ = Join-Path $EnvDir 'bin\7z.exe'
if (-not $Cache) { $Cache = Join-Path (Split-Path -Parent $Root) 'szvedio-env' }
if (-not (Test-Path 'E:\')) { throw '这台电脑没有 E 盘。工程和脚本里的路径都是 E:\ 开头的，先准备一个 E 盘（或用 subst 把某个目录映射成 E:）再运行。' }
$Manifest = Get-Content (Join-Path $EnvDir 'manifest.json') -Raw -Encoding UTF8 | ConvertFrom-Json

function Say($s, $c = 'Gray') { Write-Host $s -ForegroundColor $c }

# ---------- 1. 目录链接：原来的路径 -> 仓库里的目录（脚本、文档里写的老路径照样能用） ----------
$Links = [ordered]@{
    'E:\sb\ios-android\yql-android'                = 'android\yql-android'
    'E:\sb\ios-android\jfhcs'                      = 'android\jfhcs'
    'E:\sb\ios-android\srtapp'                     = 'android\srtapp'
    'E:\sb\ios-android\android-otg'                = 'android\android-otg'
    'E:\sb\ios-android\test-android'               = 'android\test-android'
    'E:\javafx\Acard\aic\Aifs'                     = 'pc\Aifs'
    'E:\javafx\Acard\aic\aifs-pc-otg'              = 'pc\aifs-pc-otg'
    'E:\javafx\Acard\aic\ai-device-control-demo'   = 'server\ai-device-control-demo'
    'E:\javafx\Acard\aic\admin-panel'              = 'server\admin-panel'
    'E:\javafx\Acard\aic\agent-panel'              = 'server\agent-panel'
    'E:\javafx\Acard\aic\deploy'                   = 'server\deploy'
    'E:\javafx\Acard\aic\文档\srs-deploy-tool'     = 'tools\节点部署工具'
    'E:\yql\安卓打包工具'                          = 'tools\安卓打包工具'
    'E:\jfh\tools\安卓签名'                        = 'tools\安卓签名'
    'E:\yql\修改日志'                              = 'docs\修改日志'
}
if (-not $SkipLinks) {
    Say '== 1. 建目录链接 ==' 'Cyan'
    foreach ($link in $Links.Keys) {
        $target = Join-Path $Root $Links[$link]
        if (-not (Test-Path -LiteralPath $target)) { Say "  跳过（仓库里没有 $($Links[$link])）: $link" 'Yellow'; continue }
        if ($target.TrimEnd('\') -ieq $link.TrimEnd('\')) { Say "  本来就在这个位置: $link"; continue }
        if (Test-Path -LiteralPath $link) {
            $it = Get-Item -LiteralPath $link -Force
            if ($it.Attributes -band [IO.FileAttributes]::ReparsePoint) { Say "  已有链接: $link" } else { Say "  已有同名目录，不动（要用链接请先把它挪走）: $link" 'Yellow' }
            continue
        }
        $parent = Split-Path -Parent $link
        if (-not (Test-Path -LiteralPath $parent)) { New-Item -ItemType Directory -Path $parent -Force | Out-Null }
        New-Item -ItemType Junction -Path $link -Target $target | Out-Null
        Say "  $link  ->  $target" 'Green'
    }
}

# ---------- 2. 下载 + 校验 + 解压 ----------
function Get-GitToken {
    $in = "protocol=https`nhost=github.com`npath=$Repo.git`n`n"
    $out = $in | & git credential fill 2>$null
    foreach ($l in $out) { if ($l -like 'password=*') { return $l.Substring(9) } }
    return $null
}
$AssetUrls = $null
function Get-Part($name, $dest) {
    $direct = "https://github.com/$Repo/releases/download/$Tag/$name"
    & curl.exe -L -f -s -S --retry 5 --retry-delay 3 -C - -o $dest $direct 2>$null
    if ($LASTEXITCODE -eq 0) { return }
    # 直接下不到 = 仓库是私有的：用 git 已经存的登录信息走接口下载
    $token = Get-GitToken
    if (-not $token) { throw "下载 $name 失败，而且拿不到 git 的登录信息（先在这台电脑上 git clone 一次这个仓库，或者手工把压缩包放到 $Cache 再加 -SkipDownload）" }
    $cfg = [IO.Path]::GetTempFileName()
    try {
        Set-Content -LiteralPath $cfg -Encoding ASCII -Value "header = `"Authorization: Bearer $token`"`nheader = `"X-GitHub-Api-Version: 2022-11-28`""
        if (-not $script:AssetUrls) {
            $json = & curl.exe -s -S -f -K $cfg -H 'Accept: application/vnd.github+json' "https://api.github.com/repos/$Repo/releases/tags/$Tag"
            if ($LASTEXITCODE -ne 0) { throw "读不到发布 $Tag（没有权限，或者这个发布不存在）" }
            $script:AssetUrls = @{}
            foreach ($a in (($json -join "`n") | ConvertFrom-Json).assets) { $script:AssetUrls[$a.name] = $a.url }
        }
        if (-not $script:AssetUrls.ContainsKey($name)) { throw "发布 $Tag 里没有 $name" }
        & curl.exe -L -f -s -S --retry 5 --retry-delay 3 -C - -K $cfg -H 'Accept: application/octet-stream' -o $dest $script:AssetUrls[$name]
        if ($LASTEXITCODE -ne 0) { throw "下载 $name 失败（curl 返回 $LASTEXITCODE）" }
    } finally { Remove-Item -LiteralPath $cfg -Force -ErrorAction SilentlyContinue }
}

Say '== 2. 运行环境 ==' 'Cyan'
New-Item -ItemType Directory -Path $Cache -Force | Out-Null
$done = @(); $skipped = @()
foreach ($p in $Manifest.components.PSObject.Properties) {
    $name = $p.Name; $c = $p.Value
    if ($Only.Count -and ($Only -notcontains $name)) { continue }
    $exists = @($c.paths | Where-Object { Test-Path -LiteralPath (Join-Path $c.extractTo $_) })
    if ($exists.Count -eq $c.paths.Count -and -not $Force) { Say "  [$name] 目标已经都在，跳过（要重装加 -Force）: $($c.title)"; $skipped += $name; continue }
    if ($name -eq 'pc-redist' -and -not (Test-Path -LiteralPath 'E:\javafx\Acard\aic\Aifs')) { Say "  [$name] 先要有 E:\javafx\Acard\aic\Aifs（第 1 步的链接），跳过" 'Yellow'; $skipped += $name; continue }
    Say "  [$name] $($c.title)" 'White'
    foreach ($part in $c.parts) {
        $f = Join-Path $Cache $part.name
        $ok = (Test-Path -LiteralPath $f) -and ((Get-Item -LiteralPath $f).Length -eq $part.bytes) -and ((Get-FileHash -LiteralPath $f -Algorithm SHA256).Hash -ieq $part.sha256)
        if (-not $ok) {
            if ($SkipDownload) { throw "$f 不存在或校验不对（去掉 -SkipDownload 让脚本下载）" }
            Say "      下载 $($part.name)（$([math]::Round($part.bytes / 1MB)) MB）…"
            Get-Part $part.name $f
            if ((Get-FileHash -LiteralPath $f -Algorithm SHA256).Hash -ine $part.sha256) { Remove-Item -LiteralPath $f -Force; throw "$($part.name) 下载后校验不对，已删除，重新运行脚本再下一次" }
        }
        Say "      $($part.name) 校验通过"
    }
    New-Item -ItemType Directory -Path $c.extractTo -Force | Out-Null
    $first = Join-Path $Cache $c.parts[0].name
    $mode = if ($Force) { '-aoa' } else { '-aos' }
    & $SevenZ x $first "-o$($c.extractTo)" $mode -y -bso0 -bsp0
    if ($LASTEXITCODE -ne 0) { throw "[$name] 解压失败（7z 返回 $LASTEXITCODE）" }
    Say "      已解压到 $($c.extractTo)\$($c.paths -join '、')" 'Green'
    $done += $name
}

# ---------- 3. 环境变量（可选） ----------
if ($SetEnv) {
    Say '== 3. 环境变量（当前用户） ==' 'Cyan'
    [Environment]::SetEnvironmentVariable('JAVA_HOME', 'E:\game\tools\jdk17', 'User')
    $path = [Environment]::GetEnvironmentVariable('Path', 'User'); if (-not $path) { $path = '' }
    foreach ($d in 'E:\game\tools\jdk17\bin', 'E:\game\tools\node') {
        if (($path -split ';') -notcontains $d) { $path = ($path.TrimEnd(';') + ';' + $d).TrimStart(';') }
    }
    [Environment]::SetEnvironmentVariable('Path', $path, 'User')
    Say '  JAVA_HOME=E:\game\tools\jdk17；PATH 加了 jdk17\bin、node（新开的窗口生效）' 'Green'
}

Say ''
Say "完成：装了 $($done.Count) 个组件（$($done -join ', ')），跳过 $($skipped.Count) 个。压缩包留在 $Cache，确认没问题后可以删。" 'Green'
Say ''
Say '还要手工做的：' 'Yellow'
Say '  1. VS 2022（PC 端编译用）：下载 vs_community.exe 后运行'
Say "       vs_community.exe --installPath E:\soft\vs\Community --config `"$EnvDir\vs2022.vsconfig`""
Say '     装到 E:\soft\vs\Community 是因为 pack.bat 和编译脚本里写的是这个位置。'
Say '  2. 服务器密码不在仓库里：把 deploy_pass.txt 放到 server\deploy\，servers-secret.md 自己保管。'
Say '  3. PC 编译和打包的步骤看 docs\PC-Qt打包环境说明-给那边AI.md；Qt Creator 没带，要用就自己装。'
Say '  4. 安卓的 Gradle 和依赖缓存已经带了（E:\game\tools\gradle-home，按 jfhcs 打过一次包的内容），别的工程缺的依赖第一次打包时会联网补；Go 第一次编 netdiag 会联网下模块。'
