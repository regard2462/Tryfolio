# Helpers for institutionen.py: close gaps in the exchange system per country from further open sources.
# Everything is read from the cache, fetches are done by institutionen.py (holen).
#
#   ci    Chinn-Ito index of capital account openness (Chinn and Ito 2006, data free with source attribution) -> access for foreigners
#   mic   ISO 10383, legal entity of the exchange (LEGAL ENTITY NAME) -> operator
#   iana  IANA time zone database (public domain), standard time -> time zone for territories without a capital in the Factbook
#   eu    EU Regulations 236/2012 (short selling) and 909/2014 (settlement), reuse of the legal texts under EU Decision 2011/833
#         -> short selling and settlement of the EU and EEA states

import csv
import io
import re

import boersenliste

# Member states of the EU (the regulations apply directly)
EU_STAATEN = {
    "AUT", "BEL", "BGR", "HRV", "CYP", "CZE", "DNK", "EST", "FIN", "FRA", "DEU", "GRC", "HUN", "IRL", "ITA", "LVA", "LTU", "LUX",
    "MLT", "NLD", "POL", "PRT", "ROU", "SVK", "SVN", "ESP", "SWE",
}

LS_EU = {
    "de": "Erlaubt, ungedeckt verboten, Meldung ab 0,1 % und öffentlich ab 0,5 % (EU-Regel)",
    "en": "Allowed, naked short selling banned, reporting from 0.1% and public from 0.5% (EU rule)",
}


def eu_regeln(a3):
    # (short selling text, settlement days) or None; settlement T+2 according to Article 5(2) of Regulation 909/2014
    if a3 in EU_STAATEN:
        return dict(LS_EU), 2
    return None


# ------------------------------------------------------------ Chinn-Ito

def chinn_ito(xls_bytes):
    # {a3: (ka_open 0 to 1, year)} newest value per country
    import xlrd
    blatt = xlrd.open_workbook(file_contents=xls_bytes).sheet_by_index(0)
    kopf = [str(blatt.cell_value(0, c)) for c in range(blatt.ncols)]
    ic, iy, iv = kopf.index("ccode"), kopf.index("year"), kopf.index("ka_open")
    aus = {}
    for r in range(1, blatt.nrows):
        a3, w = blatt.cell_value(r, ic), blatt.cell_value(r, iv)
        if not isinstance(w, float):
            continue
        j = int(blatt.cell_value(r, iy))
        if a3 not in aus or j > aus[a3][1]:
            aus[a3] = (float(w), j)
    return aus


def zugang_aus_index(w, j):
    # Rough classification: 1 open, from 0.4 with restrictions, below that capital controls. The index value is in the text.
    zahl_de = ("%.2f" % w).replace(".", ",")
    zahl_en = "%.2f" % w
    if w >= 0.99:
        return "o", {"de": "Kapitalverkehr frei (Chinn-Ito %s, %d)" % (zahl_de, j), "en": "Capital flows free (Chinn-Ito %s, %d)" % (zahl_en, j)}
    if w >= 0.4:
        return "b", {"de": "Kapitalverkehr teils beschränkt (Chinn-Ito %s, %d)" % (zahl_de, j),
                     "en": "Capital flows partly restricted (Chinn-Ito %s, %d)" % (zahl_en, j)}
    return "k", {"de": "Kapitalverkehr stark beschränkt (Chinn-Ito %s, %d)" % (zahl_de, j),
                 "en": "Capital flows heavily restricted (Chinn-Ito %s, %d)" % (zahl_en, j)}


# ------------------------------------------------------------ ISO 10383

RECHTSFORM = re.compile(
    r"\b(plc|ltd|limited|s a|sa|ag|inc|incorporated|jsc|pjsc|ojsc|llc|gmbh|co|company|corporation|corp|se|nv|bv|sarl|s r l|"
    r"as|a s|ab|oyj|asa|bhd|berhad|tbk|pt|the|of)\b")


def _kern(s):
    return re.sub(r"\s+", " ", RECHTSFORM.sub(" ", boersenliste.norm(s))).strip()


def _schoen(name):
    # CAPITAL LETTERS of the list into normal spelling, legal forms and short words as in behoerden.py
    klein = {"of", "the", "and", "de", "du", "des", "la", "le", "di", "del", "da", "do", "dos", "y", "e", "der", "und", "for", "in", "on"}
    gross = {"LLC", "JSC", "PJSC", "OJSC", "SA", "AG", "NV", "BV", "AB", "AS", "ASA", "OYJ", "SE", "II", "III", "IV", "ICE", "CME", "CBOE", "TMX", "SIX",
             "NSE", "BSE", "S.A.", "S.A", "S.R.L.", "LTD.", "USA", "UK", "BRVM", "BVMAC", "ECSE", "OTC", "BM&F"}
    teile = []
    for i, w in enumerate(name.split()):
        if w.upper() != w:
            teile.append(w)
        elif w in gross:
            teile.append(w)
        elif w.lower() in klein and i > 0:
            teile.append(w.lower())
        elif w in ("LTD", "LTD."):
            teile.append("Ltd")
        elif w in ("INC", "INC."):
            teile.append("Inc")
        elif w == "PLC":
            teile.append("Plc")
        else:
            teile.append(w[:1] + w[1:].lower())
    return " ".join(teile)


