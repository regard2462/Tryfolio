#!/usr/bin/env python3
# Baut drei gebuendelte Dateien (app/src/main/assets/globus/ und daten/globus/, byte-gleich):
#
#   institutionen.json  Infokarten globaler Institutionen (UN, WHO, IWF, ...). Texte, Sitz, Gruendung, Leitung und Termine stehen in
#                       institutionen-seed.json (von Hand nach den Webseiten der Institutionen). Mitglieder: UN, IWF, Weltbank (IBRD),
#                       WTO, WHO, BIZ aus dem CIA World Factbook (gemeinfrei, "International organization participation", nur
#                       Vollmitglieder), die uebrigen Mitgliederlisten stehen in der Seed-Datei (offizielle Seiten, Stand dort).
#   boersen.json        je Land: Marktklasse (MSCI, von Hand), Boersensystem (boersen-seed.json), Skalen zu Rechtsstaat, Korruption,
#                       liberaler Demokratie und Meinungsfreiheit (V-Dem v16, CC BY-SA 4.0, ueber Our World in Data), Unabhaengigkeit der
#                       Zentralbank (CBIE nach Romelli 2022, Harvard Dataverse, CC0).
#   parteien.json       je Land: Regierungsparteien (von Hand, regierung.json, mit Stand) und Parteipositionen: Chapel Hill Expert Survey
#                       (Europa 2024, Lateinamerika 2020), ParlGov (CC0, Expertenumfragen, zeitlich fest) nur fuer Laender ohne CHES,
#                       Global Party Survey 2019 (Norris, CC0, rund 160 Laender) fuer alle Parteien, die diese Quellen nicht abdecken.
#                       Einparteiensysteme (Spalte "Parteiensystem" der Wikipedia-Liste, "One-party") tragen das Feld s = "ein".
#
#   python tools/politik/institutionen.py --roh ORDNER_FACTBOOK --cache ORDNER_DOWNLOADS   bauen
#   python tools/politik/institutionen.py --nur luecken --cache ORDNER_DOWNLOADS            nur leere Felder von boersen.json fuellen
#                                                                                           (boersenluecken.py, boersen-luecken-seed.json)
#   python tools/politik/institutionen.py --selbsttest                                      Auswertung an Beispielen pruefen
#
# Abruf nur, wenn eine Datei im Zwischenspeicher fehlt. Bei 403 oder 429 bricht das Werkzeug ab, ohne zu
# wiederholen. User-Agent wie bei bauen.py, nie E-Mail oder Namen.

import argparse
import csv
import datetime
import io
import json
import os
import re
import sys
import time
import unicodedata
import urllib.error
import urllib.request

HIER = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HIER)
import bauen  # noqa: E402  (Factbook-Lader und Hilfen)
import korrekturen  # noqa: E402  (Handkorrekturen Globus Teil A)
import boersenliste  # noqa: E402  (Boersenlisten, Weltbank, Zeitzone)
import boersenluecken  # noqa: E402  (Luecken: Chinn-Ito, ISO 10383, IANA, EU-Regeln, Handelszeiten mit Beleg)

UA = os.environ.get(
    "POLITIK_UA",
    "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/130.0 Safari/537.36",
)

QUELLEN = {
    "vdem": {
        "rl": "https://ourworldindata.org/grapher/rule-of-law-index.csv?v=1&csvType=full",
        "ko": "https://ourworldindata.org/grapher/political-corruption-index.csv?v=1&csvType=full",
        "ld": "https://ourworldindata.org/grapher/liberal-democracy-index.csv?v=1&csvType=full",
        "fe": "https://ourworldindata.org/grapher/freedom-of-expression-index.csv?v=1&csvType=full",
    },
    "cbie": "https://dataverse.harvard.edu/api/access/datafile/6062520",
    "ches24": "https://github.com/chesdata/chesdata.github.io/releases/download/ches-europe/CHES_2024_final_v2.csv",
    "chesla": "https://github.com/chesdata/chesdata.github.io/releases/download/ches-la/ches_la_2020_aggregate_level_v01.csv",
    "parlgov": "https://parlgov.org/data/parlgov-development_csv-utf-8/view_party.csv",
    # Global Party Survey 2019 (Norris, Harvard Dataverse, CC0 1.0), Parteiebene, Datei 3788852 der Version 2.1
    "gps": "https://dataverse.harvard.edu/api/access/datafile/3788852",
    "wiki": "https://en.wikipedia.org/api/rest_v1/page/html/List_of_ruling_political_parties_by_country",
}
WIKI_SEITE = "https://en.wikipedia.org/wiki/List_of_ruling_political_parties_by_country"
# Namen der Wikipedia-Liste, die vom Namen der Karte abweichen
WIKI_ALIAS = {
    "china prc": "CHN", "congo": "COG", "dr congo": "COD", "timor leste": "TLS", "korea dprk": "PRK", "korea rok": "KOR",
    "micronesia": "FSM", "united states": "USA", "taiwan republic of china": "TWN", "palestine": "PSE", "kosovo": "KOS",
    "sahrawi arab democratic republic": "ESH",
}
# Verknuepfung der Namen der Wikipedia-Liste mit den Namen der Sitzverteilung in politik.json, wo Namen und Abkuerzungen nicht
# zusammenpassen: (Land, Name der Liste normiert) -> Namen in politik.json. Nur die Zuordnung der Namen, nichts ueber Regierungen.
LINK = {
    ("ARG", "la libertad avanzacreo"): ["Freedom Advances (LLA)"],
    ("BEL", "le"): ["LES ENGAGÉS"],
    ("CHE", "social democratic party"): ["Socialist Party (SP/PS)"],
    ("CHE", "the centre"): ["Centre Party"],
    ("FIN", "kokoomus"): ["National Coalition Party (KOK)"],
    ("FIN", "finns"): ["The Finns Party (PS)"],
    ("ISL", "samfylkingin"): ["Social Democratic Alliance (SDA)"],
    ("ISL", "vireisn"): ["Liberal Reform Party"],
    ("POL", "td kp pl2050 cdp ip"): ["The Third Way"],
    ("POL", "the left nl up pps ip"): ["The New Left (Nowa Lewica)"],
    ("PRT", "democratic alliance social democratic party cds people s party"): [
        "Social Democratic Party (PPD/PSD) - Democratic and Social Centre - People's Party (CDS-PP)"],
    ("SVK", "smer"): ["Smer - Social Democracy (Smer-SD)"],
    ("SVK", "hlas"): ["Hlas (“Voice”) - SD"],
    ("TUR", "nationalist movement party"): ["Nationalist Action Party (MHP)"],
    ("MEX", "labor party"): ["Labour Party (PT)"],
    ("IDN", "kim plus gerindra golkar pkb pan demokrat"): ["Democratic Party (PD)"],
}
KEINE_PARTEI = ("independents", "non partisan", "nonpartisan", "none", "no political parties", "monarchy", "military")

