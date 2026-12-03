# Portraets der Kongressmitglieder fuer Copytrading, beim Bauen geholt und als Dateien in die App gelegt.
# Quelle: amtliche, gemeinfreie Portraets des U.S. Government Publishing Office in der Sammlung unitedstates/images
# (https://unitedstates.github.io/images/congress/225x275/<Bioguide-Kennung>.jpg). Die App ruft diese Adresse nicht ab,
# sie liest nur die mitgelieferten Dateien (assets/copytrading/kongress/<Kennung>.jpg).
# Aufruf: python -I kongress_bilder.py <kongress.json> <zielordner> [pause_sekunden]
# Schon vorhandene Bilder bleiben; Bilder von Kennungen, die nicht mehr in der Liste stehen, werden entfernt (nur bei plausibler Liste).
# Endet mit Code 3 bei HTTP 403 oder 429. Pillow verkleinert auf 180 Pixel Breite (JPEG, Qualitaet 78).
# Ausgabe: Zeile "Abrufe unitedstates.github.io: N".

import io
import json
import os
import re
import sys
import time
import urllib.error
import urllib.request

sys.stdout.reconfigure(encoding="utf-8")

DATEI, ZIEL = sys.argv[1:3]
PAUSE = float(sys.argv[3]) if len(sys.argv) > 3 else 0.4
BASIS = "https://unitedstates.github.io/images/congress/225x275/"
UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/130.0 Safari/537.36"
KENNUNG = re.compile(r"^[A-Z][0-9]{6}$")
BREITE = 180

try:
    from PIL import Image
except ImportError:
    Image = None


def verkleinern(daten):
    if Image is None:
        return daten
    bild = Image.open(io.BytesIO(daten)).convert("RGB")
    if bild.width > BREITE:
        bild = bild.resize((BREITE, round(bild.height * BREITE / bild.width)), Image.LANCZOS)
    aus = io.BytesIO()
    bild.save(aus, "JPEG", quality=78, optimize=True, progressive=True)
    return aus.getvalue()


def main():
    with open(DATEI, encoding="utf-8") as f:
        d = json.load(f)
    ids = []
    for m in d.get("aktuell", []) + d.get("ehemalig", []):
        i = m.get("id", "")
        if KENNUNG.match(i) and i not in ids:
            ids.append(i)
    os.makedirs(ZIEL, exist_ok=True)
    abrufe = neu = fehlt = 0
    for i in ids:
        ziel = os.path.join(ZIEL, i + ".jpg")
        if os.path.exists(ziel):
            continue
        if abrufe:
            time.sleep(PAUSE)
        abrufe += 1
        try:
            req = urllib.request.Request(BASIS + i + ".jpg", headers={"User-Agent": UA})
            with urllib.request.urlopen(req, timeout=60) as r:
                daten = r.read(2_000_000)
        except urllib.error.HTTPError as e:
            if e.code in (403, 429):
                print("Abrufe unitedstates.github.io: %d" % abrufe)
                print("gesperrt: HTTP %d" % e.code)
                sys.exit(3)
            fehlt += 1
            print("fehlt: %s HTTP %d" % (i, e.code))
            continue
        except (urllib.error.URLError, TimeoutError) as e:
            fehlt += 1
            print("fehlt: %s %s" % (i, e))
            continue
        with open(ziel, "wb") as f:
            f.write(verkleinern(daten))
        neu += 1
    weg = 0
    # Aufraeumen nur bei einer plausiblen Liste (wie die Pruefung der Stufe: mindestens 400 aktuelle Mitglieder)
    if len(d.get("aktuell", [])) >= 400:
        for n in os.listdir(ZIEL):
            if n.endswith(".jpg") and n[:-4] not in ids:
                os.remove(os.path.join(ZIEL, n))
                weg += 1
    gesamt = sum(os.path.getsize(os.path.join(ZIEL, n)) for n in os.listdir(ZIEL))
    print("Kennungen %d, neu %d, fehlt %d, entfernt %d, Gesamtgroesse %d Byte" % (len(ids), neu, fehlt, weg, gesamt))
    print("Abrufe unitedstates.github.io: %d" % abrufe)
    if fehlt > len(ids) // 5:
        sys.exit(1)


main()
