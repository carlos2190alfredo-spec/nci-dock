# Instala NCI Dock en este equipo (solo para tu usuario, sin administrador): descarga la última versión, comprueba su
# huella SHA-256 y la deja en %LOCALAPPDATA%\Programs\NCIDock con un acceso en el menú Inicio.
# Úsalo con una línea en PowerShell (ver docs/INSTALAR.md). Es corto: léelo antes de ejecutarlo.
# BETA: este script no se ha probado todavía en un equipo con Windows.
$ErrorActionPreference = 'Stop'
$Manifest = if ($env:NCI_UPDATE_URL) { $env:NCI_UPDATE_URL } else { '@@MANIFEST_URL@@' }   # release.sh sustituye esta dirección
$Dest = if ($env:NCI_INSTALL_DIR) { $env:NCI_INSTALL_DIR } else { Join-Path $env:LOCALAPPDATA 'Programs\NCIDock' }
if ($Manifest -like '@@*') { throw 'Este archivo no está preparado: falta la dirección de la versión.' }
$tmp = Join-Path ([IO.Path]::GetTempPath()) ('ncidock-' + [guid]::NewGuid())
New-Item -ItemType Directory -Path $tmp | Out-Null
try {
  Write-Host 'Buscando la última versión...'
  $m = Invoke-RestMethod -Uri $Manifest -TimeoutSec 20
  # En Windows para ARM (Surface, portátiles Snapdragon) se usa el programa nativo; en el resto, el de x64.
  $arch = if ($env:PROCESSOR_ARCHITEW6432) { $env:PROCESSOR_ARCHITEW6432 } else { $env:PROCESSOR_ARCHITECTURE }
  $pick = if ($arch -eq 'ARM64' -and $m.windowsArm64) { $m.windowsArm64 } else { $m.windows }
  $url = [string]$pick.url; $sha = ([string]$pick.sha256).ToLower()
  if ($url -notmatch '^(https://|http://(127\.0\.0\.1|localhost):)') { throw "Dirección de descarga no permitida: $url" }
  if ($sha -notmatch '^[0-9a-f]{64}$') { throw 'Huella no válida.' }
  Write-Host "Descargando NCI Dock $($m.version)..."
  $zip = Join-Path $tmp 'ncidock.zip'
  Invoke-WebRequest -Uri $url -OutFile $zip -TimeoutSec 300
  $got = (Get-FileHash -Path $zip -Algorithm SHA256).Hash.ToLower()
  if ($got -ne $sha) { throw 'La descarga no coincide con la huella publicada; se descartó.' }
  Get-Process -Name 'ncidock' -ErrorAction SilentlyContinue | Stop-Process -Force   # se cierra la copia anterior
  Start-Sleep -Seconds 1
  Expand-Archive -Path $zip -DestinationPath (Join-Path $tmp 'x') -Force
  New-Item -ItemType Directory -Path $Dest -Force | Out-Null
  Copy-Item -Path (Join-Path $tmp 'x\*') -Destination $Dest -Recurse -Force
  $exe = Join-Path $Dest 'ncidock.exe'
  if (-not (Test-Path $exe)) { throw 'El archivo no contiene ncidock.exe.' }
  $lnk = Join-Path $env:APPDATA 'Microsoft\Windows\Start Menu\Programs\NCI Dock.lnk'
  $s = (New-Object -ComObject WScript.Shell).CreateShortcut($lnk); $s.TargetPath = $exe; $s.WorkingDirectory = $Dest; $s.Save()
  Write-Host "Instalado: $Dest (versión $($m.version))"
  if (-not $env:NCI_NO_OPEN) { Start-Process -FilePath $exe; Write-Host 'Se abrirá el panel en tu navegador.' }
} finally { Remove-Item -Recurse -Force $tmp -ErrorAction SilentlyContinue }
