# Copies the whole Maatram database from Render to Neon, checks every table arrived, and keeps a backup file.
# Run it yourself:  powershell -ExecutionPolicy Bypass -File scripts\move-to-neon.ps1
# The two database addresses contain passwords: they are typed here, hidden, and never saved anywhere.

$ErrorActionPreference = "Stop"
$bin = Get-ChildItem "C:\Program Files\PostgreSQL\*\bin\pg_dump.exe" -ErrorAction SilentlyContinue | Sort-Object FullName -Descending | Select-Object -First 1
if ($null -eq $bin) { Write-Host "PostgreSQL tools not found in C:\Program Files\PostgreSQL" -ForegroundColor Red; exit 1 }
$pgDump = $bin.FullName
$psql = Join-Path $bin.DirectoryName "psql.exe"

function Read-Secret($prompt) {
    $s = Read-Host -AsSecureString $prompt
    $b = [Runtime.InteropServices.Marshal]::SecureStringToBSTR($s)
    try { return [Runtime.InteropServices.Marshal]::PtrToStringBSTR($b).Trim() } finally { [Runtime.InteropServices.Marshal]::ZeroFreeBSTR($b) }
}
function Invoke-Sql($url, $sql) {
    $out = & $psql "--dbname=$url" -X -t -A -c $sql
    if ($LASTEXITCODE -ne 0) { throw "psql failed" }
    return $out
}

Write-Host ""
Write-Host "1) Render: Dashboard > maatram-db > Connect > External > copy the 'External Database URL'" -ForegroundColor Cyan
$render = Read-Secret "Paste the Render URL (hidden)"
Write-Host "2) Neon: Dashboard > Connect > copy the connection string (postgresql://...)" -ForegroundColor Cyan
$neonGiven = Read-Secret "Paste the Neon URL (hidden)"
$neon = $neonGiven -replace "-pooler\.", "."          # copy through the direct address, not the pooler
if ($render -notmatch "^postgres(ql)?://" -or $neon -notmatch "^postgres(ql)?://") { Write-Host "Both must start with postgresql://" -ForegroundColor Red; exit 1 }
if ($render -notmatch "sslmode=") { $render += $(if ($render.Contains("?")) { "&" } else { "?" }) + "sslmode=require" }

Write-Host "Checking both databases..."
$renderTables = @(Invoke-Sql $render "select table_name from information_schema.tables where table_schema='public' and table_type='BASE TABLE' order by 1")
$neonTables = @(Invoke-Sql $neon "select table_name from information_schema.tables where table_schema='public' and table_type='BASE TABLE' order by 1" | Where-Object { $_ })
Write-Host ("Render has {0} tables." -f $renderTables.Count)
if ($neonTables.Count -gt 0) {
    Write-Host ("Neon already has {0} tables. Use a new, empty Neon database (or delete those tables first). Nothing was copied." -f $neonTables.Count) -ForegroundColor Yellow
    exit 1
}

$dir = Join-Path $PSScriptRoot "..\exports"
New-Item -ItemType Directory -Force $dir | Out-Null
$file = Join-Path $dir ("maatram-backup-{0}.sql" -f (Get-Date -Format "yyyy-MM-dd-HHmm"))
Write-Host "Saving a full backup from Render to $file ..."
& $pgDump "--dbname=$render" --no-owner --no-privileges --format=plain --file=$file
if ($LASTEXITCODE -ne 0) { Write-Host "Backup failed. Nothing was changed." -ForegroundColor Red; exit 1 }

Write-Host "Loading it into Neon..."
& $psql "--dbname=$neon" -X -q -v ON_ERROR_STOP=1 --file=$file | Out-Null
if ($LASTEXITCODE -ne 0) { Write-Host "Loading into Neon failed. Render is untouched; the backup file is kept." -ForegroundColor Red; exit 1 }

Write-Host ""
Write-Host "Rows per table (Render -> Neon):"
$bad = 0
foreach ($t in $renderTables) {
    $a = (Invoke-Sql $render "select count(*) from public.""$t""") -join ""
    $b = (Invoke-Sql $neon "select count(*) from public.""$t""") -join ""
    $ok = $a -eq $b
    if (-not $ok) { $bad++ }
    Write-Host ("  {0,-28} {1,8} -> {2,-8} {3}" -f $t, $a, $b, $(if ($ok) { "ok" } else { "DIFFERENT" })) -ForegroundColor $(if ($ok) { "Gray" } else { "Red" })
}
Write-Host ""
if ($bad -gt 0) { Write-Host "$bad tables differ. Do not switch yet." -ForegroundColor Red; exit 1 }
Write-Host "All data is in Neon." -ForegroundColor Green
Write-Host "Last step: Render > maatram-api > Environment > Add variable" -ForegroundColor Cyan
Write-Host "  Key:   DATABASE_URL"
Write-Host "  Value: the same Neon URL you pasted above"
Write-Host "Save. Render restarts the server on Neon in a few minutes. Keep the backup file safe."
