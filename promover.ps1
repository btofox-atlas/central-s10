# Libera para todos (versão estável) uma versão que estava em teste.
# Uso:  .\promover.ps1 37
param([Parameter(Mandatory = $true)][int]$Codigo)
$ErrorActionPreference = 'Stop'
Set-Location $PSScriptRoot
if (-not (Get-Command gh -ErrorAction SilentlyContinue)) { $env:Path = "C:\Program Files\GitHub CLI;" + $env:Path }
$nome = if ($Codigo -ge 118) { "2.$($Codigo - 118)" } elseif ($Codigo -ge 101) { "1.$($Codigo - 101)" } else { "0.$Codigo" }
gh release edit "v$Codigo" --prerelease=false --latest --title "Versão $nome"
if ($LASTEXITCODE -ne 0) { throw 'Não consegui liberar.' }
Write-Host "Versão $nome liberada para todos (estável)." -ForegroundColor Green
