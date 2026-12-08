# Publica uma versão nova da Central S10 no GitHub.
# O celular e o rádio baixam sozinhos (o rádio olha a cada 6 h; o celular avisa depois de enviar um destino).
#
# Uso:  .\publicar.ps1 "o que mudou nesta versão"
param([Parameter(Mandatory = $true)][string]$Novidades)

$ErrorActionPreference = 'Stop'
Set-Location $PSScriptRoot
$env:JAVA_HOME = [Environment]::GetEnvironmentVariable('JAVA_HOME', 'User')
$env:ANDROID_HOME = "$env:LOCALAPPDATA\Android\Sdk"

if (-not (Test-Path '..\chaves\assinatura.properties')) { throw 'Falta a chave em ..\chaves (há cópia no Drive: Projetos\central-s10-chaves).' }

# 1) Sobe o número da versão
$props = Get-Content gradle.properties
$codigo = [int](($props | Select-String '^versaoCodigo=(\d+)').Matches[0].Groups[1].Value) + 1
$nome = "0.$codigo"
$props = $props -replace '^versaoCodigo=.*', "versaoCodigo=$codigo" -replace '^versaoNome=.*', "versaoNome=$nome"
Set-Content gradle.properties $props -Encoding ascii

# 2) Monta o APK assinado
.\gradlew.bat assembleRelease --console=plain
if ($LASTEXITCODE -ne 0) { throw 'A montagem falhou.' }
$apk = 'app\build\outputs\apk\release\central-s10.apk'
Copy-Item 'app\build\outputs\apk\release\app-release.apk' $apk -Force

# 3) Guarda no histórico (git) e publica no GitHub
git add -A
git commit -m "Versão $nome`n`n$Novidades" | Out-Null
git tag "v$codigo"
git push origin HEAD --tags
gh release create "v$codigo" $apk --title "Versão $nome" --notes $Novidades
if ($LASTEXITCODE -ne 0) { throw 'Não publicou no GitHub.' }

Write-Host "Publicada a versão $nome (v$codigo)." -ForegroundColor Green
