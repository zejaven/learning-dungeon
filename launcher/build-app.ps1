# One-time (and after-each-change) build of the packaged app the tray launcher
# runs: the visual-runtime jar, the production frontend bundle, and the backend
# bootJar that serves both the API and that bundle.
#
# Usage:  launcher\build-app.ps1

$ErrorActionPreference = 'Stop'
$root = (Resolve-Path (Join-Path $PSScriptRoot '..')).Path

# Build with a JDK 21 even when the machine default is another Java.
. (Join-Path $PSScriptRoot 'find-jdk.ps1')
$jdk = Find-AppJdk $root
if (-not $jdk) { throw 'JDK 21 not found. Install one or set JAVA_HOME to it.' }
$env:JAVA_HOME = $jdk
Write-Host "Using JDK: $jdk" -ForegroundColor DarkGray

try {
    Write-Host 'Building visual-runtime jar and task libraries...' -ForegroundColor Cyan
    & "$root\gradlew.bat" -p "$root" :visual-runtime:jar :task-libs:syncTaskLibs --console=plain
    if ($LASTEXITCODE -ne 0) { throw 'visual-runtime jar or task libraries build failed' }

    Write-Host 'Building frontend bundle (frontend\dist)...' -ForegroundColor Cyan
    Push-Location "$root\frontend"
    try {
        npm install
        if ($LASTEXITCODE -ne 0) { throw 'npm install failed' }
        npm run build
        if ($LASTEXITCODE -ne 0) { throw 'npm run build failed' }
    } finally {
        Pop-Location
    }

    Write-Host 'Building backend bootJar...' -ForegroundColor Cyan
    & "$root\gradlew.bat" -p "$root" :backend:bootJar --console=plain
    if ($LASTEXITCODE -ne 0) { throw 'backend bootJar build failed' }


    $jar = Get-ChildItem "$root\backend\build\libs" -Filter 'backend-*.jar' |
        Where-Object { $_.Name -notlike '*-plain.jar' } |
        Sort-Object LastWriteTime -Descending | Select-Object -First 1

    Write-Host ''
    Write-Host "Build complete. Runnable jar: $($jar.FullName)" -ForegroundColor Green
    Write-Host 'Next: launcher\install-shortcut.ps1 (once), then launch from the icon.' -ForegroundColor Green
    exit 0
} catch {
    Write-Host "BUILD FAILED: $_" -ForegroundColor Red
    exit 1
}
