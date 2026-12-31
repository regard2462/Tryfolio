#!/usr/bin/env python3
# Builds etf-abstand.json (app/src/main/assets/): difference between the return of US index funds and their index per fiscal year.
#
# Source: Form N-CEN Data Sets of the SEC, one zip with tables (TSV) per quarter, since 2018 Q3:
#   https://www.sec.gov/data-research/sec-markets-data/form-n-cen-data-sets
# The SEC only serves requests with contact details in the user agent; the zips can also be downloaded in the browser.
#
# What is read:
#   SUBMISSION.tsv           ACCESSION_NUMBER, SUBMISSION_TYPE, CIK, FILING_DATE, REPORT_ENDING_PERIOD, IS_REPORT_PERIOD_LT_12MONTH
#   FUND_REPORTED_INFO.tsv   Item C.3.b: IS_INDEX, RETURN_B4_FEES_AND_EXPENSES and RETURN_AFTR_FEES_AND_EXPENSES (return of the fund
#                            minus return of the index, annualized, in percentage points, before and after the fund's costs),
#                            STDV_AFTR_FEES_AND_EXPENSES (volatility of the daily difference)
#   ETF.tsv                  the same figures for ETFs in the form of a Unit Investment Trust (ANNUAL_DIFF_...)
#   SECURITY_EXCHANGE.tsv    ticker symbol per fund
# The form does not give the name of the index. Leveraged and inverse funds (IS_MULTI_INVERSE_INDEX) and reports covering
# less than twelve months are left out. Per fund and fiscal year, the most recently submitted filing counts.
#
# The file carries, per fund with a ticker symbol, the values per year (hundredths of a percentage point) and for all index funds
# together per year the distribution of the difference after costs (also funds without a ticker).
#
# Invocation: python tools/daten/index_abstand.py <folder with the zips> [JJJJ-MM-TT date]
# Then: python tools/daten/manifest.py bauen --signieren
# Maintenance: once a year (most fiscal years end in December, the filings are in the zip of the second quarter).

import csv
import datetime
import glob
import io
import json
import os
import re
import sys
import zipfile

csv.field_size_limit(1 << 24)
MONATE = {m: i for i, m in enumerate(["JAN", "FEB", "MAR", "APR", "MAY", "JUN", "JUL", "AUG", "SEP", "OCT", "NOV", "DEC"], 1)}
# Limits of the distribution in percentage points (difference after costs); classes: below -2, -2 to -1, ... , above 1
GRENZEN = [-2.0, -1.0, -0.5, -0.25, -0.1, 0.0, 0.1, 0.25, 0.5, 1.0]
# Filings with differences beyond this limit or with more than MAX_KOSTEN points between "before" and "after costs"
# are treated as input errors (some funds enter their return instead of the difference)
MAX_ABSTAND = 15.0
MAX_KOSTEN = 5.0
KUERZEL = re.compile(r"^[A-Z]{1,5}$")