def mic_index(csv_text, a2_zu_a3):
    zeilen = list(csv.DictReader(io.StringIO(csv_text.lstrip("﻿"))))
    je = {}
    for r in zeilen:
        if r["OPRT/SGMT"] != "OPRT" or r["STATUS"] != "ACTIVE" or r["MARKET CATEGORY CODE"] not in ("RMKT", "NSPD"):
            continue
        a3 = a2_zu_a3.get(r["ISO COUNTRY CODE (ISO 3166)"].strip().lower())
        if a3 and r["LEGAL ENTITY NAME"].strip():
            je.setdefault(a3, []).append(r)
    return je


def _woerter(s):
    return {w for w in _kern(s).split() if len(w) > 3}


def mic_betreiber(index, a3, name):
    # Legal entity of the exchange, only if the exchange can be assigned unambiguously to a MIC row (name contains each other),
    # the legal entity shares at least one word of the exchange name and differs from the name of the exchange; otherwise None
    kn = _kern(name)
    if not kn:
        return None
    for r in index.get(a3, []):
        km = _kern(re.sub(r" - ALL MARKETS$", "", r["MARKET NAME-INSTITUTION DESCRIPTION"]))
        if not km or not (kn in km or km in kn):
            continue
        rechts = " ".join(r["LEGAL ENTITY NAME"].split())
        kr = _kern(rechts)
        if kr and (kr == kn or kr in kn or kn in kr) and len(kr) >= 0.6 * len(kn):
            return None
        if not (_woerter(rechts) & _woerter(name)):
            return None
        return _schoen(rechts)
    return None


# ------------------------------------------------------------ IANA time zones

def iana_standardzeit(zone_text, zone_name):
    # Standard time offset from the last "Zone" line (without continuation line with date), e.g. 8:00 -> "UTC+8"
    # The last line of the zone is the current one; daylight saving time is controlled by the rules, the offset is standard time.
    zeilen = zone_text.splitlines()
    for i, z in enumerate(zeilen):
        if re.match(r"Zone\s+" + re.escape(zone_name) + r"\s", z):
            j = i
            letzte = z
            while j + 1 < len(zeilen) and re.match(r"\s+[-\d]", zeilen[j + 1]):
                j += 1
                letzte = zeilen[j]
            teile = re.sub(r"#.*", "", letzte).split()
            # Line of the zone: Zone Name STDOFF RULES FORMAT [UNTIL]; continuation lines: STDOFF RULES FORMAT [UNTIL]
            ab = 2 if teile[0] == "Zone" else 0
            m = re.match(r"(-?)(\d+)(?::(\d+))?", teile[ab])
            if not m:
                return None
            vz = "-" if m.group(1) else "+"
            h = int(m.group(2))
            mi = int(m.group(3) or 0)
            return "UTC%s%d%s" % (vz, h, (":%02d" % mi) if mi else "")
    return None


def iana_laender(zone_tab):
    # {a2: [zones]}
    aus = {}
    for z in zone_tab.splitlines():
        if z.startswith("#") or not z.strip():
            continue
        t = z.split("\t")
        if len(t) >= 3:
            aus.setdefault(t[0].lower(), []).append(t[2])
    return aus


# ------------------------------------------------------------ Trading hours and operators by hand with evidence

def beleg_geprueft(eintrag, cache_text):
    # eintrag["beleg"] = [file, regular expression]; the cache file must contain the expression
    datei, muster = eintrag["beleg"]
    text = cache_text(datei)
    if text is None:
        return False
    text = re.sub(r"<(script|style)[^>]*>.*?</\1>", " ", text, flags=re.S)
    text = re.sub(r"<[^>]+>", " ", text)
    text = re.sub(r"\s+", " ", text)
    return re.search(muster, text) is not None


ZONEN = {"HKG": "Asia/Hong_Kong", "MAC": "Asia/Macau", "PSE": "Asia/Gaza"}


def fuellen(a3, b, kontext):
    # Fills empty fields of the exchange system b (dict with q). kontext: ci, mic, tz, seed, evidenz (function), no field is overwritten.
    q = b.setdefault("q", {})
    gesetzt = []
    eu = eu_regeln(a3)
    if eu and "ls" not in b and kontext["eu_beleg"]:
        b["ls"], q["ls"] = eu[0], "eu"
        gesetzt.append("ls")
    if eu and "a" not in b and kontext["abwicklung_beleg"]:
        b["a"], q["a"] = eu[1], "esma"
        gesetzt.append("a")
    if "az" not in b and a3 in kontext["ci"]:
        b["az"], b["at"] = zugang_aus_index(*kontext["ci"][a3])
        q["az"] = "ci"
        gesetzt.append("az")
    if "o" not in b and "rg" not in b:
        o = mic_betreiber(kontext["mic"], a3, b["n"])
        if o:
            b["o"], q["o"] = o, "mic"
            gesetzt.append("o")
    if "o" not in b and "rg" not in b and a3 in kontext["gruppe"]:
        b["o"], q["o"] = kontext["gruppe"][a3], "wp"
        gesetzt.append("o")
    if "tz" not in b and a3 in kontext["tz"]:
        b["tz"], q["tz"] = kontext["tz"][a3], "iana"
        gesetzt.append("tz")
    for e in kontext["seed"].get(a3, []):
        f = e["f"]
        if f not in b and kontext["evidenz"](e):
            b[f] = e["w"]
            q[f] = e["q"]
            gesetzt.append(f)
    return gesetzt


def gruppen(wiki):
    # wiki: result of boersenliste.wiki_boersen. {a3: group} only if the column "Group" of the main exchange names a different name
    aus = {}
    for a3, liste in wiki.items():
        r = boersenliste.haupt(liste)
        if r and r.get("g") and boersenliste.norm(r["g"]) != boersenliste.norm(r["n"]):
            aus[a3] = r["g"]
    return aus
