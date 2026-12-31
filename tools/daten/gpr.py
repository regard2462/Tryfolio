#!/usr/bin/env python3
# Builds app/src/main/assets/indikatoren/gpr.json: the Geopolitical Risk Index (GPR) as a monthly series.
#
# Source and terms (read on 14.11.2026 on https://www.matteoiacoviello.com/gpr.htm): the material of the site is
# under the Creative Commons BY license ("completely open access"), use, distribution and reproduction in any medium
# are permitted if source and authors are named. Citation: Caldara, Dario and Matteo Iacoviello (2022), "Measuring
# Geopolitical Risk", American Economic Review, April, 112(4), pp.1194-1225. The site additionally asks for the
# site and the retrieval date to be stated (field "stand").
#
# Invocation:
#   python tools/daten/gpr.py holen <Ordner>                      downloads data_gpr_export.xls (browser user agent, no account)
#   python tools/daten/gpr.py bauen <Ordner> --stand=JJJJ-MM-TT   reads the table and writes the file
# Then: python tools/daten/manifest.py bauen   (do not sign)
#
# Maintenance: the authors update monthly. For the app one fetch per quarter is enough. If column names change,
# "bauen" aborts with a message.
#
# Interface of the file:
#   h  = {"a": "1900-01", "w": [...]}   GPRH, historical index (3 newspapers) from 1900, monthly values
#   g  = {"a": "1985-01", "w": [...]}   GPR (10 newspapers) from 1985; t = threats (GPRT), d = acts (GPRA), same length
#   lj = {ISO3: {"a": 1900, "w": [...]}}  historical country index (GPRHC), annual means
#   lm = {ISO3: {"a": "1985-01", "w": [...]}} country index from 1985 (GPRC), monthly values
# Values unchanged, rounded to one decimal (overall index) or three decimals (countries); null for gaps.

import datetime
import json
import os
import sys
import urllib.request

KENNUNG = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36"
URL = "https://www.matteoiacoviello.com/gpr_files/data_gpr_export.xls"
DATEI = "data_gpr_export.xls"


def repo():
    return os.path.normpath(os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", ".."))


def holen(ordner):
    os.makedirs(ordner, exist_ok=True)
    r = urllib.request.Request(URL, headers={"User-Agent": KENNUNG, "Accept": "*/*"})
    with urllib.request.urlopen(r, timeout=300) as a:
        b = a.read()
    with open(os.path.join(ordner, DATEI), "wb") as f:
        f.write(b)
    print("%s: %d Bytes" % (DATEI, len(b)))


def zahl(v, stellen):
    return round(v, stellen) if isinstance(v, float) else None


def bauen(ordner, stand):
    import xlrd  # only for the .xls of the source

    wb = xlrd.open_workbook(os.path.join(ordner, DATEI))
    sh = wb.sheet_by_index(0)
    kopf = sh.row_values(0)
    spalte = {n: i for i, n in enumerate(kopf) if n}
    for n in ("month", "GPR", "GPRT", "GPRA", "GPRH"):
        if n not in spalte:
            raise SystemExit("Spalte fehlt: " + n)
    # The months are given as Excel dates, the first (1) is ambiguous before 1 March 1900: the rows are complete
    # monthly from January 1900, the count is checked against the unambiguous dates.
    zeilen = []
    for r in range(1, sh.nrows):
        v = sh.row_values(r)
        if not isinstance(v[0], float):
            continue
        i = len(zeilen)
        k = (1900 + i // 12, i % 12 + 1)
        if v[0] > 61:
            d = xlrd.xldate_as_tuple(v[0], wb.datemode)
            if (d[0], d[1]) != k:
                raise SystemExit("Monatsfolge gestoert bei Zeile %d: %s statt %s" % (r, (d[0], d[1]), k))
        zeilen.append((k, v))
    erster = zeilen[0][0]
    if erster != (1900, 1):
        raise SystemExit("Reihe beginnt nicht im Januar 1900: %s" % (erster,))
    def reihe(name, stellen, ab=None):
        w = [(k, zahl(v[spalte[name]], stellen)) for k, v in zeilen]
        if ab:
            w = [x for x in w if x[0] >= ab]
        # Trim gaps at the end
        while w and w[-1][1] is None:
            w.pop()
        return w

    def monat(k):
        return "%04d-%02d" % k

    h = reihe("GPRH", 1)
    g = reihe("GPR", 1, (1985, 1))
    t = reihe("GPRT", 1, (1985, 1))
    d = reihe("GPRA", 1, (1985, 1))
    if len(h) < 1500 or len(g) < 480:
        raise SystemExit("Reihe zu kurz")
    n = min(len(g), len(t), len(d))
    out = {
        "stand": stand, "schema": 1,
        "quelle": {
            "name": "Caldara und Iacoviello, Geopolitical Risk Index", "url": "https://www.matteoiacoviello.com/gpr.htm",
            "lizenz": "CC BY (https://creativecommons.org/licenses/by/4.0/)",
            "zitat": "Caldara, Dario and Matteo Iacoviello (2022), \"Measuring Geopolitical Risk\", American Economic Review, April, 112(4), pp.1194-1225.",
        },
        "bis": monat(h[-1][0]),
        "h": {"a": monat(h[0][0]), "w": [x[1] for x in h]},
        "g": {"a": monat(g[0][0]), "w": [x[1] for x in g[:n]]},
        "t": {"a": monat(t[0][0]), "w": [x[1] for x in t[:n]]},
        "d": {"a": monat(d[0][0]), "w": [x[1] for x in d[:n]]},
        "lj": {}, "lm": {},
    }
    laender = sorted(n[len("GPRC_"):] for n in spalte if n.startswith("GPRC_"))
    if len(laender) < 40:
        raise SystemExit("zu wenige Laenderspalten")
    for iso in laender:
        mon = reihe("GPRC_" + iso, 3, (1985, 1))
        if mon:
            out["lm"][iso] = {"a": monat(mon[0][0]), "w": [x[1] for x in mon]}
        if "GPRHC_" + iso in spalte:
            je = {}
            for k, v in zeilen:
                x = zahl(v[spalte["GPRHC_" + iso]], 6)
                if x is not None:
                    je.setdefault(k[0], []).append(x)
            jahre = sorted(j for j, xs in je.items() if len(xs) >= 6)
            if jahre:
                out["lj"][iso] = {"a": jahre[0], "w": [round(sum(je[j]) / len(je[j]), 3) if j in je and len(je[j]) >= 6 else None for j in range(jahre[0], jahre[-1] + 1)]}
    ziel = os.path.join(repo(), "app", "src", "main", "assets", "indikatoren", "gpr.json")
    with open(ziel, "w", encoding="utf-8", newline="\n") as f:
        json.dump(out, f, ensure_ascii=False, separators=(",", ":"))
    print("%s: %d Bytes, %d Monate historisch bis %s, %d Laender" % (ziel, os.path.getsize(ziel), len(h), out["bis"], len(out["lm"])))


def main():
    if len(sys.argv) < 3 or sys.argv[1] not in ("holen", "bauen"):
        raise SystemExit("Aufruf: gpr.py holen <Ordner> | gpr.py bauen <Ordner> [--stand=JJJJ-MM-TT]")
    if sys.argv[1] == "holen":
        holen(sys.argv[2])
        return
    stand = next((a.split("=", 1)[1] for a in sys.argv[3:] if a.startswith("--stand=")), datetime.date.today().isoformat())
    bauen(sys.argv[2], stand)


if __name__ == "__main__":
    main()
