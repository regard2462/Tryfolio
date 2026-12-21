#!/usr/bin/env python3
# Builds app/src/main/assets/globus/zoll-us.json: effective US tariff rate on imports per country of origin.
#
# Source and terms (read on 01.12.2026): ETRX US Effective Tariff Rate, dataset etrxindex/etrx-us-effective-tariff-rate
# on Hugging Face (https://huggingface.co/datasets/etrxindex/etrx-us-effective-tariff-rate), license CC BY 4.0, redistribution with
# mention of ETRX (etrxindex.com) permitted. Its figures come from the trade interface of the US Census Bureau (calculated
# duty CAL_DUT divided by customs value CON_VAL, without anti-dumping and countervailing duties). The time series per country of origin and
# commodity chapter is only in a ZIP of about 19 MB (etrx-feed-JJJJ-MM.zip); that is too large at runtime, therefore
# the file carries only an extract: per country the rate of the last three months and of the three months one year earlier.
#
# Invocation:
#   python -I tools/daten/etrx_zoll.py holen <Ordner>                      downloads the ZIP (browser user agent, no account)
#   python -I tools/daten/etrx_zoll.py bauen <Ordner> --stand=JJJJ-MM-TT   reads the ZIP in the folder and writes the file
# Then: python tools/daten/manifest.py bauen   (do not sign)
#
# Interface of the file:
#   stand = build date of the source, bezug = "JJJJ-MM" (last month), us = [rate of all countries now %, one year earlier %]
#   l = {alpha-3: [rate now %, rate one year earlier %]}; rate = sum of calculated duty divided by sum of customs value of the three months
#   up to bezug, without HS chapters 98 and 99 (like the headline index of the source)

import csv
import io
import json
import os
import sys
import urllib.request
import zipfile

KENNUNG = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/130.0 Safari/537.36"
API = "https://huggingface.co/api/datasets/etrxindex/etrx-us-effective-tariff-rate"
RESOLVE = "https://huggingface.co/datasets/etrxindex/etrx-us-effective-tariff-rate/resolve/main/"
DATEI = "etrx-feed.zip"
MONATE = 3

# Origin codes of the US Census Bureau (column cty_code) to ISO 3166-1 alpha-3. The EU aggregate row (0003) has no country.
ISO3 = {
    "2010": "MEX", "1220": "CAN", "5520": "VNM", "5700": "CHN", "5830": "TWN", "5800": "KOR", "4280": "DEU", "5880": "JPN",
    "5490": "THA", "5330": "IND", "5570": "MYS", "4759": "ITA", "4120": "GBR", "4279": "FRA", "4190": "IRL", "4419": "CHE",
    "3510": "BRA", "5590": "SGP", "5600": "IDN", "4231": "BEL", "5081": "ISR", "5650": "PHL", "4700": "ESP", "4210": "NLD",
    "3370": "CHL", "4330": "AUT", "3070": "VEN", "4890": "TUR", "6021": "AUS", "5550": "KHM", "4550": "POL", "4010": "SWE",
    "3010": "COL", "4370": "HUN", "7910": "ZAF", "2230": "CRI", "3310": "ECU", "3570": "ARG", "4099": "DNK", "5380": "BGD",
    "4359": "SVK", "4351": "CZE", "4710": "PRT", "3120": "GUY", "4050": "FIN", "3330": "PER", "2470": "DOM", "6141": "NZL",
    "4039": "NOR", "2150": "HND", "2050": "GTM", "5350": "PAK", "2190": "NIC", "5200": "ARE", "4850": "ROU", "5170": "SAU",
    "5820": "HKG", "7290": "EGY", "4792": "SVN", "5420": "LKA",
}


def repo():
    return os.path.dirname(os.path.dirname(os.path.dirname(os.path.abspath(__file__))))


def anfrage(url):
    return urllib.request.urlopen(urllib.request.Request(url, headers={"User-Agent": KENNUNG}), timeout=120)


def holen(ordner):
    os.makedirs(ordner, exist_ok=True)
    info = json.load(anfrage(API))
    namen = [s["rfilename"] for s in info.get("siblings", []) if s["rfilename"].startswith("etrx-feed-") and s["rfilename"].endswith(".zip")]
    if not namen:
        raise SystemExit("kein etrx-feed-ZIP im Datensatz")
    with open(os.path.join(ordner, DATEI), "wb") as f:
        f.write(anfrage(RESOLVE + sorted(namen)[-1]).read())
    print("geladen:", sorted(namen)[-1])


def monat_minus(m, n):
    j, mo = int(m[:4]), int(m[5:7]) - n
    while mo < 1:
        mo += 12
        j -= 1
    return "%04d-%02d" % (j, mo)


def satz(summen, monate):
    w = sum(summen.get(m, (0.0, 0.0))[0] for m in monate)
    d = sum(summen.get(m, (0.0, 0.0))[1] for m in monate)
    return round(100.0 * d / w, 2) if w > 0 else None


def bauen(ordner, stand):
    z = zipfile.ZipFile(os.path.join(ordner, DATEI))
    manifest = json.loads(z.read("manifest.json").decode("utf-8"))
    bezug = manifest["through"]
    jetzt = [monat_minus(bezug, i) for i in range(MONATE)]
    davor = [monat_minus(bezug, 12 + i) for i in range(MONATE)]
    ergebnis = {}
    gesamt = None
    for name in z.namelist():
        if not (name.startswith("by_origin/") and name.endswith(".csv")):
            continue
        summen = {}
        code = None
        for zeile in csv.DictReader(io.StringIO(z.read(name).decode("utf-8"))):
            code = zeile["cty_code"]
            if zeile["chapter"] in ("98", "99") or zeile["data_month"] not in jetzt + davor:
                continue
            w, d = summen.get(zeile["data_month"], (0.0, 0.0))
            summen[zeile["data_month"]] = (w + float(zeile["con_val"]), d + float(zeile["cal_dut"]))
        a, b = satz(summen, jetzt), satz(summen, davor)
        if code in ISO3:
            if a is not None and b is not None:
                ergebnis[ISO3[code]] = [a, b]
        elif code in ("-", ""):
            gesamt = [a, b]
        elif code != "0003":
            raise SystemExit("unbekannter Herkunftscode " + str(code))
    if gesamt is None or None in gesamt or len(ergebnis) < 50:
        raise SystemExit("Auszug unvollstaendig")
    ziel = os.path.join(repo(), "app", "src", "main", "assets", "globus", "zoll-us.json")
    with open(ziel, "w", encoding="utf-8", newline="\n") as f:
        json.dump({"stand": manifest["built"] if not stand else stand, "bezug": bezug, "us": gesamt, "l": dict(sorted(ergebnis.items()))}, f, ensure_ascii=False, separators=(",", ":"))
        f.write("\n")
    print("geschrieben:", ziel, len(ergebnis), "Laender, bezug", bezug)


if __name__ == "__main__":
    if len(sys.argv) < 3 or sys.argv[1] not in ("holen", "bauen"):
        raise SystemExit(__doc__)
    if sys.argv[1] == "holen":
        holen(sys.argv[2])
    else:
        st = next((a[8:] for a in sys.argv if a.startswith("--stand=")), "")
        bauen(sys.argv[2], st)