# Laendernummern der CHES-Europa-Welle (Codebuch 2024)
CHES_LAENDER = {
    1: "BEL", 2: "DNK", 3: "DEU", 4: "GRC", 5: "ESP", 6: "FRA", 7: "IRL", 8: "ITA", 10: "NLD", 11: "GBR", 12: "PRT", 13: "AUT",
    14: "FIN", 16: "SWE", 20: "BGR", 21: "CZE", 22: "EST", 23: "HUN", 24: "LVA", 25: "LTU", 26: "POL", 27: "ROU", 28: "SVK",
    29: "SVN", 31: "HRV", 34: "TUR", 35: "NOR", 36: "CHE", 37: "MLT", 38: "LUX", 40: "CYP", 45: "ISL",
}
CHES_LA_NAMEN = {
    "AR": "ARG", "BO": "BOL", "BR": "BRA", "CL": "CHL", "CO": "COL", "CR": "CRI", "EC": "ECU", "MX": "MEX", "PY": "PRY", "PE": "PER",
    "UY": "URY", "VE": "VEN",
}
PARLGOV_LAENDER = {"JPN", "CAN", "AUS", "NZL", "ISR"}
# Parteien, deren Namen im Factbook nicht zur CHES-Abkuerzung passen: (Land, Kernname normiert) -> Abkuerzung der CHES
ALIAS = {
    ("GBR", "labour party"): "LAB", ("GBR", "conservative party"): "CONS", ("GBR", "liberal democrats"): "LIBDEM",
    ("DEU", "green party"): "Grunen", ("DEU", "left party"): "DL", ("TUR", "justice and development party"): "AKP",
    ("POL", "civic coalition"): "PO", ("POL", "the new left"): "Nowa Lewica", ("AUT", "greens"): "Grune", ("FIN", "the greens"): "VIHR",
    ("SWE", "centre party"): "C", ("SWE", "green party"): "MP", ("NOR", "labour party"): "Ap", ("NOR", "progress party"): "FrP",
    ("NOR", "conservative party"): "H", ("NOR", "socialist left party"): "SV", ("NOR", "center party"): "Sp", ("NOR", "red party"): "R",
    ("DNK", "social democratic party"): "S", ("DNK", "liberal party"): "V", ("DNK", "conservative peoples party"): "DKF",
    ("DNK", "danish democrats"): "DD", ("DNK", "unity list red green alliance"): "EL", ("IRL", "fianna fail"): "FF",
    ("IRL", "fine gael"): "FG", ("IRL", "sinn fein"): "SF", ("IRL", "labour party"): "Lab", ("IRL", "social democratic party"): "SD",
    ("ITA", "five star movement"): "MS5", ("NLD", "ja21"): "JA21",
}

# Woerter, die beim Namensvergleich der Parteien nichts unterscheiden
NAMEN_FUELL = {"party", "of", "the", "for", "and", "de", "la", "le", "el", "partido", "parti", "partei", "movement", "front"}
# Ein Wort allein reicht beim Teilmengen-Vergleich nicht (Republican Party gegen Republican Force)
GPS_JAHR = 2019


def namen_woerter(n):
    return frozenset(w for w in kern_name(n).split() if w not in NAMEN_FUELL and len(w) > 1)


def gps_zeilen(rohtext):
    """Global Party Survey (Parteiebene): ISO alpha-3 -> Zeilen mit Name, Kuerzel und den Skalen V4 (Wirtschaft) und V11 (Steuern)."""
    aus = {}
    for r in csv.DictReader(io.StringIO(rohtext), delimiter="\t"):
        iso = (r.get("ISO") or "").strip()
        if len(iso) == 3:
            aus.setdefault(iso, []).append(r)
    return aus


def passende_gps(a3, name, zeilen, benutzt=()):
    """Zeile des Global Party Survey zu einem Parteinamen der Sitzverteilung, sonst None. Kuerzel oder Name gleich, sonst Woerter
    gleich oder (bei mindestens zwei unterscheidenden Woertern und hoechstens einem Zusatzwort) der kuerzere Name steckt im
    laengeren. Namen mit Sitzzahlen in Klammern sind Sammeleintraege mehrerer Parteien und bekommen nichts. Eine Zeile gilt je Land
    nur fuer einen Namen (benutzt: schon vergebene Zeilen)."""
    if re.search(r"\(\d+\)", name):
        return None
    zeilen = [r for r in zeilen if id(r) not in benutzt]
    ab = abkuerzungen(name)
    kern = kern_name(name)
    w = namen_woerter(name)
    for r in zeilen:
        ca = {norm(r.get("Partyabb")), norm(r.get("Partyname")), norm(r.get("CPARTY"))} - {""}
        if (ca & ab) or kern in ca:
            return r
    for r in zeilen:
        for feld in ("Partyname", "CPARTY"):
            v = namen_woerter(r.get(feld) or "")
            if not v or not w:
                continue
            if v == w:
                return r
            klein, gross = (v, w) if len(v) <= len(w) else (w, v)
            if len(klein) >= 2 and klein <= gross and len(gross) - len(klein) <= 1:
                return r
    return None


GPS_PROBE = (
    "ISO\tPartyname\tPartyabb\tCPARTY\tV4_Scale\tV11\n"
    "NPL\tCommunist Party of Nepal\tUML\tNPL_ Communist Party of Nepal\t2.4\t1.8\n"
    "KAZ\tDemocratic Party of Kazakhstan\tAQJOL\tKAZ_ Democratic Party of Kazakhstan\t10\t10\n"
    "USA\tRepublican Party\tGOP\tUSA_ Republican Party\t8.2\t7.2\n"
)


def position_gps(r):
    ec, sv = zahl(r.get("V4_Scale")), zahl(r.get("V11"))
    p = {"y": GPS_JAHR, "q": "gps"}
    if ec is not None and 0 <= ec <= 10:
        p["ec"] = runden(ec, 2)
    if sv is not None and 0 <= sv <= 10:
        p["sv"] = runden(sv, 2)
    return p if len(p) > 2 else None


PAUSE = 3


class Gesperrt(Exception):
    pass


def holen(url, cache, name):
    pfad = os.path.join(cache, name)
    if os.path.exists(pfad):
        with open(pfad, "rb") as f:
            return f.read()
    anfrage = urllib.request.Request(url, headers={"User-Agent": UA})
    try:
        with urllib.request.urlopen(anfrage, timeout=180) as r:
            daten = r.read()
    except urllib.error.HTTPError as e:
        if e.code in (403, 429):
            raise Gesperrt("%s: HTTP %d, Abbruch ohne Wiederholung" % (name, e.code))
        raise
    os.makedirs(cache, exist_ok=True)
    with open(pfad, "wb") as f:
        f.write(daten)
    time.sleep(PAUSE)
    return daten


def norm(s):
    s = (s or "").replace("’", "'").replace("‘", "'")
    s = unicodedata.normalize("NFKD", s).encode("ascii", "ignore").decode().lower()
    return re.sub(r"[^a-z0-9]+", " ", s).strip()


def zahl(s):
    try:
        return float(s)
    except (TypeError, ValueError):
        return None


def runden(x, n=3):
    return None if x is None else round(x, n)


def schreiben(pfad, inhalt):
    os.makedirs(os.path.dirname(pfad), exist_ok=True)
    with open(pfad, "w", encoding="utf-8", newline="") as f:
        f.write(inhalt)


def repo():
    return os.path.abspath(os.path.join(HIER, "..", ".."))


