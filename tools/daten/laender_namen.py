# -*- coding: utf-8 -*-
"""Ordnet englische Laendernamen aus Quelldateien den alpha-3-Codes der App zu (globus/laender.json).

a3(name) liefert den Code oder bricht ab, wenn der Name weder in der Liste der App noch in ALIAS steht und auch nicht
ausdruecklich in UEBERSPRINGEN. So landet kein Land still unter einem falschen oder gar keinem Code.
"""
import json
import os
import re
import unicodedata

# Schreibweisen der Quellen, die von den englischen Namen der App abweichen
ALIAS = {
    "cape verde": "CPV", "congo (democratic republic of)": "COD", "congo (republic of)": "COG", "cote d'ivoire": "CIV",
    "czech republic": "CZE", "korea": "KOR", "korea, d.p.r.": "PRK", "laos": "LAO", "lao pdr": "LAO", "macedonia": "MKD",
    "swaziland": "SWZ", "st. vincent & the grenadines": "VCT", "yemen, republic": "YEM", "united states": "USA",
    "russia": "RUS", "hong kong": "HKG", "macao": "MAC", "st. maarten": "SXM", "curacao": "CUW", "moldova": "MDA",
    "tanzania": "TZA", "vietnam": "VNM", "syria": "SYR", "iran": "IRN", "bolivia": "BOL", "venezuela": "VEN",
    "brunei": "BRN", "turkey": "TUR", "gambia": "GMB", "bahamas": "BHS", "taiwan": "TWN",
    "guernsey (states of)": "GGY", "jersey (states of)": "JEY", "andorra (principality of)": "AND",
    "democratic republic of the congo": "COD", "republic of the congo": "COG", "kyrgyz republic": "KGZ",
    "slovak republic": "SVK", "turkiye": "TUR", "china": "CHN", "united kingdom": "GBR", "united arab emirates": "ARE",
    "north macedonia": "MKD", "eswatini": "SWZ", "south korea": "KOR", "north korea": "PRK", "ivory coast": "CIV",
}

# Teilstaaten und Zeilen ohne eigenen Staatscode: werden ausdruecklich ausgelassen
UEBERSPRINGEN = {"abu dhabi", "ras al khaimah (emirate of)", "sharjah"}


def _norm(s):
    s = unicodedata.normalize("NFKD", str(s))
    s = "".join(c for c in s if not unicodedata.combining(c))
    return re.sub(r"\s+", " ", s).strip().lower()


def _repo():
    return os.path.normpath(os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", ".."))


class Namen:
    def __init__(self):
        pfad = os.path.join(_repo(), "app", "src", "main", "assets", "globus", "laender.json")
        with open(pfad, encoding="utf-8") as f:
            liste = json.load(f)["c"]
        self.codes = {r[1] for r in liste}
        self.nach_name = {}
        for r in liste:
            for n in r[2:4]:
                self.nach_name.setdefault(_norm(n), r[1])

    def a3(self, name):
        n = _norm(name)
        if n in UEBERSPRINGEN:
            return None
        if n in ALIAS:
            return ALIAS[n]
        if n in self.nach_name:
            return self.nach_name[n]
        raise SystemExit("Landesname ohne Zuordnung: %r (in laender_namen.ALIAS oder UEBERSPRINGEN eintragen)" % name)

    def pruefen(self, a3, name=""):
        if a3 not in self.codes:
            raise SystemExit("Code %s (%s) fehlt in der Laenderliste der App" % (a3, name))
        return a3
