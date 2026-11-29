param(
    [string] $Backend = 'auto',
    [int] $Threads = 4,
    [int] $Seconds = 30,
    [string] $Screenshot
)

# Launches the installed debug build, taps "Start live road detection", and prints stage timings.
$ErrorActionPreference = 'Stop'
$adb = Join-Path $env:LOCALAPPDATA 'Android\Sdk\platform-tools\adb.exe'
$package = 'app.limitlesssight.poc'
& $adb logcat -c
& $adb shell am force-stop $package
$extras = @('--ei', 'threads', "$Threads", '--es', 'backend', $Backend)
& $adb shell am start -n "$package/.MainActivity" @extras | Out-Null
Start-Sleep 4
$m = $null
for ($attempt = 0; $attempt -lt 6 -and (-not ($m -and $m.Success)); $attempt++) {
    & $adb shell rm -f /sdcard/ui.xml
    & $adb shell uiautomator dump /sdcard/ui.xml 2>&1 | Out-Null
    $xml = (& $adb shell cat /sdcard/ui.xml) -join ''
    $tab = [regex]::Match($xml, 'text="Live"[^>]*bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"')
    if ($tab.Success -and $xml -notmatch 'text="Start live road detection"') {
        & $adb shell input tap (([int]$tab.Groups[1].Value + [int]$tab.Groups[3].Value) / 2) (([int]$tab.Groups[2].Value + [int]$tab.Groups[4].Value) / 2)
        Start-Sleep 1
        & $adb shell uiautomator dump /sdcard/ui.xml 2>&1 | Out-Null
        $xml = (& $adb shell cat /sdcard/ui.xml) -join ''
    }
    $m = [regex]::Match($xml, 'text="Start live road detection"[^>]*bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"')
    if (-not $m.Success) { Start-Sleep 2 }
}
if (-not $m.Success) { throw 'Start button not found; unlock the phone and keep the app in the foreground.' }
$x = ([int]$m.Groups[1].Value + [int]$m.Groups[3].Value) / 2
$y = ([int]$m.Groups[2].Value + [int]$m.Groups[4].Value) / 2
& $adb shell input tap $x $y
Start-Sleep $Seconds
if ($Screenshot) {
    & $adb shell screencap -p /sdcard/live.png
    & $adb pull /sdcard/live.png $Screenshot | Out-Null
}
& $adb logcat -d -s LimitlessSight:I | Select-String 'ffnet_loaded|ffnet_result|ffnet_error'