def ausgeben(name, datei):
    korrekturen.anwenden(name, datei)
    inhalt = json.dumps(datei, ensure_ascii=False, separators=(",", ":")) + "\n"
    for teil in (os.path.join("app", "src", "main", "assets", "globus"), os.path.join("daten", "globus")):
        schreiben(os.path.join(repo(), teil, name), inhalt)


def lesen_seed(name):
    with open(os.path.join(HIER, name), "r", encoding="utf-8") as f:
        return json.load(f)


# ------------------------------------------------------------ Factbook: Mitglieder

def teile_organisationen(text):
    # "ADB (nonregional member), AfDB, EU, ..." -> Liste (Kuerzel, Zusatz oder None); Kommas in Klammern trennen nicht
    aus, cur, tiefe = [], "", 0
    for ch in text or "":
        if ch == "(":
            tiefe += 1
        elif ch == ")":
            tiefe -= 1
        if ch == "," and tiefe == 0:
            aus.append(cur.strip())
            cur = ""
        else:
            cur += ch
    if cur.strip():
        aus.append(cur.strip())
    erg = []
    for x in aus:
        m = re.match(r"^(.*?)\s*(?:\((.*)\))?$", x)
        erg.append((m.group(1).strip(), m.group(2)))
    return erg


def vollmitglieder(factbook, kuerzel):
    # Nur Eintraege ohne Zusatz (Beobachter, Partner, Kandidaten und Zusaetze wie "Chinese Taipei" zaehlen nicht mit)
    aus = []
    for a3, daten in factbook.items():
        text = bauen.feld(daten.get("Government", {}), "International organization participation")
        for k, z in teile_organisationen(text):
            if k == kuerzel and z is None:
                aus.append(a3)
                break
    return sorted(aus)


def laender_mit_behoerde(art):
    # Laender mit einer Behoerde dieser Art in behoerden.json (Wertpapieraufsichten stammen aus der Mitgliederliste der IOSCO)
    with open(os.path.join(HIER, "behoerden.json"), "r", encoding="utf-8") as f:
        d = json.load(f)["l"]
    return sorted(a3 for a3, liste in d.items() if any(b.get("k") == art for b in liste))


def institutionen(factbook, heute):
    seed = lesen_seed("institutionen-seed.json")
    karte = bauen.karten_namen()
    aus = []
    for o in seed["o"]:
        eintrag = {k: v for k, v in o.items() if k not in ("m", "fb")}
        if "fb" in o:
            mit = vollmitglieder(factbook, o["fb"])
        elif "beh" in o:
            mit = laender_mit_behoerde(o["beh"])
        else:
            mit = list(o.get("m", []))
        unbekannt = [a for a in mit if a not in karte]
        if unbekannt:
            print("Hinweis %s: nicht auf der Karte: %s" % (o["id"], " ".join(unbekannt)), file=sys.stderr)
        if mit:
            eintrag["m"] = sorted(a for a in mit if a in karte)
            eintrag["mn"] = len(mit)
        aus.append(eintrag)
    return {"v": 1, "stand": heute, "q": seed["q"], "o": aus}


# ------------------------------------------------------------ V-Dem ueber Our World in Data

def letzte_werte(csv_bytes, spalte_wert=3):
    # OWID: Entity, Code, Year, Wert, ...; je Code das letzte Jahr mit Wert (nur ISO alpha-3, keine Regionen)
    aus = {}
    lauf = csv.reader(io.StringIO(csv_bytes.decode("utf-8-sig")))
    next(lauf)
    for z in lauf:
        if len(z) <= spalte_wert or len(z[1]) != 3 or z[1].startswith("OWID"):
            continue
        w = zahl(z[spalte_wert])
        if w is None:
            continue
        j = int(z[2])
        if z[1] not in aus or j > aus[z[1]][1]:
            aus[z[1]] = (w, j)
    return aus


def vdem(cache):
    reihen = {}
    for k, url in QUELLEN["vdem"].items():
        reihen[k] = letzte_werte(holen(url, cache, "vdem-%s.csv" % k))
    aus = {}
    for k, r in reihen.items():
        for a3, (w, j) in r.items():
            e = aus.setdefault(a3, {})
            e[k] = runden(w)
            e["j"] = max(e.get("j", 0), j)
    return aus


# ------------------------------------------------------------ CBIE (Romelli 2022)

CBIE_TEILE = ["CBIEBoard", "CBIEPolicy", "CBIEObj", "CBIELending", "CBIEFinances", "CBIEReport"]


def cbie(cache):
    roh = holen(QUELLEN["cbie"], cache, "cbie.tsv").decode("utf-8", "replace")
    lauf = csv.reader(io.StringIO(roh), delimiter="\t", quotechar='"')
    kopf = next(lauf)
    ix = {n: i for i, n in enumerate(kopf)}
    aus = {}
    for z in lauf:
        if len(z) < len(kopf):
            continue
        a3 = z[ix["iso_a3"]]
        w = zahl(z[ix["CBIE"]])
        if len(a3) != 3 or w is None:
            continue
        j = int(float(z[ix["year"]]))
        if a3 not in aus or j > aus[a3]["j"]:
            aus[a3] = {"i": runden(w), "j": j, "t": [runden(zahl(z[ix[t]])) for t in CBIE_TEILE]}
    return aus


# ------------------------------------------------------------ Boersen

def boersen_aus_politik():
    # Laender ohne eigene Angaben: Hauptboerse (erste Boerse) und Aufsicht (Wertpapier-, sonst Finanzaufsicht) aus den Behoerden
    # in politik.json (Mitgliederlisten von ISO 10383 und IOSCO)
    with open(os.path.join(repo(), "app", "src", "main", "assets", "globus", "politik.json"), "r", encoding="utf-8") as f:
        pol = json.load(f)["l"]

    def text(x):
        return (x.get("en") or x.get("de")) if isinstance(x, dict) else x
    aus = {}
    for a3, l in pol.items():
        bs = l.get("b", [])
        boerse = next((b for b in bs if b.get("k") == "bo"), None)
        if boerse is None:
            continue
        auf = next((b for b in bs if b.get("k") == "wa"), None) or next((b for b in bs if b.get("k") == "fa"), None)
        e = {"n": text(boerse["n"])}
        if auf:
            e["s"] = auf.get("c") or text(auf["n"])
        aus[a3] = e
    return aus


FELDER_HAND = ("n", "o", "z", "a", "s", "si", "ls", "az", "at")


