#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""Python version of the computation in engine/Weisheiten.kt (stock market sayings), same definitions, same file format.
Invocation: python weisheiten.py <Datenordner> <target weisheiten.json>
The folder contains y_gspc, y_vix, y_irx, y_tnx, y_w5000, shiller_*, bea_bip (tools/warnrueckblick/holen.py) and ff_smb, ff_hml,
ff_mom, cpi (tools/daten/weisheiten_holen.py); missing series leave out the cards that need them.
The file in the bundle should be created with gradlew :desktop:weisheiten (WeisheitenBauen.kt); this script is the substitute when
Gradle does not run, and serves as a cross-check of the numbers."""
import bisect
import datetime as dt
import json
import math
import sys

ORD = dt.date.toordinal
EPOCH = dt.date(1970, 1, 1).toordinal()


def lesen(pfad, positiv=True):
    tage, kurs = [], []
    for l in open(pfad, encoding="utf-8"):
        p = l.strip().split(",")
        if len(p) < 2:
            continue
        try:
            d = dt.date.fromisoformat(p[0]).toordinal() - EPOCH
            w = float(p[1])
        except ValueError:
            continue
        if w > 0 or not positiv:
            tage.append(d)
            kurs.append(w)
    z = sorted(set(zip(tage, kurs)), key=lambda x: x[0])
    return [a for a, _ in z], [b for _, b in z]


def datum(t):
    return dt.date.fromordinal(t + EPOCH)


def mittel(x):
    return sum(x) / len(x) if x else 0.0


def abw(x):
    if len(x) < 2:
        return 0.0
    m = mittel(x)
    return math.sqrt(sum((v - m) ** 2 for v in x) / (len(x) - 1))


def anteil(x, ok):
    return 100.0 * sum(1 for v in x if ok(v)) / len(x) if x else 0.0


def t_einzel(w, ref):
    s = abw(w)
    return 0.0 if len(w) < 2 or s <= 0 else (mittel(w) - ref) / (s / math.sqrt(len(w)))


def t_zwei(a, b):
    if len(a) < 2 or len(b) < 2:
        return 0.0
    se = math.sqrt(abw(a) ** 2 / len(a) + abw(b) ** 2 / len(b))
    return 0.0 if se <= 0 else (mittel(a) - mittel(b)) / se


def urteil_t(t):
    return "STIMMT" if t >= 2 else "HAENGT_AB" if t >= 1 else "STIMMT_NICHT"


def runden(v, s=3):
    f = 10.0 ** s
    return math.floor(v * f + 0.5) / f


class R:
    def __init__(self, tage, kurs):
        self.t, self.k, self.n = tage, kurs, len(kurs)
        sp, m = [], 0.0
        for p in kurs:
            m = max(m, p)
            sp.append(m)
        self.sp = sp

    def ab(self, tag):
        return bisect.bisect_left(self.t, tag)

    def vor(self, i, dazu):
        j = self.ab(self.t[i] + dazu)
        return None if j >= self.n else (self.k[j] / self.k[i] - 1) * 100


def monatsenden(r):
    aus = []
    for i in range(r.n):
        d = datum(r.t[i])
        m = d.year * 12 + d.month - 1
        if aus and aus[-1][0] == m:
            aus[-1] = (m, r.k[i])
        else:
            aus.append((m, r.k[i]))
    aus.pop()
    return aus


def monatsrenditen(e):
    return [(b[0], (b[1] / a[1] - 1) * 100) for a, b in zip(e, e[1:]) if b[0] == a[0] + 1 and a[1] > 0]


def jahresrenditen(e):
    dez = [x for x in e if x[0] % 12 == 11]
    return [(b[0] // 12, (b[1] / a[1] - 1) * 100) for a, b in zip(dez, dez[1:]) if b[0] == a[0] + 12 and a[1] > 0]


def zyklus(j):
    return ((j - 1) % 4 + 4) % 4 + 1


def karte(id, urteil, art, z, f, balken=(), reihe=(), von=0, bis=0):
    return {"id": id, "urteil": urteil, "art": art, "z": [runden(v) for v in z], "f": f,
            "balken": [{"k": b[0], "w": runden(b[1]), "f": b[2] if len(b) > 2 else "s1", "ton": b[3] if len(b) > 3 else ""} for b in balken],
            "reihe": [runden(v, 1) for v in reihe], "von": von, "bis": bis}


def einbahn(r, jahre):
    tiefe, jahr, sp = {}, None, 0.0
    for i in range(r.n):
        y = datum(r.t[i]).year
        if y != jahr:
            jahr = y
            sp = r.k[i - 1] if i > 0 else r.k[i]
        sp = max(sp, r.k[i])
        d = r.k[i] / sp - 1
        if d < tiefe.get(y, 0.0):
            tiefe[y] = d
    ren = [v for _, v in jahre]
    verlust = sum(1 for v in ren if v < 0)
    mit10 = sum(1 for y, _ in jahre if tiefe.get(y, 0.0) <= -0.10)
    teil = verlust / len(jahre)
    u = "STIMMT" if teil >= 0.2 else "HAENGT_AB" if teil >= 0.1 else "STIMMT_NICHT"
    return karte("EINBAHN", u, "PUNKTE", [verlust, len(jahre), mit10, min(ren), max(ren)], "n0,n0,n0,s0,s0", reihe=[min(v, -0.1) if v < 0 else v for v in ren], von=jahre[0][0], bis=jahre[-1][0])


def zeitheilt(enden):
    v = [x[1] for x in enden]
    an = []
    for h in (1, 5, 10, 20):
        w = [v[i + 12 * h] / v[i] - 1 for i in range(len(v) - 12 * h)]
        an.append(anteil(w, lambda x: x < 0))
    u = "STIMMT" if an[2] <= an[0] / 2 else "HAENGT_AB" if an[2] < an[0] else "STIMMT_NICHT"
    return karte("ZEITHEILT", u, "ANTEIL", an, "p0,p0,p0,p0", [("b%d" % i, an[i], "p0", "down") for i in range(4)], von=enden[0][0] // 12, bis=enden[-1][0] // 12)


def cagr_von(f, jahre):
    return (f ** (1 / jahre) - 1) * 100


def zeit(r):
    n = r.n
    rr = [r.k[i + 1] / r.k[i] - 1 for i in range(n - 1)]
    jahre = (r.t[n - 1] - r.t[0]) / 365.25
    ordn = sorted(range(len(rr)), key=lambda i: rr[i])

    def ren(ohne):
        f = 1.0
        for i, x in enumerate(rr):
            if i not in ohne:
                f *= 1 + x
        return cagr_von(f, jahre)

    b10 = ordn[-10:]
    halten, o10, o30, osch = ren(set()), ren(set(b10)), ren(set(ordn[-30:])), ren(set(ordn[:10]))
    inb = sum(1 for i in b10 if r.k[i] / r.sp[i] - 1 <= -0.2)
    u = "STIMMT" if halten - o10 >= 0.5 else "HAENGT_AB"
    return karte("ZEIT", u, "RENDITE", [halten, o10, o30, osch, inb, jahre], "s1,s1,s1,s1,n0,n0", [("b0", halten), ("b1", o10), ("b2", o30), ("b3", osch)], von=datum(r.t[0]).year, bis=datum(r.t[-1]).year)


def monat_karte(id, monat, richtung, monate):
    d = [v for m, v in monate if m % 12 == monat]
    rest = [v for m, v in monate if m % 12 != monat]
    m, rm = mittel(d), mittel(rest)
    u = urteil_t(richtung * t_einzel(d, rm))
    return karte(id, u, "RENDITE", [m, anteil(d, lambda x: x > 0), len(d), rm], "s1,p0,n0,s1", [("b0", m), ("b1", rm)], von=monate[0][0] // 12, bis=monate[-1][0] // 12)


def barometer(enden):
    k = dict(enden)
    hoch, tief = [], []
    for m, dezember in enden:
        if m % 12 != 11:
            continue
        jan, dez = k.get(m + 1), k.get(m + 12)
        if jan is None or dez is None:
            continue
        rest = (dez / jan - 1) * 100
        (hoch if jan / dezember > 1.0 else tief).append(rest)
    u = urteil_t(t_zwei(hoch, tief))
    return karte("BAROMETER", u, "RENDITE", [mittel(hoch), anteil(hoch, lambda x: x > 0), len(hoch), mittel(tief), anteil(tief, lambda x: x > 0), len(tief)],
                 "s1,p0,n0,s1,p0,n0", [("b0", mittel(hoch)), ("b1", mittel(tief))], von=enden[0][0] // 12 + 1, bis=enden[-1][0] // 12)


def santa(r):
    dez, jan = {}, {}
    for i in range(r.n):
        d = datum(r.t[i])
        if d.month == 12:
            dez.setdefault(d.year, []).append(i)
        elif d.month == 1:
            jan.setdefault(d.year, []).append(i)
    s = []
    for y in sorted(dez):
        d, j = dez[y], jan.get(y + 1)
        if j is None or len(d) < 6 or len(j) < 2:
            continue
        s.append((r.k[j[1]] / r.k[d[-6]] - 1) * 100)
    fen = [(r.k[i + 7] / r.k[i] - 1) * 100 for i in range(r.n - 7)]
    tm = mittel(fen)
    u = urteil_t(t_einzel(s, tm))
    return karte("SANTA", u, "RENDITE", [mittel(s), anteil(s, lambda x: x > 0), len(s), tm, anteil(fen, lambda x: x > 0)], "s1,p0,n0,s1,p0",
                 [("b0", mittel(s)), ("b1", tm)], von=min(dez), bis=max(dez) + 1)


def montag(r):
    fr, frr, sp, spr = [], [], [], []
    start = dt.date(1953, 1, 1).toordinal() - EPOCH
    for i in range(1, r.n):
        if r.t[i] < start:
            continue
        d = datum(r.t[i])
        w = d.isoweekday()
        if w > 5:
            continue
        x = (r.k[i] / r.k[i - 1] - 1) * 100
        alt = d.year < 1990
        if w == 1:
            (fr if alt else sp).append(x)
        else:
            (frr if alt else spr).append(x)
    tf, ts = t_einzel(fr, mittel(frr)), t_einzel(sp, mittel(spr))
    u = "STIMMT" if tf <= -2 and ts <= -2 else "STIMMT_NICHT" if tf > -1 and ts > -1 else "HAENGT_AB"
    return karte("MONTAG", u, "RENDITE", [mittel(fr), mittel(frr), mittel(sp), mittel(spr), len(fr), len(sp)], "s2,s2,s2,s2,n0,n0",
                 [("b0", mittel(fr), "s2"), ("b1", mittel(frr), "s2"), ("b2", mittel(sp), "s2"), ("b3", mittel(spr), "s2")], von=1953, bis=datum(r.t[-1]).year)


def praesident(jahre):
    je = [[v for y, v in jahre if zyklus(y) == z] for z in (1, 2, 3, 4)]
    rest = je[0] + je[1] + je[3]
    mw = [mittel(x) for x in je]
    u = "STIMMT_NICHT" if mw[2] < max(mw) else urteil_t(t_zwei(je[2], rest))
    return karte("PRAESI", u, "RENDITE", mw + [sum(1 for v in je[2] if v > 0), len(je[2]), mittel(rest)], "s1,s1,s1,s1,n0,n0,s1",
                 [("b%d" % i, mw[i]) for i in range(4)], von=jahre[0][0], bis=jahre[-1][0])


def alle_zwoelf(r):
    w = [v for v in (r.vor(i, 365) for i in range(r.n)) if v is not None]
    return mittel(w), anteil(w, lambda x: x > 0)


def dip(r, alle):
    n = r.n
    sofort, warten, kam, gew = [], [], 0, 0
    jahr = datum(r.t[0]).year + 1
    while True:
        i0 = r.ab(dt.date(jahr, 1, 1).toordinal() - EPOCH)
        if i0 >= n:
            break
        ende = r.ab(r.t[i0] + 5 * 365)
        if ende >= n:
            break
        grenze = r.t[i0] + 365
        kauf = -1
        i = i0
        while i < n and r.t[i] <= grenze:
            if r.k[i] <= 0.9 * r.sp[i]:
                kauf = i
                break
            i += 1
        if kauf >= 0:
            kam += 1
        else:
            kauf = r.ab(grenze)
        s = (r.k[ende] / r.k[i0] - 1) * 100
        w = (r.k[ende] / r.k[kauf] - 1) * 100
        sofort.append(s)
        warten.append(w)
        if w > s:
            gew += 1
        jahr += 1
    nach, scharf = [], True
    for i in range(1, n):
        if r.k[i] >= r.sp[i]:
            scharf = True
        elif scharf and r.k[i] <= 0.9 * r.sp[i]:
            scharf = False
            v = r.vor(i, 365)
            if v is not None:
                nach.append(v)
    a = gew / len(sofort)
    u = "STIMMT" if a >= 0.6 else "STIMMT_NICHT" if a <= 0.4 else "HAENGT_AB"
    return karte("DIP", u, "RENDITE", [gew, len(sofort), mittel(sofort), mittel(warten), kam, mittel(nach), anteil(nach, lambda x: x > 0), alle[0], len(nach)],
                 "n0,n0,s1,s1,n0,s1,p0,s1,n0", [("b0", mittel(sofort)), ("b1", mittel(warten))], von=datum(r.t[0]).year + 1, bis=datum(r.t[-1]).year)


def phasen(k, s=0.2):
    baissen, haussen = [], []
    hausse, ext, start, hoch, best = True, 0, 0, 0, 0
    for i in range(1, len(k)):
        if hausse:
            if k[i] > k[ext]:
                ext = i
            elif k[i] <= k[ext] * (1 - s):
                haussen.append((start, ext))
                hoch, best, hausse, ext = ext, i, False, i
        else:
            if k[i] < k[ext]:
                ext = i
            elif k[i] >= k[ext] * (1 + s):
                baissen.append((hoch, best, ext, i))
                start, hausse, ext = ext, True, i
    return baissen, haussen


def messer(r):
    baissen, _ = phasen(r.k)
    a = [v for v in (r.vor(b[1], 365) for b in baissen) if v is not None]
    b = [v for v in (r.vor(x[3], 365) for x in baissen) if v is not None]
    weiter = mittel([(r.k[x[2]] / r.k[x[1]] - 1) * 100 for x in baissen])
    ma, mb = mittel(a), mittel(b)
    u = "STIMMT" if mb - ma >= 3 and weiter <= -10 else "STIMMT_NICHT" if ma >= mb else "HAENGT_AB"
    return karte("MESSER", u, "RENDITE", [ma, anteil(a, lambda x: x > 0), mb, anteil(b, lambda x: x > 0), weiter, len(baissen)], "s1,p0,s1,p0,s0,n0",
                 [("b0", ma), ("b1", mb)], von=datum(r.t[baissen[0][0]]).year, bis=datum(r.t[-1]).year)


KANONEN = [(1939, 9, 1), (1941, 12, 7), (1950, 6, 25), (1962, 10, 16), (1973, 10, 6), (1990, 8, 2), (1991, 1, 17), (2001, 9, 11), (2003, 3, 20), (2022, 2, 24), (2023, 10, 7)]


def kanonen(r, alle):
    ein = [i for i in (r.ab(dt.date(*e).toordinal() - EPOCH) for e in KANONEN) if 0 < i < r.n]
    je = [[v for v in (r.vor(i, d) for i in ein) if v is not None] for d in (30, 91, 182, 365)]
    m = [mittel(x) for x in je]
    p12 = anteil(je[3], lambda x: x > 0)
    u = "STIMMT" if p12 >= 70 and m[3] > alle[0] else "HAENGT_AB" if m[3] > 0 else "STIMMT_NICHT"
    return karte("KANONEN", u, "RENDITE", m + [p12, len(je[3]), alle[0], len(ein)], "s1,s1,s1,s1,p0,n0,s1,n0", [("b%d" % i, m[i]) for i in range(4)], von=1939, bis=datum(r.t[-1]).year)


def rekord(r, alle):
    nach, tage = [], 0
    for i in range(1, r.n):
        if r.k[i] < r.sp[i]:
            continue
        tage += 1
        v = r.vor(i, 365)
        if v is not None:
            nach.append(v)
    m = mittel(nach)
    u = "STIMMT_NICHT" if m >= alle[0] - 1 else "STIMMT" if m < alle[0] - 3 else "HAENGT_AB"
    return karte("ATH", u, "RENDITE", [m, anteil(nach, lambda x: x > 0), alle[0], alle[1], tage], "s1,p0,s1,p0,n0", [("b0", m), ("b1", alle[0])], von=datum(r.t[0]).year, bis=datum(r.t[-1]).year)


def max_rueckgang(w):
    sp, m = w[0], 0.0
    for v in w:
        sp = max(sp, v)
        m = min(m, v / sp - 1)
    return m * 100


def lauf_trend(r, fenster=200):
    n, k = r.n, r.k
    summe = [0.0]
    for p in k:
        summe.append(summe[-1] + p)
    start = fenster - 1
    drin, wechsel, f = False, 0, 1.0
    verlauf = [1.0]
    for i in range(start, n - 1):
        sig = k[i] > (summe[i + 1] - summe[i + 1 - fenster]) / fenster
        if sig != drin:
            wechsel += 1
            drin = sig
        if drin:
            f *= k[i + 1] / k[i]
        verlauf.append(f)
    jahre = (r.t[n - 1] - r.t[start]) / 365.25
    return (cagr_von(f, jahre), max_rueckgang(verlauf), wechsel / jahre, cagr_von(k[n - 1] / k[start], jahre), max_rueckgang(k[start:]), datum(r.t[start]).year)


def lauf_stopp(r, abstand=0.10):
    n, k = r.n, r.k
    drin, sp, tief, wechsel, f = True, k[0], 0.0, 0, 1.0
    verlauf = [1.0]
    for i in range(1, n):
        if drin:
            f *= k[i] / k[i - 1]
            sp = max(sp, k[i])
            if k[i] <= sp * (1 - abstand):
                drin, tief = False, k[i]
                wechsel += 1
        else:
            tief = min(tief, k[i])
            if k[i] >= tief * (1 + abstand):
                drin, sp = True, k[i]
                wechsel += 1
        verlauf.append(f)
    jahre = (r.t[n - 1] - r.t[0]) / 365.25
    return (cagr_von(f, jahre), max_rueckgang(verlauf), wechsel / jahre, cagr_von(k[n - 1] / k[0], jahre), max_rueckgang(k), datum(r.t[0]).year)


def regel_karte(id, l, bis, wf="n0"):
    rend, rueck, wech, halten, hr, ab = l
    if rend >= halten and rueck > hr:
        u = "STIMMT"
    elif abs(rueck) <= 0.7 * abs(hr):
        u = "HAENGT_AB"
    else:
        u = "STIMMT_NICHT"
    return karte(id, u, "RENDITE", [rend, halten, rueck, hr, wech, ab], "s1,s1,s0,s0,%s,y" % wf, [("b0", rend), ("b1", halten)], von=ab, bis=bis)


def hinher(r):
    n = r.n
    rend = cagr_von(r.k[-1] / r.k[0], (r.t[-1] - r.t[0]) / 365.25)
    markt, schnitt, viel = 17.9, 16.4, 11.4
    rest = ((1 + rend / 100) * (1 - 0.25 / 100) ** 12 - 1) * 100
    u = "STIMMT" if viel <= markt - 2 else "HAENGT_AB"
    return karte("HINHER", u, "ANTEIL", [rend, 0.25, 12, rest, markt, schnitt, viel], "s1,p2,n0,s1,p1,p1,p1",
                 [("b0", markt, "p1", "bezug"), ("b1", schnitt, "p1", "neutral"), ("b2", viel, "p1", "down")], von=datum(r.t[0]).year, bis=datum(r.t[-1]).year)


def hausse(r):
    baissen, haussen = phasen(r.k)
    haussen = haussen[1:]
    hj = mittel([(r.t[h[1]] - r.t[h[0]]) / 365.25 for h in haussen])
    hg = mittel([(r.k[h[1]] / r.k[h[0]] - 1) * 100 for h in haussen])
    bm = mittel([(r.t[b[2]] - r.t[b[0]]) / 30.44 for b in baissen])
    bv = mittel([(r.k[b[2]] / r.k[b[0]] - 1) * 100 for b in baissen])
    th = math.log(1 + hg / 100) / (hj * 12)
    tb = abs(math.log(1 + bv / 100)) / bm
    u = "STIMMT" if tb >= 1.5 * th else "HAENGT_AB" if tb > th else "STIMMT_NICHT"
    return karte("HAUSSE", u, "RENDITE", [hj, hg, bm, bv, len(baissen), len(haussen)], "n1,s0,n0,s0,n0,n0", [("b0", hg, "s0"), ("b1", bv, "s0")], von=datum(r.t[0]).year, bis=datum(r.t[-1]).year)


def naehrt(jahre):
    hoch, tief = [], []
    for i in range(1, len(jahre)):
        if jahre[i][0] != jahre[i - 1][0] + 1:
            continue
        (hoch if jahre[i - 1][1] > 0 else tief).append(jahre[i][1])
    u = urteil_t(t_zwei(hoch, tief))
    return karte("NAEHRT", u, "RENDITE", [mittel(hoch), anteil(hoch, lambda x: x > 0), len(hoch), mittel(tief), anteil(tief, lambda x: x > 0), len(tief)],
                 "s1,p0,n0,s1,p0,n0", [("b0", mittel(hoch)), ("b1", mittel(tief))], von=jahre[0][0], bis=jahre[-1][0])


def sellmay(enden, r):
    kurs = dict(enden)
    jahre = []
    for m, start in enden:
        if m % 12 != 9:
            continue
        # End of October, end of April after it (6 months later) and end of October of the following year
        april, ende = kurs.get(m + 6), kurs.get(m + 12)
        if april is None or ende is None or start <= 0 or april <= 0:
            continue
        jahre.append((m // 12, (april / start - 1) * 100, (ende / april - 1) * 100))
    w = [x[1] for x in jahre]
    s = [x[2] for x in jahre]

    def pj(rs):
        f = 1.0
        for x in rs:
            f *= 1 + x / 100
        return (f ** (1 / len(jahre)) - 1) * 100 if f > 0 else -100.0

    regel = round(pj(w) * 100) / 100
    halten = round(pj([v for x in jahre for v in (x[1], x[2])]) * 100) / 100
    vorn = sum(1 for x in jahre if x[1] > x[2])
    wm, sm = round(mittel(w) * 100) / 100, round(mittel(s) * 100) / 100
    u = "STIMMT" if regel >= halten else "HAENGT_AB" if wm > sm else "STIMMT_NICHT"
    return karte("SELLMAY", u, "RENDITE", [wm, sm, vorn, len(jahre), regel, halten], "s1,s1,n0,n0,s1,s1", [("b0", wm), ("b1", sm)], von=jahre[0][0], bis=jahre[-1][0] + 1)

# ---------------------------------------------------------------------------------------------------------------------
# Extension 0.81: further sayings, rules of thumb and series besides the S&P 500 (VIX, interest rates, Shiller, Fama/French ...)

def monat_von(t):
    d = datum(t)
    return d.year * 12 + d.month - 1


def median(x):
    s = sorted(x)
    n = len(s)
    return s[n // 2] if n % 2 else (s[n // 2 - 1] + s[n // 2]) / 2


def t_zwei_u(a, b, k):
    """t value of two means from periods that overlap k-fold (effective number: n / k)."""
    return t_zwei(a, b) / math.sqrt(k)


def letzte_je_monat(tage, werte):
    aus = {}
    for t, w in zip(tage, werte):
        aus[monat_von(t)] = w
    return aus


def offen(id):
    return karte(id, "OFFEN", "KEINE", [], "")


# US recessions according to the NBER (Business Cycle Dating Committee): month of the peak and of the trough
NBER = [(1929, 8, 1933, 3), (1937, 5, 1938, 6), (1945, 2, 1945, 10), (1948, 11, 1949, 10), (1953, 7, 1954, 5), (1957, 8, 1958, 4),
        (1960, 4, 1961, 2), (1969, 12, 1970, 11), (1973, 11, 1975, 3), (1980, 1, 1980, 7), (1981, 7, 1982, 11), (1990, 7, 1991, 3),
        (2001, 3, 2001, 11), (2007, 12, 2009, 6), (2020, 2, 2020, 4)]

# Winners of Super Bowls I to LIX (year of the game, 1: NFC or club of the NFL before the 1970 merger, 0: AFC or AFL)
SUPERBOWL = [(1967, 1), (1968, 1), (1969, 0), (1970, 0), (1971, 1), (1972, 1), (1973, 0), (1974, 0), (1975, 1), (1976, 1), (1977, 0),
             (1978, 1), (1979, 1), (1980, 1), (1981, 0), (1982, 1), (1983, 1), (1984, 0), (1985, 1), (1986, 1), (1987, 1), (1988, 1),
             (1989, 1), (1990, 1), (1991, 1), (1992, 1), (1993, 1), (1994, 1), (1995, 1), (1996, 1), (1997, 1), (1998, 0), (1999, 0),
             (2000, 1), (2001, 0), (2002, 0), (2003, 1), (2004, 0), (2005, 0), (2006, 1), (2007, 1), (2008, 1), (2009, 1), (2010, 1),
             (2011, 1), (2012, 1), (2013, 0), (2014, 1), (2015, 0), (2016, 0), (2017, 0), (2018, 1), (2019, 0), (2020, 0), (2021, 1),
             (2022, 1), (2023, 0), (2024, 0), (2025, 1)]


def tage_flags(r):
    """Month per day of the series."""
    return [monat_von(t) for t in r.t]


def monatswechsel(r):
    mon = tage_flags(r)
    innen, aussen = [], []
    zaehl = 0
    fenster = 0
    for i in range(r.n):
        zaehl = 1 if i == 0 or mon[i] != mon[i - 1] else zaehl + 1
        if i == 0:
            continue
        x = (r.k[i] / r.k[i - 1] - 1) * 100
        letzter = i + 1 < r.n and mon[i + 1] != mon[i]
        if letzter:
            fenster += 1
        (innen if zaehl <= 3 or letzter else aussen).append(x)
    u = urteil_t(t_zwei(innen, aussen))
    return karte("MONATSWECHSEL", u, "RENDITE", [mittel(innen), mittel(aussen), fenster, anteil(innen, lambda x: x > 0), anteil(aussen, lambda x: x > 0)],
                 "s2,s2,n0,p0,p0", [("b0", mittel(innen), "s2"), ("b1", mittel(aussen), "s2")], von=datum(r.t[1]).year, bis=datum(r.t[-1]).year)


def feiertag(r):
    start = dt.date(1953, 1, 1).toordinal() - EPOCH
    vor, rest = [], []
    for i in range(1, r.n):
        if r.t[i] < start:
            continue
        d0 = datum(r.t[i])
        if d0.isoweekday() > 5:
            continue
        hol = False
        if i + 1 < r.n:
            fehlend = 0
            for x in range(1, r.t[i + 1] - r.t[i]):
                if (d0 + dt.timedelta(days=x)).isoweekday() <= 5:
                    fehlend += 1
            hol = fehlend == 1
        (vor if hol else rest).append((r.k[i] / r.k[i - 1] - 1) * 100)
    if len(vor) < 100:
        return None
    u = urteil_t(t_zwei(vor, rest))
    return karte("FEIERTAG", u, "RENDITE", [mittel(vor), mittel(rest), len(vor), anteil(vor, lambda x: x > 0), anteil(rest, lambda x: x > 0)],
                 "s2,s2,n0,p0,p0", [("b0", mittel(vor), "s2"), ("b1", mittel(rest), "s2")], von=1953, bis=datum(r.t[-1]).year)


def freitag13(r):
    start = dt.date(1953, 1, 1).toordinal() - EPOCH
    f13, rest = [], []
    for i in range(1, r.n):
        if r.t[i] < start:
            continue
        d0 = datum(r.t[i])
        if d0.isoweekday() != 5:
            continue
        (f13 if d0.day == 13 else rest).append((r.k[i] / r.k[i - 1] - 1) * 100)
    if len(f13) < 50:
        return None
    u = urteil_t(-t_zwei(f13, rest))
    return karte("FREITAG13", u, "RENDITE", [mittel(f13), mittel(rest), len(f13), anteil(f13, lambda x: x > 0), anteil(rest, lambda x: x > 0)],
                 "s2,s2,n0,p0,p0", [("b0", mittel(f13), "s2"), ("b1", mittel(rest), "s2")], von=1953, bis=datum(r.t[-1]).year)


def midterm(jahre, enden, alle):
    je = [[v for y, v in jahre if zyklus(y) == z] for z in (2, 1, 3, 4)]
    mid, rest = je[0], je[1] + je[2] + je[3]
    if len(mid) < 10:
        return None
    kurs = dict(enden)
    nach = []
    for y, _ in jahre:
        if zyklus(y) != 2:
            continue
        a, b = kurs.get(y * 12 + 9), kurs.get(y * 12 + 21)
        if a is not None and b is not None:
            nach.append((b / a - 1) * 100)
    if len(nach) < 10:
        return None
    u = "STIMMT_NICHT" if mittel(mid) >= mittel(rest) else urteil_t(-t_zwei(mid, rest))
    return karte("MIDTERM", u, "RENDITE", [mittel(mid), anteil(mid, lambda x: x > 0), len(mid), mittel(rest), mittel(nach), anteil(nach, lambda x: x > 0), len(nach), alle[0]],
                 "s1,p0,n0,s1,s1,p0,n0,s1", [("b0", mittel(mid)), ("b1", mittel(rest)), ("b2", mittel(nach)), ("b3", alle[0])], von=jahre[0][0], bis=jahre[-1][0])


def erste_tage(r, id, tage_n):
    erste, letzte = {}, {}
    for i in range(r.n):
        y = datum(r.t[i]).year
        if y not in erste:
            erste[y] = i
        letzte[y] = i
    hoch, tief = [], []
    for y in sorted(erste):
        f = erste[y]
        if f == 0 or y + 1 not in erste:
            continue
        e = f + tage_n - 1
        ende = letzte[y]
        if e >= ende:
            continue
        sig = r.k[e] / r.k[f - 1] - 1
        rest = (r.k[ende] / r.k[e] - 1) * 100
        (hoch if sig > 0 else tief).append(rest)
    if len(hoch) < 10 or len(tief) < 10:
        return None
    u = urteil_t(t_zwei(hoch, tief))
    return karte(id, u, "RENDITE", [mittel(hoch), anteil(hoch, lambda x: x > 0), len(hoch), mittel(tief), anteil(tief, lambda x: x > 0), len(tief)],
                 "s1,p0,n0,s1,p0,n0", [("b0", mittel(hoch)), ("b1", mittel(tief))], von=min(erste) + 1, bis=max(y for y in erste if y + 1 in erste))


def dritter_freitag(jahr, monat):
    d1 = dt.date(jahr, monat, 1)
    return d1 + dt.timedelta(days=(4 - d1.weekday()) % 7 + 14)


def hexen(r):
    start = dt.date(1990, 1, 1).toordinal() - EPOCH
    menge = set()
    for jahr in range(1990, datum(r.t[-1]).year + 1):
        for monat in (3, 6, 9, 12):
            tag = dritter_freitag(jahr, monat).toordinal() - EPOCH
            if tag > r.t[-1]:
                continue
            i = r.ab(tag)
            menge.add(i if i < r.n and r.t[i] == tag else i - 1)
    hex_, rest, hex_s = [], [], []
    for i in range(1, r.n):
        if r.t[i] < start:
            continue
        x = (r.k[i] / r.k[i - 1] - 1) * 100
        if i in menge:
            hex_.append(abs(x))
            hex_s.append(x)
        else:
            rest.append(abs(x))
    if len(hex_) < 40:
        return None
    u = urteil_t(t_zwei(hex_, rest))
    return karte("HEXEN", u, "RENDITE", [mittel(hex_), mittel(rest), len(hex_), mittel(hex_s), anteil(hex_s, lambda x: x > 0)],
                 "p2,p2,n0,s2,p0", [("b0", mittel(hex_), "p2"), ("b1", mittel(rest), "p2")], von=1990, bis=datum(r.t[-1]).year)


def golden(r, alle):
    k, n = r.k, r.n
    summe = [0.0]
    for p in k:
        summe.append(summe[-1] + p)

    def sma(i, w):
        return (summe[i + 1] - summe[i + 1 - w]) / w

    gold, tod = [], []
    for i in range(200, n):
        vorher = sma(i - 1, 50) - sma(i - 1, 200)
        jetzt = sma(i, 50) - sma(i, 200)
        if vorher <= 0 < jetzt:
            v = r.vor(i, 365)
            if v is not None:
                gold.append(v)
        elif vorher >= 0 > jetzt:
            v = r.vor(i, 365)
            if v is not None:
                tod.append(v)
    if len(gold) < 8 or len(tod) < 8:
        return None
    mg, md = mittel(gold), mittel(tod)
    u = "STIMMT" if mg - md >= 3 and mg > alle[0] else "STIMMT_NICHT" if mg <= md else "HAENGT_AB"
    return karte("GOLDEN", u, "RENDITE", [mg, anteil(gold, lambda x: x > 0), len(gold), md, anteil(tod, lambda x: x > 0), len(tod), alle[0]],
                 "s1,p0,n0,s1,p0,n0,s1", [("b0", mg), ("b1", md), ("b2", alle[0])], von=datum(r.t[199]).year, bis=datum(r.t[-1]).year)


def lauf_gewinne(r, fenster=252, schwelle=0.25, pause=126):
    n, k = r.n, r.k
    f, verlauf, zaehler, wechsel = 1.0, [1.0], 0, 0
    for i in range(fenster, n - 1):
        if zaehler > 0:
            zaehler -= 1
            aus = True
        elif k[i] / k[i - fenster] - 1 >= schwelle:
            zaehler = pause - 1
            wechsel += 1
            aus = True
        else:
            aus = False
        if not aus:
            f *= k[i + 1] / k[i]
        verlauf.append(f)
    jahre = (r.t[n - 1] - r.t[fenster]) / 365.25
    return (cagr_von(f, jahre), max_rueckgang(verlauf), wechsel / jahre, cagr_von(k[n - 1] / k[fenster], jahre), max_rueckgang(k[fenster:]), datum(r.t[fenster]).year)


def krise(r):
    baissen, _ = phasen(r.k)
    if len(baissen) < 5:
        return None
    fall, erh, plus12, j5 = [], [], [], []
    for hoch, best, tief, wende in baissen:
        fall.append((r.t[tief] - r.t[hoch]) / 30.44)
        for x in range(tief + 1, r.n):
            if r.k[x] >= r.k[hoch]:
                erh.append((r.t[x] - r.t[tief]) / 365.25)
                break
        v = r.vor(tief, 365)
        if v is not None:
            plus12.append(v)
        v5 = r.vor(tief, 5 * 365)
        if v5 is not None:
            j5.append(((1 + v5 / 100) ** (1 / 5) - 1) * 100)
    if len(erh) < 5 or len(plus12) < 5 or not j5:
        return None
    p12 = anteil(plus12, lambda x: x > 0)
    u = "STIMMT" if p12 >= 80 else "HAENGT_AB" if p12 >= 60 else "STIMMT_NICHT"
    return karte("KRISE", u, "ANTEIL", [len(baissen), mittel(fall), mittel(erh), max(erh), mittel(plus12), p12, mittel(j5)], "n0,n0,n1,n1,s0,p0,s1",
                 [("b0", mittel(erh), "n1", "neutral"), ("b1", median(erh), "n1", "neutral"), ("b2", max(erh), "n1", "down")],
                 von=datum(r.t[baissen[0][0]]).year, bis=datum(r.t[-1]).year)


def meanrev(jahre):
    hoch, tief, alle = [], [], []
    for i in range(1, len(jahre)):
        if jahre[i][0] != jahre[i - 1][0] + 1:
            continue
        alle.append(jahre[i][1])
        if jahre[i - 1][1] >= 25:
            hoch.append(jahre[i][1])
        elif jahre[i - 1][1] <= -15:
            tief.append(jahre[i][1])
    if len(hoch) < 5 or len(tief) < 5:
        return None
    unten = mittel(tief) >= mittel(alle) + 3
    oben = mittel(hoch) <= mittel(alle) - 3
    u = "STIMMT" if unten and oben else "HAENGT_AB" if unten or oben else "STIMMT_NICHT"
    return karte("MEANREV", u, "RENDITE", [mittel(hoch), anteil(hoch, lambda x: x > 0), len(hoch), mittel(tief), anteil(tief, lambda x: x > 0), len(tief), mittel(alle), anteil(alle, lambda x: x > 0)],
                 "s1,p0,n0,s1,p0,n0,s1,p0", [("b0", mittel(hoch)), ("b1", mittel(tief)), ("b2", mittel(alle))], von=jahre[0][0], bis=jahre[-1][0])


def trendende(r, alle):
    k, n = r.k, r.n
    summe = [0.0]
    for p in k:
        summe.append(summe[-1] + p)
    scharf = True
    drei, zwoelf, rueck = [], [], []
    for i in range(199, n):
        ueber = k[i] / ((summe[i + 1] - summe[i - 199]) / 200) - 1
        if ueber < 0.05:
            scharf = True
        elif ueber >= 0.15 and scharf:
            scharf = False
            v12 = r.vor(i, 365)
            if v12 is None:
                continue
            e = r.ab(r.t[i] + 365)
            zwoelf.append(v12)
            v3 = r.vor(i, 91)
            drei.append(v3)
            rueck.append((min(k[i:e + 1]) / k[i] - 1) * 100)
    if len(zwoelf) < 8:
        return None
    m12 = mittel(zwoelf)
    u = "STIMMT" if m12 <= alle[0] - 3 else "STIMMT_NICHT" if m12 >= alle[0] - 1 else "HAENGT_AB"
    return karte("TRENDENDE", u, "RENDITE", [len(zwoelf), mittel(drei), m12, anteil(zwoelf, lambda x: x > 0), mittel(rueck), alle[0], 15],
                 "n0,s1,s1,p0,s0,s1,n0", [("b0", m12), ("b1", alle[0])], von=datum(r.t[199]).year, bis=datum(r.t[-1]).year)


def pessimismus(r, cape):
    baissen, _ = phasen(r.k)
    if len(baissen) < 5:
        return None
    ersterm = monat_von(r.t[0])
    letzterm = monat_von(r.t[-1])
    alle = [v for m, v in cape.items() if ersterm <= m <= letzterm]
    tief = [cape[monat_von(r.t[b[2]])] for b in baissen if monat_von(r.t[b[2]]) in cape]
    hoch = [cape[monat_von(r.t[b[0]])] for b in baissen if monat_von(r.t[b[0]]) in cape]
    if len(tief) < 5 or len(hoch) < 5 or not alle:
        return None
    ma = mittel(alle)
    mt = mittel(tief)
    unter = anteil(tief, lambda x: x < ma)
    u = "STIMMT" if mt <= 0.85 * ma and unter >= 70 else "HAENGT_AB" if mt < ma else "STIMMT_NICHT"
    return karte("PESSIMISMUS", u, "ANTEIL", [mt, mittel(hoch), ma, len(tief), unter], "n0,n0,n0,n0,p0",
                 [("b0", mt, "n0", "up"), ("b1", ma, "n0", "neutral"), ("b2", mittel(hoch), "n0", "down")], von=datum(r.t[0]).year, bis=datum(r.t[-1]).year)


def rezvorweg(r):
    leads, ups, nach = [], [], []
    for py, pm, ty, tm in NBER:
        a = r.ab(dt.date(py, pm, 1).toordinal() - EPOCH)
        ny, nm = (ty, tm + 1) if tm < 12 else (ty + 1, 1)
        e = r.ab(dt.date(ny, nm, 1).toordinal() - EPOCH)
        if e >= r.n or e - a < 2:
            continue
        tief = min(range(a, e), key=lambda i: r.k[i])
        leads.append((ty * 12 + tm - 1) - monat_von(r.t[tief]))
        ups.append((r.k[e - 1] / r.k[tief] - 1) * 100)
        v = r.vor(e - 1, 365)
        if v is not None:
            nach.append(v)
    if len(leads) < 8 or not nach:
        return None
    voraus = anteil(leads, lambda x: x >= 1)
    md = median(leads)
    u = "STIMMT" if voraus >= 80 and md >= 3 else "HAENGT_AB" if voraus >= 60 else "STIMMT_NICHT"
    return karte("REZVORWEG", u, "PUNKTE", [len(leads), mittel(leads), voraus, md, mittel(ups), mittel(nach)], "n0,n1,p0,n1,s0,s1",
                 reihe=leads, von=NBER[0][0], bis=NBER[-1][2])


def zinsen_monate(irx, tnx):
    return letzte_je_monat(*irx), letzte_je_monat(*tnx)


def zukunft12(enden):
    kurs = dict(enden)
    return {m: (kurs[m + 12] / v - 1) * 100 for m, v in enden if m + 12 in kurs}


def zinskurve(enden, irx, tnx):
    ir, tn = zinsen_monate(irx, tnx)
    f12 = zukunft12(enden)
    inv, sonst, monate_inv = [], [], []
    for m in sorted(f12):
        if m in ir and m in tn:
            if tn[m] - ir[m] < 0:
                inv.append(f12[m])
                monate_inv.append(m)
            else:
                sonst.append(f12[m])
    if len(inv) < 24 or len(sonst) < 24:
        return None
    episoden, letzter = [], -100
    for m in monate_inv:
        if m - letzter > 6:
            episoden.append(m)
        letzter = m
    mit = sum(1 for em in episoden if any(em < py * 12 + pm - 1 <= em + 24 for py, pm, _, _ in NBER))
    ab = mittel([f12[m] for m in episoden])
    t = -t_zwei_u(inv, sonst, 12)
    rez_ok = len(episoden) >= 5 and mit / len(episoden) >= 0.8
    kurse_ok = t >= 1
    u = "STIMMT" if rez_ok and kurse_ok else "HAENGT_AB" if rez_ok or kurse_ok else "STIMMT_NICHT"
    return karte("ZINSKURVE", u, "RENDITE", [len(episoden), mit, mittel(inv), anteil(inv, lambda x: x > 0), mittel(sonst), len(inv), ab],
                 "n0,n0,s1,p0,s1,n0,s1", [("b0", mittel(inv)), ("b1", mittel(sonst))], von=1962, bis=enden[-1][0] // 12)


def fed(enden, irx):
    ir = letzte_je_monat(*irx)
    f12 = zukunft12(enden)
    senk, erh = [], []
    for m in sorted(f12):
        if m in ir and m - 6 in ir:
            d = ir[m] - ir[m - 6]
            if d <= -0.5:
                senk.append(f12[m])
            elif d >= 0.5:
                erh.append(f12[m])
    if len(senk) < 24 or len(erh) < 24:
        return None
    u = urteil_t(t_zwei_u(senk, erh, 12))
    return karte("FED", u, "RENDITE", [mittel(senk), anteil(senk, lambda x: x > 0), len(senk), mittel(erh), anteil(erh, lambda x: x > 0), len(erh)],
                 "s1,p0,n0,s1,p0,n0", [("b0", mittel(senk)), ("b1", mittel(erh))], von=1960, bis=enden[-1][0] // 12)


def gesamt_index(kurs, div):
    """Monthly series of total return according to Shiller: price plus one twelfth of the annual dividend, per month. Returns {month: level}."""
    ms = sorted(kurs)
    aus = {ms[0]: 1.0}
    for a, b in zip(ms, ms[1:]):
        if b != a + 1 or b not in div:
            continue
        aus[b] = aus[a] * (kurs[b] + div[b] / 12) / kurs[a]
    return aus


def vor120(tr, m):
    if m in tr and m + 120 in tr:
        return ((tr[m + 120] / tr[m]) ** (1 / 10) - 1) * 100
    return None


def shiller(cape, tr):
    paare = []
    for m in sorted(cape):
        v = vor120(tr, m)
        if v is not None:
            paare.append((cape[m], v))
    if len(paare) < 600:
        return None
    paare.sort(key=lambda p: p[0])
    n = len(paare)
    gruppen = [[p[1] for p in paare[n * q // 5:n * (q + 1) // 5]] for q in range(5)]
    mw = [mittel(g) for g in gruppen]
    if mw[4] <= mw[0] - 4:
        u = "STIMMT"
    elif mw[4] < mw[0]:
        u = "HAENGT_AB"
    else:
        u = "STIMMT_NICHT"
    return karte("SHILLER", u, "RENDITE", mw + [n, paare[n // 5][0], paare[n * 4 // 5][0]], "s1,s1,s1,s1,s1,n0,n0,n0",
                 [("b%d" % i, mw[i]) for i in range(5)], von=min(cape) // 12, bis=max(m for m in cape if vor120(tr, m) is not None) // 12 + 10)


def vixkauf(r, vix, alle12):
    tag, wert = vix
    scharf = True
    drei, zwoelf = [], []
    for t, w in zip(tag, wert):
        if w < 25:
            scharf = True
        elif w >= 30 and scharf:
            scharf = False
            i = r.ab(t)
            if i >= r.n or r.t[i] != t:
                continue
            v12 = r.vor(i, 365)
            if v12 is None:
                continue
            zwoelf.append(v12)
            drei.append(r.vor(i, 91))
    if len(zwoelf) < 8:
        return None
    m12 = mittel(zwoelf)
    p12 = anteil(zwoelf, lambda x: x > 0)
    u = "STIMMT" if m12 >= alle12 + 3 and p12 >= 75 else "HAENGT_AB" if m12 > alle12 else "STIMMT_NICHT"
    return karte("VIXKAUF", u, "RENDITE", [len(zwoelf), mittel(drei), m12, p12, alle12, min(zwoelf), 30], "n0,s1,s1,p0,s1,s0,n0",
                 [("b0", m12), ("b1", alle12)], von=datum(tag[0]).year, bis=datum(r.t[-1]).year)


def faktor_karte(id, reihe):
    """Fama/French: monthly values in percent. Premium per year (monthly average times twelve) overall, up to 1999 and since 2000."""
    tage, werte = reihe
    ms = [monat_von(t) for t in tage]
    alle = list(werte)
    frueh = [w for m, w in zip(ms, werte) if m // 12 < 2000]
    spaet = [w for m, w in zip(ms, werte) if m // 12 >= 2000]
    if len(frueh) < 120 or len(spaet) < 120:
        return None
    je_jahr = {}
    for m, w in zip(ms, werte):
        je_jahr.setdefault(m // 12, []).append(w)
    jahre = []
    for y in sorted(je_jahr):
        if len(je_jahr[y]) == 12:
            f = 1.0
            for w in je_jahr[y]:
                f *= 1 + w / 100
            jahre.append((f - 1) * 100)
    ta, ts = t_einzel(alle, 0.0), t_einzel(spaet, 0.0)
    u = "STIMMT" if ta >= 2 and ts >= 1 else "HAENGT_AB" if ta >= 1 or ts >= 1 else "STIMMT_NICHT"
    return karte(id, u, "RENDITE", [mittel(alle) * 12, mittel(frueh) * 12, mittel(spaet) * 12, anteil(jahre, lambda x: x > 0), len(jahre), min(jahre)],
                 "s1,s1,s1,p0,n0,s0", [("b0", mittel(alle) * 12), ("b1", mittel(frueh) * 12), ("b2", mittel(spaet) * 12)],
                 von=ms[0] // 12, bis=ms[-1] // 12)


def superbowl(jahre):
    ren = dict(jahre)
    nfc = [ren[y] for y, s in SUPERBOWL if s == 1 and y in ren]
    afc = [ren[y] for y, s in SUPERBOWL if s == 0 and y in ren]
    if len(nfc) < 10 or len(afc) < 10:
        return None
    treffer = sum(1 for y, s in SUPERBOWL if y in ren and ((ren[y] > 0) == (s == 1)))
    n = len(nfc) + len(afc)
    plus = sum(1 for y, s in SUPERBOWL if y in ren and ren[y] > 0)
    u = urteil_t(t_zwei(nfc, afc))
    return karte("SUPERBOWL", u, "RENDITE", [mittel(nfc), anteil(nfc, lambda x: x > 0), len(nfc), mittel(afc), anteil(afc, lambda x: x > 0), len(afc),
                                            100.0 * treffer / n, 100.0 * plus / n],
                 "s1,p0,n0,s1,p0,n0,p0,p0", [("b0", mittel(nfc)), ("b1", mittel(afc))], von=SUPERBOWL[0][0], bis=max(y for y, _ in SUPERBOWL if y in ren))


def f72():
    def exakt(r):
        return math.log(2) / math.log(1 + r / 100)

    fehler = max(abs((72 / r) / exakt(r) - 1) * 100 for r in [3 + 0.5 * i for i in range(19)])
    u = "STIMMT" if fehler <= 3 else "HAENGT_AB"
    return karte("F72", u, "ANTEIL", [exakt(3), exakt(6), exakt(9), exakt(12), fehler], "n1,n1,n1,n1,p1",
                 [("b0", exakt(3), "n1", "neutral"), ("b1", exakt(6), "n1", "neutral"), ("b2", exakt(9), "n1", "neutral"), ("b3", exakt(12), "n1", "neutral")])


def f5prozent():
    def noetig(a):
        return a / (100 - a) * 100

    return karte("F5PROZENT", "STIMMT", "ANTEIL", [noetig(5), noetig(10), noetig(25), noetig(50)], "p1,p1,p1,p0",
                 [("b0", noetig(5), "p1", "neutral"), ("b1", noetig(10), "p1", "neutral"), ("b2", noetig(25), "p1", "down")])


def notgroschen(enden):
    v = [e[1] for e in enden]
    m = [e[0] for e in enden]

    def fenster(h):
        return [(v[i + h] / v[i] - 1) * 100 for i in range(len(v) - h) if m[i + h] - m[i] == h]

    w12, w3 = fenster(12), fenster(3)
    if len(w12) < 240:
        return None
    n12 = anteil(w12, lambda x: x < 0)
    u = "STIMMT" if n12 >= 15 else "HAENGT_AB" if n12 >= 8 else "STIMMT_NICHT"
    return karte("NOTGROSCHEN", u, "ANTEIL", [n12, anteil(w12, lambda x: x <= -20), min(w12), anteil(w3, lambda x: x < 0), min(w3)], "p0,p0,s0,p0,s0",
                 [("b0", anteil(w3, lambda x: x < 0), "p0", "down"), ("b1", n12, "p0", "down"), ("b2", anteil(w12, lambda x: x <= -20), "p0", "down")],
                 von=m[0] // 12, bis=m[-1] // 12)


def kosten30(r):
    rend = cagr_von(r.k[-1] / r.k[0], (r.t[-1] - r.t[0]) / 365.25)

    def ende(c):
        return 1000 * (1 + (rend - c) / 100) ** 30

    return karte("KOSTEN30", "STIMMT", "ANTEIL", [rend, ende(0), ende(0.2), ende(1), ende(2), (1 - ende(1) / ende(0)) * 100], "p1,n0,n0,n0,n0,p0",
                 [("b0", ende(0), "n0", "neutral"), ("b1", ende(0.2), "n0", "neutral"), ("b2", ende(1), "n0", "down"), ("b3", ende(2), "n0", "down")],
                 von=datum(r.t[0]).year, bis=datum(r.t[-1]).year)


def sparplan(enden):
    m = [e[0] for e in enden]
    v = [e[1] for e in enden]
    ein, spar = [], []
    for s in range(len(v) - 36):
        if m[s + 36] - m[s] != 36:
            continue
        ende = v[s + 36]
        ein.append((ende / v[s] - 1) * 100)
        spar.append((sum(ende / v[s + j] for j in range(12)) / 12 - 1) * 100)
    if len(ein) < 240:
        return None
    vorn = sum(1 for a, b in zip(ein, spar) if a > b) * 100.0 / len(ein)
    u = "STIMMT_NICHT" if vorn >= 60 else "STIMMT" if vorn <= 40 else "HAENGT_AB"
    return karte("SPARPLAN", u, "RENDITE", [vorn, mittel(ein), mittel(spar), min(ein), min(spar), len(ein)], "p0,s1,s1,s0,s0,n0",
                 [("b0", mittel(ein)), ("b1", mittel(spar))], von=m[0] // 12, bis=m[-1] // 12)


def serie_wahrsch(n, q, k):
    z = [0.0] * k
    z[0] = 1.0
    ende = 0.0
    for _ in range(n):
        neu = [0.0] * k
        for s in range(k):
            p = z[s]
            if p == 0.0:
                continue
            neu[0] += p * (1 - q)
            if s + 1 >= k:
                ende += p * q
            else:
                neu[s + 1] += p * q
        z = neu
    return ende


def risiko1():
    rest = lambda a: (1 - a / 100) ** 10 * 100
    typ = max(k for k in range(1, 40) if serie_wahrsch(100, 0.5, k) >= 0.5)
    return karte("RISIKO1", "STIMMT", "ANTEIL", [rest(1), rest(2), rest(5), typ, serie_wahrsch(100, 0.5, 10) * 100], "p1,p1,p1,n0,p0",
                 [("b0", rest(1), "p1", "up"), ("b1", rest(2), "p1", "neutral"), ("b2", rest(5), "p1", "down")])


def verlust50(r):
    k = r.k
    sp, spi = k[0], 0
    best, bp, bt = 0.0, 0, 0
    for i in range(r.n):
        if k[i] > sp:
            sp, spi = k[i], i
        d = k[i] / sp - 1
        if d < best:
            best, bp, bt = d, spi, i
    j = next((x for x in range(bt + 1, r.n) if k[x] >= k[bp]), None)
    if j is None:
        return None
    noetig = lambda a: a / (100 - a) * 100
    return karte("VERLUST50", "STIMMT", "ANTEIL", [noetig(10), noetig(25), noetig(50), noetig(75), best * 100, (r.t[j] - r.t[bp]) / 365.25, datum(r.t[bp]).year],
                 "p0,p0,p0,p0,s0,n0,y",
                 [("b0", noetig(10), "p0", "neutral"), ("b1", noetig(25), "p0", "neutral"), ("b2", noetig(50), "p0", "down"), ("b3", noetig(75), "p0", "down")],
                 von=datum(r.t[0]).year, bis=datum(r.t[-1]).year)


def rule20(tr, kurs, gewinn, cpi):
    unten, oben, alle_m = [], [], 0
    letzter = None
    for m in sorted(kurs):
        v = vor120(tr, m)
        if v is None or m not in gewinn or m not in cpi or m - 12 not in cpi or gewinn[m] <= 0:
            continue
        x = kurs[m] / gewinn[m] + (cpi[m] / cpi[m - 12] - 1) * 100
        (unten if x <= 20 else oben).append(v)
        letzter = m
    if len(unten) < 120 or len(oben) < 120:
        return None
    t = t_zwei_u(unten, oben, 120)
    u = urteil_t(t)
    return karte("RULE20", u, "RENDITE", [mittel(unten), mittel(oben), 100.0 * len(unten) / (len(unten) + len(oben)), len(unten), len(oben)],
                 "s1,s1,p0,n0,n0", [("b0", mittel(unten)), ("b1", mittel(oben))], von=1914, bis=letzter // 12 + 10)


def divzins(tr, kurs, div, zins):
    mit, ohne, letzte = [], [], None
    gesamt = 0
    for m in sorted(kurs):
        v = vor120(tr, m)
        if v is None or m not in div or m not in zins:
            continue
        gesamt += 1
        if div[m] / kurs[m] * 100 > zins[m]:
            mit.append(v)
            letzte = m // 12
        else:
            ohne.append(v)
    if len(mit) < 120 or len(ohne) < 120:
        return None
    u = urteil_t(t_zwei_u(mit, ohne, 120))
    bis = max(m for m in kurs if vor120(tr, m) is not None) // 12 + 10
    if u == "STIMMT" and letzte < bis - 30:
        u = "HAENGT_AB"
    return karte("DIVZINS", u, "RENDITE", [100.0 * len(mit) / gesamt, letzte, mittel(mit), mittel(ohne), len(mit), len(ohne)], "p0,y,s1,s1,n0,n0",
                 [("b0", mittel(mit)), ("b1", mittel(ohne))], von=min(kurs) // 12, bis=bis)


def buffett(w5, bip):
    wm = letzte_je_monat(*w5)
    quartale = sorted((monat_von(t), v) for t, v in zip(*bip))
    ms = sorted(wm)
    stufen = ([], [], [])
    zaehl = 0
    for m in ms:
        if m + 60 not in wm:
            continue
        g = None
        for qm, v in quartale:
            if qm <= m:
                g = v
            else:
                break
        if g is None:
            continue
        ratio = wm[m] * 1000 / g * 100
        fwd = ((wm[m + 60] / wm[m]) ** (1 / 5) - 1) * 100
        stufen[0 if ratio < 100 else 1 if ratio <= 150 else 2].append(fwd)
    if any(len(s) < 12 for s in stufen):
        return None
    mw = [mittel(s) for s in stufen]
    t = t_zwei_u(stufen[0], stufen[2], 60)
    u = "STIMMT" if mw[2] <= mw[0] - 3 and t >= 2 else "HAENGT_AB" if mw[2] < mw[0] else "STIMMT_NICHT"
    return karte("BUFFETT", u, "RENDITE", mw + [len(stufen[0]), len(stufen[1]), len(stufen[2])], "s1,s1,s1,n0,n0,n0",
                 [("b0", mw[0]), ("b1", mw[1]), ("b2", mw[2])], von=ms[0] // 12, bis=ms[-1] // 12)


GRUPPEN = [
    ("RISIKO", ["EINBAHN", "ZEITHEILT", "ZEIT", "KRISE"]),
    ("HANDELN", ["DIP", "MESSER", "KANONEN", "ATH", "TREND", "GOLDEN", "STOP", "GEWINNE", "HINHER", "VIXKAUF", "GERUECHT", "ZINSENTSCHEID"]),
    ("KALENDER", ["SELLMAY", "SEPTEMBER", "OKTOBER", "JANUAR", "BAROMETER", "ERSTERTAG", "FUENFTAGE", "SANTA", "MONATSWECHSEL", "MONTAG",
                  "FREITAG13", "FEIERTAG", "HEXEN", "PRAESI", "MIDTERM"]),
    ("ZYKLEN", ["HAUSSE", "NAEHRT", "MEANREV", "TRENDENDE", "PESSIMISMUS", "REZVORWEG"]),
    ("MAKRO", ["FED", "ZINSKURVE", "SHILLER"]),
    ("STILE", ["KLEIN", "WERT", "MOMENTUM", "DOGS"]),
    ("KURIOS", ["SUPERBOWL", "ROCKLAENGE"]),
    ("FAUST", ["F72", "F5PROZENT", "NOTGROSCHEN", "KOSTEN30", "SPARPLAN", "STOP8", "RISIKO1",
               "VERLUST50", "RULE20", "PEG", "RULE40", "DIVZINS", "BUFFETT"]),
]
IDS = [i for _, l in GRUPPEN for i in l]
LAUFZEIT = ["EINBAHN"]
OFFEN_IDS = ["GERUECHT", "ZINSENTSCHEID", "DOGS", "ROCKLAENGE", "PEG", "RULE40"]


def optional(ordner, name, positiv=True):
    try:
        return lesen(ordner + "/" + name + ".csv", positiv)
    except OSError:
        return None


def main():
    ordner = sys.argv[1].rstrip("/\\")
    tage, kurs = lesen(ordner + "/y_gspc.csv")
    r = R(tage, kurs)
    enden = monatsenden(r)
    monate = monatsrenditen(enden)
    jahre = jahresrenditen(enden)
    alle = alle_zwoelf(r)
    bis = datum(tage[-1]).year
    # EINBAHN (calendar years of the index) is computed by the app from the price series itself; the file carries no annual returns of an index
    karten = [zeitheilt(enden), zeit(r), dip(r, alle), messer(r), kanonen(r, alle), rekord(r, alle),
              regel_karte("TREND", lauf_trend(r), bis), regel_karte("STOP", lauf_stopp(r), bis), hinher(r), sellmay(enden, r),
              monat_karte("SEPTEMBER", 8, -1, monate), monat_karte("JANUAR", 0, 1, monate), barometer(enden), santa(r), montag(r),
              praesident(jahre), hausse(r), naehrt(jahre),
              krise(r), golden(r, alle), regel_karte("GEWINNE", lauf_gewinne(r), bis, "n1"), monat_karte("OKTOBER", 9, -1, monate),
              erste_tage(r, "ERSTERTAG", 1), erste_tage(r, "FUENFTAGE", 5), monatswechsel(r), freitag13(r), feiertag(r), hexen(r), midterm(jahre, enden, alle),
              meanrev(jahre), trendende(r, alle), superbowl(jahre),
              f72(), f5prozent(), notgroschen(enden), kosten30(r), sparplan(enden), regel_karte("STOP8", lauf_stopp(r, 0.08), bis), risiko1(), verlust50(r),
              rezvorweg(r)]
    karten += [offen(i) for i in OFFEN_IDS]
    irx, tnx = optional(ordner, "y_irx"), optional(ordner, "y_tnx")
    vix = optional(ordner, "y_vix")
    cape = optional(ordner, "shiller_cape")
    skurs, sdiv, szins, sgew = (optional(ordner, n) for n in ("shiller_kurs", "shiller_dividende", "shiller_zins", "shiller_gewinn"))
    cpi = optional(ordner, "cpi")
    w5, bip = optional(ordner, "y_w5000"), optional(ordner, "bea_bip")
    if irx and tnx:
        karten.append(zinskurve(enden, irx, tnx))
    if irx:
        karten.append(fed(enden, irx))
    if vix:
        i90 = r.ab(dt.date(1990, 1, 2).toordinal() - EPOCH)
        w = [v for v in (r.vor(i, 365) for i in range(i90, r.n)) if v is not None]
        karten.append(vixkauf(r, vix, mittel(w)))
    if cape:
        km = letzte_je_monat(*cape)
        karten.append(pessimismus(r, km))
        if skurs and sdiv:
            tr = gesamt_index(letzte_je_monat(*skurs), letzte_je_monat(*sdiv))
            karten.append(shiller(km, tr))
            if sgew and cpi:
                karten.append(rule20(tr, letzte_je_monat(*skurs), letzte_je_monat(*sgew), letzte_je_monat(*cpi)))
            if szins:
                karten.append(divzins(tr, letzte_je_monat(*skurs), letzte_je_monat(*sdiv), letzte_je_monat(*szins)))
    if w5 and bip:
        karten.append(buffett(w5, bip))
    for id, n in (("KLEIN", "ff_smb"), ("WERT", "ff_hml"), ("MOMENTUM", "ff_mom")):
        f = optional(ordner, n, False)
        if f:
            karten.append(faktor_karte(id, f))
    karten = [k for i in IDS for k in karten if k is not None and k["id"] == i]
    letzter = enden[-1][0]
    datei = {"stand": "%04d-%02d" % (letzter // 12, letzter % 12 + 1), "karten": karten}
    with open(sys.argv[2], "w", encoding="utf-8", newline="") as f:
        f.write(json.dumps(datei, ensure_ascii=False, separators=(",", ":")))
    for k in karten:
        print(k["id"], k["urteil"], k["von"], k["bis"], k["z"], [(b["k"], b["w"]) for b in k["balken"]], k["reihe"][:20])
    print("Ohne Karte (Laufzeit in der App: %s): %s" % (LAUFZEIT, [i for i in IDS if i not in LAUFZEIT and all(k["id"] != i for k in karten)]))


main()
