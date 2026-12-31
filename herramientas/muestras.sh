#!/bin/bash
# Genera archivos de prueba de muchos formatos. Uso: muestras.sh <carpeta>
set -uo pipefail
mkdir -p "$1"; cd "$1"
F="ffmpeg -hide_banner -loglevel error -y"
V="-f lavfi -i testsrc2=s=640x360:r=25:d=12"; A="-f lavfi -i sine=440:r=44100:d=12"
b(){ local o="$1"; shift; $F "$@" "$o" || { rm -f "$o"; echo "sin muestra: $o"; }; }
H="-c:v libx264 -preset veryfast -g 50 -pix_fmt yuv420p"
b "Película ñandú.mp4" $V $A $H -c:a aac
for e in mkv mov m4v; do b "v.$e" $V $A $H -c:a aac; done
b v.f4v $V $A $H -c:a aac -f mp4
b v.ts $V $A $H -c:a aac; b v.m2ts $V $A $H -c:a ac3; b v.mts $V $A $H -c:a ac3 -f mpegts
b v.flv $V $A $H -c:a aac
b v.avi $V $A -c:v mpeg4 -g 50 -c:a mp3; b v.divx $V $A -c:v mpeg4 -g 50 -c:a mp3 -f avi
b v.wmv $V $A -c:v wmv2 -g 50 -c:a wmav2; b v.asf $V $A -c:v wmv2 -g 50 -c:a wmav2
b v.webm $V $A -c:v libvpx -g 50 -b:v 1M -deadline realtime -c:a libvorbis
b v.ogv $V $A -c:v libtheora -g 50 -q:v 6 -c:a libvorbis
b v.mpg $V $A -c:v mpeg2video -g 25 -c:a mp2; b v.vob $V $A -c:v mpeg2video -g 25 -c:a ac3
b v.m2v $V -c:v mpeg2video -g 25; b v.m1v $V -c:v mpeg1video -g 25
b v.3gp $V $A $H -c:a aac; b v.nut $V $A $H -c:a aac
b v.mxf $V -f lavfi -i sine=440:r=48000:d=12 -c:v mpeg2video -g 25 -c:a pcm_s16le
b v.rm -f lavfi -i testsrc2=s=352x288:r=25:d=12 $A -c:v rv10 -g 50 -c:a ac3
b a.mp3 $A -c:a libmp3lame; b a.m4a $A -c:a aac; b a.m4b $A -c:a aac -f ipod; b a.wav $A; b a.flac $A
b a.ogg $A -c:a libvorbis; b a.oga $A -c:a libvorbis; b a.opus $A -c:a libopus; b a.spx $A -c:a libspeex -ar 16000 -ac 1
b a.aac $A -c:a aac; b a.wma $A -c:a wmav2; b a.aif $A; b a.aiff $A; b a.au $A; b a.caf $A
b a.wv $A; b a.tta $A; b a.mka $A -c:a aac; b a.mp2 $A; b a.ac3 $A; b a.eac3 $A
b a.dts $A -c:a dca -strict -2 -ar 48000 -ac 2; b a.ra $A -c:a ac3 -f rm
python3 - <<'P'
from PIL import Image
i=Image.new('RGB',(640,400),(230,30,30)); i.paste((30,30,230),(320,0,640,400)); i.save('i.png')
for e in ['jpg','jpeg','bmp','tif','tiff','webp','gif','tga','ppm','ico','dds','pcx','jfif','jp2']:
    try: i.save('i.'+e, **({'sizes':[(256,160)]} if e=='ico' else {'format':'JPEG'} if e=='jfif' else {}))
    except Exception as x: print('sin muestra', e, x)
j=i.transpose(Image.ROTATE_90); x=j.getexif(); x[274]=6; j.save('girada.jpg',exif=x)
i.save('anim.gif',save_all=True,append_images=[Image.eval(i,lambda v:v//2+20),i],duration=100); i.save('anim.webp',save_all=True,append_images=[Image.eval(i,lambda v:v//2+20)],duration=100)
P
echo '<svg xmlns="http://www.w3.org/2000/svg" width="640" height="400"><rect width="320" height="400" fill="#e61e1e"/><rect x="320" width="320" height="400" fill="#1e1ee6"/></svg>' > i.svg
b i.avif -i i.png -c:v libaom-av1 -still-picture 1 -cpu-used 8; b i.jxl -i i.png -c:v libjxl; b i.exr -i i.png -pix_fmt gbrpf32le; b i.qoi -i i.png
b caratula.m4a $A -i i.png -map 0 -map 1 -c:a aac -c:v mjpeg -pix_fmt yuvj420p -disposition:v attached_pic -metadata title=Prueba
command -v convert >/dev/null && convert i.png i.psd
command -v heif-enc >/dev/null && heif-enc -q 90 i.png -o i.heic >/dev/null 2>&1
ls | wc -l