def luecken_kontext(cache, karte):
    # Weitere offene Quellen fuer leere Felder (boersenluecken.py); alles aus dem Zwischenspeicher, Abruf nur bei fehlender Datei
    seed = lesen_seed("boersen-luecken-seed.json")
    laender = json.load(open(os.path.join(repo(), "app", "src", "main", "assets", "globus", "laender.json"), "r", encoding="utf-8"))["c"]
    a2 = {c[0].lower(): c[1] for c in laender}
    ci = boersenluecken.chinn_ito(holen("http://web.pdx.edu/~ito/kaopen_2023.xls", cache, "ci-kaopen2023.xls"))
    mic_text = holen("https://www.iso20022.org/sites/default/files/ISO10383_MIC/ISO10383_MIC.csv", cache, "mic.csv").decode("utf-8", "replace")
    mic = boersenluecken.mic_index(mic_text, a2)
    tz_asia = holen("https://data.iana.org/time-zones/tzdb/asia", cache, "tz-asia").decode("utf-8", "replace")
    tz = {}
    for a3, zone in boersenluecken.ZONEN.items():
        z = boersenluecken.iana_standardzeit(tz_asia, zone)
        if z:
            tz[a3] = z

    def cache_text(name):
        pfad = os.path.join(cache, name)
        if not os.path.exists(pfad):
            return None
        with open(pfad, "rb") as f:
            return f.read().decode("utf-8", "replace")

    def pruefen(e):
        return boersenluecken.beleg_geprueft(e, cache_text)

    namen = boersenliste.Namen(karte)
    texte = {}
    for datei in boersenliste.WIKI_LISTEN:
        text = cache_text(datei)
        if text is not None:
            texte[datei] = text
    gruppe = boersenluecken.gruppen(boersenliste.wiki_boersen(texte, namen)) if texte else {}
    eintraege = {}
    for a3, liste in seed["eintraege"].items():
        eintraege[a3] = liste
    return {
        "gruppe": gruppe, "ci": ci, "mic": mic, "tz": tz, "seed": eintraege, "evidenz": pruefen, "quellen": seed["q"],
        "eu_beleg": pruefen({"beleg": seed["belege"]["eu"]}), "abwicklung_beleg": pruefen({"beleg": seed["belege"]["esma"]}),
    }


def boersen(vd, cb, heute, factbook, cache):
    seed = lesen_seed("boersen-seed.json")
    karte = bauen.karten_namen()
    namen = boersenliste.Namen(karte)
    klassen = {}
    for k, liste in seed["klassen"].items():
        for a3 in liste:
            klassen[a3] = k
    ftse = {}
    for k in "dasf":
        for a3 in seed["ftse"][k]:
            ftse[a3] = k
    mitliste = boersen_aus_politik()
    # Wikipedia-Listen (je Seite einmal), Weltbank, regionale Boersen
    texte = {}
    for datei, seite in boersenliste.WIKI_LISTEN.items():
        texte[datei] = holen(boersenliste.WIKI_REST + seite, cache, datei).decode("utf-8")
    wiki = boersenliste.wiki_boersen(texte, namen)
    brvm = boersenliste.regionale_mitglieder_liste(holen(boersenliste.BRVM_URL, cache, boersenliste.BRVM_DATEI).decode("utf-8"), namen)
    bvmac = boersenliste.bvmac_mitglieder(holen(boersenliste.BVMAC_URL, cache, boersenliste.BVMAC_DATEI).decode("utf-8"))
    ecse = [a3 for a3, liste in wiki.items() if any(boersenliste.norm(r["n"]) in ("ecse", "eastern caribbean securities exchange") for r in liste)]
    regional = {}
    for liste, name in ((brvm, boersenliste.BRVM_NAME), (bvmac, boersenliste.BVMAC_NAME), (ecse, boersenliste.ECSE_NAME)):
        for a3 in liste:
            regional[a3] = name
    wb = {}
    for k, (kennung, datei) in boersenliste.WB_INDIKATOREN.items():
        wb[k] = boersenliste.weltbank(holen(boersenliste.WB_URL % kennung, cache, datei))
    kontext = luecken_kontext(cache, karte)
    laender = {}
    alle = set(klassen) | set(ftse) | set(seed["laender"]) | set(vd) | set(cb) | set(mitliste) | set(wiki) | set(regional)
    alle |= set(wb["cap"]) | set(wb["firmen"])
    alle |= set(karte) - boersenliste.KEIN_LAND
    for a3 in sorted(alle):
        if a3 not in karte or a3 in boersenliste.KEIN_LAND:
            continue
        e = {}
        if a3 in klassen:
            e["k"] = klassen[a3]
        if a3 in ftse:
            e["kf"] = ftse[a3]
        b = None
        if a3 in seed["laender"]:
            b = dict(seed["laender"][a3])
            b["q"] = {f: "h" for f in FELDER_HAND if f in b}
        elif a3 in mitliste:
            b = dict(mitliste[a3])
            b["q"] = {f: "pol" for f in b}
            # Nennt die Liste eine deutlich groessere Boerse (mehr gelistete Firmen) als die der Mitgliederliste, steht diese
            r = boersenliste.haupt(wiki.get(a3, []))
            if r is not None and r.get("f"):
                kn = boersenliste.norm(b["n"])
                passend = next((x for x in wiki[a3] if kn and (kn in boersenliste.norm(x["n"]) or boersenliste.norm(x["n"]) in kn)), None)
                if passend is None or passend is not r and (not passend.get("f") or passend["f"] * 3 <= r["f"]):
                    if boersenliste.norm(r["n"]) != kn:
                        b["n"] = r["n"]
                        b["q"]["n"] = "wp"
        elif a3 in wiki:
            r = boersenliste.haupt(wiki[a3])
            b = {"n": r["n"], "q": {"n": "wp"}}
            if r.get("g") and boersenliste.norm(r["g"]) != boersenliste.norm(r["n"]):
                b["o"] = r["g"]
                b["q"]["o"] = "wp"
        if a3 in regional and a3 not in seed["laender"]:
            # Regionale Boerse: Name der regionalen Boerse, Aufsicht nur, wenn die Mitgliederlisten eine nennen
            aufsicht = (b or {}).get("s")
            b = {"n": regional[a3], "rg": 1, "q": {"n": "wp"}}
            if aufsicht:
                b["s"] = aufsicht
                b["q"]["s"] = "pol"
        if b is not None:
            tz = boersenliste.zeitzone_land(a3, factbook.get(a3))
            if tz:
                b["tz"] = tz
                b["q"]["tz"] = "cia"
            boersenluecken.fuellen(a3, b, kontext)
            e["b"] = b
        m = {}
        if a3 in wb["cap"]:
            teiler = 2 if a3 in boersenliste.WB_DOPPELT_GEZAEHLT else 1
            m["c"], m["cj"] = runden(wb["cap"][a3][0] / teiler, 1), wb["cap"][a3][1]
        if a3 in wb["firmen"] and a3 not in boersenliste.WB_DOPPELT_GEZAEHLT:
            m["f"], m["fj"] = int(round(wb["firmen"][a3][0])), wb["firmen"][a3][1]
        if m:
            e["m"] = m
        if b is None and not m:
            # Keine Boerse in den Listen, keine Weltbank-Werte: keine eigene Boerse
            e["x"] = 1
        if a3 in vd:
            e["u"] = vd[a3]
        if a3 in cb:
            e["c"] = cb[a3]
        laender[a3] = e
    quellen = list(seed["q"]) + [q for q in kontext["quellen"] if all(q["k"] != x["k"] for x in seed["q"])]
    return {
        "v": 1, "stand": heute, "ks": seed["klassenStand"], "fs": seed["ftse"]["stand"], "q": quellen, "l": laender,
    }


