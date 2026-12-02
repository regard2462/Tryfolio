# -*- coding: utf-8 -*-
"""Baut Eintraege fuer assets/copytrading/verlauf.json (Wochenreihe und Quartalsbewegungen je Anleger) aus den 13F-HR-Meldungen
bei EDGAR und Tageskursen von Yahoo Finance.

Je Anleger der Datei investoren.json (CIK):
1. Meldungen: data.sec.gov/submissions (auch die aelteren Listen), je Stichtag die zuletzt eingereichte 13F-HR, ab dem
   Stichtag --von (Vorgabe 2021-09-30) bis zum juengsten.
2. Bestandstabelle je Meldung wie investoren_holen.py (je CUSIP und Art zusammengefasst, Tausend-Dollar-Werte mal 1000).
3. Kuerzel nur aus vorhandenen Zuordnungen (investoren.json, gesamt13f.json "cusip", zuordnung_hand.json). Bewertet werden die
   groessten Aktienpositionen mit Kuerzel und Kursreihe (hoechstens --max je Quartal); "abgedeckt" ist ihr Anteil am
   Gesamtwert der Meldung (Aktien und Anleihen).
4. Reihe: Bestand zum Stichtag mit den gemeldeten Stueckzahlen, bis zum naechsten Stichtag gehalten, Quartale aneinandergehaengt
   (Index 100 am ersten Stichtag). Punkte: jeder Stichtag, jeder Freitag und der letzte Kurstag. Euro-Reihe mit dem
   Wechselkurs EURUSD=X des Tages.
5. Bewegungen je Quartal gegenueber dem Vorquartal: neu, raus, mehr, weniger. usd bei neu der Wert, bei raus minus der alte
   Wert, sonst Aenderung der Stueckzahl mal Kurs je Stueck der neuen Meldung; die 15 groessten mit Kuerzel.

Abrufe: SEC nur *.sec.gov (Abruf aus investoren_holen.py: hoechstens 2 je Sekunde, Abbruch bei 403 oder 429), Yahoo
(query1.finance.yahoo.com, 2 Sekunden Pause, Abbruch bei 403 oder 429, Chrome-Kennung ohne Kontaktangaben). Antworten liegen
im Zwischenspeicher (--ordner), ein zweiter Lauf ruft nichts erneut ab.

Aufruf: python -I verlauf_bauen.py --aus <verlauf-neu.json> [--ziel <investoren.json>] [--ordner <Zwischenspeicher>]
                                   [--nur id,id] [--von JJJJ-MM-TT] [--max 60] [--trocken 1] [--fortsetzen 1] [--schreiben <verlauf.json>] [--stand JJJJ-MM-TT]
        --fortsetzen 1: vorhandene Eintraege um juengere Quartale aus investoren.json verlaengern
        --schreiben: Ergebnis in diese Datei einfuegen (vorhandene bleiben, neue Anleger hinten, stand und quelle gesetzt)
        --trocken 1: nur Meldungen laden, Abdeckung und Zahl der noetigen Kursreihen zeigen (kein Abruf bei Yahoo)
        Ohne --nur alle Anleger der Datei, die in verlauf.json noch fehlen (--vorhanden <verlauf.json>).
"""
import bisect
import datetime as dt
import importlib.util
import json
import os
import re
import sys
import time
import urllib.error
import urllib.parse
import urllib.request

HIER = os.path.dirname(os.path.abspath(__file__))
REPO = os.path.normpath(os.path.join(HIER, "..", ".."))
YAHOO_UA = ("Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) "
            "Chrome/130.0 Safari/537.36")

_spec = importlib.util.spec_from_file_location("investoren_holen", os.path.join(HIER, "investoren_holen.py"))
ih = importlib.util.module_from_spec(_spec)
_spec.loader.exec_module(ih)


def tag(s):
    return (dt.date.fromisoformat(s) - dt.date(1970, 1, 1)).days


def datum(n):
    return (dt.date(1970, 1, 1) + dt.timedelta(days=n)).isoformat()


# ------------------------------------------------------------------ Kurse

