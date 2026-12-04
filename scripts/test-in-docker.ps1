# Runs the full build (mvn -q clean verify) inside the test image, so every @Tag("cobc") test runs on Linux.
# Usage: scripts\test-in-docker.ps1 [-Cpus N] [-Thorough] [-MavenArgs <string[]>]
param(
    [string]$Cpus = '',
    [switch]$Thorough,
    [string[]]$MavenArgs = @()
)
$ErrorActionPreference = 'Continue'
if ($Cpus -ne '' -and $Cpus -notmatch '^[0-9]+(\.[0-9]+)?$') {
    [Console]::Error.WriteLine('usage: test-in-docker.ps1 [-Cpus N] [-Thorough] [-MavenArgs <string[]>]')
    exit 2
}
$root = Split-Path -Parent $PSScriptRoot
$mavenArguments = @()
if ($Thorough) { $mavenArguments += '-Pthorough' }
$mavenArguments += $MavenArgs

& docker image inspect seance-cobc-dev 2>&1 | Out-Null
if ($LASTEXITCODE -ne 0) {
    & docker build -t seance-cobc-dev -f (Join-Path $root 'Dockerfile.dev') $root
    if ($LASTEXITCODE -ne 0) { exit 2 }
}
& docker image inspect seance-test 2>&1 | Out-Null
if ($LASTEXITCODE -ne 0) {
    & docker build -t seance-test -f (Join-Path $root 'Dockerfile.test') (Join-Path $root 'scripts/docker')
    if ($LASTEXITCODE -ne 0) { exit 2 }
}

# Every value is a separate argument; nothing is joined into a command string.
# --init runs a tiny init as PID 1 that reaps the processes the tests kill; without it they stay as zombies.
$dockerArgs = @('run', '--rm', '--init')
if ($Cpus -ne '') { $dockerArgs += @('--cpus', $Cpus) }
$dockerArgs += @('-v', "${root}:/src:ro", '-v', 'seance-m2:/home/probe/.m2',
    'seance-test', 'seance-test-build')
$dockerArgs += $mavenArguments
& docker @dockerArgs
exit $LASTEXITCODE