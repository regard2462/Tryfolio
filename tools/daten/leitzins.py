#!/usr/bin/env python3
# Builds globus/leitzins.json (app/src/main/assets/): central bank policy rate per country, monthly series and latest rate moves.
#
# Source: Bank for International Settlements (BIS), Central bank policy rates (dataset WS_CBPOL),
#   https://data.bis.org/topics/CBPOL
# Use according to https://data.bis.org/help/legal: free if the BIS is named as the source.
#
# Two CSV files of the BIS interface are read (columns FREQ,REF_AREA,TIME_PERIOD,OBS_VALUE):
#   monthly values  https://stats.bis.org/api/v2/data/dataflow/BIS/WS_CBPOL/1.0/M?detail=dataonly&format=csv
#   daily values    https://stats.bis.org/api/v2/data/dataflow/BIS/WS_CBPOL/1.0/D?detail=dataonly&format=csv
# The monthly series is per country from the first month as a run list [value, months, value, months, ...] in thousandths of a
# percent (null: no value). The latest rate moves come from the daily values: day, rate before, rate after.
#
# Invocation:
#   python tools/daten/leitzins.py holen <Ordner>            load both files (cbpol_m.csv, cbpol_d.csv)
#   python tools/daten/leitzins.py bauen <Ordner> [Stand]    build the file from the folder
# Then: python tools/daten/manifest.py bauen --signieren
# Maintenance: once a year is enough; the app fetches newer values per country itself.

import csv
import datetime
import json
import math
import os
import sys
import urllib.request

UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
BASIS = "https://stats.bis.org/api/v2/data/dataflow/BIS/WS_CBPOL/1.0/"
SCHRITTE = 12