def repo():
    return os.path.normpath(os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", ".."))


def tabelle(z, name):
    treffer = [n for n in z.namelist() if n.upper().endswith(name)]
    if not treffer:
        return
    with z.open(treffer[0]) as f:
        yield from csv.DictReader(io.TextIOWrapper(f, encoding="utf-8", errors="replace"), delimiter="\t", quoting=csv.QUOTE_NONE)


def datum(s):
    # '31-DEC-2025' or '2025-12-31' -> (2025, 12, 31)
    s = (s or "").strip()
    m = re.fullmatch(r"(\d{1,2})-([A-Za-z]{3})-(\d{4})", s)
    if m and m.group(2).upper() in MONATE:
        return int(m.group(3)), MONATE[m.group(2).upper()], int(m.group(1))
    m = re.fullmatch(r"(\d{4})-(\d{2})-(\d{2})", s)
    if m:
        return int(m.group(1)), int(m.group(2)), int(m.group(3))
    return None


def zahl(s):
    try:
        v = float((s or "").strip())
    except ValueError:
        return None
    return v if v == v and abs(v) != float("inf") else None


def lesen(pfad, funde):
    """funde: key (Series ID or CIK+name) -> {"name", "kuerzel": set, "jahre": {(year, month): (submitted, before, after, stdv)}}"""
    with zipfile.ZipFile(pfad) as z:
        meldung = {}
        for r in tabelle(z, "SUBMISSION.TSV"):
            ende = datum(r.get("REPORT_ENDING_PERIOD"))
            eingereicht = datum(r.get("FILING_DATE"))
            if ende is None or eingereicht is None or not (r.get("SUBMISSION_TYPE") or "").startswith("N-CEN"):
                continue
            meldung[r["ACCESSION_NUMBER"]] = (ende, eingereicht, (r.get("IS_REPORT_PERIOD_LT_12MONTH") or "").strip().upper() == "Y", r.get("CIK", ""))
        kuerzel = {}
        for r in tabelle(z, "SECURITY_EXCHANGE.TSV"):
            t = (r.get("FUND_TICKER_SYMBOL") or "").strip().upper()
            if KUERZEL.match(t):
                kuerzel.setdefault(r["FUND_ID"], set()).add(t)

        def merken(schluessel, name, fund_id, acc, vor, nach, stdv):
            m = meldung.get(acc)
            if m is None or m[2] or nach is None or abs(nach) > MAX_ABSTAND:
                return
            if vor is not None and (abs(vor) > MAX_ABSTAND or abs(vor - nach) > MAX_KOSTEN):
                return
            f = funde.setdefault(schluessel, {"name": name, "kuerzel": set(), "jahre": {}, "neu": (0, 0, 0)})
            if m[1] >= f["neu"]:
                f["neu"] = m[1]
                f["name"] = name
                if kuerzel.get(fund_id):
                    f["kuerzel"] = set(kuerzel[fund_id])
            j = (m[0][0], m[0][1])
            alt = f["jahre"].get(j)
            if alt is None or alt[0] <= m[1]:
                f["jahre"][j] = (m[1], vor, nach, stdv)

        for r in tabelle(z, "FUND_REPORTED_INFO.TSV"):
            if (r.get("IS_INDEX") or "").strip().upper() != "Y" or (r.get("IS_MULTI_INVERSE_INDEX") or "").strip().upper() == "Y":
                continue
            acc = r["ACCESSION_NUMBER"]
            name = " ".join((r.get("FUND_NAME") or "").split())
            serie = (r.get("SERIES_ID") or "").strip().upper()
            schluessel = serie if re.fullmatch(r"S\d{9}", serie) else (meldung.get(acc, (0, 0, 0, ""))[3] + "|" + name.upper())
            merken(schluessel, name, r["FUND_ID"], acc, zahl(r.get("RETURN_B4_FEES_AND_EXPENSES")), zahl(r.get("RETURN_AFTR_FEES_AND_EXPENSES")), zahl(r.get("STDV_AFTR_FEES_AND_EXPENSES")))
        # ETFs as Unit Investment Trust: without Series ID and without fund name, FUND_ID begins with the filing; the name
        # is with the registrant, the ticker under the filing
        registrant = {r["ACCESSION_NUMBER"]: " ".join((r.get("REGISTRANT_NAME") or "").split()) for r in tabelle(z, "REGISTRANT.TSV")}
        for r in tabelle(z, "ETF.TSV"):
            acc = r["FUND_ID"].split("_")[0]
            if acc not in meldung:
                continue
            name = " ".join((r.get("FUND_NAME") or "").split()) or registrant.get(acc, "")
            serie = (r.get("SERIES_ID") or "").strip().upper()
            schluessel = serie if re.fullmatch(r"S\d{9}", serie) else ("U" + meldung[acc][3])
            if not name:
                continue
            merken(schluessel, name, r["FUND_ID"] if r["FUND_ID"] in kuerzel else acc, acc, zahl(r.get("ANNUAL_DIFF_B4_FEE_EXPENSE")), zahl(r.get("ANNUAL_DIFF_AFTER_FEE_EXPENSE")), zahl(r.get("ANNUAL_STDV_AFTER_FEE_EXPENSE")))


def klasse(v):
    for i, g in enumerate(GRENZEN):
        if v < g:
            return i
    return len(GRENZEN)


def median(werte):
    s = sorted(werte)
    n = len(s)
    return s[n // 2] if n % 2 else (s[n // 2 - 1] + s[n // 2]) / 2.0


def hundertstel(v):
    return None if v is None else int(round(v * 100))


def bauen(ordner, stand):
    funde = {}
    zips = sorted(glob.glob(os.path.join(ordner, "*ncen*.zip")))
    if not zips:
        raise SystemExit("keine Zips in " + ordner)
    for p in zips:
        lesen(p, funde)
    # Distribution per calendar year of the fiscal year end over all index funds
    je_jahr = {}
    for f in funde.values():
        for (jahr, _monat), (_e, vor, nach, _s) in f["jahre"].items():
            je_jahr.setdefault(jahr, []).append((vor, nach))
    verteilung = []
    for jahr in sorted(je_jahr):
        nach = [n for _v, n in je_jahr[jahr]]
        if len(nach) < 50:
            continue
        vor = [v for v, _n in je_jahr[jahr] if v is not None]
        k = [0] * (len(GRENZEN) + 1)
        for v in nach:
            k[klasse(v)] += 1
        verteilung.append({"j": jahr, "n": len(nach), "m": hundertstel(median(nach)), "mv": hundertstel(median(vor)) if vor else None, "k": k})
    # Funds with a ticker; a ticker belongs to the fund with the latest filing
    besitzer = {}
    for s, f in funde.items():
        for t in f["kuerzel"]:
            if t not in besitzer or funde[besitzer[t]]["neu"] < f["neu"]:
                besitzer[t] = s
    liste = []
    for s, f in funde.items():
        ts = sorted(t for t in f["kuerzel"] if besitzer.get(t) == s)
        if not ts or not f["jahre"]:
            continue
        jahre = sorted(f["jahre"])
        # One value per calendar year (if the fiscal year changed, the later report)
        je = {}
        for (jahr, monat) in jahre:
            je[jahr] = (monat,) + f["jahre"][(jahr, monat)][1:]
        ab = min(je)
        bis = max(je)
        eintrag = {
            "t": ts, "n": f["name"], "m": je[bis][0], "ab": ab,
            "v": [hundertstel(je[j][1]) if j in je else None for j in range(ab, bis + 1)],
            "a": [hundertstel(je[j][2]) if j in je else None for j in range(ab, bis + 1)],
        }
        liste.append(eintrag)
    liste.sort(key=lambda e: e["t"][0])
    aus = {
        "stand": stand,
        "quelle": "U.S. Securities and Exchange Commission, Form N-CEN Data Sets",
        "adresse": "https://www.sec.gov/data-research/sec-markets-data/form-n-cen-data-sets",
        "hinweis": "Abstand = Rendite des Fonds minus Rendite des Index im Geschaeftsjahr, Hundertstel Prozentpunkte; v vor Kosten, a nach Kosten; m Monat des Geschaeftsjahresendes; Jahr = Kalenderjahr des Geschaeftsjahresendes",
        "grenzen": [hundertstel(g) for g in GRENZEN],
        "verteilung": verteilung,
        "fonds": liste,
    }
    text = json.dumps(aus, ensure_ascii=False, separators=(",", ":"))
    ziel = os.path.join(repo(), "app", "src", "main", "assets", "etf-abstand.json")
    with open(ziel, "w", encoding="utf-8", newline="\n") as f:
        f.write(text)
    print("Zips", len(zips), "Indexfonds", len(funde), "mit Kuerzel", len(liste), "Bytes", len(text.encode("utf-8")))
    for v in verteilung:
        print(v)
    return aus


if __name__ == "__main__":
    if len(sys.argv) < 2:
        raise SystemExit(__doc__ or "Aufruf: index_abstand.py <Ordner mit den Zips> [Stand]")
    bauen(sys.argv[1], sys.argv[2] if len(sys.argv) > 2 else datetime.date.today().isoformat())
