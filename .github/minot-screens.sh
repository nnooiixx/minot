#!/usr/bin/env bash
# Fresh emulator only. The test interactions do not require a Google account.
set -euo pipefail
pkg=fr.minot.test.v040
snap() {
  sleep 1
  adb exec-out screencap -p > "android-$1.png"
  echo "Capture $1"
}
tap() {
  for attempt in 1 2 3; do
    adb shell uiautomator dump /sdcard/minot.xml >/dev/null || true
    if xy=$(adb exec-out cat /sdcard/minot.xml | python3 -c '
import re,sys,xml.etree.ElementTree as ET
root=ET.fromstring(sys.stdin.read())
for el in root.iter("node"):
    if any(el.get(k,"").startswith(sys.argv[1]) for k in ("text","content-desc")):
        x,y,u,v=map(int,re.findall(r"\d+",el.attrib["bounds"]))
        if u>x and v>y:
            print((x+u)//2,(y+v)//2)
            sys.exit(0)
sys.exit(1)' "$1"); then
      adb shell input tap $xy
      sleep 1
      return 0
    fi
    sleep 1
  done
  echo "Introuvable $1"
  return 1
}
trap 'adb logcat -d -b crash | tail -70' EXIT
adb shell wm size 720x1520
adb shell wm density 300
adb shell cmd uimode night no
adb install -r Minot-0.4.0-test.apk
adb shell am start -W -n "$pkg/fr.minot.MainActivity"
sleep 3
snap bienvenue
adb shell cmd uimode night yes
sleep 2
snap nuit
tap "Passer"
snap accueil
tap "Modèles"
snap modeles
tap "Qwen3 0.6B"
snap fiche
adb shell input keyevent BACK
sleep 1
adb shell input keyevent BACK
sleep 1
tap "Menu"
snap menu
tap "Réglages"
snap reglages
tap "Clair"
sleep 1
adb shell input keyevent BACK
sleep 1
snap jour
# Exercise the real download and local model if the remote mirror is available.
if tap "Télécharger"; then
  sleep 3
  snap transfert
  for i in $(seq 1 28); do
    if adb shell run-as "$pkg" ls files/models/Qwen3-0.6B.litertlm >/dev/null 2>&1; then
      sleep 2
      snap discussion
      adb shell cmd uimode night yes
      tap "Trouver des idées" || break
      adb shell input text "un%spique-nique"
      sleep 1
      tap "Envoyer" || break
      sleep 24
      snap reponse
      break
    fi
    sleep 3
  done
fi
