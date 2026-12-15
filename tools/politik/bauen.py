#!/usr/bin/env python3
# Baut app/src/main/assets/globus/politik.json (und die gleiche Datei unter daten/globus/) aus zwei offenen Quellen.
#
# CIA World Factbook (gemeinfrei, JSON im Archiv factbook/factbook.json): Staatsform, Staatsoberhaupt und Regierungschef (Amt,
# Name, seit), Parlament mit Kammern, Sitzen, Sitzverteilung nach Parteien (mit Datum der Wahl), oberstes Gericht, naechste Wahl.
# Der Factbook wird nicht mehr fortgeschrieben; die Sitzverteilung traegt deshalb das Datum ihrer Wahl (Feld pd).
#
# Wikidata (CC0) ueber die Action API (kein SPARQL, das ist fuer automatische Abrufe gesperrt): Amtsinhaber (P35 und P6 mit
# Startdatum, ohne Enddatum) ueberschreiben die des Factbooks; dazu die Behoerden, die fuer Anleger zaehlen (Zentralbank P1304,
# Finanz- und Wirtschaftsministerium, Finanz- und Wertpapieraufsicht, Boerse, Wettbewerbs-, Steuerbehoerde, Statistikamt,
# Rechnungshof ueber Klassen und P17, Webseite P856, Leitung P488 oder P1037).
#
#   python tools/politik/bauen.py --roh ORDNER    abrufen, auswerten, Dateien schreiben; alle Antworten liegen in ORDNER und werden
#                                                 beim naechsten Lauf wiederverwendet (ein abgebrochener Lauf setzt dort fort)
#   python tools/politik/bauen.py --ohne-wikidata nur Factbook (keine Behoerden, keine Amtsinhaber aus Wikidata)
#   python tools/politik/bauen.py --nur-behoerden bestehende politik.json beibehalten, nur die Behoerden aus behoerden.json neu
#                                                 einsetzen (kein Abruf)
#   python tools/politik/bauen.py --selbsttest    Auswertung an kleinen Beispielantworten pruefen, kein Abruf
#   python tools/politik/bauen.py --force         auch schreiben, wenn weniger als 100 Laender Daten haben
#
# Abruf: Stapel bis 50 Eintraege, 3 Sekunden Pause. Bei 403 oder 429 bricht das Werkzeug sofort ab und wiederholt nichts. Den User-Agent kann man mit der Umgebungsvariable POLITIK_UA setzen.
#
# Behoerden ohne Wikidata: tools/politik/behoerden.py schreibt tools/politik/behoerden.json (Mitgliederlisten von BIS, NGFS, IOSCO,
# ISO 10383, UN Statistics Division, IOTA, CIAT). bauen.py bindet sie immer ein; Wikidata-Eintraege gelten je Art vor diesen.
#
# Von Hand ergaenzbar: tools/politik/ergaenzung.json, {"DEU": {"zb_unabhaengig": true}}. Weder Factbook noch Wikidata kennen die
# Unabhaengigkeit der Zentralbank; ohne Eintrag steht dazu nichts in der App.

import argparse
import datetime
import html
import json
import os
import re
import sys
import time
import unicodedata
import urllib.error
import urllib.parse
import urllib.request

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import korrekturen  # noqa: E402  (Handkorrekturen Globus Teil A)

UA = os.environ.get(
    "POLITIK_UA",
    "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/130.0 Safari/537.36",
)
PAUSE = 3
FACTBOOK = "https://raw.githubusercontent.com/factbook/factbook.json/master/"
FACTBOOK_API = "https://api.github.com/repos/factbook/factbook.json/contents/"
REGIONEN = [
    "africa", "antarctica", "australia-oceania", "central-america-n-caribbean", "central-asia", "east-n-southeast-asia", "europe",
    "middle-east", "north-america", "south-america", "south-asia",
]
WIKIDATA = "https://www.wikidata.org/w/api.php"

# Factbook-Dateien tragen FIPS-Namen. Zuordnung ueber den englischen Namen der Karte; hier die Abweichungen (Dateiname ohne .json)
ALIAS = {
    "cv": "CPV", "iv": "CIV", "bm": "MMR", "tt": "TLS", "vt": "VAT", "sh": "SHN", "vq": "VIR", "we": "PSE", "br": "BRA", "as": "AUS",
    "kt": "CXR", "ck": "CCK", "fr": "FRA",
}
# Teilgebiete ohne eigenen Eintrag der Karte (stehen dort unter dem Mutterland oder gar nicht)
UEBERSPRINGEN = {"ip", "um", "bq", "bv", "cr", "dx", "ax", "jn", "pf", "pg", "sv", "tl", "gz", "we", "ee"}

MONATE = {m: i + 1 for i, m in enumerate(
    ["january", "february", "march", "april", "may", "june", "july", "august", "september", "october", "november", "december"])}


class Gesperrt(Exception):
    pass


# ------------------------------------------------------------ Abruf mit Zwischenspeicher

class Holer:
    def __init__(self, ordner):
        self.ordner = ordner
        self.zahl = 0

    def json(self, url, name, pause=PAUSE):
        pfad = os.path.join(self.ordner, name + ".json") if self.ordner else None
        if pfad and os.path.exists(pfad):
            with open(pfad, "r", encoding="utf-8") as f:
                return json.load(f)
        anfrage = urllib.request.Request(url, headers={"User-Agent": UA, "Accept": "application/json"})
        try:
            with urllib.request.urlopen(anfrage, timeout=180) as r:
                daten = json.loads(r.read().decode("utf-8", "replace"))
        except urllib.error.HTTPError as e:
            if e.code in (403, 429):
                raise Gesperrt("%s: HTTP %d, Abbruch ohne Wiederholung" % (name, e.code))
            raise
        self.zahl += 1
        if pfad:
            os.makedirs(os.path.dirname(pfad), exist_ok=True)
            with open(pfad, "w", encoding="utf-8", newline="") as f:
                json.dump(daten, f, ensure_ascii=False)
        time.sleep(pause)
        return daten


