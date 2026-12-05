# Docker 镜像下载脚本 (Windows PowerShell)
# 使用方法：在 PowerShell 中执行 .\download-images-windows.ps1

Write-Host "==========================================" -ForegroundColor Green
Write-Host "Docker 镜像下载脚本" -ForegroundColor Green
Write-Host "==========================================" -ForegroundColor Green
Write-Host ""

# 检查 Docker 是否可用
if (-not (Get-Command docker -ErrorAction SilentlyContinue)) {
    Write-Host "错误: Docker 未安装或未在 PATH 中" -ForegroundColor Red
    Write-Host "请先安装 Docker Desktop: https://www.docker.com/products/docker-desktop" -ForegroundColor Yellow
    exit 1
}

# 检查 Docker 是否运行
try {
    docker info | Out-Null
} catch {
    Write-Host "错误: Docker 未运行，请启动 Docker Desktop" -ForegroundColor Red
    exit 1
}

Write-Host "Docker 已就绪，开始下载镜像..." -ForegroundColor Green
Write-Host ""

# 设置保存目录
$saveDir = "D:\soft\dcokcer"
if (-not (Test-Path $saveDir)) {
    New-Item -ItemType Directory -Path $saveDir -Force | Out-Null
    Write-Host "创建目录: $saveDir" -ForegroundColor Yellow
}

Set-Location $saveDir

# 镜像列表
$images = @(
    "mysql:8.0",
    "redis:7-alpine",
    "mongo:7.0",
    "nginx:alpine",
    "eclipse-temurin:17-jre-alpine"
)

Write-Host "开始拉取镜像..." -ForegroundColor Cyan
foreach ($image in $images) {
    Write-Host "正在拉取: $image" -ForegroundColor Yellow
    docker pull $image
    if ($LASTEXITCODE -ne 0) {
        Write-Host "错误: 拉取 $image 失败" -ForegroundColor Red
        exit 1
    }
}

Write-Host ""
Write-Host "所有镜像拉取完成，开始保存为 tar 文件..." -ForegroundColor Green
Write-Host ""

# 保存为单个合并文件（推荐）
$outputFile = Join-Path $saveDir "all-images.tar"
Write-Host "正在保存为: $outputFile" -ForegroundColor Yellow
Write-Host "这可能需要几分钟，请耐心等待..." -ForegroundColor Yellow

$imageList = $images -join " "
docker save $imageList -o $outputFile

if ($LASTEXITCODE -eq 0) {
    $fileSize = (Get-Item $outputFile).Length / 1GB
    Write-Host ""
    Write-Host "==========================================" -ForegroundColor Green
    Write-Host "镜像保存成功！" -ForegroundColor Green
    Write-Host "文件位置: $outputFile" -ForegroundColor Green
    Write-Host "文件大小: $([math]::Round($fileSize, 2)) GB" -ForegroundColor Green
    Write-Host "==========================================" -ForegroundColor Green
    Write-Host ""
    Write-Host "下一步: 使用 HexHub 将 all-images.tar 上传到服务器的 /opt/yql/ 目录" -ForegroundColor Cyan
} else {
    Write-Host "错误: 保存镜像失败" -ForegroundColor Red
    exit 1
}
