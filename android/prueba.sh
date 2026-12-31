#!/bin/bash
# Prueba completa en el emulador. Uso: prueba.sh <carpeta de capturas>
set -uo pipefail
sal="$1"; final="$2"; mkdir -p "$sal"; P=com.bernardofunes.repromedia
adb wait-for-device; adb root >/dev/null 2>&1; sleep 2; adb wait-for-device
adb shell settings put global window_animation_scale 1; adb shell settings put secure immersive_mode_confirmations confirmed; adb shell settings put system screen_off_timeout 1800000
adb shell cmd overlay enable com.android.internal.systemui.navbar.threebutton >/dev/null 2>&1

m="$RUNNER_TEMP/medios"; mkdir -p "$m/Camera" "$m/WhatsApp Images" "$m/Movies" "$m/Screenshots"
F="ffmpeg -hide_banner -loglevel error -y"; A="-f lavfi -i sine=440:r=44100:d=40"
H="-c:v libx264 -preset veryfast -g 60 -pix_fmt yuv420p -c:a aac -shortest"
esc(){ echo "gradients=s=$1:c0=$2:c1=$3:c2=$4:n=3:seed=$5:speed=0.02:d=40:r=30"; }
$F -f lavfi -i "$(esc 1920x1080 0x0b2a3a 0x5d8aa8 0xe8c07d 3)" $A $H "$m/Camera/prueba costa.mp4"
$F -f lavfi -i "$(esc 1080x1920 0x3a1c40 0xb5637a 0xf2b880 5)" $A $H "$m/Camera/prueba vertical.mp4"
$F -f lavfi -i "$(esc 1280x720 0x12343b 0x2d6a4f 0xb7e4c7 9)" $A $H "$m/Movies/prueba pelicula.mkv"
$F -f lavfi -i "$(esc 1280x720 0x22223b 0x4a4e69 0xf2e9e4 12)" $A $H "$m/Movies/clase grabada.mp4"
i=0; for c in "0x1b3a4b 0x9fb8ad 0xf4d6a0" "0x2b2d42 0x8d99ae 0xedf2f4" "0x3d2645 0x832161 0xf0eff4" "0x14342b 0x60935d 0xbbdfc5" "0x5f0f40 0xfb8b24 0xe36414" "0x0d3b66 0xfaf0ca 0xf4d35e" "0x283618 0x606c38 0xdda15e" "0x003049 0xd62828 0xf77f00" "0x432818 0xbb9457 0xffe6a7" "0x10002b 0x7b2cbf 0xe0aaff" "0x184e77 0x34a0a4 0xd9ed92" "0x2f3e46 0x84a98c 0xcad2c5"; do
  i=$((i+1)); set -- $c; t=$([ $((i%4)) = 0 ] && echo 1500x2000 || echo 2400x1600)
  d=$([ $i -gt 9 ] && echo "Screenshots" || { [ $i -gt 6 ] && echo "WhatsApp Images" || echo Camera; })
  $F -f lavfi -i "gradients=s=$t:c0=$1:c1=$2:c2=$3:n=3:seed=$i:d=1" -vf "noise=alls=6" -frames:v 1 -q:v 3 "$m/$d/foto $i.jpg"
done
adb shell mkdir -p /sdcard/DCIM/Camera /sdcard/Movies "/sdcard/Pictures/WhatsApp\ Images" /sdcard/Pictures/Screenshots
adb push "$m/WhatsApp Images/." "/sdcard/Pictures/WhatsApp Images/" >/dev/null; adb push "$m/Screenshots/." /sdcard/Pictures/Screenshots/ >/dev/null
adb push "$m/Movies/." /sdcard/Movies/ >/dev/null; adb push "$m/Camera/." /sdcard/DCIM/Camera/ >/dev/null
adb shell content call --uri content://media --method scan_volume --arg external_primary >/dev/null; sleep 5