def luecken_anwenden(cache):
    # Nur die Luecken des vorhandenen boersen.json mit den weiteren offenen Quellen fuellen (kein Netz ausser fuer fehlende Dateien
    # im Zwischenspeicher, keine Neuberechnung der uebrigen Felder); Felder mit Wert bleiben unveraendert, das Ergebnis ist wiederholbar
    pfad = os.path.join(repo(), "app", "src", "main", "assets", "globus", "boersen.json")
    with open(pfad, "r", encoding="utf-8") as f:
        datei = json.load(f)
    kontext = luecken_kontext(cache, bauen.karten_namen())
    for a3, e in datei["l"].items():
        if "b" in e:
            boersenluecken.fuellen(a3, e["b"], kontext)
    vorhanden = {q["k"] for q in datei["q"]}
    datei["q"] += [q for q in kontext["quellen"] if q["k"] not in vorhanden]
    return datei


def abdeckung_felder(pfad):
    with open(pfad, "r", encoding="utf-8") as f:
        return abdeckung(json.load(f))


def abdeckung(datei):
    # Zahl der Laender je Feld (Nenner: alle Laender der Karte ohne unbewohnte Gebiete)
    karte = bauen.karten_namen()
    alle = [a for a in karte if a not in boersenliste.KEIN_LAND]
    l = datei["l"]
    z = {"Laender": len(alle)}
    eigene = [a for a in alle if "b" in l.get(a, {}) or "m" in l.get(a, {})]
    z["mit Boerse"] = len(eigene)
    z["ohne eigene Boerse"] = sum(1 for a in alle if l.get(a, {}).get("x"))
    z["regionale Boerse"] = sum(1 for a in alle if l.get(a, {}).get("b", {}).get("rg"))
    for f, name in (("n", "Hauptboerse"), ("o", "Betreiber"), ("z", "Handelszeiten"), ("tz", "Zeitzone"), ("a", "Abwicklung"),
                    ("s", "Aufsicht"), ("si", "Unabhaengigkeit Aufsicht"), ("ls", "Leerverkauf"), ("az", "Zugang Auslaender")):
        z[name] = sum(1 for a in eigene if f in l.get(a, {}).get("b", {}))
    z["MSCI"] = sum(1 for a in eigene if "k" in l.get(a, {}))
    z["FTSE"] = sum(1 for a in eigene if "kf" in l.get(a, {}))
    z["Boersenwert zum BIP"] = sum(1 for a in eigene if "c" in l.get(a, {}).get("m", {}))
    z["gelistete Firmen"] = sum(1 for a in eigene if "f" in l.get(a, {}).get("m", {}))
    z["Rechtsstaat (V-Dem)"] = sum(1 for a in alle if "u" in l.get(a, {}))
    z["Zentralbank (CBIE)"] = sum(1 for a in alle if "c" in l.get(a, {}) and "i" in l[a]["c"])
    return z


# ------------------------------------------------------------ Parteien

def kern_name(n):
    return norm(re.sub(r"\([^)]*\)", "", n))


def abkuerzungen(n):
    a = set()
    for g in re.findall(r"\(([^)]*)\)", n):
        for t in re.split(r"[/,; ]+", g):
            if t:
                a.add(norm(t))
    a.add(norm(n))
    a.discard("")
    return a


def ches_blocks(text, ids):
    # Namen der Parteien aus dem Codebuch (pdftotext -raw): je Partei-ID der Text bis zur naechsten
    text = text[text.find("COUNTRY PARTY_ID PARTY"):]
    bloecke, cur = {}, None
    for zeile in text.split("\n"):
        m = re.match(r"^(?:[A-Z][A-Za-z\.' ]+?\s)?(\d{2,4})\s+(\S.*)$", zeile)
        if m and int(m.group(1)) in ids and int(m.group(1)) not in bloecke:
            cur = int(m.group(1))
            bloecke[cur] = m.group(2)
        elif cur:
            bloecke[cur] += " " + zeile
    return {k: norm(v) for k, v in bloecke.items()}


def passende_zeile(a3, name, zeilen, abk_feld, blocks=None):
    ab = abkuerzungen(name)
    kern = kern_name(name)
    alias = ALIAS.get((a3, kern))
    for r in zeilen:
        ca = {norm(t) for t in re.split(r"[;/,]+", r[abk_feld])} | {norm(r[abk_feld])}
        if alias and norm(alias) in ca:
            return r
    for r in zeilen:
        ca = {norm(t) for t in re.split(r"[;/,]+", r[abk_feld])} | {norm(r[abk_feld])}
        if (ca & ab) - {""}:
            return r
    if blocks and kern:
        for r in zeilen:
            b = blocks.get(int(r["party_id"]), "")
            if (" " + kern + " ") in (" " + b + " "):
                return r
    return None


def position_ches(r, jahr, quelle):
    def w(k):
        return runden(zahl(r.get(k)), 2)
    p = {"y": jahr, "q": quelle}
    for kurz, k in (("lr", "lrgen"), ("ec", "lrecon"), ("sv", "spendvtax"), ("dr", "deregulation"), ("rd", "redistribution"),
                    ("pt", "protectionism"), ("eu", "eu_position")):
        v = w(k)
        if v is not None:
            p[kurz] = v
    return p


