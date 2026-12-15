#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""Baut app/src/main/assets/verflechtung/kunden_lieferanten.json aus dem Datensatz SAMPOQ/supply-chain-10k.

  python -I tools/verflechtungen/sampoq_bauen.py [--csv DATEI ...] [--aus DATEI] [--stand JJJJ-MM-TT] [--max-bytes N] [--pruefen]

Quelle: Hugging Face SAMPOQ/supply-chain-10k (CC BY 4.0, "SAMPOQ, 10-K Supply-Chain Graph", Kanten aus den 10-K-Berichten
US-boersennotierter Firmen). Die Dateien sampoq-supply-chain-<Datum>.csv liegen nach dem Download unter
D:\\Tryfolio-Datensaetze\\hf\\supply-chain-10k. Ohne --csv gilt die Datei mit dem juengsten Datum im Namen.

Regeln:
- Je Firma (source_cik) zaehlt nur die juengste Einreichung (filing_date, bei gleichem Tag die hoehere Accession). Aeltere
  Einreichungen derselben Firma fallen weg, auch wenn mehrere Dateien eingelesen werden.
- Qualitaetsfilter entfernen vor dem Zusammenfassen offensichtliche Fehlklassifikationen:
  1. Selbstkanten (gleicher Ticker oder gleicher normalisierter Firmenname wie die meldende Firma).
  2. Eigene Tochter- und Konzerngesellschaften (Stammname der meldenden Firma vollstaendig in der Gegenseite oder
     eindeutige Konzernmuster wie eigene/verbundene Tochter).
  3. Behoerden, Aufsichtsstellen und Zertifizierer (z. B. CE, TUEV, UL, FDA, SEC, IRS, FCC, EPA, FAA, USDA, FTC, OSHA,
     FINRA, PCAOB, EMA, Notified Body, Certification/Accreditation; echte Staatskunden wie U.S. Government, DoD oder NHS
     bleiben als Kunden erhalten, fallen als Lieferanten aber weg).
  4. Generische Sammelbegriffe und anonyme Platzhalter (z. B. Customer A, Unnamed Supplier, Third-party ..., Various ...,
     Hospitals, Banks, Suppliers in China).
- Gleiche Gegenseite mit gleichem Typ wird zusammengefasst (erst nach Ticker, sonst nach dem Namen ohne Gross-/Kleinschreibung
  und Satzzeichen). Der Ticker bleibt, wenn eine der Zeilen ihn hat.
- Namen der Gegenseite werden nur von Leerraum und umschliessenden Anfuehrungszeichen befreit, sonst nicht veraendert.
- Typ: c = customer (die Firma verkauft an die Gegenseite), s = supplier (die Firma kauft von der Gegenseite), immer aus Sicht
  der meldenden Firma.
- Die Datei darf hoechstens --max-bytes gross werden (Standard 2000000), sonst bricht das Skript ab und schreibt nichts.

Format (kompakt, UTF-8, ohne Leerraum):
  {"schema":1,"stand":"JJJJ-MM-TT","erfasst":"JJJJ-MM-TT","quelle":"...","url":"...","lizenz":"CC BY 4.0",
   "zeilen":[[cik, ticker, name, filing_date, accession, [[typ, name_der_gegenseite, ticker_der_gegenseite], ...]], ...]}
  Der Ticker der Gegenseite fehlt (Eintrag mit zwei Feldern), wenn die Quelle ihn nicht aufloest.