# ------------------------------------------------------------ Factbook

def sauber(s):
    if s is None:
        return ""
    s = re.sub(r"<br\s*/?>", "; ", s)
    s = re.sub(r"<[^>]+>", "", s)
    s = html.unescape(s)
    s = s.replace("�", "").replace("\xa0", " ")
    return re.sub(r"\s+", " ", s).strip()


def feld(g, *pfad):
    for k in pfad:
        if not isinstance(g, dict):
            return ""
        g = g.get(k)
    if isinstance(g, dict):
        g = g.get("text")
    return sauber(g) if isinstance(g, str) else ""


def norm(s):
    s = unicodedata.normalize("NFKD", html.unescape(s)).encode("ascii", "ignore").decode().lower()
    s = s.replace("&", "and")
    s = re.sub(r"\(.*?\)", "", s)
    s = re.sub(r"[^a-z ]", " ", s)
    s = re.sub(r"\bthe\b", "", s)
    return " ".join(s.split())


def ohne_klammer(s):
    s = re.sub(r"\s*\(.*$", "", s)
    return s.strip(" ;,")


def zahl(s):
    m = re.search(r"\d[\d,]*", s or "")
    return int(m.group(0).replace(",", "")) if m else None


def datum_amerikanisch(s):
    # "2/23/2025" oder "4/19/2024 to 6/1/2024": das letzte Datum
    ds = re.findall(r"(\d{1,2})/(\d{1,2})/(\d{4})", s or "")
    if not ds:
        return None
    m, t, j = ds[-1]
    try:
        return datetime.date(int(j), int(m), int(t)).isoformat()
    except ValueError:
        return None


def datum_text(s):
    # "19 March 2017", "March 2017", "2017" zu JJJJ-MM-TT, JJJJ-MM oder JJJJ
    s = (s or "").lower()
    m = re.search(r"(\d{1,2})\s+([a-z]+)\s+(\d{4})", s)
    if m and m.group(2) in MONATE:
        try:
            return datetime.date(int(m.group(3)), MONATE[m.group(2)], int(m.group(1))).isoformat()
        except ValueError:
            return None
    m = re.search(r"([a-z]+)\s+(\d{4})", s)
    if m and m.group(1) in MONATE:
        return "%s-%02d" % (m.group(2), MONATE[m.group(1)])
    m = re.search(r"\b(\d{4})\b", s)
    return m.group(1) if m else None


ROEMISCH = re.compile(r"^[IVXLC]+$")
TITELWOERTER = {
    "president", "prime", "minister", "chancellor", "king", "queen", "emperor", "emir", "amir", "sultan", "premier", "chairman",
    "chairwoman", "chairperson", "general", "supreme", "leader", "chief", "executive", "prince", "grand", "duke", "governor-general",
    "federal", "vice", "of", "the", "and", "state", "head", "co-prince", "captain", "colonel", "lieutenant", "marshal", "sheikh",
    "secretary", "first", "paramount", "ruler", "monarch", "regent", "captains", "high", "commissioner", "sovereign", "grand",
    "taoiseach", "chancellor", "bundespraesident", "premier", "council", "confederation", "swiss", "transitional", "interim",
    "acting", "national", "defense", "general-secretary", "party", "communist", "central", "committee", "chairman", "people's",
    "republic", "islamic", "democratic",
}


def gross_klein(token, roemisch_lassen=False):
    teile = token.split("-")
    aus = []
    for t in teile:
        if len(t) >= 2 and t.isupper() and not (roemisch_lassen and ROEMISCH.match(t)):
            t = t[0] + t[1:].lower()
        aus.append(t)
    return "-".join(aus)


def hat_grossschrift(token):
    return any(len(t) >= 2 and t.isupper() for t in re.sub(r"[^A-Za-z\-']", "", token).split("-"))


def amtsperson(text):
    # "President Frank-Walter STEINMEIER (since 19 March 2017)" -> Amt, Name, seit
    seg = re.split(r";", text)[0].strip()
    seit = None
    m = re.search(r"\((?:since|elected|appointed|assumed office)[^)]*?(\d[^)]*)\)", seg, re.I)
    if m:
        seit = datum_text(m.group(0))
    seg = re.sub(r"\([^)]*\)", "", seg).strip()
    if not seg or seg.lower().startswith("none"):
        return None
    tokens = seg.split()
    i = next((k for k, t in enumerate(tokens) if hat_grossschrift(t) and t.lower().strip(",") not in TITELWOERTER), None)
    if i is None:
        return {"n": seg, **({"s": seit} if seit else {})} if len(tokens) >= 2 else None
    j = i
    # Ein Komma beendet den Titel ("President, Presidential Council, Mohammed al-MANFI")
    while j > 0 and tokens[j - 1].lower().strip(",") not in TITELWOERTER and tokens[j - 1][:1].isupper() and not tokens[j - 1].endswith(","):
        j -= 1
    titel = " ".join(tokens[:j]).strip(" ,")
    rest = tokens[j:]
    # Roemische Zahlen (Charles III) bleiben nur am Ende hinter einem Namen
    name = " ".join(gross_klein(t, roemisch_lassen=(k == len(rest) - 1 and len(rest) > 1 and k > i - j)) for k, t in enumerate(rest)).strip(" ,")
    if not name:
        return None
    aus = {"n": name}
    if titel:
        aus["a"] = titel
    if seit:
        aus["s"] = seit
    return aus


