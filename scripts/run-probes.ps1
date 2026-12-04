# Run every verification\*.cbl through cobc-run.ps1 and compare with <probe>.expected.
# Usage: scripts\run-probes.ps1 [-Record]
param([switch]$Record)

$root = Split-Path -Parent $PSScriptRoot
$runner = Join-Path $PSScriptRoot 'cobc-run.ps1'
$fail = $false
$empty = Join-Path ([System.IO.Path]::GetTempPath()) 'seance-empty.in'
[System.IO.File]::WriteAllBytes($empty, [byte[]]@())

foreach ($cbl in Get-ChildItem (Join-Path $root 'verification') -Filter *.cbl | Sort-Object Name) {
    $base = [System.IO.Path]::ChangeExtension($cbl.FullName, $null).TrimEnd('.')
    $name = $cbl.BaseName
    $in = if (Test-Path "$base.in") { "$base.in" } else { $empty }
    $out = [System.IO.Path]::GetTempFileName()
    # Run in a child PowerShell so raw stdout bytes go straight to the file.
    $p = Start-Process -FilePath 'powershell' -NoNewWindow -Wait -PassThru `
        -RedirectStandardOutput $out -RedirectStandardError ([System.IO.Path]::GetTempFileName()) `
        -ArgumentList @('-NoProfile', '-File', $runner, '-File', $cbl.FullName, '-StdinFile', $in)
    if ($Record) {
        Copy-Item $out "$base.expected" -Force
        Write-Output "RECORDED $name"
    } else {
        $a = [System.IO.File]::ReadAllBytes($out)
        $b = if (Test-Path "$base.expected") { [System.IO.File]::ReadAllBytes("$base.expected") } else { [byte[]]@() }
        if ([System.Linq.Enumerable]::SequenceEqual($a, $b)) { Write-Output "PASS $name" }
        else { Write-Output "FAIL $name"; $fail = $true }
    }
    Remove-Item $out -Force
}
if ($fail) { exit 1 }