def repo():
    return os.path.normpath(os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", ".."))


def holen(ordner):
    os.makedirs(ordner, exist_ok=True)
    for f, name in (("M", "cbpol_m.csv"), ("D", "cbpol_d.csv")):
        req = urllib.request.Request(BASIS + f + "?detail=dataonly&format=csv", headers={"User-Agent": UA, "Accept": "text/csv, */*"})
        with urllib.request.urlopen(req, timeout=120) as r:
            b = r.read()
        with open(os.path.join(ordner, name), "wb") as aus:
            aus.write(b)
        print(name, len(b))


def reihen(pfad):
    """Country -> sorted list (period, value); NaN and empty values are missing"""
    aus = {}
    with open(pfad, encoding="utf-8") as f:
        for r in csv.DictReader(f):
            try:
                v = float(r["OBS_VALUE"])
            except (ValueError, TypeError, KeyError):
                continue
            if math.isnan(v) or math.isinf(v):
                continue
            aus.setdefault(r["REF_AREA"], {})[r["TIME_PERIOD"]] = v
    return {k: sorted(v.items()) for k, v in aus.items()}


def monat_nr(s):
    return int(s[:4]) * 12 + int(s[5:7]) - 1


def tausendstel(v):
    return int(round(v * 1000))

# [0.90] Corrections to the BIS series that a regeneration would otherwise undo (Globe part A, 15.12.2026).
# Without them the BIS delivers data that the app would label wrongly:
#  - ENTFERNT (removed): Argentina (AR). The BIS series ends 07/2025, the central bank has abolished the policy rate, there is no valid rate.
#  - BESCHLUSSTAGE (decision days): the BIS gives the day from which a rate applies. The app shows rate moves with the central bank's decision day
#    (Fed, Bank of Japan, TCMB, Copom). Per country: BIS day -> decision day. Moves missing here (newer ones) keep the BIS day.
#  - NACHTRAEGE (addenda): decisions that the BIS does not carry yet (India, RBI press release of 04.12.2026: 6.00 %). Applies only as long as
#    the BIS does not have the move itself (last day of the BIS daily values before the decision day).
ENTFERNT = {"AR"}
BESCHLUSSTAGE = {
    "BR": {
        "2024-09-19": "2024-09-18", "2024-11-07": "2024-11-06", "2024-12-12": "2024-12-11",
        "2025-01-30": "2025-01-29", "2025-03-20": "2025-03-19", "2025-05-08": "2025-05-07",
        "2025-06-19": "2025-06-18", "2026-03-19": "2026-03-18", "2026-04-30": "2026-04-29",
        "2026-06-18": "2026-06-17", "2026-08-06": "2026-08-05", "2026-09-17": "2026-09-16",
    },
    "JP": {
        "2024-03-21": "2024-03-19", "2024-08-01": "2024-07-31", "2025-01-27": "2025-01-24",
        "2025-12-22": "2025-12-19", "2026-06-17": "2026-06-16", "2026-09-24": "2026-09-18",
    },
    "TR": {
        "2024-01-26": "2024-01-25", "2024-03-22": "2024-03-21", "2024-12-27": "2024-12-26",
        "2025-01-24": "2025-01-23", "2025-03-07": "2025-03-06", "2025-04-18": "2025-04-17",
        "2025-07-25": "2025-07-24", "2025-09-12": "2025-09-11", "2025-10-24": "2025-10-23",
        "2025-12-12": "2025-12-11", "2026-01-23": "2026-01-22", "2026-10-23": "2026-10-22",
    },
    "US": {
        "2022-12-15": "2022-12-14", "2023-02-02": "2023-02-01", "2023-03-23": "2023-03-22",
        "2023-05-04": "2023-05-03", "2023-07-27": "2023-07-26", "2024-09-19": "2024-09-18",
        "2024-11-08": "2024-11-07", "2024-12-19": "2024-12-18", "2025-09-18": "2025-09-17",
        "2025-10-30": "2025-10-29", "2025-12-11": "2025-12-10", "2026-09-17": "2026-09-16",
    },
}
# Country -> moves (day, rate before, rate after in thousandths of a percent), ascending
NACHTRAEGE = {
    "IN": [("2026-10-07", 5250, 5500), ("2026-12-04", 5500, 6000)],
}


def nachtragen(land, monate_liste, tage_liste):
    """Appends decisions that the BIS does not have yet (only if the rate before matches the BIS series); monthly and daily values in percent."""
    for tag, davor, danach in NACHTRAEGE.get(land, []):
        if not tage_liste or tage_liste[-1][0] >= tag or tausendstel(tage_liste[-1][1]) != davor:
            continue
        tage_liste = tage_liste + [(tag, danach / 1000.0)]
        letzter = monat_nr(monate_liste[-1][0])
        schritt_monat = monat_nr(tag[:7])
        for nr in range(letzter + 1, schritt_monat + 1):
            wert = (danach if nr == schritt_monat else davor) / 1000.0
            monate_liste = monate_liste + [("%04d-%02d" % (nr // 12, nr % 12 + 1), wert)]
    return monate_liste, tage_liste


def bauen(ordner, stand):
    monate = reihen(os.path.join(ordner, "cbpol_m.csv"))
    tage = reihen(os.path.join(ordner, "cbpol_d.csv"))
    laender = {}
    bis = ""
    for land in sorted(monate):
        if land in ENTFERNT:
            continue
        m, t_alt = nachtragen(land, monate[land], tage.get(land, []))
        tage[land] = t_alt
        if len(m) < 12:
            continue
        erster = monat_nr(m[0][0])
        letzter = monat_nr(m[-1][0])
        werte = [None] * (letzter - erster + 1)
        for zeit, v in m:
            werte[monat_nr(zeit) - erster] = tausendstel(v)
        lauf = []
        for v in werte:
            if lauf and lauf[-2] == v:
                lauf[-1] += 1
            else:
                lauf += [v, 1]
        t = tage.get(land, [])
        wechsel = [[BESCHLUSSTAGE.get(land, {}).get(t[i][0], t[i][0]), tausendstel(t[i - 1][1]), tausendstel(t[i][1])] for i in range(1, len(t)) if tausendstel(t[i][1]) != tausendstel(t[i - 1][1])]
        eintrag = {"ab": m[0][0], "w": lauf, "s": wechsel[-SCHRITTE:]}
        if t:
            eintrag["t"] = t[-1][0]
        laender[land] = eintrag
        bis = max(bis, m[-1][0])
    aus = {
        "stand": stand,
        "bis": bis,
        "quelle": "Bank for International Settlements (BIS), Central bank policy rates",
        "adresse": "https://data.bis.org/topics/CBPOL",
        "hinweis": "w: Monatsreihe ab dem Monat ab als Laufliste Wert, Zahl der Monate, in Tausendstel Prozent; s: letzte Zinsschritte aus den Tageswerten (Tag, davor, danach); t: letzter Tag mit Wert",
        "l": laender,
    }
    text = json.dumps(aus, ensure_ascii=False, separators=(",", ":"))
    ziel = os.path.join(repo(), "app", "src", "main", "assets", "globus", "leitzins.json")
    with open(ziel, "w", encoding="utf-8", newline="\n") as f:
        f.write(text)
    print("Laender", len(laender), "bis", bis, "Bytes", len(text.encode("utf-8")))


if __name__ == "__main__":
    if len(sys.argv) < 3 or sys.argv[1] not in ("holen", "bauen"):
        raise SystemExit("Aufruf: leitzins.py holen <Ordner> | bauen <Ordner> [Stand]")
    if sys.argv[1] == "holen":
        holen(sys.argv[2])
    else:
        bauen(sys.argv[2], sys.argv[3] if len(sys.argv) > 3 else datetime.date.today().isoformat())