class Kurse:
    def __init__(self, ordner):
        self.ordner = ordner
        os.makedirs(ordner, exist_ok=True)
        self.karten = {}
        self.letzter = 0.0
        self.abrufe = 0
        self.trocken = False
        self.gesehen = set()

    def _pfad(self, sym):
        return os.path.join(self.ordner, re.sub(r"[^A-Za-z0-9._=-]", "_", sym) + ".json")

    def reihe(self, sym):
        """(Tage sortiert, Karte Tag -> Schlusskurs); leer, wenn Yahoo die Reihe nicht kennt."""
        if sym in self.karten:
            return self.karten[sym]
        if self.trocken and not os.path.exists(self._pfad(sym)):
            self.gesehen.add(sym)
            return ([0], {0: 1.0})
        pfad = self._pfad(sym)
        if not os.path.exists(pfad):
            url = "https://query1.finance.yahoo.com/v8/finance/chart/%s?range=6y&interval=1d" % urllib.parse.quote(sym)
            daten = None
            for versuch in range(3):
                warte = self.letzter + 2.0 - time.monotonic()
                if warte > 0:
                    time.sleep(warte)
                self.letzter = time.monotonic()
                self.abrufe += 1
                try:
                    req = urllib.request.Request(url, headers={"User-Agent": YAHOO_UA})
                    with urllib.request.urlopen(req, timeout=60) as r:
                        daten = r.read()
                    break
                except urllib.error.HTTPError as e:
                    if e.code in (403, 429):
                        print("ABBRUCH: HTTP %d bei Yahoo (%s), Abrufe %d" % (e.code, sym, self.abrufe), file=sys.stderr)
                        os._exit(3)
                    if e.code == 404:
                        daten = b"{}"
                        break
                    time.sleep(3 * (versuch + 1))
                except Exception:  # noqa: BLE001
                    time.sleep(3 * (versuch + 1))
            if daten is None:
                raise RuntimeError("Yahoo-Abruf fehlgeschlagen: " + sym)
            with open(pfad, "wb") as f:
                f.write(daten)
        with open(pfad, "rb") as f:
            roh = f.read()
        karte = {}
        try:
            r = json.loads(roh)["chart"]["result"][0]
            # bereinigter Schlusskurs (Splits und Ausschuettungen), sonst der Schlusskurs
            adj = (r["indicators"].get("adjclose") or [{}])[0].get("adjclose")
            for t, c in zip(r["timestamp"], adj or r["indicators"]["quote"][0]["close"]):
                if c and c > 0:
                    karte[t // 86400] = float(c)
        except (KeyError, IndexError, TypeError, ValueError):
            karte = {}
        tage = sorted(karte)
        self.karten[sym] = (tage, karte)
        return self.karten[sym]

    def am(self, sym, d):
        """Schlusskurs am Tag d oder am letzten Handelstag davor; None vor dem ersten Kurs."""
        tage, karte = self.reihe(sym)
        i = bisect.bisect_right(tage, d)
        return karte[tage[i - 1]] if i else None

    def hat(self, sym):
        return bool(self.reihe(sym)[0])


def yahoo_symbol(k):
    return k.replace(".", "-").upper()


# ------------------------------------------------------------------ Meldungen

def alle_meldungen(abruf, cik):
    sub = ih.sub_laden(abruf, cik)
    hr, _ = ih.meldungen(sub)
    for datei in sub["filings"].get("files", []):
        # aeltere Listen nur, wenn sie Stichtage ab 2021 enthalten koennten
        if datei.get("filingTo", "9999") < "2021-10-01":
            continue
        d = abruf.holen("https://data.sec.gov/submissions/" + datei["name"])
        if d is None:
            continue
        mehr = json.loads(d.decode("utf-8"))
        h2, _ = ih.meldungen({"filings": {"recent": mehr}})
        hr += h2
    je = {}
    for m in hr:
        alt = je.get(m["stichtag"])
        if alt is None or m["eingang"] > alt["eingang"]:
            je[m["stichtag"]] = m
    return je


def quartale_laden(abruf, cik, je, stichtage, kz):
    aus = []
    voll_alt = None
    for s in stichtage:
        m = je.get(s)
        if m is None:
            aus.append(None)
            continue
        basis = "https://www.sec.gov/Archives/edgar/data/%d/%s/" % (int(cik), m["acc"].replace("-", ""))
        idx = abruf.holen(basis + "index.json")
        namen = ih.tabellen_dateien(idx.decode("utf-8", "replace")) if idx else []
        xml = abruf.holen(basis + namen[0]) if namen else None
        if not xml:
            aus.append(None)
            continue
        voll, _ = ih.auswerten(xml.decode("utf-8", "replace"), s, kz, voll_alt)
        if voll:
            voll_alt = voll
        aus.append({"stichtag": s, "eingang": m["eingang"], "pos": voll})
    return aus


def vierteljahre(von, bis):
    """Quartalsenden von von bis bis (einschliesslich), ISO-Text."""
    j, m = int(von[:4]), int(von[5:7])
    aus = []
    while True:
        ende = (dt.date(j + (m // 12), m % 12 + 1, 1) - dt.timedelta(days=1))
        s = ende.isoformat()
        if s > bis:
            break
        if s >= von:
            aus.append(s)
        m += 3
        if m > 12:
            m -= 12
            j += 1
    return aus


# ------------------------------------------------------------------ Rechnung

def auswahl(q, kz, kurse, maximal):
    """Bewertete Positionen: Aktien mit Kuerzel und Kursreihe, groesste zuerst; Anteil am Gesamtwert."""
    # summe der ganzen Meldung (bei gekappten Listen aus investoren.json ist pos nur ein Teil)
    gesamt = q.get("summe") or ih.summe(q["pos"]) or 1.0
    gewaehlt, wert = [], 0.0
    for p in q["pos"]:
        if p["art"] != "aktie" or not p.get("kuerzel"):
            continue
        sym = yahoo_symbol(p["kuerzel"])
        if not kurse.hat(sym):
            continue
        d = tag(q["stichtag"])
        if kurse.am(sym, d) is None:
            continue
        gewaehlt.append((sym, p))
        wert += p["wert"]
        if len(gewaehlt) >= maximal:
            break
    return gewaehlt, min(1.0, wert / gesamt)


def namenskarte(vorhanden):
    """Name laut Meldung -> Kuerzel aus den Bewegungen der vorhandenen Eintraege, nur eindeutige Namen. Ergaenzt Kuerzel fuer
    Wertpapiere, die nicht mehr notiert sind (Zuordnung nach CUSIP kennt sie nicht)."""
    je = {}
    for e in vorhanden.values():
        for q in e["quartale"]:
            for b in q["bewegungen"]:
                if b[0]:
                    je.setdefault(b[1], set()).add(b[0])
    return {n: next(iter(k)) for n, k in je.items() if len(k) == 1}


def bewegungen(neu, alt, kz, namen=None):
    """Quartalsbewegungen wie in verlauf.json: je CUSIP (nur Aktien), die 15 groessten mit Kuerzel."""
    namen = namen or {}

    def kuerzel(p):
        return p.get("kuerzel") or namen.get(p["name"])
    a = {p["cusip"]: p for p in alt["pos"] if p["art"] == "aktie"}
    n = {p["cusip"]: p for p in neu["pos"] if p["art"] == "aktie"}
    aus = []
    for c, p in n.items():
        k = kuerzel(p)
        if not k:
            continue
        o = a.get(c)
        if o is None:
            aus.append([k, p["name"], "neu", None, round(p["wert"], 2)])
        elif p["stueck"] > 0 and o["stueck"] > 0 and abs(p["stueck"] - o["stueck"]) > 1e-9:
            kurs = p["wert"] / p["stueck"]
            d = (p["stueck"] - o["stueck"]) * kurs
            aus.append([k, p["name"], "mehr" if d > 0 else "weniger", round((p["stueck"] / o["stueck"] - 1) * 100, 2), round(d, 2)])
    for c, o in a.items():
        k = kuerzel(o)
        if c not in n and k:
            aus.append([k, o["name"], "raus", -100, round(-o["wert"], 2)])
    aus.sort(key=lambda x: -abs(x[4]))
    return aus[:15]


def reihe_bauen(quartale, waehlen, kurse, fx, ende):
    """Wochenreihe: quartale sind geordnet, waehlen[i] = (Positionen, abgedeckt)."""
    stichtage = [tag(q["stichtag"]) for q in quartale]
    freitage = []
    d = stichtage[0]
    while d <= ende:
        if (dt.date(1970, 1, 1) + dt.timedelta(days=d)).weekday() == 4:
            freitage.append(d)
        d += 1
    punkte = sorted(set(stichtage) | set(freitage) | {ende})
    punkte = [p for p in punkte if stichtage[0] <= p <= ende]
    index = {}
    basis = 100.0
    for i, q in enumerate(quartale):
        s = stichtage[i]
        bis = stichtage[i + 1] if i + 1 < len(quartale) else ende
        gew = waehlen[i][0]
        stueck = []
        for sym, p in gew:
            k0 = kurse.am(sym, s)
            n = p["stueck"] if p["stueck"] > 0 else p["wert"] / k0
            stueck.append((sym, n))

        def v(t):
            return sum(n * (kurse.am(sym, t) or 0.0) for sym, n in stueck)
        v0 = v(s)
        if v0 <= 0:
            raise RuntimeError("Bestand ohne Wert zum " + datum(s))
        for t in punkte:
            if s <= t <= bis and not (t == s and i > 0):
                index[t] = basis * v(t) / v0
        basis = basis * v(bis) / v0
    ts = sorted(index)
    usd = [round(index[t], 2) for t in ts]
    fx0 = fx.am("EURUSD=X", ts[0])
    eur = [round(index[t] * fx0 / fx.am("EURUSD=X", t), 2) for t in ts]
    return {"t": [datum(t) for t in ts], "usd": usd, "eur": eur}


def fortsetzen(alt, inv_quartale, kz, kurse, maximal, namen=None, voll=None):
    """Verlaengert einen vorhandenen Eintrag um die juengeren Quartale aus investoren.json (neueste zuerst, Positionen
    mit Kuerzel, Stueck und Wert). Die Punkte nach dem neuen Stichtag (Bestand des alten Quartals) werden ersetzt:
    Index zum Stichtag mit dem alten Bestand, danach mit dem neuen. Gibt None zurueck, wenn nichts anzuhaengen ist."""
    letzte = alt["quartale"][-1]["stichtag"]
    neue = [q for q in reversed(inv_quartale) if q["stichtag"] > letzte]
    if not neue:
        return None
    vor = next((q for q in inv_quartale if q["stichtag"] == letzte), None)
    if vor is None:
        return None
    kette = [{"stichtag": q["stichtag"], "eingang": q["eingereicht"], "pos": q["positionen"], "summe": q["summe"]} for q in [vor] + neue]
    # gekappte Listen (Bridgewater) durch die ganze Tabelle der Meldung ersetzen, sonst gelten Werte ausserhalb der groessten
    # Positionen als verkauft und die Abdeckung wirkt zu hoch
    for q in kette:
        if voll and q["stichtag"] in voll:
            q["pos"] = voll[q["stichtag"]]["pos"]
            q["summe"] = ih.summe(q["pos"])
    for q in kette:
        q["pos"] = sorted(q["pos"], key=lambda p: -p["wert"])
    waehlen = [auswahl(q, kz, kurse, maximal) for q in kette]
    punkte = [(tag(t), u, e) for t, u, e in zip(alt["woche"]["t"], alt["woche"]["usd"], alt["woche"]["eur"])]
    s1 = tag(kette[1]["stichtag"])
    behalten = [p for p in punkte if p[0] <= s1]
    tc, uc, ec = behalten[-1]

    def bestand(i):
        out = []
        for sym, p in waehlen[i][0]:
            k0 = kurse.am(sym, tag(kette[i]["stichtag"]))
            out.append((sym, p["stueck"] if p["stueck"] > 0 else p["wert"] / k0))
        return out

    def wert(b, t):
        return sum(n * (kurse.am(sym, t) or 0.0) for sym, n in b)
    b0 = bestand(0)
    basis = uc * wert(b0, s1) / wert(b0, tc)  # Index am neuen Stichtag mit dem alten Bestand
    neu_t, neu_u = [], []
    if s1 > tc:
        neu_t.append(s1)
        neu_u.append(basis)
    ende = max(max(kurse.reihe(sym)[0]) for sym, _ in waehlen[-1][0])
    for i in range(1, len(kette)):
        s = tag(kette[i]["stichtag"])
        bis = tag(kette[i + 1]["stichtag"]) if i + 1 < len(kette) else ende
        b = bestand(i)
        v0 = wert(b, s)
        d = s
        while d <= bis:
            if (dt.date(1970, 1, 1) + dt.timedelta(days=d)).weekday() == 4 and d > s:
                neu_t.append(d)
                neu_u.append(basis * wert(b, d) / v0)
            d += 1
        if i + 1 < len(kette):
            neu_t.append(bis)
            neu_u.append(basis * wert(b, bis) / v0)
            basis = basis * wert(b, bis) / v0
        elif not neu_t or neu_t[-1] != ende:
            neu_t.append(ende)
            neu_u.append(basis * wert(b, ende) / v0)
    paare = sorted(set(zip(neu_t, neu_u)))
    t_neu = [p[0] for p in paare]
    u_neu = [p[1] for p in paare]
    fx0 = kurse.am("EURUSD=X", tc)
    ts = [p[0] for p in behalten] + t_neu
    us = [p[1] for p in behalten] + [round(x, 2) for x in u_neu]
    es = [p[2] for p in behalten] + [round(ec * (u / uc) * fx0 / kurse.am("EURUSD=X", t), 2) for t, u in zip(t_neu, u_neu)]
    quartale = list(alt["quartale"])
    for i in range(1, len(kette)):
        q = kette[i]
        quartale.append({"stichtag": q["stichtag"], "eingereicht": q["eingang"], "wertUsd": round(q["summe"]),
                         "positionen": len([p for p in q["pos"]]), "abgedeckt": round(waehlen[i][1], 2),
                         "bewegungen": bewegungen(q, kette[i - 1], kz, namen)})
    return {"quartale": quartale, "woche": {"t": [datum(t) for t in ts], "usd": us, "eur": es}}


def main():
    args = sys.argv[1:]
    opt = {"--aus": "", "--ziel": os.path.join(REPO, "app", "src", "main", "assets", "copytrading", "investoren.json"),
           "--vorhanden": os.path.join(REPO, "app", "src", "main", "assets", "copytrading", "verlauf.json"),
           "--ordner": os.path.join(os.environ.get("TRYFOLIO_CACHE", os.path.join(os.environ.get("TEMP", "."), "tryfolio-cache")), "verlauf"),
           "--nur": "", "--von": "2021-09-30", "--max": "60", "--trocken": "", "--fortsetzen": "", "--schreiben": "", "--stand": dt.date.today().isoformat()}
    while args:
        k = args.pop(0)
        if k not in opt or not args:
            raise SystemExit(__doc__)
        opt[k] = args.pop(0)
    if not opt["--aus"] and not opt["--trocken"]:
        raise SystemExit(__doc__)
    with open(opt["--ziel"], encoding="utf-8") as f:
        inv = json.load(f)
    with open(opt["--vorhanden"], encoding="utf-8") as f:
        vorhanden = json.load(f)["investoren"]
    nur = [x for x in opt["--nur"].split(",") if x] or ([] if opt["--fortsetzen"] else [i["id"] for i in inv["investoren"] if i["id"] not in vorhanden])
    abruf = ih.Abruf(os.path.join(opt["--ordner"], "sec"))
    kurse = Kurse(os.path.join(opt["--ordner"], "yahoo"))
    kurse.trocken = bool(opt["--trocken"])
    karte = ih.zuordnung(opt["--ziel"], inv)
    kz = lambda c: karte.get(c)  # noqa: E731
    maximal = int(opt["--max"])
    namen = namenskarte(vorhanden)
    ergebnis = {}
    bericht = []
    for i in inv["investoren"]:
        iid = i["id"]
        if iid not in nur:
            continue
        je = alle_meldungen(abruf, i["cik"])
        if not je:
            bericht.append((iid, "keine 13F-HR"))
            continue
        neuester = max(je)
        # ein Vorquartal vor --von fuer die Bewegungen des ersten Quartals
        vor = vierteljahre(str(int(opt["--von"][:4]) - 1) + opt["--von"][4:], opt["--von"])[-2]
        stichtage = [s for s in vierteljahre(vor, neuester)]
        geladen = quartale_laden(abruf, i["cik"], je, stichtage, kz)
        fertig = [q for q in geladen if q is not None]
        if len(fertig) < 3:
            bericht.append((iid, "zu wenige Meldungen (%d)" % len(fertig)))
            continue
        ersttag = fertig[0]["stichtag"]
        # Luecken (Quartal ohne Meldung) werden uebersprungen: der Bestand bleibt bis zur naechsten Meldung gehalten
        fx = kurse
        if not kurse.trocken and not kurse.hat("EURUSD=X"):
            raise RuntimeError("EURUSD=X fehlt")
        waehlen = [auswahl(q, kz, kurse, maximal) for q in fertig]
        if kurse.trocken:
            print("%s: %d Quartale, abgedeckt %.2f bis %.2f, neue Kuerzel bisher %d" % (
                iid, len(fertig), min(w[1] for w in waehlen), max(w[1] for w in waehlen), len(kurse.gesehen)), flush=True)
            continue
        ab = [k for k, q in enumerate(fertig) if q["stichtag"] >= opt["--von"]]
        qs = [fertig[k] for k in ab]
        wl = [waehlen[k] for k in ab]
        letzte = max(max(kurse.reihe(sym)[0]) for sym, _ in wl[-1][0])
        woche = reihe_bauen(qs, wl, kurse, fx, letzte)
        quartale = []
        for k in ab:
            q = fertig[k]
            vorq = fertig[k - 1] if k > 0 else None
            quartale.append({
                "stichtag": q["stichtag"], "eingereicht": q["eingang"], "wertUsd": round(ih.summe(q["pos"])),
                "positionen": len(q["pos"]), "abgedeckt": round(waehlen[k][1], 2),
                "bewegungen": bewegungen(q, vorq, kz, namen) if vorq else [],
            })
        ergebnis[iid] = {"quartale": quartale, "woche": woche}
        bericht.append((iid, "%d Quartale (%s bis %s), %d Punkte, abgedeckt %.2f bis %.2f, Yahoo-Abrufe %d, SEC-Abrufe %d" % (
            len(quartale), quartale[0]["stichtag"], quartale[-1]["stichtag"], len(woche["t"]),
            min(w[1] for w in wl), max(w[1] for w in wl), kurse.abrufe, abruf.anfragen)))
        with open(opt["--aus"], "w", encoding="utf-8", newline="") as f:
            json.dump(ergebnis, f, ensure_ascii=False, separators=(",", ":"))
        print(bericht[-1][0], bericht[-1][1], flush=True)
    if opt["--fortsetzen"] and not kurse.trocken:
        for i in inv["investoren"]:
            iid = i["id"]
            if iid in ergebnis or iid not in vorhanden:
                continue
            voll = None
            letzte = vorhanden[iid]["quartale"][-1]["stichtag"]
            juenger = [q for q in i["quartale"] if q["stichtag"] >= letzte]
            if len(juenger) > 1 and any(sum(p["wert"] for p in q["positionen"] if p["art"] in ("aktie", "anleihe")) < 0.98 * q["summe"] for q in juenger):
                je = alle_meldungen(abruf, i["cik"])
                geladen = quartale_laden(abruf, i["cik"], je, [q["stichtag"] for q in juenger], kz)
                voll = {q["stichtag"]: q for q in geladen if q is not None}
            e = fortsetzen(vorhanden[iid], i["quartale"], kz, kurse, maximal, namen, voll)
            if e is None:
                bericht.append((iid, "nichts anzuhaengen (letztes Quartal " + vorhanden[iid]["quartale"][-1]["stichtag"] + ")"))
                continue
            ergebnis[iid] = e
            bericht.append((iid, "fortgesetzt bis %s, %d Punkte, Yahoo-Abrufe %d" % (e["quartale"][-1]["stichtag"], len(e["woche"]["t"]), kurse.abrufe)))
            print(*bericht[-1], flush=True)
        if opt["--aus"]:
            with open(opt["--aus"], "w", encoding="utf-8", newline="") as f:
                json.dump(ergebnis, f, ensure_ascii=False, separators=(",", ":"))
    if opt["--schreiben"] and not kurse.trocken:
        with open(opt["--vorhanden"], encoding="utf-8") as f:
            datei = json.load(f)
        for iid, e in ergebnis.items():
            datei["investoren"][iid] = e
        datei["stand"] = opt["--stand"]
        with open(opt["--schreiben"], "w", encoding="utf-8", newline="") as f:
            json.dump(datei, f, ensure_ascii=False, separators=(",", ":"))
        print("geschrieben:", opt["--schreiben"], len(datei["investoren"]), "Anleger")
    for b in bericht:
        print(*b)


if __name__ == "__main__":
    main()
