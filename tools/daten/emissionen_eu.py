#!/usr/bin/env python3
# Direct emissions per listed company from the EU Emissions Trading System (EU ETS), the result is the file
# app/src/main/assets/firmen/emissionen-eu.json.
#
#   python tools/daten/emissionen_eu.py [ziel.json] [arbeitsordner]
#
# The source is the Union Registry of the European Commission (climate.ec.europa.eu, without account, without key):
#   - verified_emissions_JJJJ_en.xlsx: verified emissions per installation, aircraft operator and shipping company since 2008
#   - policy_ets_registry_operators_ets_en.xlsx: account holder (operator) per installation
# Reuse according to Decision 2011/833/EU and CC BY 4.0 (https://commission.europa.eu/legal-notice_en).
# The raw files end up in the working folder (default: temporary) and are not checked in.
#
# The operator is not the owner: installations are assigned to a company if the name of the operator starts with the
# name of the company in the app's catalog (subsidiaries such as "RWE Power AG", "Holcim (Deutschland) GmbH"). The registry
# does not know ownership shares, an installation counts fully. Assignment only with an unambiguous match. Great Britain (UK ETS since
# 2021) is left out so that the series shows a uniform area.
#
# The registry names no location of the installation (the contact address is the operator's seat), therefore the city stays empty;
# the name of the installation in the registry usually includes the place.
#
# File: {format, gebiet: "EU", stand, jahr0, jahre, firmen: [{y: [ticker in the catalog], n: name, e: [t per year from jahr0],
#         z: [number of installations per year], s: [[installation, country, city, t in the last year, t previous year, t year before], ...]}]}
import datetime
import json
import os
import re
import sys
import tempfile
import time
import unicodedata
import urllib.request
import xml.etree.ElementTree as ET
import zipfile

SEITE = "https://climate.ec.europa.eu/eu-action/eu-emissions-trading-system-eu-ets/union-registry_en"
KENNUNG = {"User-Agent": "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/130.0 Safari/537.36"}
JAHRE = 10
# Below this annual total (tonnes CO2e) a company is dropped from the file (as for the US facilities)
MINDEST = 25000
NS = "{http://schemas.openxmlformats.org/spreadsheetml/2006/main}"

# Legal forms and suffixes at the end of the catalog name
FORMEN = {
    "THE", "GROUP", "COMPANY", "COMPANIES", "CO", "CORP", "CORPORATION", "INC", "INCORPORATED", "LLC", "LP", "LTD", "LIMITED",
    "PLC", "HOLDINGS", "HOLDING", "SA", "NV", "AG", "SE", "NA", "AB", "ASA", "OYJ", "SPA", "SAB", "BV", "GMBH", "KG", "KGAA",
    "AKTIENGESELLSCHAFT", "SAS", "SARL", "DAC", "AS", "OY",
}

# Short single-word brands (up to six letters) whose operators in other countries trade under the brand name (BASF
# Antwerpen). All other short single words count only in the country of the company, so that "Orion Engineered Carbons" does not
# fall to Orion (Finland) and "Roehm GmbH" not to Rohm (Japan). Longer single words apply everywhere.
WELT = {
    "BASF", "SHELL", "HOLCIM", "ARCELORMITTAL", "LINDE", "YARA", "ENEL", "ENGIE", "ENI", "DOW", "REPSOL", "OMV", "BP", "EON",
    "RWE", "NESTE", "UPM", "IBERDROLA", "SIEMENS", "BAYER", "DSM", "LUFTHANSA", "RYANAIR", "EASYJET", "AIRBUS", "BOREALIS",
    "TOTALENERGIES", "TOTAL", "BASELL", "HEIDELBERG", "AIR", "SAINT", "KGHM", "NESTLE", "CRH", "STORA", "BOLIDEN", "OUTOKUMPU", "SSAB", "VOESTALPINE",
    "THYSSENKRUPP", "SALZGITTER", "TATA", "NORSK", "ENDESA", "NATURGY", "ORLEN", "PKN", "ENI", "SNAM", "CEZ", "MOL", "EDF",
    "EDP", "VATTENFALL", "UNIPER", "ORSTED", "VERBUND", "FORTUM", "ELECTRABEL", "LAFARGE", "CEMEX", "BUZZI", "SIKA",
}

