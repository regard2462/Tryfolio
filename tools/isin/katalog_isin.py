#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""Builds app/src/main/assets/katalog-isin.csv: mapping of the catalog's ticker symbols to ISIN from Wikidata.

  python -I tools/isin/katalog_isin.py [--katalog DATEI] [--aus DATEI] [--cache ORDNER] [--stand JJJJ-MM-TT]
                                       [--pause SEK] [--stapel N] [--ohne-namen] [--bericht DATEI]

Source: Wikidata, property P946 (ISIN) of the entries whose property P249 (stock ticker, qualifier P414 exchange)
carries the catalog ticker. Wikidata data is under CC0 (https://www.wikidata.org/wiki/Wikidata:Licensing).
Fetch: SPARQL endpoint query.wikidata.org with an ordinary Chrome user agent, never with contact details, at least --pause
seconds (default 5) between two fetches. On 429 (or 403) the response is not circumvented: the state stays in the
cache folder, the script waits the stated waiting time (at least 90 s), retries the same batch at most twice
and then aborts with exit code 2. A new run continues at that point (finished batches are in the cache).
--aus reads an earlier raw file (cache/roh.json) and fetches nothing.

Selection per catalog entry (nothing is guessed):
  1. Candidates are P946 statements without rank "deprecated" and without end time (P582); valid check digit according to ISO 6166.
  2. The country of the ISIN (the first two characters) must match the domicile country of the catalog (field c). Tax haven and
     holding prefixes (KY, BM, VG, JE, GG, IM, ...) only count if exchange or name additionally match.
  3. A match needs a fitting exchange (qualifier P414 names the exchange of the catalog suffix) or a fitting
     name. Several different ISINs with the same score are considered ambiguous and are dropped (listed in the report).
  4. Second pass for the rest: name exactly equal to the Wikidata label, entry with a stock listing (P414 or P249),
     unique ISIN, country matches.

Format (UTF-8, one line per value, comment lines with #):
  KUERZEL,ISIN
"""
import argparse
import datetime
import json
import os
import re
import sys
import tempfile
import time
import unicodedata
import urllib.error
import urllib.parse
import urllib.request

ENDPUNKT = "https://query.wikidata.org/sparql"
# Ordinary Chrome user agent (Browserkennung.kt of the app), no contact details
KENNUNG = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/158.0.0.0 Safari/537.36"

# Keywords of the exchange names per catalog suffix (lowercase, in the English Wikidata labels)
BOERSEN = {
    "": ["nasdaq", "new york stock exchange", "nyse", "cboe", "bats", "otc", "american stock exchange", "amex", "iex"],
    "T": ["tokyo", "jpx", "japan exchange"],
    "DE": ["xetra", "frankfurt", "deutsche b", "stuttgart", "tradegate"],
    "L": ["london"],
    "PA": ["paris", "euronext"],
    "MI": ["milan", "borsa italiana", "euronext"],
    "MC": ["madrid", "bolsa", "bme"],
    "ST": ["stockholm"],
    "CO": ["copenhagen"],
    "OL": ["oslo"],
    "HE": ["helsinki"],
    "AS": ["amsterdam", "euronext"],
    "SW": ["six", "swiss"],
    "VI": ["vienna", "wiener"],
    "HK": ["hong kong"],
    "KS": ["korea"],
    "BR": ["brussels", "euronext"],
    "AX": ["australian", "asx"],
    "TW": ["taiwan"],
    "SS": ["shanghai"],
    "NS": ["national stock exchange of india", "nse"],
}
OASEN = {"KY", "BM", "VG", "JE", "GG", "IM", "GI", "CW", "AN", "MH", "LR", "PA", "BS", "BB", "MU", "CY", "LU", "IE", "NL", "GB", "CH"}


def pruefziffer_ok(isin):
    """ISIN according to ISO 6166: 12 characters, letters as two digits, Luhn over all digits."""
    if not re.fullmatch(r"[A-Z]{2}[A-Z0-9]{9}[0-9]", isin or ""):
        return False
    ziffern = "".join(str(int(c, 36)) for c in isin)
    summe = 0
    for i, c in enumerate(reversed(ziffern)):
        d = int(c)
        if i % 2 == 1:
            d *= 2
            if d > 9:
                d -= 9
        summe += d
    return summe % 10 == 0


def norm(s):
    s = unicodedata.normalize("NFKD", s or "").encode("ascii", "ignore").decode().lower()
    s = re.sub(r"\([^)]*\)", " ", s)
    s = re.sub(r"[^a-z0-9 ]+", " ", s)
    return [t for t in s.split() if t not in RECHTSFORM]


RECHTSFORM = {"ag", "se", "sa", "nv", "plc", "inc", "corp", "corporation", "co", "ltd", "limited", "holding", "holdings",
              "group", "the", "und", "and", "company", "spa", "ab", "asa", "oyj", "as", "a", "s", "kk", "ord", "class",
              "kgaa", "ltd.", "llc", "lp", "de", "of"}


def name_passt(katalogname, label):
    a, b = norm(katalogname), norm(label)
    if not a or not b:
        return False
    if a[0] in b or b[0] in a:
        return True
    return a[0][:5] == b[0][:5] and len(a[0]) >= 4


def varianten(symbol):
    """Possible spellings of the catalog ticker in Wikidata (P249), the exact one first."""
    if "." in symbol and not symbol.endswith("-"):
        basis, _, suf = symbol.rpartition(".")
        if suf.upper() in BOERSEN and suf.isalpha():
            suffix = suf.upper()
        else:
            basis, suffix = symbol, ""
    else:
        basis, suffix = symbol, ""
    v = [basis]
    for x in (basis.replace("-", "."), basis.replace("-", ""), basis.replace(".", ""), basis.replace(".", "-")):
        if x not in v:
            v.append(x)
    if suffix == "HK":
        z = basis.lstrip("0")
        for x in (z, z.zfill(4), z.zfill(5)):
            if x and x not in v:
                v.append(x)
    return suffix, v


def abrufen(abfrage, pause, cache_ordner):
    daten = urllib.parse.urlencode({"query": abfrage, "format": "json"}).encode()
    for versuch in range(3):
        anfrage = urllib.request.Request(ENDPUNKT, data=daten, headers={
            "User-Agent": KENNUNG, "Accept": "application/sparql-results+json", "Content-Type": "application/x-www-form-urlencoded"})
        try:
            with urllib.request.urlopen(anfrage, timeout=120) as r:
                return json.loads(r.read().decode("utf-8"))["results"]["bindings"]
        except urllib.error.HTTPError as e:
            if e.code in (429, 403, 503):
                warte = 0
                try:
                    warte = int(e.headers.get("Retry-After", "0"))
                except ValueError:
                    pass
                warte = max(warte, 90)
                print("HTTP %d, Wartezeit %d s (Versuch %d von 3), nichts wird umgangen" % (e.code, warte, versuch + 1), flush=True)
                if versuch == 2:
                    print("Abbruch, neuer Lauf macht im Cache %s weiter." % cache_ordner, flush=True)
                    sys.exit(2)
                time.sleep(warte)
                continue
            if e.code in (500, 502, 504):
                print("HTTP %d, Wartezeit 60 s (Versuch %d von 3)" % (e.code, versuch + 1), flush=True)
                if versuch == 2:
                    sys.exit(2)
                time.sleep(60)
                continue
            raise
        except (urllib.error.URLError, TimeoutError, ValueError) as e:
            print("Fehler %s, Wartezeit 60 s" % e, flush=True)
            if versuch == 2:
                sys.exit(2)
            time.sleep(60)
    sys.exit(2)


def werte(bindings):
    return [{k: v.get("value", "") for k, v in b.items()} for b in bindings]


def stapel_abfrage(ticker):
    liste = " ".join('"%s"' % t.replace("\\", "\\\\").replace('"', '\\"') for t in ticker)
    # In Wikidata the ticker is mostly a qualifier P249 on the exchange statement P414, more rarely its own statement P249
    return """SELECT ?t ?isin ?item ?itemLabel ?exL ?rk ?end WHERE {
  VALUES ?t { %s }
  { ?item p:P414 ?st . ?st pq:P249 ?t . ?st ps:P414 ?ex . }
  UNION
  { ?item p:P249 ?st2 . ?st2 ps:P249 ?t . OPTIONAL { ?st2 pq:P414 ?ex . } }
  ?item p:P946 ?ist . ?ist ps:P946 ?isin . ?ist wikibase:rank ?rk .
  FILTER(?rk != wikibase:DeprecatedRank)
  OPTIONAL { ?ist pq:P582 ?end . }
  SERVICE wikibase:label { bd:serviceParam wikibase:language "en,de,fr,ja". ?item rdfs:label ?itemLabel. ?ex rdfs:label ?exL. }
}""" % liste


def namen_abfrage(labels):
    liste = " ".join('"%s"@en' % l.replace("\\", "\\\\").replace('"', '\\"') for l in labels)
    return """SELECT ?lbl ?isin ?item ?rk ?end WHERE {
  VALUES ?lbl { %s }
  ?item rdfs:label ?lbl .
  ?item p:P946 ?ist . ?ist ps:P946 ?isin . ?ist wikibase:rank ?rk .
  FILTER(?rk != wikibase:DeprecatedRank)
  OPTIONAL { ?ist pq:P582 ?end . }
  FILTER(EXISTS { ?item wdt:P414 ?b } || EXISTS { ?item wdt:P249 ?c })
}""" % liste


def land_ok(isin, land, haven_zulassen):
    if not land:
        return True
    p = isin[:2]
    if p == land:
        return True
    return haven_zulassen and p in OASEN


def waehle(symbol, name, land, suffix, zeilen):
    """Best ISIN from the Wikidata rows of a catalog entry; (isin, reason) or (None, reason)."""
    kandidaten = {}
    stichworte = BOERSEN.get(suffix, [])
    for z in zeilen:
        isin = z["isin"].strip().upper()
        if not pruefziffer_ok(isin) or z.get("end"):
            continue
        boerse = bool(z.get("exL")) and any(k in z["exL"].lower() for k in stichworte)
        nm = name_passt(name, z.get("itemLabel", ""))
        k = kandidaten.setdefault(isin, {"boerse": False, "name": False, "bevorzugt": False, "items": set()})
        k["boerse"] |= boerse
        k["name"] |= nm
        k["bevorzugt"] |= z.get("rk", "").endswith("PreferredRank")
        k["items"].add(z.get("item", ""))
    if not kandidaten:
        return None, "kein Treffer"
    gut = {}
    for isin, k in kandidaten.items():
        if not land_ok(isin, land, haven_zulassen=(k["boerse"] or k["name"])):
            continue
        if not (k["boerse"] or k["name"]):
            continue
        # Score: exchange 4, name 2, preferred rank 1
        gut[isin] = (4 if k["boerse"] else 0) + (2 if k["name"] else 0) + (1 if k["bevorzugt"] else 0)
    if not gut:
        return None, "Land oder Name passt nicht (%s)" % ",".join(sorted(kandidaten))
    beste = max(gut.values())
    spitze = [i for i, w in gut.items() if w == beste]
    if len(spitze) > 1:
        return None, "mehrdeutig (%s)" % ",".join(sorted(spitze))
    return spitze[0], "ok"


def mehrdeutig_liste(grund):
    m = re.match(r"mehrdeutig \((.*)\)$", grund or "")
    return m.group(1).split(",") if m else []


def gleif_aktiv(isin, roh, pause_fn, cache_ordner):
    """True if GLEIF (CC0) knows an LEI entry for the ISIN: only live ISINs are assigned there."""
    if isin in roh["gleif"]:
        return roh["gleif"][isin]
    pause_fn()
    adresse = "https://api.gleif.org/api/v1/lei-records?filter%5Bisin%5D=" + isin
    anfrage = urllib.request.Request(adresse, headers={"User-Agent": KENNUNG, "Accept": "application/json"})
    try:
        with urllib.request.urlopen(anfrage, timeout=60) as r:
            n = json.loads(r.read().decode("utf-8"))["meta"]["pagination"]["total"]
    except urllib.error.HTTPError as e:
        print("GLEIF HTTP %d, Abbruch ohne Umgehung, neuer Lauf macht weiter" % e.code, flush=True)
        sys.exit(2)
    roh["gleif"][isin] = n > 0
    return n > 0


def main():
    wurzel = os.path.normpath(os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", ".."))
    ap = argparse.ArgumentParser()
    ap.add_argument("--katalog", default=os.path.join(wurzel, "app", "src", "main", "assets", "katalog.json"))
    ap.add_argument("--ausgabe", default=os.path.join(wurzel, "app", "src", "main", "assets", "katalog-isin.csv"))
    ap.add_argument("--cache", default=os.path.join(tempfile.gettempdir(), "tryfolio-isin-cache"))
    ap.add_argument("--aus", help="frueherer Rohbestand (roh.json), kein Abruf")
    ap.add_argument("--stand", default=datetime.date.today().isoformat())
    ap.add_argument("--pause", type=float, default=5.0)
    ap.add_argument("--stapel", type=int, default=40)
    ap.add_argument("--ohne-namen", action="store_true", help="zweiten Durchgang (Namenssuche) auslassen")
    ap.add_argument("--bericht", default=None)
    a = ap.parse_args()

    kat = json.load(open(a.katalog, encoding="utf-8"))
    werteliste = [(s["s"], s["n"], s.get("c", "")) for s in kat.get("aktien", [])]
    werteliste += [(s["s"], s["name"], s.get("c", "")) for s in kat.get("ipos", {}).get("abgeschlossen", [])]
    seen = set()
    werteliste = [w for w in werteliste if not (w[0] in seen or seen.add(w[0]))]

    os.makedirs(a.cache, exist_ok=True)
    roh_pfad = a.aus or os.path.join(a.cache, "roh.json")
    roh = json.load(open(roh_pfad, encoding="utf-8")) if os.path.exists(roh_pfad) else {"ticker": {}, "namen": {}}
    roh.setdefault("gleif", {})

    plan = {}
    for sym, n, c in werteliste:
        suffix, v = varianten(sym)
        plan[sym] = (suffix, v)
    alle = sorted({t for _, v in plan.values() for t in v})

    letzter = [0.0]

    def pausieren():
        d = a.pause - (time.time() - letzter[0])
        if d > 0:
            time.sleep(d)
        letzter[0] = time.time()

    if not a.aus:
        offen = [t for t in alle if t not in roh["ticker"]]
        print("Kuerzel gesamt %d, noch offen %d" % (len(alle), len(offen)), flush=True)
        for i in range(0, len(offen), a.stapel):
            teil = offen[i:i + a.stapel]
            pausieren()
            zeilen = werte(abrufen(stapel_abfrage(teil), a.pause, a.cache))
            for t in teil:
                roh["ticker"][t] = []
            for z in zeilen:
                roh["ticker"].setdefault(z["t"], []).append(z)
            json.dump(roh, open(roh_pfad, "w", encoding="utf-8"), ensure_ascii=False)
            print("Stapel %d/%d fertig, %d Zeilen" % (i // a.stapel + 1, -(-len(offen) // a.stapel), len(zeilen)), flush=True)

    ergebnis, grund = {}, {}
    for sym, n, c in werteliste:
        suffix, v = plan[sym]
        zeilen = [z for t in v for z in roh["ticker"].get(t, [])]
        isin, g = waehle(sym, n, c, suffix, zeilen)
        if isin:
            ergebnis[sym] = isin
        grund[sym] = g

    # Ambiguous ISINs of the same country (old and new ISIN after stock split or conversion): GLEIF knows only live ISINs
    for sym, n, c in werteliste:
        if sym in ergebnis:
            continue
        kand = mehrdeutig_liste(grund[sym])
        if len(kand) > 1 and not a.aus:
            lebend = [i for i in kand if gleif_aktiv(i, roh, pausieren, a.cache)]
            json.dump(roh, open(roh_pfad, "w", encoding="utf-8"), ensure_ascii=False)
            if len(lebend) == 1:
                ergebnis[sym] = lebend[0]
                grund[sym] = "GLEIF"
        elif len(kand) > 1:
            lebend = [i for i in kand if roh["gleif"].get(i)]
            if len(lebend) == 1:
                ergebnis[sym] = lebend[0]
                grund[sym] = "GLEIF"

    # Second pass: name equals label
    if not a.ohne_namen:
        rest = [(s, n, c) for s, n, c in werteliste if s not in ergebnis]
        labels = sorted({l for _, n, _ in rest for l in {n, re.sub(r"\s*\([^)]*\)", "", n).strip()} if l})
        if not a.aus:
            offen = [l for l in labels if l not in roh["namen"]]
            for i in range(0, len(offen), a.stapel):
                teil = offen[i:i + a.stapel]
                pausieren()
                zeilen = werte(abrufen(namen_abfrage(teil), a.pause, a.cache))
                for l in teil:
                    roh["namen"][l] = []
                for z in zeilen:
                    roh["namen"].setdefault(z["lbl"], []).append(z)
                json.dump(roh, open(roh_pfad, "w", encoding="utf-8"), ensure_ascii=False)
                print("Namensstapel %d/%d fertig" % (i // a.stapel + 1, -(-len(offen) // a.stapel)), flush=True)
        for s, n, c in rest:
            kand = {}
            for l in {n, re.sub(r"\s*\([^)]*\)", "", n).strip()}:
                for z in roh["namen"].get(l, []):
                    isin = z["isin"].strip().upper()
                    if pruefziffer_ok(isin) and not z.get("end") and c and isin[:2] == c:
                        kand.setdefault(isin, 0)
            if len(kand) == 1:
                ergebnis[s] = next(iter(kand))
                grund[s] = "Name"

    zeilen_aus = ["# Katalogkuerzel,ISIN. Quelle: Wikidata (P946 ISIN, P249 Boersenticker, P414 Boerse), CC0. Stand %s." % a.stand,
                  "# Erzeugt mit tools/isin/katalog_isin.py"]
    zeilen_aus += ["%s,%s" % (s, i) for s, i in sorted(ergebnis.items())]
    with open(a.ausgabe, "w", encoding="utf-8", newline="\n") as f:
        f.write("\n".join(zeilen_aus) + "\n")
    bericht = {"werte": len(werteliste), "mit_isin": len(ergebnis),
               "ohne": {s: grund[s] for s, _, _ in werteliste if s not in ergebnis}}
    json.dump(bericht, open(a.bericht or os.path.join(a.cache, "bericht.json"), "w", encoding="utf-8"), ensure_ascii=False, indent=1)
    print("Katalogwerte %d, mit ISIN %d (%.1f %%)" % (len(werteliste), len(ergebnis), 100.0 * len(ergebnis) / max(1, len(werteliste))))


if __name__ == "__main__":
    main()
