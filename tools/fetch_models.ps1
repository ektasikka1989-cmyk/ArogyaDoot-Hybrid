# ArogyaDoot Hybrid: download the on-phone search and voice models (about 480 MB) into app/src/main/assets.
# They are too large for Git (GitHub's 100 MB file limit), so they are attached to a GitHub Release.
#   powershell -ExecutionPolicy Bypass -File tools\fetch_models.ps1 [-Repo owner/name] [-Tag models-v1]
param(
  [string]$Repo = "ektasikka1989-cmyk/ArogyaDoot-Hybrid",
  [string]$Tag  = "models-v1"
)
$ErrorActionPreference = "Stop"
$root   = Split-Path -Parent $PSScriptRoot
$assets = Join-Path $root "app\src\main\assets"
$zip    = Join-Path $env:TEMP "arogyadoot-hybrid-models.zip"
$url    = "https://github.com/$Repo/releases/download/$Tag/arogyadoot-hybrid-models.zip"
$sha    = "20053663162c6e9e50cff6e86eba70127882ae4972d5b8dd604603a00a43c5d9"
Write-Host "Downloading $url"
Invoke-WebRequest -Uri $url -OutFile $zip
$got = (Get-FileHash $zip -Algorithm SHA256).Hash.ToLower()
if ($got -ne $sha) { throw "Checksum mismatch: $got" }
Expand-Archive -Path $zip -DestinationPath $assets -Force
# 30 Nov 2026: the archive still holds the old Piper English voice; the app no longer uses or ships it.
$tts = Join-Path $assets "voice\tts"; if (Test-Path $tts) { Remove-Item -Recurse -Force $tts }
Remove-Item $zip
Write-Host "Models installed in $assets (semantic, reranker, Whisper speech-to-text, clip)."