def plausibel(p):
    # Freitext des Factbooks (Erklaerungen, Vertretungen, Amtsketten) ist kein Name: solche Eintraege entfallen
    if not p:
        return None
    n, t = p["n"], p.get("a", "")
    woerter = n.split()
    if not 2 <= len(woerter) <= 6 and not (len(woerter) == 1 and p.get("a")):
        return None
    if re.search(r"[(),]| is | represented | of Denmark", n) or len(t) > 60 or len(t.split()) > 7:
        return None
    if any(w.lower() in ("minister", "president", "prime", "chairman", "leader") for w in woerter):
        return None
    if t.lower().endswith((" and", " for", " of")) or any(w[:1].islower() and w not in ("of", "the", "and", "for", "in") for w in t.split()):
        return None
    if p.get("a", "").lower().endswith(" general") or p.get("a", "").lower().startswith(("overall", "chairperson of the")):
        return None
    return p


def staatsform(t):
    erste = re.sub(r"\s+", " ", re.sub(r"\([^)]*\)", "", t.split(";")[0])).strip(" ,").lower()
    if not erste or erste.startswith("none"):
        return None
    bund = "federal" in erste
    if "territory" in erste or "political union with" in erste:
        de, en = "Abhängiges Gebiet", "Dependent territory"
    elif "dictatorship" in erste and "communist" not in erste or "authoritarian" in erste:
        de, en = "Autoritäres Regime", "Authoritarian regime"
    elif "absolute monarchy" in erste or "absolute" in erste and "monarchy" in erste:
        de, en = "Absolute Monarchie", "Absolute monarchy"
    elif "monarchies" in erste:
        de, en = "Föderation von Monarchien", "Federation of monarchies"
        bund = False
    elif "monarchy" in erste or "monarchic" in erste:
        de, en = "Konstitutionelle Monarchie", "Constitutional monarchy"
    elif "emirate" in erste:
        de, en = "Emirat", "Emirate"
    elif "sultanate" in erste:
        de, en = "Sultanat", "Sultanate"
    elif "theocra" in erste:
        de, en = "Theokratische Republik", "Theocratic republic"
    elif "communist" in erste or "one-party" in erste or "single-party" in erste:
        de, en = "Einparteienstaat", "One-party state"
    elif "military" in erste or "junta" in erste:
        de, en = "Militärregierung", "Military government"
    elif "semi-presidential" in erste or "semipresidential" in erste:
        de, en = "Halbpräsidentielle Republik", "Semi-presidential republic"
    elif "presidential" in erste and "republic" in erste:
        de, en = "Präsidialrepublik", "Presidential republic"
    elif "parliamentary" in erste and "republic" in erste:
        de, en = "Parlamentarische Republik", "Parliamentary republic"
    elif "republic" in erste:
        de, en = "Republik", "Republic"
    elif "presidential-parliamentary" in erste:
        de, en = "Gemischtes Regierungssystem", "Mixed presidential-parliamentary system"
    elif "limited democracy" in erste:
        de, en = "Eingeschränkte Demokratie", "Limited democracy"
    elif "parliamentary democra" in erste:
        de, en = "Parlamentarische Demokratie", "Parliamentary democracy"
    elif "federation" in erste or "federal" in erste:
        de, en = "Bundesstaat", "Federation"
        bund = False
    elif "transition" in erste:
        de, en = "Übergangsregierung", "Transitional government"
    else:
        return None
    if bund:
        de += ", Bundesstaat"
        en += ", federal"
    return {"de": de, "en": en}


def parteien_aus(text, sitze_gesamt):
    aus = []
    # Getrennt durch Semikolon oder durch Komma nach einer Sitzzahl ("Kuomintang (KMT) 52, Democratic ...")
    for teil in re.split(r";|(?<=\d)\s*,\s+(?=[A-Za-z])", text or ""):
        teil = teil.strip()
        m = re.match(r"^(.*?)\s*\((\d[\d,]*)\)\s*$", teil) or re.match(r"^(.*?)\s+(\d[\d,]*)$", teil)
        if not m:
            continue
        name = m.group(1).strip(" ,")
        n = int(m.group(2).replace(",", ""))
        if not name or n <= 0 or re.match(r"^(other|others|independents?|vacan|non-?partisan|unaffiliated|none)", name, re.I):
            continue
        aus.append({"n": name, "s": n})
    if not aus or (sitze_gesamt and sum(p["s"] for p in aus) > sitze_gesamt):
        return []
    return sorted(aus, key=lambda p: -p["s"])


def kammer(g):
    name = ohne_klammer(feld(g, "chamber name"))
    s = zahl(feld(g, "number of seats"))
    if not name or not s:
        return None
    return {
        "n": name, "s": s, "parteien": parteien_aus(feld(g, "parties elected and seats per party"), s),
        "wahl": datum_amerikanisch(feld(g, "most recent election date")), "naechste": feld(g, "expected date of next election"),
    }


def gericht(text):
    t = text
    while True:
        neu = re.sub(r"\([^()]*\)", "", t)
        if neu == t:
            break
        t = neu
    t = t.split(";")[0]
    t = re.split(r"\s+or\s+", t)[0]
    t = re.sub(r"\s+", " ", t).strip(" ,")
    return t if 3 <= len(t) <= 80 else None


def naechste_wahlen(g, kammern, heute):
    kandidaten = []
    for k in kammern:
        d = datum_text(k["naechste"])
        if d:
            kandidaten.append((d, {"de": "Parlamentswahl", "en": "Parliamentary election"}))
    if not kammern:
        d = datum_text(feld(g, "Legislative branch", "expected date of next election"))
        if d:
            kandidaten.append((d, {"de": "Parlamentswahl", "en": "Parliamentary election"}))
    exe = feld(g, "Executive branch", "expected date of next election")
    m = re.search(r"president:\s*([A-Za-z]*\s*\d{4})", exe, re.I)
    if m and datum_text(m.group(1)):
        kandidaten.append((datum_text(m.group(1)), {"de": "Präsidentschaftswahl", "en": "Presidential election"}))
    jetzt = heute[:7]
    zukunft = [(d, n) for d, n in kandidaten if d[:7] >= jetzt and len(d) >= 4]
    if not zukunft:
        return None
    # Parlamentswahl vor Praesidentschaftswahl (in Parlamentsdemokratien waehlt das Volk nur das Parlament)
    parl = [x for x in zukunft if x[1]["en"] == "Parliamentary election"]
    d, n = sorted(parl or zukunft, key=lambda x: x[0])[0]
    return {"n": n, "d": d}


