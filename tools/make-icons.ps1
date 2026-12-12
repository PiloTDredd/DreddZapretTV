# Иконка приложения и баннер Android TV (16:9) в фирменном стиле: оранжевая «D», тёмно-синий фон.
# Запуск: powershell -ExecutionPolicy Bypass -File tools\make-icons.ps1
Add-Type -AssemblyName System.Drawing
$root = Join-Path $PSScriptRoot '..'
$res = Join-Path $root 'app\src\main\res'

function RoundRect($g, [float]$x, [float]$y, [float]$w, [float]$h, [float]$r) {
    $p = New-Object System.Drawing.Drawing2D.GraphicsPath
    $d = $r * 2
    $p.AddArc($x, $y, $d, $d, 180, 90); $p.AddArc($x + $w - $d, $y, $d, $d, 270, 90)
    $p.AddArc($x + $w - $d, $y + $h - $d, $d, $d, 0, 90); $p.AddArc($x, $y + $h - $d, $d, $d, 90, 90)
    $p.CloseFigure(); return $p
}
function C([int]$a, [int]$r, [int]$gg, [int]$b) { [System.Drawing.Color]::FromArgb($a, $r, $gg, $b) }
function New-G($bmp) { $g = [System.Drawing.Graphics]::FromImage($bmp); $g.SmoothingMode = 'AntiAlias'; $g.TextRenderingHint = 'AntiAliasGridFit'; $g.InterpolationMode = 'HighQualityBicubic'; return $g }
$navyInk = New-Object System.Drawing.SolidBrush (C 255 6 11 28)
$sf = New-Object System.Drawing.StringFormat; $sf.Alignment = 'Center'; $sf.LineAlignment = 'Center'

function Draw-Logo($g, [float]$x, [float]$y, [float]$s) {
    $p = RoundRect $g $x $y $s $s ($s * 0.24)
    $b = New-Object System.Drawing.Drawing2D.LinearGradientBrush((New-Object System.Drawing.PointF $x, $y), (New-Object System.Drawing.PointF ($x + $s), ($y + $s)), (C 255 255 138 31), (C 255 255 181 71))
    $g.FillPath($b, $p)
    $f = New-Object System.Drawing.Font('Segoe UI Black', ($s * 0.62), [System.Drawing.FontStyle]::Regular, [System.Drawing.GraphicsUnit]::Pixel)
    $g.DrawString('D', $f, $navyInk, (New-Object System.Drawing.RectangleF $x, ($y + $s * 0.03), $s, $s), $sf)
}

# --- Иконка 512×512 (телефоны, магазины, README)
$ic = New-Object System.Drawing.Bitmap 512, 512
$g = New-G $ic; Draw-Logo $g 0 0 512; $g.Dispose()
$ic.Save((Join-Path $root 'docs\icon.png'), [System.Drawing.Imaging.ImageFormat]::Png)
foreach ($d in @(@('mdpi',48),@('hdpi',72),@('xhdpi',96),@('xxhdpi',144),@('xxxhdpi',192))) {
    $dir = Join-Path $res ("mipmap-" + $d[0]); New-Item -ItemType Directory -Force $dir | Out-Null
    $b = New-Object System.Drawing.Bitmap $d[1], $d[1]; $gg = New-G $b
    $gg.DrawImage($ic, 0, 0, $d[1], $d[1]); $gg.Dispose()
    $b.Save((Join-Path $dir 'ic_launcher.png'), [System.Drawing.Imaging.ImageFormat]::Png); $b.Dispose()
}

# --- Баннер Android TV: 320×180 dp → xhdpi 640×360
$W = 640; $H = 360
$bn = New-Object System.Drawing.Bitmap $W, $H
$g = New-G $bn
$bg = New-Object System.Drawing.Drawing2D.LinearGradientBrush((New-Object System.Drawing.PointF 0, 0), (New-Object System.Drawing.PointF $W, $H), (C 255 18 32 72), (C 255 6 10 26))
$g.FillRectangle($bg, 0, 0, $W, $H)
$gp = New-Object System.Drawing.Drawing2D.GraphicsPath; $gp.AddEllipse(-160, -200, 560, 560)
$pg = New-Object System.Drawing.Drawing2D.PathGradientBrush($gp); $pg.CenterColor = (C 110 255 138 31); $pg.SurroundColors = @((C 0 255 138 31))
$g.FillPath($pg, $gp)
Draw-Logo $g 44 94 172
$white = [System.Drawing.Brushes]::White
$g.DrawString('Dredd', (New-Object System.Drawing.Font('Segoe UI Black', 64, [System.Drawing.FontStyle]::Regular, [System.Drawing.GraphicsUnit]::Pixel)), $white, 240, 88)
$zf = New-Object System.Drawing.Font('Segoe UI Black', 64, [System.Drawing.FontStyle]::Regular, [System.Drawing.GraphicsUnit]::Pixel)
$g.DrawString('Zapret', $zf, $white, 240, 160)
$tx = 240 + $g.MeasureString('Zapret', $zf).Width - 6; $ty = 184
# значок TV
$tb = New-Object System.Drawing.Drawing2D.LinearGradientBrush((New-Object System.Drawing.PointF 0, 0), (New-Object System.Drawing.PointF 100, 60), (C 255 255 138 31), (C 255 255 181 71))
$g.FillPath($tb, (RoundRect $g $tx $ty 96 54 12))
$g.DrawString('TV', (New-Object System.Drawing.Font('Segoe UI Black', 42, [System.Drawing.FontStyle]::Regular, [System.Drawing.GraphicsUnit]::Pixel)), $navyInk, (New-Object System.Drawing.RectangleF $tx, ($ty + 1), 96, 54), $sf)
$g.Dispose()
$dir = Join-Path $res 'drawable-xhdpi'; New-Item -ItemType Directory -Force $dir | Out-Null
$bn.Save((Join-Path $dir 'tv_banner.png'), [System.Drawing.Imaging.ImageFormat]::Png)
$bn.Save((Join-Path $root 'docs\tv-banner.png'), [System.Drawing.Imaging.ImageFormat]::Png)
Write-Host 'ok'
