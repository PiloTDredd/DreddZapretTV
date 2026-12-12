# Обложка для GitHub (Settings → Social preview), 1280×640, в стиле Windows-версии DreddZapret.
# Берёт снимок экрана с ТВ из docs\tv-main.png. Запуск: powershell -ExecutionPolicy Bypass -File tools\make-social.ps1
Add-Type -AssemblyName System.Drawing

$root = Join-Path $PSScriptRoot '..'
$W = 1280; $H = 640
$bmp = New-Object System.Drawing.Bitmap $W, $H
$g = [System.Drawing.Graphics]::FromImage($bmp)
$g.SmoothingMode = 'AntiAlias'
$g.InterpolationMode = 'HighQualityBicubic'
$g.TextRenderingHint = 'AntiAliasGridFit'

function RoundRect([float]$x, [float]$y, [float]$w, [float]$h, [float]$r) {
    $p = New-Object System.Drawing.Drawing2D.GraphicsPath
    $d = $r * 2
    $p.AddArc($x, $y, $d, $d, 180, 90)
    $p.AddArc($x + $w - $d, $y, $d, $d, 270, 90)
    $p.AddArc($x + $w - $d, $y + $h - $d, $d, $d, 0, 90)
    $p.AddArc($x, $y + $h - $d, $d, $d, 90, 90)
    $p.CloseFigure()
    return $p
}
function Font([string]$family, [float]$size, [string]$style = 'Regular') {
    try { return New-Object System.Drawing.Font($family, $size, [System.Drawing.FontStyle]$style, [System.Drawing.GraphicsUnit]::Pixel) }
    catch { return New-Object System.Drawing.Font('Segoe UI', $size, [System.Drawing.FontStyle]$style, [System.Drawing.GraphicsUnit]::Pixel) }
}
function C([int]$a, [int]$r, [int]$gg, [int]$b) { [System.Drawing.Color]::FromArgb($a, $r, $gg, $b) }

# --- Фон: тёмно-синий градиент + свечение: оранжевое справа (ТВ), синее сверху
$bg = New-Object System.Drawing.Drawing2D.LinearGradientBrush(
    (New-Object System.Drawing.PointF 0, 0), (New-Object System.Drawing.PointF $W, $H), (C 255 16 26 58), (C 255 6 10 22))
$g.FillRectangle($bg, 0, 0, $W, $H)
function Glow([float]$x, [float]$y, [float]$d, $color) {
    $p = New-Object System.Drawing.Drawing2D.GraphicsPath
    $p.AddEllipse($x, $y, $d, $d)
    $b = New-Object System.Drawing.Drawing2D.PathGradientBrush($p)
    $b.CenterColor = $color
    $b.SurroundColors = @((C 0 $color.R $color.G $color.B))
    $g.FillPath($b, $p)
}
Glow 600 -120 900 (C 70 255 138 31)
Glow -300 -400 900 (C 60 47 107 255)

# --- Телевизор справа: рамка, экран со снимком приложения, ножка
$tx = 600; $ty = 118; $tw = 640; $th = 360
for ($i = 1; $i -le 7; $i++) {
    $sh = RoundRect ($tx - $i*3) ($ty - $i*3 + 12) ($tw + $i*6) ($th + $i*6) (16 + $i*3)
    $g.FillPath((New-Object System.Drawing.SolidBrush (C 16 0 0 0)), $sh)
}
$bezel = RoundRect ($tx - 10) ($ty - 10) ($tw + 20) ($th + 20) 16
$g.FillPath((New-Object System.Drawing.SolidBrush (C 255 12 14 22)), $bezel)
$g.DrawPath((New-Object System.Drawing.Pen (C 90 255 255 255), 1.5), $bezel)
$shot = [System.Drawing.Image]::FromFile((Join-Path $root 'docs\tv-main.png'))
$screen = RoundRect $tx $ty $tw $th 6
$state = $g.Save(); $g.SetClip($screen)
$g.DrawImage($shot, (New-Object System.Drawing.Rectangle $tx, $ty, $tw, $th))
$g.Restore($state); $shot.Dispose()
# ножка
$g.FillPath((New-Object System.Drawing.SolidBrush (C 255 20 24 36)), (RoundRect ($tx + $tw/2 - 18) ($ty + $th + 10) 36 34 4))
$g.FillPath((New-Object System.Drawing.SolidBrush (C 255 20 24 36)), (RoundRect ($tx + $tw/2 - 120) ($ty + $th + 42) 240 12 6))

# --- Логотип приложения: оранжевый квадрат с «D»
$logo = RoundRect 64 84 116 116 30
$lb = New-Object System.Drawing.Drawing2D.LinearGradientBrush(
    (New-Object System.Drawing.PointF 64, 84), (New-Object System.Drawing.PointF 180, 200), (C 255 255 138 31), (C 255 255 181 71))
$g.FillPath($lb, $logo)
$sf = New-Object System.Drawing.StringFormat; $sf.Alignment = 'Center'; $sf.LineAlignment = 'Center'
$g.DrawString('D', (Font 'Segoe UI Black' 72), (New-Object System.Drawing.SolidBrush (C 255 6 11 28)), (New-Object System.Drawing.RectangleF 64, 88, 116, 116), $sf)

# --- Текст
$white = [System.Drawing.Brushes]::White
$soft = New-Object System.Drawing.SolidBrush (C 255 214 220 235)
$orange = New-Object System.Drawing.SolidBrush (C 255 255 165 60)
$muted = New-Object System.Drawing.SolidBrush (C 255 138 146 168)

$title = Font 'Segoe UI Black' 62
$g.DrawString('DREDDZAPRET', $title, $white, 56, 226)
$tw2 = $g.MeasureString('DREDDZAPRET', $title).Width
# Значок TV в фирменном оранжевом
$bx = 56 + $tw2 - 4; $by = 246
$g.FillPath($lb, (RoundRect $bx $by 78 52 10))
$g.DrawString('TV', (Font 'Segoe UI Black' 38), (New-Object System.Drawing.SolidBrush (C 255 6 11 28)), (New-Object System.Drawing.RectangleF $bx, ($by + 1), 78, 52), $sf)

$g.DrawString("YouTube на телевизоре`nбез тормозов", (Font 'Segoe UI Semibold' 34), $soft, 62, 318)
$g.DrawString('одна кнопка · автоподбор · 4K', (Font 'Segoe UI' 21), $orange, 64, 424)
$g.DrawString('Android TV · бесплатно', (Font 'Segoe UI' 19), $muted, 64, 458)
$g.DrawString('github.com/PiloTDredd', (Font 'Segoe UI' 21), $muted, 64, 560)

$out = Join-Path $root 'docs\social-preview.png'
$bmp.Save($out, [System.Drawing.Imaging.ImageFormat]::Png)
$g.Dispose(); $bmp.Dispose()
Write-Host "Готово: $out"
