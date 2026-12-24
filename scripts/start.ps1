# Starts the whole stack. Creates .env with a random local password on first run.
$ErrorActionPreference = 'Stop'
Set-Location (Join-Path $PSScriptRoot '..')
if (-not (Test-Path .env)) {
    $bytes = New-Object byte[] 24
    [Security.Cryptography.RandomNumberGenerator]::Create().GetBytes($bytes)
    $password = -join ($bytes | ForEach-Object { $_.ToString('x2') })
    $text = (Get-Content .env.example) -replace '^POSTGRES_PASSWORD=.*', "POSTGRES_PASSWORD=$password"
    [IO.File]::WriteAllText((Join-Path (Get-Location) '.env'), ($text -join "`n") + "`n")
    Write-Host 'Created .env with a random database password.'
}
docker compose up --build --detach --wait
if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
Write-Host "Quest Engine is running at http://$(docker compose port frontend 8080)"
