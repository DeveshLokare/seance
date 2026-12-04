# Rewrites samples\<name>.explain.json with fresh model explanations (free OpenRouter models only).
# Needs $env:SEANCE_LLM_API_KEY; SEANCE_LLM_MODEL and SEANCE_LLM_FALLBACK_MODELS are optional.
# Usage: $env:SEANCE_LLM_API_KEY = '...'; scripts\regenerate-explanations.ps1
$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent $PSScriptRoot
Set-Location $root
if (-not $env:SEANCE_LLM_API_KEY) {
    [Console]::Error.WriteLine('SEANCE_LLM_API_KEY is not set')
    exit 2
}
& mvn -q -pl seance-web -am package -DskipTests
if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
& java -cp (Join-Path $root 'seance-web/target/seance-web.jar') `
    '-Dloader.main=dev.seance.web.llm.RegenerateExplanations' `
    org.springframework.boot.loader.launch.PropertiesLauncher samples
exit $LASTEXITCODE
