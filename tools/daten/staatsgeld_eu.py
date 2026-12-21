#!/usr/bin/env python3
# Grants and payments of the European Commission per listed company, the result is the file
# app/src/main/assets/firmen/staatsgeld-eu.json.
#
#   python tools/daten/staatsgeld_eu.py [ziel.json] [arbeitsordner]
#
# The source is the Financial Transparency System of the European Commission (without account, without key): per year an
# Excel file with the recipients of funds from the EU budget, title "JJJJ_FTS_dataset_en.xlsx" under
#   https://ec.europa.eu/budget/financial-transparency-system/download/
# Directory of the files: https://data.europa.eu/data/datasets/fts (license CC BY 4.0). The raw files (about 15 MB each, packed)
# end up in the working folder (default: temporary) and are not checked in.
#
# Counted is the contractually committed amount per recipient ("Beneficiary's contracted amount (EUR)") by the year of the
# commitment. Only types of funding according to the column "Type of contract" count (grants, contribution agreements, prizes, financial
# instruments, aid without repayment). The Commission's procurements (consulting, events, buildings, IT) are missing: they
# are already in TED as contract awards.
#
# Assignment as for the emissions (emissionen_eu.py, zuordnen): the recipient's name must begin with the name of the company in the
# app's catalog and may then only carry legal forms and country suffixes. Assignment only with an unambiguous match.
# Universities, institutes and associations are dropped because they are not in the catalog.
#
# File: {format, gebiet: "EU", stand, jahr0, jahre, firmen: [{y: [ticker in the catalog], n: name, f: [euros per year from jahr0],
#         p: [[programme, euros in the last year], ...]}]}
import datetime
import json
import os
import re
import shutil
import sys
import tempfile
import time
import urllib.error
import urllib.request

from emissionen_eu import KENNUNG, katalog, praefixe, zuordnen, blatt_zeilen

SEITE = "https://ec.europa.eu/budget/financial-transparency-system/download/"
JAHRE = 5
# Below this amount (euros) in every year a company is dropped from the file
MINDEST = 100000

# Parts of the column "Type of contract" that mark a grant
FOERDERUNG = ("grant", "contribution", "non-repayable", "financial instr", "prize", "subsid", "loan", "guarantee", "equity", "donation")

# Countries in the head word of the column "Beneficiary country" (name or code) to ISO-2, so that short single words apply only in the country of the
# company (see zuordnen); unknown countries remain empty and then count only for long names
LAENDER = {
    "AT": "AT", "AUSTRIA": "AT", "BE": "BE", "BELGIUM": "BE", "BG": "BG", "BULGARIA": "BG", "CY": "CY", "CYPRUS": "CY",
    "CZ": "CZ", "CZECHIA": "CZ", "CZECH REPUBLIC": "CZ", "DE": "DE", "GERMANY": "DE", "DK": "DK", "DENMARK": "DK",
    "EE": "EE", "ESTONIA": "EE", "ES": "ES", "SPAIN": "ES", "FI": "FI", "FINLAND": "FI", "FR": "FR", "FRANCE": "FR",
    "GR": "GR", "EL": "GR", "GREECE": "GR", "HR": "HR", "CROATIA": "HR", "HU": "HU", "HUNGARY": "HU", "IE": "IE",
    "IRELAND": "IE", "IT": "IT", "ITALY": "IT", "LT": "LT", "LITHUANIA": "LT", "LU": "LU", "LUXEMBOURG": "LU",
    "LV": "LV", "LATVIA": "LV", "MT": "MT", "MALTA": "MT", "NL": "NL", "NETHERLANDS": "NL", "PL": "PL", "POLAND": "PL",
    "PT": "PT", "PORTUGAL": "PT", "RO": "RO", "ROMANIA": "RO", "SE": "SE", "SWEDEN": "SE", "SI": "SI", "SLOVENIA": "SI",
    "SK": "SK", "SLOVAKIA": "SK", "NO": "NO", "NORWAY": "NO", "CH": "CH", "SWITZERLAND": "CH", "GB": "GB",
    "UNITED KINGDOM": "GB", "UK": "GB", "US": "US", "UNITED STATES": "US", "USA": "US",
}


def laden(jahr, ordner):
    # File of one year into the working folder; None if the Commission does not have it (yet)
    pfad = os.path.join(ordner, f"{jahr}_FTS_dataset_en.xlsx")
    if os.path.exists(pfad):
        return pfad
    for versuch in range(4):
        try:
            req = urllib.request.Request(SEITE + os.path.basename(pfad), headers=KENNUNG)
            with urllib.request.urlopen(req, timeout=300) as r, open(pfad + ".teil", "wb") as f:
                shutil.copyfileobj(r, f)
            os.replace(pfad + ".teil", pfad)
            time.sleep(1)
            return pfad
        except urllib.error.HTTPError as e:
            if e.code == 404:
                return None
            if versuch == 3:
                raise
        except Exception:  # noqa: BLE001
            if versuch == 3:
                raise
        time.sleep(5 * (versuch + 1))


