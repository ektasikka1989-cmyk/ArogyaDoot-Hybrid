# ArogyaDoot Hybrid - Ask SOP phone run, fully automatic (no Python needed).
# Connect the phone by USB (unlocked, USB debugging allowed), then from E:\Arogyadoot-Gemini:
#   powershell -ExecutionPolicy Bypass -File tools\eval\hybrid_sop\run_eval.ps1
#   ... -NoBuild          (use the APK already built)
#   ... -Mode offline     (or -Mode cloud; default both)
#   ... -Way all6         (default: one answer from all 6 shortlisted pages, no picking step)
#   ... -Way pick3        (the 23 Nov design: the model picks 3 of the 6 pages, then one answer)
#   ... -Way perproblem   (2-3 problems answered one at a time)
#   ... -Prompt v1        (the original answer prompt; default v2)
param([ValidateSet('offline','cloud','both')][string]$Mode = 'both', [switch]$NoBuild, [ValidateSet('all6','pick3','perproblem')][string]$Way = 'all6', [ValidateSet('v1','v2')][string]$Prompt = 'v2')
$ErrorActionPreference = 'Continue'   # adb writes progress to stderr; errors are checked explicitly
$HERE = Split-Path -Parent $MyInvocation.MyCommand.Path
$ROOT = (Resolve-Path (Join-Path $HERE '..\..\..')).Path
$PKG = 'com.arogyadoot.hybrid'
$ACT = "$PKG/com.example.arfas.MainActivity"
$PHONEDIR = "/sdcard/Android/data/$PKG/files"
$Q = Join-Path $HERE 'sop_eval_questions.txt'
$RES = Join-Path $HERE 'results'
$ADB = Join-Path $env:LOCALAPPDATA 'Android\Sdk\platform-tools\adb.exe'
$env:JAVA_HOME = 'C:\Program Files\Android\Android Studio\jbr'

function Say($m) { Write-Host ("[{0}] {1}" -f (Get-Date -Format 'HH:mm:ss'), $m) }
function A { $a = @($args | ForEach-Object { "$_" }); (& $ADB @a 2>&1 | Out-String).Trim() }

if (-not (Test-Path $ADB)) { throw "adb not found at $ADB" }
$devList = A devices
if ($devList -match 'unauthorized') { throw "Unlock the phone and accept the USB debugging prompt, then run again." }
if (-not ($devList -split "`n" | Select-Object -Skip 1 | Where-Object { $_ -match '\sdevice\s*$' })) { throw "No phone found. Connect it by USB and unlock it." }
Say ("Phone: " + (A shell getprop ro.product.model) + ", Android " + (A shell getprop ro.build.version.release))

if (-not $NoBuild) {
  Say "Building the app (10-30 minutes)..."
  Push-Location $ROOT
  cmd /c "gradlew.bat assembleDebug > build_hybrid.log 2>&1"
  Pop-Location
  if (-not (Select-String -Path (Join-Path $ROOT 'build_hybrid.log') -Pattern 'BUILD SUCCESSFUL' -Quiet)) { throw "Build failed - see build_hybrid.log. Tell Claude." }
  Say "Build successful. Installing..."
  $r = A install -r (Join-Path $ROOT 'app\build\outputs\apk\debug\app-debug.apk')
  if ($r -notmatch 'Success') { throw "Install failed: $r" }
  Say "Installed."
}

$n = @(Get-Content $Q -Encoding UTF8 | Where-Object { $_.Trim() -and -not $_.StartsWith('#') }).Count
A shell mkdir -p $PHONEDIR | Out-Null
$p = A push $Q "$PHONEDIR/sop_eval_questions.txt"; if ($p -notmatch 'pushed') { throw "Could not copy the questions: $p" }
A shell svc power stayon usb | Out-Null
New-Item -ItemType Directory -Force $RES | Out-Null
$stamp = Get-Date -Format 'yyyyMMdd_HHmm'

function Airplane([bool]$on) {
  A shell cmd connectivity airplane-mode $(if ($on) { 'enable' } else { 'disable' }) | Out-Null
  Start-Sleep 4
  if ((A shell settings get global airplane_mode_on) -ne $(if ($on) { '1' } else { '0' })) {
    Read-Host "Please switch airplane mode $(if ($on) {'ON'} else {'OFF'}) on the phone yourself, then press Enter"
  }
  if (-not $on) { Say "Waiting 20 s for the network..."; Start-Sleep 20 }
}

function Count { $o = A shell "cat $PHONEDIR/sop_eval_answers.jsonl 2>/dev/null | wc -l"; try { [int](($o -split '\s+')[-1]) } catch { 0 } }

function RunMode($m) {
  $cloud = $m -eq 'cloud'
  Say "=== $($m.ToUpper()) run: $n questions ($(if ($cloud) {'Cloud first, internet on'} else {'Local first, airplane mode'})) ==="
  Airplane (-not $cloud)
  A shell rm -f "$PHONEDIR/sop_eval_answers.jsonl" | Out-Null
  A logcat -c | Out-Null
  A shell am start -S -n $ACT --ez arogya_sop_eval true --ez arogya_cloud_first $(if ($cloud) {'true'} else {'false'}) --ez arogya_per_problem $(if ($Way -eq 'perproblem') {'true'} else {'false'}) --ez arogya_answer_all $(if ($Way -eq 'all6') {'true'} else {'false'}) --ez arogya_prompt_v2 $(if ($Prompt -eq 'v2') {'true'} else {'false'}) | Out-Null
  $start = Get-Date; $last = 0; $changed = Get-Date
  while ($true) {
    Start-Sleep 20
    $d = Count
    if ($d -ne $last) { $last = $d; $changed = Get-Date; Say ("{0}: {1}/{2} answered ({3:N0} min)" -f $m, $d, $n, ((Get-Date) - $start).TotalMinutes) }
    if ($d -ge $n) { break }
    if (((Get-Date) - $changed).TotalMinutes -gt 8) { Say "No new answer for 8 minutes - saving what there is."; break }
  }
  $tag = "$($Way)_$Prompt"
  $out = Join-Path $RES "$($m)_$($tag)_$stamp.jsonl"
  A pull "$PHONEDIR/sop_eval_answers.jsonl" $out | Out-Null
  A logcat -d -v time SopAudit:* ArogyaGemini:* ArogyaDemo:* MainActivity:* AndroidRuntime:E *:S | Set-Content -Encoding UTF8 (Join-Path $RES "$($m)_$($tag)_$($stamp)_log.txt")
  if (Test-Path $out) { Say ("Saved {0}: {1} answers" -f (Split-Path $out -Leaf), (Get-Content $out -Encoding UTF8 | Measure-Object -Line).Lines) } else { Say "No answers file saved." }
}

try {
  foreach ($m in $(if ($Mode -eq 'both') { @('offline', 'cloud') } else { @($Mode) })) { RunMode $m }
} finally {
  Airplane $false
  A shell svc power stayon false | Out-Null
}
Say "Finished. Results are in $RES. Tell Claude 'done'."
Read-Host "Press Enter to close"
