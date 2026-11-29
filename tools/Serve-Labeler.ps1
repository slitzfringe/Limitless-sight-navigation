# Serves the road labeller and the labelling folder on http://localhost:8765 (this computer only).
# Usage: .\tools\Serve-Labeler.ps1 [-Folder recordings\labeling] [-Port 8765]; open the printed address in any browser.
param(
    [string]$Folder = (Join-Path $PSScriptRoot '..\recordings\labeling'),
    [int]$Port = 8765
)

$data = (Resolve-Path $Folder).Path
$page = (Resolve-Path (Join-Path $PSScriptRoot 'labeler\index.html')).Path
New-Item -ItemType Directory -Force (Join-Path $data 'labels') | Out-Null
$types = @{ '.jpg' = 'image/jpeg'; '.png' = 'image/png'; '.json' = 'application/json' }

$listener = New-Object System.Net.HttpListener
$listener.Prefixes.Add("http://localhost:$Port/")
$listener.Start()
Write-Host "Labeller running: http://localhost:$Port/   (Ctrl+C to stop)"

function Send($context, [int]$code, [byte[]]$bytes, [string]$type) {
    $context.Response.StatusCode = $code
    $context.Response.ContentType = $type
    $context.Response.ContentLength64 = $bytes.Length
    $context.Response.OutputStream.Write($bytes, 0, $bytes.Length)
    $context.Response.Close()
}

try {
    while ($listener.IsListening) {
        $context = $listener.GetContext()
        $request = $context.Request
        $path = $request.Url.AbsolutePath
        try {
            if ($path -eq '/' -or $path -eq '/index.html') {
                Send $context 200 ([IO.File]::ReadAllBytes($page)) 'text/html; charset=utf-8'
            } elseif ($path -eq '/api/labels') {
                $names = @(Get-ChildItem (Join-Path $data 'labels') -Filter *.png | ForEach-Object { $_.BaseName })
                Send $context 200 ([Text.Encoding]::UTF8.GetBytes((ConvertTo-Json -InputObject $names -Compress))) 'application/json'
            } elseif ($path -match '^/data/(manifest\.json|(images|premask|labels)/[A-Za-z0-9_]+\.(jpg|png))$') {
                $relative = $Matches[1]
                $file = Join-Path $data $relative
                if ($request.HttpMethod -eq 'PUT' -and $relative -like 'labels/*.png') {
                    $stream = New-Object IO.MemoryStream
                    $request.InputStream.CopyTo($stream)
                    if ($stream.Length -gt 0 -and $stream.Length -lt 2MB) {
                        [IO.File]::WriteAllBytes($file, $stream.ToArray())
                        Send $context 200 ([byte[]]@()) 'text/plain'
                    } else {
                        Send $context 400 ([byte[]]@()) 'text/plain'
                    }
                } elseif ($request.HttpMethod -eq 'GET' -and (Test-Path $file)) {
                    Send $context 200 ([IO.File]::ReadAllBytes($file)) $types[[IO.Path]::GetExtension($file)]
                } else {
                    Send $context 404 ([byte[]]@()) 'text/plain'
                }
            } else {
                Send $context 404 ([byte[]]@()) 'text/plain'
            }
        } catch {
            try { Send $context 500 ([byte[]]@()) 'text/plain' } catch {}
        }
    }
} finally {
    $listener.Stop()
}