def parteien(cache, roh_factbook, heute):
    politik = os.path.join(repo(), "app", "src", "main", "assets", "globus", "politik.json")
    with open(politik, "r", encoding="utf-8") as f:
        pol = json.load(f)["l"]
    reg = lesen_seed("regierung.json")

    ches24 = list(csv.DictReader(io.StringIO(holen(QUELLEN["ches24"], cache, "ches24.csv").decode("utf-8-sig"))))
    ches_la = list(csv.DictReader(io.StringIO(holen(QUELLEN["chesla"], cache, "chesla.csv").decode("utf-8-sig", "replace"))))
    pg = list(csv.DictReader(io.StringIO(holen(QUELLEN["parlgov"], cache, "parlgov-view_party.csv").decode("utf-8"))))
    blocks = {}
    pfad_cb = os.path.join(cache, "ches24-codebook.txt")
    if os.path.exists(pfad_cb):
        ids = {int(r["party_id"]) for r in ches24}
        with open(pfad_cb, "r", encoding="latin-1") as f:
            blocks = ches_blocks(f.read(), ids)

    nach_land_e = {}
    for r in ches24:
        nach_land_e.setdefault(CHES_LAENDER.get(int(r["country"])), []).append(r)
    nach_land_la = {}
    for r in ches_la:
        a3 = CHES_LA_NAMEN.get(r["country_abb"])
        if a3:
            nach_land_la.setdefault(a3, []).append(r)
    pg_land = {}
    for r in pg:
        if r["country_name_short"] in PARLGOV_LAENDER:
            pg_land.setdefault(r["country_name_short"], []).append(r)

    wiki_roh = holen(QUELLEN["wiki"], cache, "wiki-regierung.html").decode("utf-8", "replace")
    wiki, wiki_stand, unbekannt = wiki_regierung(wiki_roh)
    print("Wikipedia: %d Laender mit Regierungsparteien, Seitenstand %s, nicht zugeordnet: %d" % (len(wiki), wiki_stand, len(unbekannt)))
    gps = gps_zeilen(holen(QUELLEN["gps"], cache, "gps-party.tab").decode("utf-8", "replace"))
    system = wiki_system(wiki_roh)
    gps_benutzt = {}
    aus = {}
    gefunden = gesamt = gps_zahl = 0
    for a3, l in pol.items():
        namen = [x["n"] for x in ((l.get("p") or {}).get("m") or [])]
        positionen = []
        for n in namen:
            gesamt += 1
            p = None
            if a3 in nach_land_e:
                r = passende_zeile(a3, n, nach_land_e[a3], "party", blocks)
                if r:
                    p = position_ches(r, 2024, "c24")
            elif a3 in nach_land_la:
                for r in nach_land_la[a3]:
                    ab = abkuerzungen(n)
                    ca = {norm(r["party_abb"]), norm(r["party_en"]), norm(r["party"])}
                    if (ca & ab) - {""} or kern_name(n) in {norm(r["party_en"]), norm(r["party"])}:
                        p = position_ches(r, 2020, "cla")
                        break
            elif a3 in pg_land:
                kern = kern_name(n)
                for r in pg_land[a3]:
                    ab = abkuerzungen(n)
                    if kern and kern in {norm(r["party_name_english"]), norm(r["party_name"])} or ({norm(r["party_name_short"])} & ab) - {""}:
                        lr, sm = zahl(r["left_right"]), zahl(r["state_market"])
                        if lr is not None:
                            p = {"y": 2010, "q": "pg", "lr": runden(lr, 2)}
                            if sm is not None:
                                p["ec"] = runden(sm, 2)
                        break
            if p is None and a3 in gps:
                r = passende_gps(a3, n, gps[a3], gps_benutzt.setdefault(a3, set()))
                p = position_gps(r) if r else None
                if p:
                    gps_benutzt[a3].add(id(r))
                    gps_zahl += 1
            if p:
                gefunden += 1
                p["n"] = n
                positionen.append(p)
        e = {}
        if a3 in wiki:
            r = []
            for pn in wiki[a3]:
                m = politik_treffer(pn, namen, a3)
                eintrag = {"n": pn}
                if m:
                    eintrag["m"] = m
                r.append(eintrag)
            e["r"] = r
        if positionen:
            e["p"] = positionen
        if e:
            aus[a3] = e
    for a3 in wiki:
        if a3 not in aus:
            aus[a3] = {"r": [{"n": pn} for pn in wiki[a3]]}
    for a3 in sorted(system):
        if system[a3] == "ein":
            aus.setdefault(a3, {})["s"] = "ein"
    print("Global Party Survey: %d Parteien zusaetzlich mit Position, Einparteiensysteme: %s" % (gps_zahl, sorted(k for k, v in system.items() if v == "ein")))
    # Abgleich mit der Handliste (regierung.json): Wikipedia gilt, Abweichungen stehen im Protokoll. Laender ohne Wikipedia-Eintrag
    # behalten die Handliste.
    for a3, hand in sorted(reg["laender"].items()):
        w = aus.get(a3, {}).get("r", [])
        hm = {m for h in hand for m in ([h["m"]] if isinstance(h.get("m"), str) else h.get("m", []))}
        wm = {m for x in w for m in x.get("m", [])}
        if a3 in wiki:
            if hm - wm or wm - hm:
                print("Abweichung %s: Hand ohne Wikipedia %s | Wikipedia ohne Hand %s | Wikipedia: %s" % (
                    a3, sorted(hm - wm), sorted(wm - hm), "; ".join(x["n"] for x in w)))
        else:
            print("Abweichung %s: Wikipedia ohne Eintrag, Handliste bleibt" % a3)
            aus.setdefault(a3, {})["r"] = hand
    print("Parteien: %d von %d Sitzparteien mit Position, Regierung fuer %d Laender" % (gefunden, gesamt, sum(1 for v in aus.values() if "r" in v)))
    return {
        "v": 1, "stand": heute, "rs": wiki_stand, "ra": heute,
        "q": [
            {"n": "Wikipedia, List of ruling political parties by country (CC BY-SA 4.0)", "u": WIKI_SEITE},
            {"n": "Chapel Hill Expert Survey (Europa 2024, Lateinamerika 2020)", "u": "https://www.chesdata.eu/"},
            {"n": "ParlGov (CC0, Parteipositionen)", "u": "https://parlgov.org/"},
            {"n": "Global Party Survey 2019 (Norris, CC0, Parteipositionen)", "u": "https://www.globalpartysurvey.org/"},
        ],
        "l": dict(sorted(aus.items())),
    }


# ------------------------------------------------------------ Regierungsparteien aus Wikipedia

def karten_index():
    # Alle Zeilen der Karte (ein Land kann mehrere haben, z. B. AUS mit Inselgebieten): englischer Name -> ISO alpha-3
    with open(os.path.join(repo(), "app", "src", "main", "assets", "globus", "laender.json"), "r", encoding="utf-8") as f:
        d = json.load(f)
    idx = {}
    for c in d["c"]:
        idx.setdefault(norm(c[3]), c[1])
    idx.update(WIKI_ALIAS)
    return idx


def wiki_text(html_text):
    import html as _h
    t = re.sub(r"<style.*?</style>|<sup.*?</sup>", "", html_text, flags=re.S)
    t = re.sub(r'<span class="noprint".*?</span></span>', "", t, flags=re.S)
    t = re.sub(r"<br\s*/?>", ", ", t)
    t = re.sub(r"<[^>]+>", "", t)
    t = _h.unescape(t)
    t = re.sub(r"\[[a-z]{2,3}\]|\[\d+\]|\[[a-z]\]", "", t)
    return re.sub(r"\s+", " ", t).strip()


def oberste_komma(text):
    aus, cur, tiefe = [], "", 0
    for ch in text:
        if ch == "(":
            tiefe += 1
        elif ch == ")":
            tiefe = max(0, tiefe - 1)
        if ch == "," and tiefe == 0:
            aus.append(cur.strip())
            cur = ""
        else:
            cur += ch
    if cur.strip():
        aus.append(cur.strip())
    return [x for x in aus if x]


def wiki_regierung(roh):
    """Tabellen der Liste auswerten: ISO alpha-3 -> Liste der regierenden Parteien (Text vor der Trennlinie, dem fett gesetzten Teil)."""
    roh = re.sub(r"data-mw(?:-i18n)?='[^']*'", "", roh)
    stand = (re.findall(r'<meta property="dc:modified" content="(\d{4}-\d{2}-\d{2})', roh) or [""])[0]
    idx = karten_index()
    aus = {}
    unbekannt = []
    for tab in re.findall(r"<table.*?</table>", roh, re.S):
        zeilen = re.findall(r"<tr.*?</tr>", tab, re.S)
        if len(zeilen) < 5:
            continue
        for z in zeilen[1:]:
            zellen = re.findall(r"<t[dh][^>]*>(.*?)</t[dh]>", z, re.S)
            # Vier Zellen: Name, Parteiensystem, Regierung, Wahl. Fuenf: Kopfzeile eines Mutterlandes, dessen Daten in der Hauptliste stehen.
            if len(zellen) != 4:
                continue
            namen = re.findall(r"<a [^>]*>([^<]+)</a>", zellen[0])
            name = namen[-1] if namen else wiki_text(zellen[0])
            a3 = idx.get(norm(name))
            vor = zellen[2].split("<hr")[0]
            if a3 is None:
                unbekannt.append(name)
                continue
            liste = [p for p in oberste_komma(wiki_text(vor)) if norm(p) and not any(norm(p).startswith(k) for k in KEINE_PARTEI)]
            if liste:
                aus.setdefault(a3, liste)
    return aus, stand, unbekannt