# Further names under which operators appear in the registries (ticker in the catalog -> names)
ANDERE = {
    "LHA.DE": ["Deutsche Lufthansa"],
    "TTE.PA": ["Total", "Total Energies"],
    "HOLN.SW": ["Lafarge", "LafargeHolcim"],
    "HEI.DE": ["HeidelbergCement", "Heidelberg Cement"],
    "EOAN.DE": ["E ON", "EON"],
    "ENGI.PA": ["GDF Suez", "Electrabel"],
    "MT.AS": ["Arcelor Mittal", "Arcelor"],
    "AF.PA": ["Air France"],
    "IAG.L": ["British Airways", "Iberia", "Vueling", "Aer Lingus"],
    "BP.L": ["BP"],
    "LYB": ["Basell", "LyondellBasell"],
    "ENI.MI": ["EniPower", "Versalis"],
    "BZU.MI": ["Dyckerhoff"],
    "NHY.OL": ["Hydro Aluminium", "Hydro Aluminum"],
}

# Brands that are in the catalog but whose names are too generic as operators (result of the spot check)
SPERRE = {"NEXT", "SEA", "BLOCK", "SAGE", "ORION", "BALL", "VISA", "FLEX", "ARM", "TOTO", "SHARP", "CANON", "ISS", "FORD", "HERA", "NEL", "HELLA", "MASCO", "ACCOR"}


# Names that prove nothing as the beginning of an operator name (Continental Resources, Olympus Energy, Douglas County). Only the
# full name including legal form counts, not the name with any suffix.
GENERISCH = {"CONTINENTAL", "OLYMPUS", "DOUGLAS", "LUCID", "COMPASS", "COOPER", "SOUTHERN", "CORNING", "UNITED", "AMERICAN", "NATIONAL", "GENERAL", "FIRST", "PACIFIC", "ATLANTIC", "CENTRAL", "WESTERN", "NORTHERN", "EASTERN", "ENERGY", "STANDARD", "UNIVERSAL", "GLOBAL", "ROYAL", "OLD DOMINION", "BROOKFIELD"}


def holen(url):
    for versuch in range(4):
        try:
            req = urllib.request.Request(url, headers=KENNUNG)
            return urllib.request.urlopen(req, timeout=300).read()
        except Exception:  # noqa: BLE001
            if versuch == 3:
                raise
            time.sleep(5 * (versuch + 1))


def quellen(ordner):
    # Latest file of verified emissions and the operator list from the page of the Union Registry
    html = holen(SEITE).decode("utf-8", "replace")
    links = re.findall(r'href="(/document/download/[^"]*filename=([^"]*))"', html)
    ver = sorted(((int(re.search(r"verified_emissions_(\d{4})", f).group(1)), l) for l, f in links if re.search(r"verified_emissions_\d{4}", f)))
    ops = [l for l, f in links if f.startswith("policy_ets_registry_operators")]
    if not ver or not ops:
        raise SystemExit("Dateien auf der Seite des Unionsregisters nicht gefunden")
    os.makedirs(ordner, exist_ok=True)
    aus = {}
    for name, link in (("ver.xlsx", ver[-1][1]), ("ops.xlsx", ops[0])):
        pfad = os.path.join(ordner, name)
        if not os.path.exists(pfad):
            open(pfad, "wb").write(holen("https://climate.ec.europa.eu" + link.replace("&amp;", "&")))
            time.sleep(1)
        aus[name] = pfad
    return ver[-1][0], aus["ver.xlsx"], aus["ops.xlsx"]


def blatt_zeilen(pfad, blatt):
    # Rows of a worksheet (name of the sheet, case-insensitive) as {column: text}; standard library only
    z = zipfile.ZipFile(pfad)
    ss = []
    if "xl/sharedStrings.xml" in z.namelist():
        for si in ET.fromstring(z.read("xl/sharedStrings.xml")):
            ss.append("".join(t.text or "" for t in si.iter(NS + "t")))
    wb = ET.fromstring(z.read("xl/workbook.xml"))
    rel = ET.fromstring(z.read("xl/_rels/workbook.xml.rels"))
    ziele = {r.get("Id"): r.get("Target") for r in rel}
    rid = None
    for s in wb.iter(NS + "sheet"):
        if blatt is None or s.get("name").lower() == blatt:
            rid = s.get("{http://schemas.openxmlformats.org/officeDocument/2006/relationships}id")
            break
    ziel = ziele[rid].lstrip("/")
    with z.open(ziel if ziel.startswith("xl/") else "xl/" + ziel) as f:
        for _, el in ET.iterparse(f):
            if el.tag != NS + "row":
                continue
            r = {}
            for c in el.findall(NS + "c"):
                spalte = re.match(r"[A-Z]+", c.get("r")).group()
                v = c.find(NS + "v")
                t = c.get("t")
                if t == "inlineStr":
                    wert = "".join(x.text or "" for x in c.iter(NS + "t"))
                elif v is None:
                    continue
                elif t == "s":
                    wert = ss[int(v.text)]
                else:
                    wert = v.text
                r[spalte] = wert
            el.clear()
            yield r


