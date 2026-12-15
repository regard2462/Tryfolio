# Wendet tools/politik/korrekturen-090.json auf frisch erzeugte Globus-Dateien an (politik.json, parteien.json).
# Je Land ersetzt ein Eintrag die genannten Felder (null entfernt das Feld). Aufruf aus bauen.py und institutionen.py (ausgeben), kein eigener Abruf.
import json
import os

PFAD = os.path.join(os.path.dirname(os.path.abspath(__file__)), "korrekturen-090.json")


def anwenden(name, datei):
    """datei: Dict mit Schluessel "l" (Land -> Felder). Gibt die Zahl der ersetzten Felder zurueck."""
    if not os.path.exists(PFAD) or not isinstance(datei, dict) or "l" not in datei:
        return 0
    with open(PFAD, encoding="utf-8") as f:
        k = json.load(f).get(name, {})
    n = 0
    for a3, felder in k.items():
        for feld, wert in felder.items():
            if wert is None:
                datei["l"].setdefault(a3, {}).pop(feld, None)
            else:
                datei["l"].setdefault(a3, {})[feld] = wert
            n += 1
    if n:
        print("Korrekturen aus korrekturen-090.json: %d Felder in %s" % (n, name))
    return n