AMT_DE = {
    "president": "Präsident", "prime minister": "Premierminister", "king": "König", "queen": "Königin", "premier": "Premier",
    "chancellor": "Bundeskanzler", "chief executive": "Regierungschef", "chief minister": "Chief Minister", "amir": "Emir",
    "emir": "Emir", "prince": "Fürst", "co-prince": "Kofürst", "emperor": "Kaiser", "grand duke": "Großherzog",
    "supreme leader": "Oberster Führer", "sultan": "Sultan", "vice president": "Vizepräsident", "taoiseach": "Taoiseach",
    "minister of state": "Staatsminister", "commissioner": "Kommissar", "president of the swiss confederation": "Bundespräsident",
    "president of territorial council": "Präsident des Territorialrats", "sultan and prime minister": "Sultan und Premierminister",
    "king sultan": "König", "taliban leader": "Anführer der Taliban", "president, presidential council": "Präsident des Präsidialrats",
}
AMT_VOR = {"interim": "Interims", "acting": "Amtierender", "transitional": "Übergangs", "transition": "Übergangs", "caretaker": "Geschäftsführender"}


def amt_text(en):
    # Amtstitel deutsch und englisch; Unbekanntes bleibt englisch. Abgeschnittenes ("President of the") wird gekuerzt.
    en = re.sub(r"\s+(of|of the|and|for)$", "", en.strip())
    k = en.lower()
    de = AMT_DE.get(k)
    if de is None:
        teile = k.split(" ", 1)
        if len(teile) == 2 and teile[0] in AMT_VOR and teile[1] in AMT_DE:
            vor, rest = AMT_VOR[teile[0]], AMT_DE[teile[1]]
            de = vor + rest.lower() if vor.endswith("s") and vor != "Amtierender" else vor + " " + rest
    return {"de": de or en, "en": en}


def land_aus_factbook(daten, heute):
    g = daten.get("Government", {}) if isinstance(daten, dict) else {}
    e = {}
    f = staatsform(feld(g, "Government type"))
    if f:
        e["f"] = f
    for schluessel, ziel in (("chief of state", "o"), ("head of government", "r")):
        p = plausibel(amtsperson(feld(g, "Executive branch", schluessel)))
        if p:
            if p.get("a"):
                p["a"] = amt_text(p["a"])
            e[ziel] = p
    unter, ober = g.get("Legislative branch - lower chamber"), g.get("Legislative branch - upper chamber")
    kammern = []
    p = {}
    if unter or ober:
        for gk, art in ((unter, "u"), (ober, "o")):
            k = kammer(gk) if gk else None
            if k:
                k["t"] = art
                kammern.append(k)
        n = ohne_klammer(feld(g, "Legislative branch", "legislature name"))
        if n and len(kammern) > 1:
            p["n"] = n
    else:
        k = {
            "n": ohne_klammer(feld(g, "Legislative branch", "legislature name") or feld(g, "Legislative branch", "chamber name")),
            "s": zahl(feld(g, "Legislative branch", "number of seats")),
            "parteien": [], "wahl": datum_amerikanisch(feld(g, "Legislative branch", "most recent election date")),
            "naechste": feld(g, "Legislative branch", "expected date of next election"), "t": "",
        }
        k["parteien"] = parteien_aus(feld(g, "Legislative branch", "parties elected and seats per party"), k["s"])
        if k["n"] and k["s"]:
            kammern.append(k)
    if kammern:
        p["k"] = [dict([("n", k["n"]), ("s", k["s"])] + ([("t", k["t"])] if k["t"] else [])) for k in kammern]
        # Sitzverteilung der ersten Kammer mit Parteien (Unterhaus zuerst)
        for k in kammern:
            if k["parteien"]:
                p["pk"] = k["n"]
                p["m"] = k["parteien"][:14]
                if k["wahl"]:
                    p["pd"] = k["wahl"]
                break
        e["p"] = p
    gr = gericht(feld(g, "Judicial branch", "highest court(s)"))
    if gr:
        e["g"] = gr
    w = naechste_wahlen(g, kammern, heute)
    if w:
        e["w"] = w
    return e


def factbook_laden(holer, karte):
    # karte: ISO alpha-3 -> englischer Name der Karte
    index = {}
    for a3, n in karte.items():
        index.setdefault(norm(n), a3)
    ausgabe = {}
    nicht_zugeordnet = []
    for region in REGIONEN:
        liste = holer.json(FACTBOOK_API + region, "fb-liste-" + region, pause=1)
        for x in liste:
            if not x["name"].endswith(".json"):
                continue
            code = x["name"][:-5]
            if code in UEBERSPRINGEN:
                continue
            daten = holer.json(FACTBOOK + region + "/" + x["name"], "fb/" + region + "__" + code, pause=0.3)
            cn = daten.get("Government", {}).get("Country name", {})
            namen = [sauber(v.get("text", "")) for k, v in cn.items() if k in ("conventional short form", "conventional long form") and isinstance(v, dict)]
            a3 = ALIAS.get(code) or next((index[norm(n)] for n in namen if n and norm(n) in index), None)
            if a3 is None:
                nicht_zugeordnet.append(code)
                continue
            ausgabe.setdefault(a3, daten)
    return ausgabe, nicht_zugeordnet


# ------------------------------------------------------------ Wikidata (Action API)

