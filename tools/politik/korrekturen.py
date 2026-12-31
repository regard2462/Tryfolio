# Applies tools/politik/korrekturen-090.json to freshly generated globe files (politik.json, parteien.json).
# Per country an entry replaces the named fields (null removes the field). Called from bauen.py and institutionen.py (ausgeben), no fetch of its own.
import json
import os

PFAD = os.path.join(os.path.dirname(os.path.abspath(__file__)), "korrekturen-090.json")


def anwenden(name, datei):
    """datei: dict with key "l" (country -> fields). Returns the number of replaced fields."""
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
