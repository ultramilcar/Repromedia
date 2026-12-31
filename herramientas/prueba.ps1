# Instala en silencio, abre archivos reales, toma capturas y desinstala.
$ErrorActionPreference = 'Stop'
$raiz = (Get-Location).Path
$cap = "$raiz\capturas"; New-Item -ItemType Directory -Force $cap | Out-Null
Add-Type -AssemblyName System.Windows.Forms, System.Drawing
Add-Type @'
using System; using System.Runtime.InteropServices;
public static class U {
  [DllImport("user32.dll")] public static extern bool SetCursorPos(int x, int y);
  [DllImport("user32.dll")] public static extern void mouse_event(uint f, int dx, int dy, uint d, UIntPtr e);
  [DllImport("user32.dll")] public static extern bool SetForegroundWindow(IntPtr h);
  [DllImport("user32.dll")] public static extern bool GetWindowRect(IntPtr h, out R r);
  [DllImport("user32.dll")] public static extern bool SetProcessDPIAware();
  public struct R { public int l, t, r, b; }
}
'@
[U]::SetProcessDPIAware() | Out-Null
function Foto($n) {
  $b = [System.Windows.Forms.Screen]::PrimaryScreen.Bounds
  $i = New-Object System.Drawing.Bitmap $b.Width, $b.Height
  $g = [System.Drawing.Graphics]::FromImage($i); $g.CopyFromScreen(0, 0, 0, 0, $b.Size)
  $i.Save("$cap\$n.png"); $g.Dispose(); $i.Dispose()
}
function Clic($p, $x, $y) {
  $r = New-Object U+R; [U]::GetWindowRect($p.MainWindowHandle, [ref]$r) | Out-Null
  [U]::SetCursorPos($r.l + $x - 3, $r.t + $y) | Out-Null; Start-Sleep -Milliseconds 120
  [U]::SetCursorPos($r.l + $x, $r.t + $y) | Out-Null; Start-Sleep -Milliseconds 250
  [U]::mouse_event(2, 0, 0, 0, [UIntPtr]::Zero); Start-Sleep -Milliseconds 60
  [U]::mouse_event(4, 0, 0, 0, [UIntPtr]::Zero); Start-Sleep -Milliseconds 400
}

# ── Instalar ──
$p = Start-Process salida\Repromedia-Instalador.exe '/VERYSILENT /SUPPRESSMSGBOXES /LOG="instalar.log"' -PassThru -Wait
if ($p.ExitCode) { Get-Content instalar.log -Tail 40; throw "El instalador terminó con $($p.ExitCode)" }
$app = "$env:LOCALAPPDATA\Programs\Repromedia"; $exe = "$app\Repromedia.exe"
"Instalado: {0:N0} MB" -f ((Get-ChildItem $app -Recurse | Measure-Object Length -Sum).Sum / 1MB)
$c = 'HKCU:\Software\Classes'
foreach ($k in "$c\Repromedia.mp4\shell\open\command", "$c\Repromedia.mp3\DefaultIcon", "$c\.jpg\OpenWithProgids", 'HKCU:\Software\Repromedia\Capabilities\FileAssociations') {
  if (-not (Test-Path $k)) { throw "Falta $k" }
}
(Get-ItemProperty "$c\Repromedia.mp4\shell\open\command").'(default)'

# OpenGL por programa: el servidor de pruebas no tiene tarjeta gráfica.
$r = gh api repos/pal1000/mesa-dist-win/releases/latest | ConvertFrom-Json
$a = $r.assets | Where-Object { $_.name -match 'release-msvc\.7z$' } | Select-Object -First 1
Invoke-WebRequest $a.browser_download_url -OutFile mesa.7z
7z x mesa.7z -omesa x64 -y | Out-Null
Copy-Item mesa\x64\opengl32.dll, mesa\x64\libgallium_wgl.dll $app
$env:GALLIUM_DRIVER = 'llvmpipe'

