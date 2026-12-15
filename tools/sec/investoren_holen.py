# -*- coding: utf-8 -*-
"""Erneuert assets/copytrading/investoren.json aus den juengsten 13F-HR-Meldungen bei EDGAR.

Je Anleger der Datei (CIK):
1. https://data.sec.gov/submissions/CIK##########.json: juengste Meldung 13F-HR (ohne Berichtigungen), neuester Stichtag zuerst,
   bei gleichem Stichtag die zuletzt eingereichte (wie Edgar13f.meldungen in der App).
2. Verzeichnis der Meldung (index.json) und Bestandstabelle (XML). Je CUSIP und Art zusammengefasst (Edgar13f.positionen):
   art "call"/"put" nach putCall, "anleihe" bei Einheit PRN, sonst "aktie"; Wert in Dollar; groesste zuerst.
3. summe = Wert aller Aktien- und Anleihepositionen der ganzen Tabelle (vor dem Kappen), Optionen nur als Nennwert in
   den Positionen (Edgar13f.quartal).
4. Gekappt wird auf KAPPUNG Positionen (Bridgewater: eigene Grenze in KAPPUNG_JE_ID); die Datei zeigt die groessten.
5. Das Vorquartal eines gekappten Anlegers enthaelt dazu alle Positionen, die im neuen Quartal unter den groessten stehen
   (sonst wuerde die App sie als neu markieren); fehlen sie in der gespeicherten Liste, wird die Meldung des Vorquartals
   ebenfalls geholt.
6. Es bleiben zwei Quartale: das neue und das bisher juengste. Hat der Anleger schon eine Meldung zum selben Stichtag,
   wird sie neu aus EDGAR gebildet; gibt es keine juengere Meldung, bleibt der Eintrag unveraendert.
Kuerzel kommen nur aus vorhandenen Zuordnungen (diese Datei, tools/sec/zuordnung_hand.json, "cusip" in gesamt13f.json),
nicht aus Namensvergleichen; ohne Treffer steht null. Texte, Namen, Reihenfolge der Anleger bleiben unveraendert.

Abrufe: nur *.sec.gov, hoechstens SEC_MAX_JE_SEKUNDE je Sekunde (Vorgabe 2, nie ueber 5), eine Zaehlung ueber alle Abrufe;
bei HTTP 403 oder 429 bricht das Skript sofort ab. Die Kennung (User-Agent) steht in SEC_KENNUNG, sonst gilt die
Vorgabe unten (gewoehnlicher Chrome mit Platzhalter-Kontakt, nichts Persoenliches). Antworten liegen im Zwischenspeicher
(--ordner), ein zweiter Lauf ruft nichts erneut ab.

Aufruf: python -I investoren_holen.py [--ziel <investoren.json>] [--ordner <Zwischenspeicher>] [--stand JJJJ-MM-TT]
                                      [--nur id,id] [--pruefen id,id]
  --pruefen: nichts schreiben; je Anleger die Meldung zum juengsten gespeicherten Stichtag neu bilden und mit der
             gespeicherten Liste vergleichen (Wert, Stueck, Name, Kuerzel, Reihenfolge, summe).
"""
import datetime as dt
import gzip
import json
import os
import re
import sys
import time
import urllib.error
import urllib.request

KENNUNG = ("Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) "
           "Chrome/130.0 Safari/537.36 research contact@example.org")
KAPPUNG = 300
KAPPUNG_JE_ID = {"dalio": 50}
GESCHUETZT = {"scion"}  # letzte Meldung 2025, Vermerk im Text: nie ueberschreiben, nur melden
HIER = os.path.dirname(os.path.abspath(__file__))
REPO = os.path.normpath(os.path.join(HIER, "..", ".."))


