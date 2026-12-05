param([switch]$Offline, [string]$Repository)

$ErrorActionPreference = 'Stop'
Push-Location (Join-Path $PSScriptRoot '..')
try {
    $arguments = @('-B', '-ntp')
    if ($Offline) { $arguments += '-o' }
    if ($Repository) { $arguments += "-Dmaven.repo.local=$Repository" }
    & .\mvnw.cmd @arguments clean verify
    if ($LASTEXITCODE) { exit $LASTEXITCODE }
    $java = if ($env:JAVA_HOME) { Join-Path $env:JAVA_HOME 'bin/java.exe' } else { 'java' }
    & $java '-Xmx512m' -jar .\target\voiceguard-0.1.0.jar '--voiceguard.evaluate=true'
    exit $LASTEXITCODE
} finally {
    Pop-Location
}
