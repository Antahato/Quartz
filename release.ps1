param(
    [string]$Version = "0.2.0",
    [string]$Notes = "Quartz release",
    [switch]$Publish
)

$ErrorActionPreference = "Stop"
$root = Split-Path -Parent $MyInvocation.MyCommand.Path
$relDir = Join-Path $root "dist\release"
$winDist = Join-Path $root "dist\windows"

Write-Host "=== Quartz Release Builder v$Version ===" -ForegroundColor Cyan

# 1. Stop running Quartz.exe if active
Get-Process -Name "Quartz" -ErrorAction SilentlyContinue | Stop-Process -Force
Start-Sleep -Milliseconds 300

# 2. Build & Test Windows
Write-Host "[1/4] Building Windows Host (Release)..." -ForegroundColor Yellow
dotnet build "$root\windows\Quartz.Windows.csproj" -c Release
if ($LASTEXITCODE -ne 0) { throw "Windows build failed" }

Write-Host "[2/4] Running Windows Protocol & Updater Tests..." -ForegroundColor Yellow
dotnet run --project "$root\windows-tests\Quartz.Tests.csproj"
if ($LASTEXITCODE -ne 0) { throw "Windows tests failed" }

New-Item -ItemType Directory -Force -Path $winDist, $relDir | Out-Null
Copy-Item "$root\windows\bin\Release\net10.0-windows\*" $winDist -Recurse -Force

$winZip = Join-Path $relDir "Quartz-windows.zip"
if (Test-Path $winZip) { Remove-Item $winZip -Force }
Compress-Archive -Path "$winDist\*" -DestinationPath $winZip -Force
Write-Host "Created $winZip" -ForegroundColor Green

# 3. Build Signed Android Release APK
Write-Host "[3/4] Building Signed Android Release APK..." -ForegroundColor Yellow
Push-Location "$root\android"
try {
    .\gradlew.bat assembleRelease --no-daemon
    if ($LASTEXITCODE -ne 0) { throw "Android release build failed" }
} finally {
    Pop-Location
}

$apkSrc = Join-Path $root "android\app\build\outputs\apk\release\app-release.apk"
if (-not (Test-Path $apkSrc)) { throw "Signed APK not found at $apkSrc" }

$apkRel = Join-Path $relDir "Quartz-android.apk"
$apkDist = Join-Path $root "dist\Quartz-release.apk"
Copy-Item $apkSrc $apkRel -Force
Copy-Item $apkSrc $apkDist -Force
Write-Host "Created $apkRel" -ForegroundColor Green

# 4. Optional GitHub Release publish
if ($Publish) {
    Write-Host "[4/4] Publishing v$Version to GitHub Releases (Antahato/Quartz)..." -ForegroundColor Yellow
    $gh = "C:\Users\glaz1\.gemini\config\plugins\github\skills\github\scripts\gh.cmd"
    $env:PSModulePath = ""
    & $gh release create "v$Version" $winZip $apkRel -R Antahato/Quartz --title "Quartz v$Version" --notes $Notes
    if ($LASTEXITCODE -ne 0) { throw "gh release create failed" }
    Write-Host "Published v$Version!" -ForegroundColor Green
} else {
    Write-Host "[4/4] Done (local package only). Pass -Publish to upload to GitHub Releases." -ForegroundColor Cyan
}
