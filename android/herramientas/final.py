#!/usr/bin/env python3
"""Recorre la versión final (reducida y sin modo de pruebas) en el emulador: bóveda, pantalla protegida y corte de video."""
import re
import subprocess
import sys
import time
import xml.etree.ElementTree as ET

P = "com.bernardofunes.repromedia"
sal = sys.argv[1]


def adb(*a):
    return subprocess.run(["adb", *a], capture_output=True).stdout


def nodos():
    adb("shell", "rm", "-f", "/sdcard/v.xml")
    adb("shell", "uiautomator", "dump", "/sdcard/v.xml")
    x = adb("exec-out", "cat", "/sdcard/v.xml")
    try:
        return [n.attrib for n in ET.fromstring(x).iter("node")]
    except ET.ParseError:
        return []


def busca(patron, s=40):
    fin = time.time() + s
    while time.time() < fin:
        for n in nodos():
            if re.fullmatch(patron, n["text"]) or re.fullmatch(patron, n["content-desc"]):
                x0, y0, x1, y1 = map(int, re.findall(r"\d+", n["bounds"]))
                return (x0 + x1) // 2, (y0 + y1) // 2
        time.sleep(.5)
    foto("error-final")
    print("En pantalla:", [n["text"] or n["content-desc"] for n in nodos() if n["text"] or n["content-desc"]])
    sys.exit(f"No aparece {patron}")


def toca(patron, s=40):
    x, y = busca(patron, s)
    adb("shell", "input", "tap", str(x), str(y))
    time.sleep(.6)


def foto(n):
    with open(f"{sal}/{n}.png", "wb") as f:
        f.write(adb("exec-out", "screencap", "-p"))


def pin(p):
    for d in p:
        toca(d)
    toca("Aceptar")


def abrir():
    adb("shell", "am", "start", "-W", "-n", f"{P}/.MainActivity")


abrir()
busca("Recientes")
foto("30-final")
toca("Bóveda")
busca("Cree el PIN de su bóveda")
pin("2580")
busca("Repita el PIN")
pin("2580")
busca("0 archivos protegidos")
toca("Agregar a la bóveda")
toca("Imagen de .*")
toca("Guardar 1 archivo")
toca("(?i)allow|permitir", 60)
busca("1 archivo protegido")
time.sleep(1)
foto("32-final-protegida")
adb("shell", "am", "force-stop", P)
abrir()
toca("Bóveda")
busca("Escriba su PIN")
pin("2580")
toca("Imagen protegida")
busca("Sacar")
print("Bóveda de la versión final: bien")

adb("shell", "am", "force-stop", P)
def videos():
    # Los que aún se escriben llevan el prefijo .pending
    r = adb("shell", "find", "/sdcard/DCIM", "/sdcard/Movies", "-type", "f", "-name", "'*.m*'", "-size", "+20k").decode().splitlines()
    return {f for f in r if ".pending" not in f and ".trashed" not in f}


antes = videos()
abrir()
toca("Video de .*")
time.sleep(4)
# Con el video en pausa los controles no se ocultan. El primer toque los muestra y el segundo pausa;
# si ya estaban a la vista, en la siguiente vuelta se prueba con uno solo.
w, h = map(int, re.findall(r"(\d+)x(\d+)", adb("shell", "wm", "size").decode())[-1])
for i in range(8):
    for _ in range(2 - i % 2):
        adb("shell", "input", "tap", str(w // 2), str(h // 2))
        time.sleep(.7)
    if any(v["content-desc"] == "Reproducir" for v in nodos()):
        break
toca("Editar: guardar un tramo")
toca("Guardar copia")
fin = time.time() + 60
while not videos() - antes and time.time() < fin:
    time.sleep(1)
if len(videos() - antes) != 1:
    foto("error-final")
    sys.exit(f"No se guardó el tramo: {videos() - antes}")
print("Corte de video de la versión final: bien")
