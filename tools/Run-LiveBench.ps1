param(
    [switch] $Cpu,
    [int] $Threads = 4,
    [int] $Seconds = 30,
    [string] $Screenshot
)

# Launches the installed debug build, taps "Start live road detection", and prints stage timings.
$ErrorActionPreference = 'Stop'
$adb = Join-Path $env:LOCALAPPDATA 'Android\Sdk\platform-tools\adb.exe'
$package = 'app.limitlesssight.poc'
& $adb shell am force-stop $package
& $adb shell run-as $package rm -f files/diagnostics.log
$extras = @('--ei', 'threads', "$Threads")
if ($Cpu) { $extras += @('--ez', 'force_cpu', 'true') }
& $adb shell am start -n "$package/.MainActivity" @extras | Out-Null
Start-Sleep 4
& $adb shell uiautomator dump /sdcard/ui.xml | Out-Null
$xml = (& $adb shell cat /sdcard/ui.xml) -join ''
$m = [regex]::Match($xml, 'text="Start live road detection"[^>]*bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"')
if (-not $m.Success) { throw 'Start button not found; unlock the phone and keep the app in the foreground.' }
$x = ([int]$m.Groups[1].Value + [int]$m.Groups[3].Value) / 2
$y = ([int]$m.Groups[2].Value + [int]$m.Groups[4].Value) / 2
& $adb shell input tap $x $y
Start-Sleep $Seconds
if ($Screenshot) {
    & $adb shell screencap -p /sdcard/live.png
    & $adb pull /sdcard/live.png $Screenshot | Out-Null
}
& $adb shell run-as $package cat files/diagnostics.log | Select-String 'ffnet_loaded|ffnet_result|ffnet_error'