class Abruf:
    def __init__(self, ordner):
        self.ordner = ordner
        self.anfragen = 0
        self.naechster = 0.0
        self.pro_sekunde = min(float(os.environ.get("SEC_MAX_JE_SEKUNDE", "2")), 5.0)
        self.ua = os.environ.get("SEC_KENNUNG") or KENNUNG
        os.makedirs(ordner, exist_ok=True)

    def _pfad(self, url):
        return os.path.join(self.ordner, re.sub(r"[^A-Za-z0-9._-]", "_", url.split("://", 1)[1]))

    def holen(self, url):
        host = url.split("://", 1)[1].split("/", 1)[0]
        if not url.startswith("https://") or not (host == "sec.gov" or host.endswith(".sec.gov")):
            raise SystemExit("Nur *.sec.gov: " + url)
        pfad = self._pfad(url)
        if os.path.exists(pfad):
            with open(pfad, "rb") as f:
                return f.read()
        for versuch in range(3):
            warte = self.naechster - time.monotonic()
            if warte > 0:
                time.sleep(warte)
            self.naechster = max(time.monotonic(), self.naechster) + 1.0 / self.pro_sekunde
            self.anfragen += 1
            req = urllib.request.Request(url, headers={"User-Agent": self.ua, "Accept-Encoding": "gzip"})
            try:
                with urllib.request.urlopen(req, timeout=120) as r:
                    daten = r.read()
                    if r.headers.get("Content-Encoding") == "gzip":
                        daten = gzip.decompress(daten)
            except urllib.error.HTTPError as e:
                if e.code in (403, 429):
                    print("ABBRUCH: HTTP %d bei %s (Abrufe bisher %d)" % (e.code, url, self.anfragen), file=sys.stderr)
                    os._exit(3)
                if e.code == 404:
                    return None
                time.sleep(2 * (versuch + 1))
                continue
            except Exception:  # noqa: BLE001
                time.sleep(2 * (versuch + 1))
                continue
            with open(pfad, "wb") as f:
                f.write(daten)
            return daten
        raise RuntimeError("Abruf fehlgeschlagen: " + url)


# ---------------------------------------------------------------- Auswertung wie Edgar13f.kt

def meldungen(sub):
    """Alle 13F-HR (genau diese Form) aus der Liste, neuester Stichtag zuerst; dazu Berichtigungen 13F-HR/A."""
    r = sub["filings"]["recent"]
    hr, ber = [], []
    for i, form in enumerate(r["form"]):
        m = {"acc": r["accessionNumber"][i], "stichtag": r["reportDate"][i], "eingang": r["filingDate"][i]}
        if form == "13F-HR":
            hr.append(m)
        elif form == "13F-HR/A":
            ber.append(m)
    hr.sort(key=lambda m: (m["stichtag"], m["eingang"]), reverse=True)
    return hr, ber


def tabellen_dateien(index_json):
    dateien = re.findall(r'"name"\s*:\s*"([^"]+\.xml)"', index_json)
    dateien = [d for d in dateien if "primary_doc" not in d.lower() and "index" not in d.lower()]
    treffer = [d for d in dateien if "info" in d.lower() or "table" in d.lower()]
    return treffer[:1] if treffer else dateien[:1]


def _feld(x, tag):
    m = re.search(r"<(?:\w+:)?" + tag + r">\s*(?:<!\[CDATA\[)?\s*([^<]*?)\s*(?:\]\]>)?\s*</(?:\w+:)?" + tag + ">", x)
    return m.group(1).strip() if m else ""


def _text(s):
    return s.replace("&amp;", "&").replace("&apos;", "'").replace("&quot;", '"').replace("&lt;", "<").replace("&gt;", ">").strip()


def _zahl(s):
    try:
        return float(s)
    except ValueError:
        return None


