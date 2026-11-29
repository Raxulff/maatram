# One-time setup: creates the "maatram" database and an app user in your installed PostgreSQL,
# then writes DB_URL / DB_USERNAME / DB_PASSWORD into .env so the app stores everything there.
# Needs PG_ADMIN_PASSWORD (the password you chose for the "postgres" user) in .env first.
$ErrorActionPreference = 'Stop'
$root = $PSScriptRoot
$envFile = Join-Path $root '.env'
$vars = @{}
Get-Content $envFile | ForEach-Object { if ($_ -match '^\s*([A-Za-z_][A-Za-z0-9_]*)\s*=\s*(.*)\s*$') { $vars[$Matches[1]] = $Matches[2].Trim('"') } }
if (-not $vars['PG_ADMIN_PASSWORD']) { throw 'Add a line PG_ADMIN_PASSWORD=<your postgres password> to .env first.' }
$psql = (Get-ChildItem 'C:\Program Files\PostgreSQL' -Directory | Sort-Object Name -Descending | Select-Object -First 1).FullName + '\bin\psql.exe'
$env:PGPASSWORD = $vars['PG_ADMIN_PASSWORD']
$pgPort = if ($vars['PG_PORT']) { $vars['PG_PORT'] } else { '5432' }
$appPass = if ($vars['DB_PASSWORD']) { $vars['DB_PASSWORD'] } else { -join ((48..57) + (65..90) + (97..122) | Get-Random -Count 24 | ForEach-Object { [char]$_ }) }
& $psql -h 127.0.0.1 -p $pgPort -U postgres -d postgres -v ON_ERROR_STOP=1 -c "DO `$`$ BEGIN IF NOT EXISTS (SELECT FROM pg_roles WHERE rolname='maatram') THEN CREATE ROLE maatram LOGIN PASSWORD '$appPass'; ELSE ALTER ROLE maatram PASSWORD '$appPass'; END IF; END `$`$;"
$exists = & $psql -h 127.0.0.1 -p $pgPort -U postgres -d postgres -tAc "SELECT 1 FROM pg_database WHERE datname='maatram'"
if (-not $exists) { & $psql -h 127.0.0.1 -p $pgPort -U postgres -d postgres -v ON_ERROR_STOP=1 -c "CREATE DATABASE maatram OWNER maatram ENCODING 'UTF8'" }
$keep = Get-Content $envFile | Where-Object { $_ -notmatch '^\s*(DB_URL|DB_USERNAME|DB_PASSWORD)\s*=' }
$keep + @("DB_URL=jdbc:postgresql://127.0.0.1:$pgPort/maatram", 'DB_USERNAME=maatram', "DB_PASSWORD=$appPass") | Set-Content $envFile -Encoding utf8
Write-Host 'Done. The app will now store everything in PostgreSQL database "maatram". Restart the API.'