# Klassen (Q-Nummern, bei Wikidata ueber die Suche nach der englischen Bezeichnung ermittelt) je Art von Behoerde
KLASSEN = {
    "fm": ["Q15711797"], "wm": ["Q1241288"], "fa": ["Q105062392"], "bo": ["Q11691"], "wb": ["Q1465684"], "st": ["Q573607"], "rh": ["Q43306178"],
}
# Klassen, deren Nummer das Werkzeug zur Laufzeit sucht (Beschreibung muss nach Klasse aussehen); die Wahl steht im Protokoll
KLASSEN_SUCHE = {
    "wa": ["securities regulator", "securities commission", "securities and exchange commission"],
    "sa": ["statistical office", "national statistical office", "national statistical institute", "statistics agency"],
}
KLASSEN_BESCHREIBUNG = re.compile(r"^(type of|government agenc|government bodies|governmental|independent governmental|public body|national agenc)", re.I)
SOUVERAEN = "Q3624078"
MAX_JE_ART = {"bo": 3}
MAX_SEITEN = 8
KATEGORIEN = ("zb", "fm", "wm", "fa", "wa", "bo", "wb", "st", "sa", "rh")


def wd(holer, name, **p):
    p["format"] = "json"
    return holer.json(WIKIDATA + "?" + urllib.parse.urlencode(p), "wd/" + name)


def wd_suche(holer, name, abfrage, max_seiten):
    treffer = []
    for seite in range(max_seiten):
        r = wd(holer, "%s-%d" % (name, seite), action="query", list="search", srsearch=abfrage, srlimit=50, sroffset=seite * 50, srnamespace=0)
        t = [x["title"] for x in r.get("query", {}).get("search", [])]
        treffer += t
        if len(t) < 50:
            break
    return treffer