def wiki_system(roh):
    """Spalte "Parteiensystem" der Liste: ISO alpha-3 -> "ein" bei One-party (Einparteiensystem), sonst "andere"."""
    roh = re.sub(r"data-mw(?:-i18n)?='[^']*'", "", roh)
    idx = karten_index()
    aus = {}
    for tab in re.findall(r"<table.*?</table>", roh, re.S):
        zeilen = re.findall(r"<tr.*?</tr>", tab, re.S)
        if len(zeilen) < 5:
            continue
        for z in zeilen[1:]:
            zellen = re.findall(r"<t[dh][^>]*>(.*?)</t[dh]>", z, re.S)
            if len(zellen) != 4:
                continue
            namen = re.findall(r"<a [^>]*>([^<]+)</a>", zellen[0])
            a3 = idx.get(norm(namen[-1] if namen else wiki_text(zellen[0])))
            if a3:
                aus.setdefault(a3, "ein" if norm(wiki_text(zellen[1])) == "one party" else "andere")
    return aus


def politik_treffer(partei, namen, a3=None):
    """Namen der Sitzverteilung in politik.json, die zu einer Partei der Wikipedia-Liste gehoeren (Abkuerzungen oder Name)."""
    ab = abkuerzungen(partei)
    kern = kern_name(partei)
    treffer = [n for n in LINK.get((a3, norm(partei)), []) if n in namen]
    ab = ab | ({kern} if 2 <= len(kern) <= 6 else set())
    for n in namen:
        if n in treffer:
            continue
        k2 = kern_name(n)
        a2 = abkuerzungen(n)
        gleich = bool(kern) and kern == k2
        teil = len(kern) >= 8 and (kern in k2 or (len(k2) >= 8 and k2 in kern))
        if gleich or teil or ((ab & a2) - {""}):
            treffer.append(n)
    return treffer


# ------------------------------------------------------------ Hauptablauf

def bauen_alles(roh, cache, nur=None):
    if nur == "luecken":
        vorher = abdeckung_felder(os.path.join(repo(), "app", "src", "main", "assets", "globus", "boersen.json"))
        datei = luecken_anwenden(cache)
        ausgeben("boersen.json", datei)
        nachher = abdeckung(datei)
        for k, v in nachher.items():
            print("  %-26s %s -> %d" % (k, vorher.get(k, "-"), v))
        print("geschrieben (nur Luecken in boersen.json)")
        return
    heute = datetime.date.today().isoformat()
    if nur == "parteien":
        ausgeben("parteien.json", parteien(cache, roh, heute))
        print("geschrieben (nur parteien.json)")
        return
    holer = bauen.Holer(roh)
    factbook, offen = bauen.factbook_laden(holer, bauen.karten_namen())
    print("Factbook: %d Laender (aus dem Zwischenspeicher, Abrufe: %d)" % (len(factbook), holer.zahl))
    vd = vdem(cache)
    cb = cbie(cache)
    print("V-Dem: %d Laender, CBIE: %d Laender" % (len(vd), len(cb)))
    boersen_datei = boersen(vd, cb, heute, factbook, cache)
    ausgeben("boersen.json", boersen_datei)
    for k, v in abdeckung(boersen_datei).items():
        print("  %-26s %d" % (k, v))
    if nur == "boersen":
        print("geschrieben (nur boersen.json)")
        return
    ausgeben("institutionen.json", institutionen(factbook, heute))
    ausgeben("parteien.json", parteien(cache, roh, heute))
    print("geschrieben")


