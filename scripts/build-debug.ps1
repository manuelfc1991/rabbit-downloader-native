param(
    [ValidateSet("play", "github")]
    [string]$Flavor = "github"
)

$ErrorActionPreference = "Stop"

$task = if ($Flavor -eq "play") { ":app:assemblePlayDebug" } else { ":app:assembleGithubDebug" }
Write-Host "Running $task"
./gradlew.bat $task --stacktrace
