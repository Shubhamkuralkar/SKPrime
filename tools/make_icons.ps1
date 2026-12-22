# Generates the S-Prime launcher / logo bitmaps from the original artwork.
# Usage (Windows PowerShell 5.1):  powershell -ExecutionPolicy Bypass -File tools\make_icons.ps1 [path\to\logo.png]
param([string]$Source = 'F:\level44\Gemini_Generated_Image_676d069e6825b840.png')

$ErrorActionPreference = 'Stop'
if (-not (Test-Path $Source)) { throw "Logo not found: $Source" }
Add-Type -AssemblyName System.Drawing
$res = Join-Path $PSScriptRoot '..\app\src\main\res'
Copy-Item $Source (Join-Path $PSScriptRoot 'logo_original.png') -Force

$src = New-Object System.Drawing.Bitmap $Source
# The artwork is a dark rounded tile on a white canvas; measured tile bounds 132..891 (760 px), corner radius ~140 px.
$tileX = 132; $tileY = 132; $tileSize = 760; $radius = 150; $inset = 2

function New-RoundedPath([float]$x, [float]$y, [float]$s, [float]$r) {
    $p = New-Object System.Drawing.Drawing2D.GraphicsPath
    $d = 2 * $r
    $p.AddArc($x, $y, $d, $d, 180, 90); $p.AddArc($x + $s - $d, $y, $d, $d, 270, 90)
    $p.AddArc($x + $s - $d, $y + $s - $d, $d, $d, 0, 90); $p.AddArc($x, $y + $s - $d, $d, $d, 90, 90)
    $p.CloseFigure(); $p
}

# Draws the tile (white surroundings removed) scaled to $tilePx, centred on a transparent $canvasPx square.
function Write-Tile([int]$canvasPx, [float]$tilePx, [string]$out) {
    $bmp = New-Object System.Drawing.Bitmap $canvasPx, $canvasPx, ([System.Drawing.Imaging.PixelFormat]::Format32bppArgb)
    $g = [System.Drawing.Graphics]::FromImage($bmp)
    $g.SmoothingMode = 'AntiAlias'; $g.InterpolationMode = 'HighQualityBicubic'
    $g.PixelOffsetMode = 'HighQuality'; $g.CompositingQuality = 'HighQuality'
    $g.Clear([System.Drawing.Color]::Transparent)
    $scale = $tilePx / ($tileSize - 2 * $inset)
    $off = ($canvasPx - $tilePx) / 2
    $path = New-RoundedPath $off $off $tilePx ($radius * $scale)
    $brush = New-Object System.Drawing.TextureBrush $src
    $brush.WrapMode = 'Clamp'
    $brush.TranslateTransform($off, $off)
    $brush.ScaleTransform($scale, $scale)
    $brush.TranslateTransform(-($tileX + $inset), -($tileY + $inset))
    $g.FillPath($brush, $path)
    $g.Dispose(); $brush.Dispose(); $path.Dispose()
    New-Item -ItemType Directory -Force (Split-Path $out) | Out-Null
    $bmp.Save($out, [System.Drawing.Imaging.ImageFormat]::Png); $bmp.Dispose()
    "{0}  {1}x{1}" -f $out, $canvasPx
}

# Adaptive icon foreground: 108 dp layer, tile drawn at 64 dp so the "S-PRIME" wordmark stays inside the 66 dp safe circle.
$densities = @{ 'mdpi' = 1.0; 'hdpi' = 1.5; 'xhdpi' = 2.0; 'xxhdpi' = 3.0; 'xxxhdpi' = 4.0 }
foreach ($d in $densities.Keys) {
    $f = $densities[$d]
    Write-Tile ([int](108 * $f)) (64 * $f) (Join-Path $res "mipmap-$d\ic_launcher_foreground.png")
}
# Logo shown inside the app (dashboard header, branding section): tile only, 384 px.
Write-Tile 384 384 (Join-Path $res 'drawable-nodpi\sprime_logo.png')
$src.Dispose()