def spalten(kopf):
    # Column letters according to the header rows of the file
    z = {}
    for sp, t in kopf.items():
        n = re.sub(r"\s+", " ", re.sub(r"[^a-z0-9()+ ]", " ", t.lower())).strip()
        if n == "year":
            z["jahr"] = sp
        elif n == "name of beneficiary":
            z["name"] = sp
        elif n == "beneficiary country":
            z["land"] = sp
        elif n.startswith("beneficiary") and "contracted amount (eur)" in n and "estimated" not in n:
            z["betrag"] = sp
        elif n == "expense type":
            z["art"] = sp
        elif n.startswith("type of contract"):
            z["vertrag"] = sp
        elif n == "programme name":
            z["programm"] = sp
        elif n == "budget line name":
            z["linie"] = sp
    fehlt = [k for k in ("jahr", "name", "betrag", "art") if k not in z]
    if fehlt:
        raise SystemExit("Spalten nicht gefunden: " + ", ".join(fehlt) + " in " + json.dumps(kopf, ensure_ascii=False)[:600])
    return z


def zahl(x):
    try:
        return float(x)
    except (TypeError, ValueError):
        return 0.0


def main():
    ziel = sys.argv[1] if len(sys.argv) > 1 else "app/src/main/assets/firmen/staatsgeld-eu.json"
    ordner = sys.argv[2] if len(sys.argv) > 2 else os.path.join(tempfile.gettempdir(), "fts_roh")
    os.makedirs(ordner, exist_ok=True)
    heute = datetime.date.today()
    dateien = []
    for j in range(heute.year, heute.year - JAHRE - 1, -1):
        p = laden(j, ordner)
        if p:
            dateien.append((j, p))
    if not dateien:
        raise SystemExit("Keine Datei des Financial Transparency System gefunden")
    letzt = max(j for j, _ in dateien)
    jahr0 = letzt - JAHRE + 1
    kat = katalog("app/src/main/assets/katalog.json")
    tabelle = praefixe(kat)
    firmen = {}
    nicht = {}
    gezaehlt = 0
    for _, pfad in dateien:
        z = None
        for i, r in enumerate(blatt_zeilen(pfad, None)):
            if i == 0:
                z = spalten(r)
                continue
            name = (r.get(z["name"]) or "").strip()
            if not name:
                continue
            if "vertrag" in z:
                vertrag = (r.get(z["vertrag"]) or "").lower()
                if not any(k in vertrag for k in FOERDERUNG):
                    continue
            elif "procure" in (r.get(z["art"]) or "").lower():
                continue
            try:
                jahr = int(float(r.get(z["jahr"]) or 0))
            except ValueError:
                continue
            if not jahr0 <= jahr <= letzt:
                continue
            betrag = zahl(r.get(z["betrag"]))
            if betrag == 0:
                continue
            land = LAENDER.get((r.get(z.get("land", "")) or "").strip().upper(), "")
            # Bilingual names appear as "NAME EN*NAME FR"; each part counts
            e = None
            for teil in name.split("*"):
                e = zuordnen(teil, land, kat, tabelle)
                if e is not None:
                    break
            if e is None:
                nicht[name] = nicht.get(name, 0) + max(betrag, 0)
                continue
            f = firmen.setdefault(tuple(e["y"]), {"n": e["n"], "f": [0.0] * JAHRE, "p": {}, "halter": {}})
            f["f"][jahr - jahr0] += betrag
            f["halter"][name] = f["halter"].get(name, 0) + max(betrag, 0)
            if jahr == letzt:
                prog = re.sub(r"\s+", " ", (r.get(z.get("programm", "")) or r.get(z.get("linie", "")) or "").strip())
                if prog:
                    f["p"][prog] = f["p"].get(prog, 0) + betrag
            gezaehlt += 1
    aus = []
    for y, f in firmen.items():
        reihe = [max(x, 0.0) for x in f["f"]]
        if max(reihe) < MINDEST:
            continue
        prog = sorted(((p, v) for p, v in f["p"].items() if v > 0), key=lambda x: -x[1])[:5]
        aus.append({"y": list(y), "n": f["n"], "f": [round(x) for x in reihe], "p": [[p[:80], round(v)] for p, v in prog]})
    aus.sort(key=lambda x: max(x["f"]), reverse=True)
    json.dump({"format": 1, "gebiet": "EU", "stand": heute.isoformat(), "jahr0": jahr0, "jahre": JAHRE, "firmen": aus},
              open(ziel, "w", encoding="utf-8"), ensure_ascii=False, separators=(",", ":"))
    print(len(aus), "Firmen aus", gezaehlt, "Zeilen, letztes Jahr", letzt)
    if os.environ.get("FTS_PRUEFEN"):
        for f in aus[:int(os.environ["FTS_PRUEFEN"])]:
            h = sorted(firmen[tuple(f["y"])]["halter"].items(), key=lambda x: -x[1])[:4]
            print(f["n"], f["y"], f["f"][-1], "|", "; ".join(f"{a} ({b / 1e6:.1f})" for a, b in h))
        print("--- groesste Empfaenger ohne Treffer")
        for a, b in sorted(nicht.items(), key=lambda x: -x[1])[:int(os.environ.get("FTS_NICHT", "60"))]:
            print(f"{b / 1e6:7.1f} Mio EUR  {a}")


if __name__ == "__main__":
    main()
