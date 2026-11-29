# Pushes the labelling folder to the phone, scores the live model against the saved labels and prints the summary.
# Usage: .\tools\Score-Labels.ps1 [-Folder recordings\labeling]
param([string]$Folder = (Join-Path $PSScriptRoot '..\recordings\labeling'))

$adb = Join-Path $env:LOCALAPPDATA 'Android\Sdk\platform-tools\adb.exe'
$package = 'app.limitlesssight.poc'
$remote = "/sdcard/Android/data/$package/files"
$labels = Join-Path $Folder 'labels'
if (-not (Test-Path $labels) -or -not (Get-ChildItem $labels -Filter *.png)) { throw "No labels in $labels. Label frames with tools\labeler\index.html first." }

$stage = Join-Path $env:TEMP 'ls-score'
Remove-Item $stage -Recurse -Force -ErrorAction SilentlyContinue
New-Item -ItemType Directory -Force "$stage\images", "$stage\labels" | Out-Null
foreach ($label in Get-ChildItem $labels -Filter *.png) {
    Copy-Item $label.FullName "$stage\labels\"
    Copy-Item (Join-Path $Folder "images\$($label.BaseName).jpg") "$stage\images\"
}
& $adb shell rm -r "$remote/labeling" "$remote/scores" 2>$null
& $adb push $stage "$remote/labeling" | Out-Null
& $adb shell am instrument -w -e class app.limitlesssight.poc.LabelScoreTest "$package.test/androidx.test.runner.AndroidJUnitRunner" | Select-String 'OK|FAIL|Error'
& $adb shell cat "$remote/scores/summary.txt"
$out = Join-Path $Folder 'scores'
New-Item -ItemType Directory -Force $out | Out-Null
& $adb pull "$remote/scores/." $out | Out-Null
Write-Host "Per-frame scores: $out\scores.csv"
Remove-Item $stage -Recurse -Force