def worte(name):
    n = unicodedata.normalize("NFKD", name or "").encode("ascii", "ignore").decode().upper()
    n = re.sub(r"\([^)]*\)", " ", n).replace("&", " AND ")
    n = re.sub(r"(?<![A-Z0-9])([A-Z])\.(?=[A-Z]\b|\s|$)", r"\1", n)
    n = n.replace(".", "").replace("'", "")
    return [x for x in re.split(r"[^A-Z0-9]+", n) if x]


def stamm(name):
    w = worte(name)
    if len(w) > 1 and w[0] == "THE":
        w = w[1:]
    while len(w) > 1 and w[-1] in FORMEN:
        w.pop()
    return w


def katalog(pfad):
    # Stem (word list) -> {ticker, name, country}; identical stems of several rows (share classes) stay together
    k = json.load(open(pfad, encoding="utf-8"))
    aus = {}
    for a in k["aktien"]:
        namen = [a["n"]] + ANDERE.get(a["s"], [])
        for i, n in enumerate(namen):
            st = tuple(stamm(n))
            if not st or "".join(st) in SPERRE or len("".join(st)) < (2 if "".join(st) in WELT else 3):
                continue
            w = worte(n)
            if len(w) > 1 and w[0] == "THE":
                w = w[1:]
            # A name from which suffixes such as "Company" or "Group" were stripped only counts as a whole
            tol = len(w) == len(st) and " ".join(st) not in GENERISCH
            e = aus.setdefault(st, {"y": [], "n": a["n"], "c": a.get("c", ""), "tol": tol})
            if a["s"] not in e["y"]:
                e["y"].append(a["s"])
    return aus


def praefixe(kat):
    # All proper beginnings of longer catalog stems (Siemens before Siemens Energy)
    tabelle = {}
    for st in kat:
        for m in range(1, len(st)):
            tabelle[st[:m]] = True
    return tabelle


def zuordnen(holder, land, kat, tabelle):
    # Catalog entry for the operator's name or None. The longest matching stem word wins. A stem that is the beginning of a
    # longer catalog stem (Siemens, Siemens Energy) counts only for names without further suffix.
    w = worte(holder)
    if len(w) > 1 and w[0] == "THE":
        w = w[1:]
    best = None
    for n in range(len(w), 0, -1):
        st = tuple(w[:n])
        e = kat.get(st)
        if e is None:
            continue
        rest = w[n:]
        nur_formen = all(x in FORMEN or x in ZUSATZ_LAND for x in rest)
        if not nur_formen and (tabelle.get(st) or not e["tol"]):  # Beginning of a longer catalog stem
            continue
        if n == 1 and len(st[0]) < 7 and st[0] not in WELT and land != e["c"]:
            continue
        best = e
        break
    return best


# Country and place suffixes that do not form a company name of their own
ZUSATZ_LAND = {
    "DEUTSCHLAND", "GERMANY", "OSTERREICH", "AUSTRIA", "NEDERLAND", "NETHERLANDS", "BELGIUM", "BELGIE", "BELGIQUE", "FRANCE", "ITALIA",
    "ITALY", "ESPANA", "SPAIN", "POLSKA", "POLAND", "SVERIGE", "SWEDEN", "SUOMI", "FINLAND", "DANMARK", "DENMARK", "NORGE", "NORWAY",
    "IRELAND", "PORTUGAL", "HELLAS", "GREECE", "EUROPE", "EUROPA", "INTERNATIONAL", "CZECH", "SLOVAKIA", "HUNGARY", "ROMANIA",
    "BULGARIA", "CROATIA", "SLOVENIA", "LUXEMBOURG", "SWISS", "SUISSE", "SCHWEIZ", "UK", "USA", "US",
}