$m = "$raiz\prueba"; Copy-Item entrada\muestras $m -Recurse
New-Item -ItemType Directory -Force "$env:APPDATA\Repromedia" | Out-Null
function Abrir($arch, $seg = 6) {
  $t = [Diagnostics.Stopwatch]::StartNew()
  $q = if ($arch) { Start-Process $exe "`"$m\$arch`"" -PassThru } else { Start-Process $exe -PassThru }
  while (-not $q.HasExited -and $q.MainWindowHandle -eq 0 -and $t.Elapsed.TotalSeconds -lt 20) { Start-Sleep -Milliseconds 50; $q.Refresh() }
  $v = $t.ElapsedMilliseconds
  Start-Sleep $seg
  if ($q.HasExited) {
    Get-Content "$env:APPDATA\Repromedia\ultimo-error.txt" -ErrorAction SilentlyContinue
    throw "Repromedia se cerró al abrir «$arch»"
  }
  $q.Refresh(); [U]::SetForegroundWindow($q.MainWindowHandle) | Out-Null
  Write-Host ("{0,-24} ventana en {1} ms, {2:N0} MB de memoria" -f $arch, $v, ($q.WorkingSet64 / 1MB))
  $q
}
function Cerrar($q) { $q.CloseMainWindow() | Out-Null; if (-not $q.WaitForExit(8000)) { $q.Kill(); throw 'No se cerró a tiempo' } }

$q = Abrir ''; Foto '01-primera-vez'; Cerrar $q
'{"predeterminado_visto":true}' | Set-Content "$env:APPDATA\Repromedia\ajustes.json"
$q = Abrir 'a.mp3'; Foto '02-audio'; Cerrar $q
$q = Abrir 'Película ñandú.mp4'; Clic $q 400 300; Foto '03-video'
# Las franjas alrededor del video llevan el gris del programa, no negro.
$w = New-Object U+R; [U]::GetWindowRect($q.MainWindowHandle, [ref]$w) | Out-Null
$f = New-Object System.Drawing.Bitmap "$cap\03-video.png"
$xm = [int](($w.l + $w.r) / 2); $ym = [int](($w.t + $w.b) / 2)
'Colores hacia abajo: ' + ((@(for ($y = $w.t + 34; $y -lt $w.b - 10; $y += 12) { $f.GetPixel($xm, $y).Name.Substring(2) }) | Select-Object -Unique) -join ' ')
'Colores hacia la derecha: ' + ((@(for ($x = $w.l + 12; $x -lt $w.r - 12; $x += 12) { $f.GetPixel($x, $ym - 120).Name.Substring(2) }) | Select-Object -Unique) -join ' ')
$f.Dispose()
[System.Windows.Forms.SendKeys]::SendWait('e'); Start-Sleep 1; Foto '04-tramo'
# Un segundo archivo de audio debe abrirse en la misma ventana.
$z = Start-Process $exe "`"$m\a.flac`"" -PassThru
[System.Windows.Forms.SendKeys]::SendWait('{ESC}')
if (-not $z.WaitForExit(6000)) { throw 'La segunda instancia no entregó el archivo' }
$z = Start-Process $exe "`"$m\a.flac`"" -PassThru; $z.WaitForExit(6000) | Out-Null
Start-Sleep 2; Foto '05-misma-ventana'; Cerrar $q
$q = Abrir 'i.png' 3; Clic $q 400 300; Foto '06-imagen'
[System.Windows.Forms.SendKeys]::SendWait('e'); Start-Sleep 1; Foto '07-editar-imagen'; Cerrar $q
if (Test-Path "$env:APPDATA\Repromedia\ultimo-error.txt") { Get-Content "$env:APPDATA\Repromedia\ultimo-error.txt"; throw 'Hubo un fallo interno' }

# ── Actualizar con el programa abierto ──
$q = Abrir 'a.mp3' 3
Start-Process salida\Repromedia-Instalador.exe '/SILENT /SUPPRESSMSGBOXES /NORESTART /CLOSEAPPLICATIONS /ACTUALIZAR'
# Sin -Wait: PowerShell esperaría también a que se cerrara el Repromedia que se vuelve a abrir.
for ($k = 0; $k -lt 60 -and -not ($q.HasExited -and (Get-Process Repromedia -ErrorAction SilentlyContinue)); $k++) { Start-Sleep 1 }
Start-Sleep 4
if (-not $q.HasExited) { throw 'La actualización no cerró la versión anterior' }
$n = @(Get-Process Repromedia -ErrorAction SilentlyContinue)
if ($n.Count -ne 1) { throw "Después de actualizar hay $($n.Count) ventanas" }
Foto '08-actualizado'; Cerrar $n[0]; 'Actualización correcta'

# ── Iconos y miniaturas en el Explorador ──
Add-Type @'
using System; using System.Text; using System.Runtime.InteropServices;
public static class A {
  [DllImport("shlwapi.dll", CharSet=CharSet.Unicode)] static extern int AssocQueryStringW(int f, int s, string a, string e, StringBuilder o, ref int n);
  public static string Q(int s, string a) { var o = new StringBuilder(1024); int n = 1024; int r = AssocQueryStringW(0, s, a, null, o, ref n); return r == 0 ? o.ToString() : "0x" + r.ToString("x"); }
}
'@
$ext = 'mp4', 'mkv', 'avi', 'mp3', 'm4a', 'wav', 'png', 'jpg', 'webp', 'bmp'
foreach ($e in $ext) {
  # En este equipo de pruebas se simula que el usuario ya eligió Repromedia.
  Remove-Item "HKCU:\Software\Microsoft\Windows\CurrentVersion\Explorer\FileExts\.$e" -Recurse -Force -ErrorAction SilentlyContinue
  $k = "Registry::HKEY_LOCAL_MACHINE\Software\Classes\.$e"
  if (-not (Test-Path $k)) { New-Item $k -Force | Out-Null }
  Set-ItemProperty $k '(default)' "Repromedia.$e"
  Remove-Item "$k\OpenWithProgids" -Recurse -Force -ErrorAction SilentlyContinue
}
# Windows Server trae las miniaturas apagadas; en Windows 11 vienen encendidas.
$av = 'HKCU:\Software\Microsoft\Windows\CurrentVersion\Explorer\Advanced'
Set-ItemProperty $av IconsOnly 0 -Type DWord; Set-ItemProperty $av ShowTypeOverlay 1 -Type DWord
Start-Process $exe '--registrar' -Wait
Get-Process explorer | Stop-Process -Force; Start-Sleep 4
if (-not (Get-Process explorer -ErrorAction SilentlyContinue)) { Start-Process explorer; Start-Sleep 4 }
foreach ($e in 'mp4', 'mp3', 'png', 'webp', 'flv', 'tga') {
  "{0}: progid={1} tipo={2} icono={3} abre={4}" -f $e, [A]::Q(20, ".$e"), [A]::Q(3, ".$e"), [A]::Q(15, ".$e"), [A]::Q(2, ".$e")
}
$v = "$raiz\vista"; New-Item -ItemType Directory -Force $v | Out-Null
Copy-Item "$m\Película ñandú.mp4", "$m\v.mkv", "$m\v.avi", "$m\v.flv", "$m\a.mp3", "$m\a.m4a", "$m\a.wav", "$m\a.flac", "$m\i.png", "$m\i.jpg", "$m\i.webp", "$m\i.bmp", "$m\i.tga", "$m\i.gif" $v
Copy-Item "$m\i.jfif", "$m\v.webm", "$m\v.f4v" $v
# Audio con carátula: debe verse con el icono de audio.
Copy-Item "$m\caratula.m4a" "$v\con carátula.m4b"
$ph = 'HKLM:\SOFTWARE\Microsoft\Windows\CurrentVersion\PropertySystem\PropertyHandlers'
New-Item "$ph\.m4b" -Force -Value (Get-ItemProperty "$ph\.m4a").'(default)' | Out-Null
# Este Windows reserva MP4 y JPG para sus programas; dos extensiones inventadas usan las reglas de Repromedia para esos tipos.
$l = 'Registry::HKEY_LOCAL_MACHINE\Software\Classes'
New-Item "$l\.rmfoto" -Force -Value 'Repromedia.jpg' | Out-Null; New-Item "$l\.rmvideo" -Force -Value 'Repromedia.mp4' | Out-Null
New-Item "$ph\.rmvideo" -Force -Value (Get-ItemProperty "$ph\.mp4").'(default)' | Out-Null
Copy-Item "$m\i.jpg" "$v\0 foto.rmfoto"; Copy-Item "$m\Película ñandú.mp4" "$v\0 video.rmvideo"
$sh = New-Object -ComObject Shell.Application
$sh.Open($v); Start-Sleep 6
$w = $sh.Windows() | Where-Object { $_.LocationURL -like '*vista*' } | Select-Object -First 1
if ($w) { $w.Left = 0; $w.Top = 0; $w.Width = 1020; $w.Height = 740; $w.Document.CurrentViewMode = 1; $w.Document.IconSize = 128; Start-Sleep 2; $w.Refresh() }
Start-Sleep 12; Foto '08-explorador'
if ($w) { $w.Document.CurrentViewMode = 4; Start-Sleep 3; Foto '09-explorador-lista'; $w.Quit() }

# ── Pantalla de Windows para elegirlo como predeterminado ──
Start-Process 'ms-settings:defaultapps?registeredAppUser=Repromedia'; Start-Sleep 9; Foto '10-configuracion'
Get-Process SystemSettings -ErrorAction SilentlyContinue | Stop-Process -Force

# ── Desinstalar ──
Start-Process "$app\unins000.exe" '/VERYSILENT /SUPPRESSMSGBOXES' -Wait; Start-Sleep 3
if (Test-Path "$c\Repromedia.mp4") { throw 'Quedaron registros después de desinstalar' }
'Todo bien'
