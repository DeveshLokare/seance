# Smoke test of a running Seance instance. Uses only built-in PowerShell commands.
# Usage: scripts\smoke-test.ps1 <base-url>     e.g. scripts\smoke-test.ps1 https://seance.example.com
param([Parameter(Mandatory = $true)][string]$BaseUrl)
$ErrorActionPreference = 'Stop'
$ProgressPreference = 'SilentlyContinue'   # the progress bar slows Invoke-WebRequest down a lot
$base = $BaseUrl.TrimEnd('/')

function Fail([string]$check) {
    [Console]::Error.WriteLine("FAILED: $check")
    exit 1
}

# Sends one request; returns @{ Status; Json } and prints the elapsed time.
function Send([string]$name, [string]$method, [string]$path, $body = $null) {
    $result = @{ Status = 0; Json = $null }
    $elapsed = Measure-Command {
        try {
            $params = @{ Uri = "$base$path"; Method = $method; UseBasicParsing = $true; TimeoutSec = 120 }
            if ($null -ne $body) {
                $params.ContentType = 'application/json; charset=utf-8'
                $params.Body = [Text.Encoding]::UTF8.GetBytes(($body | ConvertTo-Json -Compress -Depth 5))
            }
            $response = Invoke-WebRequest @params
            $result.Status = [int]$response.StatusCode
            $text = [Text.Encoding]::UTF8.GetString($response.RawContentStream.ToArray())
            $result.Json = $text | ConvertFrom-Json
        } catch {
            # Windows PowerShell throws WebException, PowerShell 7 HttpResponseException; both carry Response.
            if ($_.Exception.Response) { $result.Status = [int]$_.Exception.Response.StatusCode } else { $result.Status = -1 }
        }
    }
    Write-Output ("{0}: HTTP {1} in {2:N3} s" -f $name, $result.Status, $elapsed.TotalSeconds) | Out-Host
    return $result
}

$r = Send 'health' 'GET' '/api/health'
if ($r.Status -ne 200) { Fail "health (HTTP $($r.Status))" }
if ($r.Json.status -ne 'UP') { Fail 'health (status is not UP)' }
if ($r.Json.cobcAvailable -ne $true) { Fail 'health (cobcAvailable is not true)' }

$r = Send 'samples' 'GET' '/api/samples'
if ($r.Status -ne 200) { Fail "samples (HTTP $($r.Status))" }
$list = @($r.Json)
if ($list.Count -lt 1) { Fail 'samples (no sample listed)' }
$id = $list[0].id

$r = Send "sample $id" 'GET' "/api/samples/$id"
if ($r.Status -ne 200 -or -not $r.Json.source) { Fail "sample source (HTTP $($r.Status))" }
$source = [string]$r.Json.source

$r = Send 'translate' 'POST' '/api/translate' @{ source = $source }
if ($r.Status -ne 200) { Fail "translate (HTTP $($r.Status))" }
if (-not $r.Json.java) { Fail 'translate (empty java)' }

$r = Send 'verify (50 runs)' 'POST' '/api/verify' @{ source = $source; runs = 50 }
if ($r.Status -ne 200) { Fail "verify (HTTP $($r.Status))" }
if ($r.Json.verdict -ne 'PASSED') { Fail "verify (verdict is $($r.Json.verdict), not PASSED)" }

$r = Send 'explain' 'POST' '/api/explain' @{ source = $source }
if ($r.Status -ne 200) { Fail "explain (HTTP $($r.Status))" }
if ($r.Json.status -ne 'OK') { Fail "explain (status is $($r.Json.status), not OK)" }

# The runtime jar for downloaded Java: HTTP 200, a jar attachment, and a zip body (starts with "PK").
$jar = $null
$elapsed = Measure-Command {
    try {
        $jar = Invoke-WebRequest -Uri "$base/download/seance-runtime.jar" -Method GET -UseBasicParsing -TimeoutSec 60
    } catch {
        Fail "runtime jar ($($_.Exception.Message))"
    }
}
Write-Output ("runtime jar: HTTP {0} in {1:N3} s" -f [int]$jar.StatusCode, $elapsed.TotalSeconds)
if ([int]$jar.StatusCode -ne 200) { Fail "runtime jar (HTTP $([int]$jar.StatusCode))" }
if ((@($jar.Headers['Content-Type']) -join '') -notlike 'application/java-archive*') { Fail 'runtime jar (content type)' }
if ((@($jar.Headers['Content-Disposition']) -join '') -ne 'attachment; filename="seance-runtime.jar"') {
    Fail 'runtime jar (not an attachment)'
}
$bytes = $jar.RawContentStream.ToArray()
if ($bytes.Length -lt 2 -or $bytes[0] -ne 0x50 -or $bytes[1] -ne 0x4B) { Fail 'runtime jar (not a jar)' }
Write-Output "All smoke checks passed for $base"
