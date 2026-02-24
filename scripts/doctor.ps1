$ErrorActionPreference = "Stop"

Write-Host "== Toolchain =="
if (Get-Command java -ErrorAction SilentlyContinue) {
    java -version
} else {
    Write-Error "java not found in PATH"
}

if (Test-Path "./gradlew.bat") {
    Write-Host "gradle wrapper: OK"
} else {
    Write-Error "gradlew.bat missing"
}

Write-Host "== Android env =="
Write-Host "ANDROID_HOME=$env:ANDROID_HOME"
Write-Host "ANDROID_SDK_ROOT=$env:ANDROID_SDK_ROOT"

Write-Host "== Flavor compile tasks =="
./gradlew.bat :app:tasks --all | Select-String -Pattern "compilePlayDebugKotlin|compileGithubDebugKotlin" | ForEach-Object { $_.Line }