"""
import argparse
import csv
import glob
import json
import os
import re
import sys

WURZEL = os.path.normpath(os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", ".."))
STANDARD_AUS = os.path.join(WURZEL, "app", "src", "main", "assets", "verflechtung", "kunden_lieferanten.json")
STANDARD_ORDNER = r"D:\Tryfolio-Datensaetze\hf\supply-chain-10k"
QUELLE = "SAMPOQ, 10-K Supply-Chain Graph (CC BY 4.0)"
URL = "https://huggingface.co/datasets/SAMPOQ/supply-chain-10k"
TYPEN = {"customer": "c", "supplier": "s"}
DATUM = re.compile(r"^\d{4}-\d{2}-\d{2}")
ACCESSION = re.compile(r"^\d{10}-\d{2}-\d{6}$")
STEUER = re.compile(r"[\x00-\x08\x0b-\x1f\x7f]")
LEER = re.compile(r"\s+")
NICHT_WORT = re.compile(r"[\W_]+", re.UNICODE)
ANFUEHRUNG_ZU = '"\u201c\u201d\u201e\u00ab\u00bb'
EINFACH_PAARE = {"'": "'", "\u2018": "\u2019", "\u201a": "\u2019", "\u2019": "\u2019"}
EINFACH_ALLE = "'\u2018\u2019\u201a"

# Qualitaetsfilter-Konstanten
SEC_STAAT = re.compile(r"/[A-Z]{2,3}/")
KLAMMER = re.compile(r"\([^)]*\)")
NICHT_ALNUM = re.compile(r"[^a-z0-9]+")

RECHTSFORMEN = {
    "inc", "incorporated", "corp", "corporation", "co", "company", "ltd", "limited",
    "llc", "lp", "llp", "plc", "nv", "sa", "ag", "gmbh", "se", "bv", "ab", "oy",
    "na", "de", "pa", "md", "tx", "ca", "ny", "fl", "oh", "il", "nj", "va", "ma",
    "wa", "ga", "nc", "sc", "mn", "mi", "wi", "az", "ut", "or", "ct", "new", "old",
}

KONZERN_ENDUNGEN = {
    "holding", "holdings", "group", "bancorp", "bancorporation", "financial",
    "capital", "enterprises", "international", "intl", "global", "industries",
    "partners", "management", "ventures", "parent", "trust", "technologies",
    "technology", "solutions", "services", "systems", "therapeutics",
    "pharmaceuticals", "pharma", "biosciences", "biopharma", "energy", "resources",
    "properties", "realty", "brands", "foods", "communications", "networks",
    "products", "materials", "manufacturing", "motors", "aviation", "airlines",
    "logistics", "retail", "stores", "markets", "bank", "banking", "insurance",
    "health", "healthcare", "medical", "life", "sciences", "labs", "laboratories",
    "automotive", "semiconductor", "semiconductors", "electronics", "electric",
    "power", "oil", "gas", "mining", "metals", "chemicals", "chemical",
    "software", "digital", "media", "entertainment", "gaming", "hospitality",
}

# Einzelwoerter, die zu allgemein sind, um allein als Konzernstamm zu gelten
ALLGEMEINE_STAMM_WOERTER = {
    "american", "united", "national", "first", "general", "global", "international",
    "universal", "central", "pacific", "atlantic", "western", "eastern", "northern",
    "southern", "university", "community", "public", "private", "commercial",
    "industrial", "standard", "premier", "prime", "select", "advanced", "integrated",
    "strategic", "liberty", "heritage", "pioneer", "summit", "horizon", "crest",
    "peak", "star", "silver", "gold", "golden", "green", "blue", "red", "white",
    "black", "royal", "crown", "eagle", "lion", "metro", "midwest", "state",
    "federal", "city", "north", "south", "east", "west", "new", "old", "us", "usa",
    "america", "china", "europe", "asia", "india", "japan", "korea", "canada",
    "texas", "california", "florida", "virginia", "carolina", "michigan", "ohio",
    "postal", "healthcare", "health", "medical", "energy", "power", "bank", "trust",
    "capital", "financial", "digital", "cloud", "data", "tech", "bio", "med",
    "alpha", "beta", "delta", "omega", "apex", "core", "next", "open", "true",
    "pure", "clean", "smart", "clear", "high", "top", "best", "pro", "one", "two",
    "three", "four", "five", "life", "care", "home", "auto", "food", "water",
    "solar", "wind", "oil", "gas", "retail", "media", "network", "system",
    "service", "solution", "resource", "partner", "venture", "equity", "asset",
    "credit", "insurance", "mortgage", "realty", "property", "hotel", "travel",
    "air", "aero", "space", "defense", "security", "cyber", "quantum", "micro",
    "nano", "omni", "trans", "inter", "multi", "super", "mega", "ultra",
}

KONZERN_MUSTER = re.compile(
    r"(?i)(?:^|\b)(?:own|our|company[- ]affiliated|wholly[- ]owned)\s+(?:subsidiar(?:y|ies)|affiliates?)\b"
    r"|^\s*(?:affiliates?|subsidiar(?:y|ies)|parent\s+company|related\s+part(?:y|ies))\s*$"
    r"|\((?:u\.?s\.?\s+)?subsidiary(?:\s+(?:stake|for\b[^)]*))?\)"
)

BEHOERDE_ZERTIFIZIERER = re.compile(
    r"(?i)(?:^|\b)("
    r"fda|food\s+and\s+drug\s+administration|"
    r"sec|securities\s+and\s+exchange\s+commission|"
    r"irs|internal\s+revenue\s+service|"
    r"fcc|federal\s+communications\s+commission|"
    r"epa|environmental\s+protection\s+agency|"
    r"faa|federal\s+aviation\s+administration|"
    r"usda|department\s+of\s+agriculture|"
    r"ftc|federal\s+trade\s+commission|"
    r"osha|finra|pcaob|"
    r"ema|european\s+medicines\s+agency|"
    r"t[uü]v|underwriters?\s+laboratories|notified\s+bod(?:y|ies)|"
    r"ce\s+mark(?:ing)?|ce\s+certif\w*|"
    r"certification\s+(?:authorit(?:y|ies)|bod(?:y|ies)|program|agenc(?:y|ies))|"
    r"accreditation\s+(?:commission|bod(?:y|ies)|authorit(?:y|ies))"
    r")\b"
    r"|^\s*(?:ce|ul|t[uü]v|fda|sec|irs|fcc|epa|faa|usda|ema|ftc|osha|finra|pcaob)\s*$"
)

# Staatliche Stellen wie U.S. Government oder NHS koennen echte Staatskunden sein, aber keine kommerziellen Lieferanten
STAAT_ALS_LIEFERANT = re.compile(
    r"(?i)(?:^|\b)(?:u\.?s\.?\s+government|united\s+states\s+government|federal\s+government|national\s+health\s+service|nhs)\b"
)

GENERISCH_MUSTER = re.compile(
    r"(?i)(?:^|\b)(?:"
    r"various|third[\s-]part(?:y|ies)|unspecified|undisclosed|unnamed|unidentified|redacted|"
    r"multiple\s+(?:customers?|suppliers?|vendors?|distributors?|manufacturers?|clients?)|"
    r"several\s+(?:customers?|suppliers?|vendors?|distributors?|manufacturers?|clients?)|"
    r"numerous\s+(?:customers?|suppliers?|vendors?|distributors?|manufacturers?|clients?)|"
    r"other\s+(?:customers?|suppliers?|vendors?|distributors?|manufacturers?|clients?)|"
    r"certain\s+(?:customers?|suppliers?|vendors?|distributors?|manufacturers?|clients?)|"
    r"subsidiar(?:y|ies)\s+of\s+(?:private|public)\s+company\b"
    r")\b"
    r"|^\s*(?:unnamed\s+|major\s+|largest\s+|one\s+|a\s+|an\s+|single\s+|top\s+)?(?:customers?|clients?|suppliers?|vendors?|distributors?|resellers?|manufacturers?|licensees?)(?:\s+[a-z0-9#]{1,3})?(?:\s*(?:\(|in\s+|of\s+|for\s+|from\s+)|$)"
    r"|^\s*(?:(?:various|multiple|several|numerous|other|certain|independent|local|regional|national|global|major|large|small|direct|indirect|online|commercial|industrial|institutional|federal,\s*state,?\s*and\s*local(?:\s+u\.?s\.?)?)\s+)*"
    r"(?:customers?|clients?|suppliers?|vendors?|distributors?|resellers?|retailers?|wholesalers?|dealers?|brokers?|agents?|"
    r"manufacturers?|subcontractors?|contractors?|hospitals?|physicians?|doctors?|patients?|consumers?|end[\s-]users?|"
    r"governments?|government\s+(?:entities|clients|agencies|customers)|municipalities|universities|schools?|banks?|"
    r"insurers?|airlines?|utilities|pharmacies|clinics?|merchants?|franchisees?|licensees?|members?|individuals?|"
    r"enterprises?|oems?|smbs?|industrial\s+companies|telecommunications\s+companies|local\s+sheriffs)"
    r"(?:\s+in\s+[a-z0-9\s,.-]+)?\s*$"
)

FILTER_GRUENDE = ("selbstkante", "konzern", "behoerde_zertifizierer", "generisch")


def reinige(s):
    """Nur Leerraum und umschliessende Anfuehrungszeichen entfernen, sonst nichts veraendern."""
    s = STEUER.sub("", s or "").replace("\u00a0", " ")
    s = LEER.sub(" ", s).strip()
    while len(s) > 1 and s[0] in ANFUEHRUNG_ZU and s[-1] in ANFUEHRUNG_ZU:
        s = s[1:-1].strip()
    # Einfache Anfuehrungszeichen nur als Paar um den ganzen Namen ("Ada's" bleibt)
    if len(s) > 2 and s[0] in EINFACH_PAARE and s[-1] == EINFACH_PAARE[s[0]] and not any(c in EINFACH_ALLE for c in s[1:-1]):
        s = s[1:-1].strip()
    return s


def schluessel_name(s):
    return NICHT_WORT.sub("", s.casefold())


def woerter(s):
    """Zerlegt einen Firmennamen ohne SEC-Staatszusatz und Klammern in normalisierte Woerter."""
    s = SEC_STAAT.sub(" ", s or "")
    s = KLAMMER.sub(" ", s)
    s = NICHT_ALNUM.sub(" ", s.casefold()).strip()
    return [w for w in s.split() if w]


def ohne_rechtsform(w):
    res = list(w)
    while res and res[-1] in RECHTSFORMEN:
        res.pop()
    if res and res[0] == "the":
        res = res[1:]
    return res


def stamm(w):
    res = ohne_rechtsform(w)
    while len(res) > 1 and res[-1] in KONZERN_ENDUNGEN:
        res.pop()
    return res


def filter_grund(melder_name, melder_ticker, typ, gegen_name, gegen_ticker):
    """Gibt den Filtergrund zurueck, wenn die Kante verworfen werden soll, sonst None."""
    # 1. Selbstkanten: gleicher Ticker oder gleicher normalisierter Firmenname
    if melder_ticker and gegen_ticker and melder_ticker == gegen_ticker:
        return "selbstkante"
    mw = ohne_rechtsform(woerter(melder_name))
    gw = ohne_rechtsform(woerter(gegen_name))
    if (mw and gw and mw == gw) or (melder_name and schluessel_name(melder_name) == schluessel_name(gegen_name)):
        return "selbstkante"
    # 2. Eigene Tochter- oder Konzerngesellschaften
    if KONZERN_MUSTER.search(gegen_name):
        return "konzern"
    m_stamm = stamm(woerter(melder_name))
    g_alle = woerter(gegen_name)
    if m_stamm and g_alle:
        if len(m_stamm) >= 2 or (len(m_stamm[0]) >= 4 and m_stamm[0] not in ALLGEMEINE_STAMM_WOERTER):
            n = len(m_stamm)
            if any(g_alle[i:i + n] == m_stamm for i in range(len(g_alle) - n + 1)):
                return "konzern"
    # 3. Behoerden, Aufsichtsstellen und Zertifizierer
    if BEHOERDE_ZERTIFIZIERER.search(gegen_name):
        return "behoerde_zertifizierer"
    if typ == "s" and STAAT_ALS_LIEFERANT.search(gegen_name):
        return "behoerde_zertifizierer"
    # 4. Generische Sammelbegriffe und anonyme Platzhalter
    if GENERISCH_MUSTER.search(gegen_name):
        return "generisch"
    return None


def datei_datum(pfad):
    m = re.search(r"(\d{4}-\d{2}-\d{2})", os.path.basename(pfad))
    return m.group(1) if m else ""


def juengste_datei(ordner):
    dateien = sorted(glob.glob(os.path.join(ordner, "sampoq-supply-chain-*.csv")), key=lambda p: datei_datum(p))
    if not dateien:
        raise SystemExit("Keine sampoq-supply-chain-*.csv in %s" % ordner)
    return dateien[-1]


def lesen(pfade):
    """Liest die CSV-Dateien, behaelt je CIK nur die juengste Einreichung. Gibt (berichte, zaehler) zurueck."""
    z = dict(zeilen=0, ohne_typ=0, ohne_name=0, ohne_cik=0, ohne_datum=0, ohne_accession=0)
    # cik -> (datum, accession, ticker, name, [(typ, name, ticker)])
    je = {}
    erfasst = ""
    for pfad in pfade:
        with open(pfad, encoding="utf-8", newline="") as f:
            for r in csv.DictReader(f):
                z["zeilen"] += 1
                typ = TYPEN.get((r.get("relation_type") or "").strip())
                if typ is None:
                    z["ohne_typ"] += 1
                    continue
                cik = (r.get("source_cik") or "").strip().lstrip("0")
                if not cik.isdigit():
                    z["ohne_cik"] += 1
                    continue
                datum = (r.get("filing_date") or "").strip()
                if not DATUM.match(datum):
                    z["ohne_datum"] += 1
                    continue
                datum = datum[:10]
                acc = (r.get("filing_accession") or "").strip()
                if not ACCESSION.match(acc):
                    z["ohne_accession"] += 1
                    continue
                name = reinige(r.get("related_name"))
                if not name:
                    z["ohne_name"] += 1
                    continue
                ticker = (r.get("related_ticker") or "").strip().upper()
                erfasst = max(erfasst, (r.get("collected_at") or "")[:10])
                schluessel = (datum, acc)
                alt = je.get(cik)
                if alt is None or schluessel > (alt[0], alt[1]):
                    je[cik] = (datum, acc, (r.get("source_ticker") or "").strip().upper(), reinige(r.get("source_name")), [])
                elif schluessel < (alt[0], alt[1]):
                    continue
                je[cik][4].append((typ, name, ticker))
    return je, z, erfasst


def zusammenfassen(rows):
    """Gleiche Gegenseite mit gleichem Typ einmal; Reihenfolge der ersten Nennung bleibt."""
    ausgabe = []
    nach_ticker = {}
    nach_name = {}
    for typ, name, ticker in rows:
        vorhanden = None
        if ticker:
            vorhanden = nach_ticker.get((typ, ticker))
        if vorhanden is None:
            vorhanden = nach_name.get((typ, schluessel_name(name)))
        if vorhanden is not None:
            e = ausgabe[vorhanden]
            if ticker and not e[2]:
                e[2] = ticker
                nach_ticker[(typ, ticker)] = vorhanden
            continue
        ausgabe.append([typ, name, ticker])
        i = len(ausgabe) - 1
        nach_name[(typ, schluessel_name(name))] = i
        if ticker:
            nach_ticker[(typ, ticker)] = i
    return [[t, n, k] if k else [t, n] for t, n, k in ausgabe]


def bauen(pfade, stand):
    je, z, erfasst = lesen(pfade)
    fstat = {"vor_filter": 0, "nach_filter": 0, "entfernt": {g: 0 for g in FILTER_GRUENDE}}
    zeilen = []
    for cik in sorted(je, key=int):
        datum, acc, ticker, name, rows = je[cik]
        gefiltert = []
        for typ, g_name, g_ticker in rows:
            fstat["vor_filter"] += 1
            grund = filter_grund(name, ticker, typ, g_name, g_ticker)
            if grund is not None:
                fstat["entfernt"][grund] += 1
                continue
            fstat["nach_filter"] += 1
            gefiltert.append((typ, g_name, g_ticker))
        rel = zusammenfassen(gefiltert)
        if rel:
            zeilen.append([cik, ticker, name, datum, acc, rel])
    obj = {"schema": 1, "stand": stand, "erfasst": erfasst, "quelle": QUELLE, "url": URL, "lizenz": "CC BY 4.0", "zeilen": zeilen}
    daten = json.dumps(obj, ensure_ascii=False, separators=(",", ":")).encode("utf-8")
    return daten, zeilen, z, fstat


def bericht(zeilen, z, fstat, daten):
    kanten = sum(len(r[5]) for r in zeilen)
    mit = sum(1 for r in zeilen for e in r[5] if len(e) > 2)
    kunden = sum(1 for r in zeilen for e in r[5] if e[0] == "c")
    entfernt_gesamt = sum(fstat["entfernt"].values())
    jahre = {}
    for r in zeilen:
        jahre[r[3][:4]] = jahre.get(r[3][:4], 0) + 1
    print("Eingelesene Zeilen: %d (ohne Typ %d, ohne CIK %d, ohne Datum %d, ohne Accession %d, ohne Namen %d)" % (
        z["zeilen"], z["ohne_typ"], z["ohne_cik"], z["ohne_datum"], z["ohne_accession"], z["ohne_name"]))
    print("Qualitaetsfilter: vor Filter %d, entfernt %d (%.2f Prozent), nach Filter %d" % (
        fstat["vor_filter"], entfernt_gesamt, 100.0 * entfernt_gesamt / max(fstat["vor_filter"], 1), fstat["nach_filter"]))
    print("Filtergruende: %s" % ", ".join("%s: %d" % (g, fstat["entfernt"][g]) for g in FILTER_GRUENDE))
    print("Firmen (je eine Einreichung): %d" % len(zeilen))
    print("Beziehungen nach dem Zusammenfassen: %d (Kunden %d, Lieferanten %d)" % (kanten, kunden, kanten - kunden))
    print("Mit aufgeloestem Ticker der Gegenseite: %d (%.1f Prozent)" % (mit, 100.0 * mit / max(kanten, 1)))
    print("Einreichungen nach Jahr: %s" % ", ".join("%s: %d" % (j, n) for j, n in sorted(jahre.items())))
    print("Groesse: %d Bytes" % len(daten))


def main():
    p = argparse.ArgumentParser(description=__doc__.split("\n")[0])
    p.add_argument("--csv", action="append", help="Eingabedatei (mehrfach moeglich), sonst die juengste im Standardordner")
    p.add_argument("--aus", default=STANDARD_AUS)
    p.add_argument("--stand", default="")
    p.add_argument("--max-bytes", type=int, default=2_000_000)
    p.add_argument("--pruefen", action="store_true", help="nur rechnen und berichten, nichts schreiben")
    a = p.parse_args()
    pfade = a.csv or [juengste_datei(STANDARD_ORDNER)]
    for pf in pfade:
        if not os.path.isfile(pf):
            raise SystemExit("Datei fehlt: %s" % pf)
    stand = a.stand or max(datei_datum(pf) for pf in pfade)
    if not re.match(r"^\d{4}-\d{2}-\d{2}$", stand):
        raise SystemExit("Stand JJJJ-MM-TT fehlt (Dateiname ohne Datum), --stand angeben")
    daten, zeilen, z, fstat = bauen(pfade, stand)
    bericht(zeilen, z, fstat, daten)
    if not zeilen:
        raise SystemExit("Keine Beziehung gelesen, nichts geschrieben")
    if len(daten) > a.max_bytes:
        raise SystemExit("Datei zu gross (%d > %d Bytes), nichts geschrieben" % (len(daten), a.max_bytes))
    if a.pruefen:
        return 0
    os.makedirs(os.path.dirname(os.path.abspath(a.aus)), exist_ok=True)
    tmp = a.aus + ".neu"
    with open(tmp, "wb") as f:
        f.write(daten)
    os.replace(tmp, a.aus)
    print("Geschrieben: %s" % a.aus)
    return 0


if __name__ == "__main__":
    sys.exit(main())