def positionen(xml, stichtag, kuerzel):
    faktor = 1000.0 if stichtag and stichtag <= "2022-09-30" else 1.0
    aus = {}
    for m in re.finditer(r"<(?:\w+:)?infoTable>(.*?)</(?:\w+:)?infoTable>", xml, re.S):
        z = m.group(1)
        cusip = _feld(z, "cusip").upper()
        wert = _zahl(_feld(z, "value"))
        if wert is None:
            continue
        wert *= faktor
        stueck = _zahl(_feld(z, "sshPrnamt")) or 0.0
        einheit = _feld(z, "sshPrnamtType")
        pc = _feld(z, "putCall").lower()
        if pc == "call":
            art = "call"
        elif pc == "put":
            art = "put"
        elif einheit.lower() == "prn":
            art = "anleihe"
        else:
            art = "aktie"
        name = _text(_feld(z, "nameOfIssuer"))
        if not cusip or not name or wert <= 0:
            continue
        k = cusip + art
        alt = aus.get(k)
        if alt is None:
            aus[k] = {"name": name, "kuerzel": kuerzel(cusip), "cusip": cusip, "wert": wert, "stueck": stueck, "art": art}
        else:
            alt["wert"] += wert
            alt["stueck"] += stueck
    return sorted(aus.values(), key=lambda p: p["wert"], reverse=True)


def summe(pos):
    return sum(p["wert"] for p in pos if p["art"] in ("aktie", "anleihe"))