adb install -r -t app/build/outputs/apk/debug/app-debug.apk || exit 1
adb install -r -t app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk || exit 1
adb shell am start -W -n $P/.MainActivity | grep -E "TotalTime|Error"; sleep 3; adb exec-out screencap -p > "$sal/00-permiso.png"; adb shell am force-stop $P
for x in READ_MEDIA_IMAGES READ_MEDIA_VIDEO ACCESS_MEDIA_LOCATION; do adb shell pm grant $P android.permission.$x; done
adb logcat -c
fallo=0
for c in BovedaPrueba Recorrido; do
  adb shell am instrument -w -e class $P.$c $P.test/androidx.test.runner.AndroidJUnitRunner | tee "$RUNNER_TEMP/$c.txt"
  grep -q "^OK (" "$RUNNER_TEMP/$c.txt" || fallo=1
done
adb pull /sdcard/Android/data/$P/files/capturas/. "$sal/" >/dev/null 2>&1
echo "── Cortes de 0:03 a 0:07 ──"
adb pull /sdcard/Android/data/$P/files/cortes "$RUNNER_TEMP/" >/dev/null 2>&1
for f in "$RUNNER_TEMP"/cortes/*; do
  n="$(basename "$f")"; o="$(find "$m" -name "$n")"
  echo "$n: $(ffprobe -v error -show_entries stream=codec_type,start_time,duration -of csv=p=0 "$f" | tr '\n' ' ')"
  { $F -i "$f" -frames:v 1 "$RUNNER_TEMP/a.png"; $F -ss 3 -i "$o" -frames:v 1 "$RUNNER_TEMP/b.png"; } 2>/dev/null
  echo "   primer cuadro: $(ffmpeg -hide_banner -i "$RUNNER_TEMP/a.png" -i "$RUNNER_TEMP/b.png" -lavfi psnr -f null - 2>&1 | grep -oE "average:[^ ]+")  cuadros: $(ffmpeg -hide_banner -i "$f" -map 0:v -f null - 2>&1 | grep -oE "frame= *[0-9]+" | tail -1)"
done
adb logcat -d > "$sal/registro.txt"; grep -E "FATAL|E AndroidRuntime|Prueba |repromedia.*Exception" "$sal/registro.txt" | tail -60
adb shell dumpsys meminfo $P | grep -E "TOTAL PSS" | head -1

echo "── Actualización sobre la propia aplicación ──"
fecha() { adb shell dumpsys package $P | grep -m1 lastUpdateTime; }
adb shell appops set $P REQUEST_INSTALL_PACKAGES allow; antes="$(fecha)"; sleep 1
adb shell am instrument -w -e class $P.Instalacion $P.test/androidx.test.runner.AndroidJUnitRunner | tail -8; sleep 6
if [ "$antes" != "$(fecha)" ]; then echo "Instalada encima: bien"; else echo "No se instaló"; fallo=1; fi

echo "── Versión final (reducida) ──"
adb uninstall $P.test >/dev/null; adb uninstall $P >/dev/null
adb install -r "$final" || exit 1
for x in READ_MEDIA_IMAGES READ_MEDIA_VIDEO ACCESS_MEDIA_LOCATION; do adb shell pm grant $P android.permission.$x; done
adb logcat -c
python3 herramientas/final.py "$sal" || fallo=1
python3 - "$sal/32-final-protegida.png" <<'PY' || fallo=1
import subprocess, sys
# Con la pantalla protegida, la captura sale en negro.
b = subprocess.run(["ffmpeg", "-v", "error", "-i", sys.argv[1], "-vf", "crop=iw*0.8:ih*0.6,scale=1:1", "-f", "rawvideo", "-pix_fmt", "rgb24", "-"], capture_output=True).stdout
print("Captura de la bóveda:", list(b)); sys.exit(0 if len(b) == 0 or max(b) < 4 else "La bóveda se puede capturar")
PY
adb logcat -d | grep -A25 "FATAL EXCEPTION" | head -60
exit $fallo