def selbsttest():
    assert teile_organisationen("ADB (nonregional member), EU, UN (observer, x), WTO") == [
        ("ADB", "nonregional member"), ("EU", None), ("UN", "observer, x"), ("WTO", None)]
    fb = {"AAA": {"Government": {"International organization participation": {"text": "EU, UN (observer), WTO"}}},
          "BBB": {"Government": {"International organization participation": {"text": "UN, WTO (observer)"}}}}
    assert vollmitglieder(fb, "UN") == ["BBB"] and vollmitglieder(fb, "EU") == ["AAA"] and vollmitglieder(fb, "WTO") == ["AAA"]
    csv_text = "Entity,Code,Year,Wert\nA,AAA,2000,0.5\nA,AAA,2020,0.7\nA,AAA,2021,\nWelt,OWID_WRL,2020,0.9\nB,BBB,2019,0.2\n".encode()
    assert letzte_werte(csv_text) == {"AAA": (0.7, 2020), "BBB": (0.2, 2019)}
    assert abkuerzungen("Christian Democratic Union (CDU)") >= {"cdu"}
    assert kern_name("Left Party (Die Linke)") == "left party"
    zeilen = [{"party": "CDU", "party_id": "301"}, {"party": "DL", "party_id": "306"}, {"party": "Grunen", "party_id": "304"}]
    assert passende_zeile("DEU", "Christian Democratic Union (CDU)", zeilen, "party")["party"] == "CDU"
    assert passende_zeile("DEU", "Left Party (Die Linke)", zeilen, "party")["party"] == "DL"
    assert passende_zeile("DEU", "Green Party", zeilen, "party")["party"] == "Grunen"
    assert passende_zeile("DEU", "Alternative for Germany (AfD)", zeilen, "party") is None
    p = position_ches({"lrgen": "6.5789475", "lrecon": "6.5", "spendvtax": "", "eu_position": "5"}, 2024, "c24")
    assert p == {"y": 2024, "q": "c24", "lr": 6.58, "ec": 6.5, "eu": 5.0}, p
    gz = gps_zeilen(GPS_PROBE)
    benutzt = set()
    r1 = passende_gps("NPL", "Communist Party of Nepal (Unified Marxist-Leninist, UML)", gz["NPL"], benutzt)
    assert r1["Partyabb"] == "UML"
    benutzt.add(id(r1))
    assert passende_gps("NPL", "Communist Party of Nepal (Unified Socialist)", gz["NPL"], benutzt) is None
    assert passende_gps("KAZ", "Ak Zhol Democratic Party of Kazakhstan", gz["KAZ"]) is None
    assert passende_gps("USA", "Republican Party", gz["USA"])["Partyabb"] == "GOP"
    assert passende_gps("PHL", "Lakas-CMD party (103), National Unity Party (NUP) (32)", gz.get("PHL", [])) is None
    assert position_gps(gz["USA"][0]) == {"y": 2019, "q": "gps", "ec": 8.2, "sv": 7.2}
    assert position_gps({"V4_Scale": "", "V11": "NA"}) is None
    # Boersenlisten: Zeilenverbund, Zahlen, Zeitzone, Weltbank, regionale Mitglieder
    html_text = ("<table><tr><th>Economy</th><th>Exchange</th><th>Listings</th></tr>"
                 "<tr><td rowspan=2>Kenya</td><td>Nairobi Securities Exchange *</td><td>1,162<sup>[1]</sup></td></tr>"
                 "<tr><td>Kenya Commodity Exchange</td><td></td></tr>"
                 "<tr><td>Fiji</td><td>South Pacific Stock Exchange [fr]</td><td>7 (2020)</td></tr></table>")
    namen = boersenliste.Namen({"KEN": "Kenya", "FJI": "Fiji", "AUS": "Ashmore and Cartier Islands"})
    w = boersenliste.wiki_boersen({"x.html": html_text}, namen)
    assert [r["n"] for r in w["KEN"]] == ["Nairobi Securities Exchange"] and w["KEN"][0]["f"] == 1162, w
    assert w["FJI"][0]["n"] == "South Pacific Stock Exchange" and w["FJI"][0]["f"] == 7
    assert boersenliste.haupt(w["KEN"])["n"].startswith("Nairobi")
    assert namen.eins("Australia") == "AUS"
    assert boersenliste.ganzzahl("88 (March 2022)") == 88 and boersenliste.ganzzahl("") is None
    fb = {"Government": {"Capital": {"time difference": {"text": "UTC+5:30 (10 1/2 hours ahead of Washington, DC, during Standard Time)"}}}}
    assert boersenliste.zeitzone(fb) == "UTC+5:30" and boersenliste.zeitzone(None) is None
    fb["Government"]["Capital"]["time difference"]["text"] = "UTC-4 (1 hour ahead)"
    assert boersenliste.zeitzone(fb) == "UTC-4"
    fb["Government"]["Capital"]["time difference"]["text"] = "UTC+5.5 (10.5 hours ahead of Washington, DC)"
    assert boersenliste.zeitzone(fb) == "UTC+5:30"
    fb["Government"]["Capital"]["time difference"]["text"] = "UTC+5.75 (10.75 hours ahead)"
    assert boersenliste.zeitzone(fb) == "UTC+5:45"
    roh = json.dumps([{"page": 1}, [{"countryiso3code": "KEN", "date": "2024", "value": 1.5}, {"countryiso3code": "AFE", "date": "2022", "value": None},
                                    {"countryiso3code": "KEN", "date": "2020", "value": 9.0}]]).encode()
    assert boersenliste.weltbank(roh) == {"KEN": (1.5, 2024)}
    assert boersenliste.zeitzone_land("SDN", {"Government": {"Capital": {"time difference": {"text": "UTC+3 (8 hours ahead)"}}}}) == "UTC+2"
    assert boersenliste.zeitzone_land("KEN", {"Government": {"Capital": {"time difference": {"text": "UTC+3 (8 hours ahead)"}}}}) == "UTC+3"
    assert "IND" in boersenliste.WB_DOPPELT_GEZAEHLT
    assert sorted(boersenliste.bvmac_mitglieder("<p>La BVMAC dessert les marchés du Cameroun, de la République centrafricaine, du Tchad.</p>")) == ["CAF", "CMR", "TCD"]
    # Luecken: Zugang nach Chinn-Ito, EU-Regeln, Zeitzone aus IANA, Betreiber aus ISO 10383, Beleg-Pruefung
    assert boersenluecken.zugang_aus_index(1.0, 2023)[0] == "o" and boersenluecken.zugang_aus_index(0.42, 2023)[0] == "b"
    assert boersenluecken.zugang_aus_index(0.16, 2023)[0] == "k" and "0,16" in boersenluecken.zugang_aus_index(0.16, 2023)[1]["de"]
    assert boersenluecken.eu_regeln("PRT")[1] == 2 and boersenluecken.eu_regeln("USA") is None
    zone = ("Zone\tAsia/Hong_Kong\t7:36:42 -\tLMT\t1904 Oct 29 17:00u\n\t\t\t8:00\t-\tHKT\t1941 Jun 15  3:00\n\t\t\t8:00\tHK\tHK%sT\n"
            "Zone\tAsia/X\t5:30\t-\tIST\n")
    assert boersenluecken.iana_standardzeit(zone, "Asia/Hong_Kong") == "UTC+8" and boersenluecken.iana_standardzeit(zone, "Asia/X") == "UTC+5:30"
    mic_csv = ('"MIC","OPERATING MIC","OPRT/SGMT","MARKET NAME-INSTITUTION DESCRIPTION","LEGAL ENTITY NAME","LEI","MARKET CATEGORY CODE","ACRONYM",'
               '"ISO COUNTRY CODE (ISO 3166)","CITY","WEBSITE","STATUS"\n'
               '"XAAA","XAAA","OPRT","ALPHA STOCK EXCHANGE","ALPHA HOLDING GROUP SA","","RMKT","","AA","X","W","ACTIVE"\n'
               '"XBBB","XBBB","OPRT","BETA STOCK EXCHANGE","BETA STOCK EXCHANGE PLC","","RMKT","","BB","X","W","ACTIVE"\n')
    idx = boersenluecken.mic_index(mic_csv, {"aa": "AAA", "bb": "BBB"})
    assert boersenluecken.mic_betreiber(idx, "AAA", "Alpha Stock Exchange") == "Alpha Holding Group SA"
    assert boersenluecken.mic_betreiber(idx, "BBB", "Beta Stock Exchange") is None
    b = {"n": "X", "q": {}}
    kontext = {"eu_beleg": True, "abwicklung_beleg": False, "ci": {"AAA": (1.0, 2023)}, "mic": {}, "tz": {}, "seed": {}, "gruppe": {"PRT": "Euronext"}, "evidenz": lambda e: False}
    assert sorted(boersenluecken.fuellen("PRT", b, kontext)) == ["ls", "o"] and b["q"]["ls"] == "eu" and b["o"] == "Euronext" and "a" not in b
    assert boersenluecken.gruppen({"AAA": [{"n": "Alpha", "g": "Beta Group"}], "BBB": [{"n": "Gamma", "g": "gamma"}]}) == {"AAA": "Beta Group"}
    kontext["ci"] = {"PRT": (1.0, 2023)}
    assert boersenluecken.fuellen("PRT", b, kontext) == ["az"]
    assert boersenluecken.beleg_geprueft({"beleg": ["f", r"Short\s+sales"]}, lambda n: "<p>Short   sales</p>")
    assert not boersenluecken.beleg_geprueft({"beleg": ["f", "x"]}, lambda n: None)
    print("Selbsttest bestanden")


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--roh", help="Zwischenspeicher des Factbooks (wie bauen.py --roh)")
    ap.add_argument("--cache", help="Zwischenspeicher der Downloads")
    ap.add_argument("--nur", choices=["boersen", "luecken", "parteien"], help="nur boersen.json neu bauen, nur seine Luecken fuellen, oder nur parteien.json neu bauen")
    ap.add_argument("--selbsttest", action="store_true")
    a = ap.parse_args()
    if a.selbsttest:
        selbsttest()
        return
    if a.nur == "luecken" and a.cache:
        a.roh = a.roh or ""
    if not a.cache or (not a.roh and a.nur != "luecken"):
        ap.error("--roh und --cache angeben")
    try:
        bauen_alles(a.roh, a.cache, a.nur)
    except Gesperrt as e:
        print(str(e), file=sys.stderr)
        sys.exit(2)


if __name__ == "__main__":
    main()
