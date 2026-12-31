#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""Prueft assets/indikatoren/finder_top20.json und rechnet Stichtage unabhaengig vom Kotlin-Weg nach (aus dem Zwischenspeicher).

  python -I tools/finder_top20_pruefen.py <finder_top20.json> <Zwischenspeicher> [--stichproben 5] [--zahlen]

Pruefungen: je Stichtag 20 Werte ohne Doppelte, Reihen und Listen gleich lang, Kauftag nach Stichtag. Die Datei enthaelt keine Kurse (kein
Verzeichnis der Endwerte, keine Indexwerte am Kauftag); die App rechnet sie bei Bedarf selbst aus ihren Kursabrufen.
Nachrechnung: Rendite des Depots je Stichprobe aus Kursen (kurse/*.csv) und Dividenden (dividenden/*.csv) mit Wiederanlage am Ex-Tag,
dazu die Gegenprobe der Gesamtrendite gegen die angepassten Monatsschluesse von Yahoo (adjmonat/*.csv). Ruft nichts ab.
"""
import bisect
import datetime
import json
import os
import random
import re
import sys

TAG = 86400000


def lies_json(pfad):
    with open(pfad, encoding="utf-8") as f:
        o = json.load(f)
    return o


def dn(s):
    return re.sub(r"[^A-Za-z0-9._-]", "_", s)


def kurse(ordner, s):
    p = os.path.join(ordner, "kurse", dn(s) + ".csv")
    if not os.path.isfile(p):
        return []
    aus = []
    for z in open(p, encoding="utf-8"):
        a = z.strip().split(";")
        if len(a) >= 2:
            try:
                aus.append((int(a[0]), float(a[1])))
            except ValueError:
                pass
    return sorted(aus)


def divs(ordner, s):
    p = os.path.join(ordner, "dividenden", dn(s) + ".csv")
    if not os.path.isfile(p):
        return []
    aus = []
    for z in open(p, encoding="utf-8"):
        a = z.strip().split(";")
        if len(a) >= 2:
            try:
                aus.append((int(a[0]), float(a[1])))
            except ValueError:
                pass
    return sorted(aus)


def tagnr(ms):
    return ms // TAG


def gesamt(k, d):
    """Total return series: dividend reinvested at the closing price on the first trading day from the ex-date on (as Analysis.thesaurierend)."""
    aus, f, n = [], 1.0, 0
    erste = k[0][0] if k else 0
    for t, c in k:
        while n < len(d) and d[n][0] <= t:
            if c > 0 and d[n][0] >= erste and d[n][1] < c:
                f *= 1.0 + d[n][1] / c
            n += 1
        aus.append((t, c * f))
    return aus


def am(reihe, tag, grenze=None):
    ts = [tagnr(t) for t, _ in reihe]
    i = bisect.bisect_right(ts, tag) - 1
    if i < 0:
        return None
    if grenze is not None and tag - ts[i] > grenze:
        return None
    return reihe[i][1]


def main(a):
    if len(a) < 2:
        raise SystemExit(__doc__)
    d = lies_json(a[0])
    ordner = a[1]
    n = 5
    if "--stichproben" in a:
        n = int(a[a.index("--stichproben") + 1])
    fehler = []
    st = d["stichtage"]
    werte = sorted({k for s in st for k in s["k"]})
    for s in st:
        if len(s["k"]) != 20 or len(set(s["k"])) != 20:
            fehler.append("%s: keine 20 verschiedenen Werte (%d)" % (s["t"], len(s["k"])))
        if len(s["p"]) != len(s["k"]) or len(s["b"]) != 4 * len(s["k"]) or s.get("ik"):
            fehler.append("%s: Laengen passen nicht" % s["t"])
        if s["kauf"] <= s["t"]:
            fehler.append("%s: Kauftag nicht nach dem Stichtag" % s["t"])
        if d.get("werte") or d.get("vergleichEnde") or s.get("ks") is not None or s.get("km") is not None:
            fehler.append("%s: enthaelt Kurse" % s["t"])
        if not (len(s["qp"]) == len(s["qs"]) == len(s["qm"]) or not s["qm"]):
            fehler.append("%s: Reihen verschieden lang" % s["t"])
    print("Stichtage %d, Pruefungen ohne Befund: %s" % (len(st), "ja" if not fehler else "NEIN, %d Befunde" % len(fehler)))
    for f in fehler[:20]:
        print("  ", f)
    # Recompute
    random.seed(7)
    ziel = sorted(random.sample(range(len(st)), min(n, len(st))))
    bis = datetime.date.fromisoformat(d["bis"]).toordinal() - datetime.date(1970, 1, 1).toordinal()
    cache = {}

    def reihe(s):
        if s not in cache:
            cache[s] = gesamt(kurse(ordner, s), divs(ordner, s))
        return cache[s]

    for i in ziel:
        s = st[i]
        kauf = datetime.date.fromisoformat(s["kauf"]).toordinal() - datetime.date(1970, 1, 1).toordinal()
        raten, einzel = [], []
        for k in s["k"]:
            r = reihe(k)
            a0 = am(r, kauf, 7)
            if a0 is None:
                continue
            e = am(r, bis)
            raten.append(e / a0)
            einzel.append((k, e / a0 - 1))
        if not raten:
            continue
        depot = sum(raten) / len(raten) * (1 - 0.001) - 1
        print("%s Kauf %s: Datei %+.4f, nachgerechnet %+.4f, Abweichung %.5f, Werte %d, bester %s %+.3f, schlechtester %s %+.3f" % (
            s["t"], s["kauf"], s["r"][0], depot, s["r"][0] - depot, len(raten),
            max(einzel, key=lambda x: x[1])[0], max(einzel, key=lambda x: x[1])[1],
            min(einzel, key=lambda x: x[1])[0], min(einzel, key=lambda x: x[1])[1]))
    # Cross-check of the total return against Yahoo's adjusted monthly closes (values from the lists)
    abw = []
    for s in werte:
        p = os.path.join(ordner, "adjmonat", dn(s) + ".csv")
        if not os.path.isfile(p):
            continue
        m = []
        for z in open(p, encoding="utf-8"):
            x = z.strip().split(";")
            if len(x) >= 3:
                m.append((int(x[0]), float(x[1]), float(x[2])))
        m.sort()
        # Yahoo monthly candles: timestamp at the start of the month, first and last complete candle (without the current month)
        m = [x for x in m if datetime.datetime.utcfromtimestamp(x[0]).date() < datetime.date(int(d["bis"][:4]), int(d["bis"][5:7]), 1)]
        m = [x for x in m if datetime.datetime.utcfromtimestamp(x[0]).year >= 2012]
        if len(m) < 12:
            continue
        r = reihe(s)
        def monatsende(x):
            dt = datetime.datetime.utcfromtimestamp(x[0]).date()
            nxt = (dt.replace(day=28) + datetime.timedelta(days=4)).replace(day=1)
            return nxt.toordinal() - datetime.date(1970, 1, 1).toordinal() - 1
        a1 = am(r, monatsende(m[0]))
        a2 = am(r, monatsende(m[-1]))
        if not a1 or not a2:
            continue
        mein = a2 / a1
        yahoo = m[-1][1] / m[0][1]
        abw.append((s, mein / yahoo - 1))
    gross = [x for x in abw if abs(x[1]) > 0.02]
    print("Gegenprobe gegen angepasste Monatsschluesse von Yahoo: %d Werte, Abweichung ueber 2 Prozent bei %d" % (len(abw), len(gross)))
    for s, x in sorted(gross, key=lambda y: -abs(y[1]))[:25]:
        print("   %-8s %+.3f" % (s, x))
    if abw:
        w = sorted(abs(x[1]) for x in abw)
        print("   Median der Betragsabweichung %.4f, 90. Perzentil %.4f" % (w[len(w) // 2], w[int(len(w) * 0.9)]))
    return 1 if fehler else 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
