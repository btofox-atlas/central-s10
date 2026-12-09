# Libera para todos (versão estável) uma versão que estava em teste.
# Uso:  .\promover.ps1 37
param([Parameter(Mandatory = $true)][int]$Codigo)
$ErrorActionPreference = 'Stop'
Set-Location $PSScriptRoot
if (-not (Get-Command gh -ErrorAction SilentlyContinue)) { $env:Path = "C:\Program Files\GitHub CLI;" + $env:Path }
gh release edit "v$Codigo" --prerelease=false --latest --title "Versão 0.$Codigo"
if ($LASTEXITCODE -ne 0) { throw 'Não consegui liberar.' }
Write-Host "Versão 0.$Codigo liberada para todos (estável)." -ForegroundColor Green
