#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""Adds the series of the stock market sayings and rules of thumb to the data folder of tools/warnrueckblick/holen.py.
Invocation: python weisheiten_holen.py <Datenordner> <lange_reihen.json>
Writes as line files "JJJJ-MM-01,Wert" (percent per month):
  ff_mkt, ff_smb, ff_hml, ff_rf  from F-F_Research_Data_Factors (Kenneth R. French Data Library)
  ff_mom                         from F-F_Momentum_Factor (same library)
  cpi                            US consumer prices (BLS) from indikatoren/lange_reihen.json of the app
Source of the factors: https://mba.tuck.dartmouth.edu/pages/faculty/ken.french/data_library.html, files with the note
"Copyright Eugene F. Fama and Kenneth R. French", without further conditions on the page. One fetch per file, on errors
(403, 429, block) abort without retry. The twelve series y_gspc, y_vix, y_irx, y_tnx, y_w5000, shiller_*, bea_bip
are supplied by holen.py."""
import io
import json
import os
import sys
import urllib.request
import zipfile

UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/130.0 Safari/537.36"
BASIS = "https://mba.tuck.dartmouth.edu/pages/faculty/ken.french/ftp/"


def holen(name):
    req = urllib.request.Request(BASIS + name, headers={"User-Agent": UA})
    with urllib.request.urlopen(req, timeout=60) as r:
        z = zipfile.ZipFile(io.BytesIO(r.read()))
    return z.read(z.namelist()[0]).decode("latin1")


def monatszeilen(text):
    """Lines with a six-digit month (JJJJMM) up to the first section change."""
    aus = []
    for zeile in text.splitlines():
        t = [x.strip() for x in zeile.split(",")]
        if t and len(t[0]) == 6 and t[0].isdigit():
            aus.append(t)
        elif aus and t and t[0] and not t[0].isdigit():
            break
        elif aus and len(t) > 0 and len(t[0]) == 4 and t[0].isdigit():
            break
    return aus


def schreiben(ziel, name, zeilen):
    with open(os.path.join(ziel, name + ".csv"), "w", encoding="utf-8", newline="") as f:
        f.write("".join("%s-%s-01,%s\n" % (d[:4], d[4:], w) for d, w in zeilen))
    print(name, len(zeilen), zeilen[0][0], zeilen[-1][0])


def main():
    ziel, cpi = sys.argv[1], sys.argv[2]
    os.makedirs(ziel, exist_ok=True)
    z = monatszeilen(holen("F-F_Research_Data_Factors_CSV.zip"))
    for i, n in enumerate(["ff_mkt", "ff_smb", "ff_hml", "ff_rf"]):
        schreiben(ziel, n, [(t[0], t[i + 1]) for t in z if float(t[i + 1]) > -99])
    m = monatszeilen(holen("F-F_Momentum_Factor_CSV.zip"))
    schreiben(ziel, "ff_mom", [(t[0], t[1]) for t in m if float(t[1]) > -99])
    d = json.load(open(cpi, encoding="utf-8"))["r"]["cpi"]
    jahr, monat = (int(x) for x in d["ab"].split("-"))
    zeilen = []
    for w in d["w"]:
        if w is not None:
            zeilen.append(("%04d%02d" % (jahr, monat), w))
        monat += 1
        if monat > 12:
            jahr, monat = jahr + 1, 1
    schreiben(ziel, "cpi", zeilen)


main()
