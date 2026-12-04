# Compile and run one COBOL file with GnuCOBOL inside the dev image.
# Usage: scripts\cobc-run.ps1 path\to\program.cbl < stdin > stdout
# Raw byte streams are copied so CR bytes and non-ASCII bytes survive.
param(
    [Parameter(Mandatory = $true)][string]$File,
    [string]$StdinFile = ''   # optional: read stdin from this file instead of the console
)

$ErrorActionPreference = 'Continue'
$root = Split-Path -Parent $PSScriptRoot
$full = (Resolve-Path -LiteralPath $File).Path
$dir = Split-Path -Parent $full
$name = Split-Path -Leaf $full

& docker image inspect seance-cobc-dev 2>&1 | Out-Null
if ($LASTEXITCODE -ne 0) {
    & docker build -t seance-cobc-dev -f (Join-Path $root 'Dockerfile.dev') $root 2>&1 | Out-Null
    if ($LASTEXITCODE -ne 0) { exit 2 }
}

$script = @'
set -e
d=$(mktemp -d)
cp "/src/$1" "$d/prog.cbl"
cd "$d"
if ! cobc -x -o prog prog.cbl 2>cobc.err; then
    echo "COMPILE ERROR"
    cat cobc.err >&2
    exit 1
fi
exec ./prog
'@ -replace "`r`n", "`n"

$psi = New-Object System.Diagnostics.ProcessStartInfo
$psi.FileName = 'docker'
$dockerArgs = @('run', '--rm', '-i', '--network', 'none', '-v', "${dir}:/src:ro",
    'seance-cobc-dev', 'sh', '-c', $script, 'sh', $name)
if ($psi.PSObject.Properties.Name -contains 'ArgumentList') {
    foreach ($a in $dockerArgs) { $psi.ArgumentList.Add($a) }
} else {
    # Windows PowerShell 5 (.NET Framework): quote each argument by hand.
    $psi.Arguments = ($dockerArgs | ForEach-Object {
        '"' + ($_ -replace '(\\*)"', '$1$1\"' -replace '(\\+)$', '$1$1') + '"'
    }) -join ' '
}
$psi.RedirectStandardInput = $true
$psi.RedirectStandardOutput = $true
$psi.RedirectStandardError = $true
$psi.UseShellExecute = $false

$proc = [System.Diagnostics.Process]::Start($psi)
$errTask = $proc.StandardError.BaseStream.CopyToAsync([Console]::OpenStandardError())
$outTask = $proc.StandardOutput.BaseStream.CopyToAsync([Console]::OpenStandardOutput())

$inStream = if ($StdinFile) { [System.IO.File]::OpenRead((Resolve-Path -LiteralPath $StdinFile).Path) }
            else { [Console]::OpenStandardInput() }
try {
    if ($StdinFile -or [Console]::IsInputRedirected) { $inStream.CopyTo($proc.StandardInput.BaseStream) }
} catch [System.IO.IOException] { }
finally {
    try { $proc.StandardInput.Close() } catch { }
}
$proc.WaitForExit()
$outTask.Wait(); $errTask.Wait()
[Console]::OpenStandardOutput().Flush()
exit $proc.ExitCode