def zahl(x):
    try:
        return float(x)
    except (TypeError, ValueError):
        return 0.0


def main():
    ziel = sys.argv[1] if len(sys.argv) > 1 else "app/src/main/assets/firmen/emissionen-eu.json"
    ordner = sys.argv[2] if len(sys.argv) > 2 else os.path.join(tempfile.gettempdir(), "ets_roh")
    letzt, ver_pfad, ops_pfad = quellen(ordner)
    kat = katalog("app/src/main/assets/katalog.json")
    tabelle = praefixe(kat)
    betreiber = {}
    for i, r in enumerate(blatt_zeilen(ops_pfad, None)):
        if i and r.get("D") and r.get("E") and r.get("A"):
            betreiber[(r["D"], r["E"])] = r["A"].strip()
    jahr0 = letzt - JAHRE + 1
    spalten = {}
    firmen = {}
    nicht = {}
    for i, r in enumerate(blatt_zeilen(ver_pfad, "data")):
        if i == 1:
            for sp, name in r.items():
                m = re.fullmatch(r"VERIFIED_EMISSIONS_(\d{4})", name)
                if m and jahr0 <= int(m.group(1)) <= letzt:
                    spalten[int(m.group(1))] = sp
            if len(spalten) != JAHRE:
                raise SystemExit("Spalten der geprueften Emissionen nicht gefunden")
        if i < 2:
            continue
        land = r.get("A", "")
        if land == "GB" or not land:
            continue
        reihe = [zahl(r.get(spalten[j])) for j in range(jahr0, letzt + 1)]
        if max(reihe) <= 0:
            continue
        art = r.get("CG", "")
        halter = betreiber.get((land, r.get("D"))) if art == "OPERATOR HOLDING ACCOUNT" else None
        if halter is None:
            halter = r.get("B", "")
        e = zuordnen(halter, land, kat, tabelle)
        gewicht = sum(reihe)
        if e is None:
            nicht[halter] = nicht.get(halter, 0) + gewicht
            continue
        f = firmen.setdefault(tuple(e["y"]), {"n": e["n"], "e": [0.0] * JAHRE, "z": [0] * JAHRE, "s": [], "halter": {}})
        for j, t in enumerate(reihe):
            if t > 0:
                f["e"][j] += t
                f["z"][j] += 1
        f["halter"][halter] = f["halter"].get(halter, 0) + gewicht
        if max(reihe[-3:]) > 0:
            name = re.sub(r"\s+", " ", (r.get("C") or r.get("B") or "")).strip()
            if art != "OPERATOR HOLDING ACCOUNT" or not name:
                name = halter
            f["s"].append([name[:60], land, "", round(reihe[-1]), round(reihe[-2]), round(reihe[-3])])
    aus = []
    for y, f in firmen.items():
        if max(f["e"]) < MINDEST:
            continue
        f["s"].sort(key=lambda s: max(s[3:]), reverse=True)
        aus.append({"y": list(y), "n": f["n"], "e": [round(x) for x in f["e"]], "z": f["z"], "s": f["s"][:6]})
    aus.sort(key=lambda x: max(x["e"]), reverse=True)
    json.dump({"format": 1, "gebiet": "EU", "stand": datetime.date.today().isoformat(), "jahr0": jahr0, "jahre": JAHRE, "firmen": aus},
              open(ziel, "w", encoding="utf-8"), ensure_ascii=False, separators=(",", ":"))
    print(len(aus), "Firmen, letztes Jahr", letzt)
    if os.environ.get("ETS_PRUEFEN"):
        for f in aus[:int(os.environ["ETS_PRUEFEN"])]:
            h = sorted(firmen[tuple(f["y"])]["halter"].items(), key=lambda x: -x[1])[:4]
            print(f["n"], f["y"], f["e"][-1], "|", "; ".join(f"{a} ({b/1e6:.1f})" for a, b in h))
        print("--- groesste Betreiber ohne Treffer")
        for a, b in sorted(nicht.items(), key=lambda x: -x[1])[:int(os.environ.get("ETS_NICHT", "60"))]:
            print(f"{b/1e6:7.1f} Mio t  {a}")


if __name__ == "__main__":
    main()
