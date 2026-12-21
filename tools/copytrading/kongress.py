# Members of Congress for copytrading: sitting representatives and senators, plus ended tenures as former members,
# so that the app knows by default who has left the chamber. Source: unitedstates/congress-legislators (CC0),
# files legislators-current.json and legislators-historical.json from https://unitedstates.github.io/congress-legislators/
# Invocation: python -I kongress.py <folder with the two files> <target copytrading/kongress.json> [reference date YYYY-MM-DD]
# Result: {"format", "stand", "geprueft", "aktuell", "ehemalig"} in the format of KongressBestand.Bestand

import datetime
import json
import os
import re
import sys

ORDNER, ZIEL = sys.argv[1:3]
STICHTAG = sys.argv[3] if len(sys.argv) > 3 else datetime.date.today().isoformat()
sys.stdout.reconfigure(encoding="utf-8")

PARTEI = {"Republican": "R", "Democrat": "D", "Independent": "I", "Libertarian": "L"}
# The identifier becomes part of image addresses, anything else does not fit
KENNUNG = re.compile(r"^[A-Z][0-9]{6}$")
# Before this day there are no bundled filings (the oldest start in autumn 2023)
FRUEHEST = "2023-07-01"


def laden(name):
    with open(os.path.join(ORDNER, name), encoding="utf-8") as f:
        return json.load(f)


def tage(s):
    """ISO date as a day number, None for an invalid date."""
    try:
        return datetime.date.fromisoformat(s).toordinal()
    except (TypeError, ValueError):
        return None


def seit_wert(terms, i):
    """Start of the current tenure: backwards up to the other chamber or to a gap of more than 31 days."""
    seit = terms[i]["start"]
    for vorige in reversed(terms[:i]):
        a, e = tage(seit), tage(vorige.get("end"))
        if vorige.get("type") != terms[i]["type"] or a is None or e is None or a - e > 31:
            break
        seit = vorige["start"]
    return seit


def folgen(terms):
    """Group terms per chamber into tenures with at most 31 days between them."""
    ergebnis, folge = [], []
    for t in terms:
        if t.get("type") not in ("rep", "sen"):
            folge = []
            continue
        if folge:
            a, e = tage(t.get("start")), tage(folge[-1].get("end"))
            if t["type"] != folge[-1]["type"] or a is None or e is None or a - e > 31:
                ergebnis.append(folge)
                folge = []
        folge.append(t)
    if folge:
        ergebnis.append(folge)
    return ergebnis


def eintrag(x, t, seit, bis):
    """One member: chamber, state, party and district from the last term t of the tenure."""
    name = x.get("name", {})
    e = {"id": x.get("id", {}).get("bioguide", ""), "n": name.get("last", ""), "v": name.get("first", "")}
    if name.get("nickname"):
        e["r"] = name["nickname"]
    e["k"] = t["type"]
    e["st"] = t.get("state", "")
    if t["type"] == "rep" and t.get("district") is not None:
        e["d"] = t["district"]
    e["pa"] = PARTEI.get(t.get("party", ""), "I")
    e["seit"] = seit
    e["bis"] = bis
    return e


def aufnehmen(x, b, folge):
    """Remember an ended tenure as a former member if its time still lies within the range of the bundled filings."""
    ende = folge[-1].get("end", "")
    if not ende or ende < FRUEHEST or (b, folge[-1]["type"], folge[0]["start"]) in laufend:
        return
    ehemalig.append(eintrag(x, folge[-1], folge[0]["start"], min(ende, STICHTAG)))


aktuell, laufend, ehemalig = [], set(), []
for x in laden("legislators-current.json"):
    b = x.get("id", {}).get("bioguide", "")
    if not KENNUNG.match(b):
        continue
    terms = x.get("terms", [])
    # The last term that has begun; election winners not yet sworn in do not count
    i = None
    for j, t in enumerate(terms):
        if t.get("start", "") <= STICHTAG:
            i = j
    if i is None or terms[i].get("type") not in ("rep", "sen"):
        continue
    m = eintrag(x, terms[i], seit_wert(terms, i), terms[i].get("end", ""))
    aktuell.append(m)
    laufend.add((b, m["k"], m["seit"]))
    # Ended tenures of the same person, for example the move from the House to the Senate
    for folge in folgen(terms[:i]):
        aufnehmen(x, b, folge)

for x in laden("legislators-historical.json"):
    b = x.get("id", {}).get("bioguide", "")
    if not KENNUNG.match(b):
        continue
    for folge in folgen(x.get("terms", [])):
        aufnehmen(x, b, folge)

ehemalig.sort(key=lambda m: m["bis"], reverse=True)

with open(ZIEL, "w", encoding="utf-8", newline="\n") as f:
    json.dump({"format": 1, "stand": STICHTAG, "geprueft": 0, "aktuell": aktuell, "ehemalig": ehemalig},
              f, ensure_ascii=False, separators=(",", ":"))
print(len(aktuell), "aktuell,", len(ehemalig), "ehemalig, Stand", STICHTAG)