def _median(xs):
    xs = sorted(xs)
    return xs[len(xs) // 2] if xs else None


def skala(voll, referenz):
    """Manche Melder tragen den Wert weiter in Tausend Dollar ein (Baupost, Fairfax und andere), obwohl seit 2022 Dollar
    gelten. Erkennung: Kurs je Stueck (Wert durch Stueckzahl) im Vergleich zur gespeicherten Liste des Vorquartals, bei zu
    wenig gemeinsamen CUSIPs gegen 1 Dollar. Gibt 1000.0 zurueck, wenn die Werte in Tausend stehen."""
    alt = {p["cusip"]: p["wert"] / p["stueck"] for p in referenz if p["art"] == "aktie" and p["stueck"] > 0 and p["wert"] > 0}
    quoten = [p["wert"] / p["stueck"] / alt[p["cusip"]] for p in voll if p["art"] == "aktie" and p["stueck"] > 0 and p["cusip"] in alt]
    m = _median(quoten) if len(quoten) >= 3 else None
    if m is None:
        m = _median([p["wert"] / p["stueck"] for p in voll if p["art"] == "aktie" and p["stueck"] > 0])
        return 1000.0 if m is not None and m < 1.0 else 1.0
    return 1000.0 if m < 0.05 else 1.0


def tabelle(abruf, cik, acc, stichtag, kuerzel, referenz=None):
    basis = "https://www.sec.gov/Archives/edgar/data/%d/%s/" % (int(cik), acc.replace("-", ""))
    idx = abruf.holen(basis + "index.json")
    if idx is None:
        raise RuntimeError("Kein Verzeichnis: " + basis)
    namen = tabellen_dateien(idx.decode("utf-8", "replace"))
    if not namen:
        raise RuntimeError("Keine Bestandstabelle: " + basis)
    xml = abruf.holen(basis + namen[0])
    voll, f = auswerten(xml.decode("utf-8", "replace"), stichtag, kuerzel, referenz)
    if f != 1.0:
        print("  Hinweis: Werte der Meldung %s stehen in Tausend Dollar, mal 1000" % acc, file=sys.stderr)
    return voll


def auswerten(xml, stichtag, kuerzel, referenz=None):
    """Bestandstabelle einer Meldung wie Edgar13f.tabelle in der App: Positionen je CUSIP und Art, bei Tausend-Dollar-Werten
    mal 1000. Gibt (Positionen, Faktor) zurueck."""
    voll = positionen(xml, stichtag, kuerzel)
    f = skala(voll, referenz or []) if stichtag > "2022-09-30" else 1.0
    if f != 1.0:
        for p in voll:
            p["wert"] *= f
    return voll, f


def quartal(voll, stichtag, eingang, kappung):
    """Quartal wie Edgar13f.quartalGekappt: summe aus der ganzen Tabelle, gespeichert die groessten Positionen."""
    return {"stichtag": stichtag, "eingereicht": eingang, "summe": summe(voll), "positionen": voll[:kappung]}


def zuordnung(ziel, inv):
    """CUSIP -> Kuerzel: gesamt13f.json (niedrigste Rangfolge), diese Datei, Handliste (hoechste), wie form13f_gesamt.py."""
    karte = {}
    gesamt = os.path.join(os.path.dirname(ziel), "gesamt13f.json")
    if os.path.exists(gesamt):
        with open(gesamt, encoding="utf-8") as f:
            for c, kz in json.load(f).get("cusip", {}).items():
                if isinstance(kz, str):
                    karte[c.strip().upper()] = kz
    for i in inv["investoren"]:
        for q in i["quartale"]:
            for p in q["positionen"]:
                if p.get("kuerzel") and p.get("cusip"):
                    karte[p["cusip"].strip().upper()] = p["kuerzel"]
    hand = os.path.join(HIER, "zuordnung_hand.json")
    if os.path.exists(hand):
        with open(hand, encoding="utf-8") as f:
            for c, kz in json.load(f).items():
                if not c.startswith("_"):
                    karte[c.strip().upper()] = kz
    return karte


def vergleich(neu, alt):
    """Unterschiede zwischen frisch gebildeter und gespeicherter Liste (nur die ersten len(alt) Zeilen, wenn neu gekappt ist)."""
    fehler = []
    n = min(len(neu), len(alt))
    for i in range(n):
        if neu[i] != alt[i]:
            fehler.append((i, neu[i], alt[i]))
    if len(neu) != len(alt):
        fehler.append(("laenge", len(neu), len(alt)))
    return fehler


def sub_laden(abruf, cik):
    d = abruf.holen("https://data.sec.gov/submissions/CIK%010d.json" % int(cik))
    return json.loads(d.decode("utf-8"))


def main():
    args = sys.argv[1:]
    opt = {"--ziel": os.path.join(REPO, "app", "src", "main", "assets", "copytrading", "investoren.json"),
           "--ordner": os.path.join(os.environ.get("TRYFOLIO_CACHE", os.path.join(os.environ.get("TEMP", "."), "tryfolio-cache")), "investoren"),
           "--stand": dt.date.today().isoformat(), "--nur": "", "--pruefen": ""}
    while args:
        k = args.pop(0)
        if k not in opt or not args:
            raise SystemExit(__doc__)
        opt[k] = args.pop(0)
    with open(opt["--ziel"], encoding="utf-8") as f:
        inv = json.load(f)
    abruf = Abruf(opt["--ordner"])
    karte = zuordnung(opt["--ziel"], inv)
    kz = lambda c: karte.get(c)  # noqa: E731
    nur = {x for x in opt["--nur"].split(",") if x}
    pruefen = {x for x in opt["--pruefen"].split(",") if x}
    bericht = []
    neuester = max(i["quartale"][0]["stichtag"] for i in inv["investoren"])  # juengster Stichtag der Datei
    for i in inv["investoren"]:
        iid = i["id"]
        if nur and iid not in nur:
            continue
        if pruefen and iid not in pruefen:
            continue
        alt = i["quartale"]
        sub = sub_laden(abruf, i["cik"])
        hr, ber = meldungen(sub)
        if not hr:
            bericht.append((iid, "keine 13F-HR in der Liste", None))
            continue
        kappung = KAPPUNG_JE_ID.get(iid, KAPPUNG)
        if pruefen:
            m = next((m for m in hr if m["stichtag"] == alt[0]["stichtag"]), None)
            if m is None:
                bericht.append((iid, "Pruefung: keine Meldung zum Stichtag " + alt[0]["stichtag"], None))
                continue
            voll = tabelle(abruf, i["cik"], m["acc"], m["stichtag"], kz, (alt[1] if len(alt) > 1 else alt[0])["positionen"])
            neu = voll[:kappung]
            fehler = vergleich(neu, alt[0]["positionen"]) + ([("summe", summe(voll), alt[0]["summe"])] if summe(voll) != alt[0]["summe"] else [])
            fehler += [("eingereicht", m["eingang"], alt[0]["eingereicht"])] if m["eingang"] != alt[0]["eingereicht"] else []
            bericht.append((iid, "Pruefung %s: %d Zeilen, Unterschiede %d" % (m["stichtag"], len(voll), len(fehler)), fehler[:5]))
            continue
        neu_m = hr[0]
        if iid in GESCHUETZT:
            bericht.append((iid, "geschuetzt, neueste Meldung %s (gespeichert %s), unveraendert" % (neu_m["stichtag"], alt[0]["stichtag"]), None))
            continue
        if neu_m["stichtag"] < alt[0]["stichtag"]:
            bericht.append((iid, "neueste Meldung %s aelter als gespeichert %s, unveraendert" % (neu_m["stichtag"], alt[0]["stichtag"]), None))
            continue
        if neu_m["stichtag"] == alt[0]["stichtag"] and alt[0]["stichtag"] < neuester:
            bericht.append((iid, "keine Meldung zum Stichtag %s, bleibt bei %s (Meldung vom %s)" % (neuester, alt[0]["stichtag"], alt[0]["eingereicht"]), None))
            continue
        spaeter = [b for b in ber if b["stichtag"] == neu_m["stichtag"] and b["eingang"] > neu_m["eingang"]]
        bezug = alt[1]["positionen"] if neu_m["stichtag"] == alt[0]["stichtag"] and len(alt) > 1 else alt[0]["positionen"]
        voll = tabelle(abruf, i["cik"], neu_m["acc"], neu_m["stichtag"], kz, bezug)
        if not voll:
            bericht.append((iid, "Meldung %s vom %s ohne Bestandstabelle (nur Platzhalterzeile), bleibt bei %s" % (neu_m["acc"], neu_m["eingang"], alt[0]["stichtag"]), None))
            continue
        gekappt = len(voll) > kappung
        quartal_neu = quartal(voll, neu_m["stichtag"], neu_m["eingang"], kappung)
        notiz = "%s eingereicht %s, %d Positionen in der Tabelle, %d gespeichert, Meldung %s" % (neu_m["stichtag"], neu_m["eingang"], len(voll), len(quartal_neu["positionen"]), neu_m["acc"])
        if spaeter:
            notiz += ", WARNUNG: spaetere Berichtigung(en) 13F-HR/A " + ",".join(b["acc"] for b in spaeter)
        if neu_m["stichtag"] == alt[0]["stichtag"]:
            rest = alt[1:]
        else:
            vor = {"stichtag": alt[0]["stichtag"], "eingereicht": alt[0]["eingereicht"], "summe": alt[0]["summe"], "positionen": list(alt[0]["positionen"])}
            if gekappt:
                schluessel = {p["cusip"] + p["art"] for p in quartal_neu["positionen"]}
                gespeichert = {p["cusip"] + p["art"] for p in vor["positionen"]}
                fehlen = schluessel - gespeichert
                if fehlen and len(vor["positionen"]) >= kappung:
                    vm = next((m for m in hr if m["stichtag"] == alt[0]["stichtag"]), None)
                    if vm is None:
                        notiz += ", Vorquartal ohne Meldung in der Liste, nicht ergaenzt"
                    else:
                        vv = tabelle(abruf, i["cik"], vm["acc"], vm["stichtag"], kz, alt[1]["positionen"] if len(alt) > 1 else alt[0]["positionen"])
                        extra = [p for p in vv[kappung:] if p["cusip"] + p["art"] in schluessel]
                        vor["positionen"] = vv[:kappung] + extra
                        notiz += ", Vorquartal +%d Positionen aus Meldung %s" % (len(extra), vm["acc"])
            rest = [vor]
        i["quartale"] = [quartal_neu] + rest[:1]
        bericht.append((iid, "NEU " + notiz, None))
    if not pruefen:
        inv["stand"] = opt["--stand"]
        text = json.dumps(inv, ensure_ascii=False, separators=(",", ":"))
        with open(opt["--ziel"], "wb") as f:
            f.write(text.encode("utf-8"))
    for iid, t, f in bericht:
        print("%-14s %s" % (iid, t))
        for x in f or []:
            print("      ", str(x)[:300])
    print("Abrufe bei der SEC:", abruf.anfragen, file=sys.stderr)


if __name__ == "__main__":
    main()
