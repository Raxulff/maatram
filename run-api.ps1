# Loads .env (KEY=VALUE lines) into the environment, then starts the API.
if (Test-Path "$PSScriptRoot\.env") {
  Get-Content "$PSScriptRoot\.env" | ForEach-Object {
    if ($_ -match '^\s*([A-Za-z_][A-Za-z0-9_]*)\s*=\s*(.*)\s*$' -and -not $_.TrimStart().StartsWith('#')) {
      [Environment]::SetEnvironmentVariable($Matches[1], $Matches[2].Trim('"'), 'Process')
    }
  }
}
Set-Location $PSScriptRoot
# always the same data folder, no matter where this is started from
if (-not $env:MAATRAM_DATA_DIR) { $env:MAATRAM_DATA_DIR = "$PSScriptRoot\data" }
if (-not $env:MAATRAM_SEED_DIR) { $env:MAATRAM_SEED_DIR = "$PSScriptRoot\seed" }
mvn spring-boot:run