def wd_entitaeten(holer, name, ids, props, stapel):
    aus = {}
    for i in range(0, len(ids), stapel):
        teil = ids[i:i + stapel]
        r = wd(holer, "%s-%d" % (name, i // stapel), action="wbgetentities", ids="|".join(teil), props=props, languages="de|en")
        aus.update(r.get("entities", {}))
    return aus


def aussagen(e, p):
    return [s for s in e.get("claims", {}).get(p, []) if s.get("rank") != "deprecated" and s.get("mainsnak", {}).get("snaktype") == "value"]


def wert_id(s):
    return s["mainsnak"]["datavalue"]["value"].get("id")


def wert_text(s):
    v = s["mainsnak"]["datavalue"]["value"]
    return v.get("text") if isinstance(v, dict) else v


def qual_zeit(s, q):
    for x in s.get("qualifiers", {}).get(q, []):
        t = x.get("datavalue", {}).get("value", {}).get("time")
        if t:
            return t.lstrip("+")[:10]
    return ""


def hat_ende(s):
    return bool(s.get("qualifiers", {}).get("P582"))


def etikett(e):
    l = e.get("labels", {})
    de, en = l.get("de", {}).get("value"), l.get("en", {}).get("value")
    if not de and not en:
        return None
    return {"de": de or en, "en": en or de}


def kurz_text(t):
    if t is None:
        return None
    return t["de"] if t["de"] == t["en"] else t


def wikidata_laden(holer, heute):
    roh = {}
    # Staaten
    ids = wd_suche(holer, "staaten", "haswbstatement:P31=" + SOUVERAEN, 6)
    laender = wd_entitaeten(holer, "staat", ids, "claims", 10)
    q2a3 = {}
    for q, e in laender.items():
        c = aussagen(e, "P298")
        if c and not e.get("claims", {}).get("P576"):
            q2a3[q] = wert_text(c[0])
    roh["laender"] = {q: laender[q] for q in q2a3}
    roh["q2a3"] = q2a3
    # Klassen mit gesuchter Nummer
    klassen = {k: list(v) for k, v in KLASSEN.items()}
    for kat, labels in KLASSEN_SUCHE.items():
        for lab in labels:
            r = wd(holer, "klasse-%s-%s" % (kat, re.sub(r"\W", "_", lab)), action="wbsearchentities", search=lab, language="en", type="item", limit=6)
            for x in r.get("search", []):
                if KLASSEN_BESCHREIBUNG.match(x.get("description", "")) and x["id"] not in klassen.setdefault(kat, []):
                    klassen[kat].append(x["id"])
                    print("Klasse %s: %s (%s)" % (kat, x["id"], x.get("description", "")[:60]))
                    break
    roh["klassen"] = klassen
    # Kandidaten der Behoerden
    kandidaten = {}
    for kat, qs in klassen.items():
        for q in qs:
            for t in wd_suche(holer, "klasse-%s" % q, "haswbstatement:P31=" + q, MAX_SEITEN):
                kandidaten.setdefault(t, set()).add(kat)
    for q, e in laender.items():
        for s in aussagen(e, "P1304"):
            kandidaten.setdefault(wert_id(s), set()).add("zb")
    ents = wd_entitaeten(holer, "behoerde", sorted(kandidaten), "labels|claims|sitelinks", 50)
    roh["behoerden"] = {q: ents[q] for q in ents if q in kandidaten}
    roh["kategorien"] = {q: sorted(v) for q, v in kandidaten.items()}
    # Namen der Amtsinhaber, Aemter und Leitungen
    benoetigt = set()
    for q, e in laender.items():
        for p, amt in (("P35", "P1906"), ("P6", "P1313")):
            for s in aussagen(e, p) + aussagen(e, amt):
                if wert_id(s):
                    benoetigt.add(wert_id(s))
    for q, e in ents.items():
        for p in ("P488", "P1037"):
            for s in aussagen(e, p):
                if wert_id(s):
                    benoetigt.add(wert_id(s))
    roh["namen"] = wd_entitaeten(holer, "namen", sorted(benoetigt), "labels", 50)
    return roh


def wikidata_auswerten(roh, heute):
    q2a3 = roh["q2a3"]
    namen = {q: etikett(e) for q, e in roh["namen"].items()}
    heute_tag = heute
    amt = {}
    for q, e in roh["laender"].items():
        a3 = q2a3[q]
        for p, ap, ziel in (("P35", "P1906", "o"), ("P6", "P1313", "r")):
            kand = []
            for s in aussagen(e, p):
                if hat_ende(s):
                    continue
                start = qual_zeit(s, "P580")
                if start and start > heute_tag:
                    continue
                n = namen.get(wert_id(s))
                if n:
                    kand.append((start, n))
            if not kand:
                continue
            kand.sort(key=lambda x: x[0], reverse=True)
            behalten = kand[:2] if a3 in ("AND", "SMR") else kand[:1]
            if len(behalten) == 1:
                name = behalten[0][1]
            else:
                name = {"de": " / ".join(b[1]["de"] for b in behalten), "en": " / ".join(b[1]["en"] for b in behalten)}
            a = {"n": kurz_text(name)}
            ao = aussagen(e, ap)
            if ao and namen.get(wert_id(ao[0])):
                a["a"] = kurz_text(namen[wert_id(ao[0])])
            if behalten[0][0]:
                a["s"] = behalten[0][0]
            amt.setdefault(a3, {})[ziel] = a
    # Behoerden
    kat = roh["kategorien"]
    je = {}
    for q, e in roh["behoerden"].items():
        if e.get("claims", {}).get("P576") or not etikett(e):
            continue
        land = None
        jur = False
        for s in aussagen(e, "P1001"):
            if wert_id(s) in q2a3:
                land, jur = q2a3[wert_id(s)], True
        if land is None:
            for s in aussagen(e, "P17"):
                if wert_id(s) in q2a3:
                    land = q2a3[wert_id(s)]
                    break
        if land is None:
            continue
        for k in kat.get(q, []):
            if k == "zb" and q not in {wert_id(s) for qq, le in roh["laender"].items() if q2a3[qq] == land for s in aussagen(le, "P1304")}:
                continue
            je.setdefault((land, k), []).append({"q": q, "e": e, "jur": jur, "sl": len(e.get("sitelinks", {}))})
    behoerden = {}
    for (a3, k), liste in je.items():
        # Staatliche Stellen des Landes (Zustaendigkeit = Land) vor regionalen, dann nach Zahl der Sprachfassungen
        liste.sort(key=lambda c: (not c["jur"], -c["sl"], c["q"]))
        for c in liste[:MAX_JE_ART.get(k, 1)]:
            e = c["e"]
            b = {"k": k, "n": kurz_text(etikett(e))}
            nat = [wert_text(s) for s in aussagen(e, "P1448") if wert_text(s) not in (etikett(e)["de"], etikett(e)["en"])]
            if nat:
                b["x"] = nat[0]
            kurz = [wert_text(s) for s in aussagen(e, "P1813") if len(wert_text(s) or "") <= 12]
            if kurz:
                b["c"] = kurz[0]
            webs = sorted([wert_text(s) for s in aussagen(e, "P856")], key=lambda u: (not u.startswith("https://"), len(u)))
            for u in webs:
                u = "https://" + u[len("http://"):] if u.startswith("http://") else u
                if re.match(r"^https://[^\s/]+\.[^\s/]+", u):
                    b["u"] = u
                    break
            for p in ("P488", "P1037"):
                lead = [namen.get(wert_id(s)) for s in aussagen(e, p) if not hat_ende(s) and namen.get(wert_id(s))]
                if lead:
                    b["l"] = kurz_text(lead[0])
                    break
            behoerden.setdefault(a3, []).append(b)
    for a3 in behoerden:
        behoerden[a3].sort(key=lambda b: KATEGORIEN.index(b["k"]))
    return amt, behoerden


# ------------------------------------------------------------ Zusammenbau

def behoerden_mischen(wikidata, listen):
    # Je Land und Art gilt Wikidata; Arten, die Wikidata nicht kennt, kommen aus den Mitgliederlisten (behoerden.json).
    aus = {a3: list(liste) for a3, liste in wikidata.items()}
    for a3, liste in listen.items():
        have = {b["k"] for b in aus.get(a3, [])}
        neu = [b for b in liste if b["k"] not in have]
        if neu:
            aus[a3] = sorted(aus.get(a3, []) + neu, key=lambda b: KATEGORIEN.index(b["k"]))
    return aus


def baue(factbook, wikidata, ergaenzung, heute, listen=None):
    ausgabe = {}
    amt, behoerden = wikidata if wikidata else ({}, {})
    behoerden = behoerden_mischen(behoerden, listen or {})
    for a3 in sorted(set(factbook) | set(amt) | set(behoerden)):
        e = land_aus_factbook(factbook[a3], heute) if a3 in factbook else {}
        for ziel, a in amt.get(a3, {}).items():
            e[ziel] = a
        if a3 in behoerden:
            liste = behoerden[a3]
            for b in liste:
                if b["k"] == "zb" and a3 in ergaenzung and "zb_unabhaengig" in ergaenzung[a3]:
                    b["i"] = 1 if ergaenzung[a3]["zb_unabhaengig"] else 0
            e["b"] = liste
        if e:
            ausgabe[a3] = e
    return ausgabe


# ------------------------------------------------------------ Ablauf

def repo():
    return os.path.normpath(os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", ".."))


def karten_namen():
    with open(os.path.join(repo(), "app", "src", "main", "assets", "globus", "laender.json"), "r", encoding="utf-8") as f:
        d = json.load(f)
    aus = {}
    for c in d["c"]:
        aus.setdefault(c[1], c[3])
    return aus


def behoerden_laden():
    pfad = os.path.join(repo(), "tools", "politik", "behoerden.json")
    if not os.path.exists(pfad):
        return {}, []
    with open(pfad, "r", encoding="utf-8") as f:
        d = json.load(f)
    return d.get("l", {}), d.get("q", [])


def schreiben(pfad, inhalt):
    os.makedirs(os.path.dirname(pfad), exist_ok=True)
    with open(pfad, "w", encoding="utf-8", newline="") as f:
        f.write(inhalt)


def selbsttest():
    fb = {
        "Government": {
            "Country name": {"conventional short form": {"text": "Germany"}},
            "Government type": {"text": "federal parliamentary republic"},
            "Executive branch": {
                "chief of state": {"text": "President Frank-Walter STEINMEIER (since 19 March 2017)"},
                "head of government": {"text": "Chancellor Friedrich MERZ (since 6 May 2025)"},
                "expected date of next election": {"text": "<em>president: </em>February 2027"},
            },
            "Legislative branch": {"legislature name": {"text": "Federal Parliament"}},
            "Legislative branch - lower chamber": {
                "chamber name": {"text": "German Bundestag (Deutscher Bundestag)"}, "number of seats": {"text": "630 (all directly elected)"},
                "most recent election date": {"text": "2/23/2025"},
                "parties elected and seats per party": {"text": "Christian Democratic Union (CDU) (164); Alternative for Germany (AfD) (152); Other (1)"},
                "expected date of next election": {"text": "February 2029"},
            },
            "Legislative branch - upper chamber": {"chamber name": {"text": "Federal Council (Bundesrat)"}, "number of seats": {"text": "69 (all appointed)"}},
            "Judicial branch": {"highest court(s)": {"text": "Federal Court of Justice (court consists of 127 judges); Federal Constitutional Court or Bundesverfassungsgericht"}},
        }
    }
    e = land_aus_factbook(fb, "2026-11-14")
    assert e["f"] == {"de": "Parlamentarische Republik, Bundesstaat", "en": "Parliamentary republic, federal"}, e["f"]
    assert e["o"] == {"n": "Frank-Walter Steinmeier", "a": {"de": "Präsident", "en": "President"}, "s": "2017-03-19"}, e["o"]
    assert e["r"] == {"n": "Friedrich Merz", "a": {"de": "Bundeskanzler", "en": "Chancellor"}, "s": "2025-05-06"}, e["r"]
    assert amt_text("Interim Prime Minister") == {"de": "Interimspremierminister", "en": "Interim Prime Minister"}
    assert amt_text("Acting President")["de"] == "Amtierender Präsident"
    assert amt_text("President of the") == {"de": "Präsident", "en": "President"}
    assert parteien_aus("Kuomintang (KMT) 52, Democratic Progressive Party (DPP) 51, Taiwan People's Party (TPP) 8, independent 2", 113) == [
        {"n": "Kuomintang (KMT)", "s": 52}, {"n": "Democratic Progressive Party (DPP)", "s": 51}, {"n": "Taiwan People's Party (TPP)", "s": 8}]
    assert e["p"]["n"] == "Federal Parliament" and [k["n"] for k in e["p"]["k"]] == ["German Bundestag", "Federal Council"], e["p"]
    assert e["p"]["pk"] == "German Bundestag" and e["p"]["pd"] == "2025-02-23", e["p"]
    assert e["p"]["m"] == [{"n": "Christian Democratic Union (CDU)", "s": 164}, {"n": "Alternative for Germany (AfD)", "s": 152}], e["p"]["m"]
    assert e["g"] == "Federal Court of Justice", e["g"]
    assert e["w"]["d"] == "2029-02" and e["w"]["n"]["en"] == "Parliamentary election", e["w"]
    assert amtsperson("King CHARLES III (since 8 September 2022)") == {"n": "Charles III", "a": "King", "s": "2022-09-08"}
    assert amtsperson("President of the Swiss Confederation Guy PARMELIN (since 1 January 2026)") == {
        "n": "Guy Parmelin", "a": "President of the Swiss Confederation", "s": "2026-01-01"}
    assert amtsperson("Supreme Leader Ali Hoseini-KHAMENEI (since 4 June 1989)")["n"] == "Ali Hoseini-Khamenei"
    assert parteien_aus("SPD 23; CDU 17; other 2", 69) == [{"n": "SPD", "s": 23}, {"n": "CDU", "s": 17}]
    assert parteien_aus("A (50); B (60)", 100) == []

    # Wikidata: kleine Beispielantwort
    def st(wert, **q):
        s = {"rank": "normal", "mainsnak": {"snaktype": "value", "datavalue": {"value": wert}}}
        if q:
            s["qualifiers"] = q
        return s
    def zeit(t):
        return [{"datavalue": {"value": {"time": t}}}]
    def lab(de, en):
        return {"de": {"value": de}, "en": {"value": en}}
    roh = {
        "q2a3": {"Q183": "DEU"},
        "laender": {"Q183": {"claims": {
            "P35": [st({"id": "Q1"}, P580=zeit("+2012-03-18T00:00:00Z"), P582=zeit("+2017-03-18T00:00:00Z")), st({"id": "Q2"}, P580=zeit("+2017-03-19T00:00:00Z"))],
            "P6": [st({"id": "Q3"}, P580=zeit("+2025-05-06T00:00:00Z"))],
            "P1906": [st({"id": "Q4"})], "P1304": [st({"id": "Q60"})]}}},
        "namen": {"Q1": {"labels": lab("Alt", "Alt")}, "Q2": {"labels": lab("Neu", "Neu")}, "Q3": {"labels": lab("Kanzler", "Kanzler")},
                  "Q4": {"labels": lab("Bundespräsident", "President")}, "Q70": {"labels": lab("Joachim Nagel", "Joachim Nagel")}},
        "kategorien": {"Q60": ["zb"], "Q61": ["fa"]},
        "behoerden": {
            "Q60": {"labels": lab("Deutsche Bundesbank", "Deutsche Bundesbank"), "sitelinks": {"a": 1, "b": 2}, "claims": {
                "P17": [st({"id": "Q183"})], "P856": [st("http://www.bundesbank.de")], "P1813": [st({"text": "BBk", "language": "de"})],
                "P488": [st({"id": "Q70"})]}},
            "Q61": {"labels": lab("BaFin", "BaFin"), "sitelinks": {"a": 1}, "claims": {"P17": [st({"id": "Q183"})]}},
        },
    }
    amt, beh = wikidata_auswerten(roh, "2026-11-14")
    assert amt["DEU"]["o"] == {"n": "Neu", "a": {"de": "Bundespräsident", "en": "President"}, "s": "2017-03-19"}, amt
    assert amt["DEU"]["r"]["n"] == "Kanzler"
    zb = beh["DEU"][0]
    assert zb["k"] == "zb" and zb["u"] == "https://www.bundesbank.de" and zb["c"] == "BBk" and zb["l"] == "Joachim Nagel", zb
    aus = baue({"DEU": fb}, (amt, beh), {"DEU": {"zb_unabhaengig": True}}, "2026-11-14")
    assert aus["DEU"]["b"][0]["i"] == 1 and aus["DEU"]["o"]["n"] == "Neu" and aus["DEU"]["f"]["de"].startswith("Parlamentarische")
    # Behoerden aus den Listen: Wikidata gilt je Art zuerst
    wd = {"DEU": [{"k": "zb", "n": "Wikidata-Bank"}]}
    gem = behoerden_mischen(wd, {"DEU": [{"k": "zb", "n": "Liste"}, {"k": "bo", "n": "Boerse"}], "USA": [{"k": "wa", "n": "SEC"}]})
    assert [b["n"] for b in gem["DEU"]] == ["Wikidata-Bank", "Boerse"] and gem["USA"][0]["n"] == "SEC", gem
    assert baue({"DEU": fb}, None, {}, "2026-11-14", {"DEU": [{"k": "wa", "n": "X"}]})["DEU"]["b"][0]["n"] == "X"
    print("Selbsttest bestanden")


def nur_behoerden():
    # Bestehende politik.json laden, Behoerden aus behoerden.json einsetzen (Wikidata-Eintraege der Datei gelten je Art zuerst)
    pfad = os.path.join(repo(), "app", "src", "main", "assets", "globus", "politik.json")
    with open(pfad, "r", encoding="utf-8") as f:
        d = json.load(f)
    listen, qb = behoerden_laden()
    karte = karten_namen()
    # Behoerden aus frueheren Laeufen dieses Werkzeugs gelten nicht als Wikidata: nur mit Wikidata in der Quelle bleiben sie
    alt = {a3: e["b"] for a3, e in d["l"].items() if e.get("b")} if "Wikidata" in d["quelle"] else {}
    neu = behoerden_mischen(alt, listen)
    for a3, liste in neu.items():
        if a3 in karte or a3 in d["l"]:
            d["l"].setdefault(a3, {})["b"] = liste
    d["stand"] = datetime.date.today().isoformat()
    basis = d["quelle"].split(", BIS")[0]
    d["quelle"] = basis + (", " + ", ".join(q["n"] for q in qb) if qb else "")
    if qb:
        d["q"] = qb
    inhalt = json.dumps(d, ensure_ascii=False, separators=(",", ":")) + "\n"
    for teil in (os.path.join("app", "src", "main", "assets", "globus"), os.path.join("daten", "globus")):
        schreiben(os.path.join(repo(), teil, "politik.json"), inhalt)
    print("Behoerden eingesetzt: %d Laender" % len(neu))


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--roh")
    ap.add_argument("--ohne-wikidata", action="store_true")
    ap.add_argument("--selbsttest", action="store_true")
    ap.add_argument("--force", action="store_true")
    ap.add_argument("--nur-behoerden", action="store_true")
    a = ap.parse_args()
    if a.selbsttest:
        selbsttest()
        return
    if a.nur_behoerden:
        nur_behoerden()
        return
    heute = datetime.date.today().isoformat()
    karte = karten_namen()
    holer = Holer(a.roh)
    try:
        factbook, offen = factbook_laden(holer, karte)
    except Gesperrt as e:
        print(str(e), file=sys.stderr)
        sys.exit(2)
    print("Factbook: %d Laender, nicht zugeordnet: %s" % (len(factbook), " ".join(sorted(offen))))
    print("Ohne Factbook-Eintrag: %s" % " ".join(sorted(set(karte) - set(factbook))))
    wikidata = None
    if not a.ohne_wikidata:
        try:
            roh = wikidata_laden(holer, heute)
            wikidata = wikidata_auswerten(roh, heute)
        except Gesperrt as e:
            print(str(e) + " (Wikidata ausgelassen, Amtsinhaber nur aus dem Factbook)", file=sys.stderr)
    ergaenzung = {}
    pfad_e = os.path.join(repo(), "tools", "politik", "ergaenzung.json")
    if os.path.exists(pfad_e):
        with open(pfad_e, "r", encoding="utf-8") as f:
            ergaenzung = json.load(f)
    listen, qb = behoerden_laden()
    ausgabe = baue(factbook, wikidata, ergaenzung, heute, listen)
    ausgabe = {k: v for k, v in ausgabe.items() if k in karte}
    print("Laender mit Daten: %d von %d" % (len(ausgabe), len(karte)))
    if len(ausgabe) < 100 and not a.force:
        print("Zu wenige Laender, nichts geschrieben (--force erzwingt).", file=sys.stderr)
        sys.exit(3)
    quelle = "CIA World Factbook (public domain)" + ("" if wikidata is None else ", Wikidata (CC0 1.0)")
    if qb:
        quelle += ", " + ", ".join(q["n"] for q in qb)
    datei = {"v": 1, "stand": heute, "quelle": quelle, "l": ausgabe}
    if qb:
        datei["q"] = qb
    korrekturen.anwenden("politik.json", datei)
    inhalt = json.dumps(datei, ensure_ascii=False, separators=(",", ":")) + "\n"
    for teil in (os.path.join("app", "src", "main", "assets", "globus"), os.path.join("daten", "globus")):
        schreiben(os.path.join(repo(), teil, "politik.json"), inhalt)
    print("geschrieben, Abrufe: %d" % holer.zahl)


if __name__ == "__main__":
    main()
