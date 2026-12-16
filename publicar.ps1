# Publica uma versão nova da Central S10 no GitHub.
# O celular e o rádio baixam sozinhos (o rádio olha a cada 6 h; o celular avisa depois de enviar um destino).
#
# Uso:  .\publicar.ps1 "o que mudou nesta versão"            -> versão de TESTE (só os aparelhos com "versões de teste": a S10)
#       .\publicar.ps1 "o que mudou nesta versão" -Estavel   -> versão ESTÁVEL (todos, inclusive a TR4)
# Para liberar uma de teste para todos depois de testada:  .\promover.ps1 37
param([Parameter(Mandatory = $true)][string]$Novidades, [switch]$Estavel)

$ErrorActionPreference = 'Stop'
Set-Location $PSScriptRoot
$env:JAVA_HOME = [Environment]::GetEnvironmentVariable('JAVA_HOME', 'User')
$env:ANDROID_HOME = "$env:LOCALAPPDATA\Android\Sdk"

if (-not (Test-Path '..\chaves\assinatura.properties')) { throw 'Falta a chave em ..\chaves (há cópia no Drive: Projetos\central-s10-chaves).' }

# 1) Sobe o número da versão
$props = Get-Content gradle.properties
$codigo = [int](($props | Select-String '^versaoCodigo=(\d+)').Matches[0].Groups[1].Value) + 1
# A partir do 101 a versão é 1.x (101 = 1.0, 102 = 1.1...); a partir do 118 é 2.x (118 = 2.0, 119 = 2.1...)
$nome = if ($codigo -ge 118) { "2.$($codigo - 118)" } elseif ($codigo -ge 101) { "1.$($codigo - 101)" } else { "0.$codigo" }
$props = $props -replace '^versaoCodigo=.*', "versaoCodigo=$codigo" -replace '^versaoNome=.*', "versaoNome=$nome"
Set-Content gradle.properties $props -Encoding ascii

# 2) Monta o APK assinado
.\gradlew.bat assembleRelease --console=plain
if ($LASTEXITCODE -ne 0) { throw 'A montagem falhou.' }
$apk = 'app\build\outputs\apk\release\central-s10.apk'
Copy-Item 'app\build\outputs\apk\release\app-release.apk' $apk -Force

# 3) Guarda no histórico (git) e publica no GitHub
# (o git escreve avisos na saída de erro: não tratar como falha, conferir o código de saída)
$ErrorActionPreference = 'Continue'
if (-not (Get-Command gh -ErrorAction SilentlyContinue)) { $env:Path = "C:\Program Files\GitHub CLI;" + $env:Path }
git add -A
git commit -q -m "Versão $nome`n`n$Novidades`n`nCo-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>"
if ($LASTEXITCODE -ne 0) { throw 'Commit falhou.' }
git tag "v$codigo"
git push -q origin HEAD --tags
if ($LASTEXITCODE -ne 0) { throw 'Push falhou.' }
if ($Estavel) { gh release create "v$codigo" $apk --title "Versão $nome" --notes $Novidades --latest }
else { gh release create "v$codigo" $apk --title "Versão $nome (teste)" --notes $Novidades --prerelease }
if ($LASTEXITCODE -ne 0) { throw 'Não publicou no GitHub.' }

Write-Host ("Publicada a versão $nome (v$codigo) " + $(if ($Estavel) { "ESTÁVEL." } else { "de TESTE." })) -ForegroundColor Green
